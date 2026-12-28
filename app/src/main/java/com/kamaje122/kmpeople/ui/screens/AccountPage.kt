package com.kamaje122.kmpeople.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kamaje122.kmpeople.core.ChangedElsewhere
import com.kamaje122.kmpeople.core.Matcher
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.notion.NotionException
import com.kamaje122.kmpeople.ui.MainViewModel
import com.kamaje122.kmpeople.ui.common.BackButton
import com.kamaje122.kmpeople.ui.common.Clip
import com.kamaje122.kmpeople.ui.common.KmButton
import com.kamaje122.kmpeople.ui.common.Tone
import com.kamaje122.kmpeople.ui.common.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/** 每個平台要貼什麼、去哪裡找 */
private fun hint(p: Platform): Pair<String, String> = when (p) {
    Platform.DC -> "https://discord.com/channels/@me/…" to "在電腦或瀏覽器打開和他的私訊，複製上面那串網址，按鈕就會打開那間聊天室。\n個人網址 discord.com/users/… 也可以。\n只填名稱的話，只會打開 Discord 首頁。"
    Platform.FB -> "https://www.facebook.com/…" to "他的個人檔案 → ⋯ → 複製連結。\n只填使用者名稱，會直接打開 Messenger。"
    Platform.IG -> "https://www.instagram.com/…" to "他的個人檔案 → 分享 → 複製連結，或直接填帳號。"
    Platform.THREADS -> "https://www.threads.com/@…" to "通常和 IG 同一個帳號，IG 有填就不用填這格。"
    Platform.LINE -> "LINE ID 或加好友連結" to "填他的 LINE ID，或 line.me 開頭的連結。"
    Platform.WHATSAPP -> "+886 912 345 678" to "填電話。和手機號碼一樣的話不用填；外國號碼前面要加 + 和國碼。"
    Platform.SMS -> "0912-345-678" to "就是通訊錄裡的「電話」那一格。"
}

/** 填一個人在一個平台的第 [index] 個帳號，存回 Notion。-1 是再多加一個。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountPage(vm: MainViewModel, id: String, platform: String, index: Int, back: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val home by vm.home.collectAsStateWithLifecycle()
    val p = home.byId[id]; val x = Platform.of(platform)
    if (p == null || x == null) { if (home.loaded) LaunchedEffect(Unit) { back() }; return }
    // 脆借用 IG、WhatsApp 借用電話時，這一格其實是空的
    val own = remember { p.own(x).getOrElse(index) { "" } }
    var before by rememberSaveable { mutableStateOf(own) }; var text by rememberSaveable { mutableStateOf(own) }
    var busy by remember { mutableStateOf(false) }; var error by remember { mutableStateOf("") }
    val (example, how) = hint(x); val same = text.trim() == before.trim(); val have = remember { p.own(x) }; val extra = index < 0 && have.isNotEmpty()

    fun save() {
        busy = true; error = ""; val old = before; val new = text
        // 用整個 App 的工作去做：中途離開畫面也會做完
        val job = vm.km.scope.async { runCatching { vm.km.editor.saveAccount(id, x, old, new, extra) } }
        scope.launch(Dispatchers.Main) {
            val r = job.await()
            busy = false
            r.onSuccess { toast(ctx, "✅ 已存到 Notion"); back() }.onFailure { e ->
                error = when (e) {
                    is ChangedElsewhere -> { before = e.now.values.first().firstOrNull().orEmpty(); "Notion 上現在是「${before.ifEmpty { "空白" }}」。確定要換成你填的，就再按一次。" }
                    is NotionException -> e.message.orEmpty()
                    else -> "發生問題（${e.javaClass.simpleName}），沒有存成功"
                }
            }
        }
    }
    Scaffold(topBar = { TopAppBar(title = { Text("${p.name} 的 ${x.fullName}" + if (extra) "（第 ${have.size + 1} 個）" else "") }, navigationIcon = { BackButton(back) }) }) { pad ->
        Column(Modifier.fillMaxSize().padding(top = pad.calculateTopPadding()).verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding().imePadding(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (extra) Text("已經有：" + have.joinToString("、") { if (x == Platform.SMS || x == Platform.WHATSAPP) it else Matcher.account(it) })
            OutlinedTextField(text, { text = it; error = "" }, Modifier.fillMaxWidth(), label = { Text(x.field) }, placeholder = { Text(example) }, singleLine = true, enabled = !busy, keyboardOptions = KeyboardOptions(keyboardType = if (x == Platform.SMS || x == Platform.WHATSAPP) KeyboardType.Phone else KeyboardType.Uri))
            KmButton("貼上", { Clip.paste(ctx).let { if (it.isNotEmpty()) { text = it; error = "" } } }, Modifier.fillMaxWidth(), "📋", enabled = !busy)
            Text(how, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (before.isNotEmpty() && !same) Text("原本：$before\n改成：${text.trim().ifEmpty { "（空白）" }}")
            if (error.isNotEmpty()) Text("⚠️ $error", color = MaterialTheme.colorScheme.error)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            KmButton(if (busy) "存檔中…" else "存到 Notion", ::save, Modifier.fillMaxWidth(), "📓", Tone.FILLED, enabled = !busy && !same)
            Text(if (extra) "會放在 Notion 的「${x.field} 2」這種欄位；還沒有的話自動新增，每個人都會多這一格。" else "Notion 通訊錄還沒有「${x.field}」這一欄的話，會自動新增，每個人都會多這一格。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
