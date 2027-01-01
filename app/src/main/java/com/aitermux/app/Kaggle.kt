package com.aitermux

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Kaggle كمساحة دماغ مجانية: مجموعة بيانات تحمل brain.json (نفس نسخة بقية المساحات).
 * المصادقة: kaggle.json القياسي {username, key} محفوظ في tokens.
 */
object Kaggle {
    private const val API = "https://www.kaggle.com/api/v1"

    fun user(): String = Store.tokens["kg_user"] ?: ""
    fun key(): String = Store.tokens["kg_key"] ?: ""
    fun dataset(): String = Store.tokens["kg_dataset"] ?: "aitermux-brain"
    fun ready(): Boolean = user().isNotBlank() && key().isNotBlank()

    private fun auth(): String =
        "Basic " + android.util.Base64.encodeToString((user() + ":" + key()).toByteArray(), android.util.Base64.NO_WRAP)

    fun saveJson(json: String): String {
        val o = runCatching { JSONObject(json.trim()) }.getOrElse { return "✗ " + t("JSON غير صالح", "Invalid JSON") }
        val u = o.optString("username"); val k = o.optString("key")
        if (u.isBlank() || k.isBlank()) return "✗ " + t("الملف يجب أن يحتوي username و key", "The file must contain username and key")
        Store.tokens["kg_user"] = u
        Store.tokens["kg_key"] = k
        Store.save()
        return "✓ Kaggle: " + u
    }

    private fun metadata(): String = JSONObject()
        .put("title", dataset().replace('-', ' '))
        .put("id", user() + "/" + dataset())
        .put("licenses", JSONArray().put(JSONObject().put("name", "CC0-1.0")))
        .toString()

    private fun zipBrain(): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            z.putNextEntry(ZipEntry("brain.json"))
            z.write(brainJson().toByteArray())
            z.closeEntry()
            z.putNextEntry(ZipEntry("dataset-metadata.json"))
            z.write(metadata().toByteArray())
            z.closeEntry()
        }
        return bos.toByteArray()
    }

    private fun post(url: String, zip: ByteArray, extra: Map<String, String> = emptyMap()): Pair<Int, String> {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("files", "brain.zip", zip.toRequestBody("application/zip".toMediaType()))
            .apply { for ((k, v) in extra) addFormDataPart(k, v) }
            .build()
        val req = Request.Builder().url(url).header("Authorization", auth()).post(body).build()
        return Api.http.newCall(req).execute().use { it.code to (it.body?.string() ?: "") }
    }

    suspend fun push(): String = withContext(Dispatchers.IO) {
        if (!ready()) return@withContext "✗ " + t("أضف kaggle.json أولاً", "Add kaggle.json first")
        val zip = zipBrain()
        val (c1, b1) = post("$API/datasets/create/new", zip, mapOf("metadata" to metadata()))
        if (c1 in 200..299) return@withContext "✓ kaggle: " + t("أُنشئت المجموعة ", "dataset created ") + user() + "/" + dataset()
        val (c2, b2) = post("$API/datasets/create/version/" + user() + "/" + dataset(), zip,
            mapOf("versionNotes" to (t("تحديث الدماغ ", "brain update ") + System.currentTimeMillis())))
        if (c2 in 200..299) "✓ kaggle: " + t("حُدِّثت المجموعة", "dataset updated")
        else "✗ kaggle HTTP $c1/$c2: " + (b1.ifBlank { b2 }).take(160)
    }

    private fun readEntry(z: ZipInputStream): ByteArray {
        val bos = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) { val n = z.read(buf); if (n <= 0) break; bos.write(buf, 0, n) }
        return bos.toByteArray()
    }

    suspend fun pull(): String = withContext(Dispatchers.IO) {
        if (!ready()) return@withContext "✗ " + t("أضف kaggle.json أولاً", "Add kaggle.json first")
        val req = Request.Builder().url("$API/datasets/download/" + user() + "/" + dataset()).header("Authorization", auth()).get().build()
        val (code, bytes) = Api.http.newCall(req).execute().use { r -> r.code to (r.body?.bytes() ?: ByteArray(0)) }
        if (code !in 200..299) return@withContext "✗ kaggle HTTP $code"
        ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            var e = z.nextEntry
            while (e != null) {
                if (e.name.endsWith("brain.json")) {
                    val txt = readEntry(z).toString(Charsets.UTF_8)
                    return@withContext "✓ kaggle ← " + mergeBrain(txt)
                }
                e = z.nextEntry
            }
        }
        "✗ kaggle: " + t("لا brain.json في المجموعة", "no brain.json in the dataset")
    }

    suspend fun check(): String = withContext(Dispatchers.IO) {
        if (!ready()) return@withContext "✗ " + t("لا بيانات اعتماد", "no credentials")
        val req = Request.Builder().url("$API/datasets/list?user=" + user() + "&pageSize=1").header("Authorization", auth()).get().build()
        val (c, b) = Api.http.newCall(req).execute().use { it.code to (it.body?.string() ?: "") }
        if (c in 200..299) "✓ Kaggle OK (" + user() + ")" else "✗ Kaggle HTTP $c: " + b.take(140)
    }
}
