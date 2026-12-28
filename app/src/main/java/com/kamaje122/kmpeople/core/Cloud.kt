package com.kamaje122.kmpeople.core

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import com.kamaje122.kmpeople.KmApp
import com.kamaje122.kmpeople.data.Backup
import com.kamaje122.kmpeople.km
import com.kamaje122.kmpeople.notion.each
import com.kamaje122.kmpeople.update.UpdateManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.LocalDate
import java.util.UUID

/**
 * 自動備份到使用者自己的 Google 雲端硬碟。
 * 對話：每天一份加密檔，留最近 7 天。匯入的 LINE 檔：原樣放一份。
 * 每次都放新檔案，不蓋掉舊的；清理時只動「這次安裝」自己放的，換手機後不會把舊手機的備份擠掉。
 */
class Cloud(private val app: KmApp) {
    /** 正在做什麼；空的 = 沒有在動 */
    val busy = MutableStateFlow("")
    /** 還沒上傳的 LINE 檔有幾個 */
    val waiting = MutableStateFlow(0)
    /** 測試時換掉 */
    var key: DriveKey = GoogleKey(app)
    var base = "https://www.googleapis.com"
    private val lock = Mutex()
    private val outbox get() = File(app.filesDir, "outbox")
    private fun files() = outbox.listFiles()?.filter { !it.name.endsWith(".part") }?.sortedBy { it.lastModified() }.orEmpty()

    // ── 開關 ──

    /** 登入成功之後：記住是哪個帳號，馬上備份第一次。 */
    suspend fun turnOn(token: String) = withContext(Dispatchers.IO) {
        val mail = lock.withLock {
            JSONObject(call("GET", "$base/drive/v3/about?fields=user(emailAddress)", token).text).getJSONObject("user").getString("emailAddress")
        }
        app.settings.update { it.copy(cloud = true, cloudMail = mail, cloudDir = if (it.cloudMail == mail) it.cloudDir else "", cloudId = it.cloudId.ifEmpty { UUID.randomUUID().toString() }, cloudWhy = "", cloudLogin = false) }
        schedule()
    }

    /** 已經在雲端的檔案不會刪。 */
    suspend fun turnOff() = withContext(Dispatchers.IO) {
        val mail = app.settings.current.cloudMail
        app.settings.update { it.copy(cloud = false, cloudMail = "", cloudDir = "", cloudId = "", cloudAt = 0, cloudWhy = "", cloudLogin = false) }
        app.getSystemService(JobScheduler::class.java).cancel(JOB)
        lock.withLock { SecretBox.setBackupPass(app, ""); outbox.deleteRecursively(); waiting.value = 0 }
        key.revoke(mail)
    }

    fun schedule() {
        val js = app.getSystemService(JobScheduler::class.java)
        if (!app.settings.current.cloud || js.getPendingJob(JOB) != null) return
        js.schedule(JobInfo.Builder(JOB, ComponentName(app, CloudJob::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(DAY).build())
    }

    // ── 備份 ──

    /** 匯入好的 LINE 檔先放進待傳區，沒有網路也不會漏掉。 */
    fun add(f: File) {
        if (!app.settings.current.cloud) return
        outbox.mkdirs()
        val to = File(outbox, "${LocalDate.now()} ${f.name}".let { n -> if (File(outbox, n).exists()) "${System.currentTimeMillis()} $n" else n })
        // 先用別的名字寫完再改名，免得寫到一半就被傳上去
        val part = File(outbox, UUID.randomUUID().toString() + ".part"); f.copyTo(part); part.renameTo(to)
        waiting.value = files().size
    }

    /** @param force 使用者自己按「現在備份」；不然一天一次。 @return 要不要等一下再試 */
    suspend fun run(force: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            val s = app.settings.current; waiting.value = files().size
            val due = force || System.currentTimeMillis() - s.cloudAt !in 0..20 * 3_600_000L
            if (!s.cloud || (!due && waiting.value == 0)) return@withLock false
            try {
                busy.value = "連接 Google 雲端…"
                val token = token(s.cloudMail); val dir = folder(token)
                files().forEach { f ->
                    busy.value = "正在存 LINE 檔…"
                    if (on()) { line(token, dir, f); f.delete(); waiting.value = files().size }
                }
                if (due) { busy.value = "正在備份對話…"; if (on()) { chats(token, dir) } }
                app.settings.update { if (!it.cloud) it else it.copy(cloudAt = if (due) System.currentTimeMillis() else it.cloudAt, cloudWhy = "", cloudLogin = false) }
                false
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                val c = e as? CloudException ?: CloudException("備份時出錯（${e.javaClass.simpleName}）", retry = true)
                app.settings.update { if (!it.cloud) it else it.copy(cloudWhy = c.message!!, cloudLogin = c.login) }
                c.retry
            } catch (_: OutOfMemoryError) {
                app.settings.update { it.copy(cloudWhy = "對話太多，手機記憶體不夠") }; false
            } finally { busy.value = "" }
        }
    }

    private fun on() = app.settings.current.cloud

    private suspend fun chats(token: String, dir: String) {
        val d = app.db.dao(); val messages = d.messages()
        // 手機是空的就不傳，沒有東西可以備份
        if (messages.isEmpty()) return
        val pass = SecretBox.backupPass(app).ifEmpty { throw CloudException("備份密碼不見了。請關掉自動備份，再重新打開一次", login = false) }
        val day = LocalDate.now().toString(); val id = app.settings.current.cloudId
        upload(token, dir, "KM人脈備份-$day.kmbak", "application/octet-stream", Backup.export(d.rooms(), messages, pass, app.own()).toByteArray(), JSONObject().put("km", "backup").put("phone", id).put("day", day))
        val days = HashSet<String>()
        list(token, "'$dir' in parents and trashed=false and appProperties has { key='phone' and value='$id' }", "id,appProperties").forEach { f ->
            val p = f.optJSONObject("appProperties"); if (p?.optString("km") != "backup") return@forEach
            // 新的在前面：每天留最新的一份，留 7 天；其他丟進雲端的垃圾桶（30 天內還救得回來）
            if (days.size >= KEEP || !days.add(p.optString("day"))) call("PATCH", "$base/drive/v3/files/${f.getString("id")}?fields=id", token, JSONObject().put("trashed", true).toString().toByteArray())
        }
    }

    private suspend fun line(token: String, dir: String, f: File) {
        val b = f.readBytes(); val md5 = MessageDigest.getInstance("MD5").digest(b).joinToString("") { "%02x".format(it) }
        // 同一個檔案匯入兩次、或上次傳完才斷線：不要再放一份
        if (list(token, "'$dir' in parents and trashed=false and appProperties has { key='md5' and value='$md5' }", "id").isNotEmpty()) return
        upload(token, dir, f.name, if (f.name.endsWith(".zip", true)) "application/zip" else "text/plain", b, JSONObject().put("km", "line").put("md5", md5))
    }

    // ── 雲端硬碟 ──

    private suspend fun folder(token: String): String {
        val old = app.settings.current.cloudDir
        if (old.isNotEmpty()) call("GET", "$base/drive/v3/files/$old?fields=id,trashed", token, missingOk = true).let { if (it.code == 200 && !JSONObject(it.text).optBoolean("trashed")) return old }
        val id = list(token, "mimeType='$FOLDER' and trashed=false and appProperties has { key='km' and value='root' }", "id").firstOrNull()?.getString("id")
            ?: JSONObject(call("POST", "$base/drive/v3/files?fields=id", token, JSONObject().put("name", "KM 人脈").put("mimeType", FOLDER).put("appProperties", JSONObject().put("km", "root")).toString().toByteArray()).text).getString("id")
        app.settings.update { it.copy(cloudDir = id) }
        return id
    }

    private suspend fun list(token: String, q: String, fields: String): List<JSONObject> {
        val o = JSONObject(call("GET", "$base/drive/v3/files?pageSize=100&orderBy=" + enc("createdTime desc") + "&fields=" + enc("files($fields)") + "&q=" + enc(q), token).text)
        return buildList { o.optJSONArray("files").each { add(it) } }
    }

    private suspend fun upload(token: String, dir: String, name: String, type: String, body: ByteArray, props: JSONObject) {
        val meta = JSONObject().put("name", name).put("parents", JSONArray().put(dir)).put("appProperties", props)
        val at = call("POST", "$base/upload/drive/v3/files?uploadType=resumable&fields=id", token, meta.toString().toByteArray(), extra = mapOf("X-Upload-Content-Type" to type, "X-Upload-Content-Length" to "${body.size}")).location
        val u = runCatching { URL(at) }.getOrNull()
        if (u == null || !(at.startsWith("$base/") || u.protocol == "https" && u.host.endsWith(".googleapis.com"))) throw CloudException("Google 雲端的回覆看不懂，請稍後再試", retry = true)
        call("PUT", at, "", body, type)
    }

    private class Reply(val code: Int, val text: String, val location: String)

    private suspend fun call(method: String, url: String, token: String, body: ByteArray? = null, type: String = "application/json; charset=UTF-8", extra: Map<String, String> = emptyMap(), missingOk: Boolean = false): Reply {
        var tries = 0
        while (true) {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                com.kamaje122.kmpeople.notion.NotionApi.setMethod(c, method); c.connectTimeout = 15_000; c.readTimeout = 120_000; c.instanceFollowRedirects = false
                if (token.isNotEmpty()) c.setRequestProperty("Authorization", "Bearer $token")
                extra.forEach { (k, v) -> c.setRequestProperty(k, v) }
                if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", type); c.setFixedLengthStreamingMode(body.size); c.outputStream.use { it.write(body) } }
                val code = c.responseCode
                if (code in 200..299) return Reply(code, c.inputStream.bufferedReader().use { it.readText() }, c.getHeaderField("Location").orEmpty())
                if (code == 404 && missingOk) return Reply(code, "", "")
                val text = runCatching { c.errorStream.bufferedReader().use { it.readText() } }.getOrDefault("")
                val slow = code == 429 || code == 403 && text.contains("rateLimitExceeded", true)
                if ((slow || code >= 500 && method != "PUT") && tries < 3) { tries++; delay(wait * tries); continue }
                throw when {
                    code == 401 -> { key.forget(token); CloudException("Google 要你重新登入", login = true) }
                    text.contains("accessNotConfigured") || text.contains("SERVICE_DISABLED") -> CloudException("Google 設定裡的「Google Drive API」還沒啟用。剛按下啟用的話，等幾分鐘再試")
                    text.contains("storageQuotaExceeded") -> CloudException("你的 Google 雲端空間滿了")
                    code == 403 && text.contains("insufficient", true) -> { key.forget(token); CloudException("沒有拿到雲端硬碟的權限。請再登入一次，並勾選雲端硬碟那一項", login = true) }
                    else -> CloudException("Google 雲端暫時沒辦法存（$code），請稍後再試", retry = true)
                }
            } catch (e: IOException) { throw CloudException(UpdateManager.networkError(e), retry = true) } finally { c.disconnect() }
        }
    }

    /** 通行證大約一小時就過期：先跟 Google 問一個能用的，手機裡存的那個被退回就換新的。 */
    private suspend fun token(mail: String): String {
        repeat(2) { n ->
            val t = when (val p = key.get(mail)) { is Pass.Ok -> p.token; is Pass.Ask -> throw CloudException("Google 要你重新登入", login = true) }
            try { call("GET", "$base/drive/v3/about?fields=user(emailAddress)", t); return t } catch (e: CloudException) { if (!e.login || n == 1) throw e }
        }
        error("")
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    companion object {
        const val JOB = 71
        const val KEEP = 7
        private const val DAY = 86_400_000L
        private const val FOLDER = "application/vnd.google-apps.folder"
        /** 測試時調短 */
        var wait = 2_000L
        /** 開著，可是要使用者來處理：該重新登入，或是超過三天沒有成功 */
        fun trouble(s: com.kamaje122.kmpeople.data.AppSettings, now: Long = System.currentTimeMillis()) = s.cloud && s.cloudWhy.isNotEmpty() && (s.cloudLogin || now - s.cloudAt > 3 * DAY)
    }
}

/** 系統每天叫醒一次，有網路時才會跑。 */
class CloudJob : JobService() {
    private var job: Job? = null
    override fun onStartJob(p: JobParameters): Boolean {
        job = km.scope.launch { val again = km.cloud.run(); jobFinished(p, again) }
        return true
    }
    override fun onStopJob(p: JobParameters): Boolean { job?.cancel(); return true }
}
