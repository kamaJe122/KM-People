package com.kamaje122.kmpeople.core

import com.kamaje122.kmpeople.data.Platform
import java.time.LocalDate
import java.time.ZoneId

/** 搜尋框打的字拆成條件：「from:小美 platform:line 2026/12 報價」 */
data class Query(val words: String, val who: String = "", val platform: Platform? = null, val from: LocalDate? = null, /** 不含這一天 */ val until: LocalDate? = null) {
    val filtered: Boolean get() = who.isNotEmpty() || platform != null || from != null
    val since: Long get() = from?.ms() ?: 0
    val before: Long get() = until?.ms() ?: Long.MAX_VALUE
    private fun LocalDate.ms() = atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** 「小美說的・LINE・2026/12」 */
    val said: String get() = listOfNotNull(who.ifEmpty { null }?.let { "$it 說的" }, platform?.label, from?.let { a -> "${a.year}/${a.monthValue}" + if (until == a.plusDays(1)) "/${a.dayOfMonth}" else "" }).joinToString("・")

    companion object {
        private val WHO = Regex("(?:from|誰|來自)[:：](\\S+)", RegexOption.IGNORE_CASE)
        private val WHERE = Regex("(?:platform|平台)[:：](\\S+)", RegexOption.IGNORE_CASE)
        private val DATE = Regex("(?<!\\S)(\\d{4})[/-](\\d{1,2})(?:[/-](\\d{1,2}))?(?!\\S)")

        fun platform(s: String): Platform? = s.lowercase().let { k -> Platform.entries.firstOrNull { p -> k == p.id || k == p.label.lowercase() || k.length >= 2 && p.fullName.lowercase().contains(k) || k == p.field.lowercase() } }

        fun of(raw: String): Query {
            var s = raw; val who = WHO.find(s)?.groupValues?.get(1).orEmpty(); s = s.replace(WHO, " ")
            // 還沒打完的「platform:li」不要當成要找的字
            val p = WHERE.find(s)?.let { platform(it.groupValues[1]) }; s = s.replace(WHERE, " ")
            var a: LocalDate? = null; var b: LocalDate? = null
            DATE.find(s)?.let { m ->
                val d = m.groupValues[3]; a = runCatching { LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), d.toIntOrNull() ?: 1) }.getOrNull()
                if (a != null) { b = if (d.isEmpty()) a!!.plusMonths(1) else a!!.plusDays(1); s = s.replaceRange(m.range, " ") }
            }
            return Query(s.replace(Regex("(?:from|platform|誰|來自|平台)[:：]\\s*$", RegexOption.IGNORE_CASE), "").trim().replace(Regex("\\s+"), " "), who, p, a, b)
        }
    }
}
