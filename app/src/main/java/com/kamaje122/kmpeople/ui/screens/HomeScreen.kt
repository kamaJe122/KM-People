package com.kamaje122.kmpeople.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import com.kamaje122.kmpeople.ui.common.TextAndButtons
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kamaje122.kmpeople.R
import com.kamaje122.kmpeople.core.Cloud
import com.kamaje122.kmpeople.core.Phone
import com.kamaje122.kmpeople.core.Query
import com.kamaje122.kmpeople.ui.common.toast
import androidx.compose.foundation.verticalScroll
import com.kamaje122.kmpeople.core.RealmOpener
import com.kamaje122.kmpeople.core.Recorder
import com.kamaje122.kmpeople.core.SyncState
import com.kamaje122.kmpeople.data.MessageRow
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.ui.ChatThread
import com.kamaje122.kmpeople.ui.HomeState
import com.kamaje122.kmpeople.ui.MainViewModel
import com.kamaje122.kmpeople.ui.common.Avatar
import com.kamaje122.kmpeople.ui.common.ConfirmDialog
import com.kamaje122.kmpeople.ui.common.KmButton
import com.kamaje122.kmpeople.ui.common.PlatformTag
import com.kamaje122.kmpeople.ui.common.Tone
import com.kamaje122.kmpeople.ui.common.When
import com.kamaje122.kmpeople.ui.theme.LocalKm
import com.kamaje122.kmpeople.update.UpdateState
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(vm: MainViewModel, go: (String) -> Unit) {
    val tab by vm.tab.collectAsStateWithLifecycle()
    BackHandler(tab != 0) { vm.tab.value = 0 }
    val home by vm.home.collectAsStateWithLifecycle()
    val update by vm.updateState.collectAsStateWithLifecycle()
    val unread = home.threads.sumOf { it.unread }
    val s = LocalKm.current
    Scaffold(
        floatingActionButton = { if (tab == 1 && s.notionDb.isNotEmpty()) ExtendedFloatingActionButton({ go("new") }) { Text("➕ 新增聯絡人", fontWeight = FontWeight.Bold) } },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                @Composable
                fun item(i: Int, label: String, badge: String?, icon: ImageVector) = NavigationBarItem(
                    selected = tab == i, onClick = { vm.tab.value = i }, label = { Text(label) },
                    icon = { BadgedBox({ if (badge != null) Badge { Text(badge) } }) { Icon(icon, null) } },
                )
                item(0, "聊天", if (unread > 0) (if (unread > 99) "99+" else "$unread") else null, ImageVector.vectorResource(R.drawable.ic_chat))
                item(1, "通訊錄", null, Icons.Filled.Person)
                item(2, "設定", if (Cloud.trouble(s)) "!" else if (update is UpdateState.Available) "新" else null, Icons.Filled.Settings)
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(bottom = pad.calculateBottomPadding())) {
            when (tab) {
                1 -> PeopleTab(vm, home, go)
                2 -> SettingsOverview(vm, go)
                else -> ChatsTab(vm, home, go)
            }
        }
    }
}

private enum class Pick(val label: String) { ALL("全部"), UNREAD("未讀"), WAIT("等我回"), HIDDEN("收起來"), WHO("❓是誰？"), GROUP("群組") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatsTab(vm: MainViewModel, home: HomeState, go: (String) -> Unit) {
    val ctx = LocalContext.current
    var pick by rememberSaveable { mutableStateOf(Pick.ALL.name) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var q by rememberSaveable { mutableStateOf("") }
    BackHandler(searching) { searching = false; q = "" }
    var menu by remember { mutableStateOf<ChatThread?>(null) }
    var access by remember { mutableStateOf(Phone.hasAccess(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { access = Phone.hasAccess(ctx) }

    // 只有貼文互動、又不知道是誰的，不要塞滿主列表
    val who = home.threads.filter { it.unknown }
    val all = home.threads.filter { t -> !(t.unknown && t.rooms.all(Recorder::isActivity)) }
    val (tucked, main) = all.partition { it.hidden }; val s = LocalKm.current
    val waits by vm.waits.collectAsStateWithLifecycle(); var folder by rememberSaveable { mutableStateOf("") }; var newFolder by remember { mutableStateOf(false) }
    if (folder.isNotEmpty() && folder !in s.folders) folder = ""
    val list = when (pick) {
        Pick.ALL.name -> main; Pick.UNREAD.name -> main.filter { it.unread > 0 }; Pick.HIDDEN.name -> tucked
        Pick.WAIT.name -> main.filter { it.waiting }.sortedBy { waits[it.key] ?: it.lastAt }
        Pick.WHO.name -> who; Pick.GROUP.name -> main.filter { it.isGroup }
        else -> main.filter { t -> t.platforms.any { it.id == pick } }
    }.let { l -> if (folder.isEmpty()) l else l.filter { it.mark.folder == folder } }
    val query = remember(q) { Query.of(q) }
    val hits by produceState<List<MessageRow>>(emptyList(), q) { value = if (q.isBlank()) emptyList() else { delay(250); vm.search(query) } }
    val files by produceState<List<MessageRow>>(emptyList(), q) { value = if (query.words.isEmpty() || query.filtered) emptyList() else { delay(250); vm.searchFiles(query.words) } }
    val realms by vm.km.realms.state.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                if (searching) SearchField(q, "找人，或找一句說過的話") { q = it }
                else Text("聊天", fontWeight = FontWeight.Bold)
            },
            actions = {
                if (!searching) TextButton({ go("realms") }) { Text("🌐 領域" + if (realms.isEmpty()) "" else " ${realms.size}", fontWeight = FontWeight.Bold) }
                IconButton({ searching = !searching; q = "" }) { Icon(if (searching) Icons.Filled.Clear else Icons.Filled.Search, if (searching) "關閉搜尋" else "搜尋") }
            },
        )
        if (!searching) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val chip: @Composable (String, String) -> Unit = { id, label -> FilterChip(pick == id, { pick = if (pick == id) Pick.ALL.name else id }, { Text(label) }) }
            chip(Pick.ALL.name, "全部"); chip(Pick.UNREAD.name, "未讀")
            main.count { it.waiting }.let { if (it > 0 || pick == Pick.WAIT.name) chip(Pick.WAIT.name, "⏳ 等我回 $it") }
            if (who.isNotEmpty()) chip(Pick.WHO.name, "❓是誰？ ${who.size}")
            Platform.entries.filter { p -> main.any { p in it.platforms } }.forEach { chip(it.id, it.label) }
            if (main.any { it.isGroup }) chip(Pick.GROUP.name, "群組")
            if (tucked.isNotEmpty() || pick == Pick.HIDDEN.name) chip(Pick.HIDDEN.name, "📥 收起來 ${tucked.size}")
            if (s.folders.isEmpty()) FilterChip(false, { newFolder = true }, { Text("➕ 分類") })
        }
        if (!searching && s.folders.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            s.folders.forEach { f -> FilterChip(folder == f, { folder = if (folder == f) "" else f }, { Text("🗂 $f ${all.count { it.mark.folder == f }}") }) }
            FilterChip(false, { newFolder = true }, { Text("➕ 分類") })
        }
        LazyColumn(Modifier.fillMaxSize()) {
            if (!searching) item("notice") { Notices(vm, access, go) }
            if (searching && q.isBlank()) item("saved") {
                Column(Modifier.padding(16.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (s.searches.isNotEmpty()) { Text("⭐ 常用搜尋", fontWeight = FontWeight.Bold); s.searches.forEach { x ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainer).clickable { q = x }.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(x, Modifier.weight(1f)); IconButton({ vm.set { it.copy(searches = it.searches - x) } }) { Icon(Icons.Filled.Clear, "拿掉「$x」") }
                        }
                    } }
                    Text("可以一次打好幾個條件", fontWeight = FontWeight.Bold)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("from:小美" to "from:", "platform:line" to "platform:line ", When.date(System.currentTimeMillis()).let { "${it.year}/${it.monthValue}" }.let { it to "$it " }).forEach { (show, put) -> FilterChip(false, { q = put }, { Text(show) }) }
                    }
                    Text("例如「from:小美 platform:line 2026/12 報價」：只找小美在 LINE、2026 年 12 月說過的報價。檔名也找得到。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (searching && q.isNotBlank()) {
                item("save") {
                    Row(Modifier.fillMaxWidth().padding(16.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(query.said.let { if (it.isEmpty()) "" else "只找：$it" }, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                        val kept = q.trim() in s.searches; TextButton({ vm.set { it.copy(searches = if (kept) it.searches - q.trim() else it.searches + q.trim()) } }) { Text(if (kept) "⭐ 已留下" else "☆ 留下這個搜尋") }
                    }
                }
                val people = if (query.filtered || query.words.isEmpty()) emptyList() else home.contacts.filter { it.matches(query.words) }.take(20)
                if (people.isNotEmpty()) item { Heading("人") }
                items(people, { "p" + it.id }) { p -> PersonRow(p, home.thread(p.id), { go("chat/${p.id}") }, home = home) }
                if (files.isNotEmpty()) item { Heading("📄 檔案") }
                items(files, { "f" + it.id }) { m -> home.threads.firstOrNull { t -> t.rooms.any { it.id == m.roomId } }?.let { t -> HitRow(t, m) { go("chat/${t.key}/${m.id}") } } }
                if (hits.isNotEmpty()) item { Heading("對話內容") }
                items(hits, { "m" + it.id }) { m ->
                    val t = home.threads.firstOrNull { t -> t.rooms.any { it.id == m.roomId } }
                    if (t != null) HitRow(t, m) { go("chat/${t.key}/${m.id}") }
                }
                if (people.isEmpty() && hits.isEmpty() && files.isEmpty()) item { Empty("🔍", "找不到「$q」", "換個字試試看") }
            } else if (!searching) {
                if (home.loaded && list.isEmpty()) item {
                    if (pick != Pick.ALL.name) Empty("🫧", "這裡沒有聊天室", "")
                    else Empty("💬", "還沒有收到訊息", if (access) "有人用 ${Platform.names}傳訊息給你時，會自動出現在這裡。\n也可以先到「通訊錄」點一個人看看。" else "先打開「讀取通知」，訊息才進得來。")
                }
                if (pick == Pick.WHO.name && list.isNotEmpty()) item { Text("這些名字和通訊錄對不起來。點進去，選「這是誰」就好，只要選一次。", Modifier.padding(16.dp, 12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (pick == Pick.WHO.name && list.size > 1) item { KmButton("一個接一個處理", { go("who") }, Modifier.fillMaxWidth().padding(16.dp, 0.dp, 16.dp, 8.dp), "⏩", Tone.FILLED) }
                if (pick == Pick.WAIT.name && list.isNotEmpty()) item { Text("最後一句是對方說的，等最久的在最上面。往右滑 = 不用回了。" + if (s.beeper) "" else "在 LINE 裡自己回的這裡看不到，也用往右滑拿掉。", Modifier.padding(16.dp, 12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (folder.isNotEmpty()) item { KmButton("選哪些聊天室放在「$folder」", { go("folder/$folder") }, Modifier.fillMaxWidth().padding(16.dp, 8.dp), "🗂", Tone.OUTLINE) }
                items(list, { it.key }) { t ->
                    fun done() = vm.mark(t) { it.copy(done = t.lastAt) }
                    SwipeRow(if (t.hidden) "📤 放回來" else "📥 收起來", { val was = t.hidden; vm.mark(t) { it.copy(hidden = if (was) 0 else t.lastAt) }; if (!was) toast(ctx, "收起來了，${t.name} 再傳訊息就會出現") }, "✅ 不用回了", if (pick == Pick.WAIT.name) ::done else null) {
                        ThreadRow(t, home, if (pick == Pick.WAIT.name) waits[t.key] ?: t.lastAt else 0, { go("chat/${t.key}") }) { menu = t }
                    }
                }
            }
        }
    }
    if (newFolder) TextDialog("新的分類", "例如：廠商", "", "新增", { newFolder = false }, picks = listOf("客人", "廠商", "員工", "家人", "專案 A", "專案 B") - s.folders.toSet()) { f -> newFolder = false; vm.set { if (f in it.folders) it else it.copy(folders = it.folders + f) }; go("folder/$f") }
    menu?.let { t -> ThreadMenu(vm, t, go) { menu = null } }
}

/** 需要處理的事放最上面，一次只顯示真的有問題的。 */
@Composable
private fun Notices(vm: MainViewModel, access: Boolean, go: (String) -> Unit) {
    val ctx = LocalContext.current; val s = LocalKm.current
    val sync by vm.syncState.collectAsStateWithLifecycle()
    Column(Modifier.padding(12.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!access) Notice("🔕", "還不能讀取通知", "沒有打開的話，訊息不會記錄下來", "打開") { Phone.openAccess(ctx) }
        if (s.notionDb.isEmpty()) Notice("📇", "還沒連接 Notion 通訊錄", "連上之後，每個人的電話和資料才會出現", "連接") { go("setup/1") }
        (sync as? SyncState.Failed)?.let { f -> Notice("⚠️", "通訊錄沒有更新", f.message, if (f.badToken) "重新連接" else "再試一次") { if (f.badToken) go("setup/1") else vm.syncNow() } }
    }
}

@Composable
private fun Notice(icon: String, title: String, body: String, action: String, onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer) {
        TextAndButtons(Modifier.padding(14.dp, 10.dp), {
            Text(icon, style = MaterialTheme.typography.headlineSmall)
            Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.Bold); Text(body, style = MaterialTheme.typography.bodySmall) }
        }) {
            KmButton(action, onClick, tone = Tone.FILLED)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ThreadRow(t: ChatThread, home: HomeState, since: Long, onClick: () -> Unit, onLong: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().background(if (t.pinned) c.surfaceContainerLow else c.surface).combinedClickable(onClick = onClick, onLongClick = onLong, onLongClickLabel = "更多").heightIn(min = 76.dp).padding(16.dp, 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Avatar(t.name, t.key, t.rooms.sortedByDescending { it.lastAt }.map { it.id }, 54.dp, emoji = t.person?.icon.orEmpty(), group = t.isGroup, stamp = t.lastAt, badge = t.lastPlatform)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text((if (t.pinned) "📌 " else "") + (if (t.mark.vip) "⭐ " else "") + (if (t.mark.warn.isNotEmpty()) "⚠️ " else "") + t.name + home.tail(t.person), Modifier.weight(1f, false), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (t.unknown) { Spacer(Modifier.width(6.dp)); Text("❓", style = MaterialTheme.typography.labelMedium) }
            }
            home.labels[t.key]?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = c.primary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Text((if (t.lastOut) "你：" else "") + t.lastText.replace('\n', ' '), style = MaterialTheme.typography.bodyMedium, color = if (t.unread > 0) c.onSurface else c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (since > 0) { val ms = System.currentTimeMillis() - since; Text(When.waited(ms), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = if (ms > 86_400_000L) c.error else c.onSurfaceVariant) }
            else Text(When.short(t.lastAt), style = MaterialTheme.typography.labelMedium, color = if (t.unread > 0) c.primary else c.onSurfaceVariant)
            if (t.unread > 0) Box(Modifier.clip(CircleShape).background(c.primary).heightIn(min = 22.dp).padding(horizontal = 7.dp, vertical = 2.dp), contentAlignment = Alignment.Center) { Text(if (t.unread > 99) "99+" else "${t.unread}", color = c.onPrimary, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold) }
            else Spacer(Modifier.size(22.dp))
        }
    }
}

@Composable
private fun HitRow(t: ChatThread, m: MessageRow, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp, 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Text(t.name, fontWeight = FontWeight.Bold); Platform.of(m.platform)?.let { PlatformTag(it) } }
            Text((if (m.out) "你：" else if (m.isGroup) "${m.sender}：" else "") + m.text + (if (m.fileName.isNotEmpty() && m.fileName !in m.text) " ${m.fileName}" else ""), maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(When.short(m.at), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ThreadMenu(vm: MainViewModel, t: ChatThread, go: (String) -> Unit, onClose: () -> Unit) {
    var delete by remember { mutableStateOf(false) }; var folder by remember { mutableStateOf(false) }
    var realm by remember { mutableStateOf(false) }; var openPlatform by remember { mutableStateOf(false) }
    if (folder) FolderDialog(vm, t, onClose)
    else if (realm) PutInRealmDialog(vm, t, go, onClose)
    else if (openPlatform) OpenPlatformDialog(vm, t, onClose)
    else if (delete) ConfirmDialog("刪除「${t.name}」的對話？", "只刪這支手機裡的紀錄，${t.platforms.joinToString("、") { it.label }} 裡的訊息和 Notion 都不受影響。刪掉後救不回來。", "刪除", onClose) { vm.deleteChat(t); onClose() }
    else AlertDialog(
        onDismissRequest = onClose, title = { Text(t.name) }, confirmButton = { TextButton(onClose) { Text("關閉") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                KmButton(if (t.pinned) "取消置頂" else "置頂", { vm.pin(t); onClose() }, Modifier.fillMaxWidth(), "📌")
                if (t.unread > 0) KmButton("標成已讀", { vm.read(t); onClose() }, Modifier.fillMaxWidth(), "✅")
                if (t.waiting) KmButton("不用回了", { vm.mark(t) { it.copy(done = t.lastAt) }; onClose() }, Modifier.fillMaxWidth(), "⏳")
                KmButton(if (t.hidden) "放回列表" else "收起來", { val was = t.hidden; vm.mark(t) { it.copy(hidden = if (was) 0 else t.lastAt) }; onClose() }, Modifier.fillMaxWidth(), "📥")
                KmButton("放進領域", { realm = true }, Modifier.fillMaxWidth(), "🌐")
                KmButton("預設開啟：${RealmOpener.target(t).label}", { openPlatform = true }, Modifier.fillMaxWidth(), "🚀")
                KmButton(if (t.mark.folder.isEmpty()) "放進分類" else "分類：${t.mark.folder}", { folder = true }, Modifier.fillMaxWidth(), "🗂")
                if (t.person != null) KmButton("看個人資料", { onClose(); go("profile/${t.key}") }, Modifier.fillMaxWidth(), "👤")
                if (t.unknown) KmButton("這是誰？", { onClose(); go("link/${t.key}") }, Modifier.fillMaxWidth(), "❓")
                KmButton("刪除對話紀錄", { delete = true }, Modifier.fillMaxWidth(), "🗑", Tone.DANGER)
            }
        },
    )
}

@Composable
fun SearchField(q: String, hint: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) = TextField(
    q, onChange, modifier.fillMaxWidth(), placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) }, singleLine = true, shape = RoundedCornerShape(24.dp),
    leadingIcon = { Icon(Icons.Filled.Search, null) }, trailingIcon = if (q.isEmpty()) null else ({ IconButton({ onChange("") }) { Icon(Icons.Filled.Clear, "清除") } }),
    colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent),
)

@Composable
fun Heading(t: String, modifier: Modifier = Modifier) = Text(t, modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(16.dp, 8.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)

@Composable
fun Empty(icon: String, title: String, body: String) = Column(Modifier.fillMaxWidth().padding(32.dp, 56.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(icon, style = MaterialTheme.typography.displayMedium)
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    if (body.isNotEmpty()) Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
}
