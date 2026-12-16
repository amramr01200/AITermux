package com.aitermux

import kotlinx.coroutines.*

/** Resolves the currently selected model (same rule as the chat screen) and answers one message with it. */
suspend fun answerFor(act: MainActivity, text: String): Result<String> {
    val sel = Store.selKey
    val useAuto = sel == "AUTO"
    val usePrimary = sel == "PRIMARY" && Store.primary.isNotBlank()
    val task = Router.classify(text, false, Store.design)
    val h = listOf(Msg("user", text))
    val callModel: suspend (List<Msg>) -> Result<String> = { msgs ->
        when {
            useAuto -> autoCall(act, msgs, emptyList(), task)
            usePrimary -> primaryCall(act, msgs, emptyList())
            else -> {
                val pid = sel?.substringBefore('|', ""); val m = sel?.substringAfter('|', "")
                val p = pid?.let { id -> Store.provs.firstOrNull { it.id == id } }
                if (p != null && !m.isNullOrBlank()) callRoute(act, p, m, msgs, emptyList())
                else autoCall(act, msgs, emptyList(), task)
            }
        }
    }
    val toolsOn = Store.toolsOn || useAuto
    val r = if (toolsOn) toolLoop(act, h, callModel) else callModel(h)
    r.onSuccess { reply ->
        if (!usePrimary) {
            val pid = sel?.substringBefore('|', ""); val m = sel?.substringAfter('|', "")
            val p = pid?.let { id -> Store.provs.firstOrNull { it.id == id } }
            if (p != null && !m.isNullOrBlank() && !useAuto) Health.record(p, m, r)
        }
        if (useAuto && Store.autoLearn) Memory.autoLearn(text, reply, task)
        val chat = Store.current
        val up = chat.copy(msgs = chat.msgs + Msg("user", text) + Msg("assistant", reply), ts = System.currentTimeMillis())
        Store.current = up; Store.upsert(up)
    }
    return r
}
