package com.kamaje122.kmpeople.ui.screens

import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.kamaje122.kmpeople.core.Links
import com.kamaje122.kmpeople.core.Phone
import com.kamaje122.kmpeople.core.ReplyHub
import com.kamaje122.kmpeople.core.Tel
import com.kamaje122.kmpeople.core.Words
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import com.kamaje122.kmpeople.data.Person
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.ui.ChatThread
import com.kamaje122.kmpeople.ui.MainViewModel
import com.kamaje122.kmpeople.ui.common.KmButton
import com.kamaje122.kmpeople.ui.common.PickDialog
import com.kamaje122.kmpeople.ui.common.When
import com.kamaje122.kmpeople.ui.common.toast
import com.kamaje122.kmpeople.ui.theme.LocalKm
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/** 打電話：只有一支就直接打開撥號，兩支以上先問要打哪一支。 */
@Composable
fun rememberCaller(): (Person) -> Unit {
    val ctx = LocalContext.current; var ask by remember { mutableStateOf<Person?>(null) }
    ask?.let { p -> PickDialog("打給 ${p.name} 的哪一支？", p.phones().map { it to "📞 $it" }, "", { ask = null }) { Phone.dial(ctx, it); ask = null } }
    return { p -> if (p.phones().size > 1) ask = p else Phone.dial(ctx, p.phone) }
}

private fun Person.phones() = accounts(Platform.SMS).flatMap(Tel::each).distinctBy { Tel.only(it) }

/** 長按：連結和卡片會吃掉手勢，所以在它們之前先看 */
fun Modifier.held(f: () -> Unit) = pointerInput(Unit) {
    awaitEachGesture {
        val d = awaitFirstDown(false, PointerEventPass.Initial)
        val quick = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { while (true) { val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == d.id }; if (c == null || !c.pressed || (c.position - d.position).getDistance() > viewConfiguration.touchSlop) break }; true }
        if (quick == null) { f(); do { val e = awaitPointerEvent(PointerEventPass.Initial); e.changes.forEach { it.consume() } } while (e.changes.any { it.pressed }) }
    }
}

/** 訊息的文字：日期時間和人數上底色，地址和網址點了就打開。 */
@Composable
fun RichText(text: String) {
    val ctx = LocalContext.current; val marks = remember(text) { Words.marks(text) }
    if (marks.isEmpty()) { Text(text, style = MaterialTheme.typography.bodyLarge); return }
    val rich = remember(text) {
        buildAnnotatedString {
            var at = 0
            for (m in marks) {
                append(text.substring(at, m.from)); at = m.to
                val line = TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline, fontWeight = FontWeight.Medium))
                when (m.kind) {
                    Words.Kind.WHEN -> withStyle(SpanStyle(background = Color(0x66FFB300), fontWeight = FontWeight.Bold)) { append(m.text) }
                    Words.Kind.PEOPLE -> withStyle(SpanStyle(background = Color(0x664FC3F7), fontWeight = FontWeight.Bold)) { append(m.text) }
                    Words.Kind.PLACE -> withLink(LinkAnnotation.Clickable("map", line) { if (!Phone.map(ctx, m.text)) toast(ctx, "沒有可以看地圖的 App") }) { append("📍" + m.text) }
                    Words.Kind.LINK -> withLink(LinkAnnotation.Clickable("web", line) { Phone.view(ctx, m.text) }) { append(m.text) }
                }
            }
            append(text.substring(at))
        }
    }
    Text(rich, style = MaterialTheme.typography.bodyLarge)
}

/** 連結是哪個網站、標題是什麼 */
@Composable
fun LinkCard(url: String, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current; val read = LocalKm.current.linkTitles; val site = remember(url) { Words.site(url).first }
    val title by produceState(Links.cached(url).orEmpty(), url, read) { if (value.isEmpty() && read) value = Links.title(url) }
    Surface({ Phone.view(ctx, url) }, modifier, shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = .55f), contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(Modifier.padding(10.dp, 6.dp)) {
            Text("🔗 $site", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (title.isNotEmpty()) Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 「週六下午三點看屋」→ 行事曆的新行程，日期時間先填好。 */
object Calendar {
    fun moment(text: String, at: Long) = Words.moment(text, Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDateTime())
    fun say(m: Words.Moment) = "${m.date.monthValue}/${m.date.dayOfMonth}（${"一二三四五六日"[m.date.dayOfWeek.value - 1]}）" + (m.time?.let { " %d:%02d".format(it.hour, it.minute) } ?: "")

    fun intent(m: Words.Moment, name: String, text: String): Intent {
        val i = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, (if (m.rest.isEmpty()) "和 $name" else "${m.rest.take(40)}・$name")).putExtra(CalendarContract.Events.DESCRIPTION, "$name：$text")
        Words.place(text)?.let { i.putExtra(CalendarContract.Events.EVENT_LOCATION, it) }
        if (m.time == null) {
            // 整天的行程，行事曆照 UTC 算
            val a = m.date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            return i.putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true).putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, a).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, a + 86_400_000L)
        }
        val a = m.date.atTime(m.time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        return i.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, a).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, a + 3_600_000L)
    }
    fun add(c: Context, m: Words.Moment, name: String, text: String) { if (!ReplyHub.start(c, intent(m, name, text))) toast(c, "這支手機沒有行事曆 App") }
}

/** 往左滑收起來；[onRight] 有給的話，往右滑也有動作。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeRow(left: String, onLeft: () -> Unit, right: String = "", onRight: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val l by rememberUpdatedState(onLeft); val r by rememberUpdatedState(onRight)
    // 不讓它停在滑開的位置：列表自己會把這一行拿掉
    val state = rememberSwipeToDismissBoxState(confirmValueChange = { if (it == SwipeToDismissBoxValue.EndToStart) l() else if (it == SwipeToDismissBoxValue.StartToEnd) r?.invoke(); false }, positionalThreshold = { it * .35f })
    SwipeToDismissBox(state, enableDismissFromStartToEnd = onRight != null, backgroundContent = {
        val end = state.dismissDirection == SwipeToDismissBoxValue.EndToStart
        if (state.dismissDirection != SwipeToDismissBoxValue.Settled) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 24.dp), contentAlignment = if (end) Alignment.CenterEnd else Alignment.CenterStart) {
            Text(if (end) left else right, color = MaterialTheme.colorScheme.onSecondaryContainer, fontWeight = FontWeight.Bold)
        }
    }) { content() }
}

/** 打一行字 */
@Composable
fun TextDialog(title: String, hint: String, now: String, ok: String, onDismiss: () -> Unit, clear: String = "", picks: List<String> = emptyList(), onOk: (String) -> Unit) {
    var v by remember { mutableStateOf(now) }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(v, { v = it }, Modifier.fillMaxWidth(), placeholder = { Text(hint) }, maxLines = 3)
                if (picks.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { picks.forEach { FilterChip(v == it, { v = it }, { Text(it) }) } }
            }
        },
        confirmButton = { TextButton({ onOk(v.trim()) }, enabled = v.isNotBlank()) { Text(ok) } },
        dismissButton = { Row { if (clear.isNotEmpty() && now.isNotEmpty()) TextButton({ onOk("") }) { Text(clear) }; TextButton(onDismiss) { Text("取消") } } },
    )
}

private val FIRST = listOf("客人", "廠商", "員工", "家人", "專案 A")

/** 放進哪個分類；可以現場新增 */
@Composable
fun FolderDialog(vm: MainViewModel, t: ChatThread, close: () -> Unit) {
    val folders = LocalKm.current.folders; var new by remember { mutableStateOf(folders.isEmpty()) }
    fun put(f: String) { if (f.isNotEmpty() && f !in folders) vm.set { it.copy(folders = it.folders + f) }; vm.mark(t) { it.copy(folder = f) }; close() }
    if (new) TextDialog("新的分類", "例如：客人", "", "放進去", close, picks = FIRST - folders.toSet()) { put(it) }
    else PickDialog("放進哪個分類？", folders.map { it to it } + ("" to "不分類") + ("\n" to "➕ 新的分類"), t.mark.folder, close) { if (it == "\n") new = true else put(it) }
}

/** 交件日：先選日期，再寫要交什麼 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DueDialog(vm: MainViewModel, t: ChatThread, close: () -> Unit) {
    val now = runCatching { LocalDate.parse(t.mark.due) }.getOrNull(); var what by remember { mutableStateOf(t.mark.dueWhat.ifEmpty { "交件" }) }
    val state = rememberDatePickerState((now ?: LocalDate.now().plusDays(7)).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(close, {
        TextButton({ state.selectedDateMillis?.let { ms -> val d = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate(); vm.mark(t) { it.copy(due = d.toString(), dueWhat = what.trim()) } }; close() }) { Text("好") }
    }, dismissButton = { Row { if (now != null) TextButton({ vm.mark(t) { it.copy(due = "", dueWhat = "") }; close() }) { Text("拿掉") }; TextButton(close) { Text("取消") } } }) {
        OutlinedTextField(what, { what = it.take(12) }, Modifier.fillMaxWidth().padding(24.dp, 16.dp, 24.dp, 0.dp), label = { Text("要做什麼") }, singleLine = true)
        DatePicker(state, title = null, showModeToggle = false)
    }
}

/** 「交件剩 2 天」 */
fun countdown(due: String, what: String, today: LocalDate = LocalDate.now()): Pair<String, Boolean>? {
    val d = runCatching { LocalDate.parse(due) }.getOrNull() ?: return null; val n = ChronoUnit.DAYS.between(today, d); val w = what.ifEmpty { "交件" }
    return (if (n > 0) "⏳ ${w}剩 $n 天" else if (n == 0L) "⏳ ${w}就是今天" else "⏳ ${w}過了 ${-n} 天") + "（${d.monthValue}/${d.dayOfMonth}）" to (n <= 2)
}

/** 「第 8 次聊・上次 12/3」。[days] 是聊過的日子，新的在前。 */
fun visits(days: List<String>, today: LocalDate = LocalDate.now()): String {
    if (days.isEmpty()) return ""
    val before = days.firstOrNull { it != today.toString() }?.let(LocalDate::parse)
    return "第 ${days.size} 次聊" + (before?.let { "・上次 " + day(it, today) } ?: "")
}
fun day(d: LocalDate, today: LocalDate = LocalDate.now()) = (if (d.year == today.year || ChronoUnit.DAYS.between(d, today) in 0..180) "" else "${d.year}/") + "${d.monthValue}/${d.dayOfMonth}"

/** 台灣的學期：8 月到 1 月是上學期，2 月到 7 月是下學期 */
fun termStart(today: LocalDate = LocalDate.now()): LocalDate = when (today.monthValue) { 1 -> LocalDate.of(today.year - 1, 8, 1); in 2..7 -> LocalDate.of(today.year, 2, 1); else -> LocalDate.of(today.year, 8, 1) }

/** 過敏、忌口、不吃牛：最先要看到的 */
private val CARE = Regex("過敏|忌口|不吃|禁忌|飲食限制|allerg", RegexOption.IGNORE_CASE)
fun Person.cares(): List<String> = com.kamaje122.kmpeople.notion.NotionParser.fromJson(fields).filter { CARE.containsMatchIn(it.name) && it.value.isNotEmpty() }.map { if (it.value.startsWith("✅")) it.name else "${it.name}：${it.value}" } + tagList.filter { CARE.containsMatchIn(it) }

/** 一條提醒：聊天室上面的紅色、黃色橫條 */
@Composable
fun Strip(text: String, alarm: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Surface(color = if (alarm) c.errorContainer else c.secondaryContainer, contentColor = if (alarm) c.onErrorContainer else c.onSecondaryContainer) {
        Text(text, Modifier.fillMaxWidth().clickable(onClickLabel = "修改", onClick = onClick).heightIn(min = 40.dp).padding(16.dp, 9.dp), fontWeight = FontWeight.Bold)
    }
}
