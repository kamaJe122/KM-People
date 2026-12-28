package com.kamaje122.kmpeople.core

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.zip.ZipInputStream

/** LINE 匯出的一段對話。[name] 是聊天室名稱。 */
data class LineChat(val name: String, val lines: List<Line>) {
    /** @param minute 那一分鐘的開始；LINE 匯出檔沒有秒數 */
    data class Line(val minute: Long, val sender: String, val text: String)
    /** 說過話的人，話最多的在前面 */
    val senders: List<String> by lazy { lines.groupingBy { it.sender }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }

    /** 猜哪個名字是我：一對一時，不是對方的就是我。猜不出來是 null；空字串代表裡面沒有我說的話。 */
    fun guessMe(saved: String): String? {
        val others = senders - name
        return when { saved.isNotEmpty() && saved in senders && saved != name -> saved; name in senders && others.isEmpty() -> ""; name in senders && others.size == 1 -> others[0]; else -> null }
    }
}

/**
 * 讀 LINE「傳送聊天記錄」產生的文字檔。
 * 手機版用 Tab 隔開，電腦版用空白隔開；中文、英文的日期和上午／下午都認得。
 */
object LineExport {
    class NotLine(why: String) : Exception(why)
    private const val MAX = 60_000_000

    private val HEAD = listOf(Regex("與(.+)的聊天(?:[記紀]錄)?"), Regex("(.+)的聊天[記紀]錄"), Regex("Chat history (?:with|in) (.+)", RegexOption.IGNORE_CASE))
    /** 一定要有星期，才不會把訊息裡的日期當成新的一天 */
    private val DAY = Regex("(\\d{4})[./\\-年](\\d{1,2})[./\\-月](\\d{1,2})日?\\s*(?:[（(].{1,9}[)）]|星期.|[週周].|[A-Za-z]{3,9}\\.?)")
    private val DAY_EN = Regex("[A-Za-z]{3,9}\\.?,?\\s+(\\d{1,2})/(\\d{1,2})/(\\d{4})")
    private val TIME = Regex("(上午|下午|凌晨|早上|中午|晚上|[AaPp][Mm])?\\s?(\\d{1,2}):(\\d{2})(?:\\s?([AaPp][Mm]))?([\\t ])(.*)")

    /** @param fileName 檔案裡沒寫是和誰的聊天時，從檔名看 */
    fun read(bytes: ByteArray, fileName: String): LineChat {
        if (bytes.size > 3 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            val hit = try { ZipInputStream(bytes.inputStream()).use { z -> generateSequence { z.nextEntry }.firstOrNull { it.name.endsWith(".txt", true) }?.let { it.name to limited(z) } } } catch (e: NotLine) { throw e } catch (_: Exception) { throw NotLine("這個壓縮檔打不開") }
            return parse(text(hit?.second ?: throw NotLine("壓縮檔裡沒有文字檔")), fileName.ifEmpty { hit.first })
        }
        return parse(text(bytes), fileName)
    }

    fun limited(i: java.io.InputStream): ByteArray {
        val o = java.io.ByteArrayOutputStream(); val b = ByteArray(65_536)
        while (true) { val n = i.read(b); if (n < 0) return o.toByteArray(); o.write(b, 0, n); if (o.size() > MAX) throw NotLine("檔案太大了（超過 60 MB）") }
    }

    private fun text(b: ByteArray): String = when {
        b.size > 1 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte() -> String(b, Charsets.UTF_16LE)
        b.size > 1 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte() -> String(b, Charsets.UTF_16BE)
        else -> String(b, Charsets.UTF_8)
    }

    private class Raw(val at: Long, val tab: Boolean, var body: String)

    fun parse(text: String, fileName: String = "", zone: ZoneId = ZoneId.systemDefault()): LineChat {
        val rows = text.removePrefix("\uFEFF").replace('\u202F', ' ').replace('\u00A0', ' ').lines()
        // 英文日期分不出月／日在前：只要有一個大於 12，就知道是日在前
        val dayFirst = rows.any { r -> DAY_EN.matchEntire(r.trim())?.let { it.groupValues[1].toInt() > 12 } == true }
        val out = ArrayList<Raw>(); var day: LocalDate? = null; var last = LocalTime.MIN; val tabbed = rows.any { r -> r.contains('\t') && TIME.matchEntire(r)?.groupValues?.get(5) == "\t" }
        for (r in rows) {
            val d = date(r.trim(), dayFirst); if (d != null) { day = d; last = LocalTime.MIN; continue }
            val m = if (day == null) null else TIME.matchEntire(r); val t = m?.let(::time)
            // 電腦版沒有 Tab：時間往回跳，代表是訊息內容裡的時間
            if (t != null && (if (tabbed) m.groupValues[5] == "\t" else t >= last)) { last = t; out += Raw(day!!.atTime(t).atZone(zone).toInstant().toEpochMilli(), tabbed, m.groupValues[6]) }
            else out.lastOrNull()?.let { it.body += "\n" + r }
        }
        val head = title(rows.firstOrNull { it.isNotBlank() }.orEmpty().trim()).ifEmpty { title(fileName.substringBeforeLast('.')) }
        val names = if (tabbed) emptyList() else spaced(out, head)
        val lines = out.mapNotNull { r ->
            val (who, what) = if (r.tab) r.body.substringBefore('\t', "") to r.body.substringAfter('\t')
            else (names.firstOrNull { r.body.startsWith("$it ") } ?: r.body.substringBefore(' ', "").substringBefore('\n')).let { it to r.body.removePrefix(it).removePrefix(" ") }
            // 沒有名字的是系統訊息，例如「已收回訊息」
            val body = unquote(what.trim()); if (who.isBlank() || body.isEmpty()) null else LineChat.Line(r.at, who.trim(), body)
        }
        if (lines.isEmpty()) throw NotLine("這不是 LINE 匯出的聊天記錄")
        val speakers = lines.map { it.sender }.distinct()
        return LineChat(head.ifEmpty { speakers.singleOrNull() ?: throw NotLine("看不出是和誰的聊天。請不要改檔名，再從 LINE 傳一次") }, lines)
    }

    private fun title(s: String): String {
        val t = s.trim(); val b = t.removePrefix("[LINE]").removePrefix("[LINE_").trim()
        return HEAD.firstNotNullOfOrNull { it.matchEntire(b)?.groupValues?.get(1) }?.trim() ?: ""
    }

    private fun date(s: String, dayFirst: Boolean): LocalDate? {
        val v = DAY.matchEntire(s)?.groupValues?.let { listOf(it[1], it[2], it[3]) } ?: DAY_EN.matchEntire(s)?.groupValues?.let { if (dayFirst) listOf(it[3], it[2], it[1]) else listOf(it[3], it[1], it[2]) } ?: return null
        return runCatching { LocalDate.of(v[0].toInt(), v[1].toInt(), v[2].toInt()) }.getOrNull()
    }

    fun hour(h: Int, tag: String) = when (tag) { "下午", "晚上", "PM", "中午" -> if (h < 12 && !(tag == "中午" && h == 11)) h + 12 else h; "上午", "凌晨", "早上", "AM" -> if (h == 12) 0 else h; else -> h }

    private fun time(m: MatchResult): LocalTime? {
        val h = m.groupValues[2].toInt(); val tag = m.groupValues[1].ifEmpty { m.groupValues[4] }.uppercase()
        return runCatching { LocalTime.of(hour(h, tag), m.groupValues[3].toInt()) }.getOrNull()
    }

    /** 電腦版用空白隔開，名字裡也可能有空白：同一個開頭幾乎每次都接同一個字，就當成名字的一部分。 */
    private fun spaced(rows: List<Raw>, head: String): List<String> {
        val rest = rows.map { it.body.lineSequence().first() }.filter { head.isEmpty() || !it.startsWith("$head ") }
        val names = rest.groupBy { it.substringBefore(' ', "") }.filter { it.key.isNotEmpty() }.map { (first, list) ->
            var name = first
            while (list.size >= 10) {
                val next = list.map { it.removePrefix(name).trimStart().let { r -> if (' ' in r) r.substringBefore(' ') else "" } }.groupingBy { it }.eachCount().maxByOrNull { it.value } ?: break
                if (next.key.isEmpty() || next.value < list.size * 9 / 10) break
                name += " " + next.key
            }
            name
        }
        return (listOf(head) + names).filter { it.isNotEmpty() }.sortedByDescending { it.length }
    }

    /** 換行的訊息會用引號包起來 */
    private fun unquote(s: String) = if (s.length > 2 && '\n' in s && s.startsWith('"') && s.endsWith('"')) s.substring(1, s.length - 1).replace("\"\"", "\"").trim() else s
}
