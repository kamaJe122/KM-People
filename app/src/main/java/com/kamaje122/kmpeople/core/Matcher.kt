package com.kamaje122.kmpeople.core

import com.kamaje122.kmpeople.data.ChatRoom
import com.kamaje122.kmpeople.data.Person
import com.kamaje122.kmpeople.data.Platform
import java.text.Normalizer

/**
 * 判斷「平台上的這個名字」是通訊錄裡的誰。
 *
 * 配錯人的後果很嚴重（別人的訊息跑進他的聊天室），所以分兩級：
 *  - 完全相同、而且全通訊錄只有一個人符合 → 自動配對，並請使用者確認
 *  - 只是有點像 → 只當成建議，等使用者點
 */
object Matcher {
    /** [sure]：帳號完全一樣，不用再問 */
    data class Result(val auto: String? = null, val suggestions: List<String> = emptyList(), val sure: Boolean = false)

    fun match(platform: Platform, roomName: String, handle: String, people: List<Person>): Result {
        val alive = people.filter { !it.child && !it.gone }
        // 簡訊和 WhatsApp 沒存過的人，通知上只有電話號碼
        val number = Tel.only(roomName)
        if (number != null && platform in setOf(Platform.SMS, Platform.WHATSAPP)) {
            val hit = alive.filter { p -> (p.accounts(platform) + p.accounts(Platform.SMS)).any { number in Tel.all(it) } }
            return if (hit.size == 1) Result(hit[0].id, sure = true) else Result(null, hit.take(3).map { it.id })
        }

        val account = account(handle).lowercase(); val asAccount = account(roomName).lowercase()
        val byAccount = alive.filter { p ->
            (p.accounts(platform) + if (platform == Platform.THREADS) p.accounts(Platform.IG) else emptyList()).map { account(it).lowercase() }.any { mine -> mine.length >= 3 && (mine == account || mine == asAccount) }
        }
        if (byAccount.size == 1) return Result(byAccount[0].id, sure = true)

        val name = clean(roomName)
        if (name.length < 2) return Result()
        val strong = alive.filter { p -> strongNames(p).any { it == name } }
        if (strong.size == 1 && isDistinct(name)) return Result(strong[0].id)
        val scored = alive.mapNotNull { p -> score(name, p).takeIf { it > 0 }?.let { p to it } }.sortedByDescending { it.second }
        return Result(null, scored.take(3).map { it.first.id })
    }

    /** 可以拿來自動配對的名字：通訊錄名稱全名、本名、綽號，以及「Sarah 吉家豫」拆開後的完整中文姓名。 */
    private fun strongNames(p: Person): List<String> =
        (listOf(clean(p.name), clean(p.realName)) + parts(p.nick) + parts(p.name).filter { isDistinct(it) && it.all(::isHan) }).filter { it.isNotEmpty() }

    /** 夠長、不容易撞名才自動配對：中文 3 個字以上，英文 5 個字母以上。 */
    private fun isDistinct(s: String): Boolean {
        val han = s.count(::isHan)
        return han >= 3 || (han >= 1 && s.length >= 4) || s.length >= 5
    }

    private fun score(name: String, p: Person): Int {
        val all = (listOf(clean(p.name), clean(p.realName)) + parts(p.name) + parts(p.nick)).filter { it.length >= 2 }.distinct()
        return all.maxOfOrNull { a ->
            when {
                a == name -> 100
                name.length >= 2 && a.contains(name) -> 60 + name.length
                name.contains(a) && (a.count(::isHan) >= 2 || a.length >= 4) -> 50 + a.length
                // 只差名、不差姓：陳小明 / 小明
                a.length == 3 && a.all(::isHan) && name.contains(a.drop(1)) -> 40
                else -> 0
            }
        } ?: 0
    }

    private fun parts(s: String): List<String> = s.split(' ', '　', '(', ')', '（', '）', '/', '／', '、', ',', '，', '|', '｜', '-', '_').map(::clean).filter { it.length >= 2 }

    /** 這間聊天室是他的哪一個帳號；看不出來就是 null。 @param alone 他在這個平台只有這一間，帳號也只有一個的話就當成是它 */
    fun accountOf(p: Person?, r: ChatRoom, alone: Boolean): String? {
        val x = Platform.of(r.platform) ?: return null; val all = p?.accounts(x).orEmpty(); val number = Tel.only(r.name)
        return all.firstOrNull { a -> if (number != null) number in Tel.all(a) else account(a).equals(account(r.name), true) } ?: if (alone) all.singleOrNull() else null
    }

    /** 去掉表情符號、空白和標點，全形轉半形、大寫轉小寫。 */
    fun clean(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFKC).lowercase().filter { it.isLetterOrDigit() }

    /** FB 沒有取名字的帳號：profile.php?id=數字 */
    private val FB_ID = Regex("profile\\.php\\?(?:.*&)?id=(\\d+)")
    /** 從網址或 @帳號 取出帳號本身。 */
    fun account(s: String): String = FB_ID.find(s)?.groupValues?.get(1) ?: s.trim().substringBefore('?').trimEnd('/').substringAfterLast('/').removePrefix("~").removePrefix("@")

    private fun isHan(c: Char) = Character.UnicodeScript.of(c.code) == Character.UnicodeScript.HAN
}
