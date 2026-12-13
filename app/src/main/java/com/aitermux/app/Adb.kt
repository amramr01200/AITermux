package com.aitermux

import kotlinx.coroutines.*

/** Wireless ADB (Android 11+): pair and connect from inside Termux, for debugging your own device(s) only. */
fun adbRecipe() = Recipe(uid(), "android-tools (adb)", "pkg install -y android-tools", "", 0, "command -v adb", t("عميل ADB لتصحيح لاسلكي. لا يعمل إلا على جهاز بعد تفعيل خيارات المطور وتصحيح الأخطاء اللاسلكي.", "ADB client for wireless debugging. Only works after enabling Developer options and Wireless debugging on the target device."))

private suspend fun adbCmd(act: MainActivity, args: String): String {
    val x = Termux.execWait(act, "command -v adb >/dev/null 2>&1 || pkg install -y android-tools >/dev/null 2>&1; adb $args 2>&1", 30000)
    return x?.second?.trim().orEmpty().ifBlank { t("لا رد", "no reply") }
}

suspend fun adbPair(act: MainActivity, hostPort: String, code: String): String {
    if (hostPort.isBlank() || code.isBlank()) return t("أدخل عنوان الإقران والرمز من إعدادات أندرويد ← خيارات المطور ← تصحيح الأخطاء اللاسلكي ← إقران جهاز", "Enter the pairing address and code from Android Settings → Developer options → Wireless debugging → Pair device")
    val out = adbCmd(act, "pair ${hostPort.trim()} ${code.trim()}")
    logCmd("adb pair $hostPort", if (out.contains("Successfully", true)) 0 else 1, out.take(160))
    return out
}

suspend fun adbConnect(act: MainActivity, hostPort: String): String {
    if (hostPort.isBlank()) return t("أدخل عنوان الاتصال (IP:المنفذ) الظاهر في شاشة تصحيح الأخطاء اللاسلكي", "Enter the connect address (IP:port) shown on the Wireless debugging screen")
    val out = adbCmd(act, "connect ${hostPort.trim()}")
    logCmd("adb connect $hostPort", if (out.contains("connected", true)) 0 else 1, out.take(160))
    return out
}

suspend fun adbDevices(act: MainActivity): String = adbCmd(act, "devices -l")
