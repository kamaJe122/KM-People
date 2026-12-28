package com.kamaje122.kmpeople

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewModelScope
import com.kamaje122.kmpeople.core.SecretBox
import com.kamaje122.kmpeople.maps.GoogleMaps
import com.kamaje122.kmpeople.maps.Here
import com.kamaje122.kmpeople.maps.MapsMcp
import com.kamaje122.kmpeople.maps.TravelMode
import com.kamaje122.kmpeople.permission.AppPermissions
import com.kamaje122.kmpeople.ui.MainViewModel
import com.kamaje122.kmpeople.ui.screens.ProfileScreen
import com.kamaje122.kmpeople.ui.screens.SettingsPage
import com.kamaje122.kmpeople.ui.theme.KmTheme
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.Collections

/** 假的 Google 地圖伺服器，照官方工具說明的格式回答；店名是虛構的。 */
class FakeMaps : AutoCloseable {
    /** 工具名稱 → 問了什麼 */
    val asked: MutableList<Pair<String, JSONObject>> = Collections.synchronizedList(mutableListOf())
    val headers: MutableList<String> = Collections.synchronizedList(mutableListOf())
    @Volatile var down = false
    @Volatile var noShops = false
    private val before = MapsMcp.endpoint
    private val socket = java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))

    init {
        MapsMcp.endpoint = "http://127.0.0.1:${socket.localPort}/mcp"
        kotlin.concurrent.thread(isDaemon = true) { while (!socket.isClosed) runCatching { socket.accept().use(::serve) } }
    }
    override fun close() { MapsMcp.endpoint = before; socket.close() }

    private fun serve(s: java.net.Socket) {
        val i = s.getInputStream(); val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) { val c = i.read(); if (c < 0) return; head.append(c.toChar()) }
        val h = head.trim().lines().drop(1).associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
        val q = JSONObject(i.readNBytes(h["content-length"]!!.toInt()).decodeToString())
        val (code, out) = if (down) 503 to "down" else 200 to answer(q, h["x-goog-api-key"].orEmpty()).toString()
        val b = out.toByteArray()
        s.getOutputStream().apply { write("HTTP/1.1 $code X\r\nContent-Type: application/json\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(b); flush() }
    }

    private fun answer(q: JSONObject, key: String): JSONObject {
        val p = q.getJSONObject("params"); val result = JSONObject()
        val text = if (key != KEY) { result.put("isError", true); "API key not valid. Please pass a valid API key." } else {
            asked += p.getString("name") to p.getJSONObject("arguments")
            when (p.getString("name")) {
                "compute_routes" -> """{"routes":[{"duration":"1370s","distanceMeters":9800}]}"""
                "search_along_route" -> if (noShops) "{}" else """{"summary":"沿路有兩家：\n* **山海小館**，評分 4.6 [0]\n* **晨光食堂**，開到晚上九點 [1]","results":[
                    {"place":{"id":"a","location":{"latitude":24.1,"longitude":120.6},"googleMapsLinks":{"placeUrl":"https://maps.google.com/?cid=1"}},"detourSummary":{"detourDuration":"170s"}},
                    {"place":{"id":"b","location":{"latitude":24.2,"longitude":120.7}},"detourSummary":{"detourDuration":"0s"}}]}"""
                else -> error("沒有這個工具")
            }
        }
        result.put("content", JSONArray().put(JSONObject().put("type", "text").put("text", text)))
        return JSONObject().put("jsonrpc", "2.0").put("id", q.get("id")).put("result", result)
    }
    companion object { const val KEY = "good-key" }
}

/** 個人資料 → 去找他、設定 → Google 地圖。只有 Google 是假的。 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w393dp-h1800dp-xhdpi")
class MapsTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val vm by lazy { MainViewModel(app) }
    private val went = mutableListOf<String>()
    private val maps get() = GoogleMaps(app)
    private lateinit var google: FakeMaps

    @Before fun up() {
        fakeKeystore(); google = FakeMaps(); SecretBox.setToken(app, "ntn_good_token")
        runBlocking { FakeNotion(sampleRows().take(3)).use { app.sync.base = it.base; app.settings.update { s -> s.copy(setupDone = true, notionDb = "ds-1", notionDbName = "人脈存摺") }; app.sync.run(); app.sync.notes(app.db.dao().people().first { p -> p.name == "陳小明" }) } }
    }
    @After fun down() { google.close(); ui.activityRule.scenario.moveToState(Lifecycle.State.DESTROYED); shutdown(app.scope, vm.viewModelScope) }

    private fun show(content: @Composable () -> Unit) { ui.setContent { KmTheme { Surface { content() } } }; ui.waitForIdle() }
    private fun profile(name: String = "陳小明") { val id = runBlocking { app.db.dao().people().first { it.name == name }.id }; show { ProfileScreen(vm, id, went::add, {}) }; wait("聯絡方式") }
    private fun shows(t: String) = ui.onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun wait(t: String) = ui.waitUntil("等不到 $t", 8_000) { shadowOf(android.os.Looper.getMainLooper()).idle(); shows(t) }
    private fun tap(t: String) { ui.onNodeWithText(t, substring = true).performScrollTo().performClick(); ui.waitForIdle() }
    private fun shot(name: String) {
        val dir = System.getenv("KM_SHOTS") ?: return
        val v = ui.activity.window.decorView; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        ui.runOnUiThread { v.draw(android.graphics.Canvas(b)) }
        File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun `查車程，再沿路找店`() {
        maps.key = FakeMaps.KEY; maps.from = "台中車站"; profile()
        tap("機車"); assertTrue("還沒按就不能連網", google.asked.isEmpty())
        tap("現在過去要多久"); wait("機車 23 分鐘・9.8 公里")
        google.asked.single().let { (tool, q) ->
            assertEquals("compute_routes", tool); assertEquals("TWO_WHEELER", q.getString("travelMode"))
            assertEquals("台中車站", q.getJSONObject("origin").getString("address")); assertEquals("台中市測試路 1 號", q.getJSONObject("destination").getString("address"))
            assertFalse("不能送名字", "陳小明" in q.toString())
        }
        assertTrue(shows("照開車的路線找")); tap("餐廳"); wait("山海小館"); shot("people-way")
        assertTrue(shows("・山海小館，評分 4.6 ①")); assertTrue(shows("② 看地圖・順路")); assertTrue(shows("資料來自 Google Maps"))
        google.asked.last().let { (tool, q) ->
            assertEquals("search_along_route", tool); assertEquals("餐廳", q.getString("textQuery")); assertEquals("DRIVE", q.getString("travelMode"))
            assertEquals("台中車站", q.getJSONObject("routeEndpoints").getJSONObject("origin").getString("address")); assertFalse("陳小明" in q.toString())
        }
        tap("① 看地圖・多 3 分鐘"); assertEquals("https://maps.google.com/?cid=1", shadowOf(ui.activity).nextStartedActivity.dataString)
        tap("② 看地圖"); assertTrue(shadowOf(ui.activity).nextStartedActivity.dataString!!.startsWith("https://www.google.com/maps/search/?api=1&query=24.2,120.7"))
        assertEquals("下次記得交通方式", TravelMode.SCOOTER, maps.mode)
    }

    @Test fun `從現在的位置，按下去才問定位`() {
        maps.key = FakeMaps.KEY; profile(); assertNull(shadowOf(ui.activity).lastRequestedPermission)
        tap("現在過去要多久"); assertEquals(Here.PERMISSIONS, shadowOf(ui.activity).lastRequestedPermission.requestedPermissions.toList()); assertTrue(google.asked.isEmpty())
    }

    @Test fun `已經允許定位，就用現在的位置`() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        shadowOf(app.getSystemService(LocationManager::class.java)).apply {
            setProviderEnabled(LocationManager.GPS_PROVIDER, true)
            simulateLocation(Location(LocationManager.GPS_PROVIDER).apply { latitude = 24.13716; longitude = 120.68687; accuracy = 10f; time = System.currentTimeMillis(); elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos() })
        }
        maps.key = FakeMaps.KEY; profile(); tap("現在過去要多久"); wait("開車 23 分鐘"); tap("咖啡"); wait("山海小館")
        google.asked.forEach { (tool, q) -> assertEquals(tool, 24.13716, (q.optJSONObject("origin") ?: q.getJSONObject("routeEndpoints").getJSONObject("origin")).getJSONObject("latLng").getDouble("latitude"), 1e-6) }
        assertFalse("位置不能留在手機裡", app.getSharedPreferences("google_maps", 0).all.toString().contains("24.13"))
    }

    @Test fun `查不到時說清楚，其他資料照樣看得到`() {
        maps.key = FakeMaps.KEY; maps.from = "台中車站"; google.down = true; profile(); tap("現在過去要多久"); wait("暫時沒有回應"); assertTrue(shows("0900-000-001"))
        google.down = false; google.noShops = true; tap("現在過去要多久"); wait("23 分鐘"); tap("花店"); wait("沿路找不到「花店」"); assertTrue("車程還在", shows("23 分鐘"))
        google.noShops = false; tap("從哪裡出發"); ui.onNode(hasSetTextAction()).performTextReplacement("彰化車站"); ui.waitForIdle(); assertFalse("換了出發地，舊的車程要收起來", shows("23 分鐘"))
    }

    @Test fun `沒有金鑰先帶去設定`() {
        profile(); tap("設定 Google 地圖"); assertEquals("settings/maps", went.last())
    }
    @Test fun `沒有地址就不出現`() { maps.key = FakeMaps.KEY; profile("Mia 林美雅"); assertFalse(shows("去找他")) }

    @Test fun `金鑰試過才算數，也能移除`() {
        fun paste(k: String) { app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", k)); tap("📋 貼上"); tap("儲存並測試") }
        show { SettingsPage(vm, "maps", went::add, {}) }; shot("people-key"); paste("wrong"); wait("金鑰不對"); paste(" ${FakeMaps.KEY}\n"); wait("金鑰可以用"); assertEquals(FakeMaps.KEY, maps.key)
        assertFalse("要加密才能存", FakeMaps.KEY in app.getSharedPreferences("km_secret", 0).all.toString()); assertFalse("用完要從剪貼簿拿掉", app.getSystemService(ClipboardManager::class.java).hasPrimaryClip())
        assertTrue("有金鑰才會列出定位權限", AppPermissions.all(app).any { it.key == "location" })
        tap("移除金鑰"); assertFalse(maps.isReady); assertFalse(AppPermissions.all(app).any { it.key == "location" })
    }

    @Test fun `清空全部資料，金鑰和出發地一起刪`() { maps.key = FakeMaps.KEY; maps.from = "測試出發地"; runBlocking { app.wipe() }; assertEquals("", maps.key); assertEquals(GoogleMaps.HERE, maps.from) }
}
