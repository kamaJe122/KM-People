package com.kamaje122.kmpeople.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.kamaje122.kmpeople.ui.common.PickDialog
import kotlinx.coroutines.launch
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kamaje122.kmpeople.core.Matcher
import com.kamaje122.kmpeople.core.Words
import com.kamaje122.kmpeople.notion.NotionParser
import com.kamaje122.kmpeople.core.SyncState
import com.kamaje122.kmpeople.data.Person
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.ui.ChatThread
import com.kamaje122.kmpeople.ui.HomeState
import com.kamaje122.kmpeople.ui.MainViewModel
import com.kamaje122.kmpeople.ui.common.Avatar
import com.kamaje122.kmpeople.ui.common.KmButton
import com.kamaje122.kmpeople.ui.common.PlatformTag
import com.kamaje122.kmpeople.ui.common.Tone
import com.kamaje122.kmpeople.ui.common.When
import com.kamaje122.kmpeople.ui.theme.LocalKm

/** 找人：名字、本名、綽號、電話、地址、工作、認識關係都找得到。 */
fun Person.matches(q: String): Boolean {
    val k = q.trim().lowercase(); if (k.isEmpty()) return true
    val digits = k.filter(Char::isDigit)
    return listOf(name, realName, nick, job, tags, email, address).any { it.lowercase().contains(k) } ||
        (k.length >= 2 && Matcher.clean(address).replace('臺', '台').contains(Matcher.clean(k).replace('臺', '台').ifEmpty { "\n" })) || (Matcher.clean(k).isNotEmpty() && Matcher.clean(name).contains(Matcher.clean(k))) || (digits.length >= 3 && accounts(Platform.SMS).any { it.filter(Char::isDigit).contains(digits) }) ||
        (k.length >= 3 && k.all { it.code < 128 } && Platform.entries.any { x -> own(x).any { Matcher.account(it).lowercase().contains(k) } })
}

/** 可以拿來篩選和分組的：欄位 → 值。認識關係、行政區，加上 Notion 所有的選項欄位。 */
fun Person.facets(): Map<String, List<String>> = buildMap {
    if (tagList.isNotEmpty()) put(TAG, tagList)
    Words.district(address)?.let { put(AREA, listOf(it)) }
    NotionParser.fromJson(fields).forEach { f -> if (f.value.isNotEmpty() && (f.type in setOf("select", "multi_select", "status") || CLASS.containsMatchIn(f.name) && f.value.length <= 20)) put(f.name, f.value.split("、")) }
}
const val TAG = "認識關係"
const val AREA = "行政區"
private val CLASS = Regex("班級|班別|年級|組別|部門|公司")

/** 通訊錄名稱的第一個字當分區標題；英文不分大小寫。 */
private fun section(p: Person) = com.kamaje122.kmpeople.core.Avatars.initial(p.name)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun PeopleTab(vm: MainViewModel, home: HomeState, go: (String) -> Unit) {
    val s = LocalKm.current
    val sync by vm.syncState.collectAsStateWithLifecycle()
    var q by rememberSaveable { mutableStateOf("") }
    // 篩選條件：「欄位＝值」，要全部符合
    var picks by rememberSaveable(stateSaver = listSaver<List<String>, String>({ it }, { it })) { mutableStateOf(emptyList()) }
    var more by remember { mutableStateOf(false) }; var menu by remember { mutableStateOf(false) }; var grouping by remember { mutableStateOf(false) }
    var open by rememberSaveable(s.groupBy, stateSaver = listSaver<List<String>, String>({ it }, { it })) { mutableStateOf(emptyList()) }
    val facets = remember(home.contacts) { home.contacts.associate { it.id to it.facets() } }
    val fields = remember(facets) { facets.values.flatMap { f -> f.entries.flatMap { (k, v) -> v.map { k to it } } }.groupingBy { it }.eachCount().entries.groupBy({ it.key.first }, { it.key.second to it.value }).mapValues { (_, v) -> v.sortedByDescending { it.second } } }
    val list = remember(home.contacts, q, picks) { home.contacts.filter { p -> picks.all { x -> x.substringAfter('=') in facets[p.id]?.get(x.substringBefore('=')).orEmpty() } && p.matches(q) } }
    val birthdays = remember(home.contacts) { home.contacts.mapNotNull { p -> When.birthday(p.birthday)?.takeIf { it.first <= 30 }?.let { p to it } }.sortedBy { it.second.first } }
    val by = s.groupBy.takeIf { it in fields }.orEmpty()
    val groups = remember(list, by) {
        if (by.isEmpty()) list.groupBy(::section)
        else list.flatMap { p -> facets[p.id]?.get(by).orEmpty().ifEmpty { listOf(REST) }.map { it to p } }.groupBy({ it.first }, { it.second }).toSortedMap(compareBy<String> { it == REST }.thenComparing(java.text.Collator.getInstance(java.util.Locale.TAIWAN)))
    }
    val plain = q.isEmpty() && picks.isEmpty(); val state = rememberLazyListState(); val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Column {
                    Text("通訊錄" + if (home.contacts.isEmpty()) "" else "　${home.contacts.size} 人", fontWeight = FontWeight.Bold)
                    if (s.notionDb.isNotEmpty()) Text(when (val x = sync) { is SyncState.Running -> "正在讀取 Notion… ${if (x.count > 0) "${x.count} 筆" else ""}"; is SyncState.Failed -> "⚠️ ${x.message}"; else -> "Notion「${s.notionDbName}」・${When.ago(s.lastSync)}更新" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            actions = { if (s.notionDb.isNotEmpty()) { if (sync is SyncState.Running) CircularProgressIndicator(Modifier.padding(12.dp).width(24.dp).heightIn(max = 24.dp), strokeWidth = 3.dp) else IconButton({ vm.syncNow() }) { Icon(Icons.Filled.Refresh, "重新讀取 Notion") } }
                if (home.contacts.isNotEmpty()) Box {
                    IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "更多") }
                    DropdownMenu(menu, { menu = false }) {
                        @Composable fun entry(text: String, f: () -> Unit) = DropdownMenuItem({ Text(text) }, { menu = false; f() })
                        entry("🗂 分組方式：" + by.ifEmpty { "姓氏" }) { grouping = true }
                        entry("📣 同一句話傳給多位") { go("batch") }
                        entry("🛣 今天路線") { go("route") }
                        entry("🩺 檢查資料") { go("check") }
                        entry("⏰ 提醒和安靜時段") { go("settings/remind") }
                    }
                } },
        )
        if (home.contacts.isEmpty()) {
            if (sync is SyncState.Running) Empty("📇", "正在讀取 Notion 通訊錄…", "")
            else Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Empty("📇", "通訊錄還是空的", "連接 Notion 之後，每個人的電話、生日、關係都會自動出現。")
                KmButton("連接 Notion", { go("setup/1") }, icon = "🔗", tone = Tone.FILLED)
            }
            return
        }
        SearchField(q, "找名字、電話、地址、關係", Modifier.padding(horizontal = 16.dp)) { q = it }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(12.dp, 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(false, { more = true }, { Text("⚙️ 更多條件") })
            // 已經選的放前面，才看得到現在用了哪些條件
            picks.forEach { x -> FilterChip(true, { picks = picks - x }, { Text(x.substringAfter('=') + "　✕") }) }
            (fields[TAG].orEmpty().take(20).map { TAG to it } + fields[AREA].orEmpty().take(10).map { AREA to it }).filter { (k, v) -> "$k=${v.first}" !in picks }.forEach { (k, v) -> FilterChip(false, { picks = picks + "$k=${v.first}" }, { Text("${v.first} ${v.second}") }) }
        }
        if (!plain) Text("符合的 ${list.size} 人", Modifier.padding(16.dp, 2.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(Modifier.fillMaxSize()) {
        val index = by.isEmpty() && groups.size >= 8 && list.size >= 20
        LazyColumn(Modifier.fillMaxSize().padding(end = if (index) 24.dp else 0.dp), state, contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 88.dp)) {
            if (plain && birthdays.isNotEmpty()) item("birthday") {
                Heading("🎂 30 天內生日")
                LazyRow(Modifier.padding(bottom = 8.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(birthdays, { it.first.id }) { (p, b) ->
                        Surface({ go("chat/${p.id}") }, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.tertiaryContainer) {
                            Column(Modifier.width(96.dp).padding(8.dp, 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Avatar(p.name, p.id, home.thread(p.id)?.rooms.orEmpty().map { it.id }, 44.dp, emoji = p.icon)
                                Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                                Text(if (b.first == 0) "今天！" else "${b.first} 天後", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
            if (list.isEmpty()) item { Empty("🔍", "找不到", "") }
            groups.forEach { (k, ps) ->
                // 依班級分組時先收合，點標題才打開；正在找人時全部打開
                val shown = by.isEmpty() || !plain || k in open
                stickyHeader("h$k") { if (by.isEmpty()) Heading("$k　${ps.size}") else Heading((if (shown) "▼ " else "▶ ") + "$k　${ps.size} 人", Modifier.clickable { open = if (k in open) open - k else open + k }.heightIn(min = 44.dp)) }
                if (shown) items(ps, { "$k|${it.id}" }) { p -> PersonRow(p, home.thread(p.id), { go("chat/${p.id}") }, home = home) }
            }
        }
        if (index) {
            val first = if (plain && birthdays.isNotEmpty()) 1 else 0; val keys = groups.keys.toList()
            Index(keys, Modifier.align(Alignment.TopEnd).padding(bottom = 88.dp)) { i -> scope.launch { state.scrollToItem(first + keys.take(i).sumOf { groups.getValue(it).size + 1 }) } }
        }
        }
    }
    if (grouping) PickDialog("通訊錄怎麼分組？", listOf("" to "姓氏") + fields.filter { it.value.size > 1 }.keys.map { it to it }, by, { grouping = false }) { v -> vm.set { it.copy(groupBy = v) }; grouping = false }
    if (more) AlertDialog(
        onDismissRequest = { more = false }, title = { Text("要符合哪些條件？") }, confirmButton = { TextButton({ more = false }) { Text("看 ${list.size} 人") } }, dismissButton = { TextButton({ picks = emptyList() }) { Text("全部清除") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                fields.forEach { (k, vs) ->
                    Text(k, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { vs.take(30).forEach { (v, n) -> val x = "$k=$v"; FilterChip(x in picks, { picks = if (x in picks) picks - x else picks + x }, { Text("$v $n") }) } }
                }
            }
        },
    )
}
private const val REST = "沒有填"

/** 右邊的快速索引：手指沿著滑，直接跳到那個姓。 */
@Composable
private fun Index(keys: List<String>, modifier: Modifier, jump: (Int) -> Unit) {
    var at by remember { mutableStateOf(-1) }; val c = MaterialTheme.colorScheme
    BoxWithConstraints(modifier.fillMaxHeight().padding(vertical = 8.dp)) {
        // 放不下就隔幾個寫一個，滑的時候還是每個都到得了
        val room = (maxHeight / (18.dp * LocalKm.current.fontScale)).toInt().coerceAtLeast(4); val step = (keys.size + room - 1) / room
        Column(
            Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(28.dp).background(c.surface.copy(alpha = .8f)).semantics { contentDescription = "快速索引" }.pointerInput(keys) {
                awaitEachGesture {
                    var p = awaitFirstDown(); do { val i = (p.position.y / size.height * keys.size).toInt().coerceIn(0, keys.lastIndex); if (i != at) { at = i; jump(i) }; p.consume(); p = awaitPointerEvent().changes.first() } while (p.pressed); at = -1
                }
            }, Arrangement.SpaceBetween, Alignment.CenterHorizontally,
        ) { keys.forEachIndexed { i, k -> if (i % step == 0) Text(k, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = c.primary, maxLines = 1) } }
        if (at >= 0) Surface(Modifier.align(Alignment.CenterEnd).padding(end = 44.dp), RoundedCornerShape(20.dp), c.primary, c.onPrimary) { Text(keys[at], Modifier.padding(24.dp, 14.dp), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold) }
    }
}

@Composable
fun PersonRow(p: Person, t: ChatThread?, onClick: () -> Unit, showCall: Boolean = true, home: HomeState? = null) {
    val call = rememberCaller()
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 64.dp).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Avatar(p.name, p.id, t?.rooms.orEmpty().map { it.id }, 46.dp, emoji = p.icon, stamp = t?.lastAt ?: 0)
        Column(Modifier.weight(1f)) {
            Text(p.name + home?.tail(p).orEmpty(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = (listOf(p.nick, p.job).filter { it.isNotEmpty() } + p.tagList.take(2)).joinToString("・")
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            home?.labels?.get(p.id)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            if (p.address.isNotBlank()) Text("📍 " + Words.road(p.address), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { t?.platforms?.take(3)?.forEach { PlatformTag(it) } }
        if (showCall && p.phone.isNotEmpty()) IconButton({ call(p) }) { Icon(Icons.Filled.Call, "打電話給 ${p.name}", tint = MaterialTheme.colorScheme.primary) }
    }
}
