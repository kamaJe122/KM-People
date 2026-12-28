package com.kamaje122.kmpeople.core

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import com.kamaje122.kmpeople.data.ChatRoom
import com.kamaje122.kmpeople.data.Person
import com.kamaje122.kmpeople.data.Platform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** 通知附帶的「回覆」和「打開聊天室」入口。只能存在記憶體裡，App 被系統關掉就要等下一則訊息。 */
object ReplyHub {
    class Entry(val open: PendingIntent?, val reply: PendingIntent?, val inputs: List<RemoteInput>)

    private val entries = java.util.concurrent.ConcurrentHashMap<String, Entry>()
    private val _live = MutableStateFlow<Set<String>>(emptySet())
    /** 目前可以直接回覆的聊天室 */
    val live: StateFlow<Set<String>> = _live

    /** @param post 貼文互動：在那裡回覆是公開留言，所以不留回覆入口，免得私訊貼到大家看得到的地方 */
    fun remember(room: String, n: Notification, post: Boolean = false) {
        val action = if (post) null else replyAction(n); val old = entries[room]
        entries[room] = Entry(n.contentIntent ?: old?.open, action?.actionIntent ?: old?.reply, action?.remoteInputs?.toList() ?: old?.inputs.orEmpty())
        _live.update { if (entries[room]?.reply != null) it + room else it }
    }

    fun canOpen(room: String) = entries[room]?.open != null
    fun forget(room: String) { entries.remove(room); _live.update { it - room } }
    fun clear() { entries.clear(); _live.value = emptySet() }

    private fun replyAction(n: Notification): Notification.Action? {
        val all = (n.actions?.toList().orEmpty() + Notification.WearableExtender(n).actions).filter { a -> a.actionIntent != null && a.remoteInputs?.any { it.allowFreeFormInput } == true }
        return all.firstOrNull { it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY } ?: all.firstOrNull()
    }

    /** @return 錯誤訊息；null 表示已經交給那個 App 送出 */
    fun send(c: Context, room: String, text: String): String? {
        val e = entries[room]; val pi = e?.reply ?: return "現在不能直接回覆，要等對方再傳一次訊息"
        return try {
            val intent = Intent()
            RemoteInput.addResultsToIntent(e.inputs.toTypedArray(), intent, Bundle().apply { e.inputs.forEach { putCharSequence(it.resultKey, text) } })
            pi.send(c, 0, intent)
            null
        } catch (x: PendingIntent.CanceledException) { forget(room); "回覆入口已經過期，要等對方再傳一次訊息" }
    }

    /** [person] 只有一個帳號，或打開第一個就好的時候用 */
    fun open(c: Context, p: Platform, room: String?, person: Person?): String? = open(c, p, room, person?.account(p))
    /** 打開這一間；他有好幾個帳號又看不出是哪個時，只打開 App，免得開到另一個帳號 */
    fun open(c: Context, r: ChatRoom, person: Person?, alone: Boolean): String? = open(c, Platform.of(r.platform)!!, r.id, Matcher.accountOf(person, r, alone))

    /** 打開那個 App 的聊天室；沒有入口時，退而求其次打開個人頁或 App 首頁。 @return 給使用者看的說明，null 表示直接到聊天室 */
    fun open(c: Context, p: Platform, room: String?, account: String?): String? {
        room?.let { entries[it] }?.open?.let { pi ->
            val opt = if (Build.VERSION.SDK_INT >= 34) ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle() else null
            if (runCatching { pi.send(c, 0, null, null, null, null, opt) }.isSuccess) return null
        }
        account?.let { webLink(p, it) }?.let { link ->
            if (p == Platform.SMS) { if (Phone.sms(c, link)) return null } else {
                val view = Intent(Intent.ACTION_VIEW, Uri.parse(link))
                // 先指定用那個 App 開，不行才交給瀏覽器
                if (p.packages.any { start(c, Intent(view).setPackage(it)) } || start(c, view)) return null
            }
        }
        for (pkg in p.packages) c.packageManager.getLaunchIntentForPackage(pkg)?.let { if (start(c, it)) return "已打開 ${p.label}，請自己點那個人" }
        return "這支手機沒有安裝 ${p.label}"
    }

    private val SITES = mapOf(
        Platform.DC to Regex("(www\\.|ptb\\.|canary\\.)?(discord\\.com|discordapp\\.com|discord\\.gg)/.+", RegexOption.IGNORE_CASE),
        Platform.FB to Regex("([a-z]+\\.)?(facebook\\.com|fb\\.com|fb\\.me|m\\.me|messenger\\.com)/.+", RegexOption.IGNORE_CASE),
        Platform.THREADS to Regex("(www\\.)?threads\\.(com|net)/.+", RegexOption.IGNORE_CASE),
        Platform.WHATSAPP to Regex("((www\\.)?wa\\.me|(api|www|chat)\\.whatsapp\\.com)/.+", RegexOption.IGNORE_CASE),
    )
    /** 填的是那個平台自己的網址（有沒有寫 https:// 都可以） */
    private fun site(p: Platform, s: String): String? = s.trim().replace(Regex("^https?://", RegexOption.IGNORE_CASE), "").takeIf { SITES[p]?.matches(it) == true }?.let { "https://$it" }

    fun webLink(p: Platform, person: Person?): String? = person?.let { webLink(p, it.account(p)) }

    /** 可以直接打開他的網址；簡訊則是電話號碼。只知道名字、沒有網址時是 null。 */
    fun webLink(p: Platform, account: String): String? {
        val a = account.trim(); if (a.isEmpty()) return null
        return when (p) {
            Platform.SMS -> Tel.all(a).firstOrNull() ?: a
            Platform.WHATSAPP -> site(p, a) ?: Tel.world(a)?.let { "https://wa.me/$it" }
            Platform.DC -> site(p, a) ?: if (Regex("\\d{17,20}").matches(a)) "https://discord.com/users/$a" else null
            Platform.FB -> site(p, a) ?: if (Regex("@?[A-Za-z0-9.]{5,50}").matches(a)) "https://m.me/" + a.removePrefix("@") else null
            Platform.LINE -> if (a.startsWith("http")) a else "https://line.me/R/ti/p/~" + Uri.encode(Matcher.account(a))
            Platform.IG -> "https://www.instagram.com/" + Uri.encode(Matcher.account(a)) + "/"
            Platform.THREADS -> site(p, a) ?: ("https://www.threads.com/@" + Uri.encode(Matcher.account(a)))
        }
    }

    fun start(c: Context, i: Intent): Boolean = runCatching { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
}
