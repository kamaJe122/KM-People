package com.kamaje122.kmpeople.core

import com.kamaje122.kmpeople.data.Platform
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** 下載檔裡的一個檔案。[pack] 是第幾個壓縮檔。 */
class PackFile(val path: String, val size: Long, val pack: Int, val open: () -> InputStream) { val name get() = path.substringAfterLast('/') }

/** 一則訊息。照片一張一則。[kind]：[照片] 這類字樣；[file] 是 null 而 [kind] 有字，代表下載檔裡沒有附那個檔案。 */
class PackLine(val at: Long, val sender: String, val text: String, val kind: String = "", val file: PackFile? = null)

/**
 * 下載檔裡的一段對話。
 * @param name 空字串代表看不出來，要等知道哪個是我 @param coarse 時間只到分鐘 @param known 認得是誰、或已經有這間聊天室
 */
class PackThread(val platform: Platform?, val key: String, val name: String, val group: Boolean, val people: List<String>, val count: Int, val files: Int, val bytes: Long, val last: Long, val coarse: Boolean, val known: Boolean = false, val read: () -> List<PackLine>) {
    val id get() = "${platform?.id}|$key"
    fun title(me: String) = name.ifEmpty { (people - me).singleOrNull() ?: "WhatsApp 對話" }
    fun copy(platform: Platform? = this.platform, known: Boolean = this.known) = PackThread(platform, key, name, group, people, count, files, bytes, last, coarse, known, read)
}

/** 讀平台官方給的下載檔：FB／IG 的「下載你的資訊」、Messenger 的加密對話、WhatsApp 的「匯出對話」。 */
object Pack {
    class Bad(why: String) : Exception(why)
    private const val MAX = 80_000_000L
    private val THREAD = Regex("(?:^|.*/)messages/(?:inbox|archived_threads|message_requests|filtered_threads|e2ee_cutover)/([^/]+)/message_\\d+\\.(json|html)")

    /** @param names 使用者選的檔名 @return 空的代表這不是下載檔 */
    fun threads(files: List<PackFile>, names: List<String>): List<PackThread> {
        val hits = files.mapNotNull { f -> THREAD.matchEntire(f.path)?.let { Triple(f, it.groupValues[1], it.groupValues[2]) } }; val json = hits.filter { it.third == "json" }
        if (json.isEmpty() && hits.isNotEmpty()) throw Bad("這一份是 HTML 格式，讀不了。請再下載一次，「格式」選 JSON")
        val find = Finder(files); val out = ArrayList<PackThread>()
        json.groupBy { platform(it.first, files, names) to it.second }.forEach { (k, l) -> meta(k.first, k.second, l.map { it.first }.sortedBy { it.path }, find)?.let(out::add) }
        val packs = json.mapTo(HashSet()) { it.first.pack }
        for (f in files) if (f.path.endsWith(".json", true) && (f.pack !in packs || f.path.substringBeforeLast('/').substringAfterLast('/') == "messages") && f.size < MAX) secure(f, names, find)?.let(out::add)
        for (f in files) if (f.path.endsWith(".txt", true) && f.size < MAX && f.pack !in packs) whatsapp(f, files, names)?.let(out::add)
        return out.sortedByDescending { it.last }
    }

    /** 每個平台哪個名字是我：每一段對話都有的那個人。看不出來就不放。 */
    fun guessMe(l: List<PackThread>): Map<Platform?, String> = l.groupBy { it.platform }.mapNotNull { (p, t) ->
        val alone = t.filter { !it.group && it.name.isNotEmpty() }.mapNotNull { x -> (x.people - x.name).singleOrNull()?.takeIf { x.name in x.people } }
        val by = alone.ifEmpty { if (t.size < 2) emptyList() else t.flatMap { it.people } }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
        val best = by.firstOrNull() ?: return@mapNotNull null
        if (by.size > 1 && by[1].value == best.value) null else p to best.key
    }.toMap()

    private fun platform(f: PackFile, all: List<PackFile>, names: List<String>): Platform? {
        fun of(s: String) = s.contains("instagram", true).let { ig -> val fb = s.contains("facebook", true); if (ig == fb) null else if (ig) Platform.IG else Platform.FB }
        return of(f.path) ?: names.getOrNull(f.pack)?.let(::of) ?: of(all.filter { it.pack == f.pack }.take(3_000).mapNotNull { x -> Regex("your_(instagram|facebook)_activity").find(x.path)?.value }.distinct().joinToString())
    }

    /** 訊息裡寫的路徑，和壓縮檔裡的前半段不一定一樣：從後面對 */
    private class Finder(files: List<PackFile>) {
        private val by = files.groupBy { it.name }
        fun find(uri: String): PackFile? {
            if (uri.isEmpty() || "://" in uri) return null
            val u = uri.removePrefix("./"); val l = by[u.substringAfterLast('/')] ?: return null
            val tail = if ("messages/" in u) u.substring(u.indexOf("messages/")) else u
            return l.firstOrNull { it.path == u } ?: l.firstOrNull { it.path.endsWith("/$u") } ?: l.firstOrNull { it.path == tail || it.path.endsWith("/$tail") }
        }
    }

    private fun json(f: PackFile): JSONObject? = runCatching { if (f.size > MAX) null else JSONObject(String(f.open().use { it.readBytes() }, Charsets.UTF_8)) }.getOrNull()

    /** Meta 把中文的每個位元組各寫成一個字，要合回來。本來就正常的字不動。 */
    fun fix(s: String): String = if (s.all { it.code < 128 } || s.any { it.code > 255 }) s else
        runCatching { Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(s.toByteArray(Charsets.ISO_8859_1))).toString() }.getOrDefault(s)

    private fun JSONArray?.items(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
    private fun sum(p: Platform?, key: String, name: String, group: Boolean, people: List<String>, coarse: Boolean, read: () -> List<PackLine>): PackThread? {
        val l = read(); if (l.isEmpty()) return null; val got = l.mapNotNull { it.file }.distinctBy { it.pack to it.path }
        return PackThread(p, key, name, group, (people + l.map { it.sender }).filter { it.isNotEmpty() }.distinct(), l.size, got.size, got.sumOf { it.size }, l.maxOf { it.at }, coarse, read = read)
    }

    // ── FB／IG「下載你的資訊」──
    private val BUCKETS = listOf("photos" to "[照片]", "gifs" to "[照片]", "videos" to "[影片]", "audio_files" to "[語音訊息]", "files" to "[檔案]")
    private val NOISE = Regex("(?:Liked a message|Reacted .{1,12} to your message|You (?:sent|unsent) an attachment\\.?|已對訊息按讚|對你的訊息.{0,8}(?:傳達了|按了).{1,12})\\s*", RegexOption.IGNORE_CASE)
    private val SENT = Regex(".{0,80}(?:sent an attachment|傳送了(?:一個)?附件)[.。]?")

    private fun meta(p: Platform?, key: String, parts: List<PackFile>, find: Finder): PackThread? {
        val first = json(parts[0]) ?: return null
        val people = first.optJSONArray("participants").items().map { fix(it.optString("name")).trim() }.filter { it.isNotEmpty() }
        val name = fix(first.optString("title")).trim().ifEmpty { return null }
        fun read(): List<PackLine> = parts.flatMap { f -> json(f)?.optJSONArray("messages").items() }.flatMap { m ->
            val at = m.optLong("timestamp_ms"); if (at <= 0 || m.optBoolean("is_unsent")) return@flatMap emptyList()
            val media = BUCKETS.flatMap { (b, k) -> m.optJSONArray(b).items().map { k to it.optString("uri") } } + (m.optJSONObject("sticker")?.optString("uri")?.takeIf { it.isNotEmpty() }?.let { listOf("[貼圖]" to it) } ?: emptyList())
            var text = fix(m.optString("content")).trim().let { if (NOISE.matches(it)) "" else it }
            m.optJSONObject("share")?.let { s -> val link = s.optString("link"); if (SENT.matches(text)) text = ""; if (link.isNotEmpty() && link !in text) text = "$text\n$link".trim() }
            if (media.isNotEmpty() && SENT.matches(text)) text = ""
            lines(at, fix(m.optString("sender_name")).trim(), text, media.map { (k, u) -> k to find.find(fix(u)) })
        }.sortedBy { it.at }
        return sum(p, key, name, people.size > 2, people, false, ::read)
    }

    /** 第一張帶著說明文字，其他張各自一則 */
    private fun lines(at: Long, who: String, text: String, media: List<Pair<String, PackFile?>>): List<PackLine> =
        if (media.isEmpty()) (if (text.isEmpty()) emptyList() else listOf(PackLine(at, who, text))) else media.mapIndexed { i, (k, f) -> PackLine(at + i, who, if (i == 0) text else "", k, f) }

    // ── Messenger 的加密對話 ──
    private fun kind(name: String) = when (Media.icon(name.lowercase())) { "🖼" -> "[照片]"; "🎬" -> "[影片]"; "🎤" -> "[語音訊息]"; else -> "[檔案]" }

    private fun secure(f: PackFile, names: List<String>, find: Finder): PackThread? {
        val o = json(f) ?: return null; val who = o.optJSONArray("participants") ?: return null
        if (!o.has("threadName") || o.optJSONArray("messages") == null) return null
        val stem = f.name.substringBeforeLast('.'); val people = (0 until who.length()).map { fix(who.optString(it)).trim() }.filter { it.isNotEmpty() }
        // 檔名後面的 _3 是平台加的編號
        val name = fix(o.optString("threadName")).ifEmpty { stem }.replace(Regex("_\\d+$"), "").trim()
        fun read() = json(f)?.optJSONArray("messages").items().flatMap { m ->
            val at = m.optLong("timestamp"); if (at <= 0 || m.optBoolean("isUnsent")) emptyList()
            else lines(at, fix(m.optString("senderName")).trim(), fix(m.optString("text")).trim(), m.optJSONArray("media").items().map { it.optString("uri") }.filter { it.isNotEmpty() }.map { u -> kind(u) to find.find(u) })
        }.sortedBy { it.at }
        return sum(if (names.getOrNull(f.pack).orEmpty().contains("instagram", true)) Platform.IG else Platform.FB, "secure/$stem", name, people.size > 2, people, false, ::read)
    }

    // ── WhatsApp「匯出對話」──
    private const val TAG = "上午|下午|凌晨|早上|中午|晚上|[AaPp]\\.?\\s?[Mm]\\.?"
    private val ROW = Regex("\\[?(\\d{1,4})[/.\\-](\\d{1,2})[/.\\-](\\d{1,4})[,，]?\\s+(?:($TAG)\\s?)?(\\d{1,2}):(\\d{2})(?::(\\d{2}))?(?:\\s?($TAG))?(?:]| -)\\s(.*)")
    private val WITH = listOf(Regex("WhatsApp Chat (?:with|-) (.+)", RegexOption.IGNORE_CASE), Regex("[與和](.+?)\\s?的\\s?WhatsApp\\s?(?:對話|聊天)(?:[記紀]錄)?"), Regex("WhatsApp\\s?(?:對話|聊天)(?:[記紀]錄)?\\s?[-－與和]\\s?(.+)"))
    /** 「IMG-1.jpg (檔案已附加)」；iPhone 是「<附件：1.jpg>」。各國語言的說明不同，只看檔名在不在壓縮檔裡。 */
    private val ATTACHED = listOf(Regex("(.+\\.\\w{2,5}) [(（].+[)）]"), Regex("<[^:：<>]+[:：]\\s?(.+\\.\\w{2,5})>"))

    private fun whatsapp(f: PackFile, all: List<PackFile>, names: List<String>): PackThread? {
        val head = runCatching { f.open().use { i -> val b = ByteArray(4_000); var n = 0; while (n < b.size) { val r = i.read(b, n, b.size - n); if (r < 0) break; n += r }; String(b, 0, n) } }.getOrDefault("")
        if (clean(head).lines().none { ROW.matches(it) }) return null
        val media = all.filter { it.pack == f.pack }.associateBy { it.name }
        fun read() = rows(clean(String(f.open().use { it.readBytes() }, Charsets.UTF_8))).map { (at, who, what) ->
            val top = what.substringBefore('\n').trim(); val hit = ATTACHED.firstNotNullOfOrNull { r -> r.matchEntire(top)?.groupValues?.get(1)?.trim()?.let(media::get) }
            if (hit != null) PackLine(at, who, what.substringAfter('\n', "").trim(), if (hit.name.startsWith("STK")) "[貼圖]" else kind(hit.name), hit) else PackLine(at, who, what)
        }
        val name = listOf(f.name, names.getOrNull(f.pack).orEmpty()).map { it.replace(Regex("(?:\\.zip|\\.txt)+$", RegexOption.IGNORE_CASE), "").replace(Regex("\\s?\\(\\d+\\)$"), "").trim() }.firstNotNullOfOrNull { s -> WITH.firstNotNullOfOrNull { it.matchEntire(s)?.groupValues?.get(1)?.trim() } }.orEmpty()
        val t = sum(Platform.WHATSAPP, "wa/${f.name}/$name", name, false, emptyList(), true, ::read) ?: return null
        return if ((t.people - name).size <= if (name.isEmpty()) 2 else 1) t else PackThread(t.platform, t.key, name.ifEmpty { "WhatsApp 群組" }, true, t.people, t.count, t.files, t.bytes, t.last, true, read = t.read)
    }

    private fun clean(s: String) = s.replace(Regex("[\\uFEFF\\u200E\\u200F\\u202A-\\u202E\\r]"), "").replace('\u202F', ' ').replace('\u00A0', ' ')

    fun rows(text: String, zone: ZoneId = ZoneId.systemDefault()): List<Triple<Long, String, String>> {
        val l = text.lines(); val hits = l.map { ROW.matchEntire(it)?.groupValues }
        // 月和日誰在前：有一個大於 12 就知道；都沒有的話，有寫 AM／PM 的多半是月在前
        val monthFirst = hits.any { it != null && it[2].toInt() > 12 } || hits.none { it != null && it[1].length < 4 && it[1].toInt() > 12 } && hits.any { it != null && (it[4] + it[8]).isNotEmpty() }
        val out = ArrayList<Triple<Long, String, StringBuilder>>(); var open = false
        l.forEachIndexed { i, s ->
            val g = hits[i]; val at = g?.let { time(it, monthFirst, zone) }
            if (at == null) { if (open) out.last().third.append('\n').append(s) }
            else { val who = g[9].substringBefore(": ", ""); open = who.isNotBlank(); if (open) out += Triple(at, who.trim(), StringBuilder(g[9].substringAfter(": "))) }
        }
        return out.map { Triple(it.first, it.second, it.third.toString().trim()) }.filter { it.third.isNotEmpty() }
    }

    private fun time(g: List<String>, monthFirst: Boolean, zone: ZoneId): Long? = runCatching {
        val (a, b, c) = listOf(g[1], g[2], g[3]).map { it.toInt() }; fun year(y: Int) = if (y < 100) 2000 + y else y
        val day = if (g[1].length == 4) LocalDate.of(a, b, c) else if (monthFirst) LocalDate.of(year(c), a, b) else LocalDate.of(year(c), b, a)
        val tag = (g[4] + g[8]).replace(Regex("[.\\s]"), "").uppercase()
        day.atTime(LocalTime.of(LineExport.hour(g[5].toInt(), tag), g[6].toInt(), g[7].ifEmpty { "0" }.toInt())).atZone(zone).toInstant().toEpochMilli()
    }.getOrNull()
}
