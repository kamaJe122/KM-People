package com.kamaje122.kmpeople.notion

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 資料庫裡一個欄位的設定。[target] 是關聯到哪個資料庫；[limit] 是最多能選幾個（0 不限）。 */
data class Prop(val id: String, val name: String, val type: String, val options: List<String> = emptyList(), val target: String = "", val limit: Int = 0) {
    val editable: Boolean get() = type in NotionFields.EDITABLE
    val isText: Boolean get() = type in NotionFields.TEXT
}

/**
 * 欄位內容和 Notion 格式互相轉換。
 *
 * 編輯時每一格都是「字串清單」：文字、數字、日期、單選放一個；多選放名稱；關聯和人員放代號；打勾放 [ON]；空清單就是沒填。
 */
object NotionFields {
    val TEXT = setOf("title", "rich_text", "number", "url", "email", "phone_number", "date")
    val EDITABLE = TEXT + setOf("select", "status", "multi_select", "checkbox", "relation", "people")
    /** Notion 自己算出來或自動填的，誰都不能直接改 */
    val AUTO = setOf("formula", "rollup", "created_time", "last_edited_time", "created_by", "last_edited_by", "unique_id", "button", "verification", "last_visited_time")
    const val ON = "1"
    /** Notion 一段文字最多 2000 字，太長要切開 */
    private const val CHUNK = 2000

    /** 可以從 App 新增的欄位類型：圖示、名稱、例子 */
    val NEW_TYPES = listOf(
        Triple("rich_text", "🔤 文字", "備註、暱稱"), Triple("number", "🔢 數字", "身高、鞋號"), Triple("date", "📅 日期", "紀念日"),
        Triple("select", "🔘 單選", "血型"), Triple("multi_select", "🏷 多選", "興趣、專長"), Triple("checkbox", "☑️ 打勾", "吃素嗎"),
        Triple("phone_number", "📞 電話", "公司電話"), Triple("email", "✉️ Email", "備用信箱"), Triple("url", "🔗 網址", "個人網站"),
    )

    /** 資料庫的回應 → 每個欄位的設定 */
    fun props(db: JSONObject): List<Prop> {
        val all = db.optJSONObject("properties") ?: return emptyList()
        return all.keys().asSequence().toList().map { name ->
            val o = all.getJSONObject(name); val type = o.optString("type"); val c = o.optJSONObject(type)
            Prop(
                o.optString("id"), name, type, buildList { c?.optJSONArray("options").each { add(it.optString("name")) } },
                if (type == "relation") NotionParser.id(c?.optString("data_source_id").orEmpty()) else "", c?.optInt("limit") ?: 0,
            )
        }
    }

    /** 頁面上一格的內容 → 編輯用的清單 */
    fun read(o: JSONObject): List<String> {
        val type = o.optString("type"); if (o.isNull(type)) return emptyList()
        fun names(key: String) = buildList { o.optJSONArray(type).each { add(it.optString(key)) } }
        return when (type) {
            "title", "rich_text" -> one(NotionParser.plain(o.optJSONArray(type)))
            "number" -> one(number(o.get(type).toString()) ?: "")
            "select", "status" -> one(o.optJSONObject(type)?.optString("name").orEmpty())
            "multi_select" -> names("name")
            "relation" -> names("id").map(NotionParser::id)
            "people" -> names("id")
            "checkbox" -> if (o.optBoolean(type)) listOf(ON) else emptyList()
            "date" -> one(dateText(o.optJSONObject(type)))
            "url", "email", "phone_number" -> one(o.optString(type).trim())
            else -> emptyList()
        }
    }

    /** 有粗體、連結、提到別人這類格式：改了會變成純文字，要先說 */
    fun styled(o: JSONObject): Boolean {
        val type = o.optString("type"); if (type != "rich_text" && type != "title") return false
        var hit = false
        o.optJSONArray(type).each { t ->
            val a = t.optJSONObject("annotations")
            if (t.optString("type", "text") != "text" || (t.has("href") && !t.isNull("href"))) hit = true
            if (a != null && (listOf("bold", "italic", "strikethrough", "underline", "code").any(a::optBoolean) || a.optString("color", "default") != "default")) hit = true
        }
        return hit
    }

    /** 同一個意思的內容整理成同一種寫法，才比得出「有沒有改」 */
    fun clean(p: Prop, v: List<String>): List<String> {
        val t = v.map(String::trim).filter { it.isNotEmpty() }
        return when (p.type) {
            "number" -> t.map { number(it) ?: it }
            "date" -> t.map { parseDate(it)?.text ?: it }
            else -> t.distinct()
        }
    }

    /** @return 哪裡填錯；沒問題就是空字串 */
    fun problem(p: Prop, v: List<String>): String {
        val t = clean(p, v).firstOrNull() ?: return if (p.type == "title") "要有名稱" else ""
        return when (p.type) {
            "number" -> if (number(t) == null) "這格只能填數字" else ""
            "date" -> when (val d = parseDate(t)) {
                null -> "日期看不懂，例如 1995/3/5"
                else -> if (!d.sameKind) "開始和結束要嘛都有時間，要嘛都沒有" else if (d.backwards) "結束比開始還早" else ""
            }
            else -> ""
        }
    }

    /** 編輯用的清單 → 送給 Notion 的格式 */
    fun write(p: Prop, value: List<String>): JSONObject {
        val v = clean(p, value); val s = v.firstOrNull()
        val out: Any = when (p.type) {
            "title", "rich_text" -> JSONArray(chunks(s.orEmpty()).map { JSONObject().put("type", "text").put("text", JSONObject().put("content", it)) })
            "number" -> s?.let { number(it)!!.toBigDecimal() }?.let { n -> if (n.scale() <= 0 && n.abs() < Long.MAX_VALUE.toBigDecimal()) n.toLong() else n.toDouble() } ?: JSONObject.NULL
            "select", "status" -> s?.let { JSONObject().put("name", it) } ?: JSONObject.NULL
            "multi_select" -> JSONArray(v.map { JSONObject().put("name", it) })
            "relation", "people" -> JSONArray(v.map { JSONObject().put("id", it) })
            "checkbox" -> s != null
            "date" -> s?.let { parseDate(it)!!.json() } ?: JSONObject.NULL
            else -> s ?: JSONObject.NULL
        }
        return JSONObject().put(p.type, out)
    }

    /** 給人看的樣子。[name] 把關聯的代號變成名字 */
    fun show(p: Prop, value: List<String>, name: (String) -> String? = { null }): String {
        val v = clean(p, value)
        if (p.type == "checkbox") return if (v.isEmpty()) "沒打勾" else "✅ 打勾"
        if (v.isEmpty()) return "（空白）"
        if (p.type != "relation" && p.type != "people") return v.joinToString("、")
        val known = v.mapNotNull(name)
        return if (known.size == v.size && known.size <= 5) known.joinToString("、") else if (known.isEmpty()) "${v.size} 筆" else known.take(3).joinToString("、") + " 等 ${v.size} 筆"
    }

    /** 選項名稱不能有半形逗號，Notion 會拒收 */
    fun optionName(s: String) = s.trim().replace(',', '，')

    private fun one(s: String) = if (s.isEmpty()) emptyList() else listOf(s)

    fun chunks(s: String): List<String> = buildList {
        var i = 0
        while (i < s.length) {
            var j = minOf(i + CHUNK, s.length)
            if (j < s.length && s[j - 1].isHighSurrogate()) j--   // 表情符號不要切成兩半
            add(s.substring(i, j)); i = j
        }
    }

    private fun half(s: String) = s.map { if (it in '！'..'～' && it != '～') it - 0xFEE0 else if (it == '　') ' ' else it }.joinToString("")

    fun number(s: String): String? = half(s).replace(",", "").replace(" ", "").toBigDecimalOrNull()?.let { if (it.signum() == 0) "0" else it.stripTrailingZeros().toPlainString() }

    // ── 日期 ──

    class DateValue(val start: LocalDate, val startTime: String, val end: LocalDate?, val endTime: String) {
        val text: String get() = "$start${pad(startTime)}" + if (end == null) "" else " ～ $end${pad(endTime)}"
        val sameKind: Boolean get() = end == null || startTime.isEmpty() == endTime.isEmpty()
        val backwards: Boolean get() = end != null && "$end $endTime" < "$start $startTime"
        private fun pad(t: String) = if (t.isEmpty()) "" else " $t"
        private fun iso(d: LocalDate, t: String) = if (t.isEmpty()) "$d" else LocalDateTime.parse("${d}T$t").atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        fun json(): JSONObject = JSONObject().put("start", iso(start, startTime)).put("end", end?.let { iso(it, endTime) } ?: JSONObject.NULL)
    }

    private val DAY = Regex("(民國)?\\s*(\\d{1,4})\\s*[年/.\\-]\\s*(\\d{1,2})\\s*[月/.\\-]\\s*(\\d{1,2})\\s*日?(?:[\\sT]+(\\d{1,2}):(\\d{2}))?")
    private val PACKED = Regex("(\\d{4})(\\d{2})(\\d{2})")

    /** 看得懂 1995/3/5、1995-03-05、19950305、民國84年3月5日，後面可以加時間，用 ～ 接結束日期。 */
    fun parseDate(s: String): DateValue? {
        val part = half(s).split('～', '~', '到', '至').map(String::trim)
        if (part.size > 2 || part.any { it.isEmpty() }) return null
        val a = day(part[0]) ?: return null
        val b = if (part.size == 2) day(part[1]) ?: return null else null
        return DateValue(a.first, a.second, b?.first, b?.second.orEmpty())
    }

    private fun day(s: String): Pair<LocalDate, String>? = runCatching {
        PACKED.matchEntire(s)?.let { m -> val (y, mo, d) = m.destructured; return@runCatching LocalDate.of(y.toInt(), mo.toInt(), d.toInt()) to "" }
        val m = DAY.matchEntire(s) ?: return null
        val (roc, y, mo, d, h, min) = m.destructured
        val year = if (roc.isNotEmpty()) y.toInt() + 1911 else y.toInt()
        // 「84/3/5」不知道是民國還是西元，不要亂猜
        if (year < 1000) return null
        LocalDate.of(year, mo.toInt(), d.toInt()) to if (h.isEmpty()) "" else java.time.LocalTime.of(h.toInt(), min.toInt()).format(DateTimeFormatter.ofPattern("HH:mm"))
    }.getOrNull()

    private fun dateText(d: JSONObject?): String {
        if (d == null || d.isNull("start")) return ""
        fun f(s: String): String = if (s.length <= 10) s else runCatching { OffsetDateTime.parse(s).atZoneSameInstant(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) }.getOrElse { s.take(16).replace('T', ' ') }
        return f(d.getString("start")) + if (d.isNull("end")) "" else " ～ " + f(d.getString("end"))
    }
}
