package com.aitermux

private const val SEP = "\u001F"
data class Todo(val id: String, val text: String, val done: Boolean)

fun todos(): List<Todo> = Store.todos.mapNotNull { l -> val p = l.split(SEP); if (p.size >= 3) Todo(p[0], p[1], p[2] == "1") else null }

fun addTodo(text: String) { Store.todos.add(uid() + SEP + text.replace(SEP, " ").take(300) + SEP + "0"); Store.saveRecipes() }
fun toggleTodo(id: String) {
    val i = Store.todos.indexOfFirst { it.startsWith(id + SEP) }
    if (i < 0) return
    val p = Store.todos[i].split(SEP)
    Store.todos[i] = p[0] + SEP + p[1] + SEP + (if (p[2] == "1") "0" else "1")
    Store.saveRecipes()
}
fun removeTodo(id: String) { Store.todos.removeAll { it.startsWith(id + SEP) }; Store.saveRecipes() }

fun todosForPrompt(): String = todos().joinToString("\n") { (if (it.done) "[x] " else "[ ] ") + it.text }.ifBlank { "(" + t("لا مهام", "no todos") + ")" }
