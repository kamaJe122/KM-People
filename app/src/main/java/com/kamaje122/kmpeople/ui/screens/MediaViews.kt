package com.kamaje122.kmpeople.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kamaje122.kmpeople.core.Media
import com.kamaje122.kmpeople.core.Recorder
import com.kamaje122.kmpeople.km
import com.kamaje122.kmpeople.ui.ChatThread
import com.kamaje122.kmpeople.ui.MainViewModel
import com.kamaje122.kmpeople.ui.common.Avatar
import com.kamaje122.kmpeople.ui.common.BackButton
import com.kamaje122.kmpeople.ui.common.KmButton
import com.kamaje122.kmpeople.ui.common.Tone
import com.kamaje122.kmpeople.ui.common.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 從手機讀一張圖。false 表示打不開。 */
@Composable
internal fun picture(name: String, px: Int): Pair<android.graphics.Bitmap?, Boolean> {
    val m = LocalContext.current.km.media
    val s by produceState(m.cached(name, px) to true, name, px) { if (value.first == null) value = withContext(Dispatchers.IO) { m.picture(name, px) }.let { it to (it != null) } }
    return s
}

/** 泡泡裡的照片，或一格檔案。 */
@Composable
fun MediaBox(file: String, label: String, modifier: Modifier = Modifier) {
    val m = LocalContext.current.km.media
    val (b, ok) = if (Media.isPicture(file)) picture(file, 800) else null to false
    when {
        b != null -> Image(b.asImageBitmap(), label.ifEmpty { "照片" }, modifier.sizeIn(72.dp, 72.dp, 256.dp, 320.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Fit)
        ok -> Box(modifier.size(200.dp, 150.dp), contentAlignment = Alignment.Center) { Text("🖼", style = MaterialTheme.typography.headlineMedium) }
        else -> Row(modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(Media.icon(file), style = MaterialTheme.typography.headlineMedium)
            Column {
                Text(label.ifEmpty { "打開看" }, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(remember(file) { m.file(file).length().let { if (it > 0) Media.size(it) + "・點一下打開" else "檔案已經不在了" } }, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** 全螢幕看照片：兩指放大、拖著看。 */
@Composable
fun PictureDialog(file: String, label: String, close: () -> Unit) = Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
    val ctx = LocalContext.current; val m = ctx.km.media
    var zoom by remember { mutableFloatStateOf(1f) }; var move by remember { mutableStateOf(Offset.Zero) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val b = picture(file, 2_400).first
        if (b != null) Image(
            b.asImageBitmap(), label.ifEmpty { "照片" }, contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().pointerInput(Unit) { detectTransformGestures { _, pan, z, _ -> zoom = (zoom * z).coerceIn(1f, 6f); move = if (zoom == 1f) Offset.Zero else (move + pan).let { Offset(it.x.coerceIn(-size.width * (zoom - 1) / 2, size.width * (zoom - 1) / 2), it.y.coerceIn(-size.height * (zoom - 1) / 2, size.height * (zoom - 1) / 2)) } } }
                .graphicsLayer(scaleX = zoom, scaleY = zoom, translationX = move.x, translationY = move.y),
        )
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(16.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            KmButton("關閉", close)
            KmButton("用別的 App 打開", { if (!m.open(ctx, file, label)) toast(ctx, "沒有可以打開它的 App") })
            KmButton("分享", { m.share(ctx, file, label) })
        }
    }
}

/** 分享進來（或從聊天室選）的照片和檔案，要放進誰的聊天室。[key] 空白表示還沒選人。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttachPage(vm: MainViewModel, key: String, back: () -> Unit, done: (String) -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope(); val box by vm.km.media.inbox.collectAsStateWithLifecycle(); val home by vm.home.collectAsStateWithLifecycle()
    var mine by rememberSaveable { mutableStateOf(false) }; var q by rememberSaveable { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    fun save(t: ChatThread) {
        val room = t.rooms.maxWithOrNull(compareBy({ !Recorder.isActivity(it) }, { it.lastAt })) ?: return
        if (busy || box.files.isEmpty()) return
        busy = true
        scope.launch {
            val n = withContext(Dispatchers.IO) { vm.km.recorder.attach(room.id, box.files, mine) }
            vm.km.media.emptyInbox(); toast(ctx, "✅ 放進 $n 個，在 ${t.name} 的聊天室"); done(t.key)
        }
    }
    Scaffold(topBar = { TopAppBar(title = { Text("放進聊天室") }, navigationIcon = { BackButton(back) }) }) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (box.reading) { Text("正在讀檔案…"); LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    else if (box.files.isEmpty()) Text("沒有拿到檔案。請回到原本的 App 再分享一次。")
                    if (box.failed > 0) Text("⚠️ 有 ${box.failed} 個拿不到（可能太大，超過 300 MB）", color = MaterialTheme.colorScheme.error)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { box.files.forEach { Box(Modifier.heightIn(max = 130.dp)) { MediaBox(it.file, it.label) } } }
                    if (box.files.isNotEmpty()) {
                        Text("這是誰傳的？", fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { FilterChip(!mine, { mine = false }, { Text("對方傳的") }); FilterChip(mine, { mine = true }, { Text("我傳的") }) }
                        Text("只存在 KM 人脈，不會傳出去。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (key.isEmpty()) { Text("放進誰的聊天室？", fontWeight = FontWeight.Bold); OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), placeholder = { Text("找名字") }, singleLine = true) }
                    }
                }
            }
            if (box.files.isNotEmpty()) {
                if (key.isNotEmpty()) home.thread(key)?.let { t -> item { KmButton("放進 ${t.name} 的聊天室", { save(t) }, Modifier.fillMaxWidth(), "📎", Tone.FILLED, !busy) } }
                else items(home.threads.filter { q.isBlank() || it.name.contains(q.trim(), true) }, { it.key }) { t ->
                    Row(Modifier.fillMaxWidth().clickable(enabled = !busy) { save(t) }.heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Avatar(t.name, t.key, t.rooms.map { it.id }, 42.dp, emoji = t.person?.icon.orEmpty(), group = t.isGroup, stamp = t.lastAt)
                        Text(t.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge); Text(t.platforms.joinToString("・") { it.label }, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
