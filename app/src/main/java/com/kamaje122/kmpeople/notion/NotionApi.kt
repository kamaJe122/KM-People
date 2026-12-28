package com.kamaje122.kmpeople.notion

import com.kamaje122.kmpeople.update.UpdateManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException

/**
 * [message] 都是給使用者看的中文。
 * [noAccess]：金鑰沒有打開需要的權限。[unsure]：斷線了，不知道 Notion 到底有沒有收到。
 */
class NotionException(message: String, val badToken: Boolean = false, val noAccess: Boolean = false, val unsure: Boolean = false) : Exception(message)

data class NotionDb(val id: String, val name: String, val fields: List<String>)

/** Notion 連線。只有 [update]、[create]、[addField] 會改到 Notion，而且都只在使用者按了確認之後才呼叫。 */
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

    // ── 編輯用 ──

    /** 資料庫有哪些欄位 */
    suspend fun props(db: String): List<Prop> = NotionFields.props(call("GET", "$base/v1/data_sources/$db", null))

    suspend fun page(id: String): JSONObject = call("GET", "$base/v1/pages/$id", null, missing = "Notion 找不到這個人，可能剛剛被刪掉了")

    /** 一格的完整內容。頁面本身最多只給 25 個關聯，要全部就得一頁一頁拿。[prop] 是 Notion 給的代號，本來就編碼好了。 */
    suspend fun items(page: String, prop: String): JSONObject {
        val all = JSONArray(); var type = ""; var cursor = ""
        while (true) {
            val o = call("GET", "$base/v1/pages/$page/properties/$prop?page_size=100" + if (cursor.isEmpty()) "" else "&start_cursor=" + URLEncoder.encode(cursor, "UTF-8"), null)
            o.optJSONArray("results").each { type = it.optString("type"); it.optJSONObject(type)?.let(all::put) }
            if (!o.optBoolean("has_more") || o.isNull("next_cursor")) return JSONObject().put("type", type).put(type, all)
            cursor = o.getString("next_cursor")
        }
    }

    /** 只改 [props] 裡的那幾格，其他格不會動。 */
    suspend fun update(page: String, props: JSONObject): JSONObject =
        call("PATCH", "$base/v1/pages/$page", JSONObject().put("properties", props), Need.UPDATE, missing = "Notion 找不到這個人，可能剛剛被刪掉了")

    /** 丟進 Notion 的垃圾桶，30 天內可以救回來。 */
    suspend fun trash(page: String) { call("PATCH", "$base/v1/pages/$page", JSONObject().put("in_trash", true), Need.UPDATE, missing = "Notion 找不到這個人，可能剛剛被刪掉了") }

    /** 新增一筆。斷線時不會自己重送，不然可能變成兩個人。 */
    suspend fun create(db: String, props: JSONObject): JSONObject =
        call("POST", "$base/v1/pages", JSONObject().put("parent", JSONObject().put("type", "data_source_id").put("data_source_id", db)).put("properties", props), Need.INSERT, once = true)

    /** 新增一個欄位。呼叫前一定要先確認名稱沒有用過：撞名的話，Notion 會把舊欄位改成新的類型。 */
    suspend fun addField(db: String, name: String, type: String): List<Prop> =
        NotionFields.props(call("PATCH", "$base/v1/data_sources/$db", JSONObject().put("properties", JSONObject().put(name, JSONObject().put("type", type).put(type, JSONObject()))), Need.UPDATE))

    /** 名稱完全一樣的頁面代號 */
    suspend fun named(db: String, name: String): Set<String> {
        val filter = JSONObject().put("property", "title").put("title", JSONObject().put("equals", name)); val out = mutableSetOf<String>()
        paged("$base/v1/data_sources/$db/query", JSONObject().put("filter", filter)) { out += NotionParser.id(it.getString("id")) }
        return out
    }

    /** 在別的資料庫裡找：代號和名稱，最多 50 筆。 */
    suspend fun find(db: String, q: String): List<Pair<String, String>> {
        val body = JSONObject().put("page_size", 50)
        if (q.isNotBlank()) body.put("filter", JSONObject().put("property", "title").put("title", JSONObject().put("contains", q.trim())))
        val o = call("POST", "$base/v1/data_sources/$db/query", body, missing = "這個關聯資料庫還沒分享給 KM 人脈這個連線")
        return buildList { o.getJSONArray("results").each { add(NotionParser.id(it.getString("id")) to NotionParser.titleOf(it).ifEmpty { "（沒有名稱）" }) } }
    }

    /** 工作區裡的人 */
    suspend fun users(): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>(); var cursor = ""
        while (true) {
            val o = call("GET", "$base/v1/users?page_size=100" + if (cursor.isEmpty()) "" else "&start_cursor=" + URLEncoder.encode(cursor, "UTF-8"), null, Need.USERS)
            o.getJSONArray("results").each { if (it.optString("type") == "person") out += it.getString("id") to (if (it.isNull("name")) "" else it.optString("name")).ifEmpty { "（沒有名字）" } }
            if (!o.optBoolean("has_more") || o.isNull("next_cursor")) return out
            cursor = o.getString("next_cursor")
        }
    }

    /** 需要哪一種權限，被拒絕時才說得出要打開哪一個 */
    private enum class Need(val label: String) {
        READ("讀取內容（Read content）"), UPDATE("更新內容（Update content）"), INSERT("新增內容（Insert content）"), USERS("使用者資訊（User information）")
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

    /** @param once 只能送一次的動作（新增一個人）：出錯時交給呼叫的人先確認有沒有成功 */
    private suspend fun call(method: String, url: String, body: JSONObject?, need: Need = Need.READ, once: Boolean = false, missing: String = "Notion 找不到這個資料庫。可能是還沒有把資料庫分享給這個連線"): JSONObject = withContext(Dispatchers.IO) {
        var tries = 0
        while (true) {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                setMethod(c, method); c.connectTimeout = 15_000; c.readTimeout = 40_000
                c.setRequestProperty("Authorization", "Bearer $token")
                c.setRequestProperty("Notion-Version", VERSION)
                c.setRequestProperty("Accept", "application/json")
                if (body != null) {
                    c.doOutput = true; c.setRequestProperty("Content-Type", "application/json")
                    val bytes = body.toString().toByteArray()
                    // 固定長度：斷線時系統就不會偷偷重送一次
                    c.setFixedLengthStreamingMode(bytes.size)
                    c.outputStream.use { it.write(bytes) }
                }
                val code = c.responseCode
                if (code == 200) return@withContext JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                val busy = code == 429 || code == 529
                // 太頻繁或 Notion 暫時忙碌：照它說的時間等一下再試
                if ((busy || (code >= 500 && !once)) && tries < 4) {
                    tries++
                    delay((c.getHeaderField("Retry-After")?.toLongOrNull()?.coerceIn(1, 30) ?: tries.toLong()) * 1000)
                    continue
                }
                val why = runCatching { JSONObject(c.errorStream.bufferedReader().use { it.readText() }) }.getOrNull()
                throw when (code) {
                    400 -> NotionException("Notion 不接受這個內容：${why?.optString("message").orEmpty().take(200)}")
                    401 -> NotionException("Notion 說這把金鑰不對。請重新複製一次，整串都要貼上", badToken = true)
                    403 -> if (why?.optJSONObject("additional_data")?.has("block_limit") == true) NotionException("Notion 免費版的空間滿了，沒辦法再新增")
                        else NotionException("這把金鑰還沒打開「${need.label}」的權限", noAccess = true)
                    404 -> NotionException(missing)
                    409 -> NotionException("Notion 剛好也在改同一筆，請再按一次")
                    429 -> NotionException("Notion 說查詢太頻繁，請過一分鐘再試")
                    else -> NotionException("Notion 暫時沒有回應（$code），請稍後再試", unsure = true)
                }
            } catch (e: IOException) {
                // 根本連不上的話，Notion 一定沒收到；其他情況（例如等回覆時斷線）就不一定
                throw NotionException(UpdateManager.networkError(e), unsure = e !is UnknownHostException && e !is ConnectException)
            } finally { c.disconnect() }
        }
        @Suppress("UNREACHABLE_CODE") error("")
    }

    companion object {
        /** 這一版查詢時會一次給齊所有欄位 */
        const val VERSION = "2025-09-03"
        /** 測試用的電腦版 Java 不認得 PATCH，由測試換掉；手機上沒有這個問題 */
        var setMethod: (HttpURLConnection, String) -> Unit = { c, m -> c.requestMethod = m }
    }
}

fun JSONArray?.each(f: (JSONObject) -> Unit) { if (this != null) for (i in 0 until length()) optJSONObject(i)?.let(f) }
