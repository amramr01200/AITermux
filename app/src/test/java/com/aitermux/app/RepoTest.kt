package com.aitermux

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests for repository links, safe paths, command builders and the literal text edit. */
class RepoTest {

    // ── link parsing ────────────────────────────────────────────────────────
    @Test
    fun parses_the_common_repository_link_shapes() {
        val a = parseRepoUrl("https://github.com/amramr01200/AITermux")!!
        assertEquals("github.com", a.host)
        assertEquals("amramr01200", a.owner)
        assertEquals("AITermux", a.name)
        assertEquals("https://github.com/amramr01200/AITermux.git", a.cloneUrl)
        assertEquals("AITermux", a.dirName)
        assertEquals("amramr01200/AITermux", a.slug)

        assertEquals("AITermux", parseRepoUrl("https://github.com/amramr01200/AITermux.git/")!!.name)
        assertEquals("AITermux", parseRepoUrl("git@github.com:amramr01200/AITermux.git")!!.name)
        assertEquals("AITermux", parseRepoUrl("github.com/amramr01200/AITermux")!!.name)
        assertEquals("proj", parseRepoUrl("https://gitlab.com/group/proj?x=1#y")!!.name)
        assertEquals("src/main", parseRepoUrl("https://github.com/o/r/tree/dev/src/main")!!.subPath)
        assertEquals("dev", parseRepoUrl("https://github.com/o/r/tree/dev/src/main")!!.branch)
    }

    @Test
    fun rejects_things_that_are_not_repository_links() {
        assertNull(parseRepoUrl(""))
        assertNull(parseRepoUrl("not a url"))
        assertNull(parseRepoUrl("https://github.com"))
        assertNull(parseRepoUrl("https://github.com/owner"))
        assertNull(parseRepoUrl("owner/repo"))
        assertNull(parseRepoUrl("https://github.com/../etc"))
        assertNull(parseRepoUrl("https://github.com/owner/.."))
        assertNull(parseRepoUrl("https://github.com/ow ner/repo"))
        assertNull(parseRepoUrl("https://github.com/o/r/tree/main/../../etc"))
    }

    // ── safe paths and quoting ──────────────────────────────────────────────
    @Test
    fun safe_path_accepts_normal_folders_and_rejects_injection() {
        assertEquals("~/proj/demo", repoSafePath("~/proj/demo"))
        assertEquals("demo", repoSafePath(" demo "))
        assertNull(repoSafePath(""))
        assertNull(repoSafePath("~/proj/../etc"))
        assertNull(repoSafePath("-rf"))
        assertNull(repoSafePath("a; rm -rf ~"))
        assertNull(repoSafePath("a|b"))
        assertNull(repoSafePath("a\$(id)"))
        assertNull(repoSafePath("a b"))
        assertNull(repoSafePath("a`whoami`"))
    }

    @Test
    fun she_quotes_single_quotes_and_dollar_text() {
        assertEquals("'hello'", repoShq("hello"))
        assertEquals("'it'\\''s'", repoShq("it's"))
        assertEquals("'fix \$(id) now'", repoShq("fix \$(id) now"))
    }

    @Test
    fun safe_url_accepts_https_and_git_at_and_rejects_hostile_urls() {
        assertEquals("https://github.com/o/r.git", repoSafeUrl("https://github.com/o/r.git"))
        assertEquals("git@github.com:o/r.git", repoSafeUrl("git@github.com:o/r.git"))
        assertNull(repoSafeUrl(""))
        assertNull(repoSafeUrl("https://github.com/o/r; rm -rf ~"))
        assertNull(repoSafeUrl("https://github.com/o/r\$(id)"))
        assertNull(repoSafeUrl("https://github.com/o/../r"))
        assertNull(repoSafeUrl("file:///etc/passwd"))
    }

    // ── command builders ────────────────────────────────────────────────────
    @Test
    fun scan_command_covers_every_section_and_quotes_the_path() {
        val cmd = repoScanCommand("~/proj/demo")!!
        assertTrue(cmd.contains("=== branch ==="))
        assertTrue(cmd.contains("=== remote ==="))
        assertTrue(cmd.contains("=== log ==="))
        assertTrue(cmd.contains("=== changes ==="))
        assertTrue(cmd.contains("=== files ==="))
        assertTrue(cmd.contains("=== tree ==="))
        assertTrue(cmd.contains("=== languages ==="))
        assertTrue(cmd.contains("=== readme ==="))
        assertTrue(cmd.contains("git -C \"\$HOME/proj/demo\" status --porcelain"))
        assertNull(repoScanCommand("~/proj/../etc"))
        assertNull(repoScanCommand("a; rm -rf ~"))
    }

    @Test
    fun find_command_greps_a_quoted_query_and_refuses_an_empty_one() {
        val cmd = repoFindCommand("~/proj/demo", "TODO")!!
        assertTrue(cmd.contains("grep -rnI --exclude-dir=.git -e 'TODO'"))
        assertTrue(cmd.contains("\"\$HOME/proj/demo\""))
        assertTrue(cmd.contains("head -n 40"))
        val quoted = repoFindCommand("~/proj/demo", "say 'hi' \$(x)")!!
        assertTrue(quoted.contains("-e 'say '\\''hi'\\'' \$(x)'"))
        assertNull(repoFindCommand("~/proj/demo", ""))
        assertNull(repoFindCommand("~/proj/demo", "   "))
        assertNull(repoFindCommand("~/proj/../etc", "TODO"))
    }

    @Test
    fun commit_command_stages_commits_and_quotes_the_message_safely() {
        val cmd = repoCommitCommand("~/proj/demo", "fix: it's done\n\$(rm -rf ~)")!!
        assertTrue(cmd.contains("git -C \"\$HOME/proj/demo\" add -A"))
        assertTrue(cmd.contains("git -C \"\$HOME/proj/demo\" commit -m 'fix: it'\\''s done \$(rm -rf ~)'"))
        assertFalse(cmd.contains("\n"))
        assertNull(repoCommitCommand("~/proj/demo", ""))
        assertNull(repoCommitCommand("~/proj/demo", "   "))
        assertNull(repoCommitCommand("~/proj/../etc", "msg"))
    }

    @Test
    fun diff_and_push_commands_reject_unsafe_paths() {
        val diff = repoDiffCommand("~/proj/demo")!!
        assertTrue(diff.contains("=== stat ==="))
        assertTrue(diff.contains("=== patch ==="))
        assertTrue(diff.contains("head -c 4000"))
        assertNull(repoDiffCommand("a|b"))
        val push = repoPushCommand("~/proj/demo")!!
        assertTrue(push.contains("git -C \"\$HOME/proj/demo\" push"))
        assertNull(repoPushCommand(""))
    }

    // ── literal text edit ───────────────────────────────────────────────────
    @Test
    fun apply_edit_is_literal_and_reports_nothing_when_absent() {
        assertEquals("x=1", applyEdit("x=0", "0", "1"))
        assertEquals("a.b", applyEdit("axb", "x", "."))
        assertEquals("price \$1", applyEdit("price X", "X", "\$1"))
        assertEquals("v1 v1", applyEdit("v0 v0", "v0", "v1", all = true))
        assertEquals("v1 v0", applyEdit("v0 v0", "v0", "v1", all = false))
        assertNull(applyEdit("abc", "zzz", "q"))
        assertNull(applyEdit("abc", "", "q"))
        assertNull(applyEdit("abc", "abc", "abc"))
    }

    // ── catalogue wiring ────────────────────────────────────────────────────
    @Test
    fun repository_tools_are_in_the_catalogue_with_their_arguments() {
        val specs = toolSpecsFrom(toolsPrompt()).associateBy { it.name }
        assertEquals(listOf("path"), specs["repo_scan"]?.args)
        assertEquals(listOf("path", "query"), specs["repo_find"]?.args)
        assertEquals(listOf("path", "file", "find", "replace", "all"), specs["repo_edit"]?.args)
        assertEquals(listOf("path"), specs["repo_diff"]?.args)
        assertEquals(listOf("path", "message"), specs["repo_commit"]?.args)
        assertEquals(listOf("path"), specs["repo_push"]?.args)
        assertEquals(listOf("url", "path"), specs["git_clone"]?.args)
    }

    @Test
    fun repository_aliases_normalise_to_the_real_tool() {
        val pairs = mapOf("repo" to "repo_scan", "repo_search" to "repo_find", "grep" to "repo_find", "commit" to "repo_commit", "push" to "repo_push")
        for ((alias, real) in pairs) {
            val (name, _) = normalizeToolCall(JSONObject().put("tool", alias))
            assertEquals("alias $alias", real, name)
        }
        val (n, a) = normalizeToolCall(JSONObject("""{"tool":"repo_edit","path":"~/proj/demo","file":"README.md","find":"old","replace":"new","all":true}"""))
        assertEquals("repo_edit", n)
        assertNotNull(a.getString("find"))
        assertTrue(a.getBoolean("all"))
    }

    // ── safe GitHub CLI check ──────────────────────────────────────────────
    @Test
    fun classifies_gh_auth_status_into_clear_states() {
        val ok = parseGhAuth("github.com\n  Logged in to github.com account amramr01200 (keyring)\n  Token scopes: repo\nGH_EXIT=0", 0)
        assertTrue(ok.ok); assertEquals("ok", ok.state)
        val none = parseGhAuth("You are not logged in to any GitHub hosts. Run gh auth login to authenticate.\nGH_EXIT=1", 1)
        assertFalse(none.ok); assertEquals("not_logged_in", none.state)
        assertEquals("no_cli", parseGhAuth("GH_MISSING", -1).state)
        assertEquals("unknown", parseGhAuth("something else", 2).state)
    }

    @Test
    fun gh_auth_probe_is_read_only_and_never_prints_a_token() {
        val cmd = repoAuthCommand()
        assertTrue(cmd.contains("gh auth status"))
        assertTrue(cmd.contains("command -v gh"))
        assertTrue(cmd.contains("***TOKEN***"))
        assertEquals(0, ghAuthExit("blah\nGH_EXIT=0"))
        assertEquals(-1, ghAuthExit("no marker here"))
    }

    @Test
    fun missing_token_message_explains_exactly_what_to_run() {
        assertTrue(repoAuthMessage(parseGhAuth("GH_MISSING", -1)).contains("pkg install -y gh"))
        assertTrue(repoAuthMessage(parseGhAuth("You are not logged in", 1)).contains("gh auth login"))
        assertTrue(repoAuthMessage(parseGhAuth("Logged in to github.com account x", 0)).contains("signed in"))
    }

    @Test
    fun recognises_git_messages_that_mean_no_credential() {
        assertTrue(repoSaysNoAccess("fatal: could not read Username for 'https://github.com': terminal prompts disabled"))
        assertTrue(repoSaysNoAccess("remote: Repository not found."))
        assertTrue(repoSaysNoAccess("fatal: Authentication failed for 'https://github.com/x/y.git/'"))
        assertFalse(repoSaysNoAccess("Cloning into 'x'...\ndone."))
    }

    // ── full path: clone → scan → edit → diff ─────────────────────────────
    @Test
    fun full_path_chains_link_clone_scan_edit_and_diff() {
        // 1) git_clone: the link is parsed and the clone folder is safe to use
        val ref = parseRepoUrl("https://github.com/amramr01200/AITermux/tree/main/app")!!
        assertEquals("amramr01200/AITermux", ref.slug)
        assertEquals("https://github.com/amramr01200/AITermux.git", ref.cloneUrl)
        assertEquals("main", ref.branch)
        assertEquals("app", ref.subPath)
        val dir = repoSafePath(ref.dirName)!!
        assertEquals("AITermux", dir)

        // 2) repo_scan: the scan command covers branch, remote, log and files
        val scan = repoScanCommand(dir)!!
        assertTrue(scan.contains("rev-parse --abbrev-ref HEAD"))
        assertTrue(scan.contains("git -C \"$dir\" remote -v"))
        assertTrue(scan.contains("log --oneline -n 8"))
        assertTrue(scan.contains("=== files ==="))

        // 3) repo_edit: the literal replacement changes only the wanted text
        val before = "val x = 1\nval y = 2\n"
        val after = applyEdit(before, "val x = 1", "val x = 42")!!
        assertTrue(after.contains("val x = 42"))
        assertTrue(after.contains("val y = 2"))
        assertNull(applyEdit(before, "missing", "x"))

        // 4) repo_diff: the diff command shows stat and the first 4000 chars of the patch
        val diff = repoDiffCommand(dir)!!
        assertTrue(diff.contains("git -C \"$dir\" diff --stat"))
        assertTrue(diff.contains("head -c 4000"))
    }

    // ── repo_edit path guard ──────────────────────────────────────────────
    @Test
    fun repo_edit_accepts_only_a_safe_clone_folder_and_a_file_inside_it() {
        assertNull(repoEditPathError("AITermux", "README.md"))
        assertNull(repoEditPathError("~/proj/app", "src/main/Main.kt"))
        assertTrue(repoEditPathError("../etc", "passwd")!!.contains("unsafe or empty repository path"))
        assertTrue(repoEditPathError("/etc", "passwd")!!.contains("unsafe or empty repository path"))
        assertTrue(repoEditPathError("AITermux", "../outside.txt")!!.contains("unsafe file path"))
        assertTrue(repoEditPathError("AITermux", "/etc/passwd")!!.contains("unsafe file path"))
        assertTrue(repoEditPathError("AITermux", "a/../../b")!!.contains("unsafe file path"))
    }

    // ── invalid clone link ────────────────────────────────────────────────
    @Test
    fun invalid_clone_links_are_rejected_before_any_command() {
        assertEquals("https://github.com/amramr01200/AITermux.git", resolveRepoClone("https://github.com/amramr01200/AITermux").url)
        assertEquals("https://github.com/o/r.git", resolveRepoClone("git@github.com:o/r.git").url)
        assertEquals("ssh://git@host/x.git", resolveRepoClone("ssh://git@host/x.git").url)
        for (bad in listOf("", "not a url", "not-a-repo", "javascript:alert(1)", "https://github.com/../etc", "ftp://x/y")) {
            val r = resolveRepoClone(bad)
            assertNull(r.url)
            assertTrue(r.error!!.startsWith("error: unsupported or unsafe repository link"))
        }
    }

    // ── repo_scan failure path ────────────────────────────────────────────
    @Test
    fun repo_scan_reports_a_nonzero_exit_as_a_clear_error() {
        assertTrue(repoScanResult(0, "=== branch ===\nmain\n=== files ===\n42").startsWith("=== branch ==="))
        val bad = repoScanResult(128, "fatal: not a git repository (or any parent): AITermux\n")
        assertTrue(bad.startsWith("error: repo_scan failed (exit 128)"))
        assertTrue(bad.contains("not a git repository"))
        assertTrue(bad.contains("fatal: not a git repository"))
        val missing = repoScanResult(2, "fatal: cannot change to '/x': No such file or directory")
        assertTrue(missing.contains("does not exist") && missing.contains("exit 2"))
        assertTrue(repoScanResult(1, "").startsWith("error: repo_scan failed (exit 1)"))
        val cmd = repoScanCommand("~/proj/demo")!!
        assertTrue(cmd.contains("rev-parse --git-dir"))
        assertTrue(cmd.contains("exit 128"))
    }
}
