package com.kamaje122.kmpeople.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kamaje122.kmpeople.core.Courier
import com.kamaje122.kmpeople.core.Matcher
import com.kamaje122.kmpeople.core.Media
import com.kamaje122.kmpeople.core.Phone
import com.kamaje122.kmpeople.core.Tel
import com.kamaje122.kmpeople.core.Words
import com.kamaje122.kmpeople.data.Kin
import com.kamaje122.kmpeople.data.MessageRow
import com.kamaje122.kmpeople.data.Person
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.maps.GoogleMaps
import com.kamaje122.kmpeople.maps.Here
import com.kamaje122.kmpeople.maps.MapsMcp
import com.kamaje122.kmpeople.maps.Route
import com.kamaje122.kmpeople.notion.NotionException
import com.kamaje122.kmpeople.notion.NotionParser
import com.kamaje122.kmpeople.ui.ChatThread
import com.kamaje122.kmpeople.ui.HomeState
import com.kamaje122.kmpeople.ui.MainViewModel
import com.kamaje122.kmpeople.ui.common.Avatar
import com.kamaje122.kmpeople.ui.common.BackButton
import com.kamaje122.kmpeople.ui.common.Block
import com.kamaje122.kmpeople.ui.common.ConfirmDialog
import com.kamaje122.kmpeople.ui.common.KmButton
import com.kamaje122.kmpeople.ui.common.PlatformTag
import com.kamaje122.kmpeople.ui.common.Tone
import com.kamaje122.kmpeople.ui.common.When
import com.kamaje122.kmpeople.ui.common.toast
import com.kamaje122.kmpeople.ui.theme.LocalKm
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val STRINGS = listSaver<List<String>, String>({ it }, { it })

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Page(title: String, back: () -> Unit, bottom: @Composable () -> Unit = {}, content: @Composable ColumnScope.() -> Unit) =
    Scaffold(topBar = { TopAppBar(title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }, navigationIcon = { BackButton(back) }) }, bottomBar = bottom) { pad -> Column(Modifier.fillMaxSize().padding(pad), content = content) }

/** 「❓是誰？」一個接一個：選好就跳下一位。 */
@Composable
fun WhoPage(vm: MainViewModel, go: (String) -> Unit, back: () -> Unit) {
    val home by vm.home.collectAsStateWithLifecycle(); var past by rememberSaveable(stateSaver = STRINGS) { mutableStateOf(emptyList()) }
    val left = home.threads.filter { it.unknown && it.key !in past }; val now = left.firstOrNull()
    if (now != null) key(now.key) { LinkScreen(vm, now.key, go, back, "還有 ${left.size} 個", { past = past + now.key }) { past = past + now.key } }
    else if (home.loaded) Page("這是誰？", back) { Empty("🎉", "都處理完了", if (home.threads.any { it.unknown }) "剛剛跳過的還在「❓是誰？」裡。" else ""); KmButton("回聊天列表", back, Modifier.align(Alignment.CenterHorizontally), tone = Tone.FILLED) }
}

/** 一次勾好哪些聊天室放在這個分類。 */
@Composable
fun FolderPage(vm: MainViewModel, name: String, back: () -> Unit) {
    val home by vm.home.collectAsStateWithLifecycle(); var q by rememberSaveable { mutableStateOf("") }; var groups by rememberSaveable { mutableStateOf(false) }; var rename by remember { mutableStateOf(false) }; var delete by remember { mutableStateOf(false) }
    fun change(to: String) { vm.set { s -> s.copy(folders = s.folders.map { if (it == name) to else it }.filter { it.isNotEmpty() }.distinct()) }; vm.km.marks.change { m -> m.mapValues { (_, v) -> if (v.folder == name) v.copy(folder = to) else v } }; back() }
    Page("🗂 $name", back) {
        SearchField(q, "找聊天室", Modifier.padding(16.dp, 4.dp)) { q = it }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { FilterChip(groups, { groups = !groups }, { Text("只看群組") }); FilterChip(false, { rename = true }, { Text("✏️ 改名") }); FilterChip(false, { delete = true }, { Text("🗑 刪掉分類") }) }
        val list = home.threads.filter { it.name.contains(q.trim(), true) && (!groups || it.isGroup) }
        LazyColumn(Modifier.fillMaxSize()) { items(list, { it.key }) { t -> CheckRow(t, home, t.mark.folder == name, if (t.mark.folder.isEmpty() || t.mark.folder == name) "" else "現在在「${t.mark.folder}」") { on -> vm.mark(t) { it.copy(folder = if (on) name else "") } } } }
    }
    if (rename) TextDialog("分類的名稱", "", name, "改名", { rename = false }) { change(it) }
    if (delete) ConfirmDialog("刪掉分類「$name」？", "只拿掉分類，聊天室和對話都還在。", "刪掉", { delete = false }) { change("") }
}

@Composable
private fun CheckRow(t: ChatThread, home: HomeState, on: Boolean, note: String, flip: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().clickable { flip(!on) }.heightIn(min = 60.dp).padding(16.dp, 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Checkbox(on, null, Modifier.semantics { contentDescription = t.name })
    Avatar(t.name, t.key, t.rooms.map { it.id }, 40.dp, emoji = t.person?.icon.orEmpty(), group = t.isGroup, stamp = t.lastAt)
    Column(Modifier.weight(1f)) {
        Text(t.name + home.tail(t.person), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val sub = note.ifEmpty { home.labels[t.key] ?: t.person?.tagList?.take(2)?.joinToString("・").orEmpty() }; if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    t.platforms.take(2).forEach { PlatformTag(it) }
}

/** 一間聊天室的照片、影片、文件、連結。 */
@Composable
fun FilesPage(vm: MainViewModel, id: String, go: (String) -> Unit, back: () -> Unit) {
    val ctx = LocalContext.current; val home by vm.home.collectAsStateWithLifecycle(); val m = vm.km.media
    val all by remember(id) { vm.filesAndLinks(id) }.collectAsStateWithLifecycle(emptyList()); var tab by rememberSaveable { mutableIntStateOf(0) }; var full by remember { mutableStateOf<MessageRow?>(null) }
    val files = all.filter { it.file.isNotEmpty() }; val pics = files.filter { Media.isPicture(it.file) }; val films = files.filter { Media.icon(it.file) == "🎬" }; val docs = files - pics.toSet() - films.toSet()
    val links = remember(all) { all.flatMap { r -> Words.links(r.text).map { r to it } }.distinctBy { it.second } }
    full?.let { x -> PictureDialog(x.file, x.fileName) { full = null } }
    Page("${home.thread(id)?.name.orEmpty()} 的檔案", back) {
        TabRow(tab) { listOf("照片 ${pics.size}", "影片 ${films.size}", "文件 ${docs.size}", "連結 ${links.size}").forEachIndexed { i, x -> Tab(tab == i, { tab = i }, text = { Text(x, maxLines = 1) }) } }
        val none = when (tab) { 0 -> pics; 1 -> films; 2 -> docs; else -> links }.isEmpty()
        if (none) Empty(listOf("🖼", "🎬", "📄", "🔗")[tab], "這裡還沒有${listOf("照片", "影片", "文件", "連結")[tab]}", "")
        else if (tab == 0) LazyVerticalGrid(GridCells.Adaptive(110.dp), Modifier.fillMaxSize().padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(pics, { it.id }) { r ->
                val b = picture(r.file, 400).first
                Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainer).clickable { full = r }, contentAlignment = Alignment.Center) { if (b != null) Image(b.asImageBitmap(), r.fileName.ifEmpty { "照片" }, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Text("🖼") }
            }
        } else LazyColumn(Modifier.fillMaxSize()) {
            if (tab == 3) items(links, { it.second }) { (r, u) -> Column(Modifier.fillMaxWidth().padding(16.dp, 6.dp)) { LinkCard(u, Modifier.fillMaxWidth()); Where(r) { go("chat/$id/${r.id}") } } }
            else items(if (tab == 1) films else docs, { it.id }) { r -> Column(Modifier.fillMaxWidth().clickable { if (!m.open(ctx, r.file, r.fileName)) toast(ctx, "沒有可以打開它的 App") }.padding(16.dp, 6.dp)) { MediaBox(r.file, r.fileName); Where(r) { go("chat/$id/${r.id}") } } }
        }
    }
}
@Composable
private fun Where(r: MessageRow, onClick: () -> Unit) = Row(Modifier.clickable(onClick = onClick).heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) { Text((if (r.out) "你" else r.sender) + "・${When.short(r.at)}　", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); Text("看那句對話 ›", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }

private val ROLES = listOf("媽媽", "爸爸", "阿嬤", "阿公", "監護人", "家長")

/** 幫學生加家長：先選稱呼，再選人。 */
@Composable
fun KinPage(vm: MainViewModel, id: String, back: () -> Unit) {
    val home by vm.home.collectAsStateWithLifecycle(); val p = home.byId[id]; var q by rememberSaveable { mutableStateOf("") }; var role by rememberSaveable { mutableStateOf(ROLES[0]) }
    if (p == null) return
    Page("${p.name} 的家長", back) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { ROLES.forEach { FilterChip(role == it, { role = it }, { Text(it) }) } }
        Text("通訊錄裡哪一位是「${p.name}的$role」？", Modifier.padding(16.dp, 8.dp), fontWeight = FontWeight.Bold)
        SearchField(q, "找名字、電話", Modifier.padding(16.dp, 4.dp)) { q = it }
        LazyColumn(Modifier.fillMaxSize()) {
            val list = home.contacts.filter { it.id != id && it.matches(q) }
            items(list, { it.id }) { x -> PersonRow(x, home.thread(x.id), { vm.mark(home.thread(id)!!) { it.copy(kin = it.kin.filter { k -> k.id != x.id } + Kin(x.id, role)) }; back() }, false, home) }
            if (list.isEmpty()) item { Empty("🔍", "找不到", "家長要先在通訊錄裡") }
        }
    }
}

/** 同一句話傳給多位：勾人 → 打一次字 → 一位一位送。 */
@Composable
fun BatchPage(vm: MainViewModel, back: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val home by vm.home.collectAsStateWithLifecycle(); val folders = LocalKm.current.folders
    var picked by rememberSaveable(stateSaver = STRINGS) { mutableStateOf(emptyList()) }; var text by rememberSaveable { mutableStateOf("") }; var q by rememberSaveable { mutableStateOf("") }
    var at by rememberSaveable { mutableIntStateOf(-1) }; var opened by rememberSaveable { mutableStateOf(false) }; var sent by rememberSaveable { mutableIntStateOf(0) }; var busy by remember { mutableStateOf(false) }
    val everyone = remember(home) { val done = home.threads.map { it.key }.toSet(); home.threads.filter { !it.unknown || it.chats.isNotEmpty() } + home.contacts.filter { it.id !in done }.mapNotNull { home.thread(it.id) } }
    val pick: (List<String>) -> Unit = { l -> picked = if (picked.containsAll(l)) picked - l.toSet() else (picked + l).distinct() }
    BackHandler(at >= 0) { at = -1 }
    if (at < 0) Page("📣 傳給多位", back, {
        Surface(shadowElevation = 8.dp) { Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(16.dp, 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), placeholder = { Text("要說的話，打一次就好") }, maxLines = 5)
            KmButton(if (picked.isEmpty()) "先勾要傳給誰" else "開始，一共 ${picked.size} 位", { at = 0; opened = false; sent = 0 }, Modifier.fillMaxWidth(), tone = Tone.FILLED, enabled = picked.isNotEmpty() && text.isNotBlank())
        } }
    }) {
        SearchField(q, "找人", Modifier.padding(16.dp, 4.dp)) { q = it }
        val tags = remember(home.contacts) { home.contacts.flatMap { it.tagList }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(15).map { it.key } }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            fun chip(ids: List<String>) = ids.isNotEmpty() && picked.containsAll(ids)
            folders.forEach { f -> val l = everyone.filter { it.mark.folder == f }.map { it.key }; FilterChip(chip(l), { pick(l) }, { Text("🗂 $f 全選") }) }
            val parents = home.labels.keys.toList(); if (parents.isNotEmpty()) FilterChip(chip(parents), { pick(parents) }, { Text("👪 家長全選") })
            tags.forEach { g -> val l = everyone.filter { t -> t.person?.tagList?.contains(g) == true }.map { it.key }; FilterChip(chip(l), { pick(l) }, { Text("$g 全選") }) }
        }
        LazyColumn(Modifier.fillMaxSize()) { items(everyone.filter { t -> q.isBlank() || t.person?.matches(q) ?: t.name.contains(q.trim(), true) }, { it.key }) { t -> CheckRow(t, home, t.key in picked, "") { pick(listOf(t.key)) } } }
    } else Page("📣 ${minOf(at + 1, picked.size)}／${picked.size}", { at = -1 }) {
        val t = picked.getOrNull(at)?.let { home.thread(it) }
        fun next(ok: Boolean) { if (ok) sent++; opened = false; at++ }
        if (at >= picked.size) { Empty("🎉", "都走完了", "送出 $sent 位" + if (sent < picked.size) "，跳過 ${picked.size - sent} 位" else ""); KmButton("完成", back, Modifier.align(Alignment.CenterHorizontally), tone = Tone.FILLED); return@Page }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
            if (t == null) { Text("這個人已經不在了"); KmButton("下一位", { next(false) }); return@Column }
            Avatar(t.name, t.key, t.rooms.map { it.id }, 88.dp, emoji = t.person?.icon.orEmpty(), group = t.isGroup, stamp = t.lastAt)
            Text(t.name + home.tail(t.person), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold); home.labels[t.key]?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.primaryContainer) { Text(text, Modifier.padding(16.dp, 12.dp)) }
            val direct = Courier.direct(ctx, t); val where = Courier.room(ctx, t)?.let { t.label(it) } ?: Courier.way(t)?.label
            if (where == null) { Text("還沒有他的任何帳號"); KmButton("跳過", { next(false) }, Modifier.fillMaxWidth(), tone = Tone.FILLED); return@Column }
            if (!opened) {
                Text(if (direct) "按一下直接送出" else "會複製文字、打開 $where，貼上送出後回來", color = MaterialTheme.colorScheme.onSurfaceVariant)
                KmButton(if (direct) "送出（$where）" else "複製並打開 $where", { busy = true; scope.launch(Dispatchers.Main) { val ok = Courier.send(ctx, t, Courier.room(ctx, t), text); busy = false; if (ok) next(true) else if (!direct) opened = true } }, Modifier.fillMaxWidth(), "✉️", Tone.FILLED, !busy)
            } else KmButton("已經送出，下一位", { next(true) }, Modifier.fillMaxWidth(), "✅", Tone.FILLED)
            KmButton("跳過他", { next(false) }, Modifier.fillMaxWidth(), tone = Tone.OUTLINE)
        }
    }
}

/** 今天路線：勾客戶，排成一條，看每段車程。 */
@Composable
fun RoutePage(vm: MainViewModel, go: (String) -> Unit, back: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val home by vm.home.collectAsStateWithLifecycle(); val maps = remember { GoogleMaps(ctx) }
    var stops by rememberSaveable(stateSaver = STRINGS) { mutableStateOf(emptyList()) }; var found by remember { mutableStateOf(emptyList<String>() to emptyList<MapsMcp.Way>()) }; val legs = if (found.first == stops) found.second else emptyList(); var q by rememberSaveable { mutableStateOf("") }; var show by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }; var why by remember { mutableStateOf("") }
    val people = home.contacts.filter { it.address.isNotBlank() }; val chosen = stops.mapNotNull { home.byId[it] }
    fun run(auto: Boolean) {
        busy = true; why = ""
        scope.launch(Dispatchers.Main) {
            try {
                val from = if (maps.from.trim() == GoogleMaps.HERE) Here.find(ctx) ?: throw MapsMcp.Failure("抓不到現在的位置，請打開手機定位。") else maps.from
                val list = chosen
                val (order, ways) = withContext(Dispatchers.IO) {
                    if (auto) Route.nearest(null as Person?, list) { a, b -> maps.way(a?.address ?: from, b!!.address, maps.mode) }.let { (o, w) -> o.map { it!!.id } to w }
                    else list.map { it.id } to list.mapIndexed { i, p -> maps.way(if (i == 0) from else list[i - 1].address, p.address, maps.mode) }
                }
                stops = order; found = order to ways
            } catch (e: CancellationException) { throw e } catch (e: Exception) { why = (e as? MapsMcp.Failure)?.message ?: "查不到，請再試一次。" }
            busy = false
        }
    }
    var wants by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (Here.allowed(ctx)) run(wants) else why = "沒有定位權限。到某個人的「去找他」改填出發地也可以。" }
    fun start(auto: Boolean) { wants = auto; if (maps.from.trim() == GoogleMaps.HERE && !Here.allowed(ctx)) ask.launch(Here.PERMISSIONS.toTypedArray()) else run(auto) }
    BackHandler(show) { show = false }
    if (!show) Page("🛣 今天路線", back, { Surface(shadowElevation = 8.dp) { KmButton(if (stops.isEmpty()) "先勾今天要去誰那裡" else "排這 ${stops.size} 站", { show = true }, Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp, 10.dp), tone = Tone.FILLED, enabled = stops.isNotEmpty()) } }) {
        SearchField(q, "找名字或路名", Modifier.padding(16.dp, 4.dp)) { q = it }
        LazyColumn(Modifier.fillMaxSize()) {
            items(people.filter { it.matches(q) }, { it.id }) { p -> CheckRow(home.thread(p.id)!!, home, p.id in stops, "📍 " + Words.road(p.address)) { on -> stops = if (on) stops + p.id else stops - p.id } }
            if (people.isEmpty()) item { Empty("📍", "通訊錄裡還沒有人填地址", "到個人資料 →「編輯資料」填地址") }
        }
    } else Page("🛣 今天路線", { show = false }) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item { Text("🏁 從${maps.from}出發・${maps.mode.text}", fontWeight = FontWeight.Bold) }
            itemsIndexed(chosen, { _, p -> p.id }) { i, p ->
                Column {
                    legs.getOrNull(i)?.let { Text("　⬇️ ${it.minutes} 分鐘・${"%.1f".format(it.meters / 1000.0)} 公里", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold) }
                    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                        Row(Modifier.fillMaxWidth().padding(14.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(MapsMcp.number(i), style = MaterialTheme.typography.titleLarge)
                            Column(Modifier.weight(1f).clickable { go("profile/${p.id}") }.padding(horizontal = 12.dp)) { Text(p.name, fontWeight = FontWeight.Bold); Text(Words.road(p.address), style = MaterialTheme.typography.bodySmall, maxLines = 2) }
                            IconButton({ stops = stops.toMutableList().apply { add(i - 1, removeAt(i)) } }, enabled = i > 0 && !busy) { Text("⬆️", Modifier.semantics { contentDescription = "${p.name} 往前" }) }
                            IconButton({ stops = stops.toMutableList().apply { add(i + 1, removeAt(i)) } }, enabled = i < stops.lastIndex && !busy) { Text("⬇️", Modifier.semantics { contentDescription = "${p.name} 往後" }) }
                        }
                    }
                }
            }
            item {
                Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (legs.isNotEmpty()) Text("全部開車時間 ${legs.sumOf { it.minutes }} 分鐘・${"%.1f".format(legs.sumOf { it.meters } / 1000.0)} 公里".replace("開車", maps.mode.text), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    if (busy) Text("正在查車程…"); if (why.isNotEmpty()) Text("⚠️ $why", color = MaterialTheme.colorScheme.error)
                    if (maps.isReady) {
                        if (stops.size in 2..Route.MAX_AUTO) KmButton("幫我排最順的順序（查 ${Route.asks(stops.size)} 次）", { start(true) }, Modifier.fillMaxWidth(), "✨", Tone.FILLED, !busy)
                        KmButton("照這個順序查車程（查 ${stops.size} 次）", { start(false) }, Modifier.fillMaxWidth(), "🔍", enabled = !busy); Text(maps.usage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else { Text("要看每段車程，先貼上你自己的免費 Google 地圖金鑰。", color = MaterialTheme.colorScheme.onSurfaceVariant); KmButton("設定 Google 地圖", { go("settings/maps") }, Modifier.fillMaxWidth(), "🔑") }
                    if (chosen.isNotEmpty()) KmButton("用 Google 地圖導航", { Phone.view(ctx, Route.link(maps.from, chosen.map { it.address }, maps.mode)) }, Modifier.fillMaxWidth(), "🧭", Tone.OUTLINE)
                }
            }
        }
    }
}

/** 檢查資料：重複的人、同一支電話、號碼怪怪的、沒有電話。 */
class Findings(val twins: List<List<Person>>, val shared: List<Pair<String, List<Person>>>, val odd: List<Pair<Person, String>>, val none: List<Person>) {
    val count get() = twins.size + shared.size + odd.size + none.size

    companion object {
        fun of(people: List<Person>): Findings {
            fun Person.numbers() = accounts(Platform.SMS).flatMap(Tel::all).distinct()
            val byNumber = people.flatMap { p -> p.numbers().map { it to p } }.groupBy({ it.first }, { it.second }).filterValues { it.size > 1 }
            val twins = byNumber.values.flatMap { l -> l.groupBy { Matcher.clean(it.name) }.values.filter { it.size > 1 } }.distinctBy { l -> l.map { it.id }.toSet() }
            val shared = byNumber.toList().filter { (_, l) -> l.distinctBy { Matcher.clean(it.name) }.size > 1 }
            return Findings(twins, shared, people.mapNotNull { p -> p.accounts(Platform.SMS).firstNotNullOfOrNull { n -> Tel.odd(n)?.let { "$n　$it" } }?.let { p to it } }, people.filter { it.accounts(Platform.SMS).isEmpty() })
        }
    }
}

@Composable
fun CheckPage(vm: MainViewModel, go: (String) -> Unit, back: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val home by vm.home.collectAsStateWithLifecycle(); val f = remember(home.contacts) { Findings.of(home.contacts) }
    var merge by remember { mutableStateOf<Pair<Person, Person>?>(null) }; var busy by remember { mutableStateOf(false) }; val soft = MaterialTheme.colorScheme.onSurfaceVariant
    Page("🩺 檢查資料", back) {
        if (home.loaded && f.count == 0) { Empty("✅", "資料都很完整", "沒有重複的人，電話也都看起來沒問題。"); return@Page }
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(f.twins, { l -> "t" + l.joinToString { it.id } }) { l ->
                Block("👯 重複的人：${l[0].name}") {
                    l.forEach { p ->
                        val filled = NotionParser.fromJson(p.fields).filter { it.value.isNotEmpty() }
                        Text("📞 ${p.phone}" + if (p.editedAt.isEmpty()) "" else "　最後修改 ${p.editedAt.take(10)}", fontWeight = FontWeight.Medium)
                        Text((listOfNotNull(p.email.ifEmpty { null }, p.birthday.ifEmpty { null }, p.address.ifEmpty { null }) + p.tagList + filled.take(4).map { "${it.name}：${it.value.take(20)}" }).joinToString("・").ifEmpty { "其他都沒填" }, style = MaterialTheme.typography.bodySmall, color = soft)
                        Text("聊天室 ${home.thread(p.id)?.rooms.orEmpty().size} 間", style = MaterialTheme.typography.bodySmall, color = soft)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            KmButton("留這一筆", { merge = p to l.first { it.id != p.id } }, tone = Tone.FILLED, enabled = !busy); KmButton("看資料", { go("profile/${p.id}") }, tone = Tone.OUTLINE)
                        }
                    }
                }
            }
            if (f.shared.isNotEmpty()) item { Block("☎️ 兩個人用同一支電話") { f.shared.forEach { (n, l) -> Text(n, fontWeight = FontWeight.Bold); l.forEach { p -> Fix(p, "") { go("profile/${p.id}") } } } } }
            if (f.odd.isNotEmpty()) item { Block("🔢 號碼怪怪的") { f.odd.forEach { (p, w) -> Fix(p, w) { go("profile/${p.id}") } } } }
            if (f.none.isNotEmpty()) item { Block("📵 沒有電話（${f.none.size} 人）") { f.none.forEach { p -> Fix(p, "") { go("profile/${p.id}") } } } }
            item { Box(Modifier.padding(16.dp)) }
        }
    }
    merge?.let { (keep, drop) ->
        val add by produceState<List<String>?>(null, keep.id, drop.id) { value = withContext(Dispatchers.IO) { runCatching { vm.km.editor.missing(keep.id, drop.id) }.getOrNull() } ?: listOf("\n") }
        AlertDialog(
            onDismissRequest = { if (!busy) merge = null }, title = { Text("只留這一筆「${keep.name}」？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val l = add
                    if (l == null) Text("正在比對 Notion 上的兩筆…") else if (l == listOf("\n")) Text("⚠️ 現在讀不到 Notion，請檢查網路後再試。", color = MaterialTheme.colorScheme.error)
                    else { if (l.isNotEmpty()) Text("📝 這些格子是空的，會先從另一筆補過來：${l.joinToString("、")}"); Text("💬 另一筆的聊天室會移到這一筆。"); Text("🗑 另一筆會丟進 Notion 的垃圾桶，30 天內可以在 Notion 救回來。") }
                    if (busy) Text("處理中…")
                }
            },
            confirmButton = {
                TextButton(enabled = !busy && add != null && add != listOf("\n"), onClick = {
                    busy = true
                    scope.launch(Dispatchers.Main) {
                        val why = withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { try { vm.km.editor.merge(keep.id, drop.id); null } catch (e: Exception) { (e as? NotionException)?.message ?: "Notion 上的資料剛剛被改過，請再試一次" } }
                        busy = false; merge = null; toast(ctx, why ?: "✅ 只留一筆了")
                    }
                }) { Text("留這一筆") }
            },
            dismissButton = { TextButton({ merge = null }, enabled = !busy) { Text("取消") } },
        )
    }
}
@Composable
private fun Fix(p: Person, note: String, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) { Text(p.name); if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    Text("去補 ›", color = MaterialTheme.colorScheme.primary)
}
