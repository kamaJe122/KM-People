package com.kamaje122.kmpeople.core

import android.content.ClipData
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.OpenableColumns
import android.util.LruCache
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.kamaje122.kmpeople.KmApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** [file]：存在手機裡的檔名（內容的雜湊＋副檔名，一樣的檔案只存一份）。[label]：給人看的檔名，照片可以是空的。 */
data class Stored(val file: String, val label: String, val size: Long)

/** 別的 App 分享進來、還沒決定放進誰聊天室的檔案 */
data class Inbox(val reading: Boolean = false, val files: List<Stored> = emptyList(), val failed: Int = 0)

/** 聊天室裡的照片和檔案。放在 App 自己的資料夾，其他 App 看不到。 */
class Media(private val app: KmApp) {
    private val dir get() = File(app.filesDir, "media").apply { mkdirs() }
    private val cache = object : LruCache<String, Bitmap>(32 * 1024) { override fun sizeOf(k: String, b: Bitmap) = b.byteCount / 1024 }
    private val _inbox = MutableStateFlow(Inbox()); val inbox: StateFlow<Inbox> = _inbox

    fun file(name: String) = File(dir, name)
    fun size(): Long = dir.listFiles()?.sumOf { it.length() } ?: 0

    /** 別的 App 給的網址，抄一份進來；拿不到就是 null。 */
    fun take(uri: Uri, mime: String? = null): Stored? = runCatching {
        // 不能讓別的 App 傳來的網址指到本 App 自己的檔案
        if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority.orEmpty().startsWith(app.packageName)) return null
        val type = mime?.takeIf { '*' !in it } ?: app.contentResolver.getType(uri).orEmpty()
        val name = runCatching { app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull().orEmpty()
        app.contentResolver.openInputStream(uri)?.use { put(it, type, name) }
    }.getOrNull()

    fun take(b: Bitmap): Stored? = runCatching { java.io.ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray().inputStream().use { put(it, "image/jpeg", "") } }.getOrNull()

    /** 下載檔裡的檔案 */
    fun take(i: InputStream, label: String): Stored? = put(i, "", label)
    val free: Long get() = dir.usableSpace

    private fun put(i: InputStream, mime: String, label: String): Stored? {
        val tmp = File.createTempFile("incoming", ".tmp", dir)
        try {
            val md = MessageDigest.getInstance("SHA-256"); var n = 0L; val buf = ByteArray(64 * 1024)
            tmp.outputStream().use { o -> while (true) { val r = i.read(buf); if (r < 0) break; n += r; if (n > MAX) return null; md.update(buf, 0, r); o.write(buf, 0, r) } }
            if (n == 0L) return null
            val name = md.digest().take(16).joinToString("") { "%02x".format(it) } + "." + ext(if (mime.isEmpty() || mime == "application/octet-stream") sniff(tmp) ?: mime else mime, label); val f = file(name)
            if (f.exists()) f.setLastModified(System.currentTimeMillis()) else if (!tmp.renameTo(f)) return null
            return Stored(name, label.replace(Regex("[/\\\\\\p{Cntrl}]"), "_").takeLast(120), n)
        } finally { tmp.delete() }
    }

    /** 對方沒說是什麼檔案時，看內容是不是照片 */
    private fun sniff(f: File): String? = BitmapFactory.Options().apply { inJustDecodeBounds = true; BitmapFactory.decodeFile(f.path, this) }.outMimeType

    fun receive(uris: List<Uri>) { _inbox.value = Inbox(true); val ok = uris.take(100).mapNotNull { take(it) }; _inbox.value = Inbox(false, ok, uris.size - ok.size) }
    fun emptyInbox() { _inbox.value = Inbox() }

    fun delete(name: String) { if (name.isNotEmpty()) { file(name).delete(); cache.snapshot().keys.filter { it.startsWith(name) }.forEach(cache::remove) } }
    fun clear() { dir.listFiles()?.forEach { it.delete() }; cache.evictAll(); emptyInbox() }
    /** 沒有訊息用到的檔案。剛進來的先留著，可能正要放進聊天室。 */
    fun sweep(used: Set<String>, now: Long = System.currentTimeMillis()) { dir.listFiles()?.forEach { if (it.name !in used && now - it.lastModified() > KEEP) it.delete() } }

    fun cached(name: String, px: Int): Bitmap? = cache.get("$name|$px")
    /** 縮到長邊大約 [px]，手機拍的照片會轉正。要在背景執行。 */
    fun picture(name: String, px: Int): Bitmap? = cached(name, px) ?: runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file(name))) { d, info, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; d.setTargetSampleSize(sample(info.size.width, info.size.height, px)) }
    }.getOrNull()?.also { cache.put("$name|$px", it) }

    private fun sample(w: Int, h: Int, px: Int): Int { var s = 1; while (maxOf(w, h) / (s * 2) >= px) s *= 2; return s }

    private fun uri(c: Context, name: String, label: String): Uri = FileProvider.getUriForFile(c, "${c.packageName}.fileprovider", file(name), label.ifEmpty { "KM人脈-${name.take(8)}.${name.substringAfterLast('.')}" })
    fun open(c: Context, name: String, label: String): Boolean = runCatching { uri(c, name, label) }.getOrNull()?.let { ReplyHub.start(c, Intent(Intent.ACTION_VIEW).setDataAndType(it, mime(name)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) } == true
    fun share(c: Context, name: String, label: String): Boolean = runCatching { uri(c, name, label) }.getOrNull()?.let { u ->
        ReplyHub.start(c, Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime(name)).putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri("", u) }, "分享"))
    } == true

    companion object {
        private const val MAX = 300L * 1024 * 1024
        private const val KEEP = 3_600_000L
        private val PICS = setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "bmp")
        private val FILMS = setOf("mp4", "mov", "3gp", "webm", "mkv", "avi", "m4v"); private val SOUNDS = setOf("m4a", "aac", "mp3", "ogg", "oga", "opus", "wav", "amr", "flac")

        private fun ext(mime: String, label: String): String = (label.substringAfterLast('.', "").lowercase().takeIf { it.matches(Regex("[a-z0-9]{1,6}")) }
            ?: when (mime) { "image/jpeg" -> "jpg"; "image/png" -> "png"; "image/webp" -> "webp"; "image/gif" -> "gif"; else -> MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) }
            ?: when { mime.startsWith("image/") -> "jpg"; mime.startsWith("video/") -> "mp4"; mime.startsWith("audio/") -> "m4a"; else -> "bin" })
        private fun end(name: String) = name.substringAfterLast('.')
        fun isPicture(name: String) = end(name) in PICS
        fun mime(name: String): String = MimeTypeMap.getSingleton().getMimeTypeFromExtension(end(name)) ?: when (end(name)) { in PICS -> "image/*"; in FILMS -> "video/*"; in SOUNDS -> "audio/*"; else -> "application/octet-stream" }
        fun icon(name: String) = when (end(name)) { in PICS -> "🖼"; in FILMS -> "🎬"; in SOUNDS -> "🎤"; "pdf" -> "📕"; else -> "📄" }
        /** 聊天列表和搜尋用的文字 */
        fun text(s: Stored): String = when (end(s.file)) { in PICS -> "[照片]"; in FILMS -> "[影片]"; in SOUNDS -> "[語音訊息]"; else -> "[檔案]" + if (s.label.isEmpty()) "" else " ${s.label}" }
        fun size(n: Long) = if (n >= 1_073_741_824) "%.1f GB".format(n / 1_073_741_824.0) else if (n >= 1_048_576) "%.1f MB".format(n / 1_048_576.0) else "${maxOf(1, n / 1024)} KB"

        val TAGS = mapOf("[照片]" to "照片", "［圖片］" to "照片", "[貼圖]" to "貼圖", "[影片]" to "影片", "[語音訊息]" to "語音", "[檔案]" to "檔案")
        private val WORDS = listOf("照片" to "照片|相片|圖片|photo|picture|image", "貼圖" to "貼圖|sticker", "影片" to "影片|video", "語音" to "語音|voice|audio", "檔案" to "檔案|文件|file|document")
            .map { (k, w) -> k to Regex("(傳送|傳了|傳來|發送|sent).{0,10}($w)|^\\W{0,4}($w)$", RegexOption.IGNORE_CASE) }
        /** 這則文字其實是在說「有一張照片／一個檔案」；一般聊天提到照片不算。 */
        fun kindOf(text: String): String? = TAGS.entries.firstOrNull { text.startsWith(it.key) }?.value ?: if (text.length > 60) null else WORDS.firstOrNull { it.second.containsMatchIn(text) }?.first
        /** 圖已經顯示了，就只留照片的說明文字 */
        fun caption(text: String): String { val t = TAGS.keys.firstOrNull { text.startsWith(it) }; return if (t != null) text.removePrefix(t).trim() else if (kindOf(text) != null) "" else text }
    }
}
