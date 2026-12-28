package com.kamaje122.kmpeople.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface KmDao {
    // ── 人 ──
    @Query("SELECT * FROM people") fun peopleFlow(): Flow<List<Person>>
    @Query("SELECT * FROM people") suspend fun people(): List<Person>
    @Query("SELECT * FROM people WHERE id = :id") suspend fun person(id: String): Person?
    @Upsert suspend fun upsertPeople(list: List<Person>)
    @Query("DELETE FROM people") suspend fun deletePeople()

    // ── 聊天室 ──
    @Query("SELECT * FROM rooms ORDER BY lastAt DESC") fun roomsFlow(): Flow<List<ChatRoom>>
    @Query("SELECT * FROM rooms") suspend fun rooms(): List<ChatRoom>
    @Query("SELECT * FROM rooms WHERE id = :id") suspend fun room(id: String): ChatRoom?
    @Upsert suspend fun upsertRoom(r: ChatRoom)
    @Query("DELETE FROM rooms WHERE id = :id") suspend fun deleteRoom(id: String)
    @Query("DELETE FROM rooms") suspend fun deleteRooms()

    // ── 訊息 ──
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(m: Message): Long
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertAll(m: List<Message>): List<Long>
    @Query("SELECT * FROM messages WHERE roomId = :room") suspend fun messagesOf(room: String): List<Message>
    @Query("SELECT * FROM messages WHERE roomId = :room ORDER BY at DESC, id DESC LIMIT :n") suspend fun recent(room: String, n: Int): List<Message>
    @Query("SELECT * FROM messages WHERE roomId = :room AND at BETWEEN :from AND :to") suspend fun between(room: String, from: Long, to: Long): List<Message>
    @Query("SELECT * FROM messages WHERE id = :id") suspend fun message(id: Long): Message?
    /** 通知記的那一則，換成更準的寄件人、時間和識別碼 */
    @Query("UPDATE OR IGNORE messages SET uniq = :uniq, at = :at, sender = :sender WHERE id = :id") suspend fun claim(id: Long, uniq: String, at: Long, sender: String)
    @Query("UPDATE messages SET file = :file, fileName = :name WHERE id = :id") suspend fun setFile(id: Long, file: String, name: String)
    @Query("SELECT DISTINCT file FROM messages WHERE file != ''") suspend fun files(): List<String>
    @Query("SELECT DISTINCT file FROM messages WHERE file != '' AND roomId = :room") suspend fun filesOf(room: String): List<String>
    @Query("SELECT COUNT(*) FROM messages WHERE file = :file") suspend fun uses(file: String): Int
    @Query("UPDATE messages SET file = '', fileName = ''") suspend fun clearFiles()
    @Query("SELECT * FROM messages WHERE out = 0 AND uniq LIKE 'bp|%' AND at BETWEEN :from AND :to") suspend fun fromBeeper(from: Long, to: Long): List<Message>
    @Query("SELECT * FROM messages") suspend fun messages(): List<Message>
    @Query("DELETE FROM messages WHERE id = :id") suspend fun deleteMessage(id: Long)
    @Query("DELETE FROM messages WHERE roomId = :room") suspend fun deleteMessagesOf(room: String)
    @Query("DELETE FROM messages WHERE at < :before") suspend fun deleteBefore(before: Long): Int
    @Query("DELETE FROM messages") suspend fun deleteMessages()
    @Query("SELECT COUNT(*) FROM messages") fun countFlow(): Flow<Int>

    @Query(
        "SELECT m.id, m.roomId, m.sender, m.text, m.at, m.out, m.kind, r.platform, r.isGroup, m.file, m.fileName FROM messages m JOIN rooms r ON r.id = m.roomId " +
            "WHERE r.personId = :person ORDER BY m.at DESC, m.id DESC LIMIT :n"
    ) fun ofPerson(person: String, n: Int): Flow<List<MessageRow>>

    @Query(
        "SELECT m.id, m.roomId, m.sender, m.text, m.at, m.out, m.kind, r.platform, r.isGroup, m.file, m.fileName FROM messages m JOIN rooms r ON r.id = m.roomId " +
            "WHERE m.roomId = :room ORDER BY m.at DESC, m.id DESC LIMIT :n"
    ) fun ofRoom(room: String, n: Int): Flow<List<MessageRow>>

    /** 群組裡只看某一位 */
    @Query("SELECT m.id, m.roomId, m.sender, m.text, m.at, m.out, m.kind, r.platform, r.isGroup, m.file, m.fileName FROM messages m JOIN rooms r ON r.id = m.roomId " +
        "WHERE m.roomId = :room AND m.sender = :sender AND m.out = 0 ORDER BY m.at DESC, m.id DESC LIMIT :n") fun ofSender(room: String, sender: String, n: Int): Flow<List<MessageRow>>

    /** 全部對話裡找一句話。每個條件空著就是不限；[who] 是誰說的（發言者、聊天室或通訊錄的名字）。 */
    @Query(
        "SELECT m.id, m.roomId, m.sender, m.text, m.at, m.out, m.kind, r.platform, r.isGroup, m.file, m.fileName FROM messages m JOIN rooms r ON r.id = m.roomId " +
            "WHERE (:q = '' OR m.text LIKE '%' || :q || '%' ESCAPE '\\') AND (:platform = '' OR r.platform = :platform) AND m.at >= :from AND m.at < :to " +
            "AND (:who = '' OR m.out = 0 AND (m.sender LIKE '%' || :who || '%' ESCAPE '\\' OR r.isGroup = 0 AND (r.name LIKE '%' || :who || '%' ESCAPE '\\' OR r.personId IN (SELECT id FROM people WHERE name LIKE '%' || :who || '%' ESCAPE '\\' OR nick LIKE '%' || :who || '%' ESCAPE '\\')))) " +
            "ORDER BY m.at DESC LIMIT 100"
    ) suspend fun search(q: String, platform: String = "", who: String = "", from: Long = 0, to: Long = Long.MAX_VALUE): List<MessageRow>

    /** 全部聊天室的檔案，用檔名找 */
    @Query("SELECT m.id, m.roomId, m.sender, m.text, m.at, m.out, m.kind, r.platform, r.isGroup, m.file, m.fileName FROM messages m JOIN rooms r ON r.id = m.roomId " +
        "WHERE m.file != '' AND m.fileName LIKE '%' || :q || '%' ESCAPE '\\' ORDER BY m.at DESC LIMIT 50") suspend fun searchFiles(q: String): List<MessageRow>

    // [key] 是人或聊天室的代號
    @Query("SELECT m.id, m.roomId, m.sender, m.text, m.at, m.out, m.kind, r.platform, r.isGroup, m.file, m.fileName FROM messages m JOIN rooms r ON r.id = m.roomId " +
        "WHERE (r.personId = :key OR r.id = :key) AND (m.file != '' OR m.text LIKE '%http%') ORDER BY m.at DESC") fun filesAndLinks(key: String): Flow<List<MessageRow>>
    /** 這一則（含）之後有幾則：要載入多少才看得到它 */
    @Query("SELECT COUNT(*) FROM messages m JOIN rooms r ON r.id = m.roomId WHERE (r.personId = :key OR r.id = :key) AND m.at >= (SELECT at FROM messages WHERE id = :id)") suspend fun since(key: String, id: Long): Int
    /** 哪幾天聊過（yyyy-MM-dd），新的在前 */
    @Query("SELECT DISTINCT date(m.at / 1000, 'unixepoch', 'localtime') AS d FROM messages m JOIN rooms r ON r.id = m.roomId WHERE (r.personId = :key OR r.id = :key) AND m.kind = 0 ORDER BY d DESC") fun days(key: String): Flow<List<String>>

    @Transaction
    suspend fun clearAll() { deleteMessages(); deleteRooms(); deletePeople() }
}
