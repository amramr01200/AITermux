package com.aitermux

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*
import java.io.File
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var tts: TextToSpeech? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { th, ex ->
            runCatching { File(filesDir, "crash.txt").writeText(android.util.Log.getStackTraceString(ex).take(8000)) }
            prevHandler?.uncaughtException(th, ex)
        }
        Store.init(this)
        tts = TextToSpeech(this) { st ->
            if (st == TextToSpeech.SUCCESS) tts?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onError(id: String?) { Store.speaking = false }
                override fun onDone(id: String?) { Store.speaking = false; if (Store.voiceChat && Store.visible) Store.sttTick++ }
            })
        }
        requestPermissions(arrayOf("com.termux.permission.RUN_COMMAND", Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.CAMERA), 1)
        handle(intent)
        lifecycleScope.launch { discover() }
        setContent { App(this) }
    }

    override fun onStart() { super.onStart(); Store.visible = true }
    override fun onStop() { Store.visible = false; super.onStop() }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }

    private fun handle(i: Intent?) {
        val d = i?.data ?: return
        if (d.scheme != "aitermux") return
        val site = d.getQueryParameter("state") ?: d.lastPathSegment ?: return
        d.getQueryParameter("code")?.let {
            Store.tokens[site] = it; Store.save()
            Toast.makeText(this, "✓ $site", Toast.LENGTH_SHORT).show()
        }
    }

    fun say(s: String) {
        val loc = Locale(if (Store.lang == "ar") "ar" else "en")
        tts?.language = loc
        pickVoice(loc)
        tts?.setPitch(Store.tokens["tts_pitch"]?.toFloatOrNull() ?: 1.15f)
        tts?.setSpeechRate(Store.tokens["tts_rate"]?.toFloatOrNull() ?: 1.0f)
        Store.speaking = true
        tts?.speak(s.replace(Regex("[*#`_>]"), "").take(3500), TextToSpeech.QUEUE_FLUSH, null, "r")
    }

    fun stopSpeaking() { tts?.stop(); Store.speaking = false }

    fun voiceNames(): List<String> = runCatching {
        val lang = if (Store.lang == "ar") "ar" else "en"
        tts?.voices?.filter { it.locale.language == lang }?.map { it.name }?.sorted() ?: emptyList()
    }.getOrDefault(emptyList())

    private fun pickVoice(loc: Locale) {
        val vs = runCatching { tts?.voices }.getOrNull() ?: return
        val saved = Store.tokens["tts_voice"]
        val v = vs.firstOrNull { it.name == saved }
            ?: vs.filter { it.locale.language == loc.language }.firstOrNull { it.name.contains("female", true) || it.name.contains("-f-", true) }
        if (v != null) tts?.voice = v
    }

    /** Auto-start Ollama (optional) and auto-discover servers on saved hosts. */
    private suspend fun discover() {
        runCatching { Store.dedupe() }
        runCatching { autoSeedModels() }
        runCatching { ensureArtexSkill(); ensurePentestSkill(); ensureBuiltinSkills() }
        runCatching { ensureFreeLlmApi(this@MainActivity) }
        // NEW: register every free brain on the phone (FreeLLMAPI, OmniRoute, Ollama, Pollinations, OpenCode, Claude Code, Kilo)
        lifecycleScope.launch { runCatching { FreeModels.autoRegister(this@MainActivity) } }
        // NEW: keep the cloud brain synced while the app is open (pull → merge → push)
        runCatching { CloudMesh.startAutoSync(this@MainActivity) }
        // NEW: full provisioning once — installs everything, saves it to the library, writes a report
        lifecycleScope.launch { runCatching { Provision.ensure(this@MainActivity) } }
        lifecycleScope.launch { runCatching { importBundledLibrary(this@MainActivity) } }
        lifecycleScope.launch {
            runCatching { initSetup(this@MainActivity) }
            if (Store.autoSetupAll) {
                if (!Store.fetchedToolsOnce) { runCatching { fetchTermuxTools(this@MainActivity) }; Store.fetchedToolsOnce = true; Store.saveSetup() }
                runCatching { startAllRecipes(this@MainActivity) }
                runCatching { installAllCli(this@MainActivity) }
                runCatching { linkAll(this@MainActivity) }
                runCatching { autoBootstrap(this@MainActivity) }
            }
        }
        lifecycleScope.launch {
            for (p in Store.provs.toList().filter { Store.essential(it) }) {
                val se = startAndWait(this@MainActivity, p)
                if (se != null) { Health.markStopped(p, se); continue }
                val ms = withContext(Dispatchers.IO) { runCatching { Api.models(p) }.getOrNull() }
                if (ms != null) {
                    val i = Store.provs.indexOfFirst { it.id == p.id }
                    if (i >= 0) Store.provs[i] = Store.merge(Store.provs[i], ms)
                    Health.fetchOk(p)
                }
                Store.save()
            }
        }
        if (Store.autoOllama) { Termux.run(this, Termux.START); delay(3000) }
        for (h in Store.hosts.toList()) {
            val url = "http://$h"
            if (Store.provs.any { it.url == url }) continue
            val ms = withContext(Dispatchers.IO) { runCatching { Api.models(Prov("", "", url, "", "ollama", emptyList())) }.getOrNull() } ?: continue
            Store.provs.add(Prov(uid(), "Ollama $h", url, "", "termux", ms)); Store.save()
        }
        for (p in Store.provs.toList().filter { !Store.essential(it) }) {
            val rr = withContext(Dispatchers.IO) { runCatching { Api.models(p) } }
            val ms = rr.getOrNull()
            if (ms == null) { Health.fetchFailed(p, rr.exceptionOrNull()?.message ?: ""); continue }
            Health.fetchOk(p)
            val i = Store.provs.indexOfFirst { it.id == p.id }
            if (i >= 0) Store.provs[i] = Store.merge(Store.provs[i], ms)
        }
        runCatching { scanLocal(this) }
        Store.save()
    }
}
