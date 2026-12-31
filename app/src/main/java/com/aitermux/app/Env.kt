package com.aitermux

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The app's own shell environment: no external Termux app required.
 *
 * - Private filesystem under filesDir/env (HOME = env/home), its own bin/ and tmp/.
 * - Commands run with Android's /system/bin/sh (mksh) + the toybox applets (ls, cat, grep, sed, find, tar, ...).
 * - A small preamble defines shims (pkg, apt, pip, npm, node, proot-distro, setsid, nohup, termux-wake-lock) so a
 *   command written for Termux never dies with "not found" — the shims explain what is not available here.
 * - curl / wget are handled by the app itself (OkHttp), because Android ships no curl.
 *
 * When the external Termux app is installed, [useBuiltin] is false in "auto" mode and commands keep going to Termux.
 */
object Env {
    private const val PRE = "preamble.sh"
    private const val RUN = "runner.sh"

    fun root(c: Context): File = File(c.applicationContext.filesDir, "env")
    fun home(c: Context): File = File(root(c), "home")

    /** "builtin" when the app's own environment must be used, false when the external Termux app should run commands. */
    fun useBuiltin(c: Context): Boolean = when (Store.envMode) {
        "builtin" -> true
        "external" -> false
        else -> !Termux.installed(c)
    }

    fun activeName(c: Context): String = if (useBuiltin(c)) t("البيئة الداخلية (بدون Termux)", "Built-in environment (no Termux)")
        else t("Termux الخارجي", "External Termux")

    private fun sq(s: String) = "'" + s.replace("'", "'\\''") + "'"

    private const val PREAMBLE_SHIMS = """#!/system/bin/sh
# AI+Termux built-in environment: sourced before every command.
pkg() { echo "[ai-termux] pkg/apt غير متاحة في البيئة الداخلية (لا يوجد Termux). المتاح: sh, ls, cat, grep, sed, awk, find, tar, gzip, mkdir, cp, mv, rm, curl, wget. | pkg/apt are not available in the built-in environment; use the app's own tools."; return 1; }
apt() { pkg "${'$'}@"; }
apt-get() { pkg "${'$'}@"; }
dpkg() { pkg "${'$'}@"; }
pip() { echo "[ai-termux] pip غير متاح في البيئة الداخلية. | pip is not available in the built-in environment."; return 1; }
pip3() { pip "${'$'}@"; }
npm() { echo "[ai-termux] npm/node غير متاح في البيئة الداخلية. | npm/node is not available in the built-in environment."; return 1; }
node() { npm "${'$'}@"; }
proot-distro() { echo "[ai-termux] proot-distro يحتاج تطبيق Termux الخارجي. | proot-distro needs the external Termux app."; return 1; }
termux-wake-lock() { :; }
termux-wake-unlock() { :; }
which() { command -v "${'$'}1"; }
setsid() { [ "${'$'}1" = "-f" ] && shift; ( "${'$'}@" & ); }
nohup() { "${'$'}@"; }
"""

    /** Creates the private folders and the shell preamble/runner. Idempotent; returns the environment root. */
    @Synchronized fun ensure(c: Context): File {
        val d = root(c); val h = home(c)
        listOf(h, File(d, "bin"), File(d, "tmp"), File(h, ".aitermux"), File(h, ".cache"), File(h, "projects")).forEach { it.mkdirs() }
        val pre = File(d, PRE)
        val want = PREAMBLE_SHIMS +
            "export HOME=" + sq(h.absolutePath) + "\n" +
            "export ENV_ROOT=" + sq(d.absolutePath) + "\n" +
            "export TMPDIR=\"\$ENV_ROOT/tmp\"\n" +
            "export PATH=\"\$ENV_ROOT/bin:/system/bin:/system/xbin:/vendor/bin:/product/bin:\$PATH\"\n" +
            "export LANG=C.UTF-8\n" +
            "cd \"\$HOME\" 2>/dev/null\n"
        if (!pre.exists() || pre.readText() != want) pre.writeText(want)
        val run = File(d, RUN)
        val rtxt = "#!/system/bin/sh\n. \"\$1\"\n. \"\$2\"\n"
        if (!run.exists() || run.readText() != rtxt) run.writeText(rtxt)
        return d
    }

    private fun baseEnv(c: Context): MutableMap<String, String> = mutableMapOf(
        "HOME" to home(c).absolutePath,
        "ENV_ROOT" to root(c).absolutePath,
        "TMPDIR" to File(root(c), "tmp").absolutePath,
        "PATH" to root(c).absolutePath + "/bin:/system/bin:/system/xbin:/vendor/bin:/product/bin",
        "LANG" to "C.UTF-8",
        "TERM" to "dumb",
        "ANDROID_ROOT" to "/system",
        "ANDROID_DATA" to "/data"
    )

    private fun clip(s: String): String = if (s.length <= 20000) s.trim() else s.takeLast(20000).trim()

    /** curl/wget through the app's own HTTP client (GET only; supports -o / --output). null = not a simple fetch, run in sh. */
    private suspend fun netCommand(cmd: String, h: File): Pair<Int, String>? {
        val t = cmd.trim()
        if (t.contains('\n') || t.contains('|') || t.contains(';') || t.contains("&&") || t.contains(">")) return null
        val m = Regex("^(curl|wget)\\s+(.+)$").find(t) ?: return null
        val toks = m.groupValues[2].split(Regex("\\s+"))
        val url = toks.firstOrNull { it.startsWith("http://") || it.startsWith("https://") } ?: return null
        var out: String? = null
        var i = 0
        while (i < toks.size) {
            if ((toks[i] == "-o" || toks[i] == "--output" || toks[i] == "-O") && i + 1 < toks.size && !toks[i + 1].startsWith("-")) out = toks[i + 1]
            i++
        }
        val (code, body) = Api.call("GET", url)
        if (code !in 200..299) return code to "HTTP $code"
        if (out != null) {
            val rel = out.removePrefix("~/").removePrefix("/").ifBlank { "download" }.replace("\"", "")
            val f = File(h, rel); f.parentFile?.mkdirs(); f.writeText(body)
            return 0 to ("saved " + f.length() + " bytes to ~/" + rel)
        }
        return 0 to clip(body)
    }

    private fun runProc(args: List<String>, c: Context, timeoutMs: Long): Pair<Int, String> {
        val pb = ProcessBuilder(args).redirectErrorStream(true)
        pb.environment().putAll(baseEnv(c))
        val p = pb.start()
        runCatching { p.outputStream.close() }
        val buf = ByteArrayOutputStream()
        val reader = Thread { runCatching { p.inputStream.use { it.copyTo(buf) } } }
        reader.isDaemon = true
        reader.start()
        val finished = p.waitFor(timeoutMs.coerceAtLeast(1000), TimeUnit.MILLISECONDS)
        if (!finished) runCatching { p.destroyForcibly() }
        runCatching { reader.join(1500) }
        val text = String(buf.toByteArray(), Charsets.UTF_8)
        val code = if (finished) runCatching { p.exitValue() }.getOrDefault(-1) else -1
        return code to clip(text)
    }

    /** Runs one command in the built-in environment. Returns (exitCode, output); null only on an unexpected failure. */
    suspend fun exec(c: Context, cmd: String, timeoutMs: Long = 60000): Pair<Int, String>? = withContext(Dispatchers.IO) {
        runCatching {
            val d = ensure(c)
            netCommand(cmd, home(c))?.let { return@runCatching it }
            val ctl = File(d, "cmd.sh")
            ctl.writeText(cmd + "\n")
            runProc(listOf("/system/bin/sh", File(d, RUN).absolutePath, File(d, PRE).absolutePath, ctl.absolutePath), c, timeoutMs)
        }.getOrNull()
    }

    /** Fire-and-forget execution (for starting local servers), output goes to env/spawn.log. */
    fun spawn(c: Context, cmd: String): Boolean = runCatching {
        val d = ensure(c)
        val ctl = File(d, "spawn.sh")
        ctl.writeText(cmd + "\n")
        val pb = ProcessBuilder("/system/bin/sh", File(d, RUN).absolutePath, File(d, PRE).absolutePath, ctl.absolutePath)
        pb.environment().putAll(baseEnv(c))
        pb.redirectErrorStream(true)
        pb.redirectOutput(File(d, "spawn.log"))
        pb.start()
        true
    }.getOrDefault(false)
}

/** Quick environment check shown in Settings. */
suspend fun runEnvCheck(act: MainActivity): String {
    Env.ensure(act)
    val x = Termux.execWait(act, "echo SHELL_OK; uname -a; pwd; ls -la ~ | head -n 20", 30000)
    return if (x == null) "✗ " + t("لا استجابة", "no response")
    else "✓ " + Env.activeName(act) + "\n[" + x.first + "]\n" + x.second.take(600)
}
