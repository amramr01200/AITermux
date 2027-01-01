package com.aitermux

import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File

/** تحديث ذاتي حقيقي: يقرأ آخر Release على GitHub، ينزّل الـAPK، ويثبّته. */
object SemsemUpdate {
    private const val REPO = "amramr01200/AITermux"
    private const val MIME = "application/vnd.android.package-archive"

    fun current(): Long = runCatching { BuildConfig.VERSION_CODE.toLong() }.getOrDefault(0L)

    private suspend fun latest(): Triple<String, String, Long>? = withContext(Dispatchers.IO) {
        val h = mapOf("Accept" to "application/vnd.github+json", "User-Agent" to "AITermux")
        val r = runCatching { Api.callH("GET", "https://api.github.com/repos/$REPO/releases/latest", h) }.getOrNull()
            ?: return@withContext null
        if (r.first !in 200..299) return@withContext null
        val j = runCatching { JSONObject(r.second) }.getOrNull() ?: return@withContext null
        val tag = j.optString("tag_name")
        val apk = j.optJSONArray("assets")?.let { a ->
            (0 until a.length()).map { a.getJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk") }?.optString("browser_download_url")
        } ?: ""
        Triple(tag, apk, tag.filter { it.isDigit() }.toLongOrNull() ?: 0L)
    }

    private fun install(act: MainActivity, f: File): String = runCatching {
        val uri = FileProvider.getUriForFile(act, act.packageName + ".fp", f)
        act.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, MIME)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        "⬇ نُزّل ${f.length() / 1024}KB — أكمل التثبيت"
    }.getOrElse { "⬇ الملف في ${f.absolutePath} — افتحه يدوياً: " + (it.message ?: "") }

    suspend fun checkAndInstall(act: MainActivity): String = withContext(Dispatchers.IO) {
        val l = latest() ?: return@withContext "✗ لا إصدار منشور على GitHub بعد"
        if (l.third <= current()) return@withContext "✓ أحدث نسخة (${current()}) · آخر إصدار ${l.first}"
        if (l.second.isBlank()) return@withContext "⬆ ${l.first} متاح لكن بلا APK"
        val f = File(act.cacheDir, "semsem-${l.first}.apk")
        runCatching {
            Api.http.newCall(Request.Builder().url(l.second).build()).execute().use { r ->
                if (!r.isSuccessful) error("HTTP ${r.code}")
                f.outputStream().use { o -> r.body!!.byteStream().copyTo(o) }
            }
        }.onFailure { return@withContext "✗ التنزيل فشل: " + (it.message ?: "") }
        install(act, f)
    }
}
