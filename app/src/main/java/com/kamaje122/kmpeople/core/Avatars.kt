package com.kamaje122.kmpeople.core

import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.Icon
import androidx.core.app.NotificationCompat
import java.io.File

/** 頭像：從通知存下縮圖；沒有的話畫面上顯示名字第一個字。 */
object Avatars {
    private const val SIZE = 160
    val PALETTE = longArrayOf(0xFF2F6FDE, 0xFFC2453D, 0xFF2E8B57, 0xFFB86A00, 0xFF7A4FC0, 0xFF00807A, 0xFF8A5A44, 0xFF4453B0)

    private fun dir(c: Context) = File(c.filesDir, "avatars").apply { mkdirs() }
    private fun file(c: Context, room: String) = File(dir(c), "$room.png")
    fun load(c: Context, room: String): Bitmap? = file(c, room).takeIf { it.exists() }?.let { runCatching { BitmapFactory.decodeFile(it.path) }.getOrNull() }
    fun delete(c: Context, room: String) { file(c, room).delete() }
    fun clear(c: Context) { dir(c).listFiles()?.forEach { it.delete() } }

    fun fromNotification(c: Context, room: String, n: Notification) = runCatching {
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
        val person = style?.takeIf { !it.isGroupConversation }?.messages?.lastOrNull { it.person?.icon != null }?.person?.icon?.toIcon(c)
        val icon: Icon = n.getLargeIcon() ?: person ?: return@runCatching
        val d = icon.loadDrawable(c) ?: return@runCatching
        val b = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, SIZE, SIZE); d.draw(Canvas(b))
        file(c, room).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    fun colorOf(key: String): Long = PALETTE[(key.hashCode() and 0x7fffffff) % PALETTE.size]

    fun initial(name: String): String {
        val t = name.trim().trimStart('@', '(', '（', '「', '"'); if (t.isEmpty()) return "?"
        return String(Character.toChars(t.codePointAt(0))).uppercase()
    }
}
