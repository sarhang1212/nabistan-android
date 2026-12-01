package app.nabistan.bubble

import android.content.Context
import android.webkit.WebResourceResponse
import androidx.webkit.WebViewAssetLoader

/** Serves the app's web files from assets/ with the right file types (wasm, modules, models). */
object AssetServer {
    private val types = mapOf(
        "html" to "text/html", "js" to "text/javascript", "mjs" to "text/javascript",
        "json" to "application/json", "css" to "text/css", "wasm" to "application/wasm",
        "png" to "image/png", "svg" to "image/svg+xml", "webmanifest" to "application/manifest+json",
        "txt" to "text/plain", "md" to "text/plain"
    )

    fun loader(ctx: Context): WebViewAssetLoader {
        val am = ctx.assets
        val handler = WebViewAssetLoader.PathHandler { path ->
            try {
                val clean = path.substringBefore('?').trimStart('/')
                val ext = clean.substringAfterLast('.', "").lowercase()
                val mime = types[ext] ?: "application/octet-stream"
                val enc = if (mime.startsWith("text/") || mime.endsWith("json")) "utf-8" else null
                WebResourceResponse(mime, enc, am.open(clean))
            } catch (e: Exception) {
                null
            }
        }
        return WebViewAssetLoader.Builder().addPathHandler("/assets/", handler).build()
    }
}
