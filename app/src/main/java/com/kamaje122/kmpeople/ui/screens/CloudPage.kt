package com.kamaje122.kmpeople.ui.screens

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kamaje122.kmpeople.core.Cloud
import com.kamaje122.kmpeople.core.CloudException
import com.kamaje122.kmpeople.core.Pass
import com.kamaje122.kmpeople.core.Phone
import com.kamaje122.kmpeople.core.SecretBox
import com.kamaje122.kmpeople.data.AppSettings
import com.kamaje122.kmpeople.ui.MainViewModel
import com.kamaje122.kmpeople.ui.common.Block
import com.kamaje122.kmpeople.ui.common.Clip
import com.kamaje122.kmpeople.ui.common.ConfirmDialog
import com.kamaje122.kmpeople.ui.common.KmButton
import com.kamaje122.kmpeople.ui.common.Tone
import com.kamaje122.kmpeople.ui.common.ValueRow
import com.kamaje122.kmpeople.ui.common.When
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 設定 → 資料與備份 → 自動備份到 Google 雲端 */
@Composable
fun CloudBlocks(vm: MainViewModel, s: AppSettings) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val cloud = vm.km.cloud
    val busy by cloud.busy.collectAsStateWithLifecycle(); val waiting by cloud.waiting.collectAsStateWithLifecycle()
    var why by rememberSaveable { mutableStateOf("") }; var signing by remember { mutableStateOf(false) }; var off by remember { mutableStateOf(false) }
    // 密碼只放在記憶體，不進畫面的存檔
    var a by remember { mutableStateOf("") }; var b by remember { mutableStateOf("") }
    val small = MaterialTheme.typography.bodySmall; val soft = MaterialTheme.colorScheme.onSurfaceVariant; val red = MaterialTheme.colorScheme.error

    fun go(open: (Pass.Ask) -> Unit = { why = "還沒有完成登入" }, get: () -> Pass) {
        signing = true; why = ""
        scope.launch(Dispatchers.Main) {
            try {
                when (val p = withContext(Dispatchers.IO) { get() }) {
                    is Pass.Ask -> open(p)
                    is Pass.Ok -> { cloud.turnOn(p.token); a = ""; b = ""; vm.io { cloud.run(true) } }
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { why = (e as? CloudException)?.message ?: "登入出錯（${e.javaClass.simpleName}）" }
            signing = false
        }
    }
    val sign = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK || r.data != null) go { cloud.key.answer(r.data) } else why = "還沒有完成登入"
    }
    fun login(mail: String) = go({ sign.launch(IntentSenderRequest.Builder(it.screen.intentSender).build()) }) { cloud.key.get(mail) }

    if (!s.cloud) {
        Block("會備份什麼") {
            Text("💬 對話：每天一次，用你的密碼加密，留最近 7 天")
            Text("📥 匯入的 LINE 檔：匯入後馬上存一份，不加密，在雲端可以直接打開看")
            Text("都放在你雲端硬碟的「KM 人脈」資料夾。本 App 只看得到自己放的檔案，看不到你其他的檔案。", style = small, color = soft)
        }
        Block("1️⃣ 第一次：先在 Google 設定") {
            Text("只要做一次。Google 會問你這兩樣，點一下就複製：")
            ValueRow("套件名稱", "複製", ctx.packageName) { Clip.copy(ctx, ctx.packageName, "已複製套件名稱") }
            val sha = remember { vm.km.updater.signature("SHA-1") }
            ValueRow("SHA-1", "複製", sha) { Clip.copy(ctx, sha, "已複製 SHA-1") }
            KmButton("打開 Google 設定", { Phone.view(ctx, "https://console.cloud.google.com/auth/clients") }, Modifier.fillMaxWidth(), "🌐", Tone.OUTLINE)
        }
        Block("2️⃣ 設一個備份密碼") {
            @Composable fun field(v: String, label: String, set: (String) -> Unit) = OutlinedTextField(v, set, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            field(a, "至少 6 個字") { a = it }; field(b, "再打一次") { b = it }
            if (b.isNotEmpty() && a != b) Text("兩次不一樣", color = red)
            Text("換手機還原時要用。忘記就打不開，請記下來。", style = small, color = soft)
        }
        Block("3️⃣ 登入 Google") {
            if (why.isNotEmpty()) Text("⚠️ $why", color = red)
            KmButton(if (signing) "處理中…" else "登入並開始備份", { SecretBox.setBackupPass(ctx, a); login("") }, Modifier.fillMaxWidth(), "☁️", Tone.FILLED, a.length >= 6 && a == b && !signing)
        }
        return
    }

    Block("狀態") {
        val bad = why.ifEmpty { s.cloudWhy }
        Text(if (Cloud.trouble(s)) "⚠️ 停住了" else "✅ 自動備份中", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text("👤 ${s.cloudMail}"); Text("🕐 上次備份：" + if (s.cloudAt == 0L) "還沒有" else When.ago(s.cloudAt))
        if (waiting > 0) Text("📥 還有 $waiting 個 LINE 檔等著上傳")
        if (bad.isNotEmpty() && busy.isEmpty()) Text("⚠️ $bad", color = red)
        if (busy.isNotEmpty()) { Text(busy); LinearProgressIndicator(Modifier.fillMaxWidth()) }
        if (s.cloudLogin) KmButton(if (signing) "處理中…" else "重新登入", { login(s.cloudMail) }, Modifier.fillMaxWidth(), "🔑", Tone.FILLED, !signing)
        else KmButton("現在備份", { vm.io { cloud.run(true) } }, Modifier.fillMaxWidth(), "☁️", enabled = busy.isEmpty())
    }
    Block("備份在哪裡") {
        Text("Google 雲端硬碟 → KM 人脈")
        Text("還原：到「資料與備份 → 從檔案還原」，選雲端硬碟裡最新的 .kmbak，輸入備份密碼。", style = small, color = soft)
    }
    Block("關閉") {
        KmButton("關掉自動備份", { off = true }, Modifier.fillMaxWidth(), tone = Tone.DANGER)
        Text("要換密碼或換帳號，也是先關掉再重新打開。", style = small, color = soft)
    }
    if (off) ConfirmDialog("關掉自動備份？", "會登出 Google，之後不再上傳。已經在雲端的備份都還在，還原時一樣用原本的密碼。", "關掉", { off = false }) { off = false; vm.io { cloud.turnOff() } }
}
