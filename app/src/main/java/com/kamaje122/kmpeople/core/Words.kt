package com.kamaje122.kmpeople.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/** 看懂一句話裡的日期、時間、人數、地址、網址。純函式，不連網。 */
object Words {
    enum class Kind { WHEN, PEOPLE, PLACE, LINK }
    data class Mark(val from: Int, val to: Int, val kind: Kind, val text: String)
    /** [time] 是 null = 只說了哪一天 */
    data class Moment(val date: LocalDate, val time: LocalTime?, val rest: String)

    private const val CN = "[一二兩三四五六七八九十]"
    private const val NUM = "(?:\\d{1,2}|$CN{1,3})"
    private const val HAN = "\\u4e00-\\u9fff"
    private val FULL = Regex("(\\d{4})\\s*[/.\\-年]\\s*(\\d{1,2})\\s*[/.\\-月]\\s*(\\d{1,2})\\s*[日號]?")
    private val MONTH = Regex("($NUM)\\s*月\\s*($NUM)\\s*[日號]")
    private val SLASH = Regex("(?<![\\d/.:])(\\d{1,2})/(\\d{1,2})(?![\\d/%])")
    private val NEAR = Regex("大後天|後天|明天|明日|今天|今日|(?:今晚|明晚|明早)(?=\\D)")
    private val WEEK = Regex("(下下|下|這|本)?個?(?:週|周|星期|禮拜)([一二三四五六日天])(?!個|起|次)")
    private const val PART = "凌晨|清晨|早上|上午|中午|下午|傍晚|晚上|今晚|明晚|明早"
    private val TIME = Regex("(?:($PART)\\s*)?(?:(\\d{1,2})[:：](\\d{2})(?![\\d:：])|($NUM)\\s*[點点](?:\\s*(半|一刻|三刻|整|$NUM\\s*分))?)(?!\\s*(?:就好|鐘就|以?後再說))")
    private val PEOPLE = Regex("\\d{1,2}\\s*大\\s*\\d{1,2}\\s*小|(?<![第\\d.])(?:\\d{1,3}|$CN{1,3})\\s*(?:位|個人|人)(?![民生家份次們])")
    private val LINK = Regex("https?://[^\\s$HAN，。！？、；：（）「」『』《》<>\"]+", RegexOption.IGNORE_CASE)
    private val PLACE = Regex("(?:[$HAN]{2,3}[縣市])?(?:[$HAN]{1,3}[區鄉鎮市])?[$HAN]{1,12}?(?:路|街|大道)\\s*(?:(?:\\d{1,2}|$CN{1,2})\\s*段)?\\s*(?:\\d+\\s*巷)?\\s*(?:\\d+\\s*弄)?\\s*\\d+(?:\\s*[-之]\\s*\\d+)?\\s*號(?:\\s*(?:\\d+|$CN{1,3})\\s*樓)?(?:\\s*之\\s*\\d+)?")
    /** 「我住中山路」只留「中山路」 */
    private val LEAD = Regex("^.*(?:在|到|是|住|去|送|寄|址|往|來|給|約)(?=[$HAN]{2,}?(?:路|街|大道))")

    fun number(s: String): Int? {
        s.toIntOrNull()?.let { return it }
        fun d(c: Char) = "一二三四五六七八九".indexOf(if (c == '兩') '二' else c) + 1
        val i = s.indexOf('十'); if (i < 0) return if (s.length == 1) d(s[0]).takeIf { it > 0 } else null
        return (if (i == 0) 1 else d(s[i - 1])) * 10 + if (i == s.lastIndex) 0 else d(s[i + 1])
    }

    private fun day(text: String, base: LocalDate): List<Pair<IntRange, LocalDate>> = buildList<Pair<IntRange, LocalDate>> {
        fun put(m: MatchResult, y: Int?, mo: Int?, d: Int?) {
            if (mo == null || d == null || any { it.first.first <= m.range.last && m.range.first <= it.first.last }) return
            var x = runCatching { LocalDate.of(y ?: base.year, mo, d) }.getOrNull() ?: return
            // 沒寫哪一年：十二月說「1/3」是明年
            if (y == null && x.isBefore(base.minusDays(60))) x = x.plusYears(1)
            add(m.range to x)
        }
        FULL.findAll(text).forEach { m -> put(m, m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }
        MONTH.findAll(text).forEach { m -> put(m, null, number(m.groupValues[1]), number(m.groupValues[2])) }
        SLASH.findAll(text).forEach { m -> put(m, null, m.groupValues[1].toInt(), m.groupValues[2].toInt()) }
        NEAR.findAll(text).forEach { m -> add(m.range to base.plusDays(when (m.value) { "大後天" -> 3L; "後天" -> 2L; "明天", "明日", "明晚", "明早" -> 1L; else -> 0L })) }
        WEEK.findAll(text).forEach { m ->
            val w = DayOfWeek.of("一二三四五六日".indexOf(if (m.groupValues[2] == "天") "日" else m.groupValues[2]) + 1); val monday = base.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusDays(w.value - 1L)
            add(m.range to when (m.groupValues[1]) { "下下" -> monday.plusWeeks(2); "下" -> monday.plusWeeks(1); "這", "本" -> monday; else -> base.with(TemporalAdjusters.nextOrSame(w)) })
        }
    }.sortedBy { it.first.first }

    private fun clock(text: String, days: List<IntRange>): List<Pair<IntRange, Pair<LocalTime, Boolean>>> = TIME.findAll(text).mapNotNull { m ->
        val g = m.groupValues; val part = g[1]
        // 「快一點」「有兩點要說」不是時間：中文數字前面要有「下午」或日期，不然後面要有「半、分、整」
        val bare = part.isEmpty() && g[4].isNotEmpty() && g[5].isEmpty()
        if (bare && days.none { d -> d.last < m.range.first && text.substring(d.last + 1, m.range.first).isBlank() } && (!g[4][0].isDigit() || m.range.last < text.lastIndex && text[m.range.last + 1] in "鐘多")) return@mapNotNull null
        var h = (if (g[2].isNotEmpty()) g[2].toInt() else number(g[4])) ?: return@mapNotNull null
        val min = if (g[2].isNotEmpty()) g[3].toInt() else when (val x = g[5]) { "", "整" -> 0; "半" -> 30; "一刻" -> 15; "三刻" -> 45; else -> number(x.dropLast(1).trim()) ?: 0 }
        if (h > 24 || min > 59) return@mapNotNull null
        var late = false
        when (part) {
            "下午", "傍晚", "晚上", "今晚", "明晚" -> if (h == 12 && part != "下午") { h = 0; late = true } else if (h in 1..11) h += 12
            "中午" -> if (h in 1..3) h += 12
            "凌晨", "清晨", "早上", "上午", "明早" -> if (h == 12) h = 0
            // 沒說上午下午：1 到 6 點多半是下午
            else -> if (h in 1..6 && !(g[2].length == 2 && g[2][0] == '0')) h += 12
        }
        if (h == 24) { h = 0; late = true }
        m.range to (LocalTime.of(h, min) to late)
    }.toList()

    /** 要標顏色的地方，照順序、不重疊 */
    fun marks(text: String): List<Mark> {
        if (text.length > 5_000) return emptyList()
        val out = ArrayList<Mark>()
        fun put(r: IntRange, k: Kind) { if (!r.isEmpty() && out.none { it.from <= r.last && r.first < it.to }) out += Mark(r.first, r.last + 1, k, text.substring(r.first, r.last + 1)) }
        LINK.findAll(text).forEach { put(it.range.first..it.range.last - it.value.reversed().takeWhile { c -> c in ".,;:!?)]}'" }.length, Kind.LINK) }
        PLACE.findAll(text).forEach { m -> val skip = LEAD.find(m.value)?.value?.length ?: 0; put(m.range.first + skip..m.range.last, Kind.PLACE) }
        val days = day(text, LocalDate.of(2000, 1, 3)).map { it.first }
        clock(text, days).forEach { put(it.first, Kind.WHEN) }; days.forEach { put(it, Kind.WHEN) }
        PEOPLE.findAll(text).forEach { put(it.range, Kind.PEOPLE) }
        return out.sortedBy { it.from }
    }

    /** 「週六下午三點看屋」→ 哪一天、幾點、看屋。[at] 是說這句話的時間。沒有日期也沒有時間就是 null。 */
    fun moment(text: String, at: LocalDateTime): Moment? {
        val days = day(text, at.toLocalDate()); val times = clock(text, days.map { it.first })
        val d = days.firstOrNull(); val t = times.firstOrNull(); if (d == null && t == null) return null
        // 只說「三點」：已經過了就是明天
        var date = d?.second ?: at.toLocalDate().let { if (t!!.second.first.isBefore(at.toLocalTime()) && !t.second.second) it.plusDays(1) else it }
        if (t?.second?.second == true) date = date.plusDays(1)
        val rest = StringBuilder(text); (listOfNotNull(d?.first, t?.first)).sortedByDescending { it.first }.forEach { rest.delete(it.first, it.last + 1) }
        return Moment(date, t?.second?.first, rest.toString().replace(Regex("[\\s，,。、]+"), " ").trim(' ', '！', '!', '？', '?', '～', '~', '-'))
    }

    fun links(text: String) = marks(text).filter { it.kind == Kind.LINK }.map { it.text }
    fun place(text: String) = marks(text).firstOrNull { it.kind == Kind.PLACE }?.text

    // ── 通訊錄的地址 ──

    /** 拿掉郵遞區號和縣市，一眼看到路名 */
    fun road(address: String): String = address.lines().joinToString(" ").trim().replace(Regex("^\\d{3,6}\\s*"), "").replace(Regex("^(台灣|臺灣)"), "").replace(Regex("^[$HAN]{2}[縣市](?=.{2,})"), "").trim()
    /** 台北市中山區 → 中山區 */
    fun district(address: String): String? = Regex("^(?:\\d{3,6}\\s*)?(?:台灣|臺灣)?(?:[$HAN]{2}[縣市])?([$HAN]{1,3}[區鄉鎮市])").find(address.trim())?.groupValues?.get(1)

    // ── 網址 ──

    private val SITES = listOf(
        "docs.google.com/document" to "Google 文件", "docs.google.com/spreadsheets" to "Google 試算表", "docs.google.com/presentation" to "Google 簡報", "docs.google.com/forms" to "Google 表單", "forms.gle" to "Google 表單",
        "drive.google.com" to "Google 雲端硬碟", "photos.google.com" to "Google 相簿", "photos.app.goo.gl" to "Google 相簿", "maps.app.goo.gl" to "Google 地圖", "goo.gl/maps" to "Google 地圖", "maps.google.com" to "Google 地圖", "google.com/maps" to "Google 地圖", "meet.google.com" to "Google 會議",
        "youtube.com" to "YouTube", "youtu.be" to "YouTube", "dropbox.com" to "Dropbox", "1drv.ms" to "OneDrive", "onedrive.live.com" to "OneDrive", "sharepoint.com" to "SharePoint", "icloud.com" to "iCloud", "wetransfer.com" to "WeTransfer", "we.tl" to "WeTransfer", "mega.nz" to "MEGA",
        "figma.com" to "Figma", "canva.com" to "Canva", "canva.link" to "Canva", "notion.so" to "Notion", "notion.site" to "Notion", "github.com" to "GitHub", "zoom.us" to "Zoom", "teams.microsoft.com" to "Teams",
        "instagram.com" to "Instagram", "threads.com" to "脆（Threads）", "threads.net" to "脆（Threads）", "facebook.com" to "Facebook", "fb.watch" to "Facebook", "line.me" to "LINE", "lin.ee" to "LINE", "tiktok.com" to "TikTok", "shopee.tw" to "蝦皮", "shp.ee" to "蝦皮", "vimeo.com" to "Vimeo", "spotify.com" to "Spotify",
    )
    /** 大家都認識的網站叫什麼名字；不認識的就是網址本身 */
    fun site(url: String): Pair<String, Boolean> {
        val u = url.substringAfter("://"); val host = u.substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@').substringBefore(':').lowercase().removePrefix("www."); val path = host + "/" + u.substringAfter('/', "")
        val hit = SITES.firstOrNull { (k, _) -> if ('/' in k) path.startsWith(k) else host == k || host.endsWith(".$k") }
        return if (hit != null) hit.second to true else host to false
    }
}
