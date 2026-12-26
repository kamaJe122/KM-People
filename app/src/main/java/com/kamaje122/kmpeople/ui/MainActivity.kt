package com.kamaje122.kmpeople.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.kamaje122.kmpeople.km
import com.kamaje122.kmpeople.ui.common.LockGate
import com.kamaje122.kmpeople.ui.common.toast
import com.kamaje122.kmpeople.ui.screens.AccountPage
import com.kamaje122.kmpeople.ui.screens.ChatScreen
import com.kamaje122.kmpeople.ui.screens.EditScreen
import com.kamaje122.kmpeople.ui.screens.HomeScreen
import com.kamaje122.kmpeople.ui.screens.LinkScreen
import com.kamaje122.kmpeople.ui.screens.NewFieldPage
import com.kamaje122.kmpeople.ui.screens.ProfileScreen
import com.kamaje122.kmpeople.ui.screens.SettingsPage
import com.kamaje122.kmpeople.ui.screens.SetupScreen
import com.kamaje122.kmpeople.ui.theme.KmTheme

/** 頁面用字串堆疊記住：home、setup、chat/代號、profile/人、edit/人、account/人/平台、new/聊天室、field、link/聊天室、settings/分類。 */
class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            KmTheme {
                Surface(Modifier.fillMaxSize()) {
                    // 放在鎖的外面：上鎖再解開，還是停在原本那一頁
                    var stack by rememberSaveable(stateSaver = listSaver<List<String>, String>({ it }, { it })) {
                        mutableStateOf(if (km.settings.current.setupDone) listOf("home") else listOf("home", "setup"))
                    }
                    val holder = rememberSaveableStateHolder()
                    LockGate {
                        val go: (String) -> Unit = { if (stack.last() != it) stack = stack + it }
                        val back: () -> Unit = {
                            if (stack.last().startsWith("setup")) vm.set { it.copy(setupDone = true) }
                            holder.removeState(stack.last())
                            stack = stack.dropLast(1).ifEmpty { listOf("home") }
                        }
                        BackHandler(enabled = stack.size > 1, onBack = back)
                        val page = stack.last(); val arg = page.substringAfter('/', "")
                        holder.SaveableStateProvider(page) {
                            when (page.substringBefore('/')) {
                                "setup" -> SetupScreen(vm, arg.toIntOrNull() ?: 0, back)
                                "chat" -> ChatScreen(vm, arg, go, back) { new -> stack = stack.dropLast(1) + "chat/$new" }
                                "profile" -> ProfileScreen(vm, arg, go, back)
                                // 認完人，直接回到那個人的聊天室
                                "link" -> LinkScreen(vm, arg, go, back) { person -> stack = stack.filter { !it.startsWith("link/") && it != "chat/$arg" } + "chat/$person" }
                                "edit" -> EditScreen(vm, arg, "", back) { back() }
                                "account" -> AccountPage(vm, arg.substringBefore('/'), arg.substringAfter('/'), back)
                                "new" -> EditScreen(vm, "", arg, back) { person ->
                                    holder.removeState(page)
                                    stack = if (arg.isEmpty()) stack.dropLast(1) + "profile/$person" else stack.filter { !it.startsWith("new") && !it.startsWith("link/") && it != "chat/$arg" } + "chat/$person"
                                }
                                "field" -> NewFieldPage(vm, back) { _, name -> toast(this@MainActivity, "Notion 已經多了「$name」這個欄位"); back() }
                                "settings" -> SettingsPage(vm, arg, go, back)
                                else -> HomeScreen(vm, go)
                            }
                        }
                    }
                }
            }
        }
    }
}
