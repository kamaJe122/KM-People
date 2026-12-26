package com.kamaje122.kmpeople.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kamaje122.kmpeople.core.AppLock
import com.kamaje122.kmpeople.core.Phone
import com.kamaje122.kmpeople.core.SecretBox
import com.kamaje122.kmpeople.core.SyncState
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.notion.NotionDb
import com.kamaje122.kmpeople.notion.NotionException
import com.kamaje122.kmpeople.ui.MainViewModel
import com.kamaje122.kmpeople.ui.common.BackButton
import com.kamaje122.kmpeople.ui.common.Clip
import com.kamaje122.kmpeople.ui.common.KmButton
import com.kamaje122.kmpeople.ui.common.PlatformTag
import com.kamaje122.kmpeople.ui.common.Tone
import com.kamaje122.kmpeople.ui.common.hasBiometric
import com.kamaje122.kmpeople.ui.theme.LocalKm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val TITLES = listOf("這是什麼", "連接 Notion", "讀取通知", "上鎖", "不要被關掉")
const val PORTAL = "https://app.notion.com/developers/connections"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(vm: MainViewModel, start: Int = 0, onDone: () -> Unit) {
    val s = LocalKm.current; val ctx = LocalContext.current
    var step by rememberSaveable { mutableIntStateOf(start.coerceIn(0, TITLES.lastIndex)) }
    var access by remember { mutableStateOf(Phone.hasAccess(ctx)) }
    var battery by remember { mutableStateOf(Phone.ignoresBattery(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { access = Phone.hasAccess(ctx); battery = Phone.ignoresBattery(ctx) }
    val back: () -> Unit = { if (step > start) step-- else onDone() }
    BackHandler(onBack = back)
    val done = listOf(true, s.notionDb.isNotEmpty(), access, s.locked, battery)
    Scaffold(
        topBar = {
            Column {
                TopAppBar(title = { Text("第 ${step + 1} 步　${TITLES[step]}", fontWeight = FontWeight.Bold) }, navigationIcon = { BackButton(back) })
                LinearProgressIndicator({ (step + 1f) / TITLES.size }, Modifier.fillMaxWidth())
            }
        },
        bottomBar = {
            Surface(shadowElevation = 6.dp) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp, 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    KmButton(
                        if (step == TITLES.lastIndex) "開始使用" else if (done[step]) "下一步" else "先跳過",
                        { if (step == TITLES.lastIndex) onDone() else step++ }, Modifier.weight(1f), tone = if (done[step]) Tone.FILLED else Tone.TONAL,
                    )
                }
            }
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad).imePadding().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            when (step) {
                0 -> Intro()
                1 -> NotionStep(vm)
                2 -> AccessStep(access)
                3 -> LockStep(vm)
                else -> BatteryStep(battery)
            }
        }
    }
}

/** 一張圖講完：七個平台 → 一個人一間聊天室。 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Intro() {
    val c = MaterialTheme.colorScheme
    Text("每個人一間聊天室", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) { Platform.entries.forEach { PlatformTag(it, Modifier.padding(2.dp)) } }
        Text("🔔 對方傳來的通知", style = MaterialTheme.typography.labelLarge)
        Text("⬇️")
        Surface(shape = RoundedCornerShape(20.dp), color = c.primaryContainer, contentColor = c.onPrimaryContainer) {
            Column(Modifier.widthIn(max = 300.dp).fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("👤 王小明", fontWeight = FontWeight.Bold)
                Text("📞 電話　🎂 生日　🤝 關係", style = MaterialTheme.typography.bodyMedium)
                listOf(Platform.LINE to "明天幾點？", Platform.IG to "照片好讚", Platform.DC to "上線了嗎").forEach { (p, t) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { PlatformTag(p); Surface(shape = RoundedCornerShape(12.dp), color = c.surface) { Text(t, Modifier.padding(10.dp, 5.dp)) } }
                }
            }
        }
        Text("⬆️")
        Text("📓 Notion 通訊錄的個人資料", style = MaterialTheme.typography.labelLarge)
    }
    Card("先知道這三件事") {
        Text("🟢 從今天開始記，以前的對話不會出現。")
        Text("🟡 你在 LINE 裡面自己打的字，通知裡沒有，所以記不到；從這裡回覆的才記得到。")
        Text("🔒 資料只放在這支手機。你按「存到 Notion」時，才會改到 Notion。")
    }
}

@Composable
private fun NotionStep(vm: MainViewModel) {
    val ctx = LocalContext.current; val s = LocalKm.current; val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val sync by vm.syncState.collectAsStateWithLifecycle()
    var token by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var list by remember { mutableStateOf<List<NotionDb>?>(null) }
    var redo by rememberSaveable { mutableStateOf(false) }
    val calendar = remember { Phone.hasCalendar(ctx) }
    var reuse by rememberSaveable { mutableStateOf(calendar) }

    fun choose(db: NotionDb) {
        SecretBox.setToken(ctx, token)
        vm.set { it.copy(notionDb = db.id, notionDbName = db.name, lastSync = 0) }
        list = null; redo = false; token = ""; Clip.clear(ctx); vm.syncNow()
    }
    fun check() {
        busy = true; error = ""; list = null
        scope.launch {
            try {
                val dbs = withContext(Dispatchers.IO) { vm.km.sync.api(token.trim()).databases() }
                if (dbs.isEmpty()) error = "金鑰是對的，但它還看不到任何資料庫。$SHARE"
                else list = dbs.sortedByDescending(::looksLikeContacts)
            } catch (e: NotionException) { error = e.message!! }
            busy = false
        }
    }

    if (s.notionDb.isNotEmpty() && !redo) {
        Card("✅ 已連接「${s.notionDbName}」") {
            when (val x = sync) {
                is SyncState.Running -> { Text("正在讀取… ${if (x.count > 0) "${x.count} 筆" else ""}"); LinearProgressIndicator(Modifier.fillMaxWidth()) }
                is SyncState.Done -> Text("讀到 ${x.people} 個人")
                is SyncState.Failed -> Text("⚠️ ${x.message}", color = MaterialTheme.colorScheme.error)
                else -> Text("通訊錄會自動更新")
            }
        }
        KmButton("換一把金鑰或資料庫", { redo = true }, Modifier.fillMaxWidth(), tone = Tone.OUTLINE)
        return
    }
    // 貼金鑰的地方，兩條路共用
    val entry: @Composable ColumnScope.() -> Unit = {
        OutlinedTextField(token, { token = it.trim(); error = "" }, Modifier.fillMaxWidth(), label = { Text("Notion 金鑰") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { keyboard?.hide(); if (token.length > 10 && !busy) check() }), isError = error.isNotEmpty())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KmButton("貼上", { token = Clip.paste(ctx); error = "" }, Modifier.weight(1f), "📋")
            KmButton(if (busy) "檢查中…" else "檢查", { keyboard?.hide(); check() }, Modifier.weight(1f), tone = Tone.FILLED, enabled = token.length > 10 && !busy)
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error.isNotEmpty()) Text("⚠️ $error", color = MaterialTheme.colorScheme.error)
        Text("金鑰會加密存在這支手機裡，不會傳到 Notion 以外的地方。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (reuse) {
        Text("KM 行事曆用的是同一種 Notion 金鑰，複製過來就好，不用重做。")
        NumberCard(1, "複製 KM 行事曆的金鑰") {
            if (calendar) KmButton("打開 KM 行事曆", { Phone.openCalendarKey(ctx) }, Modifier.fillMaxWidth(), "📅", Tone.FILLED)
            else Text("打開 KM 行事曆 → 設定中心 → 同步更新")
            Text("往下找到「Notion 日曆資料庫串接」，照紅框做：")
            KeySketch()
        }
        NumberCard(2, "回來貼上") { entry() }
        KmButton("沒有金鑰，做一把新的", { reuse = false; error = "" }, Modifier.fillMaxWidth(), "🆕", Tone.OUTLINE)
    } else {
        KmButton("我已經有 KM 行事曆的金鑰", { reuse = true; error = "" }, Modifier.fillMaxWidth(), "🔑")
        Text("在 Notion 做一把只能打開通訊錄的鑰匙，貼進來就好。只要做一次。")
        NumberCard(1, "做一把鑰匙") {
            Text("打開 Notion 開發者頁面，點「建立新連線（Create a new connection）」，名稱填 KM 人脈。")
            KmButton("打開 Notion 開發者頁面", { Phone.view(ctx, PORTAL) }, Modifier.fillMaxWidth(), "🌐")
        }
        NumberCard(2, "三個都打勾") {
            Text("到「設定（Configuration）」分頁：")
            Sketch("設定 Configuration", POWERS, ring = 0..2)
            Text("只想看、不想在 App 裡改的話，只勾第一個也可以。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        NumberCard(3, "只給它看通訊錄") {
            Text("到「內容存取（Content access）」分頁 → 編輯權限（Edit access），只勾通訊錄：")
            Sketch("內容存取 Content access", listOf("人脈存摺" to true, "其他頁面" to false), ring = 0..0)
        }
        NumberCard(4, "貼上金鑰") {
            Text("回到「設定（Configuration）」分頁，複製金鑰（API token，ntn_ 開頭），貼到這裡：")
            entry()
        }
    }
    list?.let { dbs ->
        AlertDialog(
            onDismissRequest = { list = null }, title = { Text("哪一個是通訊錄？") }, confirmButton = { TextButton({ list = null }) { Text("取消") } },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    dbs.forEachIndexed { i, d -> KmButton(d.name, { choose(d) }, Modifier.fillMaxWidth(), if (i == 0 && looksLikeContacts(d) > 0) "👉" else "📄", if (i == 0 && looksLikeContacts(d) > 0) Tone.FILLED else Tone.TONAL) }
                    Text("沒有看到通訊錄？$SHARE", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
        )
    }
}

private const val SHARE = "到 Notion 打開這把金鑰的連線 → 內容存取（Content access）→ 編輯權限（Edit access）→ 勾「人脈存摺」，再回來按一次檢查。"

/** 要能看、能改、能新增，Notion 那邊要打開的三個權限 */
internal val POWERS = listOf("讀取內容（Read content）" to true, "更新內容（Update content）" to true, "新增內容（Insert content）" to true)

/** 名稱或欄位像通訊錄的排前面 */
internal fun looksLikeContacts(d: NotionDb): Int {
    var n = 0
    if (Regex("人脈|通訊錄|聯絡人|名片|contact|people", RegexOption.IGNORE_CASE).containsMatchIn(d.name)) n += 5
    for (w in listOf("phone", "電話", "手機", "生日", "出生", "line", "綽號", "關係")) if (d.fields.any { it.contains(w, true) }) n++
    return n
}

@Composable
private fun AccessStep(access: Boolean) {
    val ctx = LocalContext.current
    if (access) Card("✅ 已經可以讀取通知") { Text("只會看 ${Platform.names}，其他 App 的通知一律略過。") }
    else {
        Text("打開之後，這七個平台的通知才會變成聊天紀錄。其他 App 的通知一律略過。")
        Sketch("通知存取權", listOf("允許通知存取　KM 人脈" to true), ring = 0..0)
        KmButton("打開設定", { Phone.openAccess(ctx) }, Modifier.fillMaxWidth(), "🔔", Tone.FILLED)
        Card("開關是灰色的、按不動？") {
            Text("Android 會先擋住不是從商店安裝的 App。解開的方法：")
            Text("① 按下面的按鈕打開「應用程式資訊」")
            Text("② 右上角 ⋮ → 允許受限制的設定")
            Text("③ 回到這裡，再打開一次")
            KmButton("打開應用程式資訊", { Phone.appInfo(ctx) }, Modifier.fillMaxWidth(), tone = Tone.OUTLINE)
        }
    }
    Card("這些 App 也要能「顯示內容」") { Text("如果通知只寫「你有新訊息」，就記不到內容。以 LINE 為例：\nLINE → 設定 → 提醒 → 打開「顯示訊息內容」。被你關掉提醒的聊天室也記不到。") }
}

@Composable
private fun LockStep(vm: MainViewModel) {
    val s = LocalKm.current; var ask by remember { mutableStateOf(false) }
    if (s.locked) Card("✅ 已經上鎖") { Text("打開 App 要輸入密碼" + if (hasBiometric(LocalContext.current)) "或指紋。" else "。") }
    else {
        Text("🔐", Modifier.fillMaxWidth(), style = MaterialTheme.typography.displayMedium, textAlign = TextAlign.Center)
        Text("這裡會有大家的電話、地址和你們的對話。手機借人或弄丟時，多一道鎖比較安心。")
        KmButton("設定密碼", { ask = true }, Modifier.fillMaxWidth(), "🔒", Tone.FILLED)
    }
    if (ask) PinDialog(vm) { ask = false }
}

@Composable
fun PinDialog(vm: MainViewModel, onClose: () -> Unit) {
    var a by remember { mutableStateOf("") }; var b by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() }, title = { Text("設定密碼") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                @Composable fun field(v: String, label: String, set: (String) -> Unit) = OutlinedTextField(v, { set(it.filter(Char::isDigit).take(12)) }, label = { Text(label) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                field(a, "4 到 12 個數字") { a = it }; field(b, "再輸入一次") { b = it }
                if (b.isNotEmpty() && a != b) Text("兩次不一樣", color = MaterialTheme.colorScheme.error)
                Text("忘記密碼的話，只能移除 App 重裝，手機裡的對話紀錄會不見。建議定期備份。", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && a.length >= 4 && a == b, onClick = {
                busy = true
                // 用整個 App 的工作去算：就算中途離開這一頁，也一定會鎖好
                val job = vm.km.scope.launch(Dispatchers.Default) { val h = AppLock.hash(a); AppLock.unlocked.value = true; vm.set { it.copy(pinHash = h) } }
                scope.launch { job.join(); onClose() }
            }) { Text(if (busy) "設定中…" else "上鎖") }
        },
        dismissButton = { TextButton(onClose, enabled = !busy) { Text("取消") } },
    )
}

@Composable
private fun BatteryStep(ok: Boolean) {
    val ctx = LocalContext.current; val (brand, steps) = Phone.batteryGuide()
    if (ok) Card("✅ 省電功能不會把它關掉") { Text("可以開始用了。") }
    else {
        Text("手機為了省電，可能會把它關掉，關掉的時候訊息就記不到。")
        Card("$brand 這樣設定") { steps.forEachIndexed { i, t -> Text("${"①②③④⑤"[i]} $t") } }
        KmButton("打開省電設定", { Phone.openBattery(ctx) }, Modifier.fillMaxWidth(), "🔋", Tone.FILLED)
    }
}

@Composable
private fun Card(title: String, content: @Composable ColumnScope.() -> Unit) = Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Text(title, fontWeight = FontWeight.Bold); content() }
}

@Composable
private fun NumberCard(n: Int, title: String, content: @Composable ColumnScope.() -> Unit) = Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) { Text("$n", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold) }
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        content()
    }
}

/** 畫面示意圖：紅框就是要注意的地方。 */
@Composable
internal fun Sketch(title: String, rows: List<Pair<String, Boolean>>, ring: IntRange) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().border(2.dp, c.outline, RoundedCornerShape(16.dp)).background(c.surface, RoundedCornerShape(16.dp)).padding(12.dp).clearAndSetSemantics { }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
        rows.forEachIndexed { i, (t, on) ->
            Row((if (i in ring) Modifier.border(3.dp, Color(0xFFE53935), RoundedCornerShape(12.dp)) else Modifier).fillMaxWidth().padding(10.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t, Modifier.weight(1f), color = if (on) c.onSurface else c.onSurface.copy(alpha = .55f))
                Text(if (on) "✅" else "⬜")
            }
        }
    }
}

/** KM 行事曆「同步更新」那一頁的示意圖（字和它的畫面一樣）：先點哪裡、再複製哪裡、不要按哪裡。 */
@Composable
private fun KeySketch() {
    val c = MaterialTheme.colorScheme; val red = Color(0xFFE53935); val small = MaterialTheme.typography.labelLarge
    @Composable fun step(text: String, what: String) = Row(Modifier.border(3.dp, red, RoundedCornerShape(12.dp)).fillMaxWidth().padding(12.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f)); Text(what, color = red, fontWeight = FontWeight.Bold, style = small)
    }
    Column(Modifier.fillMaxWidth().border(2.dp, c.outline, RoundedCornerShape(16.dp)).background(c.surface, RoundedCornerShape(16.dp)).padding(12.dp).clearAndSetSemantics { }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Notion 日曆資料庫串接", fontWeight = FontWeight.Bold, style = small)
        step("Token／權限管理 ▾", "① 點開")
        step("ntn_••••••••", "② 長按 → 複製")
        Text("🚫 不要按「中斷」，行事曆會斷線", Modifier.padding(12.dp, 0.dp), color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}
