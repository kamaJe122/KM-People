package com.kamaje122.kmpeople.notion

import com.kamaje122.kmpeople.update.UpdateManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** 只讀不寫的 Notion 連線。[message] 都是給使用者看的中文。 */
class NotionException(message: String, val badToken: Boolean = false) : Exception(message)

data class NotionDb(val id: String, val name: String, val fields: List<String>)

class NotionApi(private val token: String, private val base: String) {

    /** 這把金鑰看得到的所有資料庫。 */
    suspend fun databases(): List<NotionDb> {
        val out = mutableListOf<NotionDb>()
        paged("$base/v1/search", JSONObject().put("filter", JSONObject().put("property", "object").put("value", "data_source"))) { o ->
            val name = NotionParser.plain(o.optJSONArray("title")).ifEmpty { "（沒有名稱）" }
            out += NotionDb(o.getString("id"), name, o.optJSONObject("properties")?.keys()?.asSequence()?.toList().orEmpty())
        }
        return out
    }

    /** 整個資料庫的每一頁。 */
    suspend fun rows(db: String, onCount: (Int) -> Unit = {}): List<JSONObject> {
        val out = mutableListOf<JSONObject>()
        paged("$base/v1/data_sources/$db/query", JSONObject()) { o -> out += o; if (out.size % 50 == 0) onCount(out.size) }
        return out
    }

    /** 頁面內文，最多讀 300 段。 */
    suspend fun body(page: String): String {
        val blocks = mutableListOf<JSONObject>(); var cursor = ""
        repeat(3) {
            val o = call("GET", "$base/v1/blocks/$page/children?page_size=100" + if (cursor.isEmpty()) "" else "&start_cursor=$cursor", null)
            o.getJSONArray("results").each { blocks += it }
            if (!o.optBoolean("has_more")) return NotionParser.blocks(blocks)
            cursor = o.getString("next_cursor")
        }
        return NotionParser.blocks(blocks)
    }

    private suspend fun paged(url: String, body: JSONObject, onRow: (JSONObject) -> Unit) {
        body.put("page_size", 100)
        while (true) {
            val o = call("POST", url, body)
            o.getJSONArray("results").each(onRow)
            val next = o.optString("next_cursor")
            if (!o.optBoolean("has_more") || o.isNull("next_cursor") || next.isEmpty()) return
            body.put("start_cursor", next)
        }
    }

    private suspend fun call(method: String, url: String, body: JSONObject?): JSONObject = withContext(Dispatchers.IO) {
        var tries = 0
        while (true) {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.requestMethod = method; c.connectTimeout = 15_000; c.readTimeout = 40_000
                c.setRequestProperty("Authorization", "Bearer $token")
                c.setRequestProperty("Notion-Version", VERSION)
                c.setRequestProperty("Accept", "application/json")
                if (body != null) {
                    c.doOutput = true; c.setRequestProperty("Content-Type", "application/json")
                    c.outputStream.use { it.write(body.toString().toByteArray()) }
                }
                val code = c.responseCode
                if (code == 200) return@withContext JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                // 太頻繁（429）或 Notion 暫時忙碌：照它說的時間等一下再試
                if ((code == 429 || code >= 500) && tries < 4) {
                    tries++
                    delay((c.getHeaderField("Retry-After")?.toLongOrNull()?.coerceIn(1, 30) ?: tries.toLong()) * 1000)
                    continue
                }
                throw when (code) {
                    401 -> NotionException("Notion 說這把金鑰不對。請重新複製一次，整串都要貼上", true)
                    403 -> NotionException("這把金鑰沒有「讀取內容」的權限，請到 Notion 打開它")
                    404 -> NotionException("Notion 找不到這個資料庫。可能是還沒有把資料庫分享給這個連線")
                    429 -> NotionException("Notion 說查詢太頻繁，請過一分鐘再試")
                    else -> NotionException("Notion 暫時沒有回應（$code），請稍後再試")
                }
            } catch (e: IOException) {
                throw NotionException(UpdateManager.networkError(e))
            } finally { c.disconnect() }
        }
        @Suppress("UNREACHABLE_CODE") error("")
    }

    companion object {
        /** 這一版查詢時會一次給齊所有欄位 */
        const val VERSION = "2025-09-03"
    }
}

fun JSONArray?.each(f: (JSONObject) -> Unit) { if (this != null) for (i in 0 until length()) optJSONObject(i)?.let(f) }
