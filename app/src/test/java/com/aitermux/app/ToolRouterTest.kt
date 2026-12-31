package com.aitermux

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for the tool router: alias resolution, nearest-name suggestions, top-level / string-encoded
 * arguments, catalogue parsing, and rejection of calls missing required arguments.
 * A small catalogue fixture is used so the tests never touch Android classes.
 */
class ToolRouterTest {

    private val catalog = toolSpecsFrom(
        """
        - termux_run {command}: run a shell command in Termux (the owner approves risky ones).
        - read_file {path}: read a text file (first 4000 characters).
        - web_fetch {url}: read a public web page as text.
        - web_browse {url}: open a page in the app's real browser engine.
        - capabilities {}: your own capability map.
        - image_gen {prompt, out, width, height}: generate an image from a text prompt.
        - make_video {script, seconds, voice}: one-shot video studio.
        - apk_analyze {path}: static review of an APK.
        """.trimIndent()
    )

    // ── aliases ─────────────────────────────────────────────────────────────
    @Test
    fun alias_shell_maps_to_termux_run() {
        val (name, args) = normalizeToolCall(JSONObject("""{"tool":"shell","args":{"command":"ls -la ~"}}"""))
        assertEquals("termux_run", name)
        assertEquals("ls -la ~", args.getString("command"))
    }

    @Test
    fun aliases_cover_fetch_browse_image_expert_models_kali_apk() {
        val pairs = mapOf(
            "fetch" to "web_fetch", "browse" to "web_browse", "image" to "image_gen",
            "expert" to "expert_task", "models" to "model_admin", "kali" to "kali_run",
            "apk" to "apk_analyze", "shell" to "termux_run", "write" to "write_file", "say" to "speak"
        )
        for ((alias, real) in pairs) {
            val (name, _) = normalizeToolCall(JSONObject().put("tool", alias))
            assertEquals("alias $alias", real, name)
        }
    }

    @Test
    fun known_name_is_kept_unchanged() {
        val (name, _) = normalizeToolCall(JSONObject().put("tool", "web_fetch"))
        assertEquals("web_fetch", name)
    }

    // ── suggestions for wrong names ─────────────────────────────────────────
    @Test
    fun typo_suggests_the_real_tool() {
        assertEquals("web_fetch", toolSuggest("web_featch", catalog))
        assertEquals("termux_run", toolSuggest("termux_rn", catalog))
        assertEquals("apk_analyze", toolSuggest("apk_analyse", catalog))
    }

    @Test
    fun alias_target_is_suggested_for_an_alias_name_too() {
        // "shell" is not in the catalogue, but it is a known alias -> its real tool is suggested.
        assertEquals("termux_run", toolSuggest("shell", catalog))
    }

    @Test
    fun unrelated_name_has_no_suggestion() {
        assertNull(toolSuggest("zzzzzzzz", catalog))
    }

    // ── arguments on the top level / encoded as text ────────────────────────
    @Test
    fun top_level_arguments_are_merged_into_args() {
        val (name, args) = normalizeToolCall(JSONObject("""{"tool":"read_file","path":"~/notes.md","limit":20}"""))
        assertEquals("read_file", name)
        assertEquals("~/notes.md", args.getString("path"))
        assertEquals(20, args.getInt("limit"))
        assertFalse(args.has("tool"))
    }

    @Test
    fun top_level_arguments_do_not_override_explicit_args() {
        val (_, args) = normalizeToolCall(JSONObject("""{"tool":"read_file","args":{"path":"~/a"},"path":"~/b"}"""))
        assertEquals("~/a", args.getString("path"))
    }

    @Test
    fun string_encoded_arguments_are_parsed() {
        val (name, args) = normalizeToolCall(
            JSONObject().put("tool", "web_fetch").put("arguments", "{\"url\":\"https://example.com\"}")
        )
        assertEquals("web_fetch", name)
        assertEquals("https://example.com", args.getString("url"))
    }

    @Test
    fun name_is_an_argument_when_the_tool_key_is_present() {
        // scaffold {kind, name}: with "tool" present, "name" must survive as an argument.
        val (name, args) = normalizeToolCall(JSONObject("""{"tool":"scaffold","kind":"python","name":"demo"}"""))
        assertEquals("scaffold", name)
        assertEquals("demo", args.getString("name"))
        assertEquals("python", args.getString("kind"))
    }

    @Test
    fun name_key_is_accepted_instead_of_tool() {
        val (name, args) = normalizeToolCall(JSONObject("""{"name":"read_file","args":{"path":"~/a"}}"""))
        assertEquals("read_file", name)
        assertEquals("~/a", args.getString("path"))
    }

    // ── rejection of incomplete calls ───────────────────────────────────────
    @Test
    fun incomplete_call_is_rejected_with_usage() {
        val msg = missingArgsMessage("web_fetch", JSONObject(), catalog)
        assertNotNull(msg)
        assertTrue(msg!!.contains("needs arguments"))
        assertTrue(msg.contains("web_fetch {url}"))
    }

    @Test
    fun complete_call_is_not_rejected() {
        assertNull(missingArgsMessage("web_fetch", JSONObject().put("url", "https://example.com"), catalog))
    }

    @Test
    fun tool_without_arguments_is_never_rejected() {
        assertNull(missingArgsMessage("capabilities", JSONObject(), catalog))
    }

    @Test
    fun unknown_tool_is_not_flagged_as_missing_arguments() {
        assertNull(missingArgsMessage("not_a_tool", JSONObject(), catalog))
    }

    // ── catalogue parsing helpers ───────────────────────────────────────────
    @Test
    fun catalog_parses_names_and_arguments() {
        val spec = catalog.first { it.name == "image_gen" }
        assertEquals(listOf("prompt", "out", "width", "height"), spec.args)
        assertEquals("image_gen {prompt, out, width, height}", toolUsage("image_gen", catalog))
        assertEquals("capabilities {}", toolUsage("capabilities", catalog))
    }

    @Test
    fun tools_list_text_can_be_filtered() {
        val text = toolsListText("video", catalog)
        assertTrue(text.contains("make_video {script, seconds, voice}"))
        assertFalse(text.contains("web_fetch"))
    }

    // ── parsing a model reply ───────────────────────────────────────────────
    @Test
    fun parse_accepts_fenced_json_and_name_key() {
        assertNotNull(parseToolCall("```json\n{\"tool\":\"web_fetch\",\"args\":{\"url\":\"https://a\"}}\n```"))
        assertNotNull(parseToolCall("{\"name\":\"todo_list\"}"))
        assertNull(parseToolCall("Here is my answer without any tool call."))
    }

    // ── anomalous calls (the exact error text the model gets on the device) ─
    @Test
    fun anomalous_call_typo_tool_gets_suggestion_with_usage() {
        assertEquals(
            "error: unknown tool 'web_featch'. did you mean 'web_fetch'? usage: web_fetch {url}",
            unknownToolMessage("web_featch", catalog)
        )
    }

    @Test
    fun anomalous_call_unrelated_tool_mentions_tools_list() {
        assertEquals(
            "error: unknown tool 'snapshot_db'. Call tools_list {} to see every tool with its arguments.",
            unknownToolMessage("snapshot_db", catalog)
        )
    }

    @Test
    fun anomalous_call_alias_without_args_gets_usage_error() {
        val j = parseToolCall("""{"tool":"fetch"}""")!!
        val (name, args) = normalizeToolCall(j)
        assertEquals("web_fetch", name)
        assertEquals(
            "error: 'web_fetch' needs arguments. usage: web_fetch {url}",
            missingArgsMessage(name, args, catalog)
        )
    }

    @Test
    fun anomalous_call_reply_pipeline_ends_in_suggestion_message() {
        // A malformed model reply: Arabic prose, a fenced JSON block, an upper-case mistyped
        // tool name and the argument on the top level — the full path runTool takes on the device.
        val reply = "سأفتح الصفحة:\n```json\n{\"name\":\"WEB_FEATCH\",\"url\":\"https://example.com\"}\n```"
        val j = parseToolCall(reply)!!
        val (name, args) = normalizeToolCall(j)
        assertEquals("web_featch", name)
        assertEquals("https://example.com", args.getString("url"))
        assertEquals(
            "error: unknown tool 'web_featch'. did you mean 'web_fetch'? usage: web_fetch {url}",
            unknownToolMessage(name, catalog)
        )
    }

    // ── parseToolCall: broken model replies ─────────────────────────────────
    @Test
    fun parse_returns_null_for_empty_and_prose_only_replies() {
        assertNull(parseToolCall(""))
        assertNull(parseToolCall("   \n  "))
        assertNull(parseToolCall("لا يوجد استدعاء هنا، هذه إجابة نهائية."))
        assertNull(parseToolCall("Here is my answer without any tool call."))
        assertTrue(parseToolCalls("لا يوجد استدعاء هنا").isEmpty())
    }

    @Test
    fun parse_rejects_json_without_tool_or_name() {
        assertNull(parseToolCall("""{"answer":"hello","score":3}"""))
        assertNull(parseToolCall("[1,2,3]"))
    }

    @Test
    fun parse_rejects_truncated_and_broken_json() {
        assertNull(parseToolCall("{\"tool\":\"web_fetch\",\"args\":{\"url\":\"https://exa"))
        assertNull(parseToolCall("{\"tool\":"))
        assertNull(parseToolCall("{\"tool\":\"web_fetch\" \"args\":{}}"))
        assertNull(parseToolCall("{\"tool\":\"web_fetch\",,}"))
    }

    @Test
    fun parse_rejects_bare_json_after_long_prose() {
        val prose = "هذه إجابة طويلة جداً بلا أي استدعاء حتى الآن، ثم سأكتب الكائن التالي بعد هذا النص الطويل:"
        assertNull(parseToolCall(prose + " {\"tool\":\"todo_list\"}"))
    }

    @Test
    fun parse_accepts_bare_json_after_a_short_prefix_and_skips_non_call_json() {
        assertEquals("todo_list", parseToolCall("سأبدأ: {\"tool\":\"todo_list\"}")!!.getString("tool"))
        val afterJunk = parseToolCall("""{"note":"scratch"}""" + "\n" + """{"tool":"todo_list"}""")!!
        assertEquals("todo_list", afterJunk.getString("tool"))
    }

    @Test
    fun parse_handles_nested_braces_and_braces_inside_strings() {
        val j = parseToolCall("""{"tool":"write_file","args":{"path":"~/f.js","content":"function f() { return {a: 1}; }"}}""")!!
        assertEquals("write_file", j.getString("tool"))
        assertTrue(j.getJSONObject("args").getString("content").contains("return {a: 1};"))
    }

    @Test
    fun parse_does_not_report_a_call_embedded_in_a_string_or_in_nested_args() {
        val inString = parseToolCalls("""{"tool":"write_file","args":{"path":"a.json","content":"{\"tool\":\"fake\"}"}}""")
        assertEquals(1, inString.size)
        assertEquals("write_file", inString[0].getString("tool"))
        assertEquals(1, parseToolCalls("""{"tool":"read_file","args":{"name":"x"}}""").size)
    }

    // ── parseToolCall: replies carrying several calls ────────────────────────
    @Test
    fun parse_collects_two_calls_from_one_fenced_block() {
        val reply = "سأقرأ الملفين:\n```json\n{\"tool\":\"read_file\",\"args\":{\"path\":\"~/a.txt\"}}\n{\"tool\":\"read_file\",\"args\":{\"path\":\"~/b.txt\"}}\n```"
        val calls = parseToolCalls(reply)
        assertEquals(2, calls.size)
        assertEquals("~/a.txt", calls[0].getJSONObject("args").getString("path"))
        assertEquals("~/b.txt", calls[1].getJSONObject("args").getString("path"))
        assertEquals("read_file", parseToolCall(reply)!!.getString("tool"))
    }

    @Test
    fun parse_collects_calls_from_separate_fenced_blocks() {
        val reply = "```json\n{\"tool\":\"capabilities\"}\n```\nثم\n```json\n{\"tool\":\"todo_list\"}\n```"
        assertEquals(listOf("capabilities", "todo_list"), parseToolCalls(reply).map { it.getString("tool") })
    }

    @Test
    fun parse_collects_bare_calls_on_separate_lines() {
        val reply = "{\"tool\":\"read_file\",\"path\":\"~/a\"}\n{\"tool\":\"read_file\",\"path\":\"~/b\"}"
        val calls = parseToolCalls(reply)
        assertEquals(2, calls.size)
        assertEquals("~/b", calls[1].getString("path"))
    }

    @Test
    fun parse_collects_calls_inside_a_json_array() {
        assertEquals(listOf("capabilities", "todo_list"), parseToolCalls("""[{"tool":"capabilities"},{"tool":"todo_list"}]""").map { it.getString("tool") })
    }

    @Test
    fun parse_skips_a_broken_call_and_keeps_the_good_one_after_it() {
        val reply = "```json\n{\"tool\":\"web_fetch\",,}\n{\"tool\":\"todo_list\"}\n```"
        val calls = parseToolCalls(reply)
        assertEquals(1, calls.size)
        assertEquals("todo_list", calls[0].getString("tool"))
    }

    // ── toolLoop: two calls in one reply ────────────────────────────────────
    @Test
    fun tool_loop_runs_two_calls_from_one_reply_and_reports_both_in_one_message() = runBlocking {
        val seen = ArrayList<List<Msg>>()
        val ran = ArrayList<String>()
        var round = 0
        val reply = "سأقرأ الملفين معاً:\n```json\n{\"tool\":\"read_file\",\"args\":{\"path\":\"~/a.txt\"}}\n{\"tool\":\"read_file\",\"args\":{\"path\":\"~/b.txt\"}}\n```"
        val res = toolLoopWith(
            h = listOf(Msg("user", "اقرأ الملفين")),
            call = { m ->
                seen.add(m.toList()); round++
                if (round == 1) Result.success(reply) else Result.success("أ=1، ب=2")
            },
            run = { name, args -> ran.add(name + " " + args.optString("path")); "محتوى " + args.optString("path") }
        )
        assertEquals(listOf("read_file ~/a.txt", "read_file ~/b.txt"), ran)
        assertEquals(2, seen.size)
        assertEquals("🧰 read_file → read_file\n\nأ=1، ب=2", res.getOrThrow())
        val fed = seen[1].last()
        assertEquals("user", fed.role)
        assertEquals(2, Regex("\\[tool result: read_file]").findAll(fed.text).count())
        val ia = fed.text.indexOf("محتوى ~/a.txt"); val ib = fed.text.indexOf("محتوى ~/b.txt")
        assertTrue(ia >= 0 && ib > ia)
        assertTrue(fed.text.endsWith("Call another tool if needed, otherwise give the final answer."))
    }

    @Test
    fun tool_loop_returns_a_plain_answer_once_no_tool_call_is_present() = runBlocking {
        var rounds = 0
        val res = toolLoopWith(
            h = listOf(Msg("user", "مرحبا")),
            call = { rounds++; Result.success("أهلاً بك") },
            run = { _, _ -> "لا يُنتظر" }
        )
        assertEquals(1, rounds)
        assertEquals("أهلاً بك", res.getOrThrow())
    }

    @Test
    fun tool_loop_stops_at_the_step_limit_and_reports_the_last_result() = runBlocking {
        var rounds = 0
        val res = toolLoopWith(
            h = listOf(Msg("user", "لف")),
            call = { rounds++; Result.success("{\"tool\":\"capabilities\"}") },
            run = { _, _ -> "خريطة" },
            limitNote = "حد الأدوات\n",
            maxSteps = 2
        )
        assertEquals(2, rounds)
        val out = res.getOrThrow()
        assertTrue(out.startsWith("🧰 capabilities → capabilities\n\nحد الأدوات"))
        assertTrue(out.endsWith("خريطة"))
    }

    @Test
    fun tool_loop_returns_a_model_error_unchanged() = runBlocking {
        var calls = 0
        var ran = 0
        val boom = RuntimeException("no network")
        val res = toolLoopWith(
            h = listOf(Msg("user", "x")),
            call = { calls++; Result.failure(boom) },
            run = { _, _ -> ran++; "x" }
        )
        assertTrue(res.isFailure)
        assertEquals(1, calls)                       // no further round is attempted
        assertEquals(0, ran)                         // no tool is ever executed
        assertSame(boom, res.exceptionOrNull())      // the failure object comes back unchanged
        assertEquals("no network", res.exceptionOrNull()?.message)
    }

    // ── toolLoop: one failing tool does not stop the others ─────────────────
    @Test
    fun tool_loop_returns_a_failed_tool_to_the_model_and_keeps_running_the_other_calls() = runBlocking {
        val seen = ArrayList<List<Msg>>()
        val ran = ArrayList<String>()
        var round = 0
        val reply = "```json\n" +
            "{\"tool\":\"read_file\",\"args\":{\"path\":\"~/a.txt\"}}\n" +
            "{\"tool\":\"read_file\",\"args\":{\"path\":\"~/missing.txt\"}}\n" +
            "{\"tool\":\"read_file\",\"args\":{\"path\":\"~/c.txt\"}}\n```"
        val res = toolLoopWith(
            h = listOf(Msg("user", "اقرأ الثلاثة")),
            call = { m ->
                seen.add(m.toList()); round++
                if (round == 1) Result.success(reply) else Result.success("تم: a وc معروفان، missing مفقود")
            },
            run = { _, args ->
                val p = args.optString("path")
                ran.add(p)
                if (p == "~/missing.txt") throw RuntimeException("No such file: $p")
                "محتوى " + p
            }
        )
        assertEquals(listOf("~/a.txt", "~/missing.txt", "~/c.txt"), ran)
        assertEquals(2, seen.size)
        assertEquals("🧰 read_file → read_file → read_file\n\nتم: a وc معروفان، missing مفقود", res.getOrThrow())
        val fed = seen[1].last()
        assertEquals("user", fed.role)
        assertEquals(3, Regex("\\[tool result: read_file]").findAll(fed.text).count())
        val a = fed.text.indexOf("محتوى ~/a.txt")
        val err = fed.text.indexOf("error: No such file: ~/missing.txt")
        val c = fed.text.indexOf("محتوى ~/c.txt")
        assertTrue(a >= 0 && err > a && c > err)
    }

    @Test
    fun tool_loop_uses_the_exception_class_when_a_failure_has_no_message() = runBlocking {
        val seen = ArrayList<List<Msg>>()
        var round = 0
        val res = toolLoopWith(
            h = listOf(Msg("user", "x")),
            call = { m ->
                seen.add(m.toList()); round++
                if (round == 1) Result.success("{\"tool\":\"capabilities\"}") else Result.success("تم")
            },
            run = { _, _ -> throw IllegalStateException() }
        )
        assertEquals("🧰 capabilities\n\nتم", res.getOrThrow())
        assertTrue(seen[1].last().text.contains("[tool result: capabilities]\nerror: IllegalStateException"))
        assertEquals("error: IllegalStateException", toolErrorText(IllegalStateException()))
    }

    @Test
    fun tool_loop_passes_a_tool_error_string_from_run_tool_through_unchanged() = runBlocking {
        val seen = ArrayList<List<Msg>>()
        var round = 0
        val res = toolLoopWith(
            h = listOf(Msg("user", "x")),
            call = { m ->
                seen.add(m.toList()); round++
                if (round == 1) Result.success("{\"tool\":\"web_fetch\"}\n{\"tool\":\"capabilities\"}") else Result.success("تم")
            },
            run = { name, _ ->
                if (name == "web_fetch") "error: 'web_fetch' needs arguments. usage: web_fetch {url}" else "خريطة"
            }
        )
        assertEquals(2, round)
        val fed = seen[1].last().text
        assertTrue(fed.contains("[tool result: web_fetch]\nerror: 'web_fetch' needs arguments. usage: web_fetch {url}"))
        assertTrue(fed.contains("[tool result: capabilities]\nخريطة"))
        assertEquals("🧰 web_fetch → capabilities\n\nتم", res.getOrThrow())
    }

    @Test
    fun tool_loop_walks_the_repository_path_clone_scan_edit_diff() = runBlocking {
        val replies = arrayOf(
            "{\"tool\":\"git_clone\",\"args\":{\"url\":\"https://github.com/amramr01200/AITermux\"}}",
            "{\"tool\":\"repo_scan\",\"args\":{\"path\":\"AITermux\"}}",
            "{\"tool\":\"repo_edit\",\"args\":{\"path\":\"AITermux\",\"file\":\"README.md\",\"find\":\"old\",\"replace\":\"new\"}}",
            "{\"tool\":\"repo_diff\",\"args\":{\"path\":\"AITermux\"}}"
        )
        val ran = ArrayList<String>()
        val fed = ArrayList<String>()
        var round = 0
        val res = toolLoopWith(
            h = listOf(Msg("user", "استنسخ https://github.com/amramr01200/AITermux وافحصه وعدّل README ثم أظهر الـ diff")),
            call = { m ->
                if (round > 0) fed.add(m.last().text)
                round++
                Result.success(if (round <= replies.size) replies[round - 1] else "تم: clone ثم scan ثم edit ثم diff")
            },
            run = { name, _ ->
                ran.add(name)
                when (name) {
                    "git_clone" -> "cloned amramr01200/AITermux into AITermux\nnext: repo_scan {path: AITermux}"
                    "repo_scan" -> "=== branch ===\nmain\n=== files ===\n42"
                    "repo_edit" -> "edited README.md: replaced 1 of 1 occurrence(s). See repo_diff before committing."
                    "repo_diff" -> "=== stat ===\nREADME.md | 2 +-\n=== patch ===\n-old\n+new"
                    else -> "error: unknown tool '$name'"
                }
            }
        )
        assertEquals(listOf("git_clone", "repo_scan", "repo_edit", "repo_diff"), ran)
        assertEquals(5, round)
        val out = res.getOrThrow()
        assertTrue(out.startsWith("🧰 git_clone → repo_scan → repo_edit → repo_diff"))
        assertTrue(out.contains("تم: clone ثم scan ثم edit ثم diff"))
        assertEquals(4, fed.size)
        assertTrue(fed[0].contains("cloned amramr01200/AITermux"))
        assertTrue(fed[0].contains("repo_scan {path: AITermux}"))
        assertTrue(fed[1].contains("=== branch ==="))
        assertTrue(fed[2].contains("edited README.md"))
        assertTrue(fed[3].contains("=== patch ==="))
    }

    @Test
    fun tool_loop_refuses_a_repo_edit_outside_the_clone_folder_and_keeps_the_loop_running() = runBlocking {
        val ran = ArrayList<String>()
        val fed = ArrayList<String>()
        var round = 0
        val res = toolLoopWith(
            h = listOf(Msg("user", "عدّل الملف ../outside.txt داخل المستودع")),
            call = { m ->
                if (round > 0) fed.add(m.last().text)
                round++
                Result.success(
                    when (round) {
                        1 -> "{\"tool\":\"repo_edit\",\"args\":{\"path\":\"../etc\",\"file\":\"passwd\",\"find\":\"a\",\"replace\":\"b\"}}"
                        2 -> "{\"tool\":\"repo_edit\",\"args\":{\"path\":\"AITermux\",\"file\":\"../outside.txt\",\"find\":\"a\",\"replace\":\"b\"}}"
                        else -> "مرفوض: الملف خارج مجلد الاستنساخ، لم يتغيّر شيء"
                    }
                )
            },
            run = { name, args ->
                ran.add(name + " " + args.optString("path") + " :: " + args.optString("file"))
                // نفس الحارس الذي يستخدمه repo_edit قبل أي قراءة أو كتابة
                repoEditPathError(args.optString("path"), args.optString("file")) ?: "edited " + args.optString("file")
            }
        )
        assertEquals(listOf("repo_edit ../etc :: passwd", "repo_edit AITermux :: ../outside.txt"), ran)
        assertEquals(3, round)
        assertEquals(2, fed.size)
        assertTrue(fed[0].contains("[tool result: repo_edit]") && fed[0].contains("error: unsafe or empty repository path"))
        assertTrue(!fed[0].contains("edited"))
        assertTrue(fed[1].contains("error: unsafe file path") && !fed[1].contains("edited"))
        assertTrue(fed[1].endsWith("Call another tool if needed, otherwise give the final answer."))
        val out = res.getOrThrow()
        assertTrue(out.contains("مرفوض: الملف خارج مجلد الاستنساخ"))
        assertTrue(!out.contains("edited"))
    }

    @Test
    fun tool_loop_reports_an_invalid_clone_link_to_the_model_and_stops_at_the_step_limit() = runBlocking {
        val ran = ArrayList<String>()
        val fed = ArrayList<String>()
        var round = 0
        val bad = "{\"tool\":\"git_clone\",\"args\":{\"url\":\"not-a-repo\"}}"
        val res = toolLoopWith(
            h = listOf(Msg("user", "استنسخ الرابط not-a-repo")),
            call = { m ->
                if (round > 0) fed.add(m.last().text)
                round++
                Result.success(bad)          // نموذج عنيد يعيد الاستدعاء الفاشل نفسه
            },
            run = { name, args ->
                ran.add(name)
                // نفس الفحص الذي يجريه git_clone قبل أي أمر
                resolveRepoClone(args.optString("url")).error ?: "cloned"
            },
            maxSteps = 4
        )
        assertEquals(4, ran.size)
        assertTrue(ran.all { it == "git_clone" })
        assertEquals(4, round)
        assertEquals(3, fed.size)
        assertTrue(fed.all { it.contains("[tool result: git_clone]") && it.contains("error: unsupported or unsafe repository link") })
        assertTrue(fed.all { it.endsWith("Call another tool if needed, otherwise give the final answer.") })
        val out = res.getOrThrow()
        assertTrue(out.startsWith("🧰 git_clone → git_clone → git_clone → git_clone"))
        assertTrue(out.contains("Tool step limit reached. Last result:"))
        assertTrue(out.contains("error: unsupported or unsafe repository link"))
    }

    @Test
    fun tool_loop_keeps_going_after_a_failed_clone_and_accepts_the_final_answer() = runBlocking {
        val fed = ArrayList<String>()
        var round = 0
        val res = toolLoopWith(
            h = listOf(Msg("user", "استنسخ الرابط not-a-repo")),
            call = { m ->
                if (round > 0) fed.add(m.last().text)
                round++
                Result.success(
                    if (round == 1) "{\"tool\":\"git_clone\",\"args\":{\"url\":\"not-a-repo\"}}"
                    else "الرابط غير صالح — لم أستنسخ شيئًا. أرسل رابطًا مثل https://github.com/owner/repo"
                )
            },
            run = { name, args -> if (name == "git_clone") resolveRepoClone(args.optString("url")).error ?: "cloned" else "?" }
        )
        assertEquals(2, round)
        assertEquals(1, fed.size)
        assertTrue(fed[0].contains("error: unsupported or unsafe repository link"))
        val out = res.getOrThrow()
        assertTrue(out.startsWith("🧰 git_clone"))
        assertTrue(out.contains("الرابط غير صالح"))
    }

    @Test
    fun tool_loop_feeds_a_failed_repo_scan_back_to_the_model() = runBlocking {
        val fed = ArrayList<String>()
        var round = 0
        val res = toolLoopWith(
            h = listOf(Msg("user", "افحص المستودع AITermux")),
            call = { m ->
                if (round > 0) fed.add(m.last().text)
                round++
                Result.success(
                    when (round) {
                        1 -> "{\"tool\":\"repo_scan\",\"args\":{\"path\":\"AITermux\"}}"
                        2 -> "{\"tool\":\"repo_scan\",\"args\":{\"path\":\"~/nothing\"}}"
                        else -> "المسار ليس مستودع git — انسخه أولًا عبر git_clone"
                    }
                )
            },
            run = { name, _ ->
                if (name == "repo_scan") repoScanResult(128, "fatal: not a git repository (or any parent): x")
                else "?"
            }
        )
        assertEquals(2, fed.size)
        assertTrue(fed.all { it.contains("[tool result: repo_scan]") && it.contains("error: repo_scan failed (exit 128)") && it.contains("not a git repository") })
        assertEquals(3, round)
        val out = res.getOrThrow()
        assertTrue(out.startsWith("🧰 repo_scan → repo_scan"))
        assertTrue(out.contains("ليس مستودع git"))
    }

    @Test
    fun tool_loop_lets_a_thrown_exception_from_call_escape_unchanged_without_another_round() = runBlocking {
        var calls = 0
        var ran = 0
        val boom = IllegalStateException("model threw")
        val res = runCatching {
            toolLoopWith(
                h = listOf(Msg("user", "x")),
                call = { calls++; throw boom },
                run = { _, _ -> ran++; "x" }
            )
        }
        assertTrue(res.isFailure)
        assertSame(boom, res.exceptionOrNull())      // the very same exception escapes, unchanged
        assertEquals("model threw", res.exceptionOrNull()?.message)
        assertEquals(1, calls)                       // no second round is attempted
        assertEquals(0, ran)                         // no tool is executed
    }

    @Test
    fun tool_loop_stops_at_the_limit_when_repo_edit_keeps_failing() = runBlocking {
        val fed = ArrayList<String>()
        var round = 0
        val res = toolLoopWith(
            h = listOf(Msg("user", "عدّل الملف ../outside.txt داخل المستودع")),
            call = { m ->
                if (round > 0) fed.add(m.last().text)
                round++
                Result.success("{\"tool\":\"repo_edit\",\"args\":{\"path\":\"AITermux\",\"file\":\"../outside.txt\",\"find\":\"a\",\"replace\":\"b\"}}")
            },
            run = { _, args -> repoEditPathError(args.optString("path"), args.optString("file")) ?: "edited" },
            maxSteps = 3
        )
        assertEquals(3, round)                       // stops at the step limit
        assertEquals(2, fed.size)                    // the error was fed back after rounds 1 and 2
        assertTrue(fed.all { it.contains("error: unsafe file path") && !it.contains("edited") })
        val out = res.getOrThrow()
        assertTrue(out.startsWith("🧰 repo_edit → repo_edit → repo_edit"))
        assertTrue(out.contains("Tool step limit reached. Last result:"))
        assertTrue(out.contains("error: unsafe file path"))
    }
}
