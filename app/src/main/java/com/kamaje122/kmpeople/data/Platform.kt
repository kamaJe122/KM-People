package com.kamaje122.kmpeople.data

/** 五個聊天平台。[packages] 是手機上的 App，一個平台可能有好幾個（FB 有 Messenger 和 Facebook）。 */
enum class Platform(val id: String, val label: String, val fullName: String, val packages: List<String>, val color: Long) {
    LINE("line", "LINE", "LINE", listOf("jp.naver.line.android"), 0xFF06C755),
    FB("fb", "FB", "Facebook／Messenger", listOf("com.facebook.orca", "com.facebook.mlite", "com.facebook.katana"), 0xFF0866FF),
    IG("ig", "IG", "Instagram", listOf("com.instagram.android"), 0xFFD6249F),
    THREADS("threads", "脆", "脆（Threads）", listOf("com.instagram.barcelona"), 0xFF3C3C43),
    DC("dc", "DC", "Discord", listOf("com.discord"), 0xFF5865F2);

    companion object {
        fun of(id: String): Platform? = entries.firstOrNull { it.id == id }
        fun ofPackage(pkg: String): Platform? = entries.firstOrNull { pkg in it.packages }
    }
}
