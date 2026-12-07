package com.aitermux

import android.content.Intent
import kotlinx.coroutines.*
import org.json.JSONObject

private val RISKY_ACTION = Regex("(?i)\\b(pay|buy|purchase|send|delete|remove|uninstall|transfer|order|subscribe|post)\\b|دفع|شراء|إرسال|ارسال|حذف|تحويل|إزالة|اشتراك|نشر")

private fun agentLog(act: MainActivity, s: String) {
    Store.agentLog.add(s)
    while (Store.agentLog.size > 80) Store.agentLog.removeAt(0)
    if (Store.speak && !s.startsWith("•")) act.say(s)
}

/** Always asks before a risky phone action; if the app is in the background it notifies and tries to bring itself forward. */
private suspend fun confirmAgent(act: MainActivity, what: String): Boolean {
    val d = CompletableDeferred<Boolean>()
    Store.confirm = Pair(t("إجراء على الهاتف: ", "Phone action: ") + what, d)
    if (!Store.visible) {
        Notif.ready(act.applicationContext, what, t("المتحكم يحتاج موافقتك", "The controller needs your approval"))
        runCatching { act.startActivity(Intent(act, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)) }
    }
    val ok = withTimeoutOrNull(120000) { d.await() } ?: false
    Store.confirm = null
    return ok
}

private fun parseAction(txt: String): JSONObject? {
    val a = txt.indexOf('{'); val b = txt.lastIndexOf('}')
    if (a < 0 || b <= a) return null
    return runCatching { JSONObject(txt.substring(a, b + 1)) }.getOrNull()
}

/** Plans and performs phone actions step by step (at most 12) through the accessibility service, until the goal is done. */
suspend fun runAgent(act: MainActivity, goal: String) {
    Store.agentStop = false
    if (AssistService.instance == null) { agentLog(act, t("فعّل خدمة إمكانية الوصول أولاً.", "Enable the accessibility service first.")); return }
    Bg.begin(act.applicationContext)
    try {
        agentLog(act, "• " + goal)
        val apps = installedApps(act).filter { !it.system }.take(80).joinToString("; ") { it.label + "=" + it.pkg }
        val hist = ArrayList<String>()
        for (step in 1..12) {
            if (Store.agentStop) { agentLog(act, t("تم الإيقاف.", "Stopped.")); return }
            val svc = AssistService.instance ?: break
            if (svc.blocked()) { agentLog(act, t("هذا التطبيق محظور على المتحكم (مصرفي أو محفظة أو كلمات مرور).", "This app is blocked for the controller (banking, wallet or passwords).")); return }
            val screen = svc.dump()
            val prompt = "You control an Android phone through the accessibility service on behalf of its owner.\nGoal: $goal\n\nInstalled apps (label=package): $apps\n\nCurrent screen (index| class | text | description | flags):\n${screen.take(6000)}\n\nSteps so far: ${hist.joinToString(" → ").takeLast(600)}\n\n" +
                "Reply with ONE JSON object only: {\"action\":\"click|type|scroll|back|home|recents|notifications|open|wait|done|ask\",\"index\":<node index>,\"text\":\"<text to type>\",\"pkg\":\"<package to open>\",\"direction\":\"down|up\",\"say\":\"<one short sentence for the user, in the user's language>\",\"risky\":<true if it sends, pays, deletes or changes something important>}. Use \"done\" when finished and \"ask\" when you need information from the owner."
            val localOnly: (Route) -> Boolean = { r -> "127.0.0.1" in r.p.url || "localhost" in r.p.url }
            val only: ((Route) -> Boolean)? = if (Store.screenLocalOnly) localOnly else null
            val res = autoCall(act, listOf(Msg("user", prompt)), emptyList(), "reason", only)
            val txt = res.getOrElse { agentLog(act, "✗ " + (it.message ?: "")); return }
            val j = parseAction(txt) ?: run { agentLog(act, t("ردّ غير مفهوم من النموذج.", "The model's reply was not understood.")); return }
            val action = j.optString("action")
            val say = j.optString("say")
            if (say.isNotBlank()) agentLog(act, say)
            val idx = j.optInt("index", -1)
            val label = if (idx >= 0) svc.labelOf(idx) else ""
            val risky = j.optBoolean("risky") || RISKY_ACTION.containsMatchIn(label + " " + j.optString("text"))
            if (risky && action in setOf("click", "type", "open")) {
                if (!confirmAgent(act, action + " " + label.trim().take(60) + " " + j.optString("text").take(60))) { agentLog(act, t("أُلغي الإجراء.", "Action cancelled.")); return }
            }
            val ok = when (action) {
                "click" -> svc.clickIndex(idx)
                "type" -> svc.typeIndex(idx, j.optString("text"))
                "scroll" -> svc.scroll(j.optString("direction") != "up")
                "back", "home", "recents", "notifications" -> svc.global(action)
                "open" -> act.packageManager.getLaunchIntentForPackage(j.optString("pkg"))?.let { act.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } ?: false
                "wait" -> { delay(1500); true }
                "done" -> { return }
                "ask" -> { return }
                else -> false
            }
            hist.add("$step:$action" + (if (idx >= 0) "#$idx" else "") + (if (ok) "" else "(failed)"))
            logCmd("agent " + action + " " + label.trim().take(40), if (ok) 0 else 1, goal.take(60))
            delay(1000)
        }
        agentLog(act, t("وصلتُ إلى حد الخطوات دون إكمال الهدف.", "Reached the step limit before finishing."))
    } finally {
        Bg.end(act.applicationContext)
    }
}
