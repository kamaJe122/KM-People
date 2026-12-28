package com.kamaje122.kmpeople.core

/** 電話號碼的各種寫法換成同一種，才比得出是不是同一支：0912-345-678、+886 912 345 678、886912345678 都是 0912345678。 */
object Tel {
    fun norm(s: String): String {
        val d = s.filter { it in '0'..'9' }; val abroad = s.trimStart { !it.isDigit() && it != '+' }.startsWith("+") || d.startsWith("00")
        val n = if (d.startsWith("00")) d.drop(2) else d
        return when {
            n.startsWith("886") && n.length in 11..13 -> "0" + n.drop(3).trimStart('0')
            abroad -> "+$n"
            else -> n
        }
    }

    private val EXT = Regex("\\s*(?:分機|轉|ext\\.?|#)\\s*(\\d{1,6})\\s*$", RegexOption.IGNORE_CASE)
    /** 撥號用：一格好幾支只撥第一支；分機用逗號接在後面，接通後會自動按。 */
    fun dial(s: String): String = s.split(SPLIT).firstOrNull { p -> p.any(Char::isDigit) }?.trim()?.replace(EXT, ",$1") ?: s
    private val SPLIT = Regex("[/、,，;；\\n]")

    /** 整串就是一支電話才算；有名字、或太短（簡碼、廣告簡訊）就是 null。 */
    fun only(raw: String): String? = raw.replace(EXT, "").let { s -> if (s.any(Char::isLetter) || s.count { it in '0'..'9' } < 8) null else norm(s) }

    /** 一格裡可能填了好幾支 */
    fun all(s: String): List<String> = s.split(SPLIT).mapNotNull(::only)

    /** wa.me 網址要的格式：國碼開頭、只有數字。沒寫國碼就當台灣。 */
    fun world(s: String): String? = all(s).firstOrNull()?.let { if (it.startsWith("+")) it.drop(1) else if (it.startsWith("0")) "886" + it.drop(1) else it }
}
