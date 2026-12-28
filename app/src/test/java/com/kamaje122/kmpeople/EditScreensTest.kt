package com.kamaje122.kmpeople

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import com.kamaje122.kmpeople.core.AppLock
import com.kamaje122.kmpeople.core.SecretBox
import com.kamaje122.kmpeople.ui.MainActivity
import com.kamaje122.kmpeople.ui.MainViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** 用整個 App 走一遍：從通訊錄點進去、改、確認、存到（假的）Notion。 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w393dp-h852dp-xhdpi")
class EditScreensTest {
    @get:Rule val ui = createEmptyComposeRule()
    private lateinit var w: FakeWorkspace; private lateinit var act: ActivityScenario<MainActivity>; private lateinit var vm: MainViewModel
    private val dao get() = app.db.dao()

    @Before fun up() {
        fakeKeystore(); SecretBox.setToken(app, "ntn_good_token"); w = FakeWorkspace(); app.sync.base = w.base; app.editor.settle = 1
        app.settings.update { it.copy(setupDone = true, notionDb = FakeWorkspace.DB, notionDbName = "人脈存摺", autoUpdate = false) }
        runBlocking { app.sync.run(); app.recorder.record("com.discord", styled(app, listOf(Triple("阿德", "上線嗎", System.currentTimeMillis())), shortcut = "d1"), System.currentTimeMillis()) }; w.log.clear()
        // 系統會把第一條測試的 App 記在靜態變數裡，不清掉的話，後面的畫面會連到已經關掉的 App
        ViewModelProvider.AndroidViewModelFactory::class.java.getDeclaredField("_instance").apply { isAccessible = true }.set(null, null)
        act = ActivityScenario.launch(MainActivity::class.java); act.onActivity { vm = ViewModelProvider(it)[MainViewModel::class.java] }
    }
    @After fun down() { act.moveToState(Lifecycle.State.DESTROYED); w.close(); shutdown(app.scope, vm.viewModelScope) }

    private fun shot(name: String) {
        repeat(5) { ui.waitForIdle(); Thread.sleep(50) }; val dir = System.getenv("KM_SHOTS") ?: return
        act.onActivity { a ->
            // 對話框是另一個視窗，疊上去一起畫
            val v = a.window.decorView; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(b)
            val g = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null); val f = g.javaClass.getDeclaredField("mViews").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST") (f.get(g) as List<android.view.View>).forEachIndexed { i, x -> if (i > 0) { c.drawColor(0x66000000); c.save(); c.translate((v.width - x.width) / 2f, (v.height - x.height) / 2f); x.draw(c); c.restore() } else x.draw(c) }
            File(dir).mkdirs(); File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    private fun wait(why: String, ok: () -> Boolean) = try { ui.waitUntil(8_000) { ui.waitForIdle(); ok() } } catch (e: Throwable) { throw AssertionError("等不到：$why；畫面上有：" + runCatching { ui.onAllNodes(hasText("", substring = true)).fetchSemanticsNodes().joinToString("｜") { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString("") ?: "" } }.getOrDefault("？").take(600) + "；請求：" + w.log.takeLast(4).map { it.first }, e) }
    private fun see(t: String) { wait(t) { ui.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty() } }
    private fun tap(t: String) { see(t); ui.onAllNodes(hasText(t, substring = true) and hasClickAction()).onFirst().performClick(); ui.waitForIdle() }
    private fun list() = ui.onAllNodes(hasScrollToNodeAction()).onFirst()
    private fun field(label: String) = run { wait("清單") { ui.onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().isNotEmpty() }; list().performScrollToNode(hasText(label)); ui.onNode(hasText(label) and hasSetTextAction()) }
    private fun section(t: String) { list().performScrollToNode(hasText(t)); tap(t) }
    private fun people(n: String) = runBlocking { dao.people().filter { it.name == n && !it.gone } }

    private fun openEdit() { tap("通訊錄"); tap("陳小明"); ui.onNodeWithText("陳小明").performClick(); tap("編輯資料"); see("還沒有修改") }

    @Test fun `改電話：看得到原本和改成，確認才寫入`() {
        openEdit(); ui.onNode(hasText("還沒有修改", substring = true) and hasClickAction()).assertIsNotEnabled(); shot("w1-edit")
        field("Phone").performTextReplacement("0911-222-333"); see("原本：0900-000-001"); shot("w2-changed"); tap("存到 Notion（改了 1 格）"); see("這樣改對嗎？"); see("改成：0911-222-333"); shot("w3-review"); assertTrue(w.writes().isEmpty())
        ui.onAllNodesWithText("存到 Notion").onLast().performClick(); wait("回到個人資料") { people("陳小明").single().phone == "0911-222-333" && ui.onAllNodesWithText("0911-222-333").fetchSemanticsNodes().isNotEmpty() }
        assertEquals("""{"properties":{"Phone":{"phone_number":"0911-222-333"}}}""", w.writes().single().second.toString())
    }

    @Test fun `LINE 分享檔案進來，選哪個是我，匯入後打開聊天室`() {
        shadowOf(app.packageManager).installPackage(android.content.pm.PackageInfo().apply { packageName = "com.google.android.apps.docs" })
        val uri = android.net.Uri.parse("content://jp.naver.line.files/7")
        shadowOf(app.contentResolver).registerInputStream(uri, "[LINE] 與陳小明的聊天記錄\n\n2025/03/01（六）\n下午03:00\t陳小明\t週末有空嗎\n下午03:01\t阿哲\t有喔".byteInputStream())
        act.onActivity { androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_STREAM, uri)) }
        see("哪一個是你？"); shot("i1-ready"); shadowOf(app).clearNextStartedActivities()
        tap("📥 匯入"); see("新增 2 則"); shot("i2-done"); tap("再匯入一個"); see("在 LINE 裡這樣做"); shot("i3-how")
        assertEquals(2, runBlocking { app.db.dao().messages().count { it.roomId == app.db.dao().rooms().single { r -> r.platform == "line" }.id } })
    }

    @Test fun `接上 Beeper，不用等對方先傳就能傳`() {
        val b = org.robolectric.Robolectric.setupContentProvider(FakeBeeper::class.java, "com.beeper.api")
        b.chats += FakeBeeper.Chat("!1", "陳小明", "line", rows = mutableListOf(FakeBeeper.Row("a", "陳小明", "週末有空嗎", System.currentTimeMillis() - 90_000), FakeBeeper.Row("b", "", "有喔", System.currentTimeMillis() - 60_000, true)))
        tap("設定"); tap("登入聊天帳號"); see("1️⃣ 安裝 Beeper"); shot("y1-off"); b.plug(); act.moveToState(Lifecycle.State.STARTED); act.moveToState(Lifecycle.State.RESUMED); runBlocking { app.beeper.sync() }; see("✅ 已接上 Beeper"); see("✅ LINE：1 個聊天室"); shot("y2-on")
        ui.onNodeWithContentDescription("返回").performClick(); see("通知紀錄"); ui.onNodeWithText("聊天").performClick(); tap("陳小明"); see("直接回到 LINE"); see("有喔")
        ui.onNode(hasSetTextAction()).performTextInput("六點見"); ui.onNodeWithContentDescription("送出").performClick(); wait("送出") { b.sent.size == 1 }; see("六點見"); shot("y3-chat")
        assertEquals("!1" to "六點見", b.sent.single())
    }

    @Test fun `同一個人兩個 IG：併進同一間，選哪個帳號回`() {
        val t = System.currentTimeMillis(); fun ig(who: String, text: String, at: Long) = runBlocking { app.recorder.record("com.instagram.android", styled(app, listOf(Triple(who, text, at)), shortcut = who, reply = true), at) }
        runBlocking { app.editor.saveAccount(people("陳小明").single().id, com.kamaje122.kmpeople.data.Platform.IG, "", "ming.example") }
        ig("ming.example", "這是我的主帳號", t - 90_000); ig("小明工作室", "這是工作帳號", t - 60_000)
        tap("陳小明"); see("這是我的主帳號"); ui.onNodeWithContentDescription("更多").performClick(); tap("加入他的另一個帳號"); see("小明工作室"); shot("n1-merge")
        ui.onNode(hasContentDescription("小明工作室 是他")).performClick(); wait("併好") { runBlocking { dao.rooms().count { it.platform == "ig" && it.personId != null } } == 2 }; see("IG・小明工作室")
        ui.onNodeWithContentDescription("返回").performClick(); see("這是工作帳號"); see("這是我的主帳號"); see("直接回到 IG・小明工作室"); shot("n2-chat")
        tap("換帳號"); see("用哪個帳號回？"); shot("n3-pick"); ui.onAllNodesWithText("IG・ming.example", substring = true).onLast().performClick(); see("直接回到 IG・ming.example")
        ui.onNodeWithText("陳小明").performClick(); see("聊天平台"); ui.onNode(hasContentDescription("再加一個 IG")).performScrollTo(); shot("n4-profile"); ui.onNode(hasContentDescription("再加一個 IG")).performClick(); see("（第 2 個）"); shot("n5-add")
        ui.onNode(hasSetTextAction()).performTextInput("ming.studio"); ui.onNodeWithText("📓 存到 Notion").performClick(); wait("存好") { people("陳小明").single().own(com.kamaje122.kmpeople.data.Platform.IG).size == 2 }
    }

    @Test fun `搬下載檔：勾好認得的人，搬完看得到數量`() {
        val d = "your_instagram_activity/messages/inbox"; val t = System.currentTimeMillis() - 90_000
        val u = give("ig.zip", zip("$d/a_1/message_1.json" to dyi("陳小明", said("陳小明", t, "\"photos\":[{\"uri\":\"$d/a_1/photos/1.jpg\"}]"), said("阿哲", t + 9_000, "\"content\":\"${odd("好漂亮")}\"")), "$d/a_1/photos/1.jpg" to png(0xFFCC8844.toInt(), 600, 400), "$d/b_2/message_1.json" to dyi("路人甲", said("路人甲", t, "\"content\":\"hi\""))))
        act.onActivity { androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, android.content.Intent(android.content.Intent.ACTION_SEND).setType("application/zip").putExtra(android.content.Intent.EXTRA_STREAM, u)) }
        see("你是「阿哲」"); see("搬 1 個人"); shot("p1-choose"); tap("搬 1 個人"); see("搬好了"); see("放進 1 個照片和檔案"); shot("p2-done")
        tap("再搬一個檔案"); see("選下載的壓縮檔"); shot("p3-how"); ui.onNodeWithContentDescription("返回").performClick(); tap("陳小明"); see("好漂亮"); shot("p4-chat")
    }

    @Test fun `照片和檔案分享進來，選人，聊天室裡看得到`() {
        fun art(): ByteArray { val b = Bitmap.createBitmap(900, 600, Bitmap.Config.ARGB_8888); android.graphics.Canvas(b).apply { drawColor(0xFF7EC8E3.toInt()); val p = android.graphics.Paint(1); p.color = 0xFFFFD54F.toInt(); drawCircle(680f, 170f, 80f, p); p.color = 0xFF3E8E5A.toInt(); drawRect(0f, 420f, 900f, 600f, p) }; return java.io.ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray() }
        val pic = give("p", art()); val doc = give("d", ByteArray(230_000) { 1 })
        val i = Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(pic, doc))
        act.onActivity { androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, i) }
        see("放進誰的聊天室？"); wait("照片") { ui.onAllNodes(hasContentDescription("照片")).fetchSemanticsNodes().isNotEmpty() }; shot("m1-attach"); tap("阿德")
        wait("聊天室裡的照片") { ui.onAllNodes(hasContentDescription("照片")).fetchSemanticsNodes().isNotEmpty() }; see("點一下打開"); shot("m2-chat")
        ui.onNode(hasContentDescription("照片")).performClick(); see("用別的 App 打開"); shot("m3-full"); tap("關閉")
        val room = runBlocking { dao.rooms().single().id }; assertEquals(2, runBlocking { dao.messages().count { it.file.isNotEmpty() } })
        runBlocking { app.recorder.record("com.discord", styled(app, listOf(Triple("阿德", "[照片]", System.currentTimeMillis())), shortcut = "d1"), System.currentTimeMillis()) }; tap("點一下看怎麼打開"); see("到 DC 看"); see("從手機選檔案補上"); shot("m4-missing"); assertTrue(room.isNotEmpty())
    }

    @Test fun `打開自動備份，匯入的 LINE 檔也自動上傳`() = FakeDrive().use { d ->
        fun box(t: String) = ui.onNode(hasSetTextAction() and hasText(t)).performScrollTo()
        fun press() = ui.onNodeWithText("☁️ 登入並開始備份").performScrollTo().performClick()
        d.plug(app); tap("設定"); tap("資料與備份"); see("自動備份"); tap("Google 雲端"); see("1️⃣ 第一次：先在 Google 設定"); shot("g1-off")
        see("至少 6 個字"); box("至少 6 個字").performTextInput("secret1"); see("再打一次"); box("再打一次").performTextInput("secret2"); see("兩次不一樣")
        box("再打一次").performTextReplacement("secret1"); see("☁️ 登入並開始備份"); d.why = com.kamaje122.kmpeople.core.CloudException("Google 還不認得這個 App", login = true)
        press(); see("⚠️ Google 還不認得這個 App"); shot("g2-why"); assertFalse(app.settings.current.cloud)
        d.why = null; press(); see("✅ 自動備份中"); wait("第一份備份") { d.live("backup").size == 1 && app.cloud.busy.value.isEmpty() }; see("👤 me@example.com"); shot("g3-on")
        val f = File(app.cacheDir, "x.txt").apply { writeText("[LINE] 與陳小明的聊天記錄\n\n2025/03/01（六）\n下午03:00\t陳小明\t週末有空嗎") }
        runBlocking { app.cloud.add(f); app.cloud.run() }; assertEquals(f.readText(), d.live("line").single().bytes.decodeToString())
        app.settings.update { it.copy(cloudLogin = true, cloudWhy = "Google 要你重新登入") }; see("🔑 重新登入"); shot("g4-stop")
        tap("🔑 重新登入"); see("☁️ 現在備份"); assertFalse(app.settings.current.cloudLogin)
    }

    @Test fun `從個人資料加 Discord，寫回 Notion 後就變成打開`() {
        tap("通訊錄"); tap("陳小明"); ui.onNodeWithText("陳小明").performClick(); see("聊天平台"); shot("p1-platforms")
        ui.onNode(hasContentDescription("加 DC") and hasClickAction()).performScrollTo().performClick(); see("陳小明 的 Discord"); ui.onNode(hasSetTextAction()).performTextInput("https://discord.com/users/123456789012345678"); shot("p2-discord")
        tap("存到 Notion"); wait("存好回到個人資料") { ui.onAllNodes(hasContentDescription("打開 DC")).fetchSemanticsNodes().isNotEmpty() }; shot("p3-done")
        shadowOf(app).clearNextStartedActivities(); ui.onNode(hasContentDescription("打開 DC") and hasClickAction()).performScrollTo().performClick(); ui.waitForIdle()
        act.onActivity { a -> val i = shadowOf(a).nextStartedActivity ?: shadowOf(app).nextStartedActivity; assertEquals("https://discord.com/users/123456789012345678", i.dataString) }
    }

    @Test fun `空格、小數點、日期打到一半都不會被吃掉`() {
        openEdit(); val f = field("綽號"); f.performTextInputSelection(TextRange(2)); f.performTextInput(" "); f.performTextInput("a"); f.assertTextContains("阿明 a")
        val d = field("出生年月日"); d.performTextInputSelection(TextRange(10)); for (c in " 09:00") d.performTextInput("$c"); d.assertTextContains("1995-03-05 09:00")
        d.performTextReplacement("明天"); see("日期看不懂"); ui.onNode(hasText("存到 Notion", substring = true) and hasClickAction()).assertIsNotEnabled(); shot("w4-wrong")
        d.performTextReplacement("民國84年3月5日"); ui.waitForIdle(); ui.onNode(hasText("改了 1 格", substring = true)).assertIsEnabled()
    }

    @Test fun `選項、關聯、機密、打勾`() {
        openEdit(); section("💼 工作"); list().performScrollToNode(hasText("公司")); ui.onNode(hasText("公司") and hasClickAction()).performClick(); see("完成（選了 1 個）")
        ui.onNode(hasSetTextAction() and hasText("找選項", substring = true)).performTextInput("海邊民宿"); shot("w5-options"); tap("新增「海邊民宿」"); tap("完成（選了 2 個）")
        section("🤝 關係"); list().performScrollToNode(hasText("家人")); shot("w6-relation"); ui.onNode(hasText("家人") and hasClickAction()).performClick(); see("Mia 林美雅"); tap("➕ 王大華"); shot("w7-people"); tap("完成（選了 2 個）")
        section("🔒 機密資料"); field("身分證字號").performTextReplacement("B200000002"); section("📋 其他"); list().performScrollToNode(hasText("吃素")); tap("吃素")
        tap("改了 4 格"); see("內容不顯示"); assertTrue(ui.onAllNodesWithText("改成：B200000002").fetchSemanticsNodes().isEmpty()); see("Mia 林美雅、王大華"); shot("w8-review"); ui.onAllNodesWithText("存到 Notion").onLast().performClick()
        wait("存好") { w.writes().isNotEmpty() && w.prop(1, "吃素").getBoolean("checkbox") }; assertEquals(2, w.prop(1, "公司").getJSONArray("multi_select").length()); assertEquals(2, w.prop(1, "家人").getJSONArray("relation").length()); assertEquals(setOf("公司", "家人", "身分證字號", "吃素"), w.writes().single().second.getJSONObject("properties").keys().asSequence().toSet())
        see("個人資料")
    }

    @Test fun `不認識的人：直接新增，聊天室歸給他`() {
        tap("上線嗎"); see("新增到通訊錄"); tap("從通訊錄選"); shot("w9-link"); tap("通訊錄沒有他，新增一位"); see("新增聯絡人"); see("阿德"); field("Phone").performTextInput("0977"); shot("w10-new"); tap("存到 Notion"); see("新增「阿德」？"); ui.onAllNodesWithText("存到 Notion").onLast().performClick()
        wait("聊天室歸給他") { people("阿德").singleOrNull()?.let { p -> runBlocking { dao.rooms() }.single().personId == p.id } == true }; see("上線嗎"); see("0977"); assertEquals(1, w.writes().size)
    }

    @Test fun `新增欄位後馬上能填；撞名會說`() {
        openEdit(); tap("新增欄位"); see("這一格要填什麼？"); ui.onNode(hasSetTextAction() and hasText("欄位名稱")).performTextInput("Phone"); tap("新增到 Notion"); see("已經有「Phone」這個欄位了"); assertTrue(w.writes().isEmpty())
        ui.onNode(hasSetTextAction() and hasText("欄位名稱")).performTextReplacement("血型"); tap("🔘 單選"); shot("w11-field"); tap("新增到 Notion"); see("🆕 剛新增的欄位"); shot("w12-added"); assertEquals("select", w.schema.getValue("血型").getString("type"))
        list().performScrollToNode(hasText("血型")); ui.onNode(hasText("血型") and hasClickAction()).performClick(); ui.onNode(hasSetTextAction() and hasText("找選項", substring = true)).performTextInput("O"); tap("新增「O」"); tap("改了 1 格"); ui.onAllNodesWithText("存到 Notion").onLast().performClick()
        wait("存好") { !w.prop(1, "血型").isNull("select") }; see("血型"); see("O")
    }

    @Test fun `沒權限時教怎麼打開，打的字還在，再按一次就成功`() {
        w.powers = setOf("read"); openEdit(); field("Email").performTextInput("ming@example.com"); tap("改了 1 格"); ui.onAllNodesWithText("存到 Notion").onLast().performClick()
        see("Notion 還不准 App 修改"); shot("w13-access"); tap("等一下"); field("Email").assertTextContains("ming@example.com"); w.powers = w.powers + "update"; tap("改了 1 格"); ui.onAllNodesWithText("存到 Notion").onLast().performClick(); wait("存好") { people("陳小明").single().email == "ming@example.com" }
    }

    @Test fun `別人剛改過，會問要用誰的`() {
        openEdit(); field("Phone").performTextReplacement("0911"); w.prop(1, "Phone").put("phone_number", "0999"); tap("改了 1 格"); ui.onAllNodesWithText("存到 Notion").onLast().performClick(); see("Notion 上剛剛有人改過"); see("Notion 現在：0999"); shot("w14-clash"); assertTrue(w.writes().isEmpty()); tap("用我打的"); wait("存好") { w.prop(1, "Phone").optString("phone_number") == "0911" }
    }

    @Test fun `上鎖再解開、轉螢幕，都停在原地而且字還在；離開前會問`() {
        openEdit(); field("Phone").performTextReplacement("0911"); AppLock.unlocked.value = true; app.settings.update { it.copy(pinHash = "x") }; ui.waitForIdle()
        AppLock.unlocked.value = false; see("已上鎖"); assertFalse(ui.onAllNodesWithText("Phone").fetchSemanticsNodes().isNotEmpty()); AppLock.unlocked.value = true; see("改了 1 格"); field("Phone").assertTextContains("0911")
        act.recreate(); see("改了 1 格"); field("Phone").assertTextContains("0911")
        ui.onNodeWithContentDescription("返回").performClick(); see("不存就離開？"); tap("取消"); ui.onNodeWithContentDescription("返回").performClick(); tap("不存，離開"); see("編輯資料"); assertTrue(w.writes().isEmpty())
        tap("編輯資料"); see("還沒有修改"); app.settings.update { it.copy(pinHash = "") }
    }

    @Test fun `沒有網路時說清楚，連上再試`() {
        openEdit(); ui.onNodeWithContentDescription("返回").performClick(); val good = app.sync.base; app.sync.base = "http://127.0.0.1:1"; tap("編輯資料"); see("打不開"); shot("w15-offline"); app.sync.base = good; tap("再試一次"); see("還沒有修改")
    }

    @Test fun `通訊錄和設定都有新增`() { tap("通訊錄"); see("➕ 新增聯絡人"); shot("w16-people"); tap("設定"); tap("Notion 通訊錄"); see("🧩 新增欄位"); shot("w17-settings"); tap("🧩 新增欄位"); see("這一格要填什麼？") }

    // ── 第 2 步：用 KM 行事曆的同一把金鑰 ──
    private val calendar = "io.github.kamaje122.calwidget"
    private fun go(t: String) { see(t); ui.onAllNodes(hasText(t, substring = true) and hasClickAction()).onFirst().performScrollTo().performClick(); ui.waitForIdle() }
    private fun installCalendar(entry: Boolean = true) {
        val pm = shadowOf(app.packageManager); pm.installPackage(PackageInfo().apply { packageName = calendar; versionName = "3" })
        fun add(cls: String, f: IntentFilter) { val c = ComponentName(calendar, "$calendar.$cls"); pm.addActivityIfNotPresent(c); pm.addIntentFilterForActivity(c, f) }
        if (entry) add("WidgetConfigActivity", IntentFilter(Intent.ACTION_VIEW).apply { addCategory(Intent.CATEGORY_DEFAULT); addCategory(Intent.CATEGORY_BROWSABLE); addDataScheme("kmcal"); addDataAuthority("oauthdone", null) })
        add("MainActivity", IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        shadowOf(app).checkActivities(true)
    }
    private fun openSetup() { tap("設定"); tap("Notion 通訊錄"); go("換金鑰或資料庫"); tap("換一把金鑰或資料庫") }
    private fun copy(t: String) = app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", t))

    @Test fun `有裝 KM 行事曆：打開它、貼上同一把金鑰就連好`() {
        installCalendar(); openSetup(); see("KM 行事曆用的是同一種 Notion 金鑰"); assertTrue(ui.onAllNodesWithText("做一把鑰匙").fetchSemanticsNodes().isEmpty()); shot("k1-reuse")
        shadowOf(app).clearNextStartedActivities(); go("打開 KM 行事曆"); shadowOf(app).nextStartedActivity.let { assertEquals("kmcal://oauthdone", it.dataString); assertEquals(calendar, it.`package`); assertEquals(Intent.ACTION_VIEW, it.action) }
        copy("  ntn_good_token\n"); w.shared = linkedMapOf("工作行事曆" to "ds-cal", "人脈存摺" to FakeWorkspace.DB); go("貼上"); go("檢查"); see("哪一個是通訊錄？"); see("沒有看到通訊錄？"); shot("k2-pick"); tap("👉 人脈存摺"); see("✅ 已連接「人脈存摺」")
        assertEquals("ntn_good_token", SecretBox.token(app)); assertEquals(FakeWorkspace.DB, app.settings.current.notionDb); assertTrue("金鑰用完要從剪貼簿拿掉", app.getSystemService(ClipboardManager::class.java).primaryClip == null)
    }

    @Test fun `舊版 KM 行事曆沒有那個入口，就打開它的首頁`() {
        installCalendar(entry = false); openSetup(); shadowOf(app).clearNextStartedActivities(); go("打開 KM 行事曆"); assertEquals("$calendar.MainActivity", shadowOf(app).nextStartedActivity.component!!.className)
    }

    @Test fun `沒裝 KM 行事曆：照原本四步，也能切過去`() {
        openSetup(); see("做一把鑰匙"); shot("k3-fresh"); go("我已經有 KM 行事曆的金鑰"); see("設定中心 → 同步更新"); assertTrue(ui.onAllNodesWithText("打開 KM 行事曆").fetchSemanticsNodes().isEmpty()); shot("k4-notinstalled"); go("沒有金鑰，做一把新的"); see("做一把鑰匙")
    }

    @Test fun `金鑰看不到任何資料庫、或金鑰不對，都說清楚`() {
        installCalendar(); openSetup(); w.shared.clear(); copy("ntn_good_token"); go("貼上"); go("檢查"); see("還看不到任何資料庫。到 Notion 打開這把金鑰的連線"); ui.onNodeWithText("還看不到任何資料庫", substring = true).performScrollTo(); shot("k5-none")
        copy("ntn_wrong_token"); go("貼上"); go("檢查"); see("金鑰不對"); assertEquals("原本的連線還在", "ntn_good_token", SecretBox.token(app))
    }
}
