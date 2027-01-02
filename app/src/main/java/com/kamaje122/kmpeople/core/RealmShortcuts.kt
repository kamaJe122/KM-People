package com.kamaje122.kmpeople.core

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.data.Realm
import com.kamaje122.kmpeople.ui.ChatThread
import com.kamaje122.kmpeople.ui.MainActivity
import com.kamaje122.kmpeople.ui.common.toast

/**
 * 桌面長按「KM 人脈」小圖示時跳出來的領域捷徑，以及釘選到桌面的 1x1 小圖示。
 * Android 桌面長按最多顯示 4 個捷徑：超過 4 個領域時，前 3 個直接開啟，第 4 個打開「全部領域」選單。
 */
object RealmShortcuts {
    const val PICKER_ID = "realms_picker"
    fun idOf(realmId: String): String = "realm_$realmId"

    fun sync(c: Context, realms: List<Realm>, removedIds: Set<String> = emptySet()) {
        runCatching {
            if (removedIds.isNotEmpty()) {
                ShortcutManagerCompat.disableShortcuts(c, removedIds.map(::idOf), "這個領域已經刪掉了")
            }
            val dynamic = when {
                realms.isEmpty() -> listOf(pickerInfo(c, 0, "選擇領域", "🌐 建立或選擇領域"))
                realms.size in 1..3 -> realms.mapIndexed { i, r -> realmInfo(c, r, i) } +
                    pickerInfo(c, realms.size, "全部領域", "🌐 選擇或管理領域")
                realms.size == 4 -> realms.mapIndexed { i, r -> realmInfo(c, r, i) }
                else -> realms.take(3).mapIndexed { i, r -> realmInfo(c, r, i) } +
                    pickerInfo(c, 3, "更多領域（${realms.size}）", "🌐 選擇全部 ${realms.size} 個領域")
            }
            ShortcutManagerCompat.setDynamicShortcuts(c, dynamic)
            if (realms.isNotEmpty()) {
                ShortcutManagerCompat.updateShortcuts(c, realms.mapIndexed { i, r -> realmInfo(c, r, minOf(i, 3)) })
            }
        }
    }

    fun canPin(c: Context): Boolean = runCatching { ShortcutManagerCompat.isRequestPinShortcutSupported(c) }.getOrDefault(false)

    fun pinRealm(c: Context, r: Realm): Boolean =
        runCatching { ShortcutManagerCompat.requestPinShortcut(c, realmInfo(c, r, 0), null) }.getOrDefault(false)

    fun pinPicker(c: Context): Boolean =
        runCatching { ShortcutManagerCompat.requestPinShortcut(c, pickerInfo(c, 0, "選擇領域", "🌐 選擇要開啟哪個領域"), null) }.getOrDefault(false)

    private fun realmInfo(c: Context, r: Realm, rank: Int): ShortcutInfoCompat {
        val short = "${r.emoji} ${r.name}".trim().let { if (it.length <= 12) it else r.name.take(10) }
        val long = "${r.emoji} ${r.name}（${r.mode.label}）".trim()
        return ShortcutInfoCompat.Builder(c, idOf(r.id))
            .setRank(rank)
            .setShortLabel(short.ifEmpty { "領域" })
            .setLongLabel(long.ifEmpty { "領域" })
            .setIcon(badgeIcon(r.id, r.emoji.ifEmpty { Avatars.initial(r.name) }))
            .setIntent(pageIntent(c, "realm/${r.id}"))
            .build()
    }

    private fun pickerInfo(c: Context, rank: Int, short: String, long: String): ShortcutInfoCompat =
        ShortcutInfoCompat.Builder(c, PICKER_ID)
            .setRank(rank)
            .setShortLabel(short)
            .setLongLabel(long)
            .setIcon(badgeIcon(PICKER_ID, "🌐"))
            .setIntent(pageIntent(c, "realms"))
            .build()

    private fun pageIntent(c: Context, page: String): Intent =
        Intent(c, MainActivity::class.java).setAction(MainActivity.OPEN).putExtra(MainActivity.PAGE, page)

    private fun badgeIcon(key: String, glyph: String): IconCompat {
        val size = 192
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Avatars.colorOf(key).toInt() }
        canvas.drawCircle(size / 2f, size / 2f, size * 0.44f, bg)
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = size * 0.44f
            isFakeBoldText = true
        }
        val fm = tp.fontMetrics
        val y = size / 2f - (fm.ascent + fm.descent) / 2f
        canvas.drawText(glyph.ifEmpty { "🌐" }, size / 2f, y, tp)
        return IconCompat.createWithBitmap(bmp)
    }
}

/**
 * 點擊聊天室時要開啟哪個平台（或留在 KM 人脈聊天室）。
 */
object RealmOpener {
    const val KM = "km"
    const val ROOM_PREFIX = "room:"

    data class Target(val label: String, val platform: Platform?, val auto: Boolean)

    fun target(t: ChatThread): Target {
        val w = t.mark.openWith
        if (w == KM) return Target("💬 KM 人脈", null, false)
        if (w.startsWith(ROOM_PREFIX)) {
            val r = t.rooms.firstOrNull { it.id == w.removePrefix(ROOM_PREFIX) }
            if (r != null) return Target("↗️ ${t.label(r)}", Platform.of(r.platform), false)
        }
        Platform.of(w)?.let { p -> return Target("↗️ ${p.label}", p, false) }
        val p = t.chats.firstOrNull()?.let { Platform.of(it.platform) } ?: Courier.way(t)
        return if (p != null) Target("↗️ ${p.label}", p, true) else Target("💬 KM 人脈", null, true)
    }

    fun open(c: Context, t: ChatThread, onRead: () -> Unit, go: (String) -> Unit) {
        onRead()
        val w = t.mark.openWith
        if (w == KM) {
            go("chat/${t.key}")
            return
        }
        if (w.startsWith(ROOM_PREFIX)) {
            val r = t.rooms.firstOrNull { it.id == w.removePrefix(ROOM_PREFIX) }
            if (r != null) {
                ReplyHub.open(c, r, t.person, !t.several(r.platform))?.let { toast(c, it) }
                return
            }
        }
        Platform.of(w)?.let { p ->
            val d = t.doors(p).firstOrNull()
            ReplyHub.open(c, p, d?.room?.id, d?.account?.ifEmpty { null }, d?.room?.name ?: t.name)?.let { toast(c, it) }
            return
        }
        val r = t.chats.firstOrNull()
        if (r != null) {
            ReplyHub.open(c, r, t.person, !t.several(r.platform))?.let { toast(c, it) }
            return
        }
        val p = Courier.way(t)
        if (p != null) {
            ReplyHub.open(c, p, null, t.person)?.let { toast(c, it) }
            return
        }
        go("chat/${t.key}")
    }

    /** 選擇「點擊時預設開啟哪裡」的選項清單。 */
    fun options(t: ChatThread): List<Pair<String, String>> {
        val autoP = t.chats.firstOrNull()?.let { Platform.of(it.platform) } ?: Courier.way(t)
        return buildList {
            add("" to "🔄 自動（目前會開 ${autoP?.label ?: "KM 人脈"}）")
            add(KM to "💬 留在 KM 人脈聊天室")
            Platform.entries.sortedBy { p -> if (t.doors(p).isNotEmpty()) 0 else 1 }.forEach { p ->
                val doors = t.doors(p)
                add(p.id to ("↗️ ${p.fullName}" + if (doors.isNotEmpty()) "　✓ 已有對話／帳號" else ""))
                val roomDoors = doors.filter { it.room != null }
                if (roomDoors.size > 1) {
                    roomDoors.forEach { d -> add("$ROOM_PREFIX${d.room!!.id}" to "　↳ 指定帳號：${t.label(d)}") }
                }
            }
        }
    }
}
