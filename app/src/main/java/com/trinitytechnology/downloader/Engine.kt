package com.trinitytechnology.downloader

import android.content.Context
import android.net.Uri
import android.webkit.WebSettings
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

enum class Quality(val label: String, val format: String) {
    BEST("Best", "bv*+ba/b"),
    P1080("1080p", "bv*[height<=1080]+ba/b[height<=1080]/b"),
    P720("720p", "bv*[height<=720]+ba/b[height<=720]/b"),
    AUDIO("MP3", "ba/b"),
    IMAGE("Image", "b"),
}

/** Starts the bundled yt-dlp + ffmpeg once (first start takes a few seconds). */
object YtdlInit {
    private val mutex = Mutex()
    @Volatile private var ready = false

    suspend fun ensure(ctx: Context) = mutex.withLock {
        if (!ready) {
            withContext(Dispatchers.IO) {
                YoutubeDL.getInstance().init(ctx.applicationContext)
                FFmpeg.getInstance().init(ctx.applicationContext)
            }
            ready = true
        }
    }
}

object Engine {

    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /**
     * Downloads [url] and saves it in Download/Trinity Downloader.
     * [onProgress] gets 0..100, or -1 when the size is unknown. [onStage] gets a short status text.
     */
    suspend fun download(
        ctx: Context,
        url: String,
        quality: Quality,
        onProgress: (Float) -> Unit,
        onStage: (String) -> Unit,
    ): Saved {
        val work = File(ctx.cacheDir, "work/" + System.nanoTime()).apply { mkdirs() }
        try {
            val file = fetch(ctx, url.trim(), quality, work, onProgress, onStage)
            onStage("Saving…")
            return withContext(Dispatchers.IO) { Saver.save(ctx, file) }
        } finally {
            withContext(Dispatchers.IO) { work.deleteRecursively() }
        }
    }

    private suspend fun fetch(
        ctx: Context, url: String, quality: Quality, work: File,
        onProgress: (Float) -> Unit, onStage: (String) -> Unit,
    ): File {
        val ua = WebSettings.getDefaultUserAgent(ctx)

        // Google / Bing image-result links carry the real image address inside
        val inner = runCatching {
            val u = Uri.parse(url)
            u.getQueryParameter("imgurl") ?: u.getQueryParameter("mediaurl")
        }.getOrNull()
        if (!inner.isNullOrBlank()) {
            onStage("Downloading image…")
            return httpDownload(inner, work, "${siteName(inner)} image", url, ua, null, onProgress)
        }

        // A direct link to a video or image file
        val ext = extOf(url)
        if (ext in MEDIA_EXT && ext != "m3u8") {
            onStage("Downloading…")
            return httpDownload(url, work, "${siteName(url)} ${fileStem(url)}", null, ua, null, onProgress)
        }

        val ytStep: suspend () -> File = {
            onStage("Downloading…")
            ytdlp(ctx, url, quality, work, null, null, onProgress)
        }
        val scanStep: suspend () -> File = {
            scanPage(ctx, url, quality, work, onProgress, onStage)
        }
        val steps = when {
            quality == Quality.IMAGE -> listOf(scanStep)
            isStock(url) -> listOf(scanStep, ytStep)
            else -> listOf(ytStep, scanStep)
        }

        val errors = mutableListOf<String>()
        for (step in steps) {
            try {
                return step()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errors += shortError(e, 400)
            }
        }
        throw IOException("No downloadable video or image found.\n\n" + errors.joinToString("\n\n"))
    }

    // ---------------------------------------------------------------- yt-dlp
    private suspend fun ytdlp(
        ctx: Context, url: String, quality: Quality, work: File,
        referer: String?, nameHint: String?, onProgress: (Float) -> Unit,
    ): File {
        YtdlInit.ensure(ctx)
        val template = if (nameHint != null) "${safeName(nameHint)} [%(id)s].%(ext)s"
        else "%(title).80B [%(id)s].%(ext)s"

        val request = YoutubeDLRequest(url)
        request.addOption("-o", File(work, template).absolutePath)
        request.addOption("--no-playlist")
        request.addOption("--no-mtime")
        request.addOption("--windows-filenames")
        request.addOption("-f", quality.format)
        if (quality == Quality.AUDIO) {
            request.addOption("-x")
            request.addOption("--audio-format", "mp3")
        } else {
            request.addOption("--merge-output-format", "mp4")
        }
        if (referer != null) request.addOption("--referer", referer)

        val processId = "job" + System.nanoTime()
        withContext(Dispatchers.IO) {
            YoutubeDL.getInstance().execute(request, processId) { progress, _, _ ->
                onProgress(progress)
            }
        }
        return newestFile(work) ?: throw IOException("Download finished but no file was found")
    }

    private fun newestFile(dir: File): File? =
        dir.walkTopDown()
            .filter { f ->
                f.isFile && !f.name.endsWith(".part") && !f.name.endsWith(".ytdl") &&
                    !f.name.contains(".temp") && !f.name.endsWith(".json")
            }
            .maxByOrNull { it.length() }

    // ---------------------------------------------------------------- stock-site page scan
    private suspend fun scanPage(
        ctx: Context, url: String, quality: Quality, work: File,
        onProgress: (Float) -> Unit, onStage: (String) -> Unit,
    ): File {
        onStage("Opening page…")
        onProgress(-1f)
        val page = PageScanner.scan(ctx, url)
        val name = "${siteName(page.finalUrl)} - ${page.title.ifBlank { "preview" }}"
        val errors = mutableListOf<String>()

        if (quality != Quality.IMAGE) {
            for (v in page.videos.take(8)) {
                try {
                    onStage("Downloading preview…")
                    return if (extOf(v) == "m3u8") {
                        ytdlp(ctx, v, quality, work, page.finalUrl, name, onProgress)
                    } else {
                        httpDownload(v, work, name, page.finalUrl, page.userAgent,
                            PageScanner.cookiesFor(v), onProgress)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errors += shortError(e)
                }
            }
        }
        for (img in page.images.take(3)) {
            try {
                onStage("Downloading image…")
                return httpDownload(img, work, name, page.finalUrl, page.userAgent,
                    PageScanner.cookiesFor(img), onProgress)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errors += shortError(e)
            }
        }
        throw IOException(
            if (errors.isEmpty()) "No video or image found on the page"
            else errors.take(3).joinToString("; ")
        )
    }

    // ---------------------------------------------------------------- plain file download
    private suspend fun httpDownload(
        url: String, dir: File, nameHint: String, referer: String?,
        userAgent: String, cookie: String?, onProgress: (Float) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(url).header("User-Agent", userAgent)
        if (referer != null) builder.header("Referer", referer)
        if (!cookie.isNullOrBlank()) builder.header("Cookie", cookie)

        http.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Server said HTTP ${resp.code}")
            val body = resp.body ?: throw IOException("Empty response")
            val ctype = body.contentType()?.let { "${it.type}/${it.subtype}".lowercase() } ?: ""
            if (ctype.startsWith("text/") || ctype.contains("html") || ctype.contains("json")) {
                throw IOException("Not a media file ($ctype)")
            }
            var ext = extOf(url)
            if (ext !in MEDIA_EXT || ext == "m3u8") {
                ext = when {
                    ctype == "video/webm" -> "webm"
                    ctype == "video/quicktime" -> "mov"
                    ctype.startsWith("video/") -> "mp4"
                    ctype == "image/png" -> "png"
                    ctype == "image/webp" -> "webp"
                    ctype == "image/gif" -> "gif"
                    else -> "jpg"
                }
            }
            val out = File(dir, safeName(nameHint) + "." + ext)
            val total = body.contentLength()
            var done = 0L
            var lastPct = -1
            body.byteStream().use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt()
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct.toFloat())
                            }
                        }
                    }
                }
            }
            if (done < 1024) {
                out.delete()
                throw IOException("File was empty")
            }
            out
        }
    }

    suspend fun updateEngine(ctx: Context): String {
        YtdlInit.ensure(ctx)
        return withContext(Dispatchers.IO) {
            val status = YoutubeDL.getInstance().updateYoutubeDL(ctx.applicationContext)
            "Engine update: " + (status?.toString() ?: "done")
        }
    }
}
