package com.kamaje122.kmpeople.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kamaje122.kmpeople.core.Phone
import com.kamaje122.kmpeople.data.AppSettings
import com.kamaje122.kmpeople.data.Quick
import com.kamaje122.kmpeople.data.Shift
import com.kamaje122.kmpeople.notion.NotionParser
import com.kamaje122.kmpeople.permission.AppPermissions
import com.kamaje122.kmpeople.ui.MainViewModel
import com.kamaje122.kmpeople.ui.common.Block
import com.kamaje122.kmpeople.ui.common.KmButton
import com.kamaje122.kmpeople.ui.common.PickDialog
import com.kamaje122.kmpeople.ui.common.SwitchRow
import com.kamaje122.kmpeople.ui.common.Tone
import com.kamaje122.kmpeople.ui.common.ValueRow

/** 設定 → 常用回覆 */
@Composable
fun ColumnScope.RepliesBlocks(vm: MainViewModel, s: AppSettings) {
    var edit by remember { mutableIntStateOf(-2) }; val soft = MaterialTheme.colorScheme.onSurfaceVariant
    Block("⚡ 我的回覆") {
        s.replies.forEachIndexed { i, r ->
            Row(Modifier.fillMaxWidth().clickable { edit = i }.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(r.text); if (r.words.isNotEmpty()) Text("💡 他說到「${r.words.joinToString("、")}」時跳出來", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                Text("✏️")
            }
        }
        if (s.replies.isEmpty()) Text("還沒有常用回覆", color = soft)
        KmButton("新增一句", { edit = -1 }, Modifier.fillMaxWidth(), "➕")
    }
    Block("輸入框上面") {
        SwitchRow("固定按鈕", "我到了、5 分鐘到（按一下就送出）、唸出來、我的位置", s.quickRow) { on -> vm.set { it.copy(quickRow = on) } }
    }
    if (edit > -2) {
        val old = s.replies.getOrNull(edit); var text by remember(edit) { mutableStateOf(old?.text.orEmpty()) }; var keys by remember(edit) { mutableStateOf(old?.keys.orEmpty()) }
        fun save(q: Quick?) { val i = edit; vm.set { it.copy(replies = if (i < 0) it.replies + listOfNotNull(q) else it.replies.toMutableList().apply { if (q == null) removeAt(i) else set(i, q) }) }; edit = -2 }
        AlertDialog(
            onDismissRequest = { edit = -2 }, title = { Text(if (old == null) "新增常用回覆" else "改常用回覆") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text("要回的話") }, maxLines = 5)
                    OutlinedTextField(keys, { keys = it }, Modifier.fillMaxWidth(), label = { Text("他說到什麼時跳出來") }, placeholder = { Text("運費 寄送") }, supportingText = { Text("可以不填；好幾個字用空格隔開") }, singleLine = true)
                }
            },
            confirmButton = { TextButton({ save(Quick(text.trim(), keys.trim())) }, enabled = text.isNotBlank()) { Text("好") } },
            dismissButton = { Row { if (old != null) TextButton({ save(null) }) { Text("刪除") }; TextButton({ edit = -2 }) { Text("取消") } } },
        )
    }
}

private fun clock(m: Int) = "%02d:%02d".format(m / 60 % 24, m % 60)

/** 設定 → 提醒和安靜時段 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ColumnScope.RemindBlocks(vm: MainViewModel, s: AppSettings, go: (String) -> Unit) {
    val ctx = LocalContext.current; val home by vm.home.collectAsStateWithLifecycle(); val soft = MaterialTheme.colorScheme.onSurfaceVariant; val small = MaterialTheme.typography.bodySmall
    var allowed by remember { mutableStateOf(vm.km.alerts.allowed()) }; var access by remember { mutableStateOf(Phone.hasAccess(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = vm.km.alerts.allowed(); access = Phone.hasAccess(ctx) }
    val dates = remember(home.contacts) { home.contacts.flatMap { p -> NotionParser.fromJson(p.fields).filter { it.type == "date" }.map { it.name } }.groupingBy { it }.eachCount() }
    var pick by remember { mutableStateOf("") }; var time by remember { mutableStateOf<Pair<Shift, Boolean>?>(null) }

    if (!allowed) Block("") { Text("⚠️ 手機還沒讓 KM 人脈發通知", fontWeight = FontWeight.Bold); KmButton("打開通知", { AppPermissions.open(ctx) }, Modifier.fillMaxWidth(), "🔔", Tone.FILLED) }
    Block("🌅 每天早上 9 點") {
        SwitchRow("生日前一天", "點通知直接到他的聊天室", s.birthdayNotice) { on -> vm.set { it.copy(birthdayNotice = on) } }
        if (dates.isEmpty()) Text("到期提醒：Notion 裡有「日期」欄位（例如續保日）就會列在這裡。", style = small, color = soft)
        dates.forEach { (f, n) -> SwitchRow(f, "到期前 ${s.dueDays} 天提醒・$n 人有填", f in s.dueFields) { on -> vm.set { it.copy(dueFields = if (on) it.dueFields + f else it.dueFields - f) } } }
        if (dates.isNotEmpty()) ValueRow("提早幾天", "${s.dueDays} 天") { pick = "days" }
    }
    Block("📞 來電") { SwitchRow("來電時顯示是誰", "通訊錄裡有的人打來，多一張通知，點了看他的資料，不用掛電話", s.callNotice) { on -> vm.set { it.copy(callNotice = on) } } }
    Block("🌙 安靜時段") {
        ValueRow("我現在上", s.shift.ifEmpty { "不安靜" }, if (s.shift.isEmpty()) "選班別，睡覺時段自動開勿擾" else s.shifts.firstOrNull { it.name == s.shift }?.let { "${clock(it.from)}～${clock(it.to)} 自動開勿擾" }.orEmpty()) { pick = "shift" }
        if (s.shift.isNotEmpty() && !access) Text("⚠️ 要先打開「讀取通知」，才能開關勿擾", color = MaterialTheme.colorScheme.error)
        Text("每一班的睡覺時段", style = small, color = soft)
        s.shifts.forEach { x ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(x.name, Modifier.weight(1f)); TextButton({ time = x to true }) { Text(clock(x.from)) }; Text("～"); TextButton({ time = x to false }) { Text(clock(x.to)) }
            }
        }
    }
    Block("⭐ 重要聯絡人") {
        val vip = home.threads.filter { it.mark.vip }
        Text("安靜時段裡，這些人傳訊息照樣會響（走鬧鐘音量）。", style = small, color = soft)
        vip.forEach { t -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text("⭐ ${t.name}", Modifier.weight(1f).clickable { go("chat/${t.key}") }); TextButton({ vm.mark(t) { it.copy(vip = false) } }) { Text("拿掉") } } }
        if (vip.isEmpty()) Text("還沒有。到那個人的聊天室按右上角 ⋮ →「設成重要聯絡人」。")
    }
    if (pick == "days") PickDialog("到期前幾天提醒？", listOf(7, 14, 30, 60, 90).map { it to "$it 天" }, s.dueDays, { pick = "" }) { v -> vm.set { it.copy(dueDays = v) }; pick = "" }
    if (pick == "shift") PickDialog("現在上哪一班？", listOf("" to "不安靜") + s.shifts.map { it.name to "${it.name}　睡 ${clock(it.from)}～${clock(it.to)}" }, s.shift, { pick = "" }) { v -> vm.set { it.copy(shift = v) }; vm.km.quiet.check(); pick = "" }
    time?.let { (x, start) ->
        val at = if (start) x.from else x.to; val state = rememberTimePickerState(at / 60, at % 60, true)
        AlertDialog(
            onDismissRequest = { time = null }, title = { Text("${x.name}：幾點" + if (start) "開始睡" else "起床") }, text = { TimeInput(state) }, dismissButton = { TextButton({ time = null }) { Text("取消") } },
            confirmButton = { TextButton({ val m = state.hour * 60 + state.minute; vm.set { o -> o.copy(shifts = o.shifts.map { if (it.name == x.name) (if (start) it.copy(from = m) else it.copy(to = m)) else it }) }; vm.km.quiet.check(); time = null }) { Text("好") } },
        )
    }
}
