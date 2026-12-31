package com.aitermux

import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Base64
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import java.io.File
import java.util.Locale

/**
 * Voice + one-shot video studio: the device's own TextToSpeech synthesises narration to a WAV file in the
 * active environment, and makeVideo turns a one-line brief into: script → scene images → MP4 with narration.
 */

private suspend fun mvPush(act: MainActivity, path: String, bytes: ByteArray): String {
    val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
    Termux.execWait(act, "mkdir -p ~/.aitermux && : > ~/.aitermux/push.b64", 20000)
    for (ch in b64.chunked(48000)) {
        val x = Termux.execWait(act, "echo $ch >> ~/.aitermux/push.b64", 30000)
        if (x == null) return "error: no reply while pushing data"
    }
    val p = path.trim().let { if (it.startsWith("~/")) "\$HOME/" + it.removePrefix("~/") else it }.replace("\"", "")
    val cmd = "f=\"§P\"; mkdir -p \"§(dirname \"§f\")\"; base64 -d ~/.aitermux/push.b64 > \"§f\" && echo PUSHED".replace("§P", p).replace('§', '$')
    val x = Termux.execWait(act, cmd, 60000)
    return if (x != null && x.second.contains("PUSHED")) "" else "error: write failed " + (x?.second ?: "").takeLast(140)
}

/** Synthesises text with the phone's TTS engine and saves the WAV into the active environment. */
suspend fun ttsSave(act: MainActivity, text: String, out: String = "", lang: String = ""): String = withContext(Dispatchers.Main) {
    val tx = text.trim()
    if (tx.isBlank()) return@withContext "error: text is empty"
    val tag = lang.trim().ifBlank { if (tx.any { it in '\u0600'..'\u06FF' }) "ar" else "en" }
    val done = CompletableDeferred<Pair<ByteArray?, String>>()
    var tts: TextToSpeech? = null
    try {
        tts = TextToSpeech(act) { status ->
            if (status != TextToSpeech.SUCCESS) { if (!done.isCompleted) done.complete(null to "error: the TTS engine did not start"); return@TextToSpeech }
            val t = tts ?: return@TextToSpeech
            val lr = runCatching { t.setLanguage(Locale.forLanguageTag(tag)) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (lr == TextToSpeech.LANG_MISSING_DATA || lr == TextToSpeech.LANG_NOT_SUPPORTED) {
                if (!done.isCompleted) done.complete(null to "error: no voice for '$tag' on this device (install the language in Android TTS settings)")
                return@TextToSpeech
            }
            val f = File(act.cacheDir, "tts-${System.currentTimeMillis()}.wav")
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    val b = runCatching { f.readBytes() }.getOrNull()
                    if (!done.isCompleted) done.complete(b to (if (b == null || b.isEmpty()) "error: no audio produced" else ""))
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) { if (!done.isCompleted) done.complete(null to "error: TTS failed") }
                override fun onError(utteranceId: String?, errorCode: Int) { if (!done.isCompleted) done.complete(null to "error: TTS failed (code $errorCode)") }
            })
            val params = Bundle()
            val r = runCatching { t.synthesizeToFile(tx, params, f, "aitermux-" + System.currentTimeMillis()) }.getOrElse { -1 }
            if (r != TextToSpeech.SUCCESS && !done.isCompleted) done.complete(null to "error: synthesizeToFile returned $r")
        }
    } catch (e: Throwable) {
        return@withContext "error: " + (e.message ?: "TTS unavailable")
    }
    val res = withTimeoutOrNull(120000) { done.await() } ?: (null to "error: TTS timed out")
    runCatching { tts?.stop(); tts?.shutdown() }
    val bytes = res.first
    if (bytes == null) return@withContext res.second
    val dest = out.trim().ifBlank { "~/gen/voice-" + System.currentTimeMillis() + ".wav" }
    val pe = withContext(Dispatchers.IO) { mvPush(act, dest, bytes) }
    if (pe.isNotEmpty()) pe else "✓ " + t("حُفظ الصوت: ", "Voice saved: ") + dest + " (" + (bytes.size / 1024) + " KB)"
}

private fun parseScenes(txt: String): List<Pair<String, String>> {
    val a = txt.indexOf('['); val b = txt.lastIndexOf(']')
    if (a < 0 || b <= a) return emptyList()
    val arr = runCatching { JSONArray(txt.substring(a, b + 1)) }.getOrNull() ?: return emptyList()
    val out = ArrayList<Pair<String, String>>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val img = o.optString("image").ifBlank { o.optString("prompt") }
        val tx = o.optString("text").ifBlank { o.optString("narration") }
        if (img.isNotBlank()) out.add(tx to img)
        if (out.size >= 6) break
    }
    return out
}

/** One-shot video: brief → scene plan → images → optional narration → MP4. */
suspend fun makeVideo(act: MainActivity, script: String, seconds: Int = 4, voice: String = "off"): String {
    val sc = script.trim()
    if (sc.isBlank()) return "error: the brief is empty"
    val planner = "You are a video director. Turn the brief into 3 to 6 scenes. For each scene give a short narration sentence " +
        "(in the language of the brief) and a detailed image prompt in English (cinematic, no text or captions in the image). " +
        "Reply ONLY with a JSON array: [{\"text\":\"...\",\"image\":\"...\"}]"
    val pl = autoCall(act, listOf(Msg("user", planner + "\n\nBrief:\n" + sc)), emptyList(), "design")
        .getOrElse { return "error: planner — " + (it.message ?: "") }
    val scenes = parseScenes(pl)
    if (scenes.isEmpty()) return "error: the planner gave no scenes:\n" + pl.take(400)
    val ts = System.currentTimeMillis()
    val ready = ArrayList<Pair<String, String>>()
    val sb = StringBuilder()
    for ((i, s) in scenes.withIndex()) {
        val path = "~/gen/mv-$ts-" + (i + 1) + ".jpg"
        val r = imageGen(act, s.second, path, 1280, 720)
        sb.append(t("المشهد ", "Scene ")).append(i + 1).append(": ").append(r.lineSequence().first()).append("\n")
        if (r.startsWith("✓")) ready.add(path to s.first)
    }
    if (ready.size < 2) return "error: fewer than 2 images were generated\n" + sb
    val vid = "~/gen/video-$ts.mp4"
    val v = voice.trim().lowercase()
    val useVoice = v.isNotEmpty() && v != "off" && v != "none"
    var doneWithVoice = false
    if (useVoice) {
        val clips = ArrayList<String>()
        var ok = true
        for ((i, p) in ready.withIndex()) {
            val narrPath = "~/gen/nar-$ts-" + (i + 1) + ".wav"
            val tr = ttsSave(act, p.second.ifBlank { sc }, narrPath, if (v == "ar" || v == "en") v else "")
            if (!tr.startsWith("✓")) { sb.append(t("تعليق المشهد ", "Scene narration ")).append(i + 1).append(": ").append(tr.lineSequence().first()).append("\n"); ok = false; break }
            val dur = (probeSecs(act, narrPath) + 0.6).coerceIn(seconds.coerceAtLeast(2).toDouble(), 20.0)
            val clip = "~/gen/mv-$ts-clip-" + (i + 1) + ".mp4"
            val cr = sceneClip(act, p.first, narrPath, dur, clip)
            if (cr.isNotEmpty()) { sb.append(cr).append("\n"); ok = false; break }
            sb.append(t("المشهد ", "Scene ")).append(i + 1).append(t(" صوتياً: ", " with voice: ")).append(String.format(Locale.US, "%.1fs", dur)).append("\n")
            clips.add(clip)
        }
        if (ok && clips.size >= 2) {
            val cr = concatClips(act, clips, vid)
            sb.append(t("الفيديو: ", "Video: ")).append(vid).append("\n").append(cr.takeLast(400)).append("\n")
            doneWithVoice = cr.contains("FFMPEG_DONE")
            if (doneWithVoice) sb.append(t("بصوت متزامن مع المشاهد ✓", "with narration synced to the scenes ✓")).append("\n")
        }
        if (!doneWithVoice) sb.append(t("(تعذّر التعليق المتزامن، أكملت الفيديو بدون صوت) ", "(synced narration failed — finishing the video without voice) ")).append("\n")
    }
    if (!doneWithVoice) {
        val vr = videoSlideshow(act, ready.map { it.first }.joinToString(", "), vid, seconds, "")
        sb.append(t("الفيديو: ", "Video: ")).append(vid).append("\n").append(vr.takeLast(400))
    }
    return sb.toString()
}

/** Shell-quotes a path, expanding a leading ~ to the active environment's HOME. */
private fun shQ(p: String): String {
    val raw = p.trim().let { if (it.startsWith("~/")) "\$HOME/" + it.removePrefix("~/") else it }
    return "\"" + raw.replace("\"", "").replace("`", "") + "\""
}

/** Duration of a media file in seconds (0 when ffprobe cannot read it). */
private suspend fun probeSecs(act: MainActivity, path: String): Double {
    val x = Termux.execWait(act, "ffprobe -v error -show_entries format=duration -of csv=p=0 " + shQ(path) + " 2>/dev/null | head -n 1", 40000)
    return x?.second?.trim()?.toDoubleOrNull() ?: 0.0
}

/** One scene: a still image plus its narration, lasting exactly `dur` seconds. Returns "" on success. */
private suspend fun sceneClip(act: MainActivity, img: String, audio: String, dur: Double, out: String): String {
    val d = String.format(Locale.US, "%.2f", dur)
    val cmd = "export PATH=\$PATH:\$PREFIX/bin; " +
        "ffmpeg -y -loop 1 -framerate 30 -t $d -i " + shQ(img) + " -i " + shQ(audio) +
        " -vf \"scale=1280:720:force_original_aspect_ratio=decrease,pad=1280:720:(ow-iw)/2:(oh-ih)/2,format=yuv420p\" -af apad -c:v libx264 -pix_fmt yuv420p -c:a aac -b:a 128k -t $d " +
        shQ(out) + " 2>&1 | tail -n 4; [ -s " + shQ(out) + " ] && echo CLIP_OK"
    val x = Termux.execWait(act, cmd, 600000)
    val o = x?.second ?: ""
    return if (o.contains("CLIP_OK")) "" else "error: clip failed — " + o.takeLast(200)
}

/** Joins the per-scene clips without re-encoding (fast, no quality loss). */
private suspend fun concatClips(act: MainActivity, clips: List<String>, out: String): String {
    val args = clips.joinToString(" ") { shQ(it) }
    val cmd = "export PATH=\$PATH:\$PREFIX/bin; printf \"file '%s'\\n\" $args > ~/.aitermux/mv-list.txt; " +
        "ffmpeg -y -f concat -safe 0 -i ~/.aitermux/mv-list.txt -c copy " + shQ(out) + " 2>&1 | tail -n 4; [ -s " + shQ(out) + " ] && echo FFMPEG_DONE"
    val x = Termux.execWait(act, cmd, 600000)
    val o = x?.second ?: ""
    return if (o.contains("FFMPEG_DONE")) "FFMPEG_DONE" else "error: concat failed — " + o.takeLast(200)
}

/** Settings card: voice + the one-shot video studio. */
@Composable fun VideoStudioCard(act: MainActivity, setDiag: (String) -> Unit) {
    G(t("الصوت والفيديو الجاهز", "Voice and one-shot video"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("أداة speak {text, lang} تحوّل النص إلى صوت (TTS المدمج في أندرويد) وتحفظ WAV في ~/gen. وأداة make_video {script, seconds, voice: off|ar|en} تصنع فيديو كاملاً: مخطّط يكتب 3–6 مشاهد، صورة لكل مشهد، تعليق صوتي اختياري، ثم تركيب MP4 بـ ffmpeg. جرّب زر فحص الصوت للتأكد من وجود صوت عربي/إنجليزي على الجهاز.",
        "speak {text, lang} turns text into speech with Android's own TTS engine and saves a WAV under ~/gen. make_video {script, seconds, voice: off|ar|en} produces a whole video: a planner writes 3–6 scenes, one image per scene, optional narration, then an MP4 assembled with ffmpeg. Use the test button to confirm an Arabic/English voice exists on the device."), 12)
    Row {
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ توليد الصوت…", "Synthesising voice…")); setDiag(ttsSave(act, "مرحباً، هذا اختبار الصوت من التطبيق.", "~/gen/tts-test.wav", "ar")) } }) { Text(t("فحص الصوت (عربي)", "Test voice (Arabic)"), color = Gold) }
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ توليد الصوت…", "Synthesising voice…")); setDiag(ttsSave(act, "Hello, this is a voice test from the app.", "~/gen/tts-test-en.wav", "en")) } }) { Text(t("فحص الصوت (إنجليزي)", "Test voice (English)"), color = Gold) }
    }
}
