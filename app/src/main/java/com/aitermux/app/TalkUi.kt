package com.aitermux

import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

private enum class TalkState { IDLE, LISTENING, THINKING, SPEAKING, ERROR }

/** Full-screen live voice conversation: listens continuously, answers with the selected model, and speaks the reply. */
@Composable fun TalkScreen(act: MainActivity, back: () -> Unit) {
    var state by remember { mutableStateOf(TalkState.IDLE) }
    var heard by remember { mutableStateOf("") }
    var reply by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var errMsg by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val recognizer = remember { if (SpeechRecognizer.isRecognitionAvailable(act)) SpeechRecognizer.createSpeechRecognizer(act) else null }

    fun listenOnce() {
        val r = recognizer
        if (r == null) { state = TalkState.ERROR; errMsg = t("التعرف على الصوت غير متاح على هذا الجهاز", "Speech recognition is not available on this device"); running = false; return }
        state = TalkState.LISTENING; heard = ""
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (Store.lang == "ar") "ar" else "en")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1200)
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(b: Bundle?) { b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { heard = it } }
            override fun onEvent(e: Int, b: Bundle?) {}
            override fun onError(e: Int) {
                if (!running) return
                if (e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) { listenOnce(); return }
                state = TalkState.ERROR; errMsg = t("خطأ في الاستماع (", "Listening error (") + e + ")"; running = false
            }
            override fun onResults(b: Bundle?) {
                val txt = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
                if (txt.isBlank()) { if (running) listenOnce(); return }
                heard = txt; state = TalkState.THINKING
                scope.launch {
                    val res = answerFor(act, txt)
                    reply = res.getOrElse { t("حدث خطأ: ", "Error: ") + (it.message ?: "") }
                    state = TalkState.SPEAKING
                    act.say(reply)
                }
            }
        })
        r.startListening(intent)
    }

    LaunchedEffect(Store.speaking) {
        if (state == TalkState.SPEAKING && !Store.speaking) { if (running) listenOnce() else state = TalkState.IDLE }
    }
    DisposableEffect(Unit) { onDispose { running = false; recognizer?.destroy() } }

    val pulse by rememberInfiniteTransition(label = "p").animateFloat(1f, 1.18f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "p2")

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        Bar(t("محادثة صوتية", "Voice conversation"), back)
        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            G(when (state) {
                TalkState.IDLE -> t("اضغط للبدء", "Tap to start")
                TalkState.LISTENING -> t("أستمع…", "Listening…")
                TalkState.THINKING -> t("أفكّر…", "Thinking…")
                TalkState.SPEAKING -> t("أتحدث…", "Speaking…")
                TalkState.ERROR -> errMsg
            }, 18, true, Gold, Modifier.padding(bottom = 24.dp))
            Box(Modifier
                .size(140.dp)
                .scale(if (state == TalkState.LISTENING || state == TalkState.SPEAKING) pulse else 1f)
                .clip(CircleShape)
                .background(if (state == TalkState.ERROR) Color(0xFF552222) else Sf)
                .border(3.dp, Gold, CircleShape)
                .clickable {
                    if (!running) { running = true; errMsg = ""; listenOnce() }
                    else { running = false; recognizer?.stopListening(); act.stopSpeaking(); state = TalkState.IDLE }
                }, contentAlignment = Alignment.Center) {
                Icon(if (running) Icons.Default.Stop else Icons.Default.Mic, null, tint = Gold, modifier = Modifier.size(56.dp))
            }
            if (heard.isNotBlank()) G("🗣 " + heard, 14, modifier = Modifier.padding(top = 24.dp))
            if (reply.isNotBlank()) G(reply, 14, color = Gold, modifier = Modifier.padding(top = 8.dp))
            GBtn(t("إيقاف الكلام", "Stop speaking"), Modifier.padding(top = 16.dp)) { act.stopSpeaking() }
            G(t("يستخدم النموذج المختار حالياً من قائمة النماذج. تحدّث بوضوح، وسينتقل تلقائياً للاستماع بعد كل رد.", "Uses whichever model is currently selected in the model list. Speak clearly; it listens again automatically after each reply."), 11, modifier = Modifier.padding(top = 16.dp))
        }
    }
}

