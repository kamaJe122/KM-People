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

    /** 全部對話裡找一句話 */
    @Query(
        "SELECT m.id, m.roomId, m.sender, m.text, m.at, m.out, m.kind, r.platform, r.isGroup, m.file, m.fileName FROM messages m JOIN rooms r ON r.id = m.roomId " +
            "WHERE m.text LIKE '%' || :q || '%' ESCAPE '\\' ORDER BY m.at DESC LIMIT 100"
    ) suspend fun search(q: String): List<MessageRow>

    @Transaction
    suspend fun clearAll() { deleteMessages(); deleteRooms(); deletePeople() }
}
