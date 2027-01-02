package com.kamaje122.kmpeople.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kamaje122.kmpeople.core.Beeper
import com.kamaje122.kmpeople.core.Media
import com.kamaje122.kmpeople.core.Courier
import com.kamaje122.kmpeople.core.Matcher
import com.kamaje122.kmpeople.core.Speaker
import com.kamaje122.kmpeople.core.Words
import com.kamaje122.kmpeople.maps.Here
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.delay
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import com.kamaje122.kmpeople.core.Recorder
import com.kamaje122.kmpeople.core.RealmOpener
import com.kamaje122.kmpeople.core.ReplyHub
import com.kamaje122.kmpeople.data.ChatRoom
import com.kamaje122.kmpeople.data.Message
import com.kamaje122.kmpeople.data.MessageRow
import com.kamaje122.kmpeople.data.Person
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.ui.ChatThread
import com.kamaje122.kmpeople.ui.HomeState
import com.kamaje122.kmpeople.ui.MainViewModel
import com.kamaje122.kmpeople.ui.common.Avatar
import com.kamaje122.kmpeople.ui.common.BackButton
import com.kamaje122.kmpeople.ui.common.Clip
import com.kamaje122.kmpeople.ui.common.ConfirmDialog
import com.kamaje122.kmpeople.ui.common.KmButton
import com.kamaje122.kmpeople.ui.common.PickDialog
import com.kamaje122.kmpeople.ui.common.PlatformTag
import com.kamaje122.kmpeople.ui.common.Tone
import com.kamaje122.kmpeople.ui.common.When
import com.kamaje122.kmpeople.ui.common.TextAndButtons
import com.kamaje122.kmpeople.ui.common.ink
import com.kamaje122.kmpeople.ui.common.toast
import com.kamaje122.kmpeople.ui.theme.LocalChat
import com.kamaje122.kmpeople.ui.theme.LocalKm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 一個人的聊天室：上面是他的資料，中間是各平台混在一起的對話，下面可以直接回。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(vm: MainViewModel, key: String, go: (String) -> Unit, back: () -> Unit, replaceWith: (String) -> Unit, /** 搜尋點進來的那一則 */ focus: Long = 0) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val home by vm.home.collectAsStateWithLifecycle()
    // 聊天室剛被認出是某個人時，代號會從聊天室換成人
    val t = home.thread(key)
    LaunchedEffect(home, t == null) {
        if (home.loaded && t == null) home.threads.firstOrNull { th -> th.rooms.any { it.id == key } }?.let { replaceWith(it.key) } ?: back()
    }
    if (t == null) { Box(Modifier.fillMaxSize()); return }

    var platform by rememberSaveable { mutableStateOf("") }
    var limit by rememberSaveable { mutableIntStateOf(200) }
    var menu by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { l -> if (l.isNotEmpty()) { vm.receive(l); go("attach/$key") } }
    // 資料庫在背景執行緒送資料來，畫面的狀態一律在主執行緒改
    // 群組裡只看某一位
    var only by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(focus) { if (focus > 0) limit = maxOf(limit, withContext(Dispatchers.IO) { vm.since(key, focus) } + 30) }
    var warn by remember { mutableStateOf(false) }; var due by remember { mutableStateOf(false) }; var folder by remember { mutableStateOf(false) }
    var realm by remember { mutableStateOf(false) }; var openPlatform by remember { mutableStateOf(false) }
    val call = rememberCaller(); val days by remember(key) { vm.days(key) }.collectAsStateWithLifecycle(emptyList())
    val all by remember(key, limit, only) { if (only.isEmpty()) vm.messages(t, limit) else vm.ofSender(key, only, limit) }.collectAsStateWithLifecycle(null, context = Dispatchers.Main.immediate)
    val rows = all?.filter { platform.isEmpty() || it.platform == platform || it.roomId == platform }

    LifecycleResumeEffect(key) { vm.km.recorder.watching = key; onPauseOrDispose { if (vm.km.recorder.watching == key) vm.km.recorder.watching = "" } }
    LaunchedEffect(t.unread) { vm.read(t) }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { BackButton(back) },
                title = {
                    Row(Modifier.clickable(enabled = t.person != null, onClickLabel = "看個人資料") { go("profile/$key") }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Avatar(t.name, t.key, t.rooms.sortedByDescending { it.lastAt }.map { it.id }, 38.dp, emoji = t.person?.icon.orEmpty(), group = t.isGroup, stamp = t.lastAt)
                        Column {
                            Text((if (t.mark.vip) "⭐ " else "") + t.name + home.tail(t.person), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val kind = t.person?.let { p -> (p.tagList.take(2) + listOf(p.job)).filter { it.isNotEmpty() }.joinToString("・") } ?: if (t.isGroup) "${t.lastPlatform?.label} 群組" else t.lastPlatform?.fullName.orEmpty()
                            val sub = listOf(home.labels[key].orEmpty(), if (t.isGroup) "" else visits(days), kind).filter { it.isNotEmpty() }.joinToString("・")
                            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = if (home.labels[key] != null && LocalKm.current.fontScale < 1.2f) 2 else 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                },
                actions = {
                    t.person?.takeIf { it.phone.isNotEmpty() }?.let { p -> IconButton({ call(p) }) { Icon(Icons.Filled.Call, "打電話", tint = MaterialTheme.colorScheme.primary) } }
                    Box {
                        IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "更多") }
                        DropdownMenu(menu, { menu = false }) {
                            @Composable fun entry(text: String, f: () -> Unit) = DropdownMenuItem({ Text(text) }, { menu = false; f() })
                            if (t.person != null) entry("👤 個人資料") { go("profile/$key") }
                            if (t.unknown) entry("❓ 這是誰？") { go("link/$key") }
                            if (t.person != null) entry("🔗 加入他的另一個帳號") { go("merge/$key") }
                            Platform.entries.sortedBy { x -> t.platforms.indexOf(x).let { if (it < 0) 99 else it } }.forEach { p ->
                                val l = t.doors(p).filter { it.room != null || ReplyHub.webLink(p, it.account) != null }
                                l.forEach { d -> entry("↗️ 打開 " + if (l.size == 1) p.label else t.label(d)) { ReplyHub.open(ctx, p, d.room?.id, d.account.ifEmpty { null }, d.room?.name ?: t.name)?.let { toast(ctx, it) } } }
                            }
                            if (t.rooms.isNotEmpty()) entry("🗂 照片、檔案、連結") { go("files/$key") }
                            entry("🌐 放進領域") { realm = true }
                            entry("🚀 預設開啟：${RealmOpener.target(t).label}") { openPlatform = true }
                            entry(if (t.mark.vip) "⭐ 取消重要聯絡人" else "⭐ 設成重要聯絡人") { val on = !t.mark.vip; vm.mark(t) { it.copy(vip = on) }; if (on) toast(ctx, "安靜時段裡，${t.name} 傳訊息照樣會提醒") }
                            entry("⚠️ " + if (t.mark.warn.isEmpty()) "加註記" else "改註記") { warn = true }
                            entry("⏳ " + if (t.mark.due.isEmpty()) "設交件日" else "改交件日") { due = true }
                            entry("🗂 " + if (t.mark.folder.isEmpty()) "放進分類" else "分類：${t.mark.folder}") { folder = true }
                            entry(if (t.pinned) "📌 取消置頂" else "📌 置頂") { vm.pin(t) }
                            if (t.rooms.isNotEmpty()) entry("📎 放進照片或檔案") { pickFiles.launch(arrayOf("*/*")) }
                            if (t.rooms.isNotEmpty()) entry("📤 匯出這段對話") { scope.launch { share(ctx, t, withContext(Dispatchers.IO) { vm.transcript(t) }) } }
                            if (t.rooms.isNotEmpty()) entry("🗑 刪除對話紀錄") { delete = true }
                        }
                    }
                },
            )
        },
        bottomBar = { if (t.rooms.isNotEmpty()) Composer(vm, t, all.orEmpty().firstOrNull { !it.out && it.kind == Message.KIND_CHAT }, go) },
        containerColor = LocalChat.current.wall,
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            // 橫著拿時高度只夠看兩三句，資料改從上面的名字點進去
            if (LocalConfiguration.current.screenHeightDp >= 480) t.person?.let { ProfileStrip(it) { go("profile/$key") } }
            Banner(vm, t, home, go)
            if (t.mark.warn.isNotEmpty()) Strip("⚠️ ${t.mark.warn}", true) { warn = true }
            countdown(t.mark.due, t.mark.dueWhat)?.let { (text, near) -> Strip(text, near) { due = true } }
            if (only.isNotEmpty()) Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 12.dp)) { FilterChip(true, { only = "" }, { Text("只看 $only 說的　✕ 看全部") }) }
            if (t.platforms.size > 1 || t.chats.size > 1) Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(platform.isEmpty(), { platform = "" }, { Text("全部") })
                t.platforms.forEach { p -> FilterChip(platform == p.id, { platform = if (platform == p.id) "" else p.id }, { Text(p.label) }); if (t.several(p.id)) t.chats.filter { it.platform == p.id }.reversed().forEach { r -> FilterChip(platform == r.id, { platform = if (platform == r.id) "" else r.id }, { Text(t.label(r)) }) } }
            }
            Box(Modifier.weight(1f)) {
                when {
                    rows == null -> Unit
                    rows.isEmpty() -> EmptyChat(t)
                    else -> Messages(vm, t, home, rows, more = all!!.size >= limit, focus, { if (t.isGroup && it.isNotEmpty()) only = if (only == it) "" else it }) { limit += 300 }
                }
            }
        }
    }
    if (warn) TextDialog("註記", "例如：棄單 2 次", t.mark.warn, "好", { warn = false }, clear = "拿掉") { v -> vm.mark(t) { it.copy(warn = v) }; warn = false }
    if (due) DueDialog(vm, t) { due = false }
    if (folder) FolderDialog(vm, t) { folder = false }
    if (realm) PutInRealmDialog(vm, t, go) { realm = false }
    if (openPlatform) OpenPlatformDialog(vm, t) { openPlatform = false }
    if (delete) ConfirmDialog("刪除「${t.name}」的對話？", "只刪這支手機裡的紀錄，原本 App 裡的訊息和 Notion 都不受影響。刪掉後救不回來。", "刪除", { delete = false }) { delete = false; vm.deleteChat(t); if (t.person == null) back() }
}

/** 進聊天室馬上看得到的資料：電話、生日、地址。點了看全部。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileStrip(p: Person, onClick: () -> Unit) {
    val cares = remember(p) { p.cares() }
    val facts = buildList {
        if (p.phone.isNotEmpty()) add("📞 ${p.phone}")
        When.birthday(p.birthday)?.let { (d, age) -> add("🎂 " + if (d == 0) "今天生日！" else p.birthday.drop(5).replace('-', '/') + if (d <= 30) "（$d 天後滿 $age 歲）" else "") }
        if (p.nick.isNotEmpty()) add("🏷 ${p.nick}")
        if (p.address.isNotEmpty()) add("📍 有地址")
        if (p.email.isNotEmpty()) add("✉️ 有信箱")
    }
    Surface(onClick, color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
            FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                cares.forEach { Text("⛔ $it", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                facts.ifEmpty { if (cares.isNotEmpty()) return@ifEmpty emptyList(); listOf("👤 Notion 裡還沒有電話和生日") }.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            Text("全部資料 ›", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun Banner(vm: MainViewModel, t: ChatThread, home: HomeState, go: (String) -> Unit) {
    val c = MaterialTheme.colorScheme; val canAdd = LocalKm.current.notionDb.isNotEmpty()
    if (t.unknown) {
        val room = t.rooms.first()
        val guess = remember(room.name, home.people) { vm.suggestions(room, home.people) }
        Surface(color = c.tertiaryContainer, contentColor = c.onTertiaryContainer) {
            Column(Modifier.fillMaxWidth().padding(16.dp, 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (guess.isEmpty()) "❓ 通訊錄裡沒有叫「${t.name}」的人" else "❓ 「${t.name}」是哪一位？", fontWeight = FontWeight.Bold)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    guess.forEach { p -> KmButton(p.name, { vm.assign(room.id, p.id) }, tone = Tone.FILLED) }
                    KmButton(if (guess.isEmpty()) "從通訊錄選" else "都不是，自己選", { go("link/${t.key}") }, tone = Tone.OUTLINE)
                    if (canAdd) KmButton("新增到通訊錄", { go("new/${room.id}") }, icon = "➕", tone = Tone.OUTLINE)
                }
            }
        }
    } else t.toConfirm.firstOrNull()?.let { r ->
        Surface(color = c.tertiaryContainer, contentColor = c.onTertiaryContainer) {
            TextAndButtons(Modifier.padding(16.dp, 8.dp), {
                Platform.of(r.platform)?.let { PlatformTag(it) }
                Text("「${r.name}」是同一個人嗎？名字一樣，先放進來了", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            }) {
                KmButton("不是", { vm.detach(r.id) }, tone = Tone.OUTLINE)
                KmButton("是", { vm.confirm(r.id) }, tone = Tone.FILLED)
            }
        }
    }
}

@Composable
private fun EmptyChat(t: ChatThread) {
    val ctx = LocalContext.current; val on = LocalChat.current.onWall
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
        Text("💬", style = MaterialTheme.typography.displayMedium)
        Text("還沒有和 ${t.name} 的對話", color = on, fontWeight = FontWeight.Bold)
        Text("他用 ${Platform.names}傳訊息給你後，會自動出現在這裡。", color = on, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        t.person?.let { p ->
            Platform.entries.filter { ReplyHub.webLink(it, p) != null }.forEach { x -> KmButton("打開他的 ${x.label}", { ReplyHub.open(ctx, x, null, p)?.let { toast(ctx, it) } }, icon = "↗️") }
        }
    }
}

@Composable
private fun Messages(vm: MainViewModel, t: ChatThread, home: HomeState, rows: List<MessageRow>, more: Boolean, focus: Long, onWho: (String) -> Unit, onMore: () -> Unit) {
    val state = rememberLazyListState(); val c = LocalChat.current
    val newest = rows.first().id; val ctx = LocalContext.current
    var full by remember { mutableStateOf<MessageRow?>(null) }; var fillId by rememberSaveable { mutableLongStateOf(0L) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> val id = fillId; if (u != null) vm.io { val f = vm.km.media.take(u); if (f != null) vm.km.recorder.fill(id, f) else withContext(Dispatchers.Main) { toast(ctx, "這個檔案打不開") } } }
    fun show(m: MessageRow) { if (Media.isPicture(m.file)) full = m else if (!vm.km.media.open(ctx, m.file, m.fileName)) toast(ctx, "沒有可以打開它的 App") }
    full?.let { m -> PictureDialog(m.file, m.fileName) { full = null } }
    // 新訊息進來時，如果本來就在最底下，就跟著捲下去
    var found by rememberSaveable { mutableStateOf(focus == 0L) }; var flash by remember { mutableLongStateOf(0L) }
    // 從搜尋進來：捲到那一句，閃一下
    LaunchedEffect(rows.size) {
        val i = if (found) -1 else rows.indexOfFirst { it.id == focus }; if (i < 0) return@LaunchedEffect
        found = true; state.scrollToItem(i); state.scrollToItem(i, -state.layoutInfo.viewportSize.height / 3); repeat(3) { flash = focus; delay(450); flash = 0; delay(200) }
    }
    // 群組裡的家長：名字旁邊寫「王小明的媽媽」
    val labels = remember(rows, home.labels) { if (!t.isGroup || home.labels.isEmpty()) emptyMap() else rows.filter { !it.out }.map { it.sender }.distinct().mapNotNull { n -> Matcher.match(Platform.of(rows[0].platform)!!, n, n, home.contacts).auto?.let { home.labels[it] }?.let { n to it } }.toMap() }
    var was by remember { mutableLongStateOf(newest) }
    LaunchedEffect(newest) { if (newest != was) { was = newest; if (state.firstVisibleItemIndex <= 2) state.scrollToItem(0) } }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 10.dp), state, reverseLayout = true, contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 10.dp)) {
        itemsIndexed(rows, { _, m -> m.id }) { i, m ->
            val older = rows.getOrNull(i + 1)
            val newDay = older == null || When.date(older.at) != When.date(m.at)
            val first = newDay || older!!.out != m.out || older.sender != m.sender || older.roomId != m.roomId || m.at - older.at > 600_000
            Column {
                if (newDay) Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                    Surface(shape = RoundedCornerShape(12.dp), color = c.onWall.copy(alpha = .16f)) { Text(When.day(When.date(m.at)), Modifier.padding(12.dp, 3.dp), color = c.onWall, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium) }
                }
                Bubble(vm, t, m, first, labels[m.sender].orEmpty(), flash == m.id, onWho, { show(m) }) { fillId = m.id; pick.launch(arrayOf(if (Media.kindOf(m.text) == "照片") "image/*" else "*/*")) }
            }
        }
        item("top") {
            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                if (more) KmButton("看更早的對話", onMore) else Text("從${When.day(When.date(rows.last().at))}開始記錄", color = c.onWall, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Bubble(vm: MainViewModel, t: ChatThread, m: MessageRow, first: Boolean, label: String, flash: Boolean, onWho: (String) -> Unit, show: () -> Unit, fill: () -> Unit) {
    val ctx = LocalContext.current; val c = LocalChat.current; val p = Platform.of(m.platform)
    var menu by remember { mutableStateOf(false) }
    val activity = m.kind == Message.KIND_ACTIVITY; val call = m.kind == Message.KIND_CALL; val has = m.file.isNotEmpty(); val missing = !has && !activity && Media.kindOf(m.text).let { it != null && it != "貼圖" }
    val links = remember(m.text) { if (activity) emptyList() else Words.links(m.text).distinct().take(2) }; val moment = remember(m.text, menu) { if (menu && !call) Calendar.moment(m.text, m.at) else null }
    val inBeeper = m.roomId in vm.km.beeper.links.collectAsStateWithLifecycle().value
    Row(Modifier.fillMaxWidth().background(if (flash) Color(0x99FFC107) else Color.Transparent, RoundedCornerShape(12.dp)).padding(top = if (first) 10.dp else 3.dp), horizontalArrangement = if (m.out) Arrangement.End else Arrangement.Start) {
        if (!m.out) {
            if (first) Avatar(if (t.isGroup) m.sender else t.name, if (t.isGroup) m.sender else t.key, if (t.isGroup) emptyList() else listOf(m.roomId) + t.rooms.map { it.id }, 36.dp, if (t.isGroup) Modifier.clickable(onClickLabel = "只看 ${m.sender} 說的") { onWho(m.sender) } else Modifier, emoji = if (t.isGroup) "" else t.person?.icon.orEmpty()) else Spacer(Modifier.size(36.dp))
            Spacer(Modifier.width(8.dp))
        }
        Column(Modifier.weight(1f, false), horizontalAlignment = if (m.out) Alignment.End else Alignment.Start) {
            if (first && t.isGroup && !m.out) Text(m.sender + if (label.isEmpty()) "" else "（$label）", color = c.onWall, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(bottom = 2.dp))
            if (first && t.several(m.platform)) t.rooms.firstOrNull { it.id == m.roomId }?.let { Text(t.label(it), color = c.onWall, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(bottom = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (m.out) Stamp(m, p, first)
                Box(Modifier.weight(1f, false)) {
                    Surface(
                        shape = RoundedCornerShape(if (first && !m.out) 4.dp else 18.dp, if (first && m.out) 4.dp else 18.dp, 18.dp, 18.dp),
                        color = if (activity) MaterialTheme.colorScheme.tertiaryContainer else if (call) MaterialTheme.colorScheme.errorContainer else if (m.out) c.mine else c.theirs, contentColor = if (activity) MaterialTheme.colorScheme.onTertiaryContainer else if (call) MaterialTheme.colorScheme.onErrorContainer else if (m.out) c.onMine else c.onTheirs,
                        modifier = Modifier.widthIn(max = 280.dp),
                    ) {
                        Column(Modifier.held { menu = true }.combinedClickable(onClick = { if (has) show() else if (missing) menu = true }, onLongClick = { menu = true }, onLongClickLabel = "複製或刪除").padding(12.dp, 8.dp)) {
                            if (activity) Text("🔔 貼文互動", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            if (has) MediaBox(m.file, m.fileName)
                            val words = if (!has) m.text else Media.caption(m.text).let { if (it == m.fileName) "" else it }
                            if (words.isNotEmpty()) RichText(words)
                            if (!has) links.forEach { LinkCard(it, Modifier.padding(top = 6.dp)) }
                            if (missing) Text("點一下看怎麼打開", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    DropdownMenu(menu, { menu = false }) {
                        moment?.let { x -> DropdownMenuItem({ Text("📅 加到行事曆：${Calendar.say(x)}") }, { menu = false; Calendar.add(ctx, x, t.name, m.text) }) }
                        if (missing) {
                            if (inBeeper) DropdownMenuItem({ Text("🐝 到 Beeper 看") }, { menu = false; ctx.packageManager.getLaunchIntentForPackage(Beeper.PKG)?.let { ReplyHub.start(ctx, it) } })
                            if (p != null) DropdownMenuItem({ Text("↗️ 到 ${p.label} 看") }, { menu = false; t.rooms.firstOrNull { it.id == m.roomId }?.let { ReplyHub.open(ctx, it, t.person, !t.several(m.platform)) }?.let { toast(ctx, it) } })
                            DropdownMenuItem({ Text("📎 從手機選檔案補上") }, { menu = false; fill() })
                        }
                        if (has) DropdownMenuItem({ Text("📤 分享") }, { menu = false; vm.km.media.share(ctx, m.file, m.fileName) })
                        DropdownMenuItem({ Text("📋 複製") }, { menu = false; Clip.copy(ctx, m.text, "已複製") })
                        DropdownMenuItem({ Text("🗑 刪除這則紀錄") }, { menu = false; vm.deleteMessage(m) })
                    }
                }
                if (!m.out) Stamp(m, p, first)
            }
        }
    }
}

/** 泡泡旁邊的小字：平台和時間 */
@Composable
private fun Stamp(m: MessageRow, p: Platform?, first: Boolean) = Column(horizontalAlignment = if (m.out) Alignment.End else Alignment.Start) {
    if (first && p != null) Text(p.label, color = p.ink(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Black)
    Text(When.time(m.at), color = LocalChat.current.onWall, style = MaterialTheme.typography.labelSmall)
}

/** 輸入列。有回覆入口就直接送；沒有就複製文字再打開那個 App。 */
@Composable
private fun Composer(vm: MainViewModel, t: ChatThread, last: MessageRow?, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope(); val reply by ReplyHub.live.collectAsStateWithLifecycle(); val bee by vm.km.beeper.links.collectAsStateWithLifecycle()
    val live = reply + bee; var sending by remember { mutableStateOf(false) }
    // 私訊排前面，貼文互動排後面
    val rooms = t.chats
    // 沒有特別選的話，跟著最後一則訊息的平台，並以能直接回覆的優先；一開始打字就固定，中途有別的平台傳來也不會換地方
    var chosen by rememberSaveable(t.key) { mutableStateOf("") }
    val room = rooms.firstOrNull { it.id == chosen } ?: rooms.firstOrNull { it.id in live } ?: rooms.first()
    val p = Platform.of(room.platform)!!; val ready = room.id in live; val name = t.label(room); val post = Recorder.isActivity(room)
    var text by rememberSaveable(t.key) { mutableStateOf("") }
    var pick by remember { mutableStateOf(false) }

    val s = LocalKm.current; var quick by remember { mutableStateOf(false) }; var finding by remember { mutableStateOf(false) }
    fun send(body: String, after: () -> Unit) {
        if (body.isBlank() || sending) return
        sending = true; scope.launch(Dispatchers.Main) { val ok = Courier.send(ctx, t, room, body); sending = false; if (ok) after() }
    }
    fun submit() = send(text) { text = "" }
    fun put(x: String) { if (text.isEmpty()) chosen = room.id; text = if (text.isBlank()) x else "$text $x" }
    fun here() {
        finding = true
        scope.launch(Dispatchers.Main) { val at = Here.find(ctx); finding = false; if (at == null) toast(ctx, "抓不到現在的位置，請打開手機的定位再試") else put("我在這裡：https://maps.google.com/?q=$at") }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (Here.allowed(ctx)) here() else toast(ctx, "沒有定位權限。要用的話：設定 → 應用程式 → KM 人脈 → 權限 → 位置") }
    // 他問「運費」，就把運費那一句放到最前面
    val hints = if (text.isNotEmpty() || last == null) emptyList() else s.replies.filter { r -> r.words.any { last.text.contains(it, true) } }.take(3)
    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp) {
        Column(Modifier.navigationBarsPadding().imePadding().padding(10.dp, 8.dp)) {
            Row(Modifier.fillMaxWidth().clickable(enabled = rooms.size > 1) { pick = true }.padding(4.dp, 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PlatformTag(p)
                Text(if (ready) "直接回到 $name" else if (post) "貼文互動不能直接回：會複製文字並打開 $name" else "沒有回覆入口：會複製文字並打開 $name", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (rooms.size > 1) Text("換帳號 ⌄", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            }
            if (s.quickRow || hints.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                hints.forEach { r -> AssistChip({ put(r.text) }, { Text("💡 " + r.text.take(24)) }, colors = AssistChipDefaults.assistChipColors(MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)) }
                if (s.quickRow) {
                    ARRIVED.forEach { x -> AssistChip({ send(x) { toast(ctx, "已送出「$x」") } }, { Text(x) }, enabled = !sending) }
                    if (last != null) AssistChip({ Speaker.say(ctx, Speaker.script(if (t.isGroup) last.sender else t.name, last.text)) }, { Text("🔊 唸出來") })
                    AssistChip({ if (Here.allowed(ctx)) here() else ask.launch(Here.PERMISSIONS.toTypedArray()) }, { Text(if (finding) "找位置中…" else "📍 我的位置") }, enabled = !finding)
                }
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box {
                    IconButton({ quick = true }, Modifier.size(52.dp)) { Text("⚡", Modifier.semantics { contentDescription = "常用回覆" }, style = MaterialTheme.typography.titleLarge) }
                    DropdownMenu(quick, { quick = false }) {
                        s.replies.forEach { r -> DropdownMenuItem({ Text(r.text, maxLines = 2, overflow = TextOverflow.Ellipsis) }, { quick = false; put(r.text) }) }
                        DropdownMenuItem({ Text("✏️ 改常用回覆", color = MaterialTheme.colorScheme.primary) }, { quick = false; go("settings/replies") })
                    }
                }
                OutlinedTextField(text, { if (text.isEmpty()) chosen = room.id; text = it }, Modifier.weight(1f), placeholder = { Text("輸入訊息") }, maxLines = 5, shape = RoundedCornerShape(24.dp))
                FilledIconButton({ submit() }, Modifier.size(52.dp), enabled = text.isNotBlank() && !sending) { Icon(Icons.AutoMirrored.Filled.Send, if (ready) "送出" else "複製並打開 ${p.label}") }
            }
        }
    }
    if (pick) PickDialog("用哪個帳號回？", rooms.map { r -> r.id to ((if (t.several(r.platform)) t.label(r) else Platform.of(r.platform)!!.fullName) + if (r.id in live) "　⚡可直接回" else if (Recorder.isActivity(r)) "　🔔貼文" else "") }, room.id, { pick = false }) { chosen = it; pick = false }
}

/** 按一下就送出 */
private val ARRIVED = listOf("我到了", "5 分鐘到")

private fun share(c: android.content.Context, t: ChatThread, body: String) {
    ReplyHub.start(c, Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "和 ${t.name} 的對話").putExtra(Intent.EXTRA_TEXT, body), "匯出對話"))
}
