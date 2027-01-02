package com.kamaje122.kmpeople.core

import android.content.Context
import com.kamaje122.kmpeople.data.ChatRoom
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.km
import com.kamaje122.kmpeople.ui.ChatThread
import com.kamaje122.kmpeople.ui.common.Clip
import com.kamaje122.kmpeople.ui.common.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** 把一句話送出去。能直接送就送；不能的話複製文字、打開那個 App。 */
object Courier {
    /** @return true 已經送出；false 還要到那個 App 貼上（或失敗，原因已經顯示了） */
    suspend fun send(c: Context, t: ChatThread, room: ChatRoom?, body: String): Boolean {
        val km = c.km; val text = body.trim(); if (text.isEmpty()) return false
        if (room != null && room.id in km.beeper.links.value) {
            // 離開畫面也要記下來，不然送出去了這裡卻沒有
            val err = withContext(NonCancellable) { km.beeper.send(room.id, text).also { if (it == null) km.recorder.sent(room.id, text) } }
            if (err != null) toast(c, err); return err == null
        }
        if (room != null && room.id in ReplyHub.live.value) {
            val err = ReplyHub.send(c, room.id, text); if (err != null) { toast(c, err); return false }
            withContext(NonCancellable + Dispatchers.IO) { km.recorder.sent(room.id, text) }; return true
        }
        val p = room?.let { Platform.of(it.platform) } ?: way(t) ?: run { toast(c, "還不知道 ${t.name} 的任何帳號，先到個人資料填"); return false }
        Clip.copy(c, text, "已複製，到 ${p.label} 貼上就好")
        val why = if (room != null) ReplyHub.open(c, room, t.person, !t.several(room.platform), copyName = false) else ReplyHub.open(c, p, null, t.person, copyName = false)
        why?.let { toast(c, "文字已複製。$it") }
        return false
    }

    /** 能直接回的優先，不然就是最近用的 */
    fun room(c: Context, t: ChatThread): ChatRoom? { val live = ReplyHub.live.value + c.km.beeper.links.value.let { l -> t.chats.map { it.id }.filter { it in l } }; return t.chats.firstOrNull { it.id in live } ?: t.chats.firstOrNull() }
    fun direct(c: Context, t: ChatThread) = room(c, t)?.let { it.id in ReplyHub.live.value || it.id in c.km.beeper.links.value } == true
    /** 沒有聊天室時，從哪個帳號找他 */
    fun way(t: ChatThread): Platform? = t.person?.let { p -> listOf(Platform.LINE, Platform.SMS, Platform.IG, Platform.WHATSAPP, Platform.FB, Platform.DC, Platform.THREADS).firstOrNull { ReplyHub.webLink(it, p) != null } }
}
