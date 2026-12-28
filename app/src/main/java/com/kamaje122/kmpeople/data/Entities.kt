package com.kamaje122.kmpeople.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Ignore
import androidx.room.Index
import androidx.room.PrimaryKey
import com.kamaje122.kmpeople.notion.NotionParser

/** 通訊錄裡的一個人，資料來自 Notion。 */
@Entity(tableName = "people")
data class Person(
    /** Notion 頁面代號（去掉連字號） */
    @PrimaryKey val id: String,
    val name: String,
    val realName: String = "",
    val nick: String = "",
    val phone: String = "",
    val email: String = "",
    val line: String = "",
    val instagram: String = "",
    val address: String = "",
    /** yyyy-MM-dd */
    val birthday: String = "",
    val job: String = "",
    /** 認識關係，用 [SEP] 隔開 */
    val tags: String = "",
    /** 其他欄位（JSON），照 Notion 原樣 */
    val fields: String = "[]",
    /** 身分證字號、收入這類欄位：只存加密後的內容 */
    val secrets: String = "",
    val url: String = "",
    val icon: String = "",
    /** 頁面內文，打開個人資料時才讀 */
    val notes: String = "",
    val notesFor: String = "",
    val editedAt: String = "",
    /** 「重要節日」這類附屬在某人底下的項目：不出現在通訊錄，改列在那個人的資料裡 */
    val child: Boolean = false,
    val parent: String = "",
    /** Notion 裡已經刪除；對話仍保留 */
    val gone: Boolean = false,
    val pinned: Boolean = false,
) {
    val tagList: List<String> get() = tags.split(SEP).filter { it.isNotEmpty() }

    /** 他在 [p] 的第一個帳號；沒填就是空字串。 */
    fun account(p: Platform): String = accounts(p).firstOrNull().orEmpty()

    /** 他在 [p] 的全部帳號、網址或電話，照 Notion 上填的。脆沒填就用 IG 的，WhatsApp 沒填就用電話。 */
    fun accounts(p: Platform): List<String> = own(p).ifEmpty { when (p) { Platform.THREADS -> own(Platform.IG); Platform.WHATSAPP -> own(Platform.SMS); else -> emptyList() } }

    /** 真的填在 [p] 那幾格的，不含借用別格的 */
    fun own(p: Platform): List<String> = cache.getOrPut(p) { read(p) }
    /** 認人時每個人都要看一遍，欄位只拆一次 */
    @delegate:Ignore private val cache by lazy { java.util.concurrent.ConcurrentHashMap<Platform, List<String>>() }
    @delegate:Ignore private val extra by lazy { if (fields == "[]") emptyList() else NotionParser.fromJson(fields) }

    private fun read(p: Platform): List<String> {
        val first = when (p) { Platform.LINE -> line; Platform.IG -> instagram; Platform.SMS -> phone; else -> "" }
        val more = extra.filter { if (p == Platform.SMS) NotionParser.isPhone(it.name, it.type) else NotionParser.platformOf(it) == p }.sortedBy { NotionParser.slot(it.name) }.map { it.value }
        return (listOf(first) + more).flatMap(::split).distinct()
    }

    companion object {
        const val SEP = "\u001F"
        private val BETWEEN = Regex("[、，；;\\n]|, |\\s+(?=https?://)")
        /** 一格裡填了好幾個帳號時拆開 */
        fun split(cell: String): List<String> = cell.split(BETWEEN).map { it.trim() }.filter { it.isNotEmpty() }
    }
}

/** 某個平台上的一個聊天室。[personId] 指到通訊錄的人；null 代表還不知道是誰。 */
@Entity(tableName = "rooms", indices = [Index("personId")])
data class ChatRoom(
    @PrimaryKey val id: String,
    val platform: String,
    val name: String,
    val isGroup: Boolean = false,
    val personId: String? = null,
    /** 由 App 依名字自動配對，還沒經過確認 */
    val autoLinked: Boolean = false,
    /** 使用者說過「不是他」或「不用配對」，不要再自動配 */
    val noAuto: Boolean = false,
    val firstAt: Long = 0,
    val lastAt: Long = 0,
    val lastText: String = "",
    val lastOut: Boolean = false,
    val unread: Int = 0,
    val pinned: Boolean = false,
    /** 一開始只有名字，後來才拿到平台代號時，把代號記在這裡 */
    val alias: String = "",
)

@Entity(tableName = "messages", indices = [Index("uniq", unique = true), Index("roomId", "at")])
data class Message(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val roomId: String,
    val sender: String,
    val text: String,
    val at: Long,
    val out: Boolean = false,
    val kind: Int = KIND_CHAT,
    val uniq: String,
    /** 照片或檔案：存在手機裡的檔名，以及給人看的檔名。空的表示沒有 */
    @ColumnInfo(defaultValue = "") val file: String = "",
    @ColumnInfo(defaultValue = "") val fileName: String = "",
) {
    companion object {
        const val KIND_CHAT = 0
        /** 回覆貼文、按讚這類不是聊天的互動 */
        const val KIND_ACTIVITY = 1
        /** 未接來電 */
        const val KIND_CALL = 2
    }
}

/** 聊天室畫面用：訊息＋它來自哪個平台。 */
data class MessageRow(
    val id: Long, val roomId: String, val sender: String, val text: String, val at: Long, val out: Boolean, val kind: Int,
    val platform: String, val isGroup: Boolean, val file: String, val fileName: String,
)
