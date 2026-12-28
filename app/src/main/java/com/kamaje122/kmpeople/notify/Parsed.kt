package com.kamaje122.kmpeople.notify

import android.graphics.Bitmap
import android.net.Uri
import com.kamaje122.kmpeople.data.Platform

/** 一則通知解析後的結果。 */
sealed interface Parsed {
    /** 不記錄，[reason] 會顯示在「通知檢查」頁 */
    data class Skip(val reason: String) : Parsed
    data class Chat(
        val platform: Platform,
        /** 平台給的聊天室代號；沒有就用名稱 */
        val rawKey: String,
        val name: String,
        val isGroup: Boolean,
        val messages: List<Line>,
        /** 不是聊天，而是回覆貼文、按讚這類互動 */
        val activity: Boolean = false,
        /** 通知有沒有附完整的對話格式 */
        val styled: Boolean = false,
    ) : Parsed

    data class Line(val sender: String, val text: String, val at: Long, val out: Boolean = false, val uri: Uri? = null, val mime: String? = null, val picture: Bitmap? = null, /** 未接來電 */ val call: Boolean = false)
}
