package com.aitermux

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Open-source security toolbox (latest releases) for web/vulnerability testing of targets the owner owns or is
 * authorised to test. Installed inside Termux (Go tools from ProjectDiscovery + ffuf + amass + nmap + sqlmap);
 * every scan is confirmed.
 */
const val SEC_RECIPE = "Security toolbox (latest OSS)"
const val SEC_INSTALL = "pkg install -y golang git nmap sqlmap python && export PATH=\$PATH:\$HOME/go/bin && " +
    "go install github.com/projectdiscovery/nuclei/v3/cmd/nuclei@latest && " +
    "go install github.com/projectdiscovery/httpx/cmd/httpx@latest && " +
    "go install github.com/projectdiscovery/subfinder/v2/cmd/subfinder@latest && " +
    "go install github.com/projectdiscovery/katana/cmd/katana@latest && " +
    "go install github.com/projectdiscovery/naabu/v2/cmd/naabu@latest && " +
    "go install github.com/projectdiscovery/dnsx/cmd/dnsx@latest && " +
    "go install github.com/projectdiscovery/tlsx/cmd/tlsx@latest && " +
    "go install github.com/ffuf/ffuf/v2@latest && " +
    "go install github.com/owasp-amass/amass/v5/cmd/amass@latest && echo SEC_TOOLS_OK"
const val SEC_CHECK = "export PATH=\$PATH:\$HOME/go/bin; command -v nuclei && command -v httpx && command -v subfinder && command -v ffuf && command -v tlsx && command -v amass && command -v nmap && command -v sqlmap"

fun secRecipes(): List<Recipe> = listOf(Recipe(uid(), SEC_RECIPE, SEC_INSTALL, "", 0, SEC_CHECK,
    t("أحدث أدوات فحص المواقع والثغرات مفتوحة المصدر: nuclei وhttpx وsubfinder وkatana وnaabu وdnsx وtlsx (من ProjectDiscovery، تُثبَّت بأحدث إصدار عبر Go) وffuf (كشف المسارات) وamass (تعداد النطاقات الفرعية) وnmap وsqlmap. للاستخدام على أهداف تملكها أو مصرَّح لك بفحصها فقط؛ كل فحص يُطلب تأكيدك.",
        "Latest open-source web/vulnerability testing tools: nuclei, httpx, subfinder, katana, naabu, dnsx, tlsx (ProjectDiscovery, latest release via Go), ffuf (path discovery), amass (subdomain enumeration), plus nmap and sqlmap. Use only on targets you own or are authorised to test; every scan asks for your confirmation.")))

private val SEC_TOOLS = setOf("nuclei", "httpx", "subfinder", "katana", "naabu", "dnsx", "tlsx", "ffuf", "amass", "nmap", "sqlmap")
private val SEC_TARGET = Regex("^[A-Za-z0-9][A-Za-z0-9.\\-:/_?=&%]{2,200}$")

/** Runs one whitelisted tool against one validated target; asks the owner first. */
/** Pure command builder for one scanner tool (target already validated); null for an unknown tool. */
fun secCommand(tl: String, tg: String, ex: String): String? {
    val path = "export PATH=\$PATH:\$HOME/go/bin; "
    return when (tl) {
        "nuclei" -> path + "nuclei -u \"$tg\" -severity critical,high,medium -silent -nc $ex 2>&1 | tail -n 80"
        "httpx" -> path + "httpx -u \"$tg\" -title -tech-detect -status-code -silent $ex 2>&1 | tail -n 60"
        "subfinder" -> path + "subfinder -d \"$tg\" -silent $ex 2>&1 | tail -n 80"
        "katana" -> path + "katana -u \"$tg\" -silent $ex 2>&1 | tail -n 80"
        "naabu" -> path + "naabu -host \"$tg\" -silent $ex 2>&1 | tail -n 60"
        "dnsx" -> path + "dnsx -d \"$tg\" -silent $ex 2>&1 | tail -n 60"
        "tlsx" -> path + "tlsx -u \"$tg\" -silent $ex 2>&1 | tail -n 60"
        "ffuf" -> path + "mkdir -p ~/.aitermux; wl=~/.aitermux/ffuf-wl.txt; [ -f \"\$wl\" ] || printf '%s\\n' admin login api admin/login wp-admin .env .git/config robots.txt sitemap.xml backup index.php server-status > \"\$wl\"; case \"$tg\" in http*) u=\"$tg\" ;; *) u=\"https://$tg\" ;; esac; ffuf -u \"\$u/FUZZ\" -w \"\$wl\" -mc 200,204,301,302,403 -s $ex 2>&1 | tail -n 60"
        "amass" -> path + "amass enum -d \"$tg\" -silent $ex 2>&1 | tail -n 80"
        "nmap" -> "nmap -sV -Pn --top-ports 100 $ex \"$tg\" 2>&1 | tail -n 80"
        "sqlmap" -> "sqlmap -u \"$tg\" --batch --level 1 --risk 1 $ex 2>&1 | tail -n 60"
        else -> null
    }
}

suspend fun secRun(act: MainActivity, tool: String, target: String, extra: String = ""): String {
    val tl = tool.lowercase().trim()
    if (tl !in SEC_TOOLS) return "error: unknown tool; use one of: " + SEC_TOOLS.joinToString(", ")
    val tg = target.trim()
    if (!SEC_TARGET.matches(tg)) return "error: target must be a domain, IP or URL (no spaces or shell characters)"
    scopeVerdict(tg)?.let { return it }
    val ex = extra.filter { it.isLetterOrDigit() || it in " -_.=,/:@@" }.trim()
    val cmd = secCommand(tl, tg, ex) ?: return "error: unknown tool"
    if (!allowCmd(cmd)) return "the owner declined this scan"
    val x = Termux.execWait(act, cmd, 900000)
    logCmd("sec $tl $tg", x?.first ?: -1, x?.second?.takeLast(160) ?: "")
    return if (x == null) "error: no reply (install the toolbox first: recipe '$SEC_RECIPE')"
        else "exit ${x.first}\n" + x.second.takeLast(3000).ifBlank { "(no output)" }
}

@Composable fun SecCard(act: MainActivity, setDiag: (String) -> Unit) {
    G(t("أدوات فحص الثغرات (مفتوحة المصدر)", "Security testing toolbox (open source)"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("أحدث الأدوات: nuclei (فحص ثغرات بقوالب المشروع)، httpx (بصمة تقنية/عناوين)، subfinder (نطاقات فرعية)، katana (زحف عناوين)، naabu (منافذ)، dnsx، tlsx (شهادات TLS)، ffuf (كشف مسارات بمرجع صغير مدمج)، amass (تعداد نطاقات فرعية)، وأيضاً nmap وsqlmap — تُثبَّت داخل Termux بأحدث إصدار وتُشغَّل بطلب النموذج مع تأكيدك، على أهدافك أو ما لديك تصريح بفحصه فقط.",
        "The latest tools: nuclei (template-based vulnerability scanning), httpx (tech fingerprint/status), subfinder (subdomains), katana (crawl), naabu (ports), dnsx, tlsx (TLS certificates), ffuf (path discovery with a small built-in wordlist), amass (subdomain enumeration) — plus nmap and sqlmap. Installed in Termux at their latest release, run from the model's request with your confirmation, only on your own or authorised targets."), 12)
    Row {
        TextButton({
            Store.appScope.launch {
                setDiag(t("جارٍ تثبيت أدوات الأمان بأحدث إصدار… قد يستغرق دقائق", "Installing the latest security tools… may take minutes"))
                val fresh = secRecipes()[0]
                val cur = Store.recipes.firstOrNull { it.name == SEC_RECIPE }
                val r = if (cur == null) { Store.recipes.add(fresh); fresh } else {
                    val up = cur.copy(install = SEC_INSTALL, check = SEC_CHECK, notes = fresh.notes)
                    Store.recipes[Store.recipes.indexOf(cur)] = up
                    up
                }
                Store.saveRecipes()
                setDiag(runRecipe(act, r, "install"))
            }
        }) { Text(t("تثبيت / تحديث الأدوات", "Install / update tools"), color = Gold) }
        TextButton({
            Store.appScope.launch {
                val r = Store.recipes.firstOrNull { it.name == SEC_RECIPE } ?: secRecipes()[0].also { Store.recipes.add(it); Store.saveRecipes() }
                setDiag(runRecipe(act, r, "check"))
            }
        }) { Text(t("فحص التثبيت", "Check install"), color = Gold) }
    }
    G("nuclei · httpx · subfinder · katana · naabu · dnsx · tlsx · ffuf · amass · nmap · sqlmap", 11)
}
