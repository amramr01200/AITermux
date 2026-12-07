package com.aitermux

private const val SERVERS_SCRIPT = """for p in §(lsof -nP -iTCP -sTCP:LISTEN -t 2>/dev/null | sort -u); do port=§(lsof -nP -a -p §p -iTCP -sTCP:LISTEN 2>/dev/null | awk 'NR>1{print §9}' | sed 's/.*://' | head -1); echo "§port|§(readlink /proc/§p/cwd)|§(tr '\0' ' ' < /proc/§p/cmdline | cut -c1-300)"; done"""

/** Imports what already exists in Termux (manual packages, global npm tools, running servers, git projects) as saved recipes, skipping duplicates. */
suspend fun fetchTermuxTools(act: MainActivity): String {
    var added = 0
    var dup = 0
    fun has(name: String, start: String = "", port: Int = 0) =
        Store.recipes.any { it.name.equals(name, true) || (start.isNotBlank() && it.start == start) || (port > 0 && it.port == port) } ||
            Store.provs.any { it.name.equals(name, true) } || Store.tools.any { it.name.equals(name, true) }
    fun add(r: Recipe) { if (has(r.name, r.start, r.port)) dup++ else { Store.recipes.add(r); added++ } }

    val man = Termux.execWait(act, "apt-mark showmanual 2>/dev/null | head -n 400", 60000)?.second.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }
    for (p in man) {
        if (p.startsWith("lib") || p in BASE_PKGS || p.endsWith("-static") || !p.matches(Regex("[a-z0-9][a-z0-9+._-]*"))) continue
        add(Recipe(uid(), p, "pkg install -y $p", "", 0, "dpkg -s $p >/dev/null 2>&1", "Termux package"))
    }
    val npm = Termux.execWait(act, "npm ls -g --depth=0 2>/dev/null | tail -n +2 | sed 's/.*── //' | sed 's/@[0-9][^@]*\$//'", 60000)?.second.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() && it != "npm" && it != "corepack" && !it.startsWith("/") }
    for (n in npm) add(Recipe(uid(), n, "npm install -g $n", "", 0, "npm ls -g $n --depth=0 >/dev/null 2>&1", "global npm tool"))

    val srv = Termux.execWait(act, SERVERS_SCRIPT.replace('§', '$'), 90000)?.second.orEmpty().lines()
    for (l in srv) {
        val p = l.split('|', limit = 3)
        if (p.size < 3) continue
        val port = p[0].trim().toIntOrNull() ?: continue
        if (port <= 1024 || port == 8022) continue
        val cwd = p[1].trim(); val cmd = p[2].trim()
        if (cmd.isBlank()) continue
        val toks = cmd.split(Regex("\\s+"))
        val first = toks.first().substringAfterLast('/')
        val nm = if (first in setOf("node", "python", "python3", "bash", "sh", "npm", "npx")) (toks.getOrNull(1)?.substringAfterLast('/')?.substringBefore('.') ?: first) else first
        val start = (if (cwd.isNotBlank()) "cd '$cwd' && " else "") + "nohup $cmd > ~/aitermux-$port.log 2>&1 &"
        add(Recipe(uid(), "$nm:$port", "", start, port, "", "found running on :$port"))
    }
    val gits = Termux.execWait(act, "find ~ -maxdepth 2 -name .git -type d 2>/dev/null | head -n 40", 60000)?.second.orEmpty().lines().map { it.trim().removeSuffix("/.git") }.filter { it.isNotEmpty() }
    for (d in gits) add(Recipe(uid(), d.substringAfterLast('/'), "", "", 0, "[ -d '$d' ]", "git project at $d"))

    Store.saveRecipes()
    return "✓ " + t("أُضيف ", "Added ") + added + " · " + t("تخطّيتُ المكرر ", "skipped duplicates ") + dup
}
