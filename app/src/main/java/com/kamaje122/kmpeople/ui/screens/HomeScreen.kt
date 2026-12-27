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

private enum class Pick(val label: String) { ALL("全部"), UNREAD("未讀"), WHO("❓是誰？"), GROUP("群組") }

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
    val main = home.threads.filter { t -> !(t.unknown && t.rooms.all(Recorder::isActivity)) }
    val list = when (pick) {
        Pick.ALL.name -> main; Pick.UNREAD.name -> main.filter { it.unread > 0 }; Pick.WHO.name -> who; Pick.GROUP.name -> main.filter { it.isGroup }
        else -> main.filter { t -> t.platforms.any { it.id == pick } }
    }
    val hits by produceState<List<MessageRow>>(emptyList(), q) { value = if (q.isBlank()) emptyList() else { delay(250); vm.search(q.trim()) } }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                if (searching) SearchField(q, "找人，或找一句說過的話") { q = it }
                else Text("聊天", fontWeight = FontWeight.Bold)
            },
            actions = { IconButton({ searching = !searching; q = "" }) { Icon(if (searching) Icons.Filled.Clear else Icons.Filled.Search, if (searching) "關閉搜尋" else "搜尋") } },
        )
        if (!searching) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val chip: @Composable (String, String) -> Unit = { id, label -> FilterChip(pick == id, { pick = if (pick == id) Pick.ALL.name else id }, { Text(label) }) }
            chip(Pick.ALL.name, "全部"); chip(Pick.UNREAD.name, "未讀")
            if (who.isNotEmpty()) chip(Pick.WHO.name, "❓是誰？ ${who.size}")
            Platform.entries.filter { p -> main.any { p in it.platforms } }.forEach { chip(it.id, it.label) }
            if (main.any { it.isGroup }) chip(Pick.GROUP.name, "群組")
        }
        LazyColumn(Modifier.fillMaxSize()) {
            if (!searching) item("notice") { Notices(vm, access, go) }
            if (searching && q.isNotBlank()) {
                val people = home.contacts.filter { it.matches(q) }.take(20)
                if (people.isNotEmpty()) item { Heading("人") }
                items(people, { "p" + it.id }) { p -> PersonRow(p, home.thread(p.id), { go("chat/${p.id}") }) }
                if (hits.isNotEmpty()) item { Heading("對話內容") }
                items(hits, { "m" + it.id }) { m ->
                    val t = home.threads.firstOrNull { t -> t.rooms.any { it.id == m.roomId } }
                    if (t != null) HitRow(t, m) { go("chat/${t.key}") }
                }
                if (people.isEmpty() && hits.isEmpty()) item { Empty("🔍", "找不到「$q」", "換個字試試看") }
            } else {
                if (home.loaded && list.isEmpty()) item {
                    if (pick != Pick.ALL.name) Empty("🫧", "這裡沒有聊天室", "")
                    else Empty("💬", "還沒有收到訊息", if (access) "有人用 ${Platform.names}傳訊息給你時，會自動出現在這裡。\n也可以先到「通訊錄」點一個人看看。" else "先打開「讀取通知」，訊息才進得來。")
                }
                if (pick == Pick.WHO.name && list.isNotEmpty()) item { Text("這些名字和通訊錄對不起來。點進去，選「這是誰」就好，只要選一次。", Modifier.padding(16.dp, 12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(list, { it.key }) { t -> ThreadRow(t, { go("chat/${t.key}") }) { menu = t } }
            }
        }
    }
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
        Row(Modifier.fillMaxWidth().padding(14.dp, 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(icon, style = MaterialTheme.typography.headlineSmall)
            Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.Bold); Text(body, style = MaterialTheme.typography.bodySmall) }
            KmButton(action, onClick, tone = Tone.FILLED)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ThreadRow(t: ChatThread, onClick: () -> Unit, onLong: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().background(if (t.pinned) c.surfaceContainerLow else c.surface).combinedClickable(onClick = onClick, onLongClick = onLong, onLongClickLabel = "更多").heightIn(min = 76.dp).padding(16.dp, 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Avatar(t.name, t.key, t.rooms.sortedByDescending { it.lastAt }.map { it.id }, 54.dp, emoji = t.person?.icon.orEmpty(), group = t.isGroup, stamp = t.lastAt, badge = t.lastPlatform)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text((if (t.pinned) "📌 " else "") + t.name, Modifier.weight(1f, false), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (t.unknown) { Spacer(Modifier.width(6.dp)); Text("❓", style = MaterialTheme.typography.labelMedium) }
            }
            Text((if (t.lastOut) "你：" else "") + t.lastText.replace('\n', ' '), style = MaterialTheme.typography.bodyMedium, color = if (t.unread > 0) c.onSurface else c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(When.short(t.lastAt), style = MaterialTheme.typography.labelMedium, color = if (t.unread > 0) c.primary else c.onSurfaceVariant)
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
            Text((if (m.out) "你：" else if (m.isGroup) "${m.sender}：" else "") + m.text, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(When.short(m.at), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ThreadMenu(vm: MainViewModel, t: ChatThread, go: (String) -> Unit, onClose: () -> Unit) {
    var delete by remember { mutableStateOf(false) }
    if (delete) ConfirmDialog("刪除「${t.name}」的對話？", "只刪這支手機裡的紀錄，${t.platforms.joinToString("、") { it.label }} 裡的訊息和 Notion 都不受影響。刪掉後救不回來。", "刪除", onClose) { vm.deleteChat(t); onClose() }
    else AlertDialog(
        onDismissRequest = onClose, title = { Text(t.name) }, confirmButton = { TextButton(onClose) { Text("關閉") } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                KmButton(if (t.pinned) "取消置頂" else "置頂", { vm.pin(t); onClose() }, Modifier.fillMaxWidth(), "📌")
                if (t.unread > 0) KmButton("標成已讀", { vm.read(t); onClose() }, Modifier.fillMaxWidth(), "✅")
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
