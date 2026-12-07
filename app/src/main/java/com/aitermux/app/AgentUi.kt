package com.aitermux

import android.content.Intent
import android.provider.Settings
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

/** The voice controller: speak or type a goal, and the assistant operates other apps through the accessibility service. */
@Composable fun AgentScreen(act: MainActivity, back: () -> Unit) {
    var goal by remember { mutableStateOf("") }
    val stt = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { goal = it }
    }
    val enabled = AssistService.instance != null
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Bar(t("المتحكم الصوتي", "Voice controller"), back)
        Column(Modifier.padding(horizontal = 12.dp)) {
            G(if (enabled) "✓ " + t("خدمة إمكانية الوصول مفعّلة", "Accessibility service is on") else "✗ " + t("خدمة إمكانية الوصول غير مفعّلة", "Accessibility service is off"), 15, true, Gold)
            if (!enabled) {
                G(t("فعّلها من: إعدادات أندرويد ← إمكانية الوصول ← التطبيقات المثبّتة ← AI+Termux. وإن كانت معطّلة بخيار «إعدادات مقيّدة» (أندرويد 13+): معلومات التطبيق ← ⋮ ← السماح بالإعدادات المقيّدة.", "Enable it in Android Settings → Accessibility → Installed apps → AI+Termux. If it is greyed out (“Restricted settings”, Android 13+): App info → ⋮ → Allow restricted settings."), 12)
                GBtn(t("فتح إعدادات إمكانية الوصول", "Open accessibility settings"), Modifier.padding(top = 4.dp)) { act.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            G(t("اطلب بصوتك أو بالكتابة، مثل: «افتح الإعدادات وفعّل الوضع الليلي». يقرأ المساعد الشاشة، ويخطط خطوة خطوة، ويسألك قبل أي إجراء حساس (دفع، إرسال، حذف). ولا يعمل في تطبيقات البنوك والمحافظ وكلمات المرور.", "Speak or type a goal, e.g. “open Settings and turn on dark mode”. The assistant reads the screen, plans step by step and asks before anything sensitive (pay, send, delete). It never works in banking, wallet or password apps."), 12)
            F(t("ماذا تريد أن أفعل؟", "What should I do?"), goal) { goal = it }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ stt.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (Store.lang == "ar") "ar" else "en")) }) { Text("🎙 " + t("تحدّث", "Speak"), color = Gold) }
                TextButton({ if (goal.isNotBlank()) Store.appScope.launch { runAgent(act, goal.trim()) } }) { Text("▶ " + t("نفّذ", "Run"), color = Gold) }
                TextButton({ Store.agentStop = true }) { Text("■ " + t("إيقاف", "Stop"), color = Gold) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                G(t("نماذج محلية فقط عند قراءة الشاشة", "Local models only when reading the screen"), 13, modifier = Modifier.weight(1f))
                Switch(Store.screenLocalOnly, { Store.screenLocalOnly = it; Store.tokens["screen_local"] = if (it) "1" else "0"; Store.save() }, colors = SwitchDefaults.colors(checkedTrackColor = Gold, checkedThumbColor = Color.Black))
            }
            G(t("تنبيه: محتوى الشاشة يُرسَل إلى النموذج المختار. فعّل الخيار أعلاه لمنع إرساله إلى مزودين على الإنترنت.", "Note: the screen content is sent to the chosen model. Turn the option above on to keep it away from internet providers."), 11)
            GBtn(t("اقرأ الشاشة بعد 5 ثوانٍ (اختبار)", "Read the screen in 5 s (test)"), Modifier.padding(top = 6.dp)) {
                Store.appScope.launch {
                    Toast.makeText(act, t("انتقل إلى الشاشة المطلوبة…", "Switch to the screen you want…"), Toast.LENGTH_SHORT).show()
                    delay(5000)
                    val s = AssistService.instance
                    Store.agentLog.add(if (s == null) "✗ " + t("الخدمة غير مفعّلة", "service is off") else if (s.blocked()) "✗ " + t("تطبيق محظور", "blocked app") else s.dump().take(1500))
                }
            }
            G(t("السجل", "Log"), 15, true, Gold, Modifier.padding(top = 8.dp))
            Store.agentLog.takeLast(40).reversed().forEach { G(it, 12) }
        }
    }
}

/** Settings card: voice on/off, hands-free conversation, and the voice (pitch, rate, voice list). */
@Composable fun VoiceCard(act: MainActivity) {
    G(t("الصوت (صوت فتاة)", "Voice (female)"), 17, true, Gold, Modifier.padding(top = 16.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        G(t("قراءة الردود بصوت مسموع", "Read replies aloud"), 14, modifier = Modifier.weight(1f))
        Switch(Store.speak, { Store.speak = it; Store.save(); if (!it) act.stopSpeaking() }, colors = SwitchDefaults.colors(checkedTrackColor = Gold, checkedThumbColor = Color.Black))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        G(t("محادثة صوتية متواصلة (يستمع بعد كل رد)", "Hands-free conversation (listens after each reply)"), 14, modifier = Modifier.weight(1f))
        Switch(Store.voiceChat, { Store.voiceChat = it; if (it) { Store.speak = true; Store.sttTick++ } else act.stopSpeaking() }, colors = SwitchDefaults.colors(checkedTrackColor = Gold, checkedThumbColor = Color.Black))
    }
    val pitch = Store.tokens["tts_pitch"]?.toFloatOrNull() ?: 1.15f
    val rate = Store.tokens["tts_rate"]?.toFloatOrNull() ?: 1.0f
    Row(verticalAlignment = Alignment.CenterVertically) {
        G(t("النبرة: ", "Pitch: ") + "%.2f".format(pitch), 13, modifier = Modifier.weight(1f))
        TextButton({ Store.tokens["tts_pitch"] = (pitch - 0.1f).coerceAtLeast(0.6f).toString(); Store.save() }) { Text("−", color = Gold) }
        TextButton({ Store.tokens["tts_pitch"] = (pitch + 0.1f).coerceAtMost(2.0f).toString(); Store.save() }) { Text("+", color = Gold) }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        G(t("السرعة: ", "Rate: ") + "%.2f".format(rate), 13, modifier = Modifier.weight(1f))
        TextButton({ Store.tokens["tts_rate"] = (rate - 0.1f).coerceAtLeast(0.6f).toString(); Store.save() }) { Text("−", color = Gold) }
        TextButton({ Store.tokens["tts_rate"] = (rate + 0.1f).coerceAtMost(1.6f).toString(); Store.save() }) { Text("+", color = Gold) }
    }
    GBtn(t("جرّب الصوت", "Test voice")) { act.say(t("مرحباً، أنا مساعدتك الصوتية. كيف أساعدك اليوم؟", "Hello, I am your voice assistant. How can I help today?")) }
    val voices = remember { act.voiceNames() }
    if (voices.isNotEmpty()) {
        G(t("اختر صوتاً (جرّب حتى تجد صوتاً أنثوياً):", "Pick a voice (try until you find a female one):"), 12)
        voices.take(24).forEach { n ->
            TextButton({ Store.tokens["tts_voice"] = n; Store.save(); act.say(t("هذا هو الصوت المختار.", "This is the selected voice.")) }) {
                Text((if (Store.tokens["tts_voice"] == n) "✓ " else "") + n, color = Gold)
            }
        }
    } else G(t("لا أصوات متاحة بعد. ثبّت صوتاً من إعدادات محرك تحويل النص إلى كلام في أندرويد.", "No voices yet. Install one from Android's text-to-speech settings."), 12)
}
