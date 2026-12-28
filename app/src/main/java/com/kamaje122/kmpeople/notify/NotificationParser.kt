package com.kamaje122.kmpeople.notify

import android.app.Notification
import android.graphics.Bitmap
import android.os.Bundle
import androidx.core.app.NotificationCompat
import com.kamaje122.kmpeople.core.Media
import com.kamaje122.kmpeople.data.Platform
import java.text.Normalizer

/**
 * 把各平台的通知整理成同一種格式。純函式，不碰資料庫。
 *
 * 優先讀「對話格式」（MessagingStyle）：裡面有發言者、時間、是不是群組，
 * 還會帶上你從通知欄回覆的內容。沒有的話才用標題和內文。
 */
object NotificationParser {
    private val NON_CHAT = setOf(
        Notification.CATEGORY_CALL, Notification.CATEGORY_PROGRESS, Notification.CATEGORY_SERVICE,
        Notification.CATEGORY_TRANSPORT, Notification.CATEGORY_SYSTEM,
    )
    /** 標題只有 App 名稱時，不是某個人傳來的 */
    private val APP_TITLES = setOf(
        "line", "line pay", "line錢包", "line wallet", "line bank", "line購物", "line today", "line voom", "line keep", "keep筆記",
        "facebook", "messenger", "messenger lite", "instagram", "threads", "discord", "脆",
        "whatsapp", "whatsapp business", "messages", "google messages", "訊息", "簡訊",
    )
    /** 整句就是通話狀態才算；「視訊通話可以嗎」「來電鈴響就下樓」是聊天 */
    private val CALL = Regex("[^\\p{L}\\p{N}]{0,3}(?:您|你)?(?:有 ?)?(?:\\d+ ?通)?(?:(?:正在(?:撥打)?|LINE ?|群組|語音|視訊|電話|未接)*(?:通話|來電)|撥打中|(?:\\d+ )?(?:incoming |missed |ongoing )?(?:LINE )?(?:group )?(?:voice |video |audio )?call)(?:\\s*(?:中|來電|已?結束|已?取消|未接聽?|無人接聽|無回應|邀請|ing|s|[(（]?\\d+ ?通?[)）]?|[:：]?\\s*\\d{1,2}(?::\\d{2}){1,2}))*[\\s.…]*", RegexOption.IGNORE_CASE)
    private val MISSED = Regex("未接|無人接聽|無回應|missed", RegexOption.IGNORE_CASE)
    const val MISSED_CALL = "📞 未接來電"
    /** 驗證碼等於臨時密碼，不要留在聊天紀錄裡。手機系統自己遮起來的也不用記。 */
    private val CODE = Regex("驗證碼|認證碼|確認碼|校驗碼|動態密碼|一次性密碼|簡訊密碼|\\bOTP\\b|(verification|security|confirmation|login|one-time) ?(code|password|passcode)", RegexOption.IGNORE_CASE)
    private val MASKED = Regex("sensitive notification content hidden|(敏感.{0,12}隱藏|隱藏.{0,12}敏感)", RegexOption.IGNORE_CASE)
    /** WhatsApp 會在名字後面加「（3 則訊息）」，每次數字不同 */
    private val COUNT_TAIL = Regex("\\s*[(（]\\d+\\s*(?:則|個|條)?\\s*(?:新|未讀|new|unread)?\\s*(?:訊息|messages?)[)）]\\s*$", RegexOption.IGNORE_CASE)
    /** 「3 則新訊息」「2 個聊天中的 5 則訊息」。一定要有「訊息、通知」這類字，「3個人要來」是內容 */
    private val COUNT_ONLY = Regex("\\d+\\+?\\s*(?:則|個|條)?\\s*(?:新的?|未讀的?|new|unread)?\\s*(?:訊息|通知|留言|對話|聊天室?|messages?|notifications?|chats?)(?:\\s*(?:中的|來自|from|，).{0,20})?", RegexOption.IGNORE_CASE)
    /** 長得像密碼的一串：482913、G-482913、AB12CD、482 913 */
    private val SECRET = Regex("(?<![A-Za-z0-9])(?=[A-Za-z]*\\d)[A-Za-z0-9]{4,10}(?![A-Za-z0-9])|\\d{2,3}[- ]\\d{2,3}")
    private val GROUP_WORD = Regex("群|團|組|班|家族|隊|社|會|聚|family|group|team", RegexOption.IGNORE_CASE)
    private val CHAT_CHANNEL = Regex("(message|direct|chat|dm|訊息|聊天)", RegexOption.IGNORE_CASE)
    private val HANDLE = Regex("^@?([A-Za-z0-9._]{2,30})(?=[\\s:：])")
    /** 「陳小明 回應了你的貼文」「陳小明和其他 5 人…」：動詞前面的就是名字 */
    private val ACTOR = Regex("^([^，。！？「」\\n]{2,30}?)\\s*(?=和其他|及其他|、|也|剛剛|剛|在(一則|你|他|她|自己|貼文|留言)|對(你|妳)|回應了|回覆了|留言|按|說|標註|提到|分享|邀請|接受|發佈|發布|新增|開始|傳送|想|的(貼文|限時)|liked|commented|mentioned|replied|reacted|tagged|started|shared|posted|sent|invited)")
    private val NOT_NAME = Regex("^(你|妳|您|我們|有人|有 ?\\d|\\d|your?\\b|new\\b|看看|別錯過)", RegexOption.IGNORE_CASE)

    fun parse(pkg: String, n: Notification, postTime: Long): Parsed {
        val platform = Platform.ofPackage(pkg) ?: return Parsed.Skip("不是要記錄的平台")
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return Parsed.Skip("多則通知的總標題")
        val missed = n.flags and Notification.FLAG_ONGOING_EVENT == 0 && listOf(Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT).any { k -> n.extras?.str(k)?.let(::isMissed) == true }
        if (n.category in NON_CHAT && !missed) return Parsed.Skip("通話或系統通知")
        if (n.flags and (Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE) != 0) return Parsed.Skip("進行中的通知")
        val x = n.extras ?: return Parsed.Skip("通知沒有內容")

        val title = x.str(Notification.EXTRA_TITLE)?.let { tidy(platform, it) }
        val pic = x.picture(); val text = x.str(Notification.EXTRA_BIG_TEXT) ?: x.str(Notification.EXTRA_TEXT) ?: if (pic != null) "［圖片］" else null
        val conversation = x.str(Notification.EXTRA_CONVERSATION_TITLE)?.let { tidy(platform, it) }
        val appTitle = title == null || fold(title) in APP_TITLES

        val style = runCatching { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) }.getOrNull()
        if (style != null && style.messages.isNotEmpty()) return styled(platform, n, style, title, postTime, pic)

        if (text == null) return Parsed.Skip("沒有文字內容")
        if (isMissed(text)) return if (appTitle) Parsed.Skip("未接來電，看不出是誰") else Parsed.Chat(platform, n.shortcutId?.takeIf { it.isNotBlank() } ?: title!!, title!!, false, listOf(Parsed.Line(title, MISSED_CALL, if (n.`when` in 1..postTime + 60_000) n.`when` else postTime, call = true)))
        if (isCall(text)) return Parsed.Skip("通話通知")
        if (isCode(platform, text)) return Parsed.Skip("驗證碼不記錄")
        if (COUNT_ONLY.matches(text)) return Parsed.Skip("只有則數，沒有內容")

        val chatLike = platform.chatOnly || n.category == Notification.CATEGORY_MESSAGE || CHAT_CHANNEL.containsMatchIn(n.channelId.orEmpty())
        val at = if (n.`when` in 1..postTime + 60_000) n.`when` else postTime
        if (chatLike && !appTitle) {
            val name = conversation ?: title!!
            val group = x.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false) || (conversation != null && conversation != title)
            val sender = if (group && conversation != null && title != null && title != conversation) title else name
            return Parsed.Chat(platform, n.shortcutId?.takeIf { it.isNotBlank() } ?: name, name, group, listOf(Parsed.Line(sender, text, at, picture = pic)))
        }
        if (platform.chatOnly) return Parsed.Skip("${platform.label} 的系統通知")
        // 回覆貼文、按讚、提到你：名字可能在標題，也可能在內文開頭
        val who = if (!appTitle) title!! else (ACTOR.find(text) ?: HANDLE.find(text))?.groupValues?.get(1)?.trim()?.takeIf { it.length >= 2 && !NOT_NAME.containsMatchIn(it) } ?: return Parsed.Skip("看不出是誰")
        return Parsed.Chat(platform, "act:" + fold(who), who, false, listOf(Parsed.Line(who, text, at, picture = pic)), activity = true)
    }

    private fun styled(p: Platform, n: Notification, s: NotificationCompat.MessagingStyle, title: String?, postTime: Long, pic: Bitmap?): Parsed {
        val me = s.user
        fun isMe(m: NotificationCompat.MessagingStyle.Message): Boolean {
            val who = m.person ?: return true
            if (who.key != null && me.key != null) return who.key == me.key
            return who.name.isNullOrBlank() || (me.name?.isNotBlank() == true && who.name.toString() == me.name.toString())
        }
        val lines = s.messages.mapNotNull { m ->
            val body = m.text?.toString()?.trim().orEmpty().ifEmpty { if (m.dataUri != null) "［圖片］" else "" }
            val missed = isMissed(body); if (body.isEmpty() || isCall(body) && !missed || isCode(p, body)) return@mapNotNull null
            val at = if (m.timestamp in 1..postTime + 60_000) m.timestamp else postTime
            Parsed.Line(m.person?.name?.toString()?.trim().orEmpty(), if (missed) MISSED_CALL else body, at, isMe(m), m.dataUri, m.dataMimeType, call = missed)
        }.toMutableList()
        // 圖有時放在整則通知上，而不是那一句話上
        lines.lastOrNull()?.let { if (pic != null && it.uri == null && Media.kindOf(it.text) == "照片") lines[lines.lastIndex] = it.copy(picture = pic) }
        if (lines.isEmpty()) return Parsed.Skip(if (s.messages.any { isCode(p, it.text?.toString().orEmpty()) }) "驗證碼不記錄" else "通話通知")
        val other = s.messages.lastOrNull { !isMe(it) }?.person
        val conv = s.conversationTitle?.toString()?.let { tidy(p, it) }?.takeIf { it.isNotEmpty() }
        val who = other?.name?.toString()?.let { tidy(p, it) }?.takeIf { it.isNotEmpty() }
        // 有些 App 不標「這是群組」。標題和發言者不一樣就當群組，免得把群組的話算到一個人頭上
        val group = s.isGroupConversation || n.extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false) || (conv != null && who != null && (!fold(conv).contains(fold(who)) || groupLike(conv, who)))
        val name = (if (group) conv ?: title else who ?: conv ?: title) ?: return Parsed.Skip("看不出是誰")
        if (fold(name) in APP_TITLES) return Parsed.Skip("看不出是誰")
        val raw = n.shortcutId?.takeIf { it.isNotBlank() } ?: (if (!group) other?.key ?: other?.uri else null)?.takeIf { it.isNotBlank() } ?: name
        return Parsed.Chat(p, raw, name, group, lines, styled = true)
    }

    private fun isCode(p: Platform, t: String) = (p == Platform.SMS && CODE.containsMatchIn(t) && SECRET.containsMatchIn(fold(t))) || MASKED.containsMatchIn(t)
    private fun tidy(p: Platform, s: String): String = if (p == Platform.WHATSAPP) s.trim().replace(COUNT_TAIL, "").removePrefix("~").trim() else s.trim()
    private fun isMissed(t: String) = isCall(t) && MISSED.containsMatchIn(t)
    private fun isCall(t: String) = t.length <= 24 && CALL.matches(t)
    /** 標題是「王小明家長群」、說話的是「王小明」：名字以外還有「群、團、班」這類字，就是群組。括號裡的不算。 */
    private fun groupLike(title: String, who: String) = fold(title).replace(Regex("[(（].*?[)）]"), "").let { t -> fold(who) in t && GROUP_WORD.containsMatchIn(t.replaceFirst(fold(who), "")) }

    /** 「大圖片」通知裡的那張圖 */
    @Suppress("DEPRECATION")
    private fun Bundle.picture(): Bitmap? = runCatching { getParcelable(Notification.EXTRA_PICTURE) as? Bitmap }.getOrNull()

    private fun Bundle.str(k: String): String? = getCharSequence(k)?.toString()?.trim()?.takeIf { it.isNotEmpty() }

    /** 全形轉半形、大寫轉小寫 */
    fun fold(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFKC).lowercase().trim()
}
