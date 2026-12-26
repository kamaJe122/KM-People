package com.kamaje122.kmpeople.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kamaje122.kmpeople.core.Phone
import com.kamaje122.kmpeople.notion.NotionException
import com.kamaje122.kmpeople.notion.NotionFields
import com.kamaje122.kmpeople.notion.NotionParser
import com.kamaje122.kmpeople.notion.Prop
import com.kamaje122.kmpeople.ui.EditSession
import com.kamaje122.kmpeople.ui.HomeState
import com.kamaje122.kmpeople.ui.MainViewModel
import com.kamaje122.kmpeople.ui.common.BackButton
import com.kamaje122.kmpeople.ui.common.ConfirmDialog
import com.kamaje122.kmpeople.ui.common.KmButton
import com.kamaje122.kmpeople.ui.common.SwitchRow
import com.kamaje122.kmpeople.ui.common.Tone
import com.kamaje122.kmpeople.ui.common.toast
import com.kamaje122.kmpeople.ui.theme.LocalKm
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private const val FRESH = "🆕 剛新增的欄位"
private const val MAIN = "⭐ 常用"
private const val SECRET = "🔒 機密資料"

private fun sectionOf(p: Prop, added: List<String>): String = when {
    p.name in added -> FRESH
    NotionParser.mainRank(p) >= 0 -> MAIN
    NotionParser.isSecret(p.name) -> SECRET
    else -> groupOf(p.name)
}

/** 編輯一個人，或新增一個人（[id] 空字串）。每一格都能改，按「存到 Notion」並確認後才會真的寫進去。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditScreen(vm: MainViewModel, id: String, room: String, back: () -> Unit, onDone: (String) -> Unit) {
    val ctx = LocalContext.current
    val home by vm.home.collectAsStateWithLifecycle()
    val e = rememberSaveable(id, room, saver = Saver<EditSession, String>({ it.draft() }, { d -> vm.edit(id, room).also { it.restore(d) } })) { vm.edit(id, room) }
    var q by rememberSaveable { mutableStateOf("") }
    var open by rememberSaveable { mutableStateOf(listOf(FRESH, MAIN)) }
    var review by remember { mutableStateOf(false) }; var leave by remember { mutableStateOf(false) }; var field by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<Prop?>(null) }

    LaunchedEffect(home.loaded) { if (e.sheet == null && home.loaded) e.load(if (room.isEmpty()) "" else home.threads.flatMap { it.rooms }.firstOrNull { it.id == room }?.name.orEmpty()) }
    LaunchedEffect(e.done) { if (e.done.isNotEmpty()) { vm.endEdit(e); toast(ctx, "✅ 已經存到 Notion"); onDone(e.done) } }
    val changed = e.changed; val problems = e.problems
    fun exit() { if (e.saving) toast(ctx, "正在存到 Notion，請等一下") else if (changed.isNotEmpty()) leave = true else { vm.endEdit(e); back() } }
    BackHandler(onBack = ::exit)

    val title = e.sheet?.props?.firstOrNull { it.type == "title" }
    val noName = title != null && NotionFields.clean(title, e.value(title)).isEmpty()
    fun nameOf(x: String): String? = e.names[x] ?: home.byId[x]?.name
    val scroll = rememberLazyListState()

    picking?.let { p ->
        if (p.type == "relation" || p.type == "people") LinkPage(vm, e, p, home) { picking = null } else OptionPage(p, e.value(p), { picking = null }) { e.set(p, it) }
        return
    }
    if (field) {
        NewFieldPage(vm, { field = false }) { props, name -> field = false; q = ""; e.fieldAdded(props, name); toast(ctx, "Notion 已經多了「$name」這個欄位") }
        return
    }
    Scaffold(
        topBar = { TopAppBar(title = { Text(if (e.isNew) "新增聯絡人" else "編輯 ${home.byId[id]?.name.orEmpty()}", maxLines = 1, overflow = TextOverflow.Ellipsis) }, navigationIcon = { BackButton(::exit) }) },
        bottomBar = {
            if (e.sheet != null) Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(16.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (e.saving) LinearProgressIndicator(Modifier.fillMaxWidth())
                    problems.firstOrNull()?.let { (p, why) -> Text("⚠️ ${p.name}：$why", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                    val label = when { e.saving -> "正在存到 Notion…"; e.isNew && noName -> "先填名稱"; changed.isEmpty() -> "還沒有修改"; e.isNew -> "存到 Notion"; else -> "存到 Notion（改了 ${changed.size} 格）" }
                    KmButton(label, { review = true }, Modifier.fillMaxWidth(), "📓", Tone.FILLED, enabled = !e.saving && changed.isNotEmpty() && problems.isEmpty() && !noName)
                }
            }
        },
    ) { pad ->
        val s = e.sheet
        if (s == null) {
            val err = e.error
            if (err == null) Empty("📓", "正在打開 Notion…", "先讀最新的內容，才不會蓋掉別的地方改的。")
            else Column(Modifier.fillMaxSize().padding(pad).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Empty("📡", "打不開", err.message!! + "\n修改要連上網路才能進行。")
                KmButton("再試一次", { e.load() }, Modifier.fillMaxWidth(), "🔄", Tone.FILLED)
            }
            return@Scaffold
        }
        val groups = remember(s, q, e.added.toList()) {
            s.props.filter { it.editable && it.name.contains(q.trim(), true) }.groupBy { sectionOf(it, e.added) }
                .mapValues { (k, v) -> if (k == MAIN) v.sortedWith(compareBy({ NotionParser.mainRank(it) }, { it.name })) else if (k == FRESH) v.sortedBy { e.added.indexOf(it.name) } else v.sortedBy { it.name } }
        }
        LazyColumn(Modifier.fillMaxSize().padding(pad), scroll, contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item("top") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SearchField(q, "找欄位，例如 公司") { q = it }
                    KmButton("新增欄位", { field = true }, Modifier.fillMaxWidth(), "🧩", Tone.OUTLINE)
                }
            }
            (listOf(FRESH, MAIN) + ORDER + SECRET).forEach { g ->
                val ps = groups[g] ?: return@forEach; val shown = g in open || q.isNotBlank()
                item("g$g") {
                    val filled = ps.count { NotionFields.clean(it, e.value(it)).isNotEmpty() }
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = if (shown) "收起來" else "打開") { open = if (g in open) open - g else open + g }.heightIn(min = 48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(g, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        Text("${ps.size} 格・填了 $filled　" + if (shown) "▲" else "▼", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (shown) items(ps, { "f" + it.name }) { p -> FieldEditor(e, p, ::nameOf) { picking = p } }
            }
            if (groups.isEmpty()) item("none") { Empty("🔍", "沒有這個欄位", "可以按上面的「新增欄位」。") }
            if (q.isBlank()) item("auto") {
                val auto = s.props.filter { it.type in NotionFields.AUTO }.map { it.name }.sorted(); val other = s.props.filter { !it.editable && it.type !in NotionFields.AUTO }.map { it.name }.sorted()
                Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val small = MaterialTheme.typography.bodySmall; val soft = MaterialTheme.colorScheme.onSurfaceVariant
                    if (auto.isNotEmpty()) Text("🧮 這 ${auto.size} 格是 Notion 自動算的，不用填：${auto.joinToString("、")}", style = small, color = soft)
                    if (other.isNotEmpty()) Text("📎 這 ${other.size} 格要到 Notion 改：${other.joinToString("、")}", style = small, color = soft)
                    Text("🔗 找不到某個關聯欄位？到 Notion 把它連到的資料庫，也分享給 KM 人脈這個連線。", style = small, color = soft)
                }
            }
        }
    }

    if (review) Review(e, home, ::nameOf, { review = false }) { review = false; e.save() }
    if (leave) ConfirmDialog("不存就離開？", "你改的 ${changed.size} 格不會存到 Notion。", "不存，離開", { leave = false }) { leave = false; vm.endEdit(e); back() }
    if (e.sheet != null) e.error?.let { ErrorDialog(it) { e.error = null } }
    e.clash?.let { now ->
        AlertDialog(
            onDismissRequest = { e.clash = null }, title = { Text("Notion 上剛剛有人改過") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    e.sheet!!.props.filter { it.name in now }.forEach { p -> Change(p, "Notion 現在", now.getValue(p.name), "你打的", e.value(p), ::nameOf) }
                }
            },
            confirmButton = { TextButton({ e.save(force = true) }) { Text("用我打的") } }, dismissButton = { TextButton({ e.clash = null }) { Text("先不要存") } },
        )
    }
}

/** 一格。改過的會標出原本的內容，可以一鍵還原。 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun FieldEditor(e: EditSession, p: Prop, nameOf: (String) -> String?, pick: () -> Unit) {
    val v = e.value(p); val edited = e.edited(p); val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (p.isText) {
            val s = v.firstOrNull().orEmpty(); val wrong = edited && NotionFields.problem(p, v).isNotEmpty(); var calendar by remember { mutableStateOf(false) }
            OutlinedTextField(
                s, { e.set(p, if (it.isEmpty()) emptyList() else listOf(it)) }, Modifier.fillMaxWidth(), label = { Text(p.name) }, isError = wrong, singleLine = p.type != "rich_text", maxLines = 8, enabled = !e.saving,
                placeholder = if (p.type == "date") ({ Text("1995/3/5") }) else null,
                keyboardOptions = KeyboardOptions(keyboardType = when (p.type) { "number" -> KeyboardType.Decimal; "phone_number" -> KeyboardType.Phone; "email" -> KeyboardType.Email; "url" -> KeyboardType.Uri; else -> KeyboardType.Text }),
                trailingIcon = if (p.type == "date") ({ IconButton({ calendar = true }) { Icon(Icons.Filled.DateRange, "用月曆選${p.name}") } }) else null,
            )
            if (calendar) CalendarDialog(s, { calendar = false }) { e.set(p, listOf(it)); calendar = false }
        } else if (p.type == "checkbox") {
            Surface(shape = RoundedCornerShape(12.dp), color = c.surfaceContainer) { Column(Modifier.padding(horizontal = 16.dp)) { SwitchRow(p.name, "", v.isNotEmpty()) { e.set(p, if (it) listOf(NotionFields.ON) else emptyList()) } } }
        } else {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).border(1.dp, c.outline, RoundedCornerShape(8.dp)).clickable(enabled = !e.saving, role = Role.Button, onClickLabel = "選擇", onClick = pick).heightIn(min = 56.dp).padding(16.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(p.name, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                Text(if (v.isEmpty()) "點這裡選" else NotionFields.show(p, v, nameOf), style = MaterialTheme.typography.bodyLarge, color = if (v.isEmpty()) c.onSurfaceVariant else c.onSurface)
            }
        }
        if (edited && !e.isNew) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("✏️ 原本：${NotionFields.show(p, e.before(p), nameOf)}", Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.bodySmall, color = c.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            TextButton({ e.set(p, e.before(p)) }, enabled = !e.saving) { Text("還原") }
        }
        if (edited && p.name in e.sheet?.styled.orEmpty()) Text("這格在 Notion 有粗體或連結，存了會變成一般文字。", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodySmall, color = c.error)
        if (edited && NotionParser.isParent(p) && v.isNotEmpty()) Text("填了這格，會改列在那個人底下，通訊錄不會單獨顯示。", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodySmall, color = c.error)
    }
}

/** 存之前最後看一眼：原本 → 改成。 */
@Composable
private fun Review(e: EditSession, home: HomeState, nameOf: (String) -> String?, onClose: () -> Unit, onSave: () -> Unit) {
    val title = e.sheet!!.props.first { it.type == "title" }; val name = NotionFields.clean(title, e.value(title)).first()
    AlertDialog(
        onDismissRequest = onClose, title = { Text(if (e.isNew) "新增「$name」？" else "這樣改對嗎？") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (home.contacts.any { it.id != e.id && it.name == name } && e.edited(title)) Text("⚠️ 通訊錄已經有一位「$name」了", color = MaterialTheme.colorScheme.error)
                e.changed.sortedBy { NotionParser.mainRank(it).let { r -> if (r < 0) 99 else r } }.forEach { p ->
                    if (NotionParser.isSecret(p.name)) Column { Text(p.name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary); Text("🔒 已修改（內容不顯示）") }
                    else if (e.isNew) Column { Text(p.name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary); Text(NotionFields.show(p, e.value(p), nameOf), fontWeight = FontWeight.Bold) }
                    else Change(p, "原本", e.before(p), "改成", e.value(p), nameOf)
                }
            }
        },
        confirmButton = { TextButton(onSave) { Text("存到 Notion", fontWeight = FontWeight.Bold) } }, dismissButton = { TextButton(onClose) { Text("再改一下") } },
    )
}

@Composable
private fun Change(p: Prop, a: String, old: List<String>, b: String, new: List<String>, nameOf: (String) -> String?) = Column {
    Text(p.name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    Text("$a：${NotionFields.show(p, old, nameOf)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text("$b：${NotionFields.show(p, new, nameOf)}", fontWeight = FontWeight.Bold)
}

/** 沒存成功。缺權限時，直接畫出要打開哪幾個。 */
@Composable
private fun ErrorDialog(err: NotionException, onClose: () -> Unit) {
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = onClose, title = { Text(if (err.noAccess) "Notion 還不准 App 修改" else "沒有存成功") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(err.message!! + "。\n你打的內容都還在。")
                if (err.noAccess) Access()
            }
        },
        confirmButton = { TextButton({ if (err.noAccess) Phone.view(ctx, PORTAL); onClose() }) { Text(if (err.noAccess) "打開 Notion" else "知道了") } },
        dismissButton = if (err.noAccess) ({ TextButton(onClose) { Text("等一下") } }) else null,
    )
}

@Composable
private fun Access() {
    Text("① 打開 Notion，點「KM 人脈」這個連線\n② 到「設定（Configuration）」分頁，三個都打勾\n③ 按儲存，回來再存一次")
    Sketch("設定 Configuration", POWERS, ring = 1..2)
    Text("金鑰不用重貼。", style = MaterialTheme.typography.bodySmall)
}

/** 選東西用的整頁：上面找、中間選、下面按完成。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickPage(title: String, onClose: () -> Unit, bottom: (@Composable () -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onClose)
    Scaffold(
        topBar = { TopAppBar(title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }, navigationIcon = { BackButton(onClose) }) },
        bottomBar = { if (bottom != null) Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) { Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(16.dp, 8.dp)) { bottom() } } },
    ) { pad -> Column(Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content) }
}

/** 單選、多選、狀態。清單裡沒有的可以直接新增（狀態除外，Notion 不允許）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OptionPage(p: Prop, now: List<String>, onClose: () -> Unit, onSet: (List<String>) -> Unit) {
    val many = p.type == "multi_select"; var q by rememberSaveable { mutableStateOf("") }; var chosen by rememberSaveable { mutableStateOf(now) }
    // 自己剛加的也要看得到
    val all = (now + p.options + chosen).distinct(); val name = NotionFields.optionName(q); val list = all.filter { it.contains(name, true) }
    fun tap(o: String) { if (many) { chosen = if (o in chosen) chosen - o else chosen + o; q = "" } else { onSet(listOf(o)); onClose() } }
    PickPage(p.name, onClose, if (many) ({ KmButton("完成（選了 ${chosen.size} 個）", { onSet(chosen); onClose() }, Modifier.fillMaxWidth(), tone = Tone.FILLED) })
        else if (now.isNotEmpty() && p.type != "status") ({ KmButton("清空這格", { onSet(emptyList()); onClose() }, Modifier.fillMaxWidth(), tone = Tone.OUTLINE) }) else null) {
        SearchField(q, if (p.type == "status") "找選項" else "找選項，沒有的直接打") { q = it }
        FlowRow(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (name.isNotEmpty() && p.type != "status" && name !in all) FilterChip(false, { tap(name) }, { Text("➕ 新增「$name」", style = MaterialTheme.typography.bodyLarge) })
            list.forEach { o -> FilterChip(o in chosen, { tap(o) }, { Text((if (o in chosen) "✓ " else "") + o, style = MaterialTheme.typography.bodyLarge) }) }
            if (list.isEmpty() && p.type == "status") Text("沒有這個選項。狀態的選項要到 Notion 新增。")
        }
    }
}

/** 關聯和人員：選通訊錄裡的人、別的資料庫的資料，或工作區的成員。 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun LinkPage(vm: MainViewModel, e: EditSession, p: Prop, home: HomeState, onClose: () -> Unit) {
    val own = p.type == "relation" && p.target == NotionParser.id(LocalKm.current.notionDb)
    var q by rememberSaveable { mutableStateOf("") }; var chosen by rememberSaveable { mutableStateOf(e.value(p)) }
    var far by remember { mutableStateOf<List<Pair<String, String>>?>(null) }; var error by remember { mutableStateOf<NotionException?>(null) }
    val near = remember(home.people) { if (!own) emptyList() else home.people.filter { !it.gone && it.id != e.id }.sortedWith(compareBy({ it.child }, { it.name })).map { it.id to if (it.child) "🎉 ${it.name}" else it.name } }
    fun label(x: String) = e.names[x] ?: home.byId[x]?.name
    if (!own) LaunchedEffect(q) {
        if (p.type == "people" && far != null) return@LaunchedEffect
        delay(if (q.isEmpty()) 0 else 400)
        try { val api = vm.km.sync.api(); far = (if (p.type == "people") api.users() else api.find(p.target, q)).onEach { (i, n) -> e.names[i] = n }; error = null } catch (x: NotionException) { error = x; far = emptyList() }
    }
    // 已經選好但不在清單裡的，補查名字
    LaunchedEffect(Unit) { if (p.type == "relation") chosen.filter { label(it) == null }.take(20).forEach { x -> try { e.names[x] = NotionParser.titleOf(vm.km.sync.api().page(x)).ifEmpty { "（沒有名稱）" } } catch (_: NotionException) { return@LaunchedEffect } } }
    val list = (if (own) near else far.orEmpty()).filter { (i, n) -> i !in chosen && (n.contains(q.trim(), true) || (own && home.byId[i]?.matches(q) == true)) }
    PickPage(p.name, onClose, { KmButton("完成（選了 ${chosen.size} 個）", { e.set(p, chosen); onClose() }, Modifier.fillMaxWidth(), tone = Tone.FILLED) }) {
        SearchField(q, if (p.type == "relation") "找名稱" else "找成員") { q = it }
        if (chosen.isNotEmpty()) FlowRow(Modifier.heightIn(max = 170.dp).verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            chosen.forEach { x -> InputChip(true, { chosen = chosen - x }, { Text((label(x) ?: "讀取名稱中…") + "　✕", style = MaterialTheme.typography.bodyLarge) }) }
        }
        error?.let { Text("⚠️ ${it.message}", color = MaterialTheme.colorScheme.error) }
        if (!own && far == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (list.isEmpty() && error == null && (own || far != null) && (q.isNotBlank() || chosen.isEmpty())) Text("沒有找到", color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.fillMaxSize()) {
            items(list, { it.first }) { (i, n) ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { chosen = if (p.limit == 1) listOf(i) else chosen + i; q = "" }.heightIn(min = 52.dp).padding(8.dp), verticalAlignment = Alignment.CenterVertically) { Text("➕ $n", style = MaterialTheme.typography.bodyLarge) }
            }
        }
    }
}

/** 用月曆選日期；原本有寫時間或結束日期的，只換開始那一天。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CalendarDialog(now: String, onClose: () -> Unit, onPick: (String) -> Unit) {
    val v = NotionFields.parseDate(now)
    val state = rememberDatePickerState(initialSelectedDateMillis = (v?.start ?: LocalDate.now()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), yearRange = 1900..2100)
    DatePickerDialog(onClose, { TextButton({
        val d = Instant.ofEpochMilli(state.selectedDateMillis ?: return@TextButton).atZone(ZoneOffset.UTC).toLocalDate()
        onPick(if (v == null) "$d" else NotionFields.DateValue(d, v.startTime, v.end, v.endTime).text)
    }) { Text("選這天") } }, dismissButton = { TextButton(onClose) { Text("取消") } }) { DatePicker(state) }
}

/** 新增欄位：整個通訊錄（Notion 資料庫）會多這一格。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NewFieldPage(vm: MainViewModel, onClose: () -> Unit, onAdded: (List<Prop>, String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }; var type by rememberSaveable { mutableStateOf("rich_text") }
    var busy by remember { mutableStateOf(false) }; var error by remember { mutableStateOf<NotionException?>(null) }
    val scope = rememberCoroutineScope()
    fun add() {
        busy = true; error = null; val n = name.trim()
        // 用整個 App 的工作去做：中途離開畫面也會做完
        val job = vm.km.scope.async { runCatching { vm.km.editor.addField(n, type) } }
        scope.launch { val r = job.await(); busy = false; r.onSuccess { onAdded(it, n) }.onFailure { error = it as? NotionException ?: NotionException("發生問題（${it.javaClass.simpleName}）") } }
    }
    PickPage("新增欄位", { if (!busy) onClose() }, {
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        KmButton(if (busy) "新增中…" else if (name.isBlank()) "先填欄位名稱" else "新增到 Notion", ::add, Modifier.fillMaxWidth(), "📓", Tone.FILLED, enabled = !busy && name.isNotBlank())
    }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(name, { name = it; error = null }, Modifier.fillMaxWidth(), label = { Text("欄位名稱") }, placeholder = { Text("例如 血型") }, singleLine = true, enabled = !busy)
            error?.let { Text("⚠️ ${it.message}", color = MaterialTheme.colorScheme.error) }
            Text("這一格要填什麼？", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            NotionFields.NEW_TYPES.forEach { (t, label, example) ->
                val on = type == t; val c = MaterialTheme.colorScheme
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (on) c.primaryContainer else c.surfaceContainer).selectable(on, enabled = !busy, role = Role.RadioButton) { type = t }.heightIn(min = 52.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f), fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, style = MaterialTheme.typography.bodyLarge)
                    Text(example, color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium); Text(if (on) "　✅" else "　⬜")
                }
            }
            Text("👥 通訊錄每個人都會多這一格，Notion 也會。", Modifier.padding(bottom = 16.dp), style = MaterialTheme.typography.bodyMedium)
        }
    }
    error?.takeIf { it.noAccess }?.let { ErrorDialog(it) { error = null } }
}
