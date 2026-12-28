package com.kamaje122.kmpeople.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kamaje122.kmpeople.core.Media
import com.kamaje122.kmpeople.core.PackState
import com.kamaje122.kmpeople.core.Packed
import com.kamaje122.kmpeople.core.Packs
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.ui.MainViewModel
import com.kamaje122.kmpeople.ui.common.BackButton
import com.kamaje122.kmpeople.ui.common.Block
import com.kamaje122.kmpeople.ui.common.KmButton
import com.kamaje122.kmpeople.ui.common.PlatformTag
import com.kamaje122.kmpeople.ui.common.Tone
import com.kamaje122.kmpeople.ui.common.When
import com.kamaje122.kmpeople.ui.theme.LocalKm

/** 搬以前的照片和檔案：從平台下載自己的資料 → 選檔案 → 選哪幾個人 → 放進聊天室。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PackPage(vm: MainViewModel, back: () -> Unit, line: (Uri) -> Unit) {
    val state by vm.km.packs.state.collectAsStateWithLifecycle()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { l -> if (l.isNotEmpty()) vm.openPacks(l) }
    LaunchedEffect(state) { (state as? PackState.Other)?.let { vm.km.packs.reset(); line(it.uri) } }
    val busy = state is PackState.Saving || state is PackState.Reading; val view = LocalView.current
    DisposableEffect(busy) { view.keepScreenOn = busy; onDispose { view.keepScreenOn = false } }

    Scaffold(topBar = { TopAppBar(title = { Text("搬以前的照片和檔案") }, navigationIcon = { BackButton(back) }) }) { pad ->
        val x = state
        if (x is PackState.Ready) Choose(vm, x, Modifier.padding(pad))
        else LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            when (x) {
                PackState.Idle, is PackState.Failed -> {
                    if (x is PackState.Failed) item { Text("⚠️ ${x.why}", color = MaterialTheme.colorScheme.error) }
                    item { Block("下載好了") {
                        KmButton("選下載的壓縮檔", { pick.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth(), "📂", Tone.FILLED)
                        Small("分成好幾個檔的話，長按可以一次全選。不用先解壓縮。")
                    } }
                    item { Text("還沒下載？照平台做：", fontWeight = FontWeight.Bold) }
                    item { How(Platform.IG, "1️⃣ IG → 個人檔案 → ☰ → 帳號管理中心", "2️⃣ 你的資訊和權限 → 匯出你的資訊", "3️⃣ 匯出到裝置；只勾「訊息」", "4️⃣ 日期選「所有時間」，格式選 JSON", "5️⃣ 等通知說準備好了，再下載", note = "格式一定要改成 JSON，預設的 HTML 讀不了。") }
                    item { How(Platform.FB, "1️⃣ 舊對話：和 IG 一樣，在帳號管理中心選 Facebook 帳號", "2️⃣ 加密的對話：用電腦開 Messenger → 設定 → 隱私和安全 → 端對端加密聊天室 → 訊息儲存空間 → 下載安全儲存空間資料", note = "近年的 Messenger 對話大多是加密的，要做第 2 個才有。兩份可以一起選。") }
                    item { How(Platform.WHATSAPP, "1️⃣ 打開那個人的對話 → ⋮ → 更多 → 匯出對話", "2️⃣ 選「包含媒體檔案」", "3️⃣ 傳給「KM 人脈」，或先存成檔案再選") }
                    item { How(Platform.LINE, "1️⃣ 打開聊天室 → ☰ → 照片・影片", "2️⃣ 選照片 → 分享 → KM 人脈 → 選人", note = "LINE 沒有整包下載。一次最多 100 個，日期會是放進來的那天；已經過期的拿不到。") }
                    item { Small("Discord 的下載檔只有你自己打的字，沒有對方的，所以不支援。") }
                }
                is PackState.Reading, is PackState.Other -> item { Text("正在看裡面有誰…"); LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 12.dp)); Small("檔案很大時要等幾分鐘") }
                is PackState.Saving -> item { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("正在搬：${x.name}", fontWeight = FontWeight.Bold); LinearProgressIndicator({ x.done / x.total.toFloat() }, Modifier.fillMaxWidth()); Text("第 ${x.done + 1} 個，共 ${x.total} 個"); Sum(x.sum)
                    Small("請讓這個畫面開著。中斷了再選同一個檔案就好，不會重複。"); KmButton("停止", { vm.km.packs.cancel() }, Modifier.fillMaxWidth(), "⏹", Tone.OUTLINE)
                } }
                is PackState.Done -> {
                    item { Block(if (x.why.isEmpty()) "✅ 搬好了" else "⚠️ 沒有搬完") {
                        if (x.why.isNotEmpty()) Text("${x.why}。已經搬好的都留著，再選同一個檔案可以繼續。", color = MaterialTheme.colorScheme.error)
                        Sum(x.sum)
                    } }
                    item { KmButton("看聊天室", back, Modifier.fillMaxWidth(), "💬", Tone.FILLED) }
                    item { KmButton("再搬一個檔案", { vm.km.packs.reset() }, Modifier.fillMaxWidth(), "📦", Tone.OUTLINE) }
                    item { Small("確認沒問題後，可以把下載的壓縮檔刪掉，省手機空間。") }
                }
                else -> {}
            }
        }
    }
}

@Composable private fun Small(t: String) = Text(t, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun How(p: Platform, vararg steps: String, note: String = "") = Block(p.fullName) { steps.forEach { Text(it) }; if (note.isNotEmpty()) Small(note) }

@Composable
private fun Sum(s: Packed) {
    Text("🖼 放進 ${s.files} 個照片和檔案" + if (s.filled > 0) "，其中 ${s.filled} 個補到原本的「[照片]」" else "")
    Text("💬 新增 ${s.added} 則")
    if (s.lost > 0) Small("下載檔裡沒有附、或讀不出來：${s.lost} 個"); if (s.old > 0) Small("超過保留期限、沒有放進來：${s.old} 則")
}

@Composable
private fun Choose(vm: MainViewModel, x: PackState.Ready, mod: Modifier) {
    var me by remember(x) { mutableStateOf(x.me) }; var picked by remember(x) { mutableStateOf(x.threads.filter { it.known }.map { it.id }.toSet()) }
    val s = LocalKm.current; val platforms = remember(x) { x.threads.map { it.platform }.distinct() }
    if (null in platforms) {
        Column(mod.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("這是哪個平台下載的？", fontWeight = FontWeight.Bold); listOf(Platform.IG, Platform.FB).forEach { p -> KmButton(p.fullName, { vm.io { vm.km.packs.platform(p) } }, Modifier.fillMaxWidth()) }
        }
        return
    }
    val chosen = x.threads.filter { it.id in picked }; val need = chosen.sumOf { it.bytes }; val free = remember { vm.km.media.free }; val full = need + Packs.FREE > free
    val unsure = chosen.map { it.platform }.distinct().filter { me[it] == null }
    Column(mod.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            platforms.forEach { p ->
                val names = x.threads.filter { it.platform == p }.flatMap { it.people }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }.take(6).let { l -> x.me[p]?.let { m -> (listOf(m) + l).distinct() } ?: l }
                item { Me(p!!, names, me[p]) { me = me + (p to it) } }
            }
            item { Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("要搬哪幾個人？", fontWeight = FontWeight.Bold); Small("已經幫你勾好認得的人")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KmButton("認得的", { picked = x.threads.filter { it.known }.map { it.id }.toSet() }, tone = Tone.OUTLINE)
                    KmButton("全選", { picked = x.threads.map { it.id }.toSet() }, tone = Tone.OUTLINE); KmButton("全不選", { picked = emptySet() }, tone = Tone.OUTLINE)
                }
            } }
            items(x.threads, { it.id }) { t ->
                val on = t.id in picked
                Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).toggleable(on, role = Role.Checkbox) { picked = if (it) picked + t.id else picked - t.id }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Checkbox(on, null); PlatformTag(t.platform!!)
                    Column(Modifier.weight(1f)) {
                        Text(t.title(me[t.platform].orEmpty()) + if (t.group) "（群組）" else "", fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Small("🖼 ${t.files}${if (t.files > 0) "（${Media.size(t.bytes)}）" else ""}　💬 ${t.count}　📅 ${When.date(t.last)}")
                    }
                }
            }
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (s.keepDays > 0) Text("⚠️ 你設定對話只保留 ${s.keepDays} 天，更早的不會放進來。要全部留下，先到「資料與備份」改成永久。", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            Text(if (full) "⚠️ 需要 ${Media.size(need)}，手機剩 ${Media.size(free)}，請少選幾個" else "需要 ${if (need > 0) Media.size(need) else "0 KB"}，手機剩 ${Media.size(free)}", color = if (full) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            KmButton(when { chosen.isEmpty() -> "先選要搬的人"; unsure.isNotEmpty() -> "先選哪一個是你"; else -> "搬 ${chosen.size} 個人" }, { vm.io { vm.km.packs.save(me, picked) } }, Modifier.fillMaxWidth(), "📦", Tone.FILLED, chosen.isNotEmpty() && unsure.isEmpty() && !full)
        }
    }
}

@Composable
private fun Me(p: Platform, names: List<String>, me: String?, set: (String) -> Unit) {
    var open by remember(p) { mutableStateOf(me == null) }
    if (!open) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { PlatformTag(p); Text("你是「$me」", Modifier.weight(1f)); KmButton("不對，改", { open = true }, tone = Tone.OUTLINE) }
    else Block("${p.fullName}：哪一個是你？") {
        names.forEach { n -> Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(me == n, role = Role.RadioButton) { set(n) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { RadioButton(me == n, null); Text(n, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
    }
}
