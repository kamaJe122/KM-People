package com.kamaje122.kmpeople.core

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.kamaje122.kmpeople.notify.NotificationParser

/**
 * LINE 通知入口失效時的輔助搜尋控制器。
 * 只有在 KM 人脈剛發起打開 LINE 的 12 秒內才會啟動一次：
 * 1. 若 LINE 正停在別的聊天室，先返回聊天列表一次
 * 2. 點開上方搜尋欄並填入聊天室名稱
 * 3. 若開啟 autoEnter 且搜尋結果出現完全同名聊天室（含群組人數後綴），自動點進去並立刻解除待命
 */
object LineSearch {
    const val LINE_PKG = "jp.naver.line.android"
    const val NATIVE_CHAT_TAB_URI = "line://nv/chat"
    const val CHAT_TAB_URI = "https://line.me/R/nv/chat"
    val CHAT_TAB_URIS = listOf(NATIVE_CHAT_TAB_URI, CHAT_TAB_URI)
    const val TTL_MS = 12_000L
    const val CLICK_COOLDOWN_MS = 450L
    const val RESULT_SETTLE_MS = 220L

    data class Pending(
        val query: String,
        val expiresAt: Long,
        val autoEnter: Boolean = true,
        val backedAt: Long = 0L,
        val clickedAt: Long = 0L,
        val filledAt: Long = 0L,
    )

    @Volatile private var state: Pending? = null

    fun arm(query: String, autoEnter: Boolean = true, now: Long = System.currentTimeMillis()) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        state = Pending(clean, now + TTL_MS, autoEnter = autoEnter)
    }

    fun peek(now: Long = System.currentTimeMillis()): Pending? {
        val p = state ?: return null
        if (now > p.expiresAt) {
            state = null
            return null
        }
        return p
    }

    fun markBacked(now: Long = System.currentTimeMillis()) { state = state?.copy(backedAt = now) }
    fun markClicked(now: Long = System.currentTimeMillis()) { state = state?.copy(clickedAt = now) }
    fun markFilled(now: Long = System.currentTimeMillis()) { state = state?.copy(filledAt = now) }
    fun clear() { state = null }

    fun isEnabled(c: Context): Boolean {
        val enabled = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        if (enabled.isEmpty()) return false
        val me = ComponentName(c, LineSearchService::class.java)
        val full = me.flattenToString()
        val short = me.flattenToShortString()
        return enabled.split(':').any { it.equals(full, true) || it.equals(short, true) }
    }

    fun openSettings(c: Context): Boolean = ReplyHub.start(c, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

    enum class Action { NONE, BACK_TO_LIST, CLICK_SEARCH, FILL_QUERY, CLICK_RESULT }
    data class Step(val action: Action, val node: AccessibilityNodeInfo? = null)

    private val SEARCH_WORDS = Regex("搜尋|搜索|search|検索", RegexOption.IGNORE_CASE)
    private val SEARCH_IDS = Regex("search|query|keyword|find", RegexOption.IGNORE_CASE)
    private val COMPOSER_WORDS = Regex("輸入訊息|傳送訊息|寫訊息|message|msg_input|chat_input|send_edit|^aa$", RegexOption.IGNORE_CASE)
    private val GROUP_COUNT = Regex("\\s*[(（]\\d+[)）]\\s*$")

    /** 判斷搜尋結果的一列文字是否完全符合要找的聊天室名稱（容許群組後面帶「(12)」人數）。 */
    fun matchesRoomName(candidate: String, query: String): Boolean {
        val q = NotificationParser.fold(query)
        val c = NotificationParser.fold(candidate)
        if (q.isEmpty() || c.isEmpty()) return false
        if (c == q) return true
        val stripped = c.replace(GROUP_COUNT, "").trim()
        return stripped.isNotEmpty() && stripped == q
    }

    /**
     * 在 LINE 畫面節點樹中決定下一步動作；絕不碰畫面下半部的對話訊息輸入框。
     */
    fun plan(root: AccessibilityNodeInfo, screenHeight: Int, pending: Pending? = peek(), now: Long = System.currentTimeMillis()): Step {
        val nodes = ArrayList<AccessibilityNodeInfo>(64)
        collect(root, nodes, 0)
        val rect = Rect()
        val topLimit = if (screenHeight > 0) (screenHeight * 0.42f).toInt() else Int.MAX_VALUE
        val triggerLimit = if (screenHeight > 0) (screenHeight * 0.35f).toInt() else Int.MAX_VALUE

        val searchInput = nodes.firstOrNull { n ->
            if (!isEditableInput(n) || isComposer(n)) return@firstOrNull false
            n.getBoundsInScreen(rect)
            val inTop = rect.isEmpty || rect.top <= topLimit
            inTop && (looksLikeSearch(n) || n.isFocused)
        } ?: nodes.firstOrNull { n ->
            if (!isEditableInput(n) || isComposer(n)) return@firstOrNull false
            n.getBoundsInScreen(rect)
            !rect.isEmpty && rect.top in 0..(if (screenHeight > 0) (screenHeight * 0.25f).toInt() else 400)
        }

        // 1. 已經填好搜尋字串：在搜尋框底下找完全同名的聊天室列點進去
        if (pending != null && pending.filledAt > 0L) {
            if (!pending.autoEnter || now - pending.filledAt < RESULT_SETTLE_MS) return Step(Action.NONE)
            val inputBottom = if (searchInput != null) {
                searchInput.getBoundsInScreen(rect)
                if (rect.isEmpty) 0 else rect.bottom
            } else if (screenHeight > 0) (screenHeight * 0.14f).toInt() else 0

            val match = nodes.firstOrNull { n ->
                if (n === searchInput || isEditableInput(n)) return@firstOrNull false
                val label = n.text?.toString().orEmpty().ifBlank { n.contentDescription?.toString().orEmpty() }
                if (!matchesRoomName(label, pending.query)) return@firstOrNull false
                n.getBoundsInScreen(rect)
                if (!rect.isEmpty && rect.top < inputBottom) return@firstOrNull false
                clickableTarget(n) != null
            }?.let(::clickableTarget)
            return if (match != null) Step(Action.CLICK_RESULT, match) else Step(Action.NONE)
        }

        // 2. 上方已經出現搜尋輸入框：填入名稱
        if (searchInput != null) return Step(Action.FILL_QUERY, searchInput)

        // 3. 還沒點開搜尋：找上方的搜尋列或放大鏡圖示
        val trigger = nodes.firstOrNull { n ->
            if (!looksLikeSearch(n)) return@firstOrNull false
            n.getBoundsInScreen(rect)
            if (!rect.isEmpty && rect.top > triggerLimit) return@firstOrNull false
            clickableTarget(n) != null
        }?.let(::clickableTarget)
        if (trigger != null) return Step(Action.CLICK_SEARCH, trigger)

        // 4. 若目前 LINE 停在別的聊天室（底部有訊息輸入框、上方沒有搜尋列），先退回列表一次
        if (pending != null && pending.backedAt == 0L && pending.clickedAt == 0L) {
            val inChatRoom = nodes.any { n ->
                isEditableInput(n) && (isComposer(n) || run {
                    n.getBoundsInScreen(rect)
                    !rect.isEmpty && screenHeight > 0 && rect.top > (screenHeight * 0.55f).toInt()
                })
            }
            if (inChatRoom) return Step(Action.BACK_TO_LIST)
        }

        return Step(Action.NONE)
    }

    /** 實際執行一步，回傳 true 表示整個流程完成（已解除待命）。 */
    fun execute(
        root: AccessibilityNodeInfo,
        screenHeight: Int,
        now: Long = System.currentTimeMillis(),
        goBack: () -> Boolean = { false },
    ): Boolean {
        val pending = peek(now) ?: return false
        val step = plan(root, screenHeight, pending, now)
        return when (step.action) {
            Action.BACK_TO_LIST -> {
                if (goBack()) markBacked(now)
                false
            }
            Action.CLICK_SEARCH -> {
                if (now - pending.clickedAt < CLICK_COOLDOWN_MS) return false
                val target = step.node ?: return false
                if (target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) markClicked(now)
                false
            }
            Action.FILL_QUERY -> {
                val target = step.node ?: return false
                target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, pending.query) }
                val ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                if (!ok) return false
                if (pending.autoEnter) {
                    markFilled(now)
                    false
                } else {
                    clear()
                    true
                }
            }
            Action.CLICK_RESULT -> {
                val target = step.node ?: return false
                val ok = target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                if (ok) clear()
                ok
            }
            Action.NONE -> false
        }
    }

    private fun collect(node: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>, depth: Int) {
        if (depth > 20 || out.size > 300) return
        out += node
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { collect(it, out, depth + 1) }
        }
    }

    private fun isEditableInput(n: AccessibilityNodeInfo): Boolean {
        val cls = n.className?.toString().orEmpty()
        return n.isEditable || cls.endsWith("EditText")
    }

    private fun isComposer(n: AccessibilityNodeInfo): Boolean {
        val meta = listOfNotNull(n.viewIdResourceName, n.hintText?.toString(), n.contentDescription?.toString(), n.text?.toString()).joinToString(" ")
        return COMPOSER_WORDS.containsMatchIn(meta)
    }

    private fun looksLikeSearch(n: AccessibilityNodeInfo): Boolean {
        val text = listOfNotNull(n.contentDescription?.toString(), n.hintText?.toString(), n.text?.toString()).joinToString(" ")
        if (SEARCH_WORDS.containsMatchIn(text)) return true
        val id = n.viewIdResourceName.orEmpty().substringAfterLast('/')
        return id.isNotEmpty() && SEARCH_IDS.containsMatchIn(id)
    }

    private fun clickableTarget(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var cur: AccessibilityNodeInfo? = n
        repeat(5) {
            if (cur == null) return null
            if (cur!!.isClickable) return cur
            cur = cur!!.parent
        }
        return null
    }
}

class LineSearchService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private val retry = Runnable { runStep() }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.packageName?.toString() != LineSearch.LINE_PKG) return
        if (LineSearch.peek() == null) return
        runStep()
    }

    private fun runStep() {
        val before = LineSearch.peek() ?: return
        val root = rootInActiveWindow ?: return
        val h = resources.displayMetrics.heightPixels
        val done = runCatching { LineSearch.execute(root, h) { performGlobalAction(GLOBAL_ACTION_BACK) } }.getOrDefault(false)
        if (!done && LineSearch.peek() != null) {
            val after = LineSearch.peek()
            // 剛點完搜尋、退回列表或填完名稱時，補排一次延遲重掃，避免 LINE 沒再送畫面事件
            if (after != null && (after.filledAt != before.filledAt || after.clickedAt != before.clickedAt || after.backedAt != before.backedAt)) {
                main.removeCallbacks(retry)
                main.postDelayed(retry, 350L)
            }
        }
    }

    override fun onInterrupt() { main.removeCallbacks(retry) }
    override fun onDestroy() { main.removeCallbacks(retry); super.onDestroy() }
}
