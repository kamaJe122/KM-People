package com.kamaje122.kmpeople.data

/**
 * 七個聊天平台。[packages] 是手機上的 App，一個平台可能有好幾個（FB 有 Messenger 和 Facebook；簡訊看手機廠牌）。
 * [field] 是通訊錄還沒有這一格時，要在 Notion 新增的欄位名稱；[chatOnly] 代表只有聊天，沒有貼文。
 */
enum class Platform(val id: String, val label: String, val fullName: String, val packages: List<String>, val color: Long, val field: String, val chatOnly: Boolean = false) {
    LINE("line", "LINE", "LINE", listOf("jp.naver.line.android"), 0xFF06C755, "LINE", chatOnly = true),
    FB("fb", "FB", "Facebook／Messenger", listOf("com.facebook.orca", "com.facebook.mlite", "com.facebook.katana"), 0xFF0866FF, "Facebook"),
    IG("ig", "IG", "Instagram", listOf("com.instagram.android"), 0xFFD6249F, "Instagram"),
    THREADS("threads", "脆", "脆（Threads）", listOf("com.instagram.barcelona"), 0xFF3C3C43, "Threads"),
    DC("dc", "DC", "Discord", listOf("com.discord"), 0xFF5865F2, "Discord"),
    WHATSAPP("wa", "WhatsApp", "WhatsApp", listOf("com.whatsapp", "com.whatsapp.w4b"), 0xFF0B7A6B, "WhatsApp", chatOnly = true),
    SMS("sms", "簡訊", "簡訊", listOf("com.google.android.apps.messaging", "com.samsung.android.messaging", "com.android.mms", "com.android.messaging", "com.asus.message", "com.sonyericsson.conversations", "com.oneplus.mms"), 0xFFA8480A, "Phone", chatOnly = true);

    companion object {
        /** 「LINE、FB、…」：說明文字用，新增平台時不用一個一個改 */
        val names: String = entries.joinToString("、") { it.label }
        fun of(id: String): Platform? = entries.firstOrNull { it.id == id }
        fun ofPackage(pkg: String): Platform? = entries.firstOrNull { pkg in it.packages }
    }
}
