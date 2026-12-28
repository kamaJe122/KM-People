package com.kamaje122.kmpeople.core

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import com.kamaje122.kmpeople.KmApp
import com.kamaje122.kmpeople.data.Platform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.IOException

sealed interface PackState {
    data object Idle : PackState
    data object Reading : PackState
    data class Failed(val why: String) : PackState
    /** 不是下載檔，可能是 LINE 的聊天記錄 */
    data class Other(val uri: Uri) : PackState
    data class Ready(val threads: List<PackThread>, val me: Map<Platform?, String>) : PackState
    data class Saving(val done: Int, val total: Int, val name: String, val sum: Packed) : PackState
    data class Done(val sum: Packed, val why: String = "") : PackState
}

/** 放進來的結果。[filled]：原本只有「[照片]」、補上圖的。[lost]：下載檔裡沒附、或壞掉的。[old]：超過保留期限的。 */
data class Packed(val chats: Int = 0, val added: Int = 0, val filled: Int = 0, val files: Int = 0, val lost: Int = 0, val old: Int = 0) {
    operator fun plus(o: Packed) = Packed(chats + o.chats, added + o.added, filled + o.filled, files + o.files, lost + o.lost, old + o.old)
}

/** 把平台的下載檔放進聊天室：先看有哪些對話，選了才開始搬。 */
class Packs(private val app: KmApp) {
    private val _state = MutableStateFlow<PackState>(PackState.Idle); val state: StateFlow<PackState> = _state
    private val open = ArrayList<Closeable>(); private val dir get() = File(app.cacheDir, "pack")
    @Volatile private var stop = false

    fun reset() { if (_state.value !is PackState.Reading && _state.value !is PackState.Saving) { close(); _state.value = PackState.Idle } }
    fun cancel() { stop = true }
    fun wipe() { stop = true; close() }
    @Synchronized private fun close() { open.forEach { runCatching { it.close() } }; open.clear(); dir.deleteRecursively() }

    suspend fun read(uris: List<Uri>) {
        if (_state.value is PackState.Reading || _state.value is PackState.Saving) return
        _state.value = PackState.Reading; close()
        _state.value = try {
            val names = uris.map(::name); val files = uris.flatMapIndexed { i, u -> files(u, names[i], i) }
            val l = Pack.threads(files, names)
            if (l.isEmpty()) { close(); if (uris.size == 1) PackState.Other(uris[0]) else throw Pack.Bad("裡面找不到聊天記錄。下載時要勾「訊息」，格式選 JSON") }
            else {
                val me = Pack.guessMe(l); val known = app.recorder.known(l.filter { it.platform != null }.map { it.platform!! to it.title(me[it.platform].orEmpty()) })
                PackState.Ready(l.map { it.copy(known = !it.group && it.platform != null && (it.platform to it.title(me[it.platform].orEmpty())) in known) }, me)
            }
        } catch (e: Pack.Bad) { close(); PackState.Failed(e.message!!) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { close(); PackState.Failed("這個檔案打不開（${e.javaClass.simpleName}）。可能還沒下載完，請再下載一次") } catch (_: OutOfMemoryError) { close(); PackState.Failed("檔案太大，手機記憶體不夠") }
    }

    /** 看不出是 FB 還是 IG 時，由使用者選 */
    suspend fun platform(p: Platform) {
        val s = _state.value as? PackState.Ready ?: return; val l = s.threads.map { if (it.platform == null) it.copy(platform = p) else it }; val me = Pack.guessMe(l)
        val known = app.recorder.known(l.map { it.platform!! to it.title(me[it.platform].orEmpty()) })
        _state.value = PackState.Ready(l.map { it.copy(known = !it.group && (it.platform!! to it.title(me[it.platform].orEmpty())) in known) }, me)
    }

    /** @param me 每個平台我的名字 @param pick 選了哪幾段 */
    suspend fun save(me: Map<Platform?, String>, pick: Set<String>) {
        val s = _state.value as? PackState.Ready ?: return; val l = s.threads.filter { it.id in pick && it.platform != null }; if (l.isEmpty()) return
        stop = false; var sum = Packed(); var why = ""; _state.value = PackState.Saving(0, l.size, "", sum)
        // 同名的不只一段：名字分不出是誰，各開一間
        val twins = s.threads.groupingBy { it.platform to it.title(me[it.platform].orEmpty()) }.eachCount()
        try {
            for ((i, t) in l.withIndex()) {
                if (stop) { why = "你按了停止"; break }
                val mine = me[t.platform].orEmpty(); val name = t.title(mine); val base = sum; _state.value = PackState.Saving(i, l.size, name, sum)
                sum = base + app.recorder.importPack(t, name, mine, twins[t.platform to name] == 1, { stop }) { _state.value = PackState.Saving(i, l.size, name, base + it) }
            }
            if (stop) why = "你按了停止"
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Full) { why = "手機空間不夠了" } catch (e: Exception) { why = "搬到一半出錯（${e.javaClass.simpleName}）" }
        finally { close() }
        _state.value = PackState.Done((_state.value as? PackState.Saving)?.sum?.takeIf { why.isNotEmpty() && it.added + it.filled > sum.added + sum.filled } ?: sum, why)
    }

    private fun name(u: Uri) = runCatching { app.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull() ?: u.lastPathSegment.orEmpty()

    private fun files(u: Uri, name: String, n: Int): List<PackFile> {
        if (u.scheme != ContentResolver.SCHEME_CONTENT || u.authority.orEmpty().startsWith(app.packageName)) throw Pack.Bad("這個檔案打不開")
        // 能直接翻的就不用抄一份；雲端硬碟給的有時候只能從頭讀到尾，才先抄進來
        val direct = runCatching { app.contentResolver.openFileDescriptor(u, "r")?.let { fd -> val ch = FileInputStream(fd.fileDescriptor).channel; if (runCatching { fd.statSize > 0 && ch.position(1).position() == 1L }.getOrDefault(false)) { synchronized(this) { open += fd }; ch } else { fd.close(); null } } }.getOrNull()
        val ch = direct ?: File(dir.apply { mkdirs() }, "$n.zip").let { f ->
            (app.contentResolver.openInputStream(u) ?: throw Pack.Bad("這個檔案打不開")).use { i -> f.outputStream().use { o -> val b = ByteArray(262_144); var k = 0; while (true) { val r = i.read(b); if (r < 0) break; if (k++ % 64 == 0 && f.usableSpace < FREE) throw Pack.Bad("手機空間不夠，打不開這個檔案"); o.write(b, 0, r) } } }
            FileInputStream(f).channel
        }
        synchronized(this) { open += ch }
        val zip = try { ZipIndex(ch) } catch (e: IOException) { throw Pack.Bad("「$name」不是完整的壓縮檔。可能還沒下載完，請再下載一次") }
        return zip.entries.map { e -> PackFile(e.name, e.size, n) { zip.open(e) } }
    }

    class Full : Exception()
    companion object { const val FREE = 300L * 1024 * 1024 }
}
