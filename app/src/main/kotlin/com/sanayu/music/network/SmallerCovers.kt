package com.sanayu.music.network

import android.content.Context
import coil3.intercept.Interceptor
import coil3.request.ImageResult
import com.sanayu.music.ui.utils.resize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val GoogleSize = Regex("""=w(\d+)""")

/** The same cover one size down, or null when it is already the smallest worth showing. */
internal fun smallerCover(url: String): String? {
    val smaller = when {
        "i.ytimg.com" in url -> when {
            "maxresdefault" in url || "sddefault" in url -> url.resize(480, 480)
            "hqdefault" in url -> url.resize(320, 320)
            else -> url
        }
        "googleusercontent.com" in url -> {
            val width = GoogleSize.find(url)?.groupValues?.get(1)?.toIntOrNull() ?: return null
            if (width > 544) url.resize(500, 500) else if (width > 226) url.resize(226, 226) else url
        }
        else -> url
    }
    return smaller.takeIf { it != url }
}

/** On a weak connection a cover comes smaller and sooner, unless the sharp one is already on the phone. */
class SmallerCovers(private val context: Context) : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val url = chain.request.data as? String ?: return chain.proceed()
        val smaller = smallerCover(url) ?: return chain.proceed()
        if (!context.connectionShared().value.isWeak) return chain.proceed()
        val loader = coil3.SingletonImageLoader.get(context)
        val kept = withContext(Dispatchers.IO) { runCatching { loader.diskCache?.openSnapshot(url)?.use { true } }.getOrNull() == true }
        if (kept) return chain.proceed()
        return chain.withRequest(chain.request.newBuilder().data(smaller).build()).proceed()
    }
}
