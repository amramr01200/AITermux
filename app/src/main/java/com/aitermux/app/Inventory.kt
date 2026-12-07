package com.aitermux

import android.content.Context
import android.content.pm.ApplicationInfo

data class AppInfo(val label: String, val pkg: String, val ver: String, val system: Boolean)

fun installedApps(ctx: Context): List<AppInfo> = runCatching {
    val pm = ctx.packageManager
    pm.getInstalledApplications(0).map { ai ->
        val ver = runCatching { pm.getPackageInfo(ai.packageName, 0).versionName ?: "" }.getOrDefault("")
        AppInfo(pm.getApplicationLabel(ai).toString(), ai.packageName, ver, (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0)
    }.sortedBy { it.label.lowercase() }
}.getOrDefault(emptyList())

/** Scans the phone's apps and the Termux programs; the summary is stored so the assistant always knows what you have. */
suspend fun scanInventory(act: MainActivity): String {
    val apps = installedApps(act)
    val user = apps.filter { !it.system }
    val tx = Termux.execWait(act, "pkg list-installed 2>/dev/null | cut -d/ -f1 | grep -v '^Listing' | tr '\\n' ' ' | head -c 3000; echo; echo '--pip--'; pip list 2>/dev/null | awk 'NR>2{print \$1}' | tr '\\n' ' ' | head -c 1500; echo; echo '--npm--'; npm ls -g --depth=0 2>/dev/null | tail -n +2 | sed 's/.*── //' | tr '\\n' ' ' | head -c 800", 90000)?.second.orEmpty()
    val sb = StringBuilder()
    sb.append("Android apps: ${user.size} user, ${apps.size - user.size} system.\n")
    sb.append("User apps: " + user.take(90).joinToString(", ") { it.label + (if (it.ver.isNotBlank()) " " + it.ver else "") } + "\n")
    if (tx.isNotBlank()) sb.append("Termux packages / pip / npm:\n").append(tx.take(5200))
    Store.inventory = sb.toString()
    Store.saveRecipes()
    return "✓ " + t("تطبيقات المستخدم: ", "User apps: ") + user.size + " · " + t("النظام: ", "system: ") + (apps.size - user.size) + (if (tx.isBlank()) "\n" + t("(تعذّر قراءة Termux)", "(could not read Termux)") else " · Termux ✓")
}
