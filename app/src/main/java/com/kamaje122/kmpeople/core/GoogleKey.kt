package com.kamaje122.kmpeople.core

import android.accounts.Account
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** [message] 都是給使用者看的。[login]：要使用者重新登入才會好。[retry]：等一下自己再試就好。 */
class CloudException(message: String, val login: Boolean = false, val retry: Boolean = false) : Exception(message)

sealed interface Pass {
    data class Ok(val token: String) : Pass
    /** 要先讓使用者在 Google 的畫面按同意 */
    data class Ask(val screen: PendingIntent) : Pass
}

/** 跟手機上的 Google 要「雲端硬碟」的通行證。抽成介面，測試時換掉。都會等待，不要在主執行緒呼叫。 */
interface DriveKey {
    fun get(mail: String): Pass
    fun answer(data: Intent?): Pass
    fun forget(token: String)
    fun revoke(mail: String)
}

/** 只要求 drive.file：看得到、改得到的，只有本 App 自己放上去的檔案。 */
class GoogleKey(private val c: Context) : DriveKey {
    private val client get() = Identity.getAuthorizationClient(c)
    private val scopes = listOf(Scope(SCOPE))

    override fun get(mail: String): Pass {
        val r = AuthorizationRequest.builder().setRequestedScopes(scopes)
        // 手機登入好幾個 Google 帳號時，固定用同一個
        if (mail.isNotEmpty()) r.setAccount(Account(mail, "com.google"))
        return pass(wait(client.authorize(r.build())))
    }

    override fun answer(data: Intent?): Pass = pass(try { client.getAuthorizationResultFromIntent(data) } catch (e: ApiException) { throw why(e) })
    override fun forget(token: String) { runCatching { wait(client.clearToken(ClearTokenRequest.builder().setToken(token).build())) } }
    override fun revoke(mail: String) { if (mail.isNotEmpty()) runCatching { wait(client.revokeAccess(RevokeAccessRequest.builder().setAccount(Account(mail, "com.google")).setScopes(scopes).build())) } }

    private fun pass(r: AuthorizationResult): Pass {
        if (r.hasResolution()) return Pass.Ask(r.pendingIntent ?: throw CloudException("Google 沒有打開登入畫面，請再試一次", login = true))
        val token = r.accessToken
        if (token.isNullOrEmpty() || SCOPE !in r.grantedScopes) throw CloudException("沒有拿到雲端硬碟的權限。請再登入一次，並勾選雲端硬碟那一項", login = true)
        return Pass.Ok(token)
    }

    private fun <T> wait(t: Task<T>): T = try { Tasks.await(t, 30, TimeUnit.SECONDS) }
        catch (e: ExecutionException) { throw (e.cause as? ApiException)?.let(::why) ?: CloudException("Google 登入出錯（${e.cause?.javaClass?.simpleName}）", retry = true) }
        catch (_: TimeoutException) { throw CloudException("Google 沒有回應，請稍後再試", retry = true) }

    companion object {
        const val SCOPE = "https://www.googleapis.com/auth/drive.file"

        fun why(e: ApiException): CloudException {
            val m = e.message.orEmpty()
            return when {
                e.statusCode == 10 || m.contains("UNREGISTERED", true) || m.contains("developer console", true) ->
                    CloudException("Google 還不認得這個 App。請檢查 Google 設定裡的套件名稱和 SHA-1；剛設好的話，等幾分鐘再試（代碼 ${e.statusCode}）", login = true)
                e.statusCode == 16 || e.statusCode == 12501 -> CloudException("還沒有完成登入", login = true)
                e.statusCode == 7 || e.statusCode == 15 -> CloudException("連不上 Google，請檢查網路", retry = true)
                e.statusCode == 4 || e.statusCode == 5 -> CloudException("Google 要你重新登入", login = true)
                e.statusCode == 17 -> CloudException("這支手機的 Google Play 服務不能用，請先更新它", login = true)
                else -> CloudException("Google 登入出錯（代碼 ${e.statusCode}）", retry = true)
            }
        }
    }
}
