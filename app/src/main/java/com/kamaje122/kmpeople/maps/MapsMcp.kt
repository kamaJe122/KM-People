package com.kamaje122.kmpeople.maps

import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Google 官方的地圖 MCP 伺服器（一次 POST 的 JSON-RPC）。
 * 這裡只管怎麼問、怎麼讀答案；金鑰和要問什麼由 [GoogleMaps] 決定
 */
object MapsMcp {
    /** 只有測試會改 */
    internal var endpoint = "https://mapstools.googleapis.com/mcp"

    /** 可以直接給使用者看的失敗原因 */
    class Failure(message: String) : Exception(message)

    data class Way(val seconds: Int, val meters: Int) {
        /** 無條件進位的分鐘 */
        val minutes get() = maxOf(1, (seconds + 59) / 60)
    }

    // ── 問題 ─────────────────────────────────────────────────────

    private val POINT = Regex("""\s*(-?\d{1,2}\.\d+)\s*,\s*(-?\d{1,3}\.\d+)\s*""")

    /** 地址、地名或「緯度,經度」 */
    fun place(text: String): JSONObject = POINT.matchEntire(text)?.let { m ->
        JSONObject().put("latLng", JSONObject().put("latitude", m.groupValues[1].toDouble()).put("longitude", m.groupValues[2].toDouble()))
    } ?: JSONObject().put("address", text.trim())

    /** 現在出發要多久 */
    fun wayQuestion(from: String, to: String, mode: TravelMode): JSONObject = JSONObject().apply {
        put("origin", place(from))
        put("destination", place(to))
        put("travelMode", mode.key)
        // 有路況可言的才問路況（這種查詢比較貴）
        if (mode == TravelMode.DRIVE || mode == TravelMode.SCOOTER) put("routingPreference", "ROUTING_PREFERENCE_TRAFFIC_AWARE_OPTIMAL")
    }

    /** 這條路上順便找店。Google 只會照開車或走路的路線找 */
    fun alongQuestion(from: String, to: String, mode: TravelMode, what: String): JSONObject = JSONObject().apply {
        put("textQuery", what)
        put("routeEndpoints", JSONObject().put("origin", place(from)).put("destination", place(to)))
        put("travelMode", if (mode == TravelMode.WALK) "WALK" else "DRIVE")
        put("languageCode", "zh-TW")
    }

    // ── 答案 ─────────────────────────────────────────────────────

    /** 第一條路線；沒有路 = null */
    fun way(answer: JSONObject): Way? {
        val first = answer.optJSONArray("routes")?.optJSONObject(0) ?: return null
        val seconds = first.optString("duration").trim().removeSuffix("s").toDoubleOrNull() ?: return null
        return if (seconds <= 0) null else Way(Math.ceil(seconds).toInt(), first.optInt("distanceMeters"))
    }

    /** 店名寫在 [text] 裡，用 ①②③ 對到 [stops]；Google 給的清單只有連結，沒有店名 */
    data class Along(val text: String, val stops: List<Stop>)
    data class Stop(val url: String, /** 多繞幾分鐘；不知道 = null */ val extraMinutes: Int?)

    fun along(answer: JSONObject): Along {
        val list = answer.optJSONArray("results")
        val stops = (0 until minOf(list?.length() ?: 0, MAX_STOPS)).map { i ->
            val one = list!!.optJSONObject(i); val place = one?.optJSONObject("place")
            val seconds = one?.optJSONObject("detourSummary")?.optString("detourDuration").orEmpty().removeSuffix("s").toDoubleOrNull()
            Stop(link(place), seconds?.let { maxOf(0, Math.ceil(it / 60).toInt()) })
        }
        val text = CITE.replace(answer.optString("summary")) { m ->
            m.groupValues[1].split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in stops.indices }.joinToString("") { " " + number(it) }
        }.replace("**", "").replace(Regex("(?m)^\\s*[*-] "), "・").trim()
        return Along(text, stops)
    }

    fun number(i: Int) = ('①' + i).toString()

    /** 只開 https 的連結；沒給就用位置組一個 */
    private fun link(place: JSONObject?): String {
        val given = place?.optJSONObject("googleMapsLinks")?.optString("placeUrl").orEmpty()
        if (given.startsWith("https://")) return given
        val at = place?.optJSONObject("location") ?: return ""
        return "https://www.google.com/maps/search/?api=1&query=${at.optDouble("latitude")},${at.optDouble("longitude")}&query_place_id=${place.optString("id")}"
    }

    private const val MAX_STOPS = 5
    private val CITE = Regex("""\s*\[(\d+(?:\s*,\s*\d+)*)]""")

    internal fun unwrap(http: Int, body: String): JSONObject {
        // 也可能包成 event stream
        val text = body.trim().let { if (it.startsWith("{")) it else it.substringAfter("data:", "").trim() }
        try {
            val all = JSONObject(text)
            all.optJSONObject("error")?.let { throw failure(http, it.optString("message")) }
            val result = all.getJSONObject("result")
            val said = result.optJSONArray("content")?.optJSONObject(0)?.optString("text").orEmpty()
            if (result.optBoolean("isError")) throw failure(http, said)
            return result.optJSONObject("structuredContent") ?: JSONObject(said)
        } catch (e: JSONException) {
            throw failure(http, "")
        }
    }

    private fun failure(http: Int, said: String): Failure {
        val s = said.lowercase()
        return Failure(when {
            "api key not valid" in s || "api key expired" in s -> "金鑰不對，請重新複製貼上一次。"
            http == 429 || "quota" in s || "resource_exhausted" in s || "rate limit" in s -> "今天的免費次數用完了，明天會恢復。"
            http == 401 || http == 403 || "permission denied" in s || "has not been used" in s || "is disabled" in s ->
                "這把金鑰不能用在 Google 地圖 MCP。請用 Maps Demo Key，或在 Google Cloud 啟用「Maps Grounding Lite API」。"
            http >= 500 -> "Google 地圖暫時沒有回應，請晚點再試。"
            else -> "Google 地圖查不到：" + said.ifEmpty { "HTTP $http" }
        })
    }

    // ── 連線（要在背景執行緒）────────────────────────────────────

    fun call(key: String, tool: String, arguments: JSONObject, waitMs: Int = 10_000): JSONObject {
        var conn: HttpURLConnection? = null
        try {
            val body = JSONObject().put("jsonrpc", "2.0").put("id", 1).put("method", "tools/call")
                .put("params", JSONObject().put("name", tool).put("arguments", arguments)).toString().toByteArray()
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5_000
                readTimeout = waitMs
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json, text/event-stream")
                setRequestProperty("X-Goog-Api-Key", key)
                setFixedLengthStreamingMode(body.size)
            }
            conn.outputStream.use { it.write(body) }
            val http = conn.responseCode
            val answer = (if (http < 400) conn.inputStream else conn.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
            return unwrap(http, answer)
        } catch (e: IOException) {
            throw Failure("連不到 Google 地圖，請檢查網路。")
        } catch (e: IllegalArgumentException) {
            throw Failure("金鑰裡有不能用的字，請重新複製貼上一次。")
        } finally {
            conn?.disconnect()
        }
    }
}

/** 交通方式；[key] 是 Google 的名稱 */
enum class TravelMode(val key: String, val text: String) {
    DRIVE("DRIVE", "開車"), SCOOTER("TWO_WHEELER", "機車"), TRANSIT("TRANSIT", "大眾運輸"), WALK("WALK", "走路");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: DRIVE
    }
}
