package com.kamaje122.kmpeople.notion

import com.kamaje122.kmpeople.data.Person
import com.kamaje122.kmpeople.data.Platform
import org.json.JSONArray
import org.json.JSONObject

/** 一個欄位。[ids] 只有關聯欄位才有。 */
data class Field(val name: String, val type: String, val value: String, val ids: List<String> = emptyList())

/**
 * 把 Notion 的一頁變成一個人。
 * 欄位靠「類型＋名稱關鍵字」認，所以在 Notion 改了欄位名稱或順序也不太會壞。
 */
object NotionParser {
    private val SECRET = Regex("身分證|身份證|證件|護照|收入|薪|密碼|銀行|帳戶|卡號|passport|password|salary|income", RegexOption.IGNORE_CASE)
    private val PARENT = Regex("^(所屬人|上層|上層項目|parent( item)?)$", RegexOption.IGNORE_CASE)
    private val DATE_TITLE = Regex("^\\d{1,4}([/.\\-年]\\d{1,2}).*")
    /** 對看資料的人沒有用處的欄位 */
    private val HIDDEN = setOf("button", "created_time", "last_edited_time", "created_by", "last_edited_by", "unique_id", "verification", "title")

    private val REAL = setOf("姓名", "本名", "真名", "全名", "Real name", "Full name")
    private val LINE = setOf("line", "lineid", "line帳號", "line連結")
    private val IG = setOf("instagram", "ig", "ig帳號", "igid")
    private val ACCOUNTS = mapOf(
        "facebook" to Platform.FB, "fb" to Platform.FB, "messenger" to Platform.FB, "臉書" to Platform.FB, "threads" to Platform.THREADS, "脆" to Platform.THREADS,
        "discord" to Platform.DC, "dc" to Platform.DC, "whatsapp" to Platform.WHATSAPP,
    )
    private val TAIL = Regex("(id|帳號|連結|網址|個人頁|url|link)$")

    /** 這一格是哪個平台的帳號；不是帳號就是 null。電話不算，因為電話、WhatsApp、簡訊都會用到。 */
    fun platformOf(name: String, type: String): Platform? {
        if (type !in setOf("url", "rich_text", "phone_number")) return null
        val k = base(name)
        return if (k in LINE) Platform.LINE else if (k in IG) Platform.IG else ACCOUNTS[k.replace(TAIL, "")]
    }
    fun platformOf(f: Field) = platformOf(f.name, f.type)

    private fun key(name: String) = name.replace(" ", "").lowercase()
    /** 「Instagram 2」是第二個 IG 帳號：名稱後面的數字拿掉再認 */
    private val NUMBER = Regex("(?<=[^0-9])([0-9]{1,2})$")
    private fun base(name: String) = key(name).replace(NUMBER, "")
    /** 同一個平台的第幾格；沒寫數字的是第 1 格 */
    fun slot(name: String): Int = NUMBER.find(key(name))?.value?.toInt() ?: 1

    private val PHONE = Regex("^(備用|公司|工作|私人|個人)?(phone|電話|手機|行動電話|mobile|cell)(號碼|number)?$")
    /** 他自己的電話。緊急聯絡人、家人的電話是別人的，不算。 */
    private val OTHERS = Regex("緊急|家人|家屬|家長|父|母|爸|媽|配偶|先生|太太|監護|代理人|介紹人|emergency", RegexOption.IGNORE_CASE)
    /** 這一格是別人的電話 */
    fun isOthers(name: String) = OTHERS.containsMatchIn(name)
    fun isPhone(name: String, type: String) = type == "phone_number" && PHONE.matches(base(name))

    fun isSecret(name: String) = SECRET.containsMatchIn(name)
    /** 填了這一格的人，會改列在別人底下（例如重要節日），不會單獨出現在通訊錄 */
    fun isParent(p: Prop) = p.type == "relation" && PARENT.matches(p.name)

    /** 編輯畫面的「常用」：聯絡一個人最需要的幾格，照順序；不是常用的回傳 -1。 */
    fun mainRank(p: Prop): Int = when {
        p.type == "title" -> 0
        p.name in REAL -> 1
        p.type == "rich_text" && Regex("綽號|暱稱|nickname", RegexOption.IGNORE_CASE).containsMatchIn(p.name) -> 2
        p.type == "phone_number" && platformOf(p.name, p.type) == null -> 3
        base(p.name) in LINE -> 4
        base(p.name) in IG -> 5
        platformOf(p.name, p.type) != null -> 6 + platformOf(p.name, p.type)!!.ordinal
        p.type == "email" -> 20
        p.type == "date" && Regex("出生|生日|birthday", RegexOption.IGNORE_CASE).containsMatchIn(p.name) -> 21
        p.type == "rich_text" && Regex("地址|address", RegexOption.IGNORE_CASE).containsMatchIn(p.name) -> 22
        else -> -1
    }

    /** 剛存好的那一頁 → 一個人 */
    fun one(page: JSONObject, titles: Map<String, String>, seal: (String) -> String): Person? = person(page, titles, seal)

    /** @param seal 加密用；測試時可以換掉 */
    fun people(rows: List<JSONObject>, seal: (String) -> String): List<Person> {
        val titles = rows.associate { id(it.getString("id")) to titleOf(it) }
        val all = rows.mapNotNull { person(it, titles, seal) }
        // 大家都用同一個表情當圖示的話，拿來當頭像反而分不出誰是誰
        val same = all.groupingBy { it.icon }.eachCount()
        return all.map { if (same.getValue(it.icon) > 3) it.copy(icon = "") else it }
    }

    private fun person(page: JSONObject, titles: Map<String, String>, seal: (String) -> String): Person? {
        val name = titleOf(page); if (name.isEmpty()) return null
        val fs = fields(page, titles)
        fun pick(type: String?, vararg words: String): Field? {
            val hit = fs.filter { f -> f.value.isNotEmpty() && (type == null || f.type == type) }
            return words.firstNotNullOfOrNull { w -> hit.firstOrNull { it.name.contains(w, true) } } ?: if (type != null && words.isEmpty()) hit.firstOrNull() else null
        }
        val real = fs.firstOrNull { it.value.isNotEmpty() && it.name in REAL }
        val nick = pick("rich_text", "綽號", "暱稱", "nickname")
        // 「WhatsApp」那一格也可能是電話類型，不要當成他的電話
        val byslot = fs.filter { it.value.isNotEmpty() }.sortedBy { slot(it.name) }
        val phone = byslot.firstOrNull { isPhone(it.name, it.type) } ?: fs.firstOrNull { it.value.isNotEmpty() && it.type == "phone_number" && platformOf(it) == null && !isOthers(it.name) } ?: pick("rich_text", "手機", "電話", "phone")?.takeIf { !isOthers(it.name) }
        val email = pick("email") ?: pick("rich_text", "email", "信箱")
        val line = byslot.firstOrNull { base(it.name) in LINE }
        val ig = byslot.firstOrNull { base(it.name) in IG }
        val birth = pick("date", "出生", "生日", "birthday")
        val address = pick(null, "地址", "address")?.takeIf { it.type in setOf("rich_text", "place", "url", "formula") }
        val job = fs.filter { it.value.isNotEmpty() && it.type in setOf("multi_select", "select", "rich_text") && Regex("^(公司|職業|職位|職稱|company|job|title)$", RegexOption.IGNORE_CASE).matches(it.name) }
        val tag = fs.firstOrNull { it.value.isNotEmpty() && it.type == "multi_select" && it.name.contains("認識") }
            ?: fs.firstOrNull { it.value.isNotEmpty() && it.type in setOf("multi_select", "select") && Regex("關係|分類|標籤|群組|tag", RegexOption.IGNORE_CASE).containsMatchIn(it.name) }
        val parent = fs.firstOrNull { it.type == "relation" && PARENT.matches(it.name) && it.ids.isNotEmpty() }?.ids?.first().orEmpty()

        val used = setOfNotNull(real, nick, phone, email, line, ig, birth, address).map { it.name }.toSet()
        val rest = fs.filter { it.value.isNotEmpty() && it.name !in used && it.type !in HIDDEN }
        val (secret, open) = rest.partition { isSecret(it.name) }
        return Person(
            id = id(page.getString("id")), name = name, realName = real?.value.orEmpty(), nick = nick?.value.orEmpty(), phone = phone?.value.orEmpty(),
            email = email?.value.orEmpty(), line = line?.value.orEmpty(), instagram = ig?.value.orEmpty(), address = address?.value.orEmpty(),
            birthday = birth?.value.orEmpty().take(10), job = job.joinToString("・") { it.value }, tags = tag?.value?.split("、")?.joinToString(Person.SEP).orEmpty(),
            fields = toJson(open), secrets = if (secret.isEmpty()) "" else seal(toJson(secret)), url = page.optString("url"),
            icon = page.optJSONObject("icon")?.optString("emoji").orEmpty(), editedAt = page.optString("last_edited_time"),
            child = parent.isNotEmpty() || DATE_TITLE.matches(name), parent = parent,
        )
    }

    fun toJson(list: List<Field>): String = JSONArray(list.map { JSONObject().put("n", it.name).put("t", it.type).put("v", it.value) }).toString()
    fun fromJson(s: String): List<Field> = buildList { runCatching { JSONArray(s) }.getOrNull().each { add(Field(it.optString("n"), it.optString("t"), it.optString("v"))) } }

    fun id(s: String) = s.replace("-", "")

    fun titleOf(page: JSONObject): String {
        val p = page.optJSONObject("properties") ?: return ""
        return p.keys().asSequence().map { p.getJSONObject(it) }.firstOrNull { it.optString("type") == "title" }?.let { plain(it.optJSONArray("title")) }.orEmpty()
    }

    fun fields(page: JSONObject, titles: Map<String, String> = emptyMap()): List<Field> {
        val p = page.optJSONObject("properties") ?: return emptyList()
        return p.keys().asSequence().toList().map { name ->
            val o = p.getJSONObject(name); val type = o.optString("type")
            val ids = if (type == "relation") buildList { o.optJSONArray("relation").each { add(id(it.optString("id"))) } } else emptyList()
            Field(name, type, if (type == "relation") relation(ids, titles, o.optBoolean("has_more")) else value(o), ids)
        }
    }

    private fun relation(ids: List<String>, titles: Map<String, String>, more: Boolean): String {
        if (ids.isEmpty()) return ""
        val known = ids.mapNotNull { titles[it]?.ifEmpty { null } }
        return when {
            known.isEmpty() -> "${ids.size}${if (more) "＋" else ""} 筆（在 Notion 看）"
            known.size < ids.size -> known.joinToString("、") + " 等 ${ids.size} 筆"
            else -> known.joinToString("、")
        }
    }

    /** 任何類型的欄位值都變成看得懂的文字；沒填就是空字串。 */
    fun value(o: JSONObject): String {
        val type = o.optString("type")
        if (o.isNull(type)) return ""
        return when (type) {
            "title", "rich_text" -> plain(o.optJSONArray(type))
            "number" -> number(o.optDouble(type))
            "select", "status" -> o.optJSONObject(type)?.optString("name").orEmpty()
            "multi_select" -> buildList { o.optJSONArray(type).each { add(it.optString("name")) } }.joinToString("、")
            "date" -> date(o.optJSONObject(type))
            "people" -> buildList { o.optJSONArray(type).each { add(it.optString("name")) } }.filter { it.isNotEmpty() }.joinToString("、")
            "files" -> buildList { o.optJSONArray(type).each { add(it.optString("name")) } }.joinToString("、")
            "checkbox", "boolean" -> if (o.optBoolean(type)) "✅ 是" else ""
            "url", "email", "phone_number", "string" -> o.optString(type).trim()
            "formula" -> o.optJSONObject(type)?.let { value(it) }.orEmpty()
            "rollup" -> o.optJSONObject(type)?.let { r ->
                if (r.optString("type") == "array") buildList { r.optJSONArray("array").each { add(value(it)) } }.filter { it.isNotEmpty() }.distinct().take(10).joinToString("、") else value(r)
            }.orEmpty()
            "place" -> o.optJSONObject(type)?.let { p -> p.optString("address").ifEmpty { p.optString("name") } }.orEmpty().let { if (it == "null") "" else it }
            "unique_id" -> o.optJSONObject(type)?.let { listOf(it.optString("prefix").takeIf { x -> x != "null" }.orEmpty(), it.optString("number")).filter { x -> x.isNotEmpty() }.joinToString("-") }.orEmpty()
            else -> ""
        }
    }

    private fun number(d: Double): String = when { d.isNaN() -> ""; d == Math.rint(d) && Math.abs(d) < 1e15 -> "%,d".format(d.toLong()); else -> d.toString() }

    private fun date(d: JSONObject?): String {
        if (d == null) return ""
        fun f(s: String) = if (s.length > 10) s.take(10) + " " + s.substring(11).take(5) else s
        val a = f(d.optString("start")); val b = if (d.isNull("end")) "" else f(d.optString("end"))
        return if (b.isEmpty()) a else "$a ～ $b"
    }

    fun plain(a: JSONArray?): String = buildString { a.each { append(it.optString("plain_text")) } }.trim()

    /** 頁面內文變成純文字。 */
    fun blocks(list: List<JSONObject>): String {
        var n = 0
        return list.mapNotNull { b ->
            val type = b.optString("type"); val o = b.optJSONObject(type)
            n = if (type == "numbered_list_item") n + 1 else 0
            val t = plain(o?.optJSONArray("rich_text"))
            when (type) {
                "heading_1", "heading_2", "heading_3", "heading_4" -> if (t.isEmpty()) null else "\n【$t】"
                "bulleted_list_item", "toggle" -> "・$t"
                "numbered_list_item" -> "$n. $t"
                "to_do" -> (if (o?.optBoolean("checked") == true) "☑ " else "☐ ") + t
                "quote", "callout" -> "「$t」"
                "divider" -> "────"
                "image" -> "［圖片］"
                "file", "pdf", "video", "audio" -> "［檔案］"
                "child_page", "child_database" -> "📄 " + o?.optString("title").orEmpty()
                "bookmark", "embed", "link_preview" -> o?.optString("url")
                else -> t.ifEmpty { null }
            }
        }.joinToString("\n").trim()
    }
}
