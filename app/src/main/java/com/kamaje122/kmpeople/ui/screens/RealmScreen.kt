package com.kamaje122.kmpeople.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kamaje122.kmpeople.core.Avatars
import com.kamaje122.kmpeople.core.LineSearch
import com.kamaje122.kmpeople.core.RealmOpener
import com.kamaje122.kmpeople.core.RealmShortcuts
import com.kamaje122.kmpeople.core.ReplyHub
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.data.Realm
import com.kamaje122.kmpeople.data.RealmMode
import com.kamaje122.kmpeople.data.Spot
import com.kamaje122.kmpeople.ui.ChatThread
import com.kamaje122.kmpeople.ui.HomeState
import com.kamaje122.kmpeople.ui.MainViewModel
import com.kamaje122.kmpeople.ui.common.Avatar
import com.kamaje122.kmpeople.ui.common.BackButton
import com.kamaje122.kmpeople.ui.common.ConfirmDialog
import com.kamaje122.kmpeople.ui.common.KmButton
import com.kamaje122.kmpeople.ui.common.PickDialog
import com.kamaje122.kmpeople.ui.common.Tone
import com.kamaje122.kmpeople.ui.common.When
import com.kamaje122.kmpeople.ui.common.tint
import com.kamaje122.kmpeople.ui.common.toast
import com.kamaje122.kmpeople.ui.theme.LocalKm
import kotlin.math.roundToInt

private data class RealmMember(val rawKey: String, val thread: ChatThread, val index: Int)

private fun Realm.resolveMembers(home: HomeState): List<RealmMember> {
    val seen = HashSet<String>()
    return members.mapIndexedNotNull { i, k ->
        val t = home.resolveThread(k) ?: return@mapIndexedNotNull null
        if (!seen.add(t.key)) null else RealmMember(k, t, i)
    }
}

/** 領域總覽／選擇頁：長按桌面小圖示點「選擇領域」或從首頁點「🌐 領域」會進來這裡。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RealmsPage(vm: MainViewModel, go: (String) -> Unit, back: () -> Unit) {
    val ctx = LocalContext.current
    val realms by vm.km.realms.state.collectAsStateWithLifecycle()
    val home by vm.home.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(false) }
    val canPin = remember { RealmShortcuts.canPin(ctx) }
    var lineAuto by remember { mutableStateOf(LineSearch.isEnabled(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { lineAuto = LineSearch.isEnabled(ctx) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("🌐 領域", fontWeight = FontWeight.Bold) },
                navigationIcon = { BackButton(back) },
                actions = {
                    TextButton({ creating = true }) { Text("➕ 新增領域", fontWeight = FontWeight.Bold) }
                },
            )
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad).navigationBarsPadding(),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("tip") {
                Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
                    Column(Modifier.fillMaxWidth().padding(16.dp, 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("📱 長按桌面的「KM 人脈」小圖示，就能直接選要打開哪一個領域", fontWeight = FontWeight.Bold)
                        Text("前 4 個領域會直接出現在桌面長按選單；你也可以把常用的領域或「選擇領域」釘選成桌面上的獨立小圖示。", style = MaterialTheme.typography.bodySmall)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (canPin) {
                                KmButton("釘選「選擇領域」", {
                                    if (!RealmShortcuts.pinPicker(ctx)) toast(ctx, "這個桌面目前不支援釘選捷徑")
                                }, icon = "📌", tone = Tone.OUTLINE)
                            }
                            KmButton(if (lineAuto) "LINE 自動搜尋：已開" else "設定 LINE 自動搜尋", { go("settings/linesearch") }, icon = "🔍", tone = Tone.OUTLINE)
                        }
                    }
                }
            }
            if (realms.isEmpty()) {
                item("empty") {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Empty("🌐", "還沒有建立領域", "把不同的群組或聯絡人放進領域，\n可以切換列表、雙欄大頭貼或自由白板，點擊還能直接開指定平台。")
                        KmButton("建立第一個領域", { creating = true }, icon = "➕", tone = Tone.FILLED)
                    }
                }
            } else {
                itemsIndexed(realms, { _, r -> r.id }) { i, r ->
                    val list = remember(r, home) { r.resolveMembers(home) }
                    val unread = list.sumOf { it.thread.unread }
                    Surface(
                        onClick = { go("realm/${r.id}") },
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Row(Modifier.fillMaxWidth().padding(16.dp, 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(Color(Avatars.colorOf(r.id))), contentAlignment = Alignment.Center) {
                                Text(r.emoji, style = MaterialTheme.typography.headlineSmall)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(r.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (unread > 0) UnreadPill(unread)
                                }
                                Text(
                                    "${r.mode.icon} ${r.mode.label}・${list.size} 間聊天室" + if (i < 4) "・桌面長按第 ${i + 1} 格" else "",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                if (list.isNotEmpty()) {
                                    Text(
                                        list.take(5).joinToString("、") { it.thread.name },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (realms.size > 1) {
                                Column {
                                    IconButton({ vm.km.realms.move(i, -1) }, enabled = i > 0, modifier = Modifier.size(34.dp)) {
                                        Text("⬆️", Modifier.semantics { contentDescription = "${r.name} 往前" })
                                    }
                                    IconButton({ vm.km.realms.move(i, 1) }, enabled = i < realms.lastIndex, modifier = Modifier.size(34.dp)) {
                                        Text("⬇️", Modifier.semantics { contentDescription = "${r.name} 往後" })
                                    }
                                }
                            }
                            if (canPin) {
                                IconButton({
                                    if (!RealmShortcuts.pinRealm(ctx, r)) toast(ctx, "這個桌面目前不支援釘選捷徑")
                                }) {
                                    Text("📌", Modifier.semantics { contentDescription = "釘選 ${r.name} 到桌面" })
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (creating) {
        RealmEditorDialog(
            initialName = "",
            initialEmoji = "🌐",
            initialMode = RealmMode.LIST,
            existingNames = realms.map { it.name }.toSet(),
            onDismiss = { creating = false },
        ) { name, emoji, mode ->
            creating = false
            val created = vm.km.realms.add(name, emoji, mode)
            go("realm/${created.id}")
            go("realm/${created.id}/pick")
        }
    }
}

/** 單一領域畫面：支援「列表」「圖像（兩欄大頭貼）」「白板（自由擺放）」三種模式，以及成員挑選子頁。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RealmScreen(
    vm: MainViewModel,
    id: String,
    pickMembers: Boolean,
    go: (String) -> Unit,
    back: () -> Unit,
    replaceWith: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val realms by vm.km.realms.state.collectAsStateWithLifecycle()
    val home by vm.home.collectAsStateWithLifecycle()
    val realm = realms.firstOrNull { it.id == id }

    if (realm == null) {
        Scaffold(topBar = { TopAppBar(title = { Text("領域") }, navigationIcon = { BackButton(back) }) }) { pad ->
            Column(Modifier.fillMaxSize().padding(pad), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Empty("🌐", "找不到這個領域", "可能已經刪掉了，可以改選其他領域。")
                KmButton("看全部領域", { replaceWith("realms") }, tone = Tone.FILLED)
            }
        }
        return
    }

    if (pickMembers) {
        RealmMembersPage(vm, realm, home, back)
        return
    }

    val members = remember(realm, home) { realm.resolveMembers(home) }
    var moreMenu by remember { mutableStateOf(false) }
    var switchRealm by remember { mutableStateOf(false) }
    var editingRealm by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var itemMenu by remember { mutableStateOf<RealmMember?>(null) }
    var platformTarget by remember { mutableStateOf<ChatThread?>(null) }
    val canPin = remember { RealmShortcuts.canPin(ctx) }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { BackButton(back) },
                title = {
                    Row(
                        Modifier.clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = realms.size > 1, onClickLabel = "切換領域") { switchRealm = true }
                            .padding(vertical = 4.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("${realm.emoji} ${realm.name}", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (realms.size > 1) Text("⌄", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    }
                },
                actions = {
                    TextButton({ go("realm/${realm.id}/pick") }) { Text("➕ 聊天室", fontWeight = FontWeight.Bold) }
                    Box {
                        IconButton({ moreMenu = true }) { Icon(Icons.Filled.MoreVert, "更多") }
                        DropdownMenu(moreMenu, { moreMenu = false }) {
                            DropdownMenuItem({ Text("➕ 選擇聊天室與預設平台") }, { moreMenu = false; go("realm/${realm.id}/pick") })
                            if (realms.size > 1) DropdownMenuItem({ Text("🔄 切換到其他領域") }, { moreMenu = false; switchRealm = true })
                            DropdownMenuItem({ Text("🌐 管理全部領域") }, { moreMenu = false; go("realms") })
                            if (canPin) {
                                DropdownMenuItem({ Text("📌 釘選「${realm.name}」到桌面") }, {
                                    moreMenu = false
                                    if (!RealmShortcuts.pinRealm(ctx, realm)) toast(ctx, "這個桌面目前不支援釘選捷徑")
                                })
                                DropdownMenuItem({ Text("📲 釘選「選擇領域」到桌面") }, {
                                    moreMenu = false
                                    if (!RealmShortcuts.pinPicker(ctx)) toast(ctx, "這個桌面目前不支援釘選捷徑")
                                })
                            }
                            DropdownMenuItem({ Text("✏️ 改名稱與圖示") }, { moreMenu = false; editingRealm = true })
                            DropdownMenuItem({ Text("🗑 刪掉這個領域") }, { moreMenu = false; confirmDelete = true })
                        }
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RealmMode.entries.forEach { m ->
                    FilterChip(
                        selected = realm.mode == m,
                        onClick = { vm.km.realms.edit(realm.id) { it.copy(mode = m) } },
                        label = { Text("${m.icon} ${m.label}") },
                    )
                }
            }
            if (home.loaded && members.isEmpty()) {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Empty(realm.emoji, "「${realm.name}」裡還沒有聊天室", "選幾個常聊的聯絡人或群組放進來，\n點一下就能直接跳到你指定的聊天平台。")
                    KmButton("選擇聊天室放進來", { go("realm/${realm.id}/pick") }, icon = "➕", tone = Tone.FILLED)
                }
            } else {
                val launch: (ChatThread) -> Unit = { t -> RealmOpener.open(ctx, t, { vm.read(t) }, go) }
                when (realm.mode) {
                    RealmMode.LIST -> RealmListView(members, home, launch, { platformTarget = it }, { itemMenu = it })
                    RealmMode.GRID -> RealmGridView(members, home, launch, { platformTarget = it }, { itemMenu = it })
                    RealmMode.BOARD -> RealmBoardView(vm, realm, members, launch, { platformTarget = it }, { itemMenu = it })
                }
            }
        }
    }

    if (switchRealm) {
        PickDialog(
            title = "切換領域",
            options = realms.map { it.id to "${it.emoji} ${it.name}（${it.mode.label}）" },
            now = realm.id,
            onDismiss = { switchRealm = false },
        ) { chosen ->
            switchRealm = false
            if (chosen != realm.id) replaceWith("realm/$chosen")
        }
    }

    if (editingRealm) {
        RealmEditorDialog(
            initialName = realm.name,
            initialEmoji = realm.emoji,
            initialMode = realm.mode,
            existingNames = (realms.map { it.name } - realm.name).toSet(),
            isEdit = true,
            onDismiss = { editingRealm = false },
        ) { name, emoji, mode ->
            editingRealm = false
            vm.km.realms.edit(realm.id) { it.copy(name = name, emoji = emoji, mode = mode) }
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = "刪掉領域「${realm.name}」？",
            body = "只刪掉這個領域的排版，裡面的聊天室、對話紀錄和 Notion 通訊錄都不受影響。",
            ok = "刪掉",
            onDismiss = { confirmDelete = false },
        ) {
            confirmDelete = false
            vm.km.realms.remove(realm.id)
            back()
        }
    }

    itemMenu?.let { m ->
        RealmItemMenu(
            vm = vm,
            realm = realm,
            member = m,
            go = go,
            onPickPlatform = { itemMenu = null; platformTarget = m.thread },
            onClose = { itemMenu = null },
        )
    }

    platformTarget?.let { t ->
        OpenPlatformDialog(vm, t) { platformTarget = null }
    }
}

/** 模式一：列表形式（一個聊天室一行）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RealmListView(
    members: List<RealmMember>,
    home: HomeState,
    onOpen: (ChatThread) -> Unit,
    onPickPlatform: (ChatThread) -> Unit,
    onLong: (RealmMember) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    LazyColumn(Modifier.fillMaxSize().navigationBarsPadding(), contentPadding = PaddingValues(bottom = 24.dp)) {
        items(members, { it.thread.key }) { m ->
            val t = m.thread
            Row(
                Modifier.fillMaxWidth()
                    .combinedClickable(onClick = { onOpen(t) }, onLongClick = { onLong(m) }, onLongClickLabel = "${t.name} 更多選項")
                    .heightIn(min = 76.dp)
                    .padding(16.dp, 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box {
                    Avatar(t.name, t.key, t.rooms.sortedByDescending { it.lastAt }.map { it.id }, 54.dp, emoji = t.person?.icon.orEmpty(), group = t.isGroup, stamp = t.lastAt)
                    if (t.unread > 0) UnreadPill(t.unread, Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-2).dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        (if (t.mark.vip) "⭐ " else "") + t.name + home.tail(t.person),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    home.labels[t.key]?.let {
                        Text(it, style = MaterialTheme.typography.labelMedium, color = c.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val sub = if (t.lastText.isNotEmpty()) {
                        (if (t.lastOut) "你：" else "") + t.lastText.replace('\n', ' ')
                    } else if (t.isGroup) "群組聊天室" else "點一下開啟聊天"
                    Text(sub, style = MaterialTheme.typography.bodyMedium, color = if (t.unread > 0) c.onSurface else c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (t.lastAt > 0) Text(When.short(t.lastAt), style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
                    TargetPill(t) { onPickPlatform(t) }
                }
            }
        }
    }
}

/** 模式二：圖像模式（兩個聊天室一行，以群組／聯絡人大頭貼為主）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RealmGridView(
    members: List<RealmMember>,
    home: HomeState,
    onOpen: (ChatThread) -> Unit,
    onPickPlatform: (ChatThread) -> Unit,
    onLong: (RealmMember) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        contentPadding = PaddingValues(14.dp, 8.dp, 14.dp, 28.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(members, { it.thread.key }) { m ->
            val t = m.thread
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = c.surfaceContainer,
                tonalElevation = 2.dp,
            ) {
                Box(
                    Modifier.fillMaxWidth()
                        .combinedClickable(onClick = { onOpen(t) }, onLongClick = { onLong(m) }, onLongClickLabel = "${t.name} 更多選項")
                        .padding(12.dp, 14.dp),
                ) {
                    Column(
                        Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box {
                            Avatar(
                                name = t.name,
                                key = t.key,
                                rooms = t.rooms.sortedByDescending { it.lastAt }.map { it.id },
                                size = 104.dp,
                                emoji = t.person?.icon.orEmpty(),
                                group = t.isGroup,
                                stamp = t.lastAt,
                            )
                            if (t.unread > 0) UnreadPill(t.unread, Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-4).dp))
                        }
                        Text(
                            (if (t.mark.vip) "⭐ " else "") + t.name + home.tail(t.person),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        val note = home.labels[t.key]
                            ?: if (t.isGroup) "${t.lastPlatform?.label.orEmpty()} 群組".trim()
                            else if (t.lastText.isNotEmpty()) t.lastText.replace('\n', ' ')
                            else ""
                        Text(
                            note.ifEmpty { " " },
                            style = MaterialTheme.typography.bodySmall,
                            color = c.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        TargetPill(t) { onPickPlatform(t) }
                    }
                }
            }
        }
    }
}

/** 模式三：白板模式（自由拖曳每個聊天室要擺在哪裡，也支援平移與縮放畫布）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RealmBoardView(
    vm: MainViewModel,
    realm: Realm,
    members: List<RealmMember>,
    onOpen: (ChatThread) -> Unit,
    onPickPlatform: (ChatThread) -> Unit,
    onLong: (RealmMember) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val density = LocalDensity.current.density
    var panX by rememberSaveable(realm.id) { mutableFloatStateOf(0f) }
    var panY by rememberSaveable(realm.id) { mutableFloatStateOf(0f) }
    var zoom by rememberSaveable(realm.id) { mutableFloatStateOf(1f) }
    var askArrange by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AssistChip({ panX = 0f; panY = 0f; zoom = 1f }, { Text("🎯 回到中心") })
            AssistChip({
                if (realm.spots.isEmpty()) vm.km.realms.edit(realm.id) { it.copy(spots = Realm.arranged(it.members)) }
                else askArrange = true
            }, { Text("✨ 自動排整齊") })
            AssistChip({ zoom = (zoom - 0.2f).coerceIn(0.55f, 1.8f) }, { Text("➖") })
            Text("${(zoom * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
            AssistChip({ zoom = (zoom + 0.2f).coerceIn(0.55f, 1.8f) }, { Text("➕") })
            Text("拖曳頭像擺位置・點一下開啟", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }

        val dotColor = c.outlineVariant.copy(alpha = 0.45f)
        Box(
            Modifier.fillMaxSize()
                .clipToBounds()
                .background(c.surfaceContainerLowest)
                .pointerInput(realm.id) {
                    detectTransformGestures { _, pan, z, _ ->
                        panX += pan.x
                        panY += pan.y
                        zoom = (zoom * z).coerceIn(0.55f, 1.8f)
                    }
                }
                .semantics { contentDescription = "白板畫布" },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val step = (32f * density * zoom).coerceAtLeast(18f)
                val ox = ((panX % step) + step) % step
                val oy = ((panY % step) + step) % step
                var x = ox
                while (x < size.width) {
                    var y = oy
                    while (y < size.height) {
                        drawCircle(dotColor, radius = 1.6f * density, center = Offset(x, y))
                        y += step
                    }
                    x += step
                }
            }

            members.forEach { m ->
                val t = m.thread
                val spotKey = if (t.key in realm.spots) t.key else m.rawKey
                val saved = realm.spots[t.key] ?: realm.spots[m.rawKey] ?: Realm.defaultSpot(m.index)
                var curX by remember(realm.id, spotKey, saved) { mutableFloatStateOf(saved.x) }
                var curY by remember(realm.id, spotKey, saved) { mutableFloatStateOf(saved.y) }
                var dragging by remember { mutableStateOf(false) }

                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = if (dragging) c.primaryContainer else c.surfaceContainerHigh,
                    shadowElevation = if (dragging) 10.dp else 3.dp,
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                (panX + curX * density * zoom).roundToInt(),
                                (panY + curY * density * zoom).roundToInt(),
                            )
                        }
                        .graphicsLayer {
                            scaleX = zoom
                            scaleY = zoom
                            transformOrigin = TransformOrigin(0f, 0f)
                        }
                        .width(104.dp)
                        .pointerInput(realm.id, spotKey) {
                            detectDragGestures(
                                onDragStart = { dragging = true },
                                onDragEnd = {
                                    dragging = false
                                    vm.km.realms.setSpot(realm.id, spotKey, Spot(curX, curY))
                                },
                                onDragCancel = {
                                    dragging = false
                                    vm.km.realms.setSpot(realm.id, spotKey, Spot(curX, curY))
                                },
                            ) { change, dragAmount ->
                                change.consume()
                                curX = (curX + dragAmount.x / density).coerceIn(-2000f, 3000f)
                                curY = (curY + dragAmount.y / density).coerceIn(-2000f, 3000f)
                            }
                        }
                        .semantics { contentDescription = "白板項目 ${t.name}" },
                ) {
                    Column(
                        Modifier.fillMaxWidth()
                            .combinedClickable(onClick = { onOpen(t) }, onLongClick = { onLong(m) }, onLongClickLabel = "${t.name} 更多選項")
                            .padding(8.dp, 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box {
                            Avatar(
                                name = t.name,
                                key = t.key,
                                rooms = t.rooms.sortedByDescending { it.lastAt }.map { it.id },
                                size = 60.dp,
                                emoji = t.person?.icon.orEmpty(),
                                group = t.isGroup,
                                stamp = t.lastAt,
                            )
                            if (t.unread > 0) UnreadPill(t.unread, Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-4).dp))
                        }
                        Text(
                            t.name,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        TargetPill(t, compact = true) { onPickPlatform(t) }
                    }
                }
            }
        }
    }

    if (askArrange) {
        ConfirmDialog(
            title = "重新自動排整齊？",
            body = "白板上的聊天室會重新排成整齊的格子，你還是可以隨時再拖曳調整。",
            ok = "排整齊",
            onDismiss = { askArrange = false },
        ) {
            askArrange = false
            panX = 0f; panY = 0f; zoom = 1f
            vm.km.realms.edit(realm.id) { it.copy(spots = Realm.arranged(it.members)) }
        }
    }
}

/** 勾選哪些聊天室放進這個領域，並能順手設定點擊時預設開啟的平台。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RealmMembersPage(vm: MainViewModel, realm: Realm, home: HomeState, back: () -> Unit) {
    var q by rememberSaveable { mutableStateOf("") }
    var onlyIn by rememberSaveable { mutableStateOf(false) }
    var onlyGroups by rememberSaveable { mutableStateOf(false) }
    var platformTarget by remember { mutableStateOf<ChatThread?>(null) }

    val everyone = remember(home) {
        val done = home.threads.map { it.key }.toSet()
        home.threads + home.contacts.filter { it.id !in done }.mapNotNull { home.thread(it.id) }
    }
    val resolvedKeys = remember(realm.members, home) {
        realm.members.mapNotNull { k -> home.resolveThread(k)?.key?.let { it to k } }.toMap()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("${realm.emoji} ${realm.name} 的聊天室", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { BackButton(back) },
                actions = { TextButton(back) { Text("完成", fontWeight = FontWeight.Bold) } },
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            SearchField(q, "找聊天室、群組或聯絡人", Modifier.padding(16.dp, 4.dp)) { q = it }
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(onlyIn, { onlyIn = !onlyIn }, { Text("已放進來 ${resolvedKeys.size}") })
                FilterChip(onlyGroups, { onlyGroups = !onlyGroups }, { Text("只看群組") })
            }
            Text(
                "勾選要放進來的聊天室；點右邊的平台牌子可以改「點擊時預設開啟哪個平台」。",
                Modifier.padding(16.dp, 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val list = everyone.filter { t ->
                val inRealm = t.key in resolvedKeys
                (!onlyIn || inRealm) &&
                    (!onlyGroups || t.isGroup) &&
                    (q.isBlank() || t.person?.matches(q) ?: t.name.contains(q.trim(), true))
            }
            LazyColumn(Modifier.fillMaxSize().navigationBarsPadding()) {
                items(list, { it.key }) { t ->
                    val rawKey = resolvedKeys[t.key]
                    val checked = rawKey != null
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable {
                                if (checked) {
                                    vm.km.realms.setMember(realm.id, rawKey!!, false)
                                    if (rawKey != t.key) vm.km.realms.setMember(realm.id, t.key, false)
                                } else {
                                    vm.km.realms.setMember(realm.id, t.key, true)
                                }
                            }
                            .heightIn(min = 62.dp)
                            .padding(16.dp, 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Checkbox(checked, null, Modifier.semantics { contentDescription = "勾選 ${t.name}" })
                        Avatar(t.name, t.key, t.rooms.map { it.id }, 42.dp, emoji = t.person?.icon.orEmpty(), group = t.isGroup, stamp = t.lastAt)
                        Column(Modifier.weight(1f)) {
                            Text(t.name + home.tail(t.person), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val sub = home.labels[t.key]
                                ?: if (t.isGroup) "${t.lastPlatform?.label.orEmpty()} 群組".trim()
                                else t.person?.tagList?.take(2)?.joinToString("・").orEmpty()
                            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        TargetPill(t) { platformTarget = t }
                    }
                }
            }
        }
    }

    platformTarget?.let { t ->
        OpenPlatformDialog(vm, t) { platformTarget = null }
    }
}

/** 點擊時預設開啟的平台小牌子；點一下可以直接換平台。 */
@Composable
fun TargetPill(t: ChatThread, compact: Boolean = false, onClick: () -> Unit) {
    val target = RealmOpener.target(t)
    val bg = target.platform?.tint() ?: MaterialTheme.colorScheme.secondaryContainer
    val fg = if (target.platform != null) Color.White else MaterialTheme.colorScheme.onSecondaryContainer
    Box(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .clickable(onClickLabel = "設定 ${t.name} 預設開啟平台", onClick = onClick)
            .semantics { contentDescription = "${t.name} 預設開啟 ${target.label}" }
            .padding(horizontal = if (compact) 7.dp else 9.dp, vertical = if (compact) 3.dp else 5.dp),
    ) {
        Text(
            target.label,
            color = fg,
            style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun UnreadPill(unread: Int, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Box(
        modifier
            .clip(CircleShape)
            .background(c.primary)
            .border(2.dp, c.surface, CircleShape)
            .heightIn(min = 22.dp)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (unread > 99) "99+" else "$unread",
            color = c.onPrimary,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
        )
    }
}

/** 長按領域裡某間聊天室的動作選單。 */
@Composable
private fun RealmItemMenu(
    vm: MainViewModel,
    realm: Realm,
    member: RealmMember,
    go: (String) -> Unit,
    onPickPlatform: () -> Unit,
    onClose: () -> Unit,
) {
    val ctx = LocalContext.current
    val t = member.thread
    val target = RealmOpener.target(t)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(t.name) },
        confirmButton = { TextButton(onClose) { Text("關閉") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                KmButton("預設開啟：${target.label}", onPickPlatform, Modifier.fillMaxWidth(), "🚀", Tone.FILLED)
                KmButton("看 KM 人脈對話紀錄", { onClose(); go("chat/${t.key}") }, Modifier.fillMaxWidth(), "💬")
                Platform.entries.forEach { p ->
                    val doors = t.doors(p).filter { it.room != null || ReplyHub.webLink(p, it.account) != null }
                    doors.forEach { d ->
                        val label = if (doors.size == 1) p.label else t.label(d)
                        KmButton("這次打開 $label", {
                            onClose()
                            vm.read(t)
                            ReplyHub.open(ctx, p, d.room?.id, d.account.ifEmpty { null }, d.room?.name ?: t.name)?.let { toast(ctx, it) }
                        }, Modifier.fillMaxWidth(), "↗️")
                    }
                }
                if (t.person != null) KmButton("看個人資料", { onClose(); go("profile/${t.key}") }, Modifier.fillMaxWidth(), "👤")
                KmButton("從「${realm.name}」拿掉", {
                    vm.km.realms.setMember(realm.id, member.rawKey, false)
                    if (member.rawKey != t.key) vm.km.realms.setMember(realm.id, t.key, false)
                    onClose()
                }, Modifier.fillMaxWidth(), "➖", Tone.DANGER)
            }
        },
    )
}

/** 設定「點擊這間聊天室時預設開啟哪個聊天平台」。 */
@Composable
fun OpenPlatformDialog(vm: MainViewModel, t: ChatThread, onClose: () -> Unit) {
    val options = remember(t) { RealmOpener.options(t) }
    val now = t.mark.openWith
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("點擊「${t.name}」時預設開啟") },
        confirmButton = { TextButton(onClose) { Text("取消") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.forEach { (v, label) ->
                    val selected = v == now
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                vm.mark(t) { it.copy(openWith = v) }
                                onClose()
                            }
                            .heightIn(min = 48.dp)
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text((if (selected) "● " else "○ ") + label, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        },
    )
}

/** 從聊天列表或聊天室裡，把某間聊天室一次放進一個或多個領域。 */
@Composable
fun PutInRealmDialog(vm: MainViewModel, t: ChatThread, go: (String) -> Unit, onClose: () -> Unit) {
    val realms by vm.km.realms.state.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(realms.isEmpty()) }

    if (creating) {
        RealmEditorDialog(
            initialName = "",
            initialEmoji = "🌐",
            initialMode = RealmMode.LIST,
            existingNames = realms.map { it.name }.toSet(),
            onDismiss = { if (realms.isEmpty()) onClose() else creating = false },
        ) { name, emoji, mode ->
            val created = vm.km.realms.add(name, emoji, mode, listOf(t.key))
            onClose()
            go("realm/${created.id}")
        }
        return
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("把「${t.name}」放進哪個領域？") },
        confirmButton = { TextButton(onClose) { Text("完成") } },
        dismissButton = { TextButton({ creating = true }) { Text("➕ 新領域") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("同一個聊天室可以同時放進好幾個領域。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                realms.forEach { r ->
                    val keys = listOf(t.key) + t.rooms.map { it.id }
                    val inRealm = r.members.any { it in keys }
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                if (inRealm) keys.forEach { vm.km.realms.setMember(r.id, it, false) }
                                else vm.km.realms.setMember(r.id, t.key, true)
                            }
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Checkbox(inRealm, null)
                        Text("${r.emoji} ${r.name}", Modifier.weight(1f), fontWeight = FontWeight.Medium)
                        Text("${r.mode.icon} ${r.mode.label}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
    )
}

/** 建立或修改領域的名稱、圖示與預設畫面模式。 */
@Composable
private fun RealmEditorDialog(
    initialName: String,
    initialEmoji: String,
    initialMode: RealmMode,
    existingNames: Set<String>,
    isEdit: Boolean = false,
    onDismiss: () -> Unit,
    onSave: (name: String, emoji: String, mode: RealmMode) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var emoji by remember { mutableStateOf(initialEmoji) }
    var mode by remember { mutableStateOf(initialMode) }
    val presets = listOf("工作", "家人", "好朋友", "專案群組", "客戶") - existingNames

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isEdit) "修改領域" else "建立新的領域") },
        confirmButton = {
            TextButton({ onSave(name.trim(), emoji, mode) }, enabled = name.isNotBlank()) {
                Text(if (isEdit) "儲存" else "下一步：選聊天室")
            }
        },
        dismissButton = { TextButton(onDismiss) { Text("取消") } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("領域名稱") },
                    placeholder = { Text("例如：工作、遊戲群") },
                    singleLine = true,
                )
                if (!isEdit && presets.isNotEmpty()) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        presets.forEach { p -> FilterChip(name == p, { name = p }, { Text(p) }) }
                    }
                }
                Text("小圖示", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Realm.EMOJIS.forEach { e ->
                        FilterChip(emoji == e, { emoji = e }, { Text(e) })
                    }
                }
                Text("排列方式（隨時可以切換）", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RealmMode.entries.forEach { m ->
                        FilterChip(mode == m, { mode = m }, { Text("${m.icon} ${m.label}") })
                    }
                }
            }
        },
    )
}
