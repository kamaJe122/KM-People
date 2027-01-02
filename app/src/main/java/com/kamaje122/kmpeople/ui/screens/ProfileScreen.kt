package com.kamaje122.kmpeople.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kamaje122.kmpeople.core.Matcher
import com.kamaje122.kmpeople.core.Courier
import com.kamaje122.kmpeople.core.Phone
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.kamaje122.kmpeople.core.ReplyHub
import com.kamaje122.kmpeople.core.SecretBox
import com.kamaje122.kmpeople.data.ChatRoom
import com.kamaje122.kmpeople.data.Person
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.notion.Field
import com.kamaje122.kmpeople.notion.NotionParser
import com.kamaje122.kmpeople.ui.ChatThread
import com.kamaje122.kmpeople.ui.MainViewModel
import com.kamaje122.kmpeople.ui.common.Avatar
import com.kamaje122.kmpeople.ui.common.BackButton
import com.kamaje122.kmpeople.ui.common.Block
import com.kamaje122.kmpeople.ui.common.Clip
import com.kamaje122.kmpeople.ui.common.KmButton
import com.kamaje122.kmpeople.ui.common.PlatformTag
import com.kamaje122.kmpeople.ui.common.Tone
import com.kamaje122.kmpeople.ui.common.When
import com.kamaje122.kmpeople.ui.common.toast
import com.kamaje122.kmpeople.ui.theme.LocalKm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 欄位分類：照名稱關鍵字，認不出來的放「其他」。 */
internal fun groupOf(name: String): String = when {
    Regex("公司|職|工作|產業|學校|學歷").containsMatchIn(name) -> "💼 工作"
    Regex("關係|朋友|家人|家族|社團|代表人|婚|伴侶|介紹|認識|人脈").containsMatchIn(name) -> "🤝 關係"
    Regex("年齡|星座|生肖|性別|生命靈數|血型|興趣|喜好|生日|歲").containsMatchIn(name) -> "🙂 個性與背景"
    Regex("互動|交流|提醒|聯絡|溫暖|拜訪|due", RegexOption.IGNORE_CASE).containsMatchIn(name) -> "⏰ 互動和提醒"
    else -> "📋 其他"
}
internal val ORDER = listOf("💼 工作", "🤝 關係", "🙂 個性與背景", "⏰ 互動和提醒", "📋 其他")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProfileScreen(vm: MainViewModel, id: String, go: (String) -> Unit, back: () -> Unit) {
    val ctx = LocalContext.current
    val home by vm.home.collectAsStateWithLifecycle()
    val p = home.byId[id]
    if (p == null) { if (home.loaded) LaunchedEffect(Unit) { back() }; return }
    val call = rememberCaller(); val scope = rememberCoroutineScope(); val seen by remember(id) { vm.days(id) }.collectAsStateWithLifecycle(emptyList()); val cares = remember(p) { p.cares() }
    val t = home.thread(id); val canEdit = LocalKm.current.notionDb.isNotEmpty()
    var showSecret by remember { mutableStateOf(false) }
    val secrets by androidx.compose.runtime.produceState(emptyList<Field>(), p.secrets, showSecret) { value = if (showSecret) withContext(Dispatchers.Default) { NotionParser.fromJson(SecretBox.open(p.secrets)) } else emptyList() }
    val groups = remember(p.fields) { NotionParser.fromJson(p.fields).filterNot { it.type == "rollup" && it.value == "0" || NotionParser.platformOf(it) != null || NotionParser.isPhone(it.name, it.type) }.groupBy { groupOf(it.name) } }
    LaunchedEffect(id) { withContext(Dispatchers.IO) { vm.km.sync.notes(p) } }

    Scaffold(topBar = { TopAppBar(title = { Text("個人資料") }, navigationIcon = { BackButton(back) }) }) { pad ->
        Column(Modifier.fillMaxSize().padding(top = pad.calculateTopPadding()).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Avatar(p.name, p.id, t?.rooms.orEmpty().map { it.id }, 96.dp, emoji = p.icon)
                cares.forEach { Text("⛔ $it", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center) }
                Text(p.name + home.tail(p), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                val sub = listOf(p.realName.takeIf { it != p.name }.orEmpty(), p.nick, p.job).filter { it.isNotEmpty() }.joinToString("・")
                if (sub.isNotEmpty()) Text(sub, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                if (p.tagList.isNotEmpty()) Text(p.tagList.joinToString("  ") { "#$it" }, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
                home.labels[id]?.let { Text("👪 $it", color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center) }
                if (seen.isNotEmpty()) { val from = termStart(); Text("這學期聯絡 ${seen.count { it >= from.toString() }} 次・上次 ${day(java.time.LocalDate.parse(seen[0]))}・全部 ${seen.size} 次", style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center) }
                if (t != null && t.mark.warn.isNotEmpty()) Text("⚠️ ${t.mark.warn}", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                if (p.gone) Text("⚠️ Notion 裡已經沒有這個人，這是最後一次讀到的資料", color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
            }
            if (!p.gone && canEdit) KmButton("編輯資料", { go("edit/$id") }, Modifier.fillMaxWidth(), "✏️", Tone.FILLED)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (p.phone.isNotEmpty()) { KmButton("打電話", { call(p) }, icon = "📞") }
                KmButton("聊天室", { go("chat/$id") }, icon = "💬")
                if (p.address.isNotEmpty()) KmButton("地圖", { Phone.map(ctx, p.address) }, icon = "📍")
            }
            Block("💬 聊天平台") {
                val th = t ?: ChatThread(id, p, emptyList())
                Platform.entries.forEach { x ->
                    val doors = th.doors(x); val own = p.own(x); fun edit(n: Int?): (() -> Unit)? = if (canEdit && !p.gone) ({ go("account/$id/${x.id}/${n ?: "new"}") }) else null
                    if (doors.isEmpty()) PlatformRow(x, null, "", p.name, edit(0), null)
                    doors.forEachIndexed { i, d -> PlatformRow(x, d.room, d.account, p.name, edit(own.indexOf(d.account).takeIf { it >= 0 }), if (i == doors.lastIndex && own.isNotEmpty()) edit(null) else null) }
                }
                if (canEdit && !p.gone) Text("點帳號可以修改，按 ＋ 再加一個", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Block("📞 聯絡方式") {
                p.accounts(Platform.SMS).forEachIndexed { i, n -> Line(if (i == 0) "電話" else "電話 ${i + 1}", n) }; Line("Email", p.email) { Phone.mail(ctx, p.email) }
                Line("地址", p.address)
                Line("生日", p.birthday + (When.birthday(p.birthday)?.let { (d, age) -> if (d == 0) "（今天滿 $age 歲！）" else "（$d 天後滿 $age 歲）" } ?: ""))
                if (listOf(p.phone, p.email, p.address, p.birthday).all { it.isEmpty() }) Text("還沒有填，按上面的「編輯資料」就能填", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Block("👪 家長") {
                home.kin[id].orEmpty().forEach { k -> val m = home.byId[k.id]!!
                    Row(Modifier.fillMaxWidth().clickable { go("chat/${k.id}") }.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Avatar(m.name, m.id, home.thread(m.id)?.rooms.orEmpty().map { it.id }, 38.dp, emoji = m.icon)
                        Column(Modifier.weight(1f)) { Text(m.name, fontWeight = FontWeight.Medium); Text(k.role, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        if (t?.mark?.kin.orEmpty().any { it.id == k.id }) KmButton("拿掉", { vm.mark(t!!) { x -> x.copy(kin = x.kin.filter { it.id != k.id }) } }, tone = Tone.OUTLINE)
                    }
                }
                if (home.kin[id].isNullOrEmpty()) Text("加了之後，家長傳訊息時名字旁邊會寫「${p.name}的媽媽」。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                KmButton("加家長", { go("kin/$id") }, Modifier.fillMaxWidth(), "➕", Tone.OUTLINE)
            }
            if (t != null && t.rooms.isNotEmpty()) KmButton("照片、檔案、連結", { go("files/$id") }, Modifier.fillMaxWidth(), "🗂")
            if (p.address.isNotBlank()) WayBlock(p.address, go) { x -> val th = home.thread(id)!!; scope.launch(Dispatchers.Main) { if (Courier.send(ctx, th, Courier.room(ctx, th), x)) toast(ctx, "✅ 已傳給 ${p.name}：$x") } }
            ORDER.forEach { g -> groups[g]?.let { fs -> Block(g) { fs.forEach { Line(it.name, it.value) } } } }
            val days = home.people.filter { it.parent == id && !it.gone }
            if (days.isNotEmpty()) Block("🎉 重要節日") { days.sortedBy { it.birthday }.forEach { d -> Line(d.birthday.ifEmpty { "日期未填" }, d.name) } }
            if (p.secrets.isNotEmpty()) Block("🔒 機密資料") {
                if (!showSecret) { Text("身分證字號、收入這類資料，加密保存。", color = MaterialTheme.colorScheme.onSurfaceVariant); KmButton("顯示", { showSecret = true }, Modifier.fillMaxWidth(), "👁") }
                else {
                    secrets.forEach { f -> Line(f.name, f.value, sensitive = true) }
                    KmButton("藏起來", { showSecret = false }, Modifier.fillMaxWidth())
                }
            }
            if (p.notes.isNotEmpty()) Block("📝 Notion 裡的筆記") { SelectionContainer { Text(p.notes) } }
            Block("🔗 他的聊天室") {
                if (t == null || t.rooms.isEmpty()) Text("還沒有。收到他的訊息後會出現在這裡。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                t?.rooms.orEmpty().forEach { r ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Platform.of(r.platform)?.let { PlatformTag(it) }
                        Column(Modifier.weight(1f)) { Text(r.name); if (r.autoLinked) Text("自動認出來的", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        KmButton("不是他", { vm.detach(r.id) }, tone = Tone.OUTLINE)
                    }
                }
                if (!p.gone) KmButton("加入他的另一個帳號", { go("merge/$id") }, Modifier.fillMaxWidth(), "🔗")
            }
            if (p.url.isNotEmpty()) KmButton("在 Notion 打開", { Phone.view(ctx, p.url) }, Modifier.fillMaxWidth(), "📓", Tone.OUTLINE)
            Box(Modifier.padding(bottom = 24.dp))
        }
    }
}

/** 一個帳號一行：填過就能打開，沒填過就按 ➕。點左邊的文字可以改；[more] 是同平台再加一個。 */
@Composable
private fun PlatformRow(x: Platform, room: ChatRoom?, a: String, fallbackName: String, edit: (() -> Unit)?, more: (() -> Unit)?) {
    val ctx = LocalContext.current; val known = a.isNotEmpty() || room != null
    val shown = if (a.isEmpty()) (if (room != null) "${room.name}\n" + (if (edit != null) "點這裡填帳號" else "收過訊息") else "還沒填") else if (x == Platform.SMS || x == Platform.WHATSAPP) a else Matcher.account(a)
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.width(72.dp)) { PlatformTag(x) }
        Text(shown, (if (edit != null) Modifier.clickable(onClickLabel = "改 ${x.label}", onClick = edit) else Modifier).weight(1f).padding(vertical = 12.dp), color = if (a.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (more != null) IconButton(more) { Text("＋", Modifier.semantics { contentDescription = "再加一個 ${x.label}" }, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary) }
        if (known) KmButton("打開", { ReplyHub.open(ctx, x, room?.id, a.ifEmpty { null }, room?.name ?: fallbackName)?.let { toast(ctx, it) } }, Modifier.semantics { contentDescription = "打開 ${x.label}" }, icon = "↗️")
        else if (edit != null) KmButton("加入", edit, Modifier.semantics { contentDescription = "加 ${x.label}" }, icon = "➕", tone = Tone.OUTLINE)
    }
}

/** 把還不知道是誰的聊天室，併進 [id] 這個人。可以一次加好幾間。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MergeScreen(vm: MainViewModel, id: String, go: (String) -> Unit, back: () -> Unit) {
    val home by vm.home.collectAsStateWithLifecycle(); val p = home.byId[id]; var q by rememberSaveable { mutableStateOf("") }
    if (p == null) { if (home.loaded) LaunchedEffect(Unit) { back() }; return }
    val mine = home.thread(id)
    Scaffold(topBar = { TopAppBar(title = { Text("${p.name} 的另一個帳號") }, navigationIcon = { BackButton(back) }) }) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                if (mine != null && mine.rooms.isNotEmpty()) Text("已經放在一起：" + mine.chats.joinToString("、") { mine.label(it) }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("哪一間也是他？對話會併進來，之後的訊息也會。", Modifier.padding(vertical = 8.dp), fontWeight = FontWeight.Bold)
                SearchField(q, "找聊天室的名字", Modifier.padding(vertical = 4.dp)) { q = it }
            }
            val list = home.threads.filter { it.unknown && it.name.contains(q.trim(), true) }
            items(list, { it.key }) { t ->
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    t.lastPlatform?.let { PlatformTag(it) }
                    Column(Modifier.weight(1f)) { Text(t.name, fontWeight = FontWeight.Medium); Text(t.lastText, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    KmButton("是他", { vm.assign(t.key, id) }, Modifier.semantics { contentDescription = "${t.name} 是他" }, tone = Tone.FILLED)
                }
            }
            if (list.isEmpty()) item { Empty("💬", "沒有還沒認出來的聊天室", "他用另一個帳號傳訊息來，就會出現在這裡。") }
            item {
                if (LocalKm.current.notionDb.isNotEmpty() && !p.gone) Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("還沒傳過訊息？先把帳號填好，之後會自動認得他。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    KmButton("到個人資料填帳號", { go("profile/$id") }, Modifier.fillMaxWidth(), "✏️", Tone.OUTLINE)
                }
            }
        }
    }
}

/** 一行資料，點了就複製（或做 [onClick]）；空的不顯示。 */
@Composable
private fun Line(label: String, value: String, sensitive: Boolean = false, onClick: (() -> Unit)? = null) {
    if (value.isEmpty()) return
    val ctx = LocalContext.current
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (onClick == null) "複製" else "打開") { if (onClick != null) onClick() else Clip.copy(ctx, value, "已複製$label", sensitive) }.heightIn(min = 40.dp).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.width(104.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    }
}

/** 「這是誰？」：從通訊錄選一個人。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinkScreen(vm: MainViewModel, roomId: String, go: (String) -> Unit, back: () -> Unit, /** 連續處理時：第幾個、跳過 */ step: String = "", skip: (() -> Unit)? = null, onDone: (String) -> Unit) {
    val home by vm.home.collectAsStateWithLifecycle()
    val room = home.threads.flatMap { it.rooms }.firstOrNull { it.id == roomId }
    var q by rememberSaveable { mutableStateOf("") }
    val guess: List<Person> = remember(room?.name, home.people) { room?.let { vm.suggestions(it, home.people) }.orEmpty() }
    Scaffold(topBar = {
        TopAppBar(navigationIcon = { BackButton(back) }, title = {
            Column { Text("這是誰？" + if (step.isEmpty()) "" else "　$step", fontWeight = FontWeight.Bold); Text("${Platform.of(room?.platform.orEmpty())?.label ?: ""}「${room?.name.orEmpty()}」", style = MaterialTheme.typography.bodySmall) }
        }, actions = { if (skip != null) KmButton("先跳過", skip, tone = Tone.OUTLINE) })
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(top = pad.calculateTopPadding())) {
            room?.lastText?.takeIf { step.isNotEmpty() && it.isNotEmpty() }?.let { Text("最近說：$it", Modifier.padding(16.dp, 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            SearchField(q, "找名字、綽號、電話", Modifier.padding(16.dp, 4.dp)) { q = it }
            if (LocalKm.current.notionDb.isNotEmpty()) KmButton("通訊錄沒有他，新增一位", { go("new/$roomId") }, Modifier.fillMaxWidth().padding(16.dp, 4.dp), "➕")
            fun choose(p: Person) { vm.assign(roomId, p.id); onDone(p.id) }
            LazyColumn(Modifier.fillMaxSize()) {
                if (q.isEmpty() && guess.isNotEmpty()) { item { Heading("可能是") }; items(guess, { "g" + it.id }) { p -> PersonRow(p, home.thread(p.id), { choose(p) }, false, home) } }
                val list = home.contacts.filter { it.matches(q) }
                item { Heading("通訊錄") }
                items(list, { it.id }) { p -> PersonRow(p, home.thread(p.id), { choose(p) }, false, home) }
                if (list.isEmpty()) item { Empty("🔍", "通訊錄裡沒有", "按上面的「新增一位」，就會寫進 Notion。") }
            }
        }
    }
}
