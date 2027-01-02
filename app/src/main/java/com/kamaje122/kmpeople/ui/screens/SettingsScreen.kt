package com.kamaje122.kmpeople.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.os.Build
import com.kamaje122.kmpeople.BuildConfig
import com.kamaje122.kmpeople.core.Cloud
import com.kamaje122.kmpeople.core.LineSearch
import com.kamaje122.kmpeople.core.Media
import com.kamaje122.kmpeople.core.Phone
import com.kamaje122.kmpeople.core.SyncState
import com.kamaje122.kmpeople.data.AppSettings
import com.kamaje122.kmpeople.data.Backup
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.maps.GoogleMaps
import com.kamaje122.kmpeople.permission.AppPermissions
import com.kamaje122.kmpeople.ui.MainViewModel
import com.kamaje122.kmpeople.ui.common.BackButton
import com.kamaje122.kmpeople.ui.common.Block
import com.kamaje122.kmpeople.ui.common.ConfirmDialog
import com.kamaje122.kmpeople.ui.common.KmButton
import com.kamaje122.kmpeople.ui.common.PickDialog
import com.kamaje122.kmpeople.ui.common.PlatformTag
import com.kamaje122.kmpeople.ui.common.SwitchRow
import com.kamaje122.kmpeople.ui.common.Tone
import com.kamaje122.kmpeople.ui.common.ValueRow
import com.kamaje122.kmpeople.ui.common.When
import com.kamaje122.kmpeople.ui.common.hasBiometric
import com.kamaje122.kmpeople.ui.common.toast
import com.kamaje122.kmpeople.ui.theme.LocalKm
import com.kamaje122.kmpeople.update.UpdateState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

private val THEMES = listOf(0 to "跟著手機", 1 to "淺色", 2 to "深色")
private val SIZES = listOf(0.9f to "小", 1f to "標準", 1.15f to "大", 1.3f to "特大")
private val HOURS = listOf(1 to "每小時", 6 to "每 6 小時", 24 to "每天", 0 to "只手動")
private val KEEP = listOf(0 to "永久", 365 to "一年", 180 to "半年", 90 to "三個月", 30 to "一個月")
private val LOCKS = listOf(0 to "馬上", 30 to "30 秒後", 120 to "2 分鐘後", 600 to "10 分鐘後")
private fun <T> List<Pair<T, String>>.name(v: T) = firstOrNull { it.first == v }?.second ?: "$v"

private val TITLES = mapOf("general" to "一般", "notion" to "Notion 通訊錄", "notify" to "通知紀錄", "privacy" to "隱私與上鎖", "data" to "資料與備份", "beeper" to "登入聊天帳號", "maps" to "Google 地圖", "cloud" to "自動備份到 Google 雲端", "update" to "更新", "about" to "關於", "trace" to "通知檢查", "replies" to "常用回覆", "remind" to "提醒和安靜時段", "linesearch" to "LINE 自動搜尋")

/** 設定總覽：每一格直接看得到目前的狀態。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsOverview(vm: MainViewModel, go: (String) -> Unit) {
    val s = LocalKm.current; val ctx = LocalContext.current
    val sync by vm.syncState.collectAsStateWithLifecycle(); val update by vm.updateState.collectAsStateWithLifecycle(); val count by vm.messageCount.collectAsStateWithLifecycle()
    val maps = remember { GoogleMaps(ctx) }
    val bee by vm.km.beeper.state.collectAsStateWithLifecycle()
    val realms by vm.km.realms.state.collectAsStateWithLifecycle()
    var access by remember { mutableStateOf(Phone.hasAccess(ctx)) }
    var missing by remember { mutableStateOf(AppPermissions.missing(ctx)) }
    var lineAuto by remember { mutableStateOf(LineSearch.isEnabled(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { access = Phone.hasAccess(ctx); missing = AppPermissions.missing(ctx); lineAuto = LineSearch.isEnabled(ctx) }
    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("設定", fontWeight = FontWeight.Bold) })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp, 4.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Block("一般") { Entry("🎨", "外觀", "${THEMES.name(s.theme)}・字${SIZES.name(s.fontScale)}") { go("settings/general") } }
            Block("資料從哪裡來") {
                Entry("📓", "Notion 通訊錄", if (s.notionDb.isEmpty()) "⚠️ 還沒連接" else if (sync is SyncState.Failed) "⚠️ 上次沒讀到" else "${s.notionDbName}・${When.ago(s.lastSync)}") { go("settings/notion") }
                Entry("🐝", "登入聊天帳號", if (!s.beeper) "看完整對話、隨時傳訊息" else if (bee.why.isNotEmpty()) "⚠️ ${bee.why}" else "已接上 Beeper") { go("settings/beeper") }
                Entry("🔔", "通知紀錄", if (!access) "⚠️ 還沒打開" else "記錄中・" + Platform.entries.filter { it.id !in s.off }.joinToString("、") { it.label }) { go("settings/notify") }
            }
            Block("聊天和提醒") {
                Entry("🌐", "領域與桌面捷徑", if (realms.isEmpty()) "長按桌面小圖示，直接打開一組聊天室" else realms.joinToString("、") { "${it.emoji}${it.name}" }) { go("realms") }
                Entry("🔍", "LINE 自動搜尋", if (lineAuto) "✅ 已開啟・入口失效時自動點搜尋並填入名稱" else "入口失效時自動複製名稱；可開無障礙自動搜尋") { go("settings/linesearch") }
                Entry("⚡", "常用回覆", if (s.replies.isEmpty()) "還沒有" else s.replies.take(3).joinToString("、") { it.text }) { go("settings/replies") }
                Entry("⏰", "提醒和安靜時段", listOfNotNull("生日".takeIf { s.birthdayNotice }, "到期日".takeIf { s.dueFields.isNotEmpty() }, "來電".takeIf { s.callNotice }, s.shift.ifEmpty { null }?.let { "🌙 $it" }).joinToString("・").ifEmpty { "都沒有打開" }) { go("settings/remind") }
            }
            Block("出門") { Entry("🚗", "Google 地圖", if (maps.isReady) "已設定・${maps.usage}" else "查去找他要多久、沿路有什麼店") { go("settings/maps") } }
            Block("隱私") { Entry("🔐", "隱私與上鎖", if (s.locked) "已上鎖" else "沒有上鎖") { go("settings/privacy") } }
            Block("資料") { Entry("💾", "資料與備份", "$count 則訊息・" + if (Cloud.trouble(s)) "⚠️ 雲端備份停住了" else if (s.cloud) "☁️ 自動備份中" else "保留${KEEP.name(s.keepDays)}") { go("settings/data") } }
            Block("更新") {
                Entry("🎁", "更新", if (update is UpdateState.Available) "有新版本！" else "目前 ${BuildConfig.VERSION_NAME}") { go("settings/update") }
                Entry("🔑", "手機權限", if (missing.isEmpty()) "都開好了・每次更新後會檢查" else "⚠️ 還有 ${missing.size} 個沒開：${missing.joinToString("、") { it.title }}") { AppPermissions.open(ctx) }
            }
            Block("關於") { Entry("ℹ️", "關於", "做得到和做不到的事") { go("settings/about") }; Entry("🧭", "重看設定教學", "") { go("setup") } }
        }
    }
}

@Composable
private fun Entry(icon: String, title: String, state: String, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
    Text(icon, style = MaterialTheme.typography.headlineSmall)
    Column(Modifier.weight(1f)) { Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium); if (state.isNotEmpty()) Text(state, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    Text("›", color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsPage(vm: MainViewModel, page: String, go: (String) -> Unit, back: () -> Unit) {
    val s = LocalKm.current
    Scaffold(topBar = { TopAppBar(title = { Text(TITLES[page] ?: "設定") }, navigationIcon = { BackButton(back) }) }) { pad ->
        Column(Modifier.fillMaxSize().padding(top = pad.calculateTopPadding()).verticalScroll(rememberScrollState()).padding(16.dp, 8.dp, 16.dp, 24.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            when (page) {
                "general" -> General(vm, s); "notion" -> Notion(vm, s, go); "notify" -> Notify(vm, s, go); "privacy" -> Privacy(vm, s)
                "data" -> Data(vm, s, go); "update" -> { UpdateCard(vm); Block("") { SwitchRow("自動檢查更新", "一天一次，只通知不會自己安裝", s.autoUpdate) { on -> vm.set { it.copy(autoUpdate = on) } } } }
                "beeper" -> BeeperBlocks(vm, s); "maps" -> MapsBlocks(); "cloud" -> CloudBlocks(vm, s); "trace" -> TracePage(vm); "replies" -> RepliesBlocks(vm, s); "remind" -> RemindBlocks(vm, s, go); "linesearch" -> LineSearchBlocks(vm, s); else -> About(vm)
            }
        }
    }
}

@Composable
private fun General(vm: MainViewModel, s: AppSettings) {
    var pick by remember { mutableStateOf("") }
    Block("外觀") {
        ValueRow("深淺色", THEMES.name(s.theme)) { pick = "theme" }
        ValueRow("字體大小", SIZES.name(s.fontScale)) { pick = "size" }
    }
    if (pick == "theme") PickDialog("深淺色", THEMES, s.theme, { pick = "" }) { v -> vm.set { it.copy(theme = v) }; vm.km.applyNightMode(); pick = "" }
    if (pick == "size") PickDialog("字體大小", SIZES, s.fontScale, { pick = "" }) { v -> vm.set { it.copy(fontScale = v) }; pick = "" }
}

@Composable
private fun Notion(vm: MainViewModel, s: AppSettings, go: (String) -> Unit) {
    val sync by vm.syncState.collectAsStateWithLifecycle(); val home by vm.home.collectAsStateWithLifecycle()
    var pick by remember { mutableStateOf(false) }; var cut by remember { mutableStateOf(false) }
    if (s.notionDb.isEmpty()) { Block("") { Text("還沒連接"); KmButton("連接 Notion", { go("setup/1") }, Modifier.fillMaxWidth(), "🔗", Tone.FILLED) }; return }
    Block("連接") {
        Text("📓 ${s.notionDbName}", style = MaterialTheme.typography.titleMedium)
        Text(when (val x = sync) { is SyncState.Running -> "正在讀取… ${x.count} 筆"; is SyncState.Failed -> "⚠️ ${x.message}"; else -> "${home.contacts.size} 個人・${When.ago(s.lastSync)}更新" }, color = if (sync is SyncState.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        KmButton("現在重新讀取", { vm.syncNow() }, Modifier.fillMaxWidth(), "🔄", enabled = sync !is SyncState.Running)
        ValueRow("自動更新", HOURS.name(s.syncHours), "打開 App 時檢查") { pick = true }
    }
    Block("新增") {
        KmButton("新增聯絡人", { go("new") }, Modifier.fillMaxWidth(), "➕")
        KmButton("新增欄位", { go("field") }, Modifier.fillMaxWidth(), "🧩")
        Text("會直接寫進 Notion。要改某個人，打開他的個人資料按「編輯資料」。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Block("管理") {
        KmButton("換金鑰或資料庫", { go("setup/1") }, Modifier.fillMaxWidth(), tone = Tone.OUTLINE)
        KmButton("中斷連接", { cut = true }, Modifier.fillMaxWidth(), tone = Tone.DANGER)
    }
    if (pick) PickDialog("多久讀一次 Notion", HOURS, s.syncHours, { pick = false }) { v -> vm.set { it.copy(syncHours = v) }; pick = false }
    if (cut) ConfirmDialog("中斷 Notion？", "金鑰會從手機刪掉，通訊錄停止更新；已經讀到的資料和對話都還在。", "中斷", { cut = false }) { cut = false; vm.io { vm.km.sync.disconnect() } }
}

@Composable
private fun Notify(vm: MainViewModel, s: AppSettings, go: (String) -> Unit) {
    val ctx = LocalContext.current
    var access by remember { mutableStateOf(Phone.hasAccess(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { access = Phone.hasAccess(ctx) }
    Block("讀取通知") {
        Text(if (access) "✅ 已打開" else "⚠️ 還沒打開，訊息不會記錄")
        KmButton(if (access) "管理權限" else "打開", { Phone.openAccess(ctx) }, Modifier.fillMaxWidth(), tone = if (access) Tone.OUTLINE else Tone.FILLED)
    }
    Block("要記錄哪些") {
        Platform.entries.forEach { p -> SwitchRow(p.fullName, if (Phone.installed(ctx, p)) "" else "這支手機沒有安裝", p.id !in s.off) { on -> vm.set { it.copy(off = if (on) it.off - p.id else it.off + p.id) } } }
    }
    Block("種類") {
        SwitchRow("群組", "每個群組一間聊天室", s.groups) { on -> vm.set { it.copy(groups = on) } }
        SwitchRow("貼文互動", "回覆、按讚、標註你，放進那個人的聊天室", s.activity) { on -> vm.set { it.copy(activity = on) } }
        SwitchRow("自動認人", "名字和通訊錄完全一樣、而且只有一個人時，自動放進他的聊天室", s.autoMatch) { on -> vm.set { it.copy(autoMatch = on) }; if (on) vm.io { vm.km.recorder.rematch() } }
    }
    Block("有問題時") { ValueRow("通知檢查", "看紀錄", "某則訊息沒出現？來這裡看原因") { go("settings/trace") } }
}

@Composable
private fun TracePage(vm: MainViewModel) {
    val list by vm.km.recorder.traces.collectAsStateWithLifecycle()
    Text("最近收到的通知，以及怎麼處理。只放在記憶體裡，不會存檔，也不顯示訊息內容。", color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (list.isEmpty()) Empty("🔔", "還沒有收到通知", "請朋友傳一則訊息試試看")
    list.forEach { t ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (t.ok) "✅" else "➖"); PlatformTag(t.platform)
            Column(Modifier.weight(1f)) { Text(t.title.ifEmpty { "（沒有標題）" }, fontWeight = FontWeight.Medium); Text(t.result, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text(When.time(t.at), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun Privacy(vm: MainViewModel, s: AppSettings) {
    val ctx = LocalContext.current; var pin by remember { mutableStateOf(false) }; var pick by remember { mutableStateOf(false) }
    Block("上鎖") {
        SwitchRow("打開 App 要密碼", "", s.locked) { on -> if (on) pin = true else vm.set { it.copy(pinHash = "") } }
        if (s.locked) {
            if (hasBiometric(ctx)) SwitchRow("也可以用指紋或臉", "", s.biometric) { on -> vm.set { it.copy(biometric = on) } }
            ValueRow("離開多久後鎖上", LOCKS.name(s.lockAfterSec)) { pick = true }
            KmButton("換密碼", { pin = true }, Modifier.fillMaxWidth(), tone = Tone.OUTLINE)
        }
        SwitchRow("禁止截圖", "切換 App 時也看不到內容", s.secureScreen) { on -> vm.set { it.copy(secureScreen = on) } }
    }
    Block("資料放在哪裡") {
        Text("📱 對話和通訊錄：只在這支手機" + if (s.cloud) "，還有你自己的 Google 雲端（對話加密後才上傳）。" else "，不會上傳。")
        Text("🔑 Notion 金鑰、Google 地圖金鑰、備份密碼、身分證字號、收入：另外加密，只有這支手機解得開。")
        Text("🌐 只會連這幾個地方：Notion（通訊錄）、GitHub（檢查更新）" + if (s.cloud) "、Google（自動備份）。" else "。打開自動備份才會連 Google。")
        Text("🔗 連結的標題：只讀 YouTube、Google 文件這些大網站，陌生的網址不會自動打開。")
        SwitchRow("顯示連結的標題", "關掉就只顯示是哪個網站", s.linkTitles) { on -> vm.set { it.copy(linkTitles = on) } }
        Text("🚗 Google 地圖：只有你按下去查車程或沿路的店時才會連，只送出發地和地址，不送名字。位置只在按的當下看一次，不會記下來。")
    }
    if (pin) PinDialog(vm) { pin = false }
    if (pick) PickDialog("離開多久後鎖上", LOCKS, s.lockAfterSec, { pick = false }) { v -> vm.set { it.copy(lockAfterSec = v) }; pick = false }
}

@Composable
private fun Data(vm: MainViewModel, s: AppSettings, go: (String) -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val count by vm.messageCount.collectAsStateWithLifecycle()
    var pick by remember { mutableStateOf(false) }; var wipe by remember { mutableStateOf(false) }; var ask by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }; var file by remember { mutableStateOf<android.net.Uri?>(null) }; var busy by remember { mutableStateOf(false) }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val pass = pw; pw = ""; if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { val d = vm.km.db.dao(); val text = Backup.export(d.rooms(), d.messages(), pass, vm.km.own()); ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) } } }
            busy = false; toast(ctx, if (r.isSuccess) "✅ 備份好了" else "備份失敗，請換個位置再試")
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) { file = uri; ask = "import" } }

    var used by remember { mutableStateOf(0L) }; var clear by remember { mutableStateOf(false) }; LaunchedEffect(Unit) { used = withContext(Dispatchers.IO) { vm.km.media.size() } }
    Block("保留") {
        Text("目前有 $count 則訊息")
        ValueRow("對話保留多久", KEEP.name(s.keepDays), "超過的會自動刪掉") { pick = true }
    }
    Block("照片和檔案") {
        SwitchRow("自動存下照片", "對方傳照片來、通知裡有圖時，放進聊天室", s.media) { on -> vm.set { it.copy(media = on) } }
        Text("用了 ${Media.size(used)}。在 LINE、IG 或相簿按「分享」→ KM 人脈，也可以放進來。備份檔不包含照片和檔案。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        KmButton("搬以前的照片和檔案", { vm.km.packs.reset(); go("pack") }, Modifier.fillMaxWidth(), "📦")
        if (used > 0) KmButton("刪掉全部照片和檔案", { clear = true }, Modifier.fillMaxWidth(), "🧹", Tone.OUTLINE)
    }
    if (clear) ConfirmDialog("刪掉全部照片和檔案？", "只刪 KM 人脈裡的，文字對話都留著。原本 App 裡的不受影響。", "刪掉", { clear = false }) { clear = false; vm.io { vm.km.recorder.clearMedia(); used = 0 } }
    Block("匯入") {
        Text("把以前的 LINE 對話放進來。", style = MaterialTheme.typography.bodyMedium)
        KmButton("匯入 LINE 聊天記錄", { vm.km.importer.reset(); go("import") }, Modifier.fillMaxWidth(), "📥")
    }
    Block("自動備份") {
        ValueRow("Google 雲端", if (!s.cloud) "沒有打開" else if (Cloud.trouble(s)) "⚠️ 停住了" else if (s.cloudAt == 0L) "已打開" else When.ago(s.cloudAt), "每天自動存一份到你的雲端硬碟") { go("settings/cloud") }
    }
    Block("自己備份") {
        Text("對話、「誰是誰」、分類和註記存成一個加密檔。通訊錄不用備份，重新連接 Notion 就有。", style = MaterialTheme.typography.bodyMedium)
        KmButton(if (busy) "處理中…" else "備份成檔案", { ask = "export" }, Modifier.fillMaxWidth(), "💾", enabled = !busy && count > 0)
        KmButton("從檔案還原", { open.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth(), "📂", Tone.OUTLINE, !busy)
    }
    Block("清空") { KmButton("清空這支手機裡的全部資料", { wipe = true }, Modifier.fillMaxWidth(), "🗑", Tone.DANGER) }

    if (pick) PickDialog("對話保留多久", KEEP, s.keepDays, { pick = false }) { v -> vm.set { it.copy(keepDays = v) }; vm.io { vm.km.recorder.prune() }; pick = false }
    if (wipe) ConfirmDialog("全部清空？", "對話、通訊錄、Notion 金鑰、Google 地圖金鑰都會從這支手機刪掉，救不回來。Notion 和各 App 裡的資料不受影響。", "清空", { wipe = false }) { wipe = false; vm.io { vm.km.wipe() } }
    if (ask.isNotEmpty()) AlertDialog(
        onDismissRequest = { ask = ""; pw = "" }, title = { Text(if (ask == "export") "設一個備份密碼" else "輸入備份密碼") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(pw, { pw = it }, label = { Text("至少 6 個字") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                if (ask == "export") Text("還原時要用。忘記就打不開，請記下來。", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(enabled = pw.length >= 6, onClick = {
                if (ask == "export") { ask = ""; save.launch("KM人脈備份-${LocalDate.now()}.kmbak") }
                else {
                    val pass = pw; val uri = file!!; ask = ""; pw = ""; busy = true
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { runCatching { vm.km.restore(Backup.import(ctx.contentResolver.openInputStream(uri)!!.use { String(it.readBytes()) }, pass)) } }
                        busy = false
                        toast(ctx, r.fold({ "✅ 還原了 $it 則訊息" }, { if (it is Backup.BadPassword || it is IllegalArgumentException) it.message!! else "還原失敗，檔案可能壞掉了" }))
                    }
                }
            }) { Text(if (ask == "export") "選擇位置" else "還原") }
        },
        dismissButton = { TextButton({ ask = ""; pw = "" }) { Text("取消") } },
    )
}

@Composable
private fun About(vm: MainViewModel) {
    val ctx = LocalContext.current
    Block("KM 人脈") {
        Text("版本 ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium)
        Text("每個人一間聊天室：對話來自通知，個人資料來自 Notion。")
    }
    Block("✅ 做得到") {
        Text("・把同一個人的 ${Platform.names}放在一起")
        Text("・對方傳來訊息後直接在這裡回")
        Text("・App 沒打開也會繼續記")
        Text("・通知裡有圖的照片，自動放進聊天室")
    }
    Block("🚫 做不到（手機系統的限制）") {
        Text("・安裝之前的對話（登入聊天帳號，或匯入 LINE 可以補）")
        Text("・你在 LINE、IG 裡面自己打的字（從這裡回的才記得到；登入聊天帳號就看得到）")
        Text("・關掉提醒的聊天室、正開著的聊天室：App 不會發通知，就記不到")
        Text("・以前的照片、檔案、語音不會自動進來（在原本的 App 按分享 → KM 人脈就能放進來）")
        Text("・對方收回的訊息：已經記下來的會留著")
        Text("・簡訊裡的驗證碼：等於臨時密碼，故意不記")
    }
    Block("技術資訊") {
        ValueRow("原始碼", "GitHub") { Phone.view(ctx, "https://github.com/${BuildConfig.UPDATE_REPO}") }
        Text("簽章指紋（SHA-256）", style = MaterialTheme.typography.bodyMedium)
        Text(remember { vm.km.updater.signature() }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun LineSearchBlocks(vm: MainViewModel, s: AppSettings) {
    val ctx = LocalContext.current
    var enabled by remember { mutableStateOf(LineSearch.isEnabled(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { enabled = LineSearch.isEnabled(ctx) }
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    Block("不用開權限就已經有的功能") {
        Text("✅ 通知欄還在就直接進去；失效時自動複製名稱", fontWeight = FontWeight.Bold)
        Text("更新 App 或重開機後，原本留在記憶體裡的暫時入口會被系統清掉。只要通知還在通知欄會自動補回；已經滑掉的話，會自動複製這個聊天室的 LINE 名稱並打開 LINE「聊天」分頁。", color = soft)
    }
    Block("進階：自動搜尋並直接進聊天室（無障礙）") {
        Text(if (enabled) "✅ 已開啟「KM 人脈（LINE 自動搜尋）」" else "尚未開啟（建議開啟，更新或重開機後也能直接進聊天室）", fontWeight = FontWeight.Bold)
        Text("打開後，就算通知已經過期或更新完 App，點一下會自動幫你點 LINE 上方搜尋欄、填入聊天室名稱，找到完全同名的聊天室直接點進去。", color = soft)
        SwitchRow("找到完全同名就自動點進去", "關掉的話會停在搜尋結果由你手動點開", s.lineAutoEnter) { on -> vm.set { it.copy(lineAutoEnter = on) } }
        KmButton(if (enabled) "管理無障礙設定" else "到無障礙設定開啟", { LineSearch.openSettings(ctx) }, Modifier.fillMaxWidth(), "🔍", if (enabled) Tone.OUTLINE else Tone.FILLED)
        if (Build.VERSION.SDK_INT >= 33 && !enabled) {
            Text("💡 Android 13 以上如果在無障礙清單裡看到「KM 人脈」是灰色不能開：先按下面進應用程式資訊 → 右上角 ⋮ →「允許受限制的設定」，再回來開就能打勾。", style = MaterialTheme.typography.bodySmall, color = soft)
            KmButton("打開應用程式資訊", { Phone.appInfo(ctx) }, Modifier.fillMaxWidth(), "⚙️", Tone.OUTLINE)
        }
    }
    Block("隱私保護") {
        Text("・這個輔助服務只在系統設定裡限定「LINE」這一個 App，完全看不到其他 App。")
        Text("・只有你剛從 KM 人脈點開 LINE 的 12 秒內才會作用一次，進到聊天室或回到 KM 人脈就立刻停止。")
        Text("・不會讀取你的對話內容，也不會自動幫你傳訊息。")
    }
}
