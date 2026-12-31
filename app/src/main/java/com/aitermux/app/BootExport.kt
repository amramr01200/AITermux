package com.aitermux

import android.content.ContentValues
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File

/**
 * Saves the whole boot log as a text file so it can be kept or shared when something fails.
 * Two copies are written: one in the phone's Downloads/AITermux folder (visible in any file manager)
 * and one in the app cache (shared through the app's FileProvider).
 */

/** The text that goes into the file: a header with the date, then every BootLog line. */
fun bootLogText(): String = Boot.logText(BootLog.lines.toList(), System.currentTimeMillis())

/** Writes the file, remembers it in BootLog.lastSaved, and returns (cacheFile, publicPath). */
fun saveBootLogFile(act: MainActivity, text: String = bootLogText()): Pair<File, String> {
    val name = Boot.logFileName(System.currentTimeMillis())
    val bytes = text.toByteArray()
    val f = File(act.cacheDir, name)
    runCatching { f.writeBytes(bytes) }
    BootLog.lastSaved = f
    val pub = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val v = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AITermux")
            }
            val uri = act.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)
            if (uri != null) act.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            (Environment.DIRECTORY_DOWNLOADS + "/AITermux/" + name)
        } else {
            val d = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "AITermux")
            d.mkdirs()
            val g = File(d, name)
            g.writeBytes(bytes)
            g.absolutePath
        }
    }.getOrNull().orEmpty()
    return f to pub
}

/** Saves the log and opens the system share sheet with the file attached. */
fun shareBootLog(act: MainActivity) {
    val (f, _) = saveBootLogFile(act)
    runCatching {
        val u = FileProvider.getUriForFile(act, act.packageName + ".fp", f)
        val i = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_STREAM, u)
            .putExtra(Intent.EXTRA_SUBJECT, "AI+Termux — boot log")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        act.startActivity(Intent.createChooser(i, t("مشاركة سجل التهيئة", "Share boot log")))
    }
}
