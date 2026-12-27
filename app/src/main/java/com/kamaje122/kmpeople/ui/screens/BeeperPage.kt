package com.kamaje122.kmpeople.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kamaje122.kmpeople.core.Beeper
import com.kamaje122.kmpeople.core.Phone
import com.kamaje122.kmpeople.core.ReplyHub
import com.kamaje122.kmpeople.data.AppSettings
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.ui.MainViewModel
import com.kamaje122.kmpeople.ui.common.Block
import com.kamaje122.kmpeople.ui.common.ConfirmDialog
import com.kamaje122.kmpeople.ui.common.KmButton
import com.kamaje122.kmpeople.ui.common.Tone
import com.kamaje122.kmpeople.ui.common.When

/** 設定 → 登入聊天帳號：帳號登入在 Beeper，對話放進每個人的聊天室。 */
@Composable
fun BeeperBlocks(vm: MainViewModel, s: AppSettings) {
    val ctx = LocalContext.current; val bee = vm.km.beeper; val state by bee.state.collectAsStateWithLifecycle()
    var has by remember { mutableStateOf(Beeper.installed(ctx)) }; var ok by remember { mutableStateOf(Beeper.allowed(ctx)) }
    var refused by rememberSaveable { mutableStateOf(false) }; var off by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { has = Beeper.installed(ctx); ok = Beeper.allowed(ctx) }
    fun start() { bee.turnOn(); vm.io { bee.sync() } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { ok = Beeper.allowed(ctx); if (ok) start() else refused = true }
    val small = MaterialTheme.typography.bodySmall; val soft = MaterialTheme.colorScheme.onSurfaceVariant
    fun openBeeper() { ctx.packageManager.getLaunchIntentForPackage(Beeper.PKG)?.let { ReplyHub.start(ctx, it) } }
    fun getBeeper() { if (!Phone.view(ctx, "market://details?id=${Beeper.PKG}")) Phone.view(ctx, "https://play.google.com/store/apps/details?id=${Beeper.PKG}") }

    if (!s.beeper || !has || !ok) {
        Block("登入之後多了什麼") {
            Text("💬 你在 LINE、IG 裡自己打的字也看得到"); Text("🕐 會補上以前的對話，能補多少看各平台"); Text("✉️ 不用等對方先傳，隨時可以傳訊息")
            Text("登入由 Beeper 這個 App 處理，KM 人脈不會碰到你的密碼。新收到的照片會跟著通知進來；以前的只寫「[照片]」。", style = small, color = soft)
        }
        Block("1️⃣ 安裝 Beeper") { if (has) Text("✅ 已經安裝") else KmButton("到 Play 商店安裝", { getBeeper() }, Modifier.fillMaxWidth(), "⬇️", Tone.FILLED) }
        Block("2️⃣ 在 Beeper 登入你的帳號") {
            Text("Beeper → Settings（設定）→ Chat Accounts（聊天帳號）→ 加入 LINE、Instagram、Messenger…")
            Text("免費版最多 5 個帳號。LINE、Discord、簡訊會經過 Beeper 的雲端伺服器（有加密）。這不是各平台官方的登入方式，有可能跳出安全警告。", style = small, color = soft)
            KmButton("打開 Beeper", { openBeeper() }, Modifier.fillMaxWidth(), "🐝", Tone.OUTLINE, has)
        }
        Block("3️⃣ 讓 KM 人脈讀取") {
            if (refused && !ok) { Text("⚠️ 還沒有允許。沒有跳出詢問的話，到應用程式資訊 → 權限打開。", color = MaterialTheme.colorScheme.error); KmButton("打開應用程式資訊", { Phone.appInfo(ctx) }, Modifier.fillMaxWidth(), tone = Tone.OUTLINE) }
            KmButton(if (ok) "開始同步" else "允許並開始同步", { if (ok) start() else ask.launch(arrayOf(Beeper.READ, Beeper.SEND)) }, Modifier.fillMaxWidth(), "🔗", Tone.FILLED, has)
        }
        return
    }

    Block("狀態") {
        Text(if (state.why.isEmpty()) "✅ 已接上 Beeper" else "⚠️ ${state.why}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = if (state.why.isEmpty()) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
        if (state.busy.isNotEmpty()) { Text(state.busy); LinearProgressIndicator(Modifier.fillMaxWidth()); Text("第一次會比較久，可以先去做別的事。", style = small, color = soft) }
        else if (state.at > 0) Text("🕐 ${When.ago(state.at)}看過", color = soft)
        KmButton("現在同步", { vm.io { bee.sync() } }, Modifier.fillMaxWidth(), "🔄", enabled = state.busy.isEmpty())
    }
    Block("帳號") {
        Platform.entries.forEach { p -> val n = state.rooms[p] ?: 0; Text(if (n > 0) "✅ ${p.label}：$n 個聊天室" + (if (p.id in s.off) "（通知紀錄裡關掉了，不會同步）" else "") else "➖ ${p.label}：還沒有在 Beeper 登入") }
        if (state.other.isNotEmpty()) Text("Beeper 還有這些，KM 人脈目前不支援：${state.other.sorted().joinToString("、")}", style = small, color = soft)
        KmButton("到 Beeper 加帳號", { openBeeper() }, Modifier.fillMaxWidth(), "🐝", Tone.OUTLINE)
    }
    Block("關閉") {
        KmButton("不要再讀 Beeper", { off = true }, Modifier.fillMaxWidth(), tone = Tone.DANGER)
        Text("會回到只看通知的方式。", style = small, color = soft)
    }
    if (off) ConfirmDialog("不要再讀 Beeper？", "已經讀進來的對話都留著，只是不再更新。你在 Beeper 的登入不受影響。", "不要再讀", { off = false }) { off = false; bee.turnOff() }
}
