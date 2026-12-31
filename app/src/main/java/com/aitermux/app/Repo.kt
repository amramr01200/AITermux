package com.aitermux

/**
 * Repository work: take a link, clone it, inspect it, search it, edit one file, see the diff,
 * commit locally and push when credentials exist. Pure helpers (URL parsing, path validation,
 * command building, literal text edit) are separated so they can be unit-tested without Android.
 */

/** A repository link broken into its parts; cloneUrl is the https clone address. */
data class RepoRef(
    val host: String,
    val owner: String,
    val name: String,
    val branch: String = "",
    val subPath: String = ""
) {
    val slug: String get() = owner + "/" + name
    val cloneUrl: String get() = "https://" + host + "/" + owner + "/" + name + ".git"
    val dirName: String get() = name
    fun describe(): String = host + "/" + slug +
        (if (branch.isNotEmpty()) " (branch " + branch + ")" else "") +
        (if (subPath.isNotEmpty()) " → " + subPath else "")
}

/**
 * Parses a repository link:
 * https://github.com/owner/repo[.git], https://github.com/owner/repo/tree/branch/path,
 * git@github.com:owner/repo.git, or github.com/owner/repo. Returns null when it is not a repo link.
 */
fun parseRepoUrl(raw: String): RepoRef? {
    var s = raw.trim()
    if (s.isEmpty()) return null
    s = s.substringBefore('#').substringBefore('?')
    s = s.removePrefix("https://").removePrefix("http://").removePrefix("ssh://").removePrefix("git@")
    if (s.contains(' ')) return null
    s = s.replace(':', '/').trimEnd('/')
    val seg = s.split('/').filter { it.isNotEmpty() }
    if (seg.size < 3) return null
    val host = seg[0].lowercase()
    if (!Regex("^[a-z0-9][a-z0-9.-]*\\.[a-z]{2,}$").matches(host)) return null
    if (!Regex("^[A-Za-z0-9._-]+$").matches(seg[1])) return null
    val name = seg[2].removeSuffix(".git")
    if (name.isEmpty() || !Regex("^[A-Za-z0-9._-]+$").matches(name)) return null
    if (seg[1] == "." || seg[1] == ".." || name == "." || name == "..") return null
    var branch = ""
    var sub = ""
    if (seg.size >= 5 && (seg[3] == "tree" || seg[3] == "blob")) {
        branch = seg[4]
        sub = seg.drop(5).joinToString("/")
        if (sub.contains("..")) return null
    }
    return RepoRef(host, seg[1], name, branch, sub)
}

/** A local repository path that is safe to use inside a shell command; null otherwise. */
fun repoSafePath(path: String): String? {
    val s = path.trim()
    if (s.isEmpty() || s.length > 200) return null
    if (s.startsWith("-") || s.contains("..")) return null
    return s.takeIf { Regex("^[A-Za-z0-9._/~-]+$").matches(it) }
}

/** A raw clone URL that is not a forge link (ssh, plain git server); null when unsafe. */
fun repoSafeUrl(url: String): String? {
    val s = url.trim()
    if (s.isEmpty() || s.length > 300 || s.contains(' ') || s.contains("..")) return null
    return s.takeIf { Regex("^(https://|ssh://|git@)[A-Za-z0-9._~:/@+-]+$").matches(it) }
}

/** POSIX single-quote quoting for arbitrary text (messages, search terms). */
fun repoShq(s: String): String = "'" + s.replace("'", "'\\''") + "'"

/** Path for a shell command: ~ is expanded, the rest is literal (safe chars only). */
private fun dqPath(p: String): String =
    "\"" + (if (p.startsWith("~/")) "\$HOME/" + p.removePrefix("~/") else p) + "\""

/** One scan command: branch, remote, log, changes, file count, tree, languages, README head. */
fun repoScanCommand(path: String): String? {
    val p = repoSafePath(path) ?: return null
    val d = dqPath(p)
    return "git -C $d rev-parse --git-dir >/dev/null 2>&1 || { echo \"fatal: not a git repository (or any parent): $d\"; exit 128; }; " +
        "echo '=== branch ==='; git -C $d rev-parse --abbrev-ref HEAD 2>&1; " +
        "echo '=== remote ==='; git -C $d remote -v 2>&1 | head -n 2; " +
        "echo '=== log ==='; git -C $d log --oneline -n 8 2>&1; " +
        "echo '=== changes ==='; git -C $d status --porcelain 2>&1 | head -n 20; " +
        "echo '=== files ==='; find $d -type f -not -path '*/.git/*' | wc -l; " +
        "echo '=== tree ==='; find $d -maxdepth 2 -not -path '*/.git*' | head -n 40 | sed \"s|$d/||\"; " +
        "echo '=== languages ==='; find $d -type f -not -path '*/.git/*' | sed 's|.*\\.||' | sort | uniq -c | sort -rn | head -n 10; " +
        "echo '=== readme ==='; head -c 1200 $d/README* 2>/dev/null | head -n 40"
}

/** Text search inside a cloned repository (40 hits). */
fun repoFindCommand(path: String, query: String): String? {
    val p = repoSafePath(path) ?: return null
    val q = query.trim().replace('\n', ' ')
    if (q.isEmpty() || q.length > 200) return null
    return "grep -rnI --exclude-dir=.git -e " + repoShq(q) + " " + dqPath(p) + " 2>/dev/null | head -n 40"
}

/** Working-tree diff: stat plus the first 4000 characters of the patch. */
fun repoDiffCommand(path: String): String? {
    val p = repoSafePath(path) ?: return null
    val d = dqPath(p)
    return "echo '=== stat ==='; git -C $d diff --stat 2>&1 | tail -n 20; " +
        "echo '=== patch ==='; git -C $d diff 2>&1 | head -c 4000"
}

/** Stage everything and commit locally with a quoted message. */
fun repoCommitCommand(path: String, message: String): String? {
    val p = repoSafePath(path) ?: return null
    val m = message.replace('\n', ' ').trim().take(200)
    if (m.isEmpty()) return null
    val d = dqPath(p)
    return "git -C $d add -A && git -C $d commit -m " + repoShq(m) + " 2>&1 | tail -n 6"
}

/** Push the current branch to its remote. */
fun repoPushCommand(path: String): String? {
    val p = repoSafePath(path) ?: return null
    return "git -C " + dqPath(p) + " push 2>&1 | tail -n 8"
}

/** Literal replace inside one file; null when there is nothing to replace. */
fun applyEdit(content: String, find: String, replace: String, all: Boolean = false): String? {
    if (find.isEmpty() || find == replace || !content.contains(find)) return null
    return if (all) content.replace(find, replace) else content.replaceFirst(find, replace)
}

private suspend fun repoExec(act: MainActivity, cmd: String, timeout: Long = 60000): String {
    val x = Termux.execWait(act, cmd, timeout) ?: return "error: no reply from Termux"
    return x.second.trim().ifEmpty { "(no output)" }
}

/** Clones the repository behind a link (validating the URL) into Termux. */
suspend fun repoClone(act: MainActivity, url: String, path: String): String {
    val ref = parseRepoUrl(url)
    val src = resolveRepoClone(url).url ?: return "error: unsupported or unsafe repository link. Give a link like https://github.com/owner/repo"
    val dir = repoSafePath(path.ifBlank { ref?.dirName ?: "" }) ?: return "error: unsafe or empty target folder '" + path + "'"
    val branchOpt = if (ref != null && ref.branch.isNotEmpty()) " -b " + repoShq(ref.branch) else ""
    val cmd = "git clone --depth 1" + branchOpt + " " + repoShq(src) + " " + dqPath(dir) + " 2>&1 | tail -n 12"
    if (!allowCmd(cmd)) return "the owner declined this command"
    val out = repoExec(act, cmd, 300000)
    if (repoSaysNoAccess(out)) return "✗ cannot clone " + (ref?.slug ?: src) +
        " — it is private or does not exist.\n" + repoAuthMessage(repoAuth(act)) +
        "\n--- git said ---\n" + out.take(400)
    if (out.startsWith("fatal") || out.contains("fatal:") || out.contains("error:")) return out.take(1200)
    return "cloned " + (ref?.slug ?: src) + " into " + dir + "\n" + out.take(500) +
        (if (ref != null && ref.subPath.isNotEmpty()) "\nthe link points at " + ref.subPath + " — search inside that folder" else "") +
        "\nnext: repo_scan {path: " + dir + "}"
}

/** Inspects a cloned repository. */
suspend fun repoScan(act: MainActivity, path: String): String {
    val cmd = repoScanCommand(path) ?: return "error: unsafe or empty repository path '" + path + "' (use ~/proj/name or a clone folder)"
    val x = Termux.execWait(act, cmd, 60000) ?: return "error: no reply from Termux"
    return repoScanResult(x.first, x.second)
}

/** Searches text inside a cloned repository. */
suspend fun repoFind(act: MainActivity, path: String, query: String): String {
    val cmd = repoFindCommand(path, query) ?: return "error: repo_find needs a safe path and a non-empty query"
    return repoExec(act, cmd, 60000).take(4000)
}

/** Working-tree diff of a cloned repository. */
suspend fun repoDiff(act: MainActivity, path: String): String {
    val cmd = repoDiffCommand(path) ?: return "error: unsafe or empty repository path"
    return repoExec(act, cmd, 60000).take(4000)
}

/** Replaces text in one file of the repository, through the owner-confirmed write_file path. */
suspend fun repoEdit(act: MainActivity, path: String, file: String, find: String, replace: String, all: Boolean): String {
    repoEditPathError(path, file)?.let { return it }
    val dir = repoSafePath(path) ?: return "error: unsafe or empty repository path"
    val rel = file.trim().removePrefix("./")
    if (find.isEmpty()) return "error: 'find' is empty"
    if (find == replace) return "error: 'find' and 'replace' are identical — nothing to change"
    val full = dir.trimEnd('/') + "/" + rel
    val old = Termux.execWait(act, "head -c 200000 " + dqPath(full) + " 2>&1", 60000)?.second
        ?: return "error: no reply from Termux"
    val hits = old.split(find).size - 1
    if (hits == 0) return "error: text not found in " + rel + " — use repo_find to locate the exact text"
    val updated = applyEdit(old, find, replace, all) ?: return "error: nothing to change"
    val w = writeFileTool(act, full, updated)
    return if (w.startsWith("error") || w.startsWith("the owner declined")) w
    else "edited " + rel + ": replaced " + (if (all) hits else 1) + " of " + hits + " occurrence(s). See repo_diff before committing."
}

/** Stages everything and commits locally (never pushes). */
suspend fun repoCommit(act: MainActivity, path: String, message: String): String {
    val cmd = repoCommitCommand(path, message) ?: return "error: repo_commit needs a safe path and a non-empty commit message"
    if (!allowCmd(cmd)) return "the owner declined this command"
    logCmd(cmd, 0, "")
    return repoExec(act, cmd, 120000).take(1500)
}

/** Pushes the current branch; explains the failure when credentials are missing. */
suspend fun repoPush(act: MainActivity, path: String): String {
    val cmd = repoPushCommand(path) ?: return "error: unsafe or empty repository path"
    if (!allowCmd(cmd)) return "the owner declined this command"
    val out = repoExec(act, cmd, 180000)
    return if (repoSaysNoAccess(out)) out.take(600) + "\npush needs a stored GitHub credential.\n" + repoAuthMessage(repoAuth(act))
    else out.take(1500)
}

/** Result of the safe GitHub CLI check. Never carries a token: the probe redacts any token it sees. */
data class RepoAuth(val ok: Boolean, val state: String, val detail: String)

/** Reads a `GH_EXIT=<n>` marker printed by [repoAuthCommand]; -1 when it is missing. */
fun ghAuthExit(out: String): Int =
    Regex("GH_EXIT=(\\d+)").find(out)?.groupValues?.get(1)?.toIntOrNull() ?: -1

/** Classifies `gh auth status` output: ok · not_logged_in · no_cli · unknown. Pure, unit-tested. */
fun parseGhAuth(out: String, exit: Int): RepoAuth {
    val text = out.trim()
    val low = text.lowercase()
    if (low.contains("gh_missing") || exit == 127) return RepoAuth(false, "no_cli", text)
    if (exit == 0 && (low.contains("logged in to") || low.contains("account "))) return RepoAuth(true, "ok", text)
    if (low.contains("not logged in") || low.contains("gh auth login") || low.contains("no oauth token"))
        return RepoAuth(false, "not_logged_in", text)
    return RepoAuth(false, "unknown", text)
}

/** Read-only shell probe: is gh installed, is somebody signed in, and never print a token. */
fun repoAuthCommand(): String =
    "if ! command -v gh >/dev/null 2>&1; then echo GH_MISSING; else " +
        "out=\$(gh auth status 2>&1); ec=\$?; " +
        "printf '%s\\n' \"\$out\" | sed -E 's/(gh[pousr]_|github_pat_)[A-Za-z0-9_]+/***TOKEN***/g'; " +
        "echo \"GH_EXIT=\$ec\"; fi"

/** Runs the check (a single read-only command) and returns its parsed state. */
suspend fun repoAuth(act: MainActivity): RepoAuth {
    val out = repoExec(act, repoAuthCommand(), 30000)
    return parseGhAuth(out, ghAuthExit(out))
}

/** A clear owner-facing message, including the exact commands to fix a missing token. */
fun repoAuthMessage(a: RepoAuth): String = when (a.state) {
    "ok" -> "✓ GitHub CLI is signed in (gh auth status: ok) — private repositories and pushing work."
    "no_cli" -> "✗ GitHub CLI (gh) is not installed in Termux, so a private repository cannot be opened.\n" +
        "Fix in Termux: pkg install -y gh   then   gh auth login   (GitHub.com → HTTPS → paste a token with the repo scope), then try again."
    "not_logged_in" -> "✗ No GitHub token found: gh is installed but nobody is signed in.\n" +
        "Fix in Termux: gh auth login   (GitHub.com → HTTPS → Login with a web browser or paste a token with the repo scope), then try again."
    else -> "✗ Could not confirm the GitHub sign-in" + (if (a.detail.isNotBlank()) ": " + a.detail.take(200) else "") +
        "\nFix in Termux: gh auth login   then try again."
}

/** True when git's message means the repository is private (or missing) and needs a credential. */
fun repoSaysNoAccess(out: String): Boolean {
    val l = out.lowercase()
    return listOf("authentication failed", "could not read username", "terminal prompts disabled",
        "repository not found", "permission denied", "access denied", "invalid username or password",
        "returned error: 404", "returned error: 403").any { l.contains(it) }
}

/** Guard used by repo_edit before touching anything: the clone folder must pass [repoSafePath] and the file must stay inside it. */
fun repoEditPathError(path: String, file: String): String? {
    val p = path.trim()
    if (p.startsWith("/") || p.startsWith("\\"))
        return "error: unsafe or empty repository path '" + p + "' — repo_edit only works inside a cloned repository folder"
    repoSafePath(p) ?: return "error: unsafe or empty repository path '" + p +
        "' — repo_edit only works inside a cloned repository folder"
    val rel = file.trim().removePrefix("./")
    if (rel.isEmpty() || rel.startsWith("/") || rel.contains("..") || rel.contains('\\') || !Regex("^[A-Za-z0-9._/-]+$").matches(rel))
        return "error: unsafe file path '" + file + "' — give a path inside the repository, e.g. app/src/main/java/Main.kt"
    return null
}

/** Result of validating a git_clone link: a safe clone URL, or the exact owner-facing error. */
data class RepoSource(val url: String?, val error: String?)

/** Validates a git_clone link before any command (pure): forge link → https clone URL, plain safe URL → itself, else error text. */
fun resolveRepoClone(link: String): RepoSource {
    val ref = parseRepoUrl(link)
    val src = ref?.cloneUrl ?: repoSafeUrl(link)
    return if (src == null) RepoSource(null, "error: unsupported or unsafe repository link. Give a link like https://github.com/owner/repo")
    else RepoSource(src, null)
}

/** Interprets a repo_scan run: exit 0 → the report, non-zero → a clear error naming the cause. Pure, unit-tested. */
fun repoScanResult(exit: Int, out: String): String {
    val text = out.trim()
    if (exit == 0) return text.ifEmpty { "(no output)" }.take(4000)
    val hint = when {
        text.contains("not a git repository", ignoreCase = true) -> "the folder is not a git repository — run git_clone first, or check the path"
        text.contains("No such file or directory", ignoreCase = true) -> "the folder does not exist — clone it first with git_clone"
        else -> "git could not inspect the folder"
    }
    return "error: repo_scan failed (exit " + exit + "): " + hint + "\n" + text.takeLast(600)
}
