package com.kamaje122.kmpeople.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kamaje122.kmpeople.km
import com.kamaje122.kmpeople.permission.AppPermissions
import com.kamaje122.kmpeople.ui.common.LockGate
import com.kamaje122.kmpeople.ui.common.toast
import com.kamaje122.kmpeople.ui.screens.AccountPage
import com.kamaje122.kmpeople.ui.screens.AttachPage
import com.kamaje122.kmpeople.ui.screens.BatchPage
import com.kamaje122.kmpeople.ui.screens.CheckPage
import com.kamaje122.kmpeople.ui.screens.FilesPage
import com.kamaje122.kmpeople.ui.screens.FolderPage
import com.kamaje122.kmpeople.ui.screens.KinPage
import com.kamaje122.kmpeople.ui.screens.RoutePage
import com.kamaje122.kmpeople.ui.screens.WhoPage
import com.kamaje122.kmpeople.ui.screens.ChatScreen
import com.kamaje122.kmpeople.ui.screens.EditScreen
import com.kamaje122.kmpeople.ui.screens.HomeScreen
import com.kamaje122.kmpeople.ui.screens.ImportPage
import com.kamaje122.kmpeople.ui.screens.LinkScreen
import com.kamaje122.kmpeople.ui.screens.MergeScreen
import com.kamaje122.kmpeople.ui.screens.NewFieldPage
import com.kamaje122.kmpeople.ui.screens.PackPage
import com.kamaje122.kmpeople.ui.screens.ProfileScreen
import com.kamaje122.kmpeople.ui.screens.RealmScreen
import com.kamaje122.kmpeople.ui.screens.RealmsPage
import com.kamaje122.kmpeople.ui.screens.SettingsPage
import com.kamaje122.kmpeople.ui.screens.SetupScreen
import com.kamaje122.kmpeople.ui.theme.KmTheme
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 頁面用字串堆疊記住：home、setup、chat/代號、profile/人、realms、realm/代號、edit/人、account/人/平台/第幾個（new 是再加一個）、merge/人、new/聊天室、who（連續認人）、folder/分類、files/聊天室、kin/學生、batch（一次傳給多位）、route（今天路線）、check（檢查資料）、field、import、attach/聊天室、link/聊天室、settings/分類。 */
class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 轉螢幕、從最近使用的 App 回來，會拿到同一份分享，不要再匯入一次
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) receive(intent)
        // 畫面開著時每 8 秒看一次 Beeper；沒有接就什麼都不做
        lifecycleScope.launch(Dispatchers.Default) { repeatOnLifecycle(Lifecycle.State.RESUMED) { while (true) { km.beeper.sync(); delay(8_000) } } }
        setContent {
            KmTheme {
                Surface(Modifier.fillMaxSize()) {
                    // 放在鎖的外面：上鎖再解開，還是停在原本那一頁
                    var stack by rememberSaveable(stateSaver = listSaver<List<String>, String>({ it }, { it })) {
                        mutableStateOf(if (km.settings.current.setupDone) listOf("home") else listOf("home", "setup"))
                    }
                    val shared by vm.shared.collectAsStateWithLifecycle()
                    LaunchedEffect(shared) { if (shared) { vm.shared.value = false; stack = stack.filter { it != "import" } + "import" } }
                    val files by vm.files.collectAsStateWithLifecycle()
                    LaunchedEffect(files) { if (files) { vm.files.value = false; stack = stack.filter { !it.startsWith("attach") && it != "import" } + "attach" } }
                    val packed by vm.packed.collectAsStateWithLifecycle()
                    LaunchedEffect(packed) { if (packed) { vm.packed.value = false; stack = stack.filter { it != "import" && it != "pack" } + "pack" } }
                    val wanted by vm.open.collectAsStateWithLifecycle()
                    LaunchedEffect(wanted) { if (wanted.isNotEmpty()) { stack = listOf("home", wanted); vm.open.value = "" } }
                    val holder = rememberSaveableStateHolder()
                    LockGate {
                        val go: (String) -> Unit = { if (stack.last() != it) stack = stack + it }
                        val back: () -> Unit = {
                            if (stack.last().startsWith("setup")) vm.set { it.copy(setupDone = true) }
                            holder.removeState(stack.last())
                            stack = stack.dropLast(1).ifEmpty { listOf("home") }
                        }
                        BackHandler(enabled = stack.size > 1, onBack = back)
                        // 每一版第一次打開時，把還沒開的權限一次列出來（解鎖後、在首頁時才跳，不打斷教學和匯入）
                        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                            com.kamaje122.kmpeople.core.LineSearch.clear()
                            com.kamaje122.kmpeople.notify.ListenerService.ensureBound(this@MainActivity)
                            if (stack.last() == "home" && AppPermissions.due(this@MainActivity) > 0) AppPermissions.open(this@MainActivity)
                        }
                        val page = stack.last(); val arg = page.substringAfter('/', "")
                        holder.SaveableStateProvider(page) {
                            when (page.substringBefore('/')) {
                                "setup" -> SetupScreen(vm, arg.toIntOrNull() ?: 0, back)
                                "chat" -> ChatScreen(vm, arg.substringBefore('/'), go, back, { new -> stack = stack.dropLast(1) + "chat/$new" }, arg.substringAfter('/', "").toLongOrNull() ?: 0)
                                "profile" -> ProfileScreen(vm, arg, go, back)
                                "realms" -> RealmsPage(vm, go, back)
                                "realm" -> RealmScreen(vm, arg.substringBefore('/'), arg.substringAfter('/', "") == "pick", go, back) { next ->
                                    holder.removeState(page)
                                    stack = stack.dropLast(1) + next
                                }
                                // 認完人，直接回到那個人的聊天室
                                "link" -> LinkScreen(vm, arg, go, back) { person -> stack = stack.filter { !it.startsWith("link/") && it != "chat/$arg" } + "chat/$person" }
                                "who" -> WhoPage(vm, go, back)
                                "folder" -> FolderPage(vm, arg, back)
                                "files" -> FilesPage(vm, arg, go, back)
                                "kin" -> KinPage(vm, arg, back)
                                "batch" -> BatchPage(vm, back)
                                "route" -> RoutePage(vm, go, back)
                                "check" -> CheckPage(vm, go, back)
                                "edit" -> EditScreen(vm, arg, "", back) { back() }
                                "account" -> arg.split('/').let { a -> AccountPage(vm, a[0], a.getOrElse(1) { "" }, a.getOrElse(2) { "0" }.toIntOrNull() ?: -1, back) }
                                "merge" -> MergeScreen(vm, arg, go, back)
                                "new" -> EditScreen(vm, "", arg, back) { person ->
                                    holder.removeState(page)
                                    stack = if (arg.isEmpty()) stack.dropLast(1) + "profile/$person" else stack.filter { !it.startsWith("new") && !it.startsWith("link/") && it != "chat/$arg" } + "chat/$person"
                                }
                                "field" -> NewFieldPage(vm, back) { _, name -> toast(this@MainActivity, "Notion 已經多了「$name」這個欄位"); back() }
                                "pack" -> PackPage(vm, back) { u -> stack = stack.filter { it != "pack" && it != "import" } + "import"; vm.importFile(u) }
                                "import" -> ImportPage(vm, back) { key -> stack = listOf("home", "chat/$key") }
                                "attach" -> AttachPage(vm, arg, back) { key -> stack = if (arg.isEmpty()) listOf("home", "chat/$key") else stack.dropLast(1) }
                                "settings" -> SettingsPage(vm, arg, go, back)
                                else -> HomeScreen(vm, go)
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); receive(intent) }

    private fun receive(i: Intent) {
        // KM 人脈自己的通知與桌面領域捷徑。別的 App 也叫得動這個入口，所以只收允許的頁面；上鎖時照樣要先解鎖
        if (i.action == OPEN) { i.getStringExtra(PAGE)?.takeIf { it.matches(Regex("(chat|profile|realm)/[0-9a-zA-Z_-]+|realms")) }?.let { vm.open.value = it }; return }
        val many = i.action == Intent.ACTION_SEND_MULTIPLE; if (!many && i.action != Intent.ACTION_SEND) return
        val uris = if (many) IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, Uri::class.java).orEmpty() else listOfNotNull(IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java))
        if (uris.isEmpty()) { toast(this, "只能收照片、檔案或 LINE 的聊天記錄"); return }
        // 純文字和壓縮檔先當成 LINE 聊天記錄；讀了不是，畫面上可以改放進聊天室
        val type = i.type.orEmpty()
        if (!many && (type == "text/plain" || type == "application/zip" || type == "application/octet-stream" && uris[0].toString().lowercase().let { it.endsWith(".txt") || it.endsWith(".zip") })) {
            val zip = type == "application/zip" || uris[0].toString().lowercase().endsWith(".zip")
            if (zip) { vm.openPacks(uris); vm.packed.value = true } else { vm.importFile(uris[0]); vm.shared.value = true }
        }
        else { vm.receive(uris); vm.files.value = true }
    }

    companion object { const val OPEN = "com.kamaje122.kmpeople.OPEN"; const val PAGE = "page" }
}
