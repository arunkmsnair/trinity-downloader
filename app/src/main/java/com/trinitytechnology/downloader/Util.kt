package com.trinitytechnology.downloader

import android.net.Uri
import android.webkit.MimeTypeMap

val VIDEO_EXT = setOf("mp4", "webm", "mov", "m4v", "m3u8")
val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp", "gif")
val MEDIA_EXT = VIDEO_EXT + IMAGE_EXT

/** Sites where scanning the page works better than yt-dlp, so the scan is tried first. */
private val STOCK_HOSTS = listOf(
    "shutterstock.", "freepik.", "istockphoto.", "gettyimages.", "stock.adobe.", "pond5.",
    "storyblocks.", "envato.", "depositphotos.", "vecteezy.", "dreamstime.", "123rf.",
    "pexels.", "pixabay.", "canva.", "alamy.", "videvo.", "mixkit.", "motionarray."
)

private val URL_IN_TEXT = Regex("""https?://[^\s"'<>]+""")

/** First link inside any text (share text from Pinterest/Instagram has extra words). */
fun firstUrl(text: String?): String? =
    text?.let { URL_IN_TEXT.find(it)?.value?.trimEnd('.', ',', ')', ']', '!') }

fun allUrls(text: String?): List<String> =
    if (text == null) emptyList()
    else URL_IN_TEXT.findAll(text).map { it.value.trimEnd('.', ',', ')', ']', '!') }.distinct().toList()

fun extOf(url: String): String {
    val last = url.substringBefore('#').substringBefore('?').substringAfterLast('/')
    return if (last.contains('.')) last.substringAfterLast('.').lowercase() else ""
}

fun fileStem(url: String): String =
    url.substringBefore('#').substringBefore('?').substringAfterLast('/').substringBeforeLast('.')

fun hostOf(url: String): String =
    runCatching { Uri.parse(url).host?.lowercase() }.getOrNull() ?: ""

fun siteName(url: String): String {
    val h = hostOf(url).removePrefix("www.").removePrefix("m.")
    val first = h.substringBefore('.')
    return if (first.isBlank()) "Web" else first.replaceFirstChar { it.uppercase() }
}

fun isStock(url: String): Boolean {
    val h = hostOf(url)
    return STOCK_HOSTS.any { h.contains(it) }
}

/** File-name safe text. Also removes % so yt-dlp does not read it as a template. */
fun safeName(s: String, limit: Int = 80): String {
    val cleaned = s.replace(Regex("""[\\/:*?"<>|%\r\n\t]+"""), "_").trim(' ', '.', '_')
    return cleaned.take(limit).trim().ifBlank { "file" }
}

fun mimeOf(fileName: String): String {
    val ext = fileName.substringAfterLast('.', "").lowercase()
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        ?: when (ext) {
            "mp4", "m4v" -> "video/mp4"
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            "mp3" -> "audio/mpeg"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            else -> "application/octet-stream"
        }
}

fun shortError(e: Throwable, max: Int = 220): String {
    val msg = (e.message ?: e.javaClass.simpleName)
        .replace("ERROR: ", "")
        .lines().map { it.trim() }.filter { it.isNotEmpty() }
        .lastOrNull { it.contains("ERROR", true) || it.contains("error", true) }
        ?: (e.message ?: e.javaClass.simpleName)
    val m = msg.replace("ERROR: ", "").trim()
    return if (m.length <= max) m else m.take(max) + "…"
}

fun cleanJsUrl(u: String): String =
    u.replace("\\/", "/").replace("\\u0026", "&").replace("\\u002F", "/")
        .replace("&amp;", "&").trim().trimEnd('\\', ')', ',', ';')
