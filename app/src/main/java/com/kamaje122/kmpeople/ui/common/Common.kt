package com.kamaje122.kmpeople.ui.common

import androidx.compose.foundation.layout.RowScope
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import android.app.Activity
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kamaje122.kmpeople.core.Avatars
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.ui.theme.LocalChat
import com.kamaje122.kmpeople.ui.theme.LocalKm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** 頭像。[rooms] 依序找有圖的；沒有就用表情或名字第一個字。右下角的牌子是最近用的平台。 */
@Composable
fun Avatar(name: String, key: String, rooms: List<String>, size: Dp, modifier: Modifier = Modifier, emoji: String = "", group: Boolean = false, stamp: Long = 0, badge: Platform? = null) {
    val ctx = LocalContext.current
    var pic by remember(key) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(key, rooms, stamp) { pic = withContext(Dispatchers.IO) { rooms.firstNotNullOfOrNull { Avatars.load(ctx, it) }?.asImageBitmap() } }
    val shape = if (group) RoundedCornerShape(size * 0.3f) else CircleShape
    val scale = LocalKm.current.fontScale
    Box(modifier.size(size).clearAndSetSemantics { }) {
        Box(Modifier.size(size).clip(shape).background(Color(Avatars.colorOf(key))), contentAlignment = Alignment.Center) {
            pic?.let { Image(it, null, Modifier.size(size), contentScale = ContentScale.Crop) }
                ?: Text(emoji.ifEmpty { Avatars.initial(name) }, color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.42f).sp / scale, maxLines = 1)
        }
        if (badge != null) PlatformTag(badge, Modifier.align(Alignment.BottomEnd).offset(x = 6.dp, y = 3.dp).border(2.dp, MaterialTheme.colorScheme.surface, RoundedCornerShape(7.dp)))
    }
}

/** 平台小牌子：顏色＋文字，不靠顏色也分得出來。 */
@Composable
fun PlatformTag(p: Platform, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(7.dp)).background(p.tint()).padding(horizontal = 6.dp, vertical = 2.dp)) {
        Text(p.label, color = Color.White, fontSize = 10.sp / LocalKm.current.fontScale, lineHeight = 12.sp / LocalKm.current.fontScale, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** LINE 的亮綠配白字看不清楚，底色壓深一點 */
fun Platform.tint(): Color = if (this == Platform.LINE) Color(0xFF078A40) else Color(color)

/** 泡泡旁邊的平台名稱用這個色，深色模式要亮一點。 */
@Composable
fun Platform.ink(): Color = if (LocalChat.current.dark) when (this) {
    Platform.LINE -> Color(0xFF6FE39B); Platform.FB -> Color(0xFF8AB8FF); Platform.IG -> Color(0xFFFF9AD5); Platform.THREADS -> Color(0xFFD9DEE2); Platform.DC -> Color(0xFFB3BAFF); Platform.WHATSAPP -> Color(0xFF7FE0D0); Platform.SMS -> Color(0xFFFFC08A)
} else when (this) { Platform.LINE -> Color(0xFF05602D); Platform.FB -> Color(0xFF0B4FC4); Platform.IG -> Color(0xFFA5136F); Platform.THREADS -> Color(0xFF2C2C31); Platform.DC -> Color(0xFF3B45C4); Platform.WHATSAPP -> Color(0xFF075E54); Platform.SMS -> Color(0xFF8A3A06) }

enum class Tone { FILLED, TONAL, OUTLINE, DANGER }

@Composable
fun KmButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: String = "", tone: Tone = Tone.TONAL, enabled: Boolean = true) {
    val m = modifier.heightIn(min = 48.dp); val shape = RoundedCornerShape(14.dp); val label = if (icon.isEmpty()) text else "$icon $text"
    when (tone) {
        Tone.FILLED -> Button(onClick, m, enabled, shape) { Text(label) }
        Tone.TONAL -> FilledTonalButton(onClick, m, enabled, shape) { Text(label) }
        Tone.OUTLINE -> OutlinedButton(onClick, m, enabled, shape) { Text(label) }
        Tone.DANGER -> OutlinedButton(onClick, m, enabled, shape, ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(label) }
    }
}

@Composable
fun BackButton(onBack: () -> Unit) = IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }

@Composable
fun Block(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (title.isNotEmpty()) Text(title, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
        Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxWidth().padding(16.dp, 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
        }
    }
}

@Composable
fun SwitchRow(title: String, hint: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 56.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (hint.isNotEmpty()) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(on, null)
    }
}

@Composable
fun ValueRow(title: String, value: String, hint: String = "", onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (hint.isNotEmpty()) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("$value ›", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium, modifier = Modifier.widthIn(max = 180.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun ConfirmDialog(title: String, body: String, ok: String, onDismiss: () -> Unit, onOk: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(body) },
    confirmButton = { TextButton(onOk) { Text(ok) } }, dismissButton = { TextButton(onDismiss) { Text("取消") } },
)

/** 選一個的清單 */
@Composable
fun <T> PickDialog(title: String, options: List<Pair<T, String>>, now: T, onDismiss: () -> Unit, onPick: (T) -> Unit) = AlertDialog(
    onDismissRequest = onDismiss, title = { Text(title) }, confirmButton = { TextButton(onDismiss) { Text("取消") } },
    text = {
        Column {
            options.forEach { (v, label) ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onPick(v) }.heightIn(min = 48.dp).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text((if (v == now) "● " else "○ ") + label, fontWeight = if (v == now) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    },
)

object Clip {
    fun copySilent(c: Context, text: String, sensitive: Boolean = false) {
        val data = ClipData.newPlainText("KM", text)
        if (sensitive && Build.VERSION.SDK_INT >= 33) data.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        c.getSystemService(ClipboardManager::class.java).setPrimaryClip(data)
    }
    fun copy(c: Context, text: String, toast: String, sensitive: Boolean = false) {
        copySilent(c, text, sensitive)
        toast(c, toast)
    }
    /** 金鑰用完就從剪貼簿拿掉 */
    fun clear(c: Context) { runCatching { c.getSystemService(ClipboardManager::class.java).clearPrimaryClip() } }
    fun paste(c: Context): String = c.getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(c)?.toString()?.trim().orEmpty()
}

/** 不管從哪個執行緒呼叫都可以 */
fun toast(c: Context, t: String) {
    val show = { Toast.makeText(c.applicationContext, t, Toast.LENGTH_LONG).show() }
    if (Looper.myLooper() == Looper.getMainLooper()) show() else Handler(Looper.getMainLooper()).post(show)
}

/** 依設定禁止截圖。 */
@Composable
fun SecureWindow() {
    val s = LocalKm.current; val act = LocalContext.current as? Activity
    DisposableEffect(s.secureScreen) {
        if (s.secureScreen) act?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else act?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { }
    }
}

/** 時間顯示的規則都放這裡，方便測試。 */
/** 一段話加按鈕。小螢幕或字放大時按鈕換到下一行，字才不會被擠成一直條。 */
@Composable
fun TextAndButtons(modifier: Modifier, text: @Composable RowScope.() -> Unit, buttons: @Composable RowScope.() -> Unit) {
    val roomy = LocalConfiguration.current.screenWidthDp / LocalDensity.current.fontScale >= 330
    val gap = Arrangement.spacedBy(10.dp)
    if (roomy) Row(modifier.fillMaxWidth(), gap, Alignment.CenterVertically) { text(); buttons() }
    else Column(modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), gap, Alignment.CenterVertically, content = text)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp, Alignment.End), Alignment.CenterVertically, content = buttons)
    }
}

object When {
    private val WEEK = "一二三四五六日"
    fun date(ms: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    fun time(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String = Instant.ofEpochMilli(ms).atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm"))

    /** 列表右上角：今天顯示時間、昨天、星期幾、日期 */
    fun short(ms: Long, today: LocalDate = LocalDate.now()): String {
        if (ms <= 0) return ""
        val d = date(ms); val n = ChronoUnit.DAYS.between(d, today)
        return when { n <= 0L -> time(ms); n == 1L -> "昨天"; n < 7 -> "週" + WEEK[d.dayOfWeek.value - 1]; d.year == today.year -> "${d.monthValue}/${d.dayOfMonth}"; else -> "${d.year}/${d.monthValue}/${d.dayOfMonth}" }
    }

    /** 聊天室中間的日期牌 */
    fun day(d: LocalDate, today: LocalDate = LocalDate.now()): String = when (ChronoUnit.DAYS.between(d, today)) {
        0L -> "今天"; 1L -> "昨天"
        else -> (if (d.year == today.year) "" else "${d.year} 年 ") + "${d.monthValue} 月 ${d.dayOfMonth} 日（${WEEK[d.dayOfWeek.value - 1]}）"
    }

    /** 等了 3 小時 */
    fun waited(ms: Long): String { val m = ms / 60_000; return "等了 " + when { m < 1 -> "一下"; m < 60 -> "$m 分鐘"; m < 1440 -> "${m / 60} 小時"; else -> "${m / 1440} 天" } }

    fun ago(ms: Long, now: Long = System.currentTimeMillis()): String {
        if (ms <= 0) return "還沒有"
        val m = (now - ms) / 60_000
        return when { m < 1 -> "剛剛"; m < 60 -> "$m 分鐘前"; m < 1440 -> "${m / 60} 小時前"; else -> "${m / 1440} 天前" }
    }

    /** @return 還有幾天生日、滿幾歲；看不懂的日期回傳 null */
    fun birthday(s: String, today: LocalDate = LocalDate.now()): Pair<Int, Int>? {
        val b = runCatching { LocalDate.parse(s.take(10)) }.getOrNull() ?: return null
        var next = b.withYearSafe(today.year); if (next.isBefore(today)) next = b.withYearSafe(today.year + 1)
        return ChronoUnit.DAYS.between(today, next).toInt() to next.year - b.year
    }
    private fun LocalDate.withYearSafe(y: Int): LocalDate = LocalDate.of(y, month, 1).let { it.withDayOfMonth(minOf(dayOfMonth, it.lengthOfMonth())) }
}
