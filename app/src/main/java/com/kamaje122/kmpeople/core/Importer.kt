package com.kamaje122.kmpeople.core

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.kamaje122.kmpeople.KmApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File

sealed interface ImportState {
    data object Idle : ImportState
    data object Reading : ImportState
    data class Failed(val why: String) : ImportState
    data class Ready(val file: File, val chat: LineChat) : ImportState
    data class Saving(val chat: LineChat) : ImportState
    data class Done(val file: File, val name: String, val result: Recorder.Imported) : ImportState
}

/** 收 LINE 匯出檔：先抄一份到 App 自己的暫存區，讀完給使用者看，按了才放進聊天室。 */
class Importer(private val app: KmApp) {
    private val _state = MutableStateFlow<ImportState>(ImportState.Idle)
    val state: StateFlow<ImportState> = _state
    private val dir get() = File(app.cacheDir, "import")

    fun reset() { _state.value = ImportState.Idle }

    fun read(uri: Uri) {
        if (_state.value is ImportState.Reading || _state.value is ImportState.Saving) return
        _state.value = ImportState.Reading
        _state.value = try {
            // 別的 App 可以傳網址進來，不能讓它指到本 App 自己的檔案
            if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority.orEmpty().startsWith(app.packageName)) throw LineExport.NotLine("這個檔案打不開")
            clean()
            val name = app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }.orEmpty()
            val bytes = app.contentResolver.openInputStream(uri)?.use(LineExport::limited) ?: throw LineExport.NotLine("這個檔案打不開")
            val chat = LineExport.read(bytes, name)
            val f = File(dir.apply { mkdirs() }, name.replace(Regex("[/\\\\:*?\"<>|\\p{Cntrl}]"), "_").trimStart('.').takeLast(80).ifEmpty { "LINE聊天記錄.txt" })
            f.writeBytes(bytes); ImportState.Ready(f, chat)
        } catch (e: LineExport.NotLine) { ImportState.Failed(e.message!!) } catch (e: Exception) { ImportState.Failed("這個檔案打不開（${e.javaClass.simpleName}）") } catch (_: OutOfMemoryError) { ImportState.Failed("檔案太大，手機記憶體不夠") }
    }

    suspend fun save(me: String) {
        val s = _state.value as? ImportState.Ready ?: return
        _state.value = ImportState.Saving(s.chat)
        _state.value = try {
            if (me.isNotEmpty()) app.settings.update { it.copy(lineName = me) }
            val r = app.recorder.importLine(s.chat, me)
            // 對話已經放好了，存到雲端失敗也不能算匯入失敗
            if (app.settings.current.cloud) runCatching { app.cloud.add(s.file) }.onSuccess { app.scope.launch { app.cloud.run() } }.onFailure { app.settings.update { it.copy(cloudWhy = "手機空間不夠，這個 LINE 檔沒有存到雲端") } }
            ImportState.Done(s.file, s.chat.name, r)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { ImportState.Failed("匯入到一半出錯（${e.javaClass.simpleName}）。再匯入一次就好，不會重複") }
    }

    /** 雲端硬碟可能晚一點才上傳，所以暫存檔留一天 */
    fun clean(now: Long = System.currentTimeMillis()) { dir.listFiles()?.forEach { if (now - it.lastModified() > 86_400_000L) it.delete() } }
    fun wipe() { dir.deleteRecursively(); reset() }

    companion object {
        private const val DRIVE = "com.google.android.apps.docs"
        fun hasDrive(c: Context) = runCatching { c.packageManager.getPackageInfo(DRIVE, 0) }.isSuccess
        /** 打開雲端硬碟的「儲存」畫面，資料夾和帳號在那裡選；要按了儲存才會上傳。 */
        fun toDrive(c: Context, f: File): Boolean {
            val uri = runCatching { FileProvider.getUriForFile(c, "${c.packageName}.fileprovider", f) }.getOrNull() ?: return false
            val i = Intent(Intent.ACTION_SEND).setType(if (f.name.endsWith(".zip", true)) "application/zip" else "text/plain").putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_TITLE, f.name).putExtra(Intent.EXTRA_SUBJECT, f.name).setPackage(DRIVE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            i.clipData = android.content.ClipData.newRawUri(f.name, uri)
            return ReplyHub.start(c, i)
        }
    }
}
