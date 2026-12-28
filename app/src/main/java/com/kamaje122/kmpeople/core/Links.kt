package com.kamaje122.kmpeople.core

import com.kamaje122.kmpeople.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * 連結的標題。只問 [Words.site] 認得的大網站，不認得的只顯示網址：
 * 自動打開陌生網址，等於告訴對方「這支手機看到訊息了」。
 */
object Links {
    private val known = ConcurrentHashMap<String, String>()
    private const val MAX = 400_000
    private val OG = Regex("<meta[^>]+(?:property|name)=[\"']og:title[\"'][^>]*>", RegexOption.IGNORE_CASE)
    private val CONTENT = Regex("content=(?:\"([^\"]*)\"|'([^']*)')", RegexOption.IGNORE_CASE)
    private val TITLE = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    /** 沒有權限看的檔案，拿到的是登入頁的標題，沒有用 */
    private val LOGIN = Regex("登入|登录|sign in|log ?in|找不到|not found|just a moment|error|^google (drive|docs|sheets)$|^google 雲端硬碟$", RegexOption.IGNORE_CASE)

    fun cached(url: String): String? = known[url]

    /** 讀不到就是空字串 */
    suspend fun title(url: String): String {
        known[url]?.let { return it }
        if (!url.startsWith("https://", true) || !Words.site(url).second) return ""
        val t = withContext(Dispatchers.IO) { runCatching { read(url) }.getOrNull() } ?: return ""
        return clean(t, Words.site(url).first).also { if (known.size > 500) known.clear(); known[url] = it }
    }

    private fun read(url: String): String? {
        var next = url
        repeat(4) {
            val c = URL(next).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 6_000; c.readTimeout = 6_000; c.instanceFollowRedirects = false; c.useCaches = false
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (compatible; KMPeople/${BuildConfig.VERSION_NAME})"); c.setRequestProperty("Accept-Language", "zh-TW,zh;q=0.9,en;q=0.5")
                when (c.responseCode) {
                    200 -> {
                        if (!c.contentType.orEmpty().contains("html", true)) return ""
                        val b = java.io.ByteArrayOutputStream(); val buf = ByteArray(16_384)
                        c.inputStream.use { i -> while (b.size() < MAX) { val n = i.read(buf); if (n < 0) break; b.write(buf, 0, n) } }
                        return parse(b.toString("UTF-8"))
                    }
                    // 只跟著走到同樣認得的網站
                    301, 302, 303, 307, 308 -> next = URL(URL(next), c.getHeaderField("Location") ?: return "").toString().also { if (!it.startsWith("https://", true) || !Words.site(it).second) return "" }
                    else -> return ""
                }
            } finally { c.disconnect() }
        }
        return ""
    }

    fun parse(html: String): String {
        val og = OG.find(html)?.value?.let { CONTENT.find(it) }?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } }
        return (og?.ifBlank { null } ?: TITLE.find(html)?.groupValues?.get(1).orEmpty()).let { android.text.Html.fromHtml(it, android.text.Html.FROM_HTML_MODE_LEGACY).toString() }.replace(Regex("\\s+"), " ").trim()
    }

    /** 「報價單 - Google 文件」只留「報價單」 */
    fun clean(t: String, site: String): String = t.replace(Regex("\\s*[-–|｜]\\s*(${Regex.escape(site)}|YouTube|Google [^-–|]{2,12}|Dropbox|Notion|Figma)\\s*$", RegexOption.IGNORE_CASE), "").trim().let { if (LOGIN.containsMatchIn(it) && it.length < 40) "" else it.take(120) }
}
