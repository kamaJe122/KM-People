package com.kamaje122.kmpeople.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.kamaje122.kmpeople.core.Phone
import com.kamaje122.kmpeople.maps.GoogleMaps
import com.kamaje122.kmpeople.maps.Here
import com.kamaje122.kmpeople.maps.MapsMcp
import com.kamaje122.kmpeople.maps.TravelMode
import com.kamaje122.kmpeople.ui.common.Block
import com.kamaje122.kmpeople.ui.common.Clip
import com.kamaje122.kmpeople.ui.common.KmButton
import com.kamaje122.kmpeople.ui.common.Tone
import com.kamaje122.kmpeople.ui.common.ValueRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val SHOPS = listOf("餐廳", "咖啡", "伴手禮", "花店", "加油站", "停車場")

/** 個人資料 → 去找他：現在過去要多久、沿路有什麼店。按下去才連網。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WayBlock(address: String, go: (String) -> Unit, /** 把「我大約 25 分鐘到」傳給他 */ tell: ((String) -> Unit)? = null) = Block("🚗 去找他") {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val small = MaterialTheme.typography.bodySmall; val soft = MaterialTheme.colorScheme.onSurfaceVariant; val red = MaterialTheme.colorScheme.error
    val maps = remember { GoogleMaps(ctx) }
    if (!remember { maps.isReady }) {
        Text("查現在過去要多久、沿路有什麼店。第一次要貼上你自己的免費金鑰。", color = soft)
        KmButton("設定 Google 地圖", { go("settings/maps") }, Modifier.fillMaxWidth(), "🔑")
        return@Block
    }
    var from by remember { mutableStateOf(maps.from) }; var mode by remember { mutableStateOf(maps.mode) }; var edit by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf("") }; var why by remember(address) { mutableStateOf("") }
    // 查到的車程，和那一次真正的出發地（沿路找店要用同一條路）
    var way by remember(address) { mutableStateOf<MapsMcp.Way?>(null) }; var start by remember(address) { mutableStateOf("") }
    var shop by remember(address) { mutableStateOf("") }; var found by remember(address) { mutableStateOf<MapsMcp.Along?>(null) }

    fun reset() { way = null; why = ""; shop = ""; found = null }
    fun ask(doing: String, work: suspend () -> Unit) {
        busy = doing; why = ""
        scope.launch(Dispatchers.Main) {
            try { work() } catch (e: CancellationException) { throw e } catch (e: Exception) { why = (e as? MapsMcp.Failure)?.message ?: "查不到，請再試一次。" }
            busy = ""
        }
    }
    fun look() {
        reset(); maps.from = from; maps.mode = mode
        ask("正在查車程…") {
            start = if (from.trim() == GoogleMaps.HERE) Here.find(ctx) ?: throw MapsMcp.Failure("抓不到現在的位置，請打開手機定位，或自己填出發地。") else from
            way = withContext(Dispatchers.IO) { maps.way(start, address, mode) }
        }
    }
    fun shops(what: String) {
        shop = what; found = null
        ask("正在找沿路的$what…") { found = withContext(Dispatchers.IO) { maps.along(start, address, mode, what) } }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (Here.allowed(ctx)) look() else { why = "沒有定位權限，請自己填出發地。"; edit = true }
    }

    ValueRow("從哪裡出發", from.ifBlank { "還沒填" }) { edit = !edit }
    if (edit) {
        OutlinedTextField(from, { from = it; reset() }, Modifier.fillMaxWidth(), label = { Text("地址或地名") }, singleLine = true)
        if (from.trim() != GoogleMaps.HERE) KmButton("從現在的位置出發", { from = GoogleMaps.HERE; reset() }, icon = "📍", tone = Tone.OUTLINE)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { TravelMode.entries.forEach { m -> FilterChip(m == mode, { mode = m; reset() }, { Text(m.text) }, enabled = busy.isEmpty()) } }
    KmButton("現在過去要多久", { if (from.trim() == GoogleMaps.HERE && !Here.allowed(ctx)) permission.launch(Here.PERMISSIONS.toTypedArray()) else look() }, Modifier.fillMaxWidth(), "🔍", Tone.FILLED, busy.isEmpty() && from.isNotBlank())
    way?.let { w ->
        Text("${mode.text} ${w.minutes} 分鐘・${"%.1f".format(w.meters / 1000.0)} 公里", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (tell != null) "我大約 ${w.minutes} 分鐘到".let { x -> KmButton("傳給他「$x」", { tell(x) }, Modifier.fillMaxWidth(), "💬") }
        Text("沿路找店" + if (mode == TravelMode.SCOOTER || mode == TravelMode.TRANSIT) "（照開車的路線找）" else "", color = soft)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { SHOPS.forEach { x -> FilterChip(x == shop, { shops(x) }, { Text(x) }, enabled = busy.isEmpty()) } }
    }
    found?.let { f ->
        if (f.text.isNotEmpty()) Text(f.text)
        f.stops.forEachIndexed { i, s -> if (s.url.isNotEmpty()) KmButton("${MapsMcp.number(i)} 看地圖" + when (s.extraMinutes) { null -> ""; 0 -> "・順路"; else -> "・多 ${s.extraMinutes} 分鐘" }, { Phone.view(ctx, s.url) }, Modifier.fillMaxWidth(), tone = Tone.OUTLINE) }
    }
    if (busy.isNotEmpty()) Text(busy, color = soft)
    if (why.isNotEmpty()) Text("⚠️ $why", color = red)
    Text(if (way != null) "資料來自 Google Maps" else "按下去才會把出發地和他的地址送給 Google，不會送名字。", style = small, color = soft)
}

/** 設定 → Google 地圖：貼上金鑰，試過能不能用。 */
@Composable
fun MapsBlocks() {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val small = MaterialTheme.typography.bodySmall; val soft = MaterialTheme.colorScheme.onSurfaceVariant
    val maps = remember { GoogleMaps(ctx) }
    // 金鑰只放在記憶體，不進畫面的存檔
    var key by remember { mutableStateOf("") }; var ready by remember { mutableStateOf(maps.isReady) }
    var said by remember { mutableStateOf(maps.usage) }; var failed by remember { mutableStateOf(false) }; var busy by remember { mutableStateOf(false) }

    fun save() {
        maps.key = key; key = ""; Clip.clear(ctx); ready = true; busy = true; failed = false; said = "正在測試…"
        scope.launch(Dispatchers.Main) {
            val problem = withContext(Dispatchers.IO) { runCatching { maps.tryKey() }.exceptionOrNull() }
            busy = false; failed = problem != null
            said = if (problem == null) "金鑰可以用・${maps.usage}" else (problem as? MapsMcp.Failure)?.message ?: "測試失敗，請再試一次。"
        }
    }

    Block("可以做什麼") {
        Text("🚗 個人資料 → 去找他：現在過去要多久")
        Text("☕ 沿路有什麼餐廳、咖啡、伴手禮")
        Text("只有按下去時才會連 Google，只送出發地和地址，不送名字。", style = small, color = soft)
    }
    Block("1️⃣ 拿一把免費金鑰") {
        Text("用 Google 帳號就能拿，不用信用卡，一天可以查 ${GoogleMaps.FREE_PER_DAY} 次。")
        KmButton("取得免費金鑰", { Phone.view(ctx, GoogleMaps.KEY_PAGE) }, Modifier.fillMaxWidth(), "🌐", Tone.OUTLINE)
    }
    Block("2️⃣ 貼上金鑰") {
        OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth(), label = { Text(if (ready) "已經存好了，要換再貼新的" else "Maps Demo Key") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KmButton("貼上", { key = Clip.paste(ctx) }, Modifier.weight(1f), "📋")
            KmButton("儲存並測試", ::save, Modifier.weight(1.4f), tone = Tone.FILLED, enabled = !busy && key.isNotBlank())
        }
        if (said.isNotEmpty()) Text((if (failed) "⚠️ " else "") + said, color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        Text("金鑰會加密，只存在這支手機，不會放進備份檔。", style = small, color = soft)
    }
    if (ready) Block("移除") { KmButton("移除金鑰", { maps.key = ""; ready = false; failed = false; said = "已移除金鑰" }, Modifier.fillMaxWidth(), tone = Tone.DANGER, enabled = !busy) }
}
