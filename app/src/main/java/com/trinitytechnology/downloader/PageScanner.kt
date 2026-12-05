package com.trinitytechnology.downloader

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.Collections
import kotlin.coroutines.resume

data class ScanResult(
    val videos: List<String>,
    val images: List<String>,
    val title: String,
    val finalUrl: String,
    val userAgent: String,
)

/**
 * Opens the page in an invisible browser (WebView), the same way Chrome would.
 * That gets past bot checks on stock sites and lets their JavaScript load the preview video.
 * Every video file the page loads is recorded.
 */
object PageScanner {

    private val VIDEO_RE = Regex(
        """https?:(?:\\?/){2}[^"'\s<>()]+?\.(?:mp4|webm|mov|m4v|m3u8)(?:\?[^"'\s<>()\\]*)?""",
        RegexOption.IGNORE_CASE
    )

    private const val PLAY_JS =
        "(function(){document.querySelectorAll('video').forEach(function(v){try{v.muted=true;v.play();}catch(e){}});})()"

    private val COLLECT_JS = """
        (function(){
          function m(k){var e=document.querySelector('meta[property="'+k+'"],meta[name="'+k+'"],meta[itemprop="'+k+'"]');return e?(e.content||''):'';}
          var v=[];
          ['og:video:secure_url','og:video:url','og:video','twitter:player:stream','contentUrl'].forEach(function(k){var x=m(k);if(x)v.push(x);});
          document.querySelectorAll('video,video source').forEach(function(e){
            if(e.currentSrc)v.push(e.currentSrc); if(e.src)v.push(e.src);
            var d=e.getAttribute('data-src'); if(d)v.push(d);
          });
          var i=[];
          ['og:image:secure_url','og:image','twitter:image','twitter:image:src'].forEach(function(k){var x=m(k);if(x)i.push(x);});
          var t=m('og:title')||document.title||'';
          return JSON.stringify({v:v,i:i,t:t,u:location.href,h:document.documentElement.outerHTML.slice(0,3000000)});
        })()
    """.trimIndent()

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun scan(ctx: Context, url: String): ScanResult = withContext(Dispatchers.Main) {
        val captured: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet())
        val web = WebView(ctx.applicationContext)
        try {
            web.settings.javaScriptEnabled = true
            web.settings.domStorageEnabled = true
            web.settings.mediaPlaybackRequiresUserGesture = false
            web.settings.blockNetworkImage = true // saves data; images are taken from page tags
            CookieManager.getInstance().setAcceptCookie(true)

            val finished = CompletableDeferred<Unit>()
            web.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?, request: WebResourceRequest?
                ): WebResourceResponse? {
                    val u = request?.url?.toString()
                    if (u != null && extOf(u) in VIDEO_EXT) captured.add(u)
                    return null
                }

                override fun onPageFinished(view: WebView?, u: String?) {
                    if (!finished.isCompleted) finished.complete(Unit)
                }
            }
            web.loadUrl(url)
            withTimeoutOrNull(25_000) { finished.await() }
            delay(2_500)                 // let the page's scripts run
            web.evaluateJavascript(PLAY_JS, null)
            delay(3_500)                 // previews start loading

            val raw = evalJs(web, COLLECT_JS)
            val json = parseJsResult(raw)
            val finalUrl = json?.optString("u")?.takeIf { it.startsWith("http") } ?: url
            val htmlText = json?.optString("h") ?: ""

            val videos = LinkedHashSet<String>()
            json?.optJSONArray("v")?.let { addAll(videos, it) }
            synchronized(captured) { videos.addAll(captured) }
            VIDEO_RE.findAll(htmlText).forEach { videos.add(cleanJsUrl(it.value)) }

            val images = LinkedHashSet<String>()
            json?.optJSONArray("i")?.let { addAll(images, it) }

            val goodVideos = videos
                .map { cleanJsUrl(it) }
                .filter { it.startsWith("http") && extOf(it) in VIDEO_EXT }
                .distinct()
                .sortedBy { if (extOf(it) == "m3u8") 1 else 0 } // plain files first

            ScanResult(
                videos = goodVideos,
                images = images.map { cleanJsUrl(it) }.filter { it.startsWith("http") }.distinct(),
                title = json?.optString("t")?.trim().orEmpty(),
                finalUrl = finalUrl,
                userAgent = WebSettings.getDefaultUserAgent(ctx),
            )
        } finally {
            web.stopLoading()
            web.destroy()
        }
    }

    fun cookiesFor(url: String): String? =
        runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()

    private fun addAll(set: MutableSet<String>, arr: JSONArray) {
        for (k in 0 until arr.length()) {
            val s = arr.optString(k)
            if (s.isNotBlank()) set.add(s)
        }
    }

    /** evaluateJavascript returns a JSON-encoded string holding our JSON. */
    private fun parseJsResult(raw: String?): JSONObject? = runCatching {
        (JSONTokener(raw ?: "null").nextValue() as? String)?.let { JSONObject(it) }
    }.getOrNull()

    private suspend fun evalJs(web: WebView, js: String): String? =
        withTimeoutOrNull(10_000) {
            suspendCancellableCoroutine<String?> { cont ->
                web.evaluateJavascript(js) { value -> if (cont.isActive) cont.resume(value) }
            }
        }
}
