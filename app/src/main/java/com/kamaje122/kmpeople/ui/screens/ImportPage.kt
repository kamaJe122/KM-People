package com.kamaje122.kmpeople.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kamaje122.kmpeople.core.ImportState
import com.kamaje122.kmpeople.core.Importer
import com.kamaje122.kmpeople.core.LineChat
import com.kamaje122.kmpeople.ui.MainViewModel
import com.kamaje122.kmpeople.ui.common.BackButton
import com.kamaje122.kmpeople.ui.common.Block
import com.kamaje122.kmpeople.ui.common.KmButton
import com.kamaje122.kmpeople.ui.common.SwitchRow
import com.kamaje122.kmpeople.ui.common.Tone
import com.kamaje122.kmpeople.ui.common.When
import com.kamaje122.kmpeople.ui.common.toast
import com.kamaje122.kmpeople.ui.theme.LocalKm

/** 匯入 LINE 聊天記錄：選檔案 → 看清楚是誰、哪個是我 → 放進聊天室 → 順便存一份到雲端硬碟。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportPage(vm: MainViewModel, back: () -> Unit, open: (String) -> Unit) {
    val ctx = LocalContext.current; val s = LocalKm.current; val state by vm.km.importer.state.collectAsStateWithLifecycle()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importFile(uri) }
    val drive = remember { Importer.hasDrive(ctx) }
    val busy by vm.km.cloud.busy.collectAsStateWithLifecycle(); val waiting by vm.km.cloud.waiting.collectAsStateWithLifecycle()
    var sending by rememberSaveable { mutableStateOf(false) }
    fun drive(d: ImportState.Done) { if (!Importer.toDrive(ctx, d.file)) toast(ctx, "打不開雲端硬碟") }
    LaunchedEffect(state) { val d = state as? ImportState.Done; if (d != null && sending) { sending = false; drive(d) } }

    Scaffold(topBar = { TopAppBar(title = { Text("匯入 LINE 聊天記錄") }, navigationIcon = { BackButton(back) }) }) { pad ->
        Column(Modifier.fillMaxSize().padding(top = pad.calculateTopPadding()).verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            when (val x = state) {
                ImportState.Idle, is ImportState.Failed -> {
                    if (x is ImportState.Failed) {
                        Text("⚠️ ${x.why}", color = MaterialTheme.colorScheme.error)
                        vm.lastShared?.let { u -> KmButton("不是 LINE 記錄，放進某人的聊天室", { vm.receive(listOf(u)); vm.files.value = true }, Modifier.fillMaxWidth(), "📎") }
                    }
                    Block("在 LINE 裡這樣做") {
                        Text("1️⃣ 打開那個人的聊天室"); Text("2️⃣ 右上角 ☰ → 設定"); Text("3️⃣ 傳送聊天記錄"); Text("4️⃣ 選「KM 人脈」")
                        Text("一次一個聊天室。這個檔案只有文字，照片會寫「[照片]」，點它可以補上圖。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Block("已經存成檔案了") { KmButton("選檔案", { pick.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth(), "📂") }
                    Text("LINE 自動備份到 Google 雲端的那一份有加密，只有 LINE 打得開，不能匯入。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                ImportState.Reading -> { Text("正在讀檔案…"); LinearProgressIndicator(Modifier.fillMaxWidth()) }
                is ImportState.Saving -> { Text("正在放進聊天室… ${x.chat.lines.size} 則"); LinearProgressIndicator(Modifier.fillMaxWidth()) }
                is ImportState.Ready -> Ready(x.chat, s.lineName, s.keepDays, drive, s.cloud, s.drive, { on -> vm.set { it.copy(drive = on) } }) { me -> sending = drive && s.drive && !s.cloud; vm.importSave(me) }
                is ImportState.Done -> {
                    Block("✅ 匯入好了") {
                        Text(x.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("新增 ${x.result.added} 則"); if (x.result.same > 0) Text("本來就有 ${x.result.same} 則，沒有重複放"); if (x.result.old > 0) Text("超過保留期限 ${x.result.old} 則，沒有放進來")
                    }
                    KmButton("打開聊天室", { vm.km.importer.reset(); open(x.result.key) }, Modifier.fillMaxWidth(), "💬", Tone.FILLED)
                    if (s.cloud) Text(when { waiting > 0 && busy.isNotEmpty() -> "☁️ 正在存到 Google 雲端…"; waiting > 0 || s.cloudWhy.isNotEmpty() -> "⚠️ 還沒存到 Google 雲端：${s.cloudWhy.ifEmpty { "等一下會自動上傳" }}"; else -> "☁️ 已經存到 Google 雲端" })
                    else if (drive) KmButton("存到 Google 雲端", { drive(x) }, Modifier.fillMaxWidth(), "☁️")
                    KmButton("再匯入一個", { vm.km.importer.reset() }, Modifier.fillMaxWidth(), "📥", Tone.OUTLINE)
                }
            }
        }
    }
}

@Composable
private fun Ready(c: LineChat, saved: String, keepDays: Int, hasDrive: Boolean, cloud: Boolean, drive: Boolean, onDrive: (Boolean) -> Unit, go: (String) -> Unit) {
    var me by rememberSaveable(c.name, c.lines.size) { mutableStateOf(c.guessMe(saved)) }; var all by remember { mutableStateOf(false) }
    val old = remember(c, keepDays) { if (keepDays <= 0) 0 else (System.currentTimeMillis() - keepDays * 86_400_000L).let { from -> c.lines.count { it.minute < from } } }
    Block("檔案內容") {
        Text(c.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text("💬 ${c.lines.size} 則"); Text("📅 ${When.date(c.lines.first().minute)} → ${When.date(c.lines.last().minute)}")
        if (old > 0) Text("⚠️ 你設定對話只保留 $keepDays 天，其中 $old 則太舊，不會放進來。要全部留下，先到「資料與備份」改成永久。", color = MaterialTheme.colorScheme.error)
    }
    Block("哪一個是你？") {
        val names = if (all) c.senders else c.senders.take(8).let { l -> if (me.isNullOrEmpty() || me in l) l else l + me!! }
        (names.map { it to it } + ("" to "都不是我")).forEach { (v, n) ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(me == v, role = Role.RadioButton) { me = v }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                RadioButton(me == v, null); Text(n, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (names.size < c.senders.size) KmButton("看全部 ${c.senders.size} 個人", { all = true }, Modifier.fillMaxWidth(), tone = Tone.OUTLINE)
    }
    if (cloud) Text("☁️ 匯入後會自動存一份到你的 Google 雲端") else if (hasDrive) Block("備份") { SwitchRow("也存到 Google 雲端", "匯入後會打開雲端硬碟，選資料夾再按儲存", drive, onDrive) }
    KmButton(if (me == null) "先選哪一個是你" else "匯入", { go(me!!) }, Modifier.fillMaxWidth(), "📥", Tone.FILLED, enabled = me != null)
}
