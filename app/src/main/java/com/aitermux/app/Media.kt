package com.aitermux

import android.util.Base64
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Media inside the app: image generation (Pollinations, no key needed) saved into the active environment,
 * and video assembly with ffmpeg from those images (slideshow → MP4, H.264, optional audio).
 */

private val mediaHttp = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(180, TimeUnit.SECONDS).build()

private fun mediaEnc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

/** Writes bytes into the active environment (built-in env or Termux) via base64 chunks, like write_file does. */
private suspend fun mediaPush(act: MainActivity, path: String, bytes: ByteArray): String {
    val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
    Termux.execWait(act, "mkdir -p ~/.aitermux && : > ~/.aitermux/push.b64", 20000)
    for (ch in b64.chunked(48000)) {
        val x = Termux.execWait(act, "echo $ch >> ~/.aitermux/push.b64", 30000)
        if (x == null) return "error: no reply while pushing data"
    }
    val p = path.trim().let { if (it.startsWith("~/")) "\$HOME/" + it.removePrefix("~/") else it }.replace("\"", "")
    val cmd = "f=\"§P\"; mkdir -p \"§(dirname \"§f\")\"; base64 -d ~/.aitermux/push.b64 > \"§f\" && echo PUSHED".replace("§P", p).replace('§', '$')
    val x = Termux.execWait(act, cmd, 60000)
    return if (x != null && x.second.contains("PUSHED")) "" else "error: write failed " + (x?.second ?: "").takeLast(140)
}

/** Generates an image from a text prompt (Pollinations, no API key) and saves it in the active environment. */
suspend fun imageGen(act: MainActivity, prompt: String, out: String = "", width: Int = 1024, height: Int = 1024): String = withContext(Dispatchers.IO) {
    runCatching {
        val pr = prompt.trim()
        if (pr.isBlank()) return@runCatching "error: prompt is empty"
        val w = width.coerceIn(128, 2048)
        val h = height.coerceIn(128, 2048)
        val url = "https://image.pollinations.ai/prompt/" + mediaEnc(pr) + "?width=$w&height=$h&nologo=true&model=flux"
        val req = Request.Builder().url(url).header("User-Agent", "AITermux/1.0").get().build()
        var bytes = ByteArray(0)
        var ctype = ""
        var err = ""
        mediaHttp.newCall(req).execute().use { r ->
            if (!r.isSuccessful) err = "HTTP " + r.code + " — " + (r.body?.string() ?: "").take(160)
            else { ctype = r.header("Content-Type") ?: ""; bytes = r.body?.bytes() ?: ByteArray(0) }
        }
        if (err.isNotEmpty()) return@runCatching "error: " + err
        if (bytes.isEmpty() || !ctype.startsWith("image")) return@runCatching "error: the service did not return an image (" + ctype + ")"
        val dest = out.trim().ifBlank { "~/gen/img-" + System.currentTimeMillis() + ".jpg" }
        val pe = mediaPush(act, dest, bytes)
        if (pe.isNotEmpty()) pe else "✓ " + t("حُفظت الصورة: ", "Image saved: ") + dest + " (" + (bytes.size / 1024) + " KB, ${w}x${h})"
    }.getOrElse { "error: " + (it.message ?: "") }
}

/** Builds an MP4 slideshow from image paths with ffmpeg (1280x720, H.264, optional audio track). */
suspend fun videoSlideshow(act: MainActivity, images: String, out: String = "", seconds: Int = 3, audio: String = ""): String = withContext(Dispatchers.IO) {
    runCatching {
        val list = images.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        if (list.size < 2) return@runCatching "error: give at least two image paths (comma separated), e.g. ~/gen/a.jpg, ~/gen/b.jpg"
        val sec = seconds.coerceIn(1, 15)
        val dest = out.trim().ifBlank { "~/gen/video-" + System.currentTimeMillis() + ".mp4" }
        val txt = StringBuilder()
        for (p in list) txt.append("file '").append(p.replace("'", "")).append("'\nduration ").append(sec).append("\n")
        txt.append("file '").append(list.last().replace("'", "")).append("'\n")
        val pe = mediaPush(act, "~/.aitermux/slides.txt", txt.toString().toByteArray())
        if (pe.isNotEmpty()) return@runCatching pe
        val p = dest.trim().let { if (it.startsWith("~/")) "\$HOME/" + it.removePrefix("~/") else it }.replace("\"", "")
        val au = audio.trim()
        val audioIn = if (au.isNotBlank()) " -i \"$au\" -c:a aac -shortest" else ""
        val cmd = "export PATH=\$PATH:\$PREFIX/bin; command -v ffmpeg >/dev/null 2>&1 || echo NO_FFMPEG; " +
            "f=\"§P\"; mkdir -p \"§(dirname \"§f\")\"; " +
            "ffmpeg -y -f concat -safe 0 -i ~/.aitermux/slides.txt$audioIn -vf \"scale=1280:720:force_original_aspect_ratio=decrease,pad=1280:720:(ow-iw)/2:(oh-ih)/2,format=yuv420p\" -r 30 -c:v libx264 -pix_fmt yuv420p \"§f\" 2>&1 | tail -n 12; ls -la \"§f\" 2>/dev/null"
        val x = Termux.execWait(act, cmd.replace("§P", p).replace('§', '$'), 600000)
        val outp = x?.second ?: ""
        if (outp.contains("NO_FFMPEG")) "error: ffmpeg is not installed — install it with the Install ffmpeg button (Settings → Images and video) or pkg install -y ffmpeg"
        else "exit " + (x?.first ?: -1) + "\n" + outp.takeLast(1200)
    }.getOrElse { "error: " + (it.message ?: "") }
}

/** Installs ffmpeg in Termux and prints its first version line. */
suspend fun ffmpegInstall(act: MainActivity): String = withContext(Dispatchers.IO) {
    val x = Termux.execWait(act, "pkg install -y ffmpeg 2>&1 | tail -n 15; command -v ffmpeg && ffmpeg -version 2>&1 | head -n 1", 900000)
    if (x == null) "error: no reply" else "exit ${x.first}\n" + x.second.takeLast(700)
}

/** Settings card: image generation and video assembly. */
@Composable fun MediaCard(act: MainActivity, setDiag: (String) -> Unit) {
    G(t("الصور والفيديو", "Images and video"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("توليد صورة: أداة image_gen {prompt, out, width, height} عبر Pollinations بلا مفتاح، وتُحفظ في ~/gen. وفيديو: video_slideshow {images, out, seconds, audio} يركّب الصور في MP4 (1280x720، H.264، مع صوت اختياري) بـ ffmpeg. ثبّت ffmpeg أولاً من الزر أدناه. للنموذج: اطلب «اعمل فيديو عن …» فيقسّمه expert_task إلى سيناريو ثم صور ثم تركيب.",
        "Image generation: image_gen {prompt, out, width, height} via Pollinations with no key, saved under ~/gen. Video: video_slideshow {images, out, seconds, audio} assembles images into an MP4 (1280x720, H.264, optional audio) with ffmpeg. Install ffmpeg first with the button below. For the model: ask “make a video about …” and expert_task splits it into script, images, then assembly."), 12)
    Row {
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ توليد صورة تجريبية…", "Generating a test image…")); setDiag(imageGen(act, "a red apple on a wooden table, photo", "~/gen/test.jpg", 512, 512)) } }) { Text(t("توليد صورة تجريبية", "Test image"), color = Gold) }
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ تثبيت ffmpeg…", "Installing ffmpeg…")); setDiag(ffmpegInstall(act)) } }) { Text(t("تثبيت ffmpeg", "Install ffmpeg"), color = Gold) }
    }
}
