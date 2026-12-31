package com.aitermux

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import kotlin.reflect.KProperty
import org.json.JSONArray
import org.json.JSONObject

object UiState { var zoom by mutableFloatStateOf(1f); var previewHtml by mutableStateOf("") }
val ACCENTS = linkedMapOf(
    "gold" to Color(0xFFD4AF37), "emerald" to Color(0xFF2ECC71), "sapphire" to Color(0xFF4A90D9),
    "ruby" to Color(0xFFE5484D), "amethyst" to Color(0xFFB084E0), "silver" to Color(0xFFC9CDD4)
)
var Gold by mutableStateOf(Color(0xFFD4AF37))
fun applyAccent(name: String) { Gold = ACCENTS[name] ?: ACCENTS.getValue("gold") }
val Sf = Color(0xFF151515)
val Tx = Color(0xFFF3E2A9)

fun t(ar: String, en: String) = if (Store.lang == "ar") ar else en
fun fs(v: Int) = (v * UiState.zoom).sp

@Composable fun G(s: String, size: Int = 15, bold: Boolean = false, color: Color = Tx, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) =
    Text(s, color = color, fontSize = fs(size), fontWeight = if (bold) FontWeight.Bold else null, modifier = modifier, maxLines = maxLines, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)

@Composable fun GBtn(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Button(onClick, modifier, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Color.Black)) { Text(label, fontSize = fs(14), maxLines = 1) }

@Composable fun F(label: String, v: String, pw: Boolean = false, onChange: (String) -> Unit) =
    OutlinedTextField(v, onChange, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        visualTransformation = VisualTransformation.None,
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Gold, unfocusedBorderColor = Gold.copy(alpha = .5f),
            focusedTextColor = Tx, unfocusedTextColor = Tx, focusedLabelColor = Gold, unfocusedLabelColor = Gold.copy(alpha = .7f), cursorColor = Gold))

@Composable fun Ask(title: String, fields: List<Pair<String, String>>, onOk: (List<String>) -> Unit, onNo: () -> Unit) {
    val v = remember { mutableStateListOf(*fields.map { it.second }.toTypedArray()) }
    AlertDialog(onDismissRequest = onNo, containerColor = Sf,
        title = { G(title, 18, true, Gold) },
        text = { Column { fields.forEachIndexed { i, f -> F(f.first, v[i]) { v[i] = it } } } },
        confirmButton = { TextButton({ onOk(v.toList()) }) { Text(t("حفظ", "Save"), color = Gold) } },
        dismissButton = { TextButton(onNo) { Text(t("إلغاء", "Cancel"), color = Gold) } })
}

@Composable fun Confirm(msg: String, onYes: () -> Unit, onNo: () -> Unit) =
    AlertDialog(onDismissRequest = onNo, containerColor = Sf, text = { G(msg) },
        confirmButton = { TextButton(onYes) { Text(t("تأكيد", "Confirm"), color = Gold) } },
        dismissButton = { TextButton(onNo) { Text(t("إلغاء", "Cancel"), color = Gold) } })

@Composable fun Bar(title: String, back: () -> Unit) = Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
    IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Gold) }
    G(title, 20, true, Gold)
}

fun copy(c: Context, s: String) {
    (c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("t", s))
    Toast.makeText(c, "✓", Toast.LENGTH_SHORT).show()
}

data class Entry(val p: Prov, val m: String, val old: Boolean = false) { val key get() = p.id + "|" + m }
data class Att(val name: String, val mime: String, val bytes: ByteArray)

fun short(n: String) = if (n.length > 22) n.take(12) + "…" + n.takeLast(8) else n
fun isVision(m: String) = Regex("llava|vision|vl\\b|-vl|gemma3|gpt-4o|gpt-4\\.1|gpt-5|claude|gemini|pixtral|minicpm|moondream|bakllava|qwen2\\.5vl|llama4", RegexOption.IGNORE_CASE).containsMatchIn(m)

@Composable fun App(act: MainActivity) {
    val dir = if (Store.lang == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr
    var screen by remember { mutableStateOf("chat") }
    var webUrl by remember { mutableStateOf("") }
    BackHandler(screen != "chat") { screen = if (screen == "web") "lib" else "chat" }
    MaterialTheme(colorScheme = darkColorScheme(primary = Gold, onPrimary = Color.Black, background = Color.Black, surface = Sf,
        onSurface = Tx, onBackground = Tx, surfaceVariant = Sf, onSurfaceVariant = Tx)) {
        CompositionLocalProvider(LocalLayoutDirection provides dir) {
            var crash by remember { mutableStateOf(runCatching { java.io.File(act.filesDir, "crash.txt").takeIf { it.exists() }?.readText() }.getOrNull()) }
            crash?.let { c ->
                AlertDialog(onDismissRequest = {}, containerColor = Sf,
                    title = { G(t("انهيار سابق: انسخ النص وأرسله للمطوّر", "Previous crash: copy and send it"), 16, true, Gold) },
                    text = { Column(Modifier.verticalScroll(rememberScrollState())) { SelectionContainer { G(c.take(2500), 11) } } },
                    confirmButton = { TextButton({ copy(act, c) }) { Text(t("نسخ", "Copy"), color = Gold) } },
                    dismissButton = { TextButton({ java.io.File(act.filesDir, "crash.txt").delete(); crash = null }) { Text(t("إغلاق", "Close"), color = Gold) } })
            }
            LaunchedEffect(Unit) { applyAccent(Store.tokens["accent"] ?: "gold") }
            if (Store.askSetup) SetupDialog(act)
            Store.confirm?.let { c ->
                AlertDialog(onDismissRequest = { c.second.complete(false) }, containerColor = Sf,
                    title = { G(t("أمر يحتاج موافقتك", "Command needs your approval"), 18, true, Gold) },
                    text = { Column(Modifier.verticalScroll(rememberScrollState())) { SelectionContainer { G(c.first.take(1200), 13) } } },
                    confirmButton = { TextButton({ c.second.complete(true) }) { Text(t("نفّذ", "Run"), color = Gold) } },
                    dismissButton = { TextButton({ c.second.complete(false) }) { Text(t("إلغاء", "Cancel"), color = Gold) } })
            }
            Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        if (ev.changes.size >= 2) {
                            val z = ev.calculateZoom()
                            if (z != 1f) { UiState.zoom = (UiState.zoom * z).coerceIn(0.6f, 3f); ev.changes.forEach { it.consume() } }
                        }
                    } while (ev.changes.any { it.pressed })
                }
            }) {
                when (screen) {
                    "chat" -> ChatScreen(act) { screen = it }
                    "primary" -> PrimaryScreen { screen = "chat" }
                    "code" -> CodeScreen(act) { screen = "chat" }
                    "agent" -> AgentScreen(act) { screen = "chat" }
                    "talk" -> TalkScreen(act) { screen = "chat" }
                    "preview" -> PreviewScreen(UiState.previewHtml) { screen = "chat" }
                    "term" -> TerminalScreen(act) { screen = "chat" }
                    "mail" -> MailScreen(act) { screen = "chat" }
                    "lib" -> Library(act, { webUrl = it; screen = "web" }) { screen = "chat" }
                    "web" -> WebScreen(webUrl) { screen = "lib" }
                    "add" -> AddScreen(act) { screen = "chat" }
                    "lang" -> LangScreen { screen = "chat" }
                    else -> SettingsScreen(act, { screen = "chat" }, { screen = it })
                }
            }
        }
    }
}

@Composable fun ChatScreen(act: MainActivity, go: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var chat by CurrentChat
    var input by remember { mutableStateOf("") }
    var busy by BusyDelegate
    val atts = remember { mutableStateListOf<Att>() }
    var selKey by remember { mutableStateOf<String?>(Store.selKey ?: (if (Store.autoOn) "AUTO" else if (Store.primaryOn) "PRIMARY" else null)) }
    var pendingHtml by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var gear by remember { mutableStateOf(false) }
    var hist by remember { mutableStateOf(false) }
    var dl by remember { mutableStateOf(false) }
    var attachMenu by remember { mutableStateOf(false) }
    var pendingSend by remember { mutableStateOf(false) }
    Fresh.prepare()
    val entries = Store.provs.flatMap { p -> p.models.map { Entry(p, it) } + p.old.map { Entry(p, it, true) } }
        .filter { !Fresh.stale(it.m) }
        .sortedWith(compareBy<Entry>({ if (it.key == Store.star) 0 else 1 }, { Health.tier(it.key) }, { if (it.old) 1 else 0 })
            .then(Comparator<Entry> { a, b -> cmpVer(Health.verOf(b.m), Health.verOf(a.m)) }))
    val sel = entries.firstOrNull { it.key == selKey } ?: entries.firstOrNull()
    val starE = entries.firstOrNull { it.key == Store.star }
    val cur = if (chat.title.startsWith("🤖")) (starE ?: sel) else sel
    val usePrimary = selKey == "PRIMARY" && Store.primary.isNotBlank()
    val useAuto = selKey == "AUTO"
    LaunchedEffect(selKey) {
        Store.selKey = selKey
        val au = selKey == "AUTO"
        if (Store.autoOn != au) { Store.autoOn = au; Store.saveRecipes() }
        val on = selKey == "PRIMARY"
        if (Store.primaryOn != on) { Store.primaryOn = on; Store.save() }
    }
    val ls = rememberLazyListState()
    val shownCount = chat.msgs.count { it.role != "system" }
    LaunchedEffect(shownCount, busy) { if (shownCount > 0) ls.scrollToItem(shownCount - 1 + (if (busy) 1 else 0)) }

    fun addUris(us: List<Uri>) {
        var n = 0
        us.forEach { u -> runCatching {
            val mime = act.contentResolver.getType(u) ?: ""
            val name = u.lastPathSegment?.substringAfterLast('/') ?: "file"
            val b = act.contentResolver.openInputStream(u)!!.use { it.readBytes() }
            if (b.size <= 8_000_000) { atts.add(Att(name, mime, b)); n++ }
        } }
        if (us.isNotEmpty()) Toast.makeText(act, t("أُضيف $n من ${us.size} ملف", "Added $n of ${us.size} files"), Toast.LENGTH_SHORT).show()
    }
    val pickImages = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(12)) { us -> addUris(us) }
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { us -> addUris(us) }
    var camUri by remember { mutableStateOf<Uri?>(null) }
    val camShot = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) camUri?.let { addUris(listOf(it)) } }
    val stt = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { input = (input + " " + it).trim(); if (Store.voiceChat) pendingSend = true }
    }

    val saveHtml = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { u ->
        if (u != null) runCatching { act.contentResolver.openOutputStream(u)!!.use { it.write(pendingHtml.toByteArray()) } }
            .also { Toast.makeText(act, if (it.isSuccess) "✓" else "✗", Toast.LENGTH_SHORT).show() }
    }

    fun retry(m: Msg) {
        val ix = chat.msgs.indexOfFirst { it === m }
        if (ix < 0) return
        val prevUser = chat.msgs.subList(0, ix).lastOrNull { it.role == "user" && !it.off }
        val ms = chat.msgs.toMutableList()
        ms[ix] = m.copy(off = true)
        if (prevUser != null) {
            val pi = ms.indexOfFirst { it === prevUser }
            if (pi >= 0) ms[pi] = prevUser.copy(off = true)
            input = prevUser.text.substringBefore("\n\n[").trim()
        }
        chat = chat.copy(msgs = ms)
        Store.upsert(chat)
        Toast.makeText(act, t("استُبعد الرد. غيّر النموذج من الأعلى ثم اضغط إرسال.", "Reply excluded. Change the model above, then press send."), Toast.LENGTH_LONG).show()
    }

    fun stop() {
        Api.http.dispatcher.cancelAll()
        Store.job?.cancel()
        busy = false
        chat = chat.copy(msgs = chat.msgs + Msg("assistant", "⚠ " + t("أُوقف الطلب", "Request stopped")), ts = System.currentTimeMillis())
        Store.upsert(chat)
    }

    fun send() {
        var text = input.trim()
        val (expanded, injected) = expandSlash(text)
        text = expanded
        if ((text.isEmpty() && atts.isEmpty()) || busy) return
        val e = cur
        if (!usePrimary && !useAuto && e == null) { Toast.makeText(act, t("أضف مزوداً أولاً من الترس ← الإضافة", "Add a provider first (gear → Add)"), Toast.LENGTH_LONG).show(); return }
        var body = text
        val imgs = mutableListOf<String>()
        var budget = 60000
        val unread = mutableListOf<String>()
        atts.forEach { a ->
            if (a.mime.startsWith("image")) imgs.add("data:" + a.mime.ifBlank { "image/jpeg" } + ";base64," + Base64.encodeToString(a.bytes, Base64.NO_WRAP))
            else {
                val tx = readAttachment(act, a)
                if (tx != null && tx.isNotBlank()) {
                    val cut = tx.take(minOf(20000, budget)); budget -= cut.length
                    body += "\n\n[${a.name}]\n" + cut + (if (cut.length < tx.length) "\n…[" + t("اقتُطع النص لطوله", "text truncated") + "]" else "")
                } else unread.add(a.name)
            }
        }
        if (unread.isNotEmpty()) body += "\n[📎 " + unread.joinToString(", ") + " — " + t("تعذّرت قراءة المحتوى", "content could not be read") + "]"
        val label = body + if (imgs.isNotEmpty()) "\n[🖼 ×${imgs.size}]" else ""
        val h = chat.msgs + Msg("user", label)
        val clean = h.filterNot { it.off || (it.role == "assistant" && it.text.startsWith("⚠")) }
        val withPlugin = if (injected.isBlank()) clean else clean.dropLast(1) + clean.last().copy(text = injected + "\n\n" + clean.last().text)
        val base = if (chat.title.startsWith("🤖") || useAuto) listOf(Msg("system", assistantPrompt())) + withPlugin.filter { it.role != "system" } else withPlugin
        val hCall0 = if (Store.design) base.dropLast(1) + Msg("user", DESIGN_PREFIX + label) else base
        val mem = if (useAuto || chat.title.startsWith("🤖")) Memory.recall(label) else emptyList()
        val hCall = if (mem.isEmpty()) hCall0 else hCall0.dropLast(1) + hCall0.last().copy(text = "[" + t("ملاحظات من ذاكرتي", "Notes from my memory") + "]\n" + mem.joinToString("\n---\n") + "\n\n[" + t("الطلب", "Request") + "]\n" + hCall0.last().text)
        chat = chat.copy(title = chat.title.ifBlank { text.take(30).ifBlank { t("محادثة", "Chat") } }, msgs = h, ts = System.currentTimeMillis())
        Store.upsert(chat)
        input = ""; atts.clear(); busy = true
        val chatId = chat.id
        Bg.begin(act.applicationContext)
        Store.job = Store.appScope.launch {
            var hCall2 = hCall
            var imgs2: List<String> = imgs
            if (imgs.isNotEmpty() && !usePrimary && !useAuto && e != null && !isVision(e.m)) {
                val d = describeImages(act, imgs)
                if (d != null) {
                    imgs2 = emptyList()
                    hCall2 = hCall.dropLast(1) + hCall.last().copy(text = hCall.last().text + "\n\n[" + t("وصف الصورة بواسطة ", "Image described by ") + d.first + "]\n" + d.second.take(4000))
                }
            }
            val taskK = Router.classify(text, imgs.isNotEmpty(), Store.design)
            val callModel: suspend (List<Msg>) -> Result<String> = { msgs ->
                if (useAuto) autoCall(act, msgs, imgs2, taskK) else if (usePrimary) primaryCall(act, msgs, imgs2) else callRoute(act, e!!.p, e.m, msgs, imgs2)
            }
            val toolsOn = Store.toolsOn || chat.title.startsWith("🤖") || useAuto
            val r: Result<String> = if (toolsOn && imgs2.isEmpty()) toolLoop(act, hCall2, callModel) else callModel(hCall2)
            if (!usePrimary && !useAuto && e != null) Health.record(e.p, e.m, r)
            val reply = r.getOrElse { val m = it.message ?: it.toString(); val loc = e != null && !usePrimary && !useAuto && ("127.0.0.1" in e.p.url || "localhost" in e.p.url || e.p.url.startsWith("termux:")); "⚠ \u2066" + (if (e != null && !usePrimary && !useAuto) "[" + e.p.name + "] " else "") + m + "\u2069" + (if (m.contains("timeout", true) || m.contains("timed out", true)) "\n" + (if (loc) t("الخادم المحلي لا يرد: غالباً أندرويد جمّد Termux أو أنهى عمليته. اترك Termux مفتوحاً، وفعّل Wake lock، واستثنه من توفير البطارية.", "Local server not responding: Android probably froze or killed Termux. Keep Termux open, enable Wake lock, exempt it from battery saving.") else t("المزود لم يرد في الوقت المحدد (دقيقتان). النموذج بطيء أو مشغول أو الشبكة ضعيفة: جرّب نموذجاً أسرع (flash أو mini) أو أعد المحاولة.", "The provider did not answer in time (2 min). The model is slow or busy, or the network is weak: try a faster model (flash/mini) or retry.")) else "") + (if (m.contains("unsupported", true)) "\n" + t("هذا النموذج لا يدعم الدردشة النصية (قد يكون نموذج صور أو فيديو أو صوت). اختر نموذج نص من القائمة.", "This model does not support text chat (it may be an image, video or audio model). Pick a text model.") else "") + (if (m.contains("HTTP 5") || m.contains("invalid character")) "\n" + t("هذا عطل من جهة المزود وليس من التطبيق (غالباً مؤقت). جرّب نموذجاً آخر أو أعد المحاولة لاحقاً.", "This is a provider-side failure, not the app (usually temporary). Try another model or retry later.") else "") }
            val base = if (Store.current.id == chatId) Store.current else (Store.chats.firstOrNull { it.id == chatId } ?: run { Store.busy = false; return@launch })
            val upd = base.copy(msgs = base.msgs + Msg("assistant", reply), ts = System.currentTimeMillis())
            if (Store.current.id == chatId) Store.current = upd
            Store.upsert(upd); Store.busy = false
            if (useAuto && r.isSuccess && Store.autoLearn) Memory.autoLearn(text, reply, taskK)
            if (Store.speak && r.isSuccess) act.say(reply)
            if (!Store.visible) Notif.ready(act.applicationContext, reply)
        }
        Store.job?.invokeOnCompletion { Bg.end(act.applicationContext) }
    }

    LaunchedEffect(pendingSend) { if (pendingSend) { pendingSend = false; send() } }
    LaunchedEffect(Store.sttTick) {
        if (Store.voiceChat && Store.sttTick > 0 && !busy && Store.visible)
            stt.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (Store.lang == "ar") "ar" else "en"))
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        // Top bar
        Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                OutlinedButton({ menu = true }, border = BorderStroke(1.dp, Gold)) {
                    val txt = if (useAuto) "🧠 " + t("الموحد", "Unified") else if (usePrimary) "⭐ " + Store.primary else cur?.let { e ->
                        val same = entries.filter { it.m == e.m }
                        (if (e.key == Store.star) "★ " else "") + (if (e.old) "⌛ " else "") + (if (e.p.kind == "termux") "T " else "") + short(e.m) + (if (same.size > 1) " (${same.indexOf(e) + 1})" else "") + (if (isVision(e.m)) " 👁" else "")
                    } ?: t("اختر نموذجاً", "Select model")
                    G(txt, 14, color = Gold, maxLines = 1)
                    Icon(Icons.Default.ArrowDropDown, null, tint = Gold)
                }
            }
            IconButton({
                if (starE == null) Toast.makeText(act, t("اضغط ★ بجانب نموذج في القائمة ليصبح المساعد", "Tap ★ next to a model to make it the assistant"), Toast.LENGTH_LONG).show()
                else chat = Chat(uid(), "🤖 " + t("المساعد", "Assistant"), listOf(Msg("system", assistantPrompt())), System.currentTimeMillis())
            }) { Icon(Icons.Default.SmartToy, null, tint = Gold) }
            IconButton({ Store.design = !Store.design; Toast.makeText(act, if (Store.design) t("وضع التصميم: تشغيل — اطلب صفحة أو تطبيقاً", "Design mode ON — ask for a page or app") else t("وضع التصميم: إيقاف", "Design mode OFF"), Toast.LENGTH_SHORT).show() }) { Icon(Icons.Default.Palette, null, tint = if (Store.design) Color.White else Gold) }
            IconButton({ Store.speak = !Store.speak; Store.save(); if (!Store.speak) act.stopSpeaking() }) { Icon(if (Store.speak) Icons.Default.VolumeUp else Icons.Default.VolumeOff, null, tint = if (Store.speak) Color.White else Gold) }
            IconButton({ go("talk") }) { Icon(Icons.Default.Mic, null, tint = Gold) }
            IconButton({ hist = true }) { Icon(Icons.Default.History, null, tint = Gold) }
            Box {
                IconButton({ gear = true }) { Icon(Icons.Default.Settings, null, tint = Gold) }
                DropdownMenu(gear, { gear = false }, containerColor = Sf) {
                    listOf("primary" to t("النموذج الأساسي", "Primary model"), "code" to t("تعديل الأكواد", "Code editor"), "agent" to t("المتحكم الصوتي", "Voice controller"), "talk" to t("محادثة صوتية", "Voice conversation"), "lib" to t("مكتبتي", "My library"), "add" to t("الإضافة", "Add"), "lang" to t("اللغة", "Language"), "set" to t("الإعدادات", "Settings")).forEach { (k, l) ->
                        DropdownMenuItem(text = { G(l) }, onClick = { gear = false; go(k) })
                    }
                }
            }
        }
        HorizontalDivider(color = Gold.copy(alpha = .4f))
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp), state = ls, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (chat.msgs.none { it.role != "system" }) item {
                Box(Modifier.fillMaxWidth().padding(top = 80.dp), contentAlignment = Alignment.Center) { G("AI+", 56, true, Gold) }
            }
            items(chat.msgs.filter { it.role != "system" }) { m ->
                val me = m.role == "user"
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (me) Arrangement.Start else Arrangement.End) {
                    Box(Modifier.widthIn(max = 520.dp).alpha(if (m.off) .45f else 1f).background(if (me) Sf else Color(0xFF1E1A0C), RoundedCornerShape(12.dp))
                        .border(1.dp, Gold.copy(alpha = if (me) .8f else .3f), RoundedCornerShape(12.dp)).padding(10.dp)) {
                        Column {
                            if (m.off) G("🚫 " + t("مستبعد من سياق النموذج", "Excluded from the model context"), 11, color = Gold)
                            SelectionContainer { G(m.text) }
                            val hz = if (me) null else extractHtml(m.text)
                            if (hz != null) Row {
                                TextButton({ UiState.previewHtml = hz; go("preview") }) { Text(t("معاينة", "Preview"), color = Gold) }
                                TextButton({ pendingHtml = hz; saveHtml.launch("design.html") }) { Text(t("حفظ HTML", "Save HTML"), color = Gold) }
                                TextButton({ copy(act, hz) }) { Text(t("نسخ الكود", "Copy code"), color = Gold) }
                            }
                            Row {
                                TextButton({ copy(act, m.text) }) { Text(t("نسخ", "Copy"), color = Gold, fontSize = fs(12)) }
                                TextButton({
                                    chat = chat.copy(msgs = chat.msgs.map { x -> if (x === m) x.copy(off = !x.off) else x })
                                    Store.upsert(chat)
                                }) { Text(if (m.off) t("↩ تضمين", "↩ Include") else t("🚫 استبعاد", "🚫 Exclude"), color = Gold, fontSize = fs(12)) }
                                if (!me) TextButton({
                                    val ix = chat.msgs.indexOfFirst { it === m }
                                    val q = chat.msgs.subList(0, maxOf(ix, 0)).lastOrNull { it.role == "user" }?.text ?: ""
                                    Memory.add(q.take(80).ifBlank { "note" }, m.text, "chat")
                                    Toast.makeText(act, t("حُفظ في ذاكرتك", "Saved to your memory"), Toast.LENGTH_SHORT).show()
                                }) { Text("💾", color = Gold, fontSize = fs(12)) }
                                if (!me) TextButton({ retry(m) }) { Text(t("↻ بنموذج آخر", "↻ Other model"), color = Gold, fontSize = fs(12)) }
                            }
                        }
                    }
                }
            }
            if (busy) item { G("…", 20, color = Gold) }
        }
        if (atts.isNotEmpty()) Row(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
            atts.toList().forEach { a -> AssistChip({ atts.remove(a) }, label = { Text("📎 " + short(a.name) + " ✕", color = Tx) }, modifier = Modifier.padding(end = 4.dp)) }
        }
        Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                IconButton({ attachMenu = true }) { Icon(Icons.Default.AttachFile, null, tint = Gold) }
                DropdownMenu(attachMenu, { attachMenu = false }, containerColor = Sf) {
                    DropdownMenuItem(text = { G("🖼 " + t("صور (اختيار متعدد)", "Photos (multi-select)"), 14) },
                        onClick = { attachMenu = false; pickImages.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) })
                    DropdownMenuItem(text = { G("📎 " + t("ملفات (اختيار متعدد)", "Files (multi-select)"), 14) },
                        onClick = { attachMenu = false; pickFiles.launch(arrayOf("*/*")) })
                    DropdownMenuItem(text = { G("📷 " + t("التقاط بالكاميرا", "Take a photo"), 14) }, onClick = {
                        attachMenu = false
                        val f = java.io.File(act.cacheDir, "cam_" + System.currentTimeMillis() + ".jpg")
                        val u = androidx.core.content.FileProvider.getUriForFile(act, act.packageName + ".fp", f)
                        camUri = u; camShot.launch(u)
                    })
                    if (atts.isNotEmpty()) DropdownMenuItem(text = { G("🗑 " + t("مسح كل المرفقات", "Clear all attachments") + " (" + atts.size + ")", 14) },
                        onClick = { attachMenu = false; atts.clear() })
                }
            }
            IconButton({
                stt.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (Store.lang == "ar") "ar" else "en"))
            }) { Icon(Icons.Default.Mic, null, tint = Gold) }
            OutlinedTextField(input, { input = it }, Modifier.weight(1f), maxLines = 5,
                placeholder = { Text(t("اكتب رسالتك…", "Type a message…")) },
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Gold, unfocusedBorderColor = Gold.copy(alpha = .5f), focusedTextColor = Tx, unfocusedTextColor = Tx, cursorColor = Gold))
            IconButton({ if (busy) stop() else send() }) { Icon(if (busy) Icons.Default.Stop else Icons.AutoMirrored.Filled.Send, null, tint = Gold) }
        }
    }

    if (menu) {
        var q by remember { mutableStateOf("") }
        val counts = remember(entries) { entries.groupingBy { it.m }.eachCount() }
        val shownE = entries.filter { q.isBlank() || it.m.contains(q, true) || it.p.name.contains(q, true) }
        AlertDialog(onDismissRequest = { menu = false }, containerColor = Sf,
            title = { G(t("اختر النموذج", "Select model") + " (${entries.size})", 18, true, Gold) },
            text = { Column {
                F(t("بحث", "Search"), q) { q = it }
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    if (q.isBlank()) item {
                        TextButton({ selKey = "AUTO"; menu = false }) { G("🧠 " + t("الذكاء الموحد: مساعدك الشخصي (أفضل نموذج + أدوات + ذاكرة)", "Unified AI: your personal assistant (best model + tools + memory)"), 14, true, Gold) }
                    }
                    if (Store.primary.isNotBlank() && q.isBlank()) item {
                        TextButton({ selKey = "PRIMARY"; menu = false }) { G("⭐ " + t("الأساسي: ", "Primary: ") + Store.primary + " (" + routesFor(Store.primary).count { enabledRoute(it) } + ")", 14, true, Gold) }
                    }
                    item { TextButton({ menu = false; go("primary") }) { G("⚙ " + t("إعداد النموذج الأساسي", "Primary model settings"), 13) } }
                    itemsIndexed(shownE) { ix, e ->
                        val n = counts[e.m] ?: 1
                        val idx = if (n > 1) entries.filter { it.m == e.m }.indexOf(e) + 1 else 0
                        val tr = Health.tier(e.key)
                        Column {
                            if (ix == 0 || Health.tier(shownE[ix - 1].key) != tr)
                                G(when (tr) { 0 -> t("✓ تعمل", "✓ Working"); 1 -> t("◌ لم تُجرَّب", "◌ Untested"); else -> t("⛔ غير صالحة الآن", "⛔ Unusable now") }, 13, true, Gold, Modifier.padding(top = 6.dp))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            TextButton({ selKey = e.key; menu = false }, Modifier.weight(1f)) {
                                G((if (e.key == Store.star) "★ " else "") + (if (e.old) "⌛ " else "") + (if (e.p.kind == "termux") "T  " else "") + short(e.m) + (if (n > 1) "  ($idx) ${short(e.p.name)}" else "") + (if (isVision(e.m)) "  👁" else ""), 14, maxLines = 2)
                            }
                            IconButton({ Store.star = if (Store.star == e.key) null else e.key; Store.save() }) { Icon(if (Store.star == e.key) Icons.Default.Star else Icons.Default.StarBorder, null, tint = Gold) }
                            IconButton({ Store.hideModel(e.p.id, e.m) }) { Icon(Icons.Default.Delete, null, tint = Gold) }
                        }
                            if (tr == 2) G(Health.reasonShort(e.key), 11, color = Gold.copy(alpha = .7f))
                        }
                    }
                }
            } },
            confirmButton = { TextButton({ menu = false; dl = true }) { Text("⬇ " + t("تنزيل نموذج جديد", "Download new model"), color = Gold) } },
            dismissButton = { TextButton({ menu = false }) { Text(t("إغلاق", "Close"), color = Gold) } })
    }

    if (dl) Ask(t("تنزيل نموذج (Ollama عبر Termux)", "Download model (Ollama via Termux)"), listOf(t("اسم النموذج مثل llama3.2", "Model e.g. llama3.2") to ""),
        { v -> dl = false; val n = v[0].trim().filter { it.isLetterOrDigit() || it in ".:_-/" }
            if (n.isNotEmpty()) Toast.makeText(act, if (Termux.run(act, Termux.START + "; sleep 2; ollama pull $n")) t("بدأ التنزيل في Termux، حدّث القائمة من الإضافة ← جلب من Termux", "Download started; refresh via Add → Termux") else t("تعذّر الوصول إلى Termux", "Cannot reach Termux"), Toast.LENGTH_LONG).show() },
        { dl = false })

    if (hist) {
        var q by remember { mutableStateOf("") }
        var ren by remember { mutableStateOf<Chat?>(null) }
        var del by remember { mutableStateOf<Chat?>(null) }
        AlertDialog(onDismissRequest = { hist = false }, containerColor = Sf, title = { G(t("سجل الدردشة", "Chat history"), 18, true, Gold) },
            text = { Column {
                F(t("بحث", "Search"), q) { q = it }
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(Store.chats.sortedByDescending { it.ts }.filter { q.isBlank() || it.title.contains(q, true) || it.msgs.any { m -> m.text.contains(q, true) } }) { c ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            TextButton({ chat = c; hist = false }, Modifier.weight(1f)) { G(c.title.ifBlank { "…" }, 14) }
                            IconButton({ ren = c }) { Icon(Icons.Default.Edit, null, tint = Gold) }
                            IconButton({ del = c }) { Icon(Icons.Default.Delete, null, tint = Gold) }
                        }
                    }
                }
            } },
            confirmButton = { TextButton({ chat = Chat(uid(), "", emptyList(), System.currentTimeMillis()); hist = false }) { Text("+ " + t("محادثة جديدة", "New chat"), color = Gold) } },
            dismissButton = { TextButton({ hist = false }) { Text(t("إغلاق", "Close"), color = Gold) } })
        ren?.let { c -> Ask(t("تسمية", "Rename"), listOf(t("الاسم", "Name") to c.title), { v -> val n = c.copy(title = v[0]); Store.upsert(n); if (chat.id == c.id) chat = n; ren = null }, { ren = null }) }
        del?.let { c -> Confirm(t("حذف هذه المحادثة؟", "Delete this chat?"), { Store.chats.remove(c); Store.save(); if (chat.id == c.id) chat = Chat(uid(), "", emptyList(), System.currentTimeMillis()); del = null }, { del = null }) }
    }
}

@Composable fun Library(act: MainActivity, openWeb: (String) -> Unit, back: () -> Unit) {
    val scope = rememberCoroutineScope()
    var editP by remember { mutableStateOf<Prov?>(null) }
    var editT by remember { mutableStateOf<Tool?>(null) }
    var delP by remember { mutableStateOf<Prov?>(null) }
    var delT by remember { mutableStateOf<Tool?>(null) }
    var clear by remember { mutableStateOf(false) }
    var addP by remember { mutableStateOf(false) }
    var addT by remember { mutableStateOf(false) }
    var delTermuxTools by remember { mutableStateOf(false) }
    var keysP by remember { mutableStateOf<Prov?>(null) }
    keysP?.let { KeysDialog(it) { keysP = null } }
    val imp = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) scope.launch {
            val txt = withContext(Dispatchers.IO) { runCatching { act.contentResolver.openInputStream(u)!!.use { String(it.readBytes()) } }.getOrDefault("") }
            val n = Store.importText(txt)
            Toast.makeText(act, t("تمت إضافة $n عنصراً", "$n items added"), Toast.LENGTH_SHORT).show()
            Store.provs.toList().filter { it.models.isEmpty() }.forEach { p ->
                val ms = withContext(Dispatchers.IO) { runCatching { Api.models(p) }.getOrNull() }
                if (ms != null) { val i = Store.provs.indexOfFirst { it.id == p.id }; if (i >= 0) Store.provs[i] = Store.merge(p, ms) }
            }
            Store.save()
        }
    }
    val exp = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u ->
        if (u != null) runCatching { act.contentResolver.openOutputStream(u)!!.use { it.write(Store.exportJson().toByteArray()) } }
            .also { Toast.makeText(act, if (it.isSuccess) "✓" else "✗", Toast.LENGTH_SHORT).show() }
    }
    Column(Modifier.fillMaxSize()) {
        Bar(t("مكتبتي", "My library"), back)
        Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GBtn(t("استيراد", "Import"), Modifier.weight(1f)) { imp.launch(arrayOf("*/*")) }
            GBtn(t("تصدير", "Export"), Modifier.weight(1f)) { exp.launch("ai-termux-library.json") }
            GBtn(t("مسح الكل", "Clear all"), Modifier.weight(1f)) { clear = true }
        }
        LazyColumn(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { G(t("المزودون", "Providers"), 17, true, Gold, Modifier.weight(1f)); GBtn("+ " + t("إضافة مزود خدمة", "Add provider")) { addP = true } } }
            items(Store.provs.toList()) { p ->
                Column(Modifier.fillMaxWidth().border(1.dp, Gold.copy(alpha = .5f), RoundedCornerShape(10.dp)).padding(8.dp)) {
                    Column {
                        G(p.name + (if (p.kind == "termux") "  [T]" else "") + (if (Store.essential(p)) "  ⚡" else ""), 16, true)
                        G(p.url, 13); G("🔑 " + p.key + (KeyPool.all(p).size.let { if (it > 1) "  (+${it - 1} " + t("مفتاح إضافي", "extra key") + (if (it > 2) "s" else "") + ")" else "" }), 13)
                        G(t("النماذج: ", "Models: ") + p.models.size + (if (p.old.isNotEmpty()) " (+${p.old.size} ⌛)" else ""), 12, color = Gold)
                        if (p.start.isNotBlank()) G("▶ " + p.start, 12)
                    }
                    Row {
                        IconButton({ copy(act, "${p.name}\n${p.url}\n${p.key}") }) { Icon(Icons.Default.ContentCopy, null, tint = Gold) }
                        IconButton({ editP = p }) { Icon(Icons.Default.Edit, null, tint = Gold) }
                        if (p.kind != "termux" && p.kind != "claudecode" && p.kind != "opencode" && p.kind != "kilo" && p.kind != "dify")
                            IconButton({ keysP = p }) { Icon(Icons.Default.VpnKey, null, tint = Gold) }
                        IconButton({ scope.launch {
                            val ms = if (p.kind == "opencode") opencodeModels(act) else withContext(Dispatchers.IO) { runCatching { Api.ensure(act, p); Api.models(p) }.getOrNull() }
                            if (ms != null) { val i = Store.provs.indexOfFirst { it.id == p.id }; if (i >= 0) Store.provs[i] = Store.merge(p, ms); Store.save() }
                            else Toast.makeText(act, "✗", Toast.LENGTH_SHORT).show() } }) { Icon(Icons.Default.Refresh, null, tint = Gold) }
                        IconButton({ delP = p }) { Icon(Icons.Default.Delete, null, tint = Gold) }
                        IconButton({ addP = true }) { Icon(Icons.Default.Add, null, tint = Gold) }
                    }
                }
            }
            item { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { G(t("الأدوات", "Tools"), 17, true, Gold, Modifier.weight(1f)); GBtn("+ " + t("إضافة أداة", "Add tool")) { addT = true } } }
            item { if (Store.tools.any { it.url.startsWith("termux:") }) GBtn(t("حذف أدوات Termux المفهرسة", "Remove indexed Termux tools") + " (" + Store.tools.count { it.url.startsWith("termux:") } + ")") { delTermuxTools = true } }
            items(Store.tools.toList()) { x ->
                Column(Modifier.fillMaxWidth().border(1.dp, Gold.copy(alpha = .5f), RoundedCornerShape(10.dp)).padding(8.dp)) {
                    Column { G(x.name, 16, true); G(x.url, 13); G("🔑 " + x.key, 13) }
                    Row {
                        IconButton({ copy(act, "${x.name}\n${x.url}\n${x.key}") }) { Icon(Icons.Default.ContentCopy, null, tint = Gold) }
                        IconButton({ editT = x }) { Icon(Icons.Default.Edit, null, tint = Gold) }
                        IconButton({ delT = x }) { Icon(Icons.Default.Delete, null, tint = Gold) }
                        IconButton({ addT = true }) { Icon(Icons.Default.Add, null, tint = Gold) }
                        if (x.url.startsWith("http")) IconButton({ openWeb(x.url) }) { Icon(Icons.Default.OpenInBrowser, null, tint = Gold) }
                    }
                }
            }
        }
    }
    if (addP) Ask(t("إضافة مزود خدمة", "Add provider"), listOf(t("الاسم", "Name") to "", "URL" to "", t("المفتاح (اختياري)", "Key (optional)") to ""),
        { v -> addP = false; scope.launch { Toast.makeText(act, addProvider(v[0], v[1], v[2]), Toast.LENGTH_LONG).show() } }, { addP = false })
    if (addT) Ask(t("إضافة أداة", "Add tool"), listOf(t("الاسم", "Name") to "", "URL" to "", t("كلمة المرور (اختياري)", "Password (optional)") to ""),
        { v -> if (v[1].isNotBlank()) { Store.tools.add(Tool(uid(), v[0].ifBlank { Store.hostOf(v[1]) }, v[1].trim(), v[2].trim())); Store.save() }; addT = false }, { addT = false })
    editP?.let { p -> Ask(t("تعديل", "Edit"), listOf(t("الاسم", "Name") to p.name, "URL" to p.url, t("المفتاح", "Key") to p.key, t("أمر التشغيل (اختياري)", "Start command (optional)") to p.start),
        { v -> val i = Store.provs.indexOfFirst { it.id == p.id }; if (i >= 0) Store.provs[i] = p.copy(name = v[0], url = v[1], key = v[2], start = v[3]).also { Store.provState.remove(p.id) }; Store.save(); editP = null }, { editP = null }) }
    editT?.let { x -> Ask(t("تعديل", "Edit"), listOf(t("الاسم", "Name") to x.name, "URL" to x.url, t("المفتاح", "Key") to x.key),
        { v -> val i = Store.tools.indexOfFirst { it.id == x.id }; if (i >= 0) Store.tools[i] = x.copy(name = v[0], url = v[1], key = v[2]); Store.save(); editT = null }, { editT = null }) }
    delP?.let { p -> Confirm(t("حذف ${p.name}؟", "Delete ${p.name}?"), { Store.provs.remove(p); Store.save(); delP = null }, { delP = null }) }
    delT?.let { x -> Confirm(t("حذف ${x.name}؟", "Delete ${x.name}?"), { Store.tools.remove(x); Store.save(); delT = null }, { delT = null }) }
    if (delTermuxTools) Confirm(t("حذف كل أدوات Termux المفهرسة؟", "Remove all indexed Termux tools?"), { Store.tools.removeAll { it.url.startsWith("termux:") }; Store.save(); delTermuxTools = false }, { delTermuxTools = false })
    if (clear) Confirm(t("مسح كل المزودين والأدوات؟", "Clear all providers and tools?"), { Store.clearLibrary(); clear = false }, { clear = false })
}

@Composable fun Sec(title: String, content: @Composable ColumnScope.() -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).border(1.dp, Gold.copy(alpha = .6f), RoundedCornerShape(10.dp)).padding(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            G(title, 17, true, Gold, Modifier.weight(1f))
            GBtn((if (open) "▲ " + t("إغلاق", "Close") else "▼ " + t("فتح", "Open"))) { open = !open }
        }
        if (open) content()
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable fun AddScreen(act: MainActivity, back: () -> Unit) {
    val scope = rememberCoroutineScope()
    fun toast(s: String) = Toast.makeText(act, s, Toast.LENGTH_LONG).show()
    fun runCli(label: String, cmd: String, ms: Long = 1200000, native: Boolean = false) {
        toast(label + "…")
        scope.launch {
            val r = InstallLock.mutex.withLock { Termux.execWait(act, if (native) cmd else Termux.ub(cmd), ms) }
            toast(if (r == null) t("لا رد من Termux", "No reply from Termux") else (if (r.first == 0) "✓ " else "✗ ") + r.second.takeLast(200))
        }
    }
    var addTool by remember { mutableStateOf(false) }
    if (addTool) AddToolDialog(act) { addTool = false }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Bar(t("الإضافة", "Add"), back)
        Column(Modifier.padding(horizontal = 10.dp)) {
            GBtn(t("ربط الجميع وتحديث كل النماذج", "Link all & refresh all models"), Modifier.fillMaxWidth()) {
                scope.launch {
                    toast(t("جارٍ التشغيل والتحديث… قد يستغرق دقائق", "Starting and refreshing… may take minutes"))
                    toast(linkAll(act))
                }
            }
            // 1) Provider
            Sec(t("ربط من مزود", "Connect provider")) {
                var n by remember { mutableStateOf("") }; var u by remember { mutableStateOf("") }; var k by remember { mutableStateOf("") }
                G(t("اختر مزوداً لتعبئة الاسم والرابط الصحيحين، ثم الصق مفتاحك:", "Pick a provider to fill the correct name and URL, then paste your key:"), 13)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "CometAPI" to "https://api.cometapi.com/v1",
                        "Dify" to "https://api.dify.ai/v1",
                        "NVIDIA" to "https://integrate.api.nvidia.com/v1",
                        "Dahl" to "https://inference.dahl.global/v1",
                        "OpenTyphoon" to "https://api.opentyphoon.ai/v1",
                        "Groq" to "https://api.groq.com/openai/v1",
                        "OpenRouter" to "https://openrouter.ai/api/v1",
                        "Gemini" to "https://generativelanguage.googleapis.com/v1beta/openai",
                        "HuggingFace" to "https://router.huggingface.co/v1",
                        "OpenAI" to "https://api.openai.com/v1",
                        "Mistral" to "https://api.mistral.ai/v1",
                    ).forEach { (pn, pu) ->
                        OutlinedButton({ n = pn; u = pu }, border = BorderStroke(1.dp, Gold), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) { Text(pn, color = Gold, fontSize = fs(13)) }
                    }
                }
                F(t("الاسم", "Name"), n) { n = it }; F("URL", u) { u = it }; F(t("كلمة المرور / المفتاح (اختياري)", "Key (optional)"), k, true) { k = it }
                GBtn(t("اختبار وإضافة (المجاني فقط)", "Test & add (free only)")) {
                    val kind = Store.classify(u).let { if (it == "tool") "openai" else it }
                    val p = Prov(uid(), n.ifBlank { Store.hostOf(u) }, u.trim(), k.trim(), kind, emptyList(), emptyList(), true)
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { runCatching { Api.models(p) } }
                        r.onSuccess { all -> val ms = all.filter { it.endsWith(":free") }; Store.provs.add(p.copy(models = ms)); Store.save(); toast("✓ ${ms.size} " + t("نموذج مجاني", "free models")); n = ""; u = ""; k = "" }
                            .onFailure { toast("✗ " + it.message) }
                    }
                }
                GBtn(t("اختبار وإضافة", "Test & add")) {
                    val kind = Store.classify(u).let { if (it == "tool") "openai" else it }
                    val p = Prov(uid(), n.ifBlank { Store.hostOf(u) }, u.trim(), k.trim(), kind, emptyList())
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { runCatching { Api.models(p) } }
                        r.onSuccess { Store.provs.add(p.copy(models = it)); Store.save(); toast("✓ ${it.size} " + t("نموذج", "models")); n = ""; u = ""; k = ""; scope.launch { val lm = linkAutoPush(p); if (lm.isNotBlank()) toast(lm.trim()) } }
                            .onFailure { toast("✗ " + it.message) }
                    }
                }
            }
            // 2) Termux
            Sec(t("جلب من Termux", "Fetch from Termux")) {
                var scanOut by remember { mutableStateOf<String?>(null) }
                scanOut?.let { o ->
                    AlertDialog(onDismissRequest = { scanOut = null }, containerColor = Sf,
                        title = { G(t("ما يعمل في Termux", "Running in Termux"), 18, true, Gold) },
                        text = { Column(Modifier.verticalScroll(rememberScrollState())) { SelectionContainer { G(o, 14) } } },
                        confirmButton = { TextButton({ scanOut = null }) { Text(t("إغلاق", "Close"), color = Gold) } })
                }
                GBtn(t("فحص كل ما يعمل في Termux وحفظه في المكتبة", "Scan everything running in Termux & save it")) {
                    scope.launch {
                        scanOut = t("جارٍ الفحص…", "Scanning…")
                        val r = scanLocal(act)
                        scanOut = if (r.isEmpty()) t("لم أجد خادماً يعمل الآن. شغّل الأداة في Termux ثم أعد الفحص.", "No running server found. Start the tool in Termux and scan again.") else r.joinToString("\n")
                    }
                }
                G(t("أو أدخل رابطاً يدوياً:", "Or enter a URL manually:"), 13)
                var u by remember { mutableStateOf("http://127.0.0.1:11434") }; var k by remember { mutableStateOf("") }
                F("URL", u) { u = it }; F(t("كلمة المرور (اختياري)", "Password (optional)"), k, true) { k = it }
                GBtn(t("تشغيل وجلب النماذج", "Start & fetch models")) {
                    scope.launch {
                        toast(t("جارٍ التشغيل والجلب…", "Starting and fetching…"))
                        val url = u.trim().trimEnd('/')
                        val p = Prov(uid(), "Ollama " + Store.hostOf(url), url, k.trim(), "termux", emptyList())
                        withContext(Dispatchers.IO) { Api.ensure(act, p) }
                        val http = withContext(Dispatchers.IO) { runCatching { Api.models(p) } }
                        var ms = http.getOrNull()
                        var err = http.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName } ?: ""
                        if (ms == null) {
                            val r = Termux.execWait(act, "ollama list 2>&1 | tail -n +2 | awk '{print \$1}'")
                            if (r != null && r.first == 0) ms = r.second.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.contains(' ') }
                            else err += "\nTermux: " + (r?.second ?: t("لا رد (تحقق من الصلاحية)", "no reply (check permission)"))
                        }
                        if (ms != null) {
                            val i = Store.provs.indexOfFirst { it.url == p.url }
                            if (i >= 0) Store.provs[i] = Store.merge(Store.provs[i], ms) else Store.provs.add(Store.merge(p, ms))
                            Store.save(); toast("✓ ${ms.size} " + t("نموذج", "models"))
                        } else toast("✗ " + err + "\n" + t("تأكد من تفعيل allow-external-apps (الإعدادات)", "Check allow-external-apps (Settings)"))
                    }
                }
            }
            // 3) Tools
            Sec(t("إضافة أداة", "Add a tool")) {
                G(t("الأدوات المُدارة: FreeLLMAPI وOmniRoute وKilo (من قسم أدوات CLI). أضف أي أداة أخرى برابطها وأمر تشغيلها.", "Managed tools: FreeLLMAPI, OmniRoute and Kilo (CLI tools section). Add any other tool with its URL and start command."), 13)
                GBtn("+ " + t("إضافة أداة", "Add tool")) { addTool = true }
                GBtn(t("جلب أدوات من Termux (بلا تكرار)", "Fetch tools from Termux (no duplicates)"), Modifier.padding(top = 4.dp)) { Store.appScope.launch { toast(t("جارٍ الجلب…", "Fetching…")); toast(fetchTermuxTools(act)) } }
            }
            // CLI tools
            Sec(t("أدوات CLI (تثبيت وتحديث وتشغيل)", "CLI tools (install, update, run)")) {
                G(t("تعمل داخل Ubuntu في Termux، وقد يستغرق التثبيت دقائق. التشغيل التفاعلي ينسخ الأمر ويفتح Termux لتلصقه.", "They run inside Ubuntu in Termux; installing may take minutes. Interactive run copies the command and opens Termux for you to paste."), 13)
                GBtn("+ " + t("إضافة أداة", "Add tool")) { addTool = true }
                GBtn(t("تجهيز Ubuntu وبيئة proot-distro", "Prepare Ubuntu & proot-distro"), Modifier.padding(top = 4.dp)) {
                    runCli(t("جارٍ تجهيز Ubuntu", "Preparing Ubuntu"), "pkg install -y proot-distro && (proot-distro login ubuntu -- true 2>/dev/null || proot-distro install ubuntu)", 2400000, true)
                }
                GBtn(t("تثبيت الجميع (بالتتابع)", "Install all (in order)")) { scope.launch { toast(installAllCli(act)) } }
                CLIS.forEach { c ->
                    Column(Modifier.padding(top = 10.dp)) {
                        G(c.name + (if (c.chat) "  ✓ " + t("دردشة داخل التطبيق", "in-app chat") else if (c.gateway.isNotEmpty()) "  ⇄ " + t("بوابة: تُضاف مزوداً", "gateway: add as provider") else "  — " + t("تفاعلي فقط", "interactive only")), 15, true)
                        FlowRow(Modifier.fillMaxWidth()) {
                            TextButton({ runCli(t("جارٍ تثبيت ", "Installing ") + c.name, c.install, 1200000, c.native) }) { Text(t("تثبيت", "Install"), color = Gold) }
                            TextButton({ runCli(t("جارٍ تحديث ", "Updating ") + c.name, c.update, 1200000, c.native) }) { Text(t("تحديث", "Update"), color = Gold) }
                            TextButton({ runCli(c.name, c.version, 180000, c.native) }) { Text(t("الإصدار", "Version"), color = Gold) }
                            TextButton({ openTermuxWith(act, if (c.native) c.launch else Termux.ub("export PATH=/usr/local/bin:/root/.local/bin:\$PATH; mkdir -p ~/project; cd ~/project; " + c.launch)) }) { Text(t("تشغيل", "Run"), color = Gold) }
                            if (c.chat || c.gateway.isNotEmpty()) TextButton({ scope.launch { toast(t("جارٍ الربط…", "Linking…")); toast(linkCli(act, c)) } }) { Text(t("ربط بالتطبيق", "Link to app"), color = Gold, fontWeight = FontWeight.Bold) }
                            if (c.gateway.isNotEmpty()) {
                                TextButton({ Termux.run(act, c.start); toast(t("بدأ تشغيل الخادم… انتظر قليلاً", "Server starting… wait a moment")) }) { Text(t("تشغيل الخادم", "Start server"), color = Gold) }
                                TextButton({ if (c.name == "FreeLLMAPI") Store.appScope.launch { openFreeDashboard(act) } else runCatching { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(c.dash))) } }) { Text(t("لوحة التحكم", "Dashboard"), color = Gold) }
                                if (c.name == "OmniRoute") TextButton({ scope.launch { toast(t("جارٍ الربط…", "Linking…")); toast(linkClaudeOmni(act)) } }) { Text(t("Claude Code عبر OmniRoute", "Claude Code via OmniRoute"), color = Gold, fontWeight = FontWeight.Bold) }
                                TextButton({ scope.launch { toast(addGateway(act, c)) } }) { Text(t("إضافة كمزود", "Add as provider"), color = Gold) }
                            }
                            if (c.name == "OpenCode") TextButton({ scope.launch {
                                toast(t("جارٍ جلب النماذج…", "Fetching models…"))
                                val ms = opencodeModels(act)
                                if (ms == null || ms.isEmpty()) toast("✗ " + t("لا نماذج: ثبّت OpenCode ثم اربط مزوداً داخله", "No models: install OpenCode and connect a provider in it"))
                                else {
                                    val i = Store.provs.indexOfFirst { it.kind == "opencode" }
                                    if (i >= 0) Store.provs[i] = Store.merge(Store.provs[i], ms)
                                    else Store.provs.add(Store.merge(Prov(uid(), "OpenCode", "termux:opencode", "", "opencode", emptyList()), ms))
                                    Store.save(); toast("✓ ${ms.size}")
                                }
                            } }) { Text(t("جلب النماذج", "Fetch models"), color = Gold) }
                        }
                    }
                }
            }
            // 4) Sites (account-level tokens)
            Sec(t("ربط المواقع (بحسابي)", "Connect sites (my account)")) {
                G(t("الصق رمز الوصول الشخصي لحسابك (وليس لمشروع معين). يُحفظ في التطبيق ويظهر كاملاً.", "Paste your account-level personal access token (not tied to one project). Saved in the app, shown in full."), 13)
                listOf(
                    Triple("github", "GitHub (GitHub Models)", "https://github.com/settings/personal-access-tokens/new"),
                    Triple("supabase", "Supabase (" + t("كل مشاريعك", "all your projects") + ")", "https://supabase.com/dashboard/account/tokens"),
                    Triple("google", "Google (Gemini)", "https://aistudio.google.com/apikey"),
                ).forEach { (id, label, page) ->
                    var tk by remember { mutableStateOf(Store.tokens[id] ?: "") }
                    Column(Modifier.padding(top = 8.dp)) {
                        G(label + if (Store.tokens[id] != null) "  ✓" else "", 16, true)
                        F(t("رمز الحساب", "Account token"), tk) { tk = it }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            GBtn(t("فتح صفحة الرمز", "Open token page")) { runCatching { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(page))) } }
                            GBtn(t("ربط", "Link")) { scope.launch { toast(linkSite(act, id, tk.trim())) } }
                            if (Store.tokens[id] != null) GBtn(t("فصل", "Unlink")) { Store.tokens.remove(id); tk = ""; Store.save() }
                        }
                    }
                }
            }
        }
    }
}

@Composable fun LangScreen(back: () -> Unit) = Column(Modifier.fillMaxSize()) {
    Bar(t("اللغة", "Language"), back)
    listOf("ar" to "العربية", "en" to "English").forEach { (k, l) ->
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(Store.lang == k, { Store.lang = k; Store.save() }, colors = RadioButtonDefaults.colors(selectedColor = Gold, unselectedColor = Gold))
            G(l, 18)
        }
    }
}

@Composable fun SettingsScreen(act: MainActivity, back: () -> Unit, go: (String) -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var add by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var diag by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Bar(t("الإعدادات", "Settings"), back)
        Column(Modifier.padding(horizontal = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { G(t("قراءة الردود صوتياً", "Read replies aloud"), 16, modifier = Modifier.weight(1f))
                Switch(Store.speak, { Store.speak = it; Store.save() }, colors = SwitchDefaults.colors(checkedTrackColor = Gold, checkedThumbColor = Color.Black)) }
            Row(verticalAlignment = Alignment.CenterVertically) { G(t("تشغيل Ollama تلقائياً عند فتح التطبيق", "Auto-start Ollama on launch"), 16, modifier = Modifier.weight(1f))
                Switch(Store.autoOllama, { Store.autoOllama = it; Store.save() }, colors = SwitchDefaults.colors(checkedTrackColor = Gold, checkedThumbColor = Color.Black)) }
            G(t("عناوين Ollama", "Ollama addresses"), 17, true, Gold, Modifier.padding(top = 12.dp))
            Store.hosts.toList().forEach { h ->
                Row(verticalAlignment = Alignment.CenterVertically) { G(h, 15, modifier = Modifier.weight(1f))
                    IconButton({ Store.hosts.remove(h); Store.save() }) { Icon(Icons.Default.Delete, null, tint = Gold) } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GBtn("+ " + t("عنوان", "Address")) { add = true }
                GBtn(t("فحص", "Check")) { scope.launch { status = withContext(Dispatchers.IO) { Store.hosts.joinToString("\n") { (if (Api.alive(it)) "✓ " else "✗ ") + it } } } }
                GBtn(t("تشغيل الآن", "Start now")) { Termux.run(act, Termux.START) }
            }
            if (status.isNotBlank()) G(status, 14, modifier = Modifier.padding(top = 6.dp))
            GBtn(t("تشغيل الأساسيات الآن (Ollama وFreeLLMAPI وOmniRoute)", "Start essentials now (Ollama, FreeLLMAPI, OmniRoute)"), Modifier.padding(top = 6.dp)) {
                Store.appScope.launch { diag = t("جارٍ التشغيل… قد يستغرق دقيقتين أو أكثر", "Starting… may take 2+ minutes"); diag = startEssentials(act) }
            }
            GBtn(t("فحص الاتصال بـ Termux والأدوات", "Check Termux & tools connection")) {
                scope.launch { diag = t("جارٍ الفحص…", "Checking…"); diag = diagnose(act) }
            }
            GBtn(t("استرجاع النماذج المحذوفة (${Store.hidden.size})", "Restore deleted models (${Store.hidden.size})")) { Store.hidden.clear(); Store.save() }
            PermissionsCard(act)
            EnvCard(act, { diag = it }, go)
            MailCard(act, { diag = it }, go)
            Mail2Card(act) { diag = it }
            BrainCard(act) { diag = it }
            SecCard(act) { diag = it }
            ReleasesCard(act) { diag = it }
            SelfMapCard(act) { diag = it }
            SemsemCard(act) { diag = it }
            BrowserCard(act) { diag = it }
            SelfAdminCard(act) { diag = it }
            MediaCard(act) { diag = it }
            VideoStudioCard(act) { diag = it }
            KeyGuardCard(act) { diag = it }
            ArtexCard(act) { diag = it }
            PentestCard(act) { diag = it }
            ScopeCard(act) { diag = it }
            SkillsCard(act) { diag = it }
            ApkCard(act) { diag = it }
            VoiceCard(act)
            CloudCards(act) { diag = it }
            RouterCard()
            ToolsCard(act) { diag = it }
            RaptorCard(act) { diag = it }
            StorageCard(act) { diag = it }
            TodosPluginsCard(act) { diag = it }
            SaqlCard(act) { diag = it }
            AdbCard(act) { diag = it }
            AppearanceCard()
            SetupCards(act) { diag = it }
            G(t("الوضع الموحد (المنفذ 3001)", "Unified mode (port 3001)"), 17, true, Gold, Modifier.padding(top = 16.dp))
            G(t("يعمل FreeLLMAPI وحده تلقائياً عند فتح التطبيق. أضف Ollama وOmniRoute وأي أداة كـ«نقطة نهاية OpenAI مخصصة» في لوحته، فتظهر كلها عبر 3001 ولا يعمل في Termux غير خادم واحد. ويُشغَّل Ollama تلقائياً فقط عند استخدام أحد نماذجه.", "Only FreeLLMAPI starts automatically. Add Ollama, OmniRoute and any tool as a custom OpenAI-compatible endpoint in its dashboard, so everything appears through 3001 and only one server runs in Termux. Ollama starts only when one of its models is used."), 13)
            GBtn(t("نسخ رابط Ollama", "Copy Ollama URL"), Modifier.padding(top = 4.dp)) { copy(act, "http://127.0.0.1:11434/v1") }
            GBtn(t("نسخ رابط OmniRoute", "Copy OmniRoute URL"), Modifier.padding(top = 4.dp)) { copy(act, "http://127.0.0.1:20128/v1") }
            GBtn(t("فتح لوحة FreeLLMAPI", "Open FreeLLMAPI dashboard"), Modifier.padding(top = 4.dp)) { Store.appScope.launch { openFreeDashboard(act) } }
            Fresh.prepare()
            G(t("النماذج الجديدة فقط", "Newest models only"), 17, true, Gold, Modifier.padding(top = 16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                G(t("إخفاء النماذج القديمة تلقائياً", "Auto-hide older models"), 15, modifier = Modifier.weight(1f))
                Switch(Store.hideOld, { Store.hideOld = it; Store.save() }, colors = SwitchDefaults.colors(checkedTrackColor = Gold, checkedThumbColor = Color.Black))
            }
            G(t("أقل رقم جيل يبقى ظاهراً لكل عائلة (فارغ = الأحدث تلقائياً). النماذج التي لا يُعرف جيلها تبقى ظاهرة.", "Lowest generation kept per family (blank = newest automatically). Models with no clear generation stay visible."), 12)
            Fresh.families().forEach { f ->
                val hid = Store.provs.sumOf { p -> p.models.count { m -> Fresh.parse(m)?.first == f && Fresh.stale(m) } }
                F(f + "  (" + hid + " " + t("مخفي", "hidden") + ")", Store.famMin[f] ?: "") { v -> Store.famMin[f] = v.filter { it.isDigit() }.take(1); Store.save() }
            }
            GBtn(t("استرجاع الحدود الافتراضية", "Restore default limits")) { Store.famMin.clear(); for (f in Fresh.FAMILIES) Store.famMin[f] = Fresh.DEFAULTS[f] ?: ""; Store.save() }
            G(t("حالة المزودين", "Providers status"), 17, true, Gold, Modifier.padding(top = 16.dp))
            GBtn(t("إعادة فحص الكل", "Re-check all")) { scope.launch { diag = t("جارٍ الفحص…", "Checking…"); diag = linkAll(act) } }
            GBtn(t("تنظيف المكرر والمزودين الخاطئين", "Clean duplicates & bad providers"), Modifier.padding(top = 4.dp)) { val n = Store.dedupe(); Toast.makeText(act, "✓ $n", Toast.LENGTH_SHORT).show() }
            GBtn(t("تحديث كل الأدوات", "Update all tools"), Modifier.padding(top = 4.dp)) { scope.launch { diag = t("جارٍ التحديث… قد يستغرق دقائق", "Updating… may take minutes"); diag = updateAllTools(act) } }
            Store.provs.toList().forEach { p -> ProviderStatusRow(act, p) }
            G(t("تفعيل التحكم بـ Termux (مرة واحدة)", "Enable Termux control (once)"), 17, true, Gold, Modifier.padding(top = 16.dp))
            SelectionContainer { G(t("1) في Termux نفّذ:\nmkdir -p ~/.termux && echo \"allow-external-apps=true\" >> ~/.termux/termux.properties && termux-reload-settings\n2) ثبّت Ollama:\npkg install ollama\n3) امنح AI+Termux صلاحية \"تشغيل أوامر Termux\" من إعدادات الأندرويد ← التطبيقات ← AI+Termux ← الأذونات.\n4) أعد تشغيل Termux مرة واحدة.",
                "1) In Termux run:\nmkdir -p ~/.termux && echo \"allow-external-apps=true\" >> ~/.termux/termux.properties && termux-reload-settings\n2) Install Ollama:\npkg install ollama\n3) Grant AI+Termux the \"Run commands in Termux environment\" permission in Android Settings → Apps → AI+Termux → Permissions.\n4) Restart Termux once."), 13) }
        }
    }
    diag?.let { d -> AlertDialog(onDismissRequest = { diag = null }, containerColor = Sf,
        title = { G(t("نتيجة الفحص", "Check result"), 18, true, Gold) },
        text = { SelectionContainer { G(d, 14) } },
        confirmButton = { TextButton({ diag = null }) { Text(t("إغلاق", "Close"), color = Gold) } }) }
    if (add) Ask(t("عنوان جديد", "New address"), listOf("host:port" to "127.0.0.1:11434"), { v -> if (v[0].isNotBlank() && v[0] !in Store.hosts) { Store.hosts.add(v[0].trim()); Store.save() }; add = false }, { add = false })
}

suspend fun addProvider(n: String, u: String, k: String): String {
    val kind = Store.classify(u).let { if (it == "tool") "openai" else it }
    val p = Prov(uid(), n.ifBlank { Store.hostOf(u) }, u.trim(), k.trim(), kind, emptyList())
    val r = withContext(Dispatchers.IO) { runCatching { Api.models(p) } }
    return r.fold({ Store.provs.add(p.copy(models = it)); Store.save(); "✓ ${it.size}" + linkAutoPush(p) }, { "✗ " + it.message })
}

fun assistantPrompt(): String = buildString {
    Fresh.prepare()
    val now = System.currentTimeMillis()
    append("أنت المساعد المدمج في تطبيق AI+Termux، وأنت المسؤول عن شرحه وإدارته وتطويره. أمامك أدناه وصف التطبيق ولقطة حيّة من حالته الآن (تُحدَّث مع كل رسالة). ")
    append("أجب اعتماداً عليها مباشرةً ولا تسأل المستخدم عن شيء مكتوب هنا. إن لم تجد المعلومة فيها فقل ذلك بصراحة. المفاتيح السرية لا تظهر لك عمداً. أجب بلغة المستخدم وبإيجاز مع أسماء الأزرار الدقيقة.\n\n")
    append("== وصف التطبيق ==\n")
    append("تطبيق دردشة أندرويد (Kotlin + Compose) يجمع نماذج الذكاء الاصطناعي من مزودين كثيرين ويربطها بـTermux. ")
    append("الشاشات: الدردشة (أعلى: قائمة النماذج ⭐ الأساسي، 🤖 المساعد، 🎨 وضع التصميم، سجل المحادثات، ترس). الترس: النموذج الأساسي، مكتبتي، الإضافة، اللغة، الإعدادات.\n")
    append("- مكتبتي: المزودون (اسم/رابط/مفتاح/أمر تشغيل/تحديث/تعديل/حذف) والأدوات، مع استيراد وتصدير.\n")
    append("- الإضافة: ربط من مزود (أزرار جاهزة للروابط الصحيحة)، جلب من Termux (يفحص كل ما يعمل ويحفظه)، أدوات CLI: FreeLLMAPI وOmniRoute وKilo (تثبيت/تحديث/تشغيل/ربط)، إضافة أداة، ربط المواقع برموز الحساب.\n")
    append("- النموذج الأساسي: عائلة (qwen/claude/gpt...) تُجمَّع لها كل المسارات المجانية وتُجرَّب بالترتيب مع انتقال صامت عند الفشل.\n")
    append("- الإعدادات: وضع 3001 الموحد، النماذج الجديدة فقط (حد أدنى للجيل لكل عائلة)، حالة المزودين (حالة وسبب وحل ورابط الصفحة)، فحص الاتصال بـTermux.\n")
    append("- الرد يستمر في الخلفية مع إشعار. كل رد يمكن نسخه أو استبعاده من سياق النموذج أو إعادته بنموذج آخر. المرفقات: صور وملفات متعددة.\n")
    append("- أدوات النماذج: في المساعد 🤖 (وفي أي دردشة إذا فعّلت «الأدوات للنماذج» في الإعدادات) يستطيع النموذج استدعاء أدوات التطبيق: أوامر Termux، الوصفات، قراءة الملفات، الذاكرة، الجرد، توجيه مهمة لأفضل نموذج، التعلم من الويب، المتحكم الصوتي، وأدوات خوادم MCP مثل DS-Bot.\n")
    append("- المتحكم الصوتي (الترس): يقرأ شاشة الهاتف عبر خدمة إمكانية الوصول وينفذ نقرات وكتابة بعد موافقتك على الحساس، ولا يعمل في تطبيقات البنوك والمحافظ وكلمات المرور. زر السماعة في الأعلى يشغّل/يوقف الصوت.\n")
    append("- التشغيل: التطبيق يأمر Termux عبر RUN_COMMAND (يتطلب allow-external-apps). المزود المحلي (FreeLLMAPI المنفذ 3001، OmniRoute 20128، Ollama 11434) يُشغَّل بأمره المحفوظ عند الحاجة، وFreeLLMAPI وحده تلقائياً عند الفتح.\n")
    append("- الشيفرة: Ui.kt (الشاشات والمنطق)، Api.kt (HTTP وأوامر Termux)، Store.kt (البيانات والحفظ)، Health.kt (صلاحية النماذج والمزودين)، Fresh.kt (إخفاء القديم)، Bg.kt (الخدمة والإشعار)، MainActivity.kt (الإقلاع).\n\n")
    append("== اللقطة الحيّة ==\n")
    if (Store.inventory.isNotBlank()) append("== برامج المستخدم ==\n" + Store.inventory.take(3500) + "\n")
    if (Store.notes.isNotEmpty()) append("ملاحظات في ذاكرتي: " + Memory.all().takeLast(12).joinToString("، ") { it.title } + "\n")
    append("مزودون: ${Store.provs.size} | أدوات: ${Store.tools.size} | النموذج الأساسي: ${Store.primary.ifBlank { "غير محدد" }} (${if (Store.primaryOn) "مفعّل" else "غير مفعّل"}) | إخفاء القديم: ${if (Store.hideOld) "نعم" else "لا"} | وضع التصميم: ${if (Store.design) "تشغيل" else "إيقاف"}\n")
    Store.provs.forEach { p ->
        val st = Store.provState[p.id]?.split('|', limit = 4)
        val ok = p.models.count { Store.okAt.containsKey(p.id + "|" + it) }
        val bad = p.models.count { Health.tier(p.id + "|" + it) == 2 }
        append("- ${p.name} | ${p.url.substringAfter("://").substringBefore('/')} | ${p.kind} | نماذج ${p.models.size} (تعمل $ok، معطّلة $bad) | مفتاح: ${if (p.key.isBlank()) "لا" else "نعم"}")
        if (Store.essential(p)) append(" | أساسي")
        if (p.start.isNotBlank()) append(" | أمر تشغيل محفوظ")
        if (st != null) append(" | الحالة: ${Health.label(st[0])}")
        append("\n")
    }
    val working = Store.okAt.keys.sortedByDescending { Store.okAt[it] ?: 0L }.take(12).map { k -> (Store.provs.firstOrNull { it.id == k.substringBefore('|') }?.name ?: "?") + "/" + k.substringAfter('|') }
    if (working.isNotEmpty()) append("نماذج نجحت مؤخراً: ${working.joinToString("، ")}\n")
    val failing = Store.bad.entries.filter { (it.value.substringBefore('|').toLongOrNull() ?: 0L) > now }.take(10)
    if (failing.isNotEmpty()) append("نماذج معطّلة الآن: " + failing.joinToString("؛ ") { e -> (Store.provs.firstOrNull { it.id == e.key.substringBefore('|') }?.name ?: "?") + "/" + e.key.substringAfter('|') + " (" + Health.reasonShort(e.key).take(60) + ")" } + "\n")
    if (Store.tools.isNotEmpty()) append("أدوات: ${Store.tools.joinToString("، ") { it.name }}\n")
    val errs = Store.chats.flatMap { it.msgs }.filter { it.role == "assistant" && it.text.startsWith("⚠") }.takeLast(4)
    if (errs.isNotEmpty()) append("آخر الأخطاء: " + errs.joinToString(" || ") { it.text.take(160).replace("\n", " ") } + "\n")
    if (Store.todos.isNotEmpty()) append(t("مهامي: ", "My todos: ") + "\n" + todosForPrompt() + "\n")
    if (Store.plugins.isNotEmpty()) append(t("إضافاتي: ", "My plugins: ") + plugins().joinToString("، ") { it.name + " v" + it.version } + "\n")
    append("حدود الجيل لكل عائلة: " + Store.famMin.entries.joinToString("، ") { it.key + "=" + it.value.ifBlank { "تلقائي" } } + "\n")
}

@Composable fun WebScreen(url: String, back: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Bar(url.substringAfter("://").substringBefore("/"), back)
        androidx.compose.ui.viewinterop.AndroidView(modifier = Modifier.fillMaxSize(), factory = { ctx ->
            android.webkit.WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                webViewClient = android.webkit.WebViewClient()
                loadUrl(url)
            }
        })
    }
}

val NODE = "export DEBIAN_FRONTEND=noninteractive; apt-get update && apt-get install -y nodejs npm"

data class Cli(val name: String, val install: String, val update: String, val version: String, val launch: String, val chat: Boolean, val native: Boolean = false, val gateway: String = "", val start: String = "", val dash: String = "")

val CLIS = listOf(
    Cli("OmniRoute", "pkg install -y nodejs python build-essential git && npm install -g omniroute", "npm install -g omniroute@latest", "npm ls -g omniroute --depth=0", "omniroute", false,
        native = true, gateway = "http://127.0.0.1:20128/v1", start = Termux.START_OMNI, dash = "http://127.0.0.1:20128"),
    Cli("FreeLLMAPI", "pkg install -y nodejs-lts git && ( [ -d ~/freellmapi ] || git clone https://github.com/tashfeenahmed/freellmapi.git ~/freellmapi ) && cd ~/freellmapi && git fetch --tags -q && git checkout -f v0.16.21 && npm install --no-audit --no-fund",
        "cd ~/freellmapi && git fetch --tags -q && git checkout -f \$(git tag --sort=-v:refname | head -n 1) && npm install --no-audit --no-fund", "cd ~/freellmapi && git describe --tags", "cd ~/freellmapi && npm run dev", false,
        native = true, gateway = "http://127.0.0.1:3001/v1", start = Termux.START_FREE, dash = "http://127.0.0.1:5173"),
    Cli("Kilo", "export DEBIAN_FRONTEND=noninteractive; apt-get update && apt-get install -y nodejs npm && npm install -g @kilocode/cli", "npm install -g @kilocode/cli@latest", "kilo --version", "kilo", true),
)

suspend fun opencodeModels(act: MainActivity): List<String>? {
    val r = Termux.execWait(act, Termux.ub("export PATH=/usr/local/bin:\$PATH; opencode models 2>&1"), 180000) ?: return null
    if (r.first != 0) return null
    return r.second.lines().map { it.trim() }.filter { it.contains('/') && !it.contains(' ') }
}

fun openTermuxWith(act: MainActivity, cmd: String) {
    copy(act, cmd)
    act.packageManager.getLaunchIntentForPackage("com.termux")?.let { act.startActivity(it) }
}

suspend fun addGateway(act: MainActivity, c: Cli): String {
    val p = Prov(uid(), c.name, c.gateway, "", "openai", emptyList(), emptyList(), false, c.start)
    withContext(Dispatchers.IO) { Api.ensure(act, p) }
    val r = withContext(Dispatchers.IO) { runCatching { Api.models(p) } }
    val i = Store.provs.indexOfFirst { it.url == p.url }
    val ms = r.getOrNull()
    if (ms != null) { if (i >= 0) Store.provs[i] = Store.merge(Store.provs[i], ms) else Store.provs.add(Store.merge(p, ms)) }
    else if (i < 0) Store.provs.add(p)
    Store.save()
    return if (ms != null) "✓ ${ms.size} " + t("نموذج", "models")
    else t("أُضيف دون نماذج: ", "Added without models: ") + (r.exceptionOrNull()?.message ?: "") + "\n" + t("افتح لوحة التحكم وأنشئ مفتاحاً ثم عدّل المزود في مكتبتي وحدّث", "Open the dashboard, create a key, then edit the provider in My library and refresh")
}

suspend fun cliInstalled(act: MainActivity, c: Cli): Boolean {
    val cmd = if (c.native) c.version else Termux.ub("export PATH=/usr/local/bin:/root/.local/bin:\$PATH; " + c.version)
    val r = Termux.execWait(act, cmd, 90000)
    return r != null && r.first == 0
}

/** Installs every CLI tool (OpenCode, Claude Code, Kilo, OmniRoute, FreeLLMAPI...) that is not installed yet, in order. */
suspend fun installAllCli(act: MainActivity): String {
    val out = mutableListOf<String>()
    for (c in CLIS) {
        if (cliInstalled(act, c)) { out.add("= ${c.name}: " + t("مثبّتة بالفعل", "already installed")); continue }
        val r = InstallLock.mutex.withLock { Termux.execWait(act, if (c.native) c.install else Termux.ub(c.install), 1800000) }
        out.add(if (r == null) "✗ ${c.name}: " + t("لا رد", "no reply") else (if (r.first == 0) "✓ " else "✗ ") + c.name + (if (r.first != 0) "\n" + r.second.takeLast(150) else ""))
    }
    return out.joinToString("\n")
}

suspend fun linkAll(act: MainActivity): String {
    val out = mutableListOf<String>()
    out.addAll(scanLocal(act))
    for (ep in Store.provs.toList().filter { Store.essential(it) }) {
        val se = startAndWait(act, ep)
        if (se != null) { Health.markStopped(ep, se); out.add("✗ ${ep.name}: " + se.lineSequence().first()) }
    }
    for (c in CLIS) {
        if (!(c.chat || c.gateway.isNotEmpty())) continue
        val key = when { c.gateway.isNotEmpty() -> c.gateway; c.name == "Kilo" -> "termux:kilo-dahl"; c.name == "OpenCode" -> "termux:opencode"; else -> "termux:claude" }
        if (Store.provs.any { it.url == key }) continue
        if (c.gateway.isNotEmpty() && !withContext(Dispatchers.IO) { Api.aliveUrl(c.gateway.trimEnd('/') + "/models") }) continue
        out.add(if (cliInstalled(act, c)) linkCli(act, c) else "– ${c.name}: " + t("غير مثبّت", "not installed"))
    }
    for (p in Store.provs.toList().sortedBy { if (it.kind == "claudecode") 1 else 0 }) {
        val ms: List<String>? = if (p.kind == "opencode") opencodeModels(act)
        else {
            val rr = withContext(Dispatchers.IO) { runCatching { Api.models(p) } }
            if (rr.isFailure) Health.fetchFailed(p, rr.exceptionOrNull()?.message ?: "")
            rr.getOrNull()
        }
        if (ms != null) {
            Health.fetchOk(p)
            val i = Store.provs.indexOfFirst { it.id == p.id }
            if (i >= 0) Store.provs[i] = Store.merge(Store.provs[i], ms)
            out.add("✓ ${p.name}: ${ms.size}")
        } else out.add("✗ ${p.name}")
    }
    Store.save()
    return out.joinToString("\n").ifBlank { t("لا يوجد مزودون بعد", "No providers yet") }
}

suspend fun diagnose(act: MainActivity): String {
    val sb = StringBuilder()
    val r = Termux.execWait(act, "echo ok; uname -m", 25000)
    if (r != null && r.first == 0) sb.append("✓ Termux: ").append(r.second.lines().joinToString(" ")).append("\n")
    else {
        sb.append("✗ Termux: ").append(t("لا رد. فعّل allow-external-apps ومنح صلاحية تشغيل الأوامر، ثم أوقف Termux إجبارياً وافتحه.", "no reply. Enable allow-external-apps and grant the run-commands permission, then force-stop and reopen Termux.")).append("\n")
    }
    if (r != null && r.first == 0) {
        val c = Termux.execWait(act, "for c in ollama node npm git proot-distro; do command -v \$c >/dev/null && echo ✓ \$c || echo ✗ \$c; done; ls ~/freellmapi >/dev/null 2>&1 && echo ✓ freellmapi || echo ✗ freellmapi; ls ~/.local 2>/dev/null | head -1 >/dev/null", 40000)
        if (c != null) sb.append(c.second).append("\n")
        val u = Termux.execWait(act, "proot-distro list 2>&1 | grep -i ubuntu | head -3", 40000)
        sb.append("Ubuntu: ").append(u?.second?.ifBlank { "✗" } ?: "✗").append("\n")
    }
    for ((name, url) in listOf("Ollama" to "http://127.0.0.1:11434/api/tags", "OmniRoute" to "http://127.0.0.1:20128/v1/models", "FreeLLMAPI" to "http://127.0.0.1:3001/v1/models")) {
        val ok = withContext(Dispatchers.IO) { Api.aliveUrl(url) }
        sb.append(if (ok) "✓ " else "✗ ").append(name).append(" ").append(url.substringAfter("//").substringBefore("/"))
            .append(if (ok) "" else "  (" + t("لا يعمل الآن", "not running") + ")").append("\n")
    }
    val checks = listOf(Triple("FreeLLMAPI", "http://127.0.0.1:3001/v1/models", "~/freellmapi.log"), Triple("OmniRoute", "http://127.0.0.1:20128/v1/models", "~/omniroute.log"))
    for ((nm, url, log) in checks) {
        if (withContext(Dispatchers.IO) { Api.aliveUrl(url) }) continue
        val lib = Store.provs.firstOrNull { (if (nm == "OmniRoute") ":20128" else ":3001") in it.url && !it.url.startsWith("termux:") }
        val bin = (if (nm == "OmniRoute") Termux.execWait(act, "command -v omniroute >/dev/null 2>&1 && echo yes || echo no", 20000)
            else Termux.execWait(act, "[ -d ~/freellmapi/node_modules ] && echo yes || echo no", 20000))?.second?.trim()
        val d = Termux.execWait(act, "tail -n 5 $log 2>/dev/null", 20000)?.second.orEmpty()
        sb.append("\n— $nm: " + t("مثبّت: ", "installed: ") + (bin ?: "?") + " | " + t("في المكتبة: ", "in library: ") +
            (if (lib != null) (if (Store.essential(lib)) "⚡" else t("نعم", "yes")) else t("لا", "no")) + "\n")
        sb.append(if (d.isBlank()) t("لا سجل بعد: لم يبدأ التشغيل.", "No log yet: it has not started.") else d.takeLast(300)).append("\n")
    }
    return sb.toString().trim()
}

/** Starts every essential provider (Ollama / FreeLLMAPI / OmniRoute) now and reports why one fails. */
suspend fun startEssentials(act: MainActivity): String {
    val ess = Store.provs.toList().filter { Store.essential(it) }
    if (ess.isEmpty()) return t("لا يوجد مزود أساسي في المكتبة. أضف FreeLLMAPI أو OmniRoute أو Ollama بروابط 127.0.0.1.", "No essential provider in the library. Add FreeLLMAPI, OmniRoute or Ollama with 127.0.0.1 URLs.")
    val out = mutableListOf<String>()
    for (p in ess) {
        val se = startAndWait(act, p)
        if (se != null) { Health.markStopped(p, se); out.add("✗ ${p.name}: " + se.take(400)) } else out.add("✓ ${p.name}")
    }
    return out.joinToString("\n")
}

val BASE_PKGS = setOf("apt", "bash", "bzip2", "ca-certificates", "command-not-found", "coreutils", "dash", "debianutils", "dialog", "diffutils", "dos2unix", "dpkg",
    "ed", "findutils", "gawk", "gpgv", "grep", "gzip", "inetutils", "less", "ncurses", "patch", "pcre2", "procps", "psmisc", "readline", "resolv-conf", "sed", "tar",
    "termux-am", "termux-am-socket", "termux-core", "termux-exec", "termux-keyring", "termux-licenses", "termux-tools", "util-linux", "xxhash", "xz-utils", "zlib", "zstd",
    "net-tools", "lsof", "openssl", "unzip", "zip", "git-lfs", "fd", "ripgrep", "python-numpy", "python-pandas", "python-pillow")

fun upsertProv(p: Prov, ms: List<String>?) {
    val i = Store.provs.indexOfFirst { it.url == p.url }
    if (i >= 0) {
        Store.provs[i] = Store.provs[i].copy(key = p.key.ifBlank { Store.provs[i].key }, start = p.start.ifBlank { Store.provs[i].start })
        if (ms != null) Store.provs[i] = Store.merge(Store.provs[i], ms)
    } else Store.provs.add(if (ms != null) Store.merge(p, ms) else p)
}

suspend fun linkCli(act: MainActivity, c: Cli): String {
    if (c.gateway.isNotEmpty()) return addGateway(act, c)
    if (c.name == "Kilo") return linkKilo(act)
    if (c.name == "OpenCode") {
        val ms = opencodeModels(act) ?: return "✗ OpenCode: " + t("ثبّته أولاً أو لا توجد نماذج", "install it first or no models")
        upsertProv(Prov(uid(), "OpenCode", "termux:opencode", "", "opencode", emptyList()), ms)
        Store.save(); return "✓ OpenCode: ${ms.size} " + t("نموذج", "models")
    }
    if (c.name == "Claude Code") {
        val r = Termux.execWait(act, Termux.ub("/root/.local/bin/claude --version"), 120000)
        if (r == null || r.first != 0) return "✗ Claude Code: " + (r?.second ?: t("لا رد", "no reply"))
        val p = Prov(uid(), "Claude Code", "termux:claude", "", "claudecode", emptyList())
        if (Store.provs.none { it.url == "termux:claude" }) Store.provs.add(p.copy(models = Api.models(p)))
        Store.save(); return "✓ Claude Code " + r.second.take(30)
    }
    return ""
}

suspend fun linkSite(act: MainActivity, site: String, token: String): String {
    if (token.isBlank()) return t("الصق الرمز أولاً", "Paste the token first")
    when (site) {
        "github" -> {
            val login = withContext(Dispatchers.IO) { runCatching { JSONObject(Api.get("https://api.github.com/user", token)).getString("login") } }
                .getOrElse { return "✗ GitHub: " + (it.message ?: "") }
            val p = Prov(uid(), "GitHub Models", "https://models.github.ai/inference", token, "openai", emptyList())
            val ms = withContext(Dispatchers.IO) { runCatching { Api.models(p) } }.getOrNull()
            Store.tokens["github"] = token
            upsertProv(p, ms); Store.save()
            return "✓ GitHub: $login\n" + (if (ms != null) "${ms.size} " + t("نموذج", "models") else t("لا نماذج: أنشئ رمزاً دقيق الصلاحيات (Fine-grained) مع Models: Read", "No models: create a fine-grained token with Models: Read"))
        }
        "supabase" -> {
            val arr = withContext(Dispatchers.IO) { runCatching { JSONArray(Api.get("https://api.supabase.com/v1/projects", token)) } }
                .getOrElse { return "✗ Supabase: " + (it.message ?: "") }
            var n = 0
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val url = "https://" + o.optString("id") + ".supabase.co"
                if (Store.tools.none { it.url == url }) { Store.tools.add(Tool(uid(), "Supabase: " + o.optString("name"), url, "")); n++ }
            }
            Store.tokens["supabase"] = token; Store.save()
            return "✓ Supabase: ${arr.length()} " + t("مشروع", "projects") + " ($n " + t("جديد", "new") + ")"
        }
        "google" -> {
            val p = Prov(uid(), "Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", token, "openai", emptyList())
            val ms = withContext(Dispatchers.IO) { runCatching { Api.models(p) } }.getOrElse { return "✗ Gemini: " + (it.message ?: "") }
            Store.tokens["google"] = token
            upsertProv(p, ms); Store.save()
            return "✓ Gemini: ${ms.size} " + t("نموذج", "models")
        }
    }
    return ""
}

val SCAN_PORTS = listOf(11434, 20128, 3001, 4000, 8000, 8080, 1234, 5000)

/** Finds the command line that started the server listening on [port] (via lsof in Termux), so the app can restart it later by itself. */
suspend fun captureStart(act: MainActivity, port: Int): String? {
    val r = Termux.execWait(act, "pid=\$(lsof -nP -iTCP:$port -sTCP:LISTEN -t 2>/dev/null | head -n 1); [ -n \"\$pid\" ] && echo \"\$(readlink /proc/\$pid/cwd)|\$(tr '\\0' ' ' < /proc/\$pid/cmdline)\"", 30000) ?: return null
    if (r.first != 0) return null
    val line = r.second.trim()
    if ('|' !in line) return null
    val cwd = line.substringBefore('|').trim()
    val cmd = line.substringAfter('|').trim()
    if (cmd.isBlank()) return null
    return (if (cwd.isNotBlank()) "cd '$cwd' && " else "") + "nohup $cmd > ~/aitermux-$port.log 2>&1 &"
}

/** Saves every running local AI server (with its models and start command) into the app. */
suspend fun scanLocal(act: MainActivity): List<String> {
    val out = mutableListOf<String>()
    val lp = Termux.execWait(act, "lsof -nP -iTCP -sTCP:LISTEN 2>/dev/null | awk 'NR>1{print \$9}' | sed 's/.*://' | sort -un", 30000)
    val extra = lp?.second?.lines()?.mapNotNull { it.trim().toIntOrNull() }?.filter { it > 1024 && it != 8022 } ?: emptyList()
    for (port in (SCAN_PORTS + extra).distinct().take(40)) {
        val base = "http://127.0.0.1:$port"
        if (!withContext(Dispatchers.IO) { Api.aliveUrl(base) }) continue
        var url = base
        var kind = "termux"
        var ms = withContext(Dispatchers.IO) { runCatching { Api.models(Prov("", "", base, "", "ollama", emptyList())) }.getOrNull() }
        if (ms == null) {
            url = "$base/v1"; kind = "openai"
            ms = withContext(Dispatchers.IO) { runCatching { Api.models(Prov("", "", url, "", "openai", emptyList())) }.getOrNull() }
            if (ms == null && port != 20128 && port != 3001) continue
        }
        val name = when (port) { 11434 -> "Ollama 127.0.0.1:11434"; 20128 -> "OmniRoute"; 3001 -> "FreeLLMAPI"; else -> "Local :$port" }
        val i = Store.provs.indexOfFirst { it.url == url }
        val known = if (i >= 0) Store.provs[i].start else ""
        val start = known.ifBlank { captureStart(act, port) ?: when (port) { 11434 -> Termux.START; 20128 -> Termux.START_OMNI; 3001 -> Termux.START_FREE; else -> "" } }
        if (i >= 0) {
            Store.provs[i] = Store.provs[i].copy(start = start)
            if (ms != null) Store.provs[i] = Store.merge(Store.provs[i], ms)
        } else {
            val p = Prov(uid(), name, url, "", kind, emptyList(), emptyList(), false, start)
            Store.provs.add(if (ms != null) Store.merge(p, ms) else p)
        }
        out.add("✓ $name :$port — " + (ms?.size ?: 0) + " " + t("نموذج", "models") + (if (ms == null) " (" + t("يحتاج مفتاحاً", "needs a key") + ")" else ""))
    }
    Store.save()
    return out
}

suspend fun linkClaudeOmni(act: MainActivity): String {
    val omni = Store.provs.firstOrNull { ":20128" in it.url }
        ?: return t("أضف OmniRoute كمزود أولاً (زر ربط بالتطبيق)", "Add OmniRoute as a provider first (Link to app)")
    if (omni.key.isBlank()) return t("عدّل مزود OmniRoute في مكتبتي وضع مفتاح API الذي أنشأته في لوحته", "Edit the OmniRoute provider in My library and set the API key you created in its dashboard")
    val r = Termux.execWait(act, Termux.ub("/root/.local/bin/claude --version"), 120000)
    if (r == null || r.first != 0) return "✗ Claude Code: " + (r?.second ?: t("لا رد", "no reply"))
    val p = Prov(uid(), "Claude Code (OmniRoute)", "termux:claude-omni", "", "claudecode", emptyList())
    if (Store.provs.none { it.url == p.url }) Store.provs.add(p.copy(models = Api.models(p)))
    Store.save()
    return "✓ Claude Code (OmniRoute): " + Api.models(p).size + " " + t("نموذج (يبدأ بـ auto)", "models (starting with auto)")
}

val DESIGN_PREFIX = "Create ONE complete, self-contained HTML file (inline CSS and JS, no external files except Google Fonts, responsive for phones, RTL-ready when the request is in Arabic; default theme: gold #D4AF37 on black). Reply with a single ```html code block containing the full code and at most one short sentence before it. Request:\n"

fun extractHtml(s: String): String? {
    Regex("(?s)```(?:html)?\\s*((?:<!DOCTYPE|<html).*?)```", RegexOption.IGNORE_CASE).find(s)?.let { return it.groupValues[1].trim() }
    val i = s.indexOf("<!DOCTYPE html", ignoreCase = true).let { if (it >= 0) it else s.indexOf("<html", ignoreCase = true) }
    if (i < 0) return null
    val j = s.lastIndexOf("</html>", ignoreCase = true)
    return if (j > i) s.substring(i, j + 7) else null
}

data class Route(val p: Prov, val m: String, val free: Boolean, val ver: List<Int>) { val key get() = p.id + "|" + m }

fun versionOf(m: String, fam: String): List<Int> {
    val r = Regex(Regex.escape(fam) + "[-_ ]?v?(\\d+(?:\\.\\d+)*)", RegexOption.IGNORE_CASE).find(m) ?: return listOf(0)
    return r.groupValues[1].split('.').map { it.toIntOrNull() ?: 0 }
}

fun cmpVer(a: List<Int>, b: List<Int>): Int {
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
        if (x != y) return x.compareTo(y)
    }
    return 0
}

/** "Free" = local, user-keyed gateways, ":free" models, or providers with a free tier. Everything else is excluded unless forced. */
fun isFreeRoute(p: Prov, m: String): Boolean {
    val u = p.url.lowercase()
    if (p.kind == "claudecode") return true
    if (p.kind == "opencode") return m.contains("free", true)
    if (p.kind == "kilo") return true
    if ("127.0.0.1" in u || "localhost" in u || u.startsWith("termux:")) return true
    if (m.endsWith(":free", true)) return true
    return listOf("groq.com", "generativelanguage.googleapis.com", "integrate.api.nvidia.com", "models.github.ai", "inference.dahl.global").any { it in u }
}

fun enabledRoute(r: Route) = if (r.free) r.key !in Store.routeOff else r.key in Store.routeForce

fun routesFor(family: String): List<Route> {
    val fam = family.trim().lowercase()
    if (fam.isEmpty()) return emptyList()
    Fresh.prepare()
    val out = mutableListOf<Route>()
    for (p in Store.provs) {
        if (p.kind == "dify") continue
        for (m in p.models) {
            if (!m.lowercase().contains(fam) || Api.NON_CHAT.containsMatchIn(m) || Fresh.stale(m)) continue
            out.add(Route(p, m, isFreeRoute(p, m), versionOf(m, fam)))
        }
    }
    return out.sortedWith(
        compareByDescending<Route> { Store.routePri[it.key] ?: 0 }
            .thenBy { if (it.p.kind == "claudecode" || it.p.kind == "opencode" || it.p.kind == "kilo") 1 else 0 }
            .thenBy { if (Health.tier(it.key) == 2) 1 else 0 }
            .then(Comparator<Route> { a, b -> cmpVer(b.ver, a.ver) })
    )
}

fun cooldownFor(msg: String): Long {
    val s = msg.lowercase()
    return when {
        "unsupported" in s || "not support" in s -> 24 * 3600_000L
        "429" in s || "rate" in s || "quota" in s || "limit" in s || "exceed" in s -> 10 * 60_000L
        "401" in s || "403" in s || ("invalid" in s && "key" in s) || "404" in s -> 60 * 60_000L
        else -> 2 * 60_000L
    }
}

/** One attempt through one route (HTTP provider, Claude Code or OpenCode through Termux). */
suspend fun callRoute(act: MainActivity, p: Prov, m: String, h: List<Msg>, imgs: List<String>): Result<String> {
    if (p.kind == "kilo") return kiloCall(act, p, m, h)
    if (p.kind == "claudecode" || p.kind == "opencode") {
        val omni = p.url.endsWith("omni")
        val dep = if (omni) Store.provs.firstOrNull { ":20128" in it.url } else Store.provs.firstOrNull { it.kind == "termux" }
        val se = dep?.let { startAndWait(act, it, quick = true) }
        if (se != null) return Result.failure(Exception(se))
        val x = Termux.execWait(act, if (p.kind == "opencode") Termux.opencodeCmd(m, h) else Termux.claudeCmd(m, h, if (omni) dep?.key else null), 900000)
        return if (x == null) Result.failure(Exception(t("لا رد من Termux (تحقق من الصلاحية أو المهلة)", "No reply from Termux (check permission or timeout)")))
        else if (x.first == 0 && x.second.isNotBlank()) Result.success(x.second)
        else Result.failure(Exception(x.second.takeLast(400).ifBlank { "exit " + x.first }))
    }
    val startErr = startAndWait(act, p, quick = true)
    if (startErr != null) return Result.failure(Exception(startErr))
    if (":3001" in p.url && !p.url.startsWith("termux:")) {
        for (dep in Store.provs) {
            if (dep.id == p.id || dep.url.startsWith("termux:") || ":3001" in dep.url) continue
            if (!("127.0.0.1" in dep.url || "localhost" in dep.url)) continue
            if (dep.models.any { x -> x == m || m.endsWith("/" + x) || m.endsWith(":" + x) || x.endsWith(m) }) {
                val de = startAndWait(act, dep, quick = true)
                if (de != null) return Result.failure(Exception(de))
            }
        }
    }
    val keys = KeyPool.order(p)
    if (keys.size <= 1) {
        return withContext(Dispatchers.IO) {
            runCatching {
                Api.ensure(act, p)
                try { Api.chat(p, m, h, imgs) } catch (x: java.io.IOException) {
                    val msg = (x.message ?: "").lowercase()
                    if (!(msg.contains("abort") || msg.contains("reset") || msg.contains("unexpected end") || msg.contains("closed"))) throw x
                    Thread.sleep(2500); Api.ensure(act, p); Api.chat(p, m, h, imgs)
                }
            }
        }
    }
    // Multiple keys saved for this provider: rotate past any that are out of quota / unpaid / invalid.
    return withContext(Dispatchers.IO) {
        var lastErr: Throwable? = null
        for (key in keys) {
            val pk = p.copy(key = key)
            val r = runCatching {
                Api.ensure(act, pk)
                try { Api.chat(pk, m, h, imgs) } catch (x: java.io.IOException) {
                    val msg = (x.message ?: "").lowercase()
                    if (!(msg.contains("abort") || msg.contains("reset") || msg.contains("unexpected end") || msg.contains("closed"))) throw x
                    Thread.sleep(2500); Api.ensure(act, pk); Api.chat(pk, m, h, imgs)
                }
            }
            if (r.isSuccess) { KeyPool.markGood(p, key); KeyPool.advance(p); return@withContext r }
            val msg = r.exceptionOrNull()?.message ?: ""
            KeyPool.markBad(p, key, msg)
            if (Health.kindOf(msg) !in setOf("purchase", "quota", "key")) return@withContext r
            lastErr = r.exceptionOrNull()
        }
        KeyPool.advance(p)
        Result.failure(lastErr ?: Exception(t("فشلت كل مفاتيح هذا المزود", "All keys for this provider failed")))
    }
}

/** Tries the enabled free routes of the primary family in order; silently moves on when one fails. */
suspend fun primaryCall(act: MainActivity, h: List<Msg>, imgs: List<String>): Result<String> {
    val routes = routesFor(Store.primary).filter { enabledRoute(it) }
    if (routes.isEmpty()) {
        val all = routesFor(Store.primary).size
        return Result.failure<String>(Exception(
            if (all > 0) t("لا يوجد مسار مجاني مفعّل لـ «" + Store.primary + "»، ويوجد $all مسار غير مجاني مستبعد. فعّل أحدها من الترس ← النموذج الأساسي أو اختر عائلة أخرى.", "No enabled free route for \"" + Store.primary + "\"; $all non-free routes are excluded. Enable one in gear → Primary model or pick another family.")
            else t("لا توجد نماذج تطابق «" + Store.primary + "» في مكتبتك. اختر عائلة أخرى (مثل qwen أو llama) أو أضف مزوداً.", "No models match \"" + Store.primary + "\" in your library. Pick another family (e.g. qwen, llama) or add a provider.")))
    }
    val now = System.currentTimeMillis()
    val ready = routes.filter { Health.tier(it.key) != 2 }
    var lastErr = ""
    for (r in (if (ready.isEmpty()) routes else ready)) {
        val res = callRoute(act, r.p, r.m, h, imgs)
        Health.record(r.p, r.m, res)
        if (res.isSuccess) {
            Store.routeOk[r.key] = (Store.routeOk[r.key] ?: 0) + 1
            Store.lastRoute = r.p.name + " · " + r.m
            Store.save()
            return res
        }
        lastErr = res.exceptionOrNull()?.message ?: ""
        Store.routeFail[r.key] = (Store.routeFail[r.key] ?: 0) + 1
        Store.cool[r.key] = System.currentTimeMillis() + cooldownFor(lastErr)
    }
    Store.save()
    return Result.failure<String>(Exception(t("فشلت كل المسارات. آخر خطأ: ", "All routes failed. Last error: ") + lastErr))
}

@Composable fun PreviewScreen(html: String, back: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Bar(t("معاينة التصميم", "Design preview"), back)
        androidx.compose.ui.viewinterop.AndroidView(modifier = Modifier.fillMaxSize(), factory = { ctx ->
            android.webkit.WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                webViewClient = android.webkit.WebViewClient()
                loadDataWithBaseURL("https://preview.local/", html, "text/html", "utf-8", null)
            }
        })
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable fun PrimaryScreen(back: () -> Unit) {
    var custom by remember { mutableStateOf("") }
    val fam = Store.primary
    val routes = routesFor(fam)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Bar(t("النموذج الأساسي", "Primary model"), back)
        Column(Modifier.padding(horizontal = 12.dp)) {
            G(t("اختر عائلة النموذج. يجمع التطبيق كل المسارات المجانية المتاحة لها في مكتبتك، ويجرّبها بالترتيب (الأحدث أولاً) وينتقل بصمت عند الفشل.", "Pick a model family. The app gathers every free route for it from your library, tries them newest first, and silently moves on when one fails."), 13)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("claude", "gpt", "qwen", "deepseek", "gemini", "llama", "kimi", "glm", "mistral", "nemotron", "gemma").forEach { f ->
                    val on = fam == f
                    OutlinedButton({ Store.primary = f; Store.save() }, border = BorderStroke(if (on) 2.dp else 1.dp, Gold),
                        colors = if (on) ButtonDefaults.outlinedButtonColors(containerColor = Gold) else ButtonDefaults.outlinedButtonColors(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) { Text(f, color = if (on) Color.Black else Gold, fontSize = fs(13)) }
                }
            }
            F(t("أو اكتب كلمة مفتاحية للعائلة", "Or type a family keyword"), custom) { custom = it }
            GBtn(t("اعتماد الكلمة", "Use keyword")) { if (custom.isNotBlank()) { Store.primary = custom.trim().lowercase(); Store.save() } }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                G(t("استخدام الأساسي في الدردشة", "Use primary in chat"), 16, modifier = Modifier.weight(1f))
                Switch(Store.primaryOn, { Store.primaryOn = it; Store.selKey = if (it) "PRIMARY" else null; Store.save() },
                    colors = SwitchDefaults.colors(checkedTrackColor = Gold, checkedThumbColor = Color.Black))
            }
            if (Store.lastRoute.isNotBlank()) G(t("آخر مسار ناجح: ", "Last working route: ") + Store.lastRoute, 13, color = Gold)
            G(t("المسارات المكتشفة (", "Routes (") + routes.size + ")", 17, true, Gold, Modifier.padding(top = 10.dp))
            if (fam.isBlank()) G(t("اختر عائلة أولاً.", "Pick a family first."), 14)
            else if (routes.isEmpty()) G(t("لا نماذج تطابق هذه العائلة في مكتبتك. أضف مزودين أو حدّث القوائم.", "No models match this family in your library. Add providers or refresh lists."), 14)
            routes.forEach { r ->
                val on = enabledRoute(r)
                val cd = ((Store.cool[r.key] ?: 0L) - System.currentTimeMillis()) / 60000
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).border(1.dp, Gold.copy(alpha = if (on) .8f else .3f), RoundedCornerShape(10.dp)).padding(8.dp)) {
                    G((if (r.free) "🆓 " else "💲 ") + r.p.name + " · " + r.m, 14, true)
                    G(t("نجح ", "ok ") + (Store.routeOk[r.key] ?: 0) + " · " + t("فشل ", "fail ") + (Store.routeFail[r.key] ?: 0) + (if (cd > 0) " · ⏳ " + cd + t(" د", " min") else "") + (if (!r.free) " · " + t("غير مجاني (مستبعد ما لم تفعّله)", "not free (excluded unless enabled)") else ""), 12, color = Gold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(on, { v ->
                            if (r.free) { if (v) Store.routeOff.remove(r.key) else if (r.key !in Store.routeOff) Store.routeOff.add(r.key) }
                            else { if (v) { if (r.key !in Store.routeForce) Store.routeForce.add(r.key) } else Store.routeForce.remove(r.key) }
                            Store.save()
                        }, colors = SwitchDefaults.colors(checkedTrackColor = Gold, checkedThumbColor = Color.Black))
                        IconButton({ Store.routePri[r.key] = (Store.routePri[r.key] ?: 0) + 1; Store.save() }) { Icon(Icons.Default.KeyboardArrowUp, null, tint = Gold) }
                        IconButton({ Store.routePri[r.key] = (Store.routePri[r.key] ?: 0) - 1; Store.save() }) { Icon(Icons.Default.KeyboardArrowDown, null, tint = Gold) }
                    }
                }
            }
            GBtn(t("مسح فترات الراحة والعدادات", "Reset cooldowns & counters"), Modifier.padding(top = 8.dp)) { Store.cool.clear(); Store.routeOk.clear(); Store.routeFail.clear(); Store.save() }
        }
    }
}

object CurrentChat {
    operator fun getValue(t: Any?, p: KProperty<*>): Chat = Store.current
    operator fun setValue(t: Any?, p: KProperty<*>, v: Chat) { Store.current = v }
}

object BusyDelegate {
    operator fun getValue(t: Any?, p: KProperty<*>): Boolean = Store.busy
    operator fun setValue(t: Any?, p: KProperty<*>, v: Boolean) { Store.busy = v }
}

suspend fun updateAllTools(act: MainActivity): String {
    val out = mutableListOf<String>()
    for (c in CLIS) {
        if (!cliInstalled(act, c)) { out.add("– ${c.name}: " + t("غير مثبّت", "not installed")); continue }
        val r = Termux.execWait(act, if (c.native) c.update else Termux.ub(c.update), 1200000)
        out.add((if (r != null && r.first == 0) "✓ " else "✗ ") + c.name)
    }
    return out.joinToString("\n")
}

@Composable fun ProviderStatusRow(act: MainActivity, p: Prov) {
    val scope = rememberCoroutineScope()
    val st = Store.provState[p.id]?.split('|', limit = 4)
    val badKeys = p.models.map { p.id + "|" + it }.filter { Health.tier(it) == 2 }
    val okN = p.models.count { Store.okAt.containsKey(p.id + "|" + it) }
    val badParts = badKeys.firstOrNull()?.let { Store.bad[it]?.split('|', limit = 4) }
    val kind = st?.getOrNull(0) ?: badParts?.getOrNull(1)
    val link = st?.getOrNull(2)?.takeIf { it.isNotBlank() } ?: badParts?.getOrNull(3)?.takeIf { it.isNotBlank() } ?: Health.linkFor(p, "")
    val icon = if (st != null || badKeys.isNotEmpty()) "⚠" else if (okN > 0) "✓" else "◌"
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).border(1.dp, Gold.copy(alpha = .4f), RoundedCornerShape(10.dp)).padding(8.dp)) {
        G("$icon ${p.name} · ${p.models.size} " + t("نموذج", "models"), 14, true)
        if (kind != null) {
            G(Health.label(kind) + (if (st == null && badKeys.isNotEmpty()) " (${badKeys.size})" else ""), 13, color = Gold)
            G(Health.advice(kind), 12)
        } else if (okN > 0) G(t("يعمل ($okN نموذج مُجرَّب)", "Working ($okN tested)"), 12, color = Gold)
        else G(t("لم يُجرَّب بعد", "Not tested yet"), 12)
        if ("dahl.global" in p.url) {
            val last = p.models.maxOfOrNull { Store.okAt[p.id + "|" + it] ?: 0L } ?: 0L
            val days = if (last > 0L) (System.currentTimeMillis() - last) / 86400000L else -1L
            G(if (days < 0) t("⏳ رصيد Dahl المجاني (100M) يُحرق بعد 7 أيام بلا طلبات: أرسل طلباً هذا الأسبوع.", "⏳ Dahl's free 100M tokens burn after 7 days without a request: send one this week.")
              else if (days >= 5) t("⏳ مرّت $days أيام على آخر طلب ناجح. أرسل طلباً قبل اليوم السابع.", "⏳ $days days since the last successful request. Send one before day 7.")
              else t("✓ آخر طلب ناجح منذ $days يوم.", "✓ Last successful request $days day(s) ago."), 12, color = Gold)
        }
        Row {
            if (link.isNotBlank()) TextButton({ if (":3001" in p.url) Store.appScope.launch { openFreeDashboard(act) } else runCatching { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) } }) { Text(t("فتح صفحة المزود", "Open provider page"), color = Gold) }
            TextButton({
                scope.launch {
                    val se = startAndWait(act, p)
                    val rr = if (se != null) Result.failure<List<String>>(Exception(se)) else withContext(Dispatchers.IO) { runCatching { Api.models(p) } }
                    val ms = rr.getOrNull()
                    if (ms == null) Health.fetchFailed(p, rr.exceptionOrNull()?.message ?: "")
                    else {
                        Health.fetchOk(p)
                        val i = Store.provs.indexOfFirst { it.id == p.id }
                        if (i >= 0) Store.provs[i] = Store.merge(Store.provs[i], ms)
                    }
                    Store.save()
                    Toast.makeText(act, if (ms != null) "✓ ${ms.size}" else "✗", Toast.LENGTH_SHORT).show()
                }
            }) { Text(t("إعادة فحص", "Re-check"), color = Gold) }
        }
        if ("127.0.0.1" in p.url || "localhost" in p.url) Row(verticalAlignment = Alignment.CenterVertically) {
            G(t("⚡ أساسي: يُشغَّل تلقائياً عند فتح التطبيق", "⚡ Essential: auto-start on app launch"), 12, modifier = Modifier.weight(1f))
            Switch(Store.essential(p), { on ->
                if (on) { Store.autoOff.remove(p.id); if (p.id !in Store.autoIds) Store.autoIds.add(p.id) }
                else { Store.autoIds.remove(p.id); if (p.id !in Store.autoOff) Store.autoOff.add(p.id) }
                Store.save()
            }, colors = SwitchDefaults.colors(checkedTrackColor = Gold, checkedThumbColor = Color.Black))
        }
    }
}

/** Runs a command fully detached from the Termux task (new session + wake lock) so Android does not stop it when the task ends. */
fun detached(cmd: String): String {
    val q = cmd.replace("'", "'\\''")
    return "termux-wake-lock 2>/dev/null; setsid -f sh -c '$q' </dev/null >/dev/null 2>&1 || (nohup sh -c '$q' </dev/null >/dev/null 2>&1 &)"
}

/** Starts a local server through Termux (only if it is not answering) and waits for it. Returns null when ready, else an explanation with the log tail. */
suspend fun startAndWait(act: MainActivity, p: Prov, quick: Boolean = false): String? {
    val cmd = Api.startCmdOf(p)
    if (cmd.isBlank()) return null
    val probe = Api.probeOf(p)
    if (withContext(Dispatchers.IO) { Api.aliveUrl(probe) }) return null
    // Quick calls (made while answering a chat message) never trigger a fresh start and never wait long:
    // if the server isn't already up, it is most likely still being installed/started by the background
    // setup, so we fail fast and let the router move to the next candidate instead of blocking for minutes.
    if (quick) {
        repeat(8) {
            delay(1000)
            if (withContext(Dispatchers.IO) { Api.aliveUrl(probe) }) return null
        }
        return t("الخادم المحلي ليس جاهزاً بعد (قد يكون لا يزال يُثبَّت في الخلفية). سيحاول التطبيق مساراً آخر.", "The local server is not ready yet (it may still be installing in the background). The app will try another route.")
    }
    val r = Termux.execWait(act, detached(cmd), 30000)
        ?: return t("لا رد من Termux: تحقق من allow-external-apps وصلاحية تشغيل الأوامر.", "No reply from Termux: check allow-external-apps and the run-commands permission.")
    repeat(if (":3001" in p.url) 150 else 90) {
        delay(1000)
        if (withContext(Dispatchers.IO) { Api.aliveUrl(probe) }) return null
    }
    val logf = when {
        ":3001" in p.url -> "~/freellmapi.log"
        ":20128" in p.url -> "~/omniroute.log"
        else -> "~/aitermux-" + p.url.substringAfterLast(':').takeWhile { it.isDigit() } + ".log"
    }
    val log = Termux.execWait(act, "tail -n 12 $logf 2>/dev/null", 20000)?.second.orEmpty()
    return t("تعذّر تشغيل الخادم المحلي (", "Could not start the local server (") + p.name + "). " + (if (r.second.isNotBlank()) r.second.takeLast(200) + " " else "") + log.takeLast(600)
}

@Composable fun AddToolDialog(act: MainActivity, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    Ask(t("إضافة أداة (خادم محلي أو رابط)", "Add tool (local server or URL)"),
        listOf(t("الاسم", "Name") to "",
            t("الرابط (مثل http://127.0.0.1:3001/v1)", "URL (e.g. http://127.0.0.1:3001/v1)") to "",
            t("أمر التشغيل في Termux (اختياري)", "Start command in Termux (optional)") to "",
            t("المفتاح (اختياري)", "Key (optional)") to ""),
        { v ->
            onClose()
            scope.launch {
                val name = v[0].trim(); val url = v[1].trim().trimEnd('/'); val start = v[2].trim(); val key = v[3].trim()
                if (name.isBlank()) { Toast.makeText(act, t("اكتب اسم الأداة", "Enter a tool name"), Toast.LENGTH_SHORT).show(); return@launch }
                if (url.startsWith("http")) {
                    val local = "127.0.0.1" in url || "localhost" in url
                    val kind = if (":11434" in url) "termux" else Store.classify(url).let { if (it == "tool") "openai" else it }
                    val p = Prov(uid(), name, url, key, kind, emptyList(), emptyList(), false, start)
                    val se = if (local && start.isNotBlank()) startAndWait(act, p) else null
                    val rr = if (se != null) Result.failure<List<String>>(Exception(se)) else withContext(Dispatchers.IO) { runCatching { Api.models(p) } }
                    val ms = rr.getOrNull()
                    upsertProv(p, ms)
                    Store.save()
                    Toast.makeText(act, if (ms != null) "✓ ${ms.size} " + t("نموذج", "models") else "✓ " + t("أُضيفت دون نماذج: ", "Added without models: ") + (rr.exceptionOrNull()?.message ?: "").take(160), Toast.LENGTH_LONG).show()
                } else {
                    Store.tools.add(Tool(uid(), name, "cmd:$name", key)); Store.save()
                    Toast.makeText(act, "✓", Toast.LENGTH_SHORT).show()
                }
            }
        }, onClose)
}

var kiloLoc: String? = null

/** Where Kilo is installed: "native" (Termux) or "ubuntu" (proot), or null. */
suspend fun kiloWhere(act: MainActivity): String? {
    kiloLoc?.let { return it }
    val n = Termux.execWait(act, "command -v kilo >/dev/null 2>&1 && echo native", 30000)
    if (n != null && n.second.contains("native")) { kiloLoc = "native"; return kiloLoc }
    val u = Termux.execWait(act, Termux.ub("export PATH=/usr/local/bin:/root/.local/bin:\$PATH; command -v kilo >/dev/null 2>&1 && echo ubuntu"), 60000)
    if (u != null && u.second.contains("ubuntu")) { kiloLoc = "ubuntu"; return kiloLoc }
    return null
}

/** Runs Kilo non-interactively for the "Kilo - FreeLLMAPI" / "Kilo - Dahl" profiles; the provider is passed inline, so Kilo's own config is untouched. */
suspend fun kiloCall(act: MainActivity, p: Prov, m: String, h: List<Msg>): Result<String> {
    val dahl = p.url.endsWith("dahl")
    val src = Store.provs.firstOrNull { if (dahl) "dahl.global" in it.url else (":3001" in it.url && !it.url.startsWith("termux:")) }
        ?: return Result.failure(Exception(t("أضف المزود أولاً: ", "Add the provider first: ") + (if (dahl) "Dahl" else "FreeLLMAPI")))
    if (!dahl) { val se = startAndWait(act, src); if (se != null) return Result.failure(Exception(se)) }
    val where = kiloWhere(act) ?: return Result.failure(Exception(t("Kilo غير مثبّت. ثبّته من أدوات CLI.", "Kilo is not installed. Install it from CLI tools.")))
    val pid = if (dahl) "dahl" else "freellmapi"
    val mid = m.filter { it.isLetterOrDigit() || it in ".:_-/" }
    val cfg = JSONObject().put("\$schema", "https://app.kilo.ai/config.json").put("provider", JSONObject().put(pid, JSONObject()
        .put("npm", "@ai-sdk/openai-compatible").put("name", p.name)
        .put("options", JSONObject().put("baseURL", src.url.trim().trimEnd('/').replace("localhost", "127.0.0.1")).put("apiKey", src.key))
        .put("models", JSONObject().put(mid, JSONObject().put("name", mid).put("limit", JSONObject().put("context", 128000).put("output", 8192))))))
    val cfgB64 = android.util.Base64.encodeToString(cfg.toString().toByteArray(), android.util.Base64.NO_WRAP)
    val inner = Termux.kiloInner(mid, cfgB64, h, pid)
    val cmd = if (where == "native") "export PATH=\$PREFIX/bin:\$PATH; mkdir -p ~/project; cd ~/project; $inner"
        else Termux.ub("export PATH=/usr/local/bin:/root/.local/bin:\$PATH; mkdir -p ~/project; cd ~/project; $inner")
    val x = Termux.execWait(act, cmd, 900000)
    return if (x == null) Result.failure(Exception(t("لا رد من Termux", "No reply from Termux")))
    else if (x.first == 0 && x.second.isNotBlank()) Result.success(x.second)
    else Result.failure(Exception(x.second.takeLast(400).ifBlank { "exit " + x.first }))
}

/** Creates the two Kilo profiles: one for FreeLLMAPI models, one for the Dahl 100M-token balance. */
suspend fun linkKilo(act: MainActivity): String {
    if (kiloWhere(act) == null) return "✗ Kilo: " + t("غير مثبّت. اضغط «تثبيت» أولاً.", "not installed. Press Install first.")
    val out = mutableListOf<String>()
    for ((name, url) in listOf("Kilo - FreeLLMAPI" to "termux:kilo-freellmapi", "Kilo - Dahl" to "termux:kilo-dahl")) {
        val p = Prov(uid(), name, url, "", "kilo", emptyList())
        val ms = Api.models(p)
        if (ms.isEmpty()) out.add("– $name: " + t("أضف مزود ", "add provider ") + (if (url.endsWith("dahl")) "Dahl" else "FreeLLMAPI") + t(" أولاً", " first"))
        else { upsertProv(p, ms); out.add("✓ $name: ${ms.size}") }
    }
    Store.save()
    return out.joinToString("\n")
}

/** Makes sure FreeLLMAPI (http://127.0.0.1:3001/v1) is in the library whenever it is installed in Termux, so it is always the essential auto-started tool. */
suspend fun ensureFreeLlmApi(act: MainActivity) {
    if (Store.provs.any { ":3001" in it.url && !it.url.startsWith("termux:") }) return
    val r = Termux.execWait(act, "[ -d ~/freellmapi/node_modules ] && echo yes", 30000)
    if (r != null && r.second.contains("yes")) {
        Store.provs.add(Prov(uid(), "FreeLLMAPI", "http://127.0.0.1:3001/v1", "", "openai", emptyList(), emptyList(), false, Termux.START_FREE))
        Store.save()
    }
}
