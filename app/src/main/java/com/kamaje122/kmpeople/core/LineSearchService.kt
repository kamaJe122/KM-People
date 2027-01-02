package com.kamaje122.kmpeople.core

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * LINE 通知入口失效時的輔助搜尋控制器。
 * 只有在 KM 人脈剛發起打開 LINE 的 12 秒內才會啟動一次，填完搜尋欄立即解除，平常完全不碰 LINE。
 */
object LineSearch {
    const val LINE_PKG = "jp.naver.line.android"
    const val CHAT_TAB_URI = "https://line.me/R/nv/chat"
    const val TTL_MS = 12_000L
    const val CLICK_COOLDOWN_MS = 450L

    data class Pending(val query: String, val expiresAt: Long, val clickedAt: Long = 0L)

    @Volatile private var state: Pending? = null

    fun arm(query: String, now: Long = System.currentTimeMillis()) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        state = Pending(clean, now + TTL_MS)
    }

    fun peek(now: Long = System.currentTimeMillis()): Pending? {
        val p = state ?: return null
        if (now > p.expiresAt) {
            state = null
            return null
        }
        return p
    }

    fun markClicked(now: Long = System.currentTimeMillis()) {
        state = state?.copy(clickedAt = now)
    }

    fun clear() {
        state = null
    }

    fun isEnabled(c: Context): Boolean {
        val enabled = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        if (enabled.isEmpty()) return false
        val me = ComponentName(c, LineSearchService::class.java)
        val full = me.flattenToString()
        val short = me.flattenToShortString()
        return enabled.split(':').any { it.equals(full, true) || it.equals(short, true) }
    }

    fun openSettings(c: Context): Boolean = ReplyHub.start(c, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

    enum class Action { NONE, CLICK_SEARCH, FILL_QUERY }
    data class Step(val action: Action, val node: AccessibilityNodeInfo? = null)

    private val SEARCH_WORDS = Regex("搜尋|搜索|search|検索", RegexOption.IGNORE_CASE)
    private val SEARCH_IDS = Regex("search|query|keyword|find", RegexOption.IGNORE_CASE)
    private val COMPOSER_WORDS = Regex("輸入訊息|傳送訊息|寫訊息|message|msg_input|chat_input|send_edit|^aa$", RegexOption.IGNORE_CASE)

    /**
     * 在 LINE 畫面節點樹中找下一步動作：
     * 1. 若畫面上方已經出現搜尋輸入框（EditText），就回傳 FILL_QUERY。
     * 2. 否則找畫面上方的搜尋按鈕／搜尋列，回傳 CLICK_SEARCH。
     * 絕不碰畫面下半部的對話訊息輸入框。
     */
    fun plan(root: AccessibilityNodeInfo, screenHeight: Int): Step {
        val nodes = ArrayList<AccessibilityNodeInfo>(64)
        collect(root, nodes, 0)
        val rect = Rect()
        val topLimit = if (screenHeight > 0) (screenHeight * 0.42f).toInt() else Int.MAX_VALUE
        val triggerLimit = if (screenHeight > 0) (screenHeight * 0.35f).toInt() else Int.MAX_VALUE

        // 1. 優先找上方的搜尋輸入框
        val input = nodes.firstOrNull { n ->
            if (!isEditableInput(n)) return@firstOrNull false
            if (isComposer(n)) return@firstOrNull false
            n.getBoundsInScreen(rect)
            val inTop = rect.isEmpty || rect.top <= topLimit
            inTop && (looksLikeSearch(n) || n.isFocused)
        } ?: nodes.firstOrNull { n ->
            // 某些 LINE 版本搜尋輸入框沒有 hint，只要它在最上方且可編輯、不是訊息框就認得
            if (!isEditableInput(n) || isComposer(n)) return@firstOrNull false
            n.getBoundsInScreen(rect)
            !rect.isEmpty && rect.top in 0..(if (screenHeight > 0) (screenHeight * 0.25f).toInt() else 400)
        }
        if (input != null) return Step(Action.FILL_QUERY, input)

        // 2. 還沒點開搜尋：找上方的搜尋列或放大鏡圖示
        val trigger = nodes.firstOrNull { n ->
            if (!looksLikeSearch(n)) return@firstOrNull false
            n.getBoundsInScreen(rect)
            if (!rect.isEmpty && rect.top > triggerLimit) return@firstOrNull false
            clickableTarget(n) != null
        }?.let(::clickableTarget)
        if (trigger != null) return Step(Action.CLICK_SEARCH, trigger)

        return Step(Action.NONE)
    }

    /** 實際執行一步，回傳 true 表示已經完成填入（可解除待命）。 */
    fun execute(root: AccessibilityNodeInfo, screenHeight: Int, now: Long = System.currentTimeMillis()): Boolean {
        val pending = peek(now) ?: return false
        val step = plan(root, screenHeight)
        return when (step.action) {
            Action.FILL_QUERY -> {
                val target = step.node ?: return false
                target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, pending.query) }
                val ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                if (ok) clear()
                ok
            }
            Action.CLICK_SEARCH -> {
                if (now - pending.clickedAt < CLICK_COOLDOWN_MS) return false
                val target = step.node ?: return false
                if (target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) markClicked(now)
                false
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
        repeat(4) {
            if (cur == null) return null
            if (cur!!.isClickable) return cur
            cur = cur!!.parent
        }
        return null
    }
}

class LineSearchService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.packageName?.toString() != LineSearch.LINE_PKG) return
        if (LineSearch.peek() == null) return
        val root = rootInActiveWindow ?: return
        val h = resources.displayMetrics.heightPixels
        runCatching { LineSearch.execute(root, h) }
    }

    override fun onInterrupt() = Unit
}
