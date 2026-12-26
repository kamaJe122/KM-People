package com.kamaje122.kmpeople

import com.kamaje122.kmpeople.core.Matcher
import com.kamaje122.kmpeople.data.Platform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MatcherTest {
    private val people = listOf(
        person("陳小明", nick = "阿明"), person("Mia 林美雅"), person("王大華", nick = "華哥、大華"), person("李雅婷", "a"), person("李雅婷", "b"),
        person("Kevin", ig = "https://www.instagram.com/kevin.example/"), person("張志豪（健身房）"), person("小美", nick = "美美"), person("陳小明生日", child = true),
    )
    private fun m(name: String, p: Platform = Platform.LINE) = Matcher.match(p, name, name, people)

    @Test fun `全名一樣才自動配對`() {
        assertEquals("p-陳小明", m("陳小明").auto); assertEquals("p-陳小明", m("🌟陳小明 ").auto)
        assertEquals("p-Mia 林美雅", m("林美雅").auto); assertEquals("p-Mia 林美雅", m("mia林美雅").auto); assertEquals("p-張志豪（健身房）", m("張志豪").auto)
        assertEquals("p-Kevin", m("KEVIN").auto)
    }

    @Test fun `同名同姓不自動配，兩個都列出來`() = m("李雅婷").let { assertNull(it.auto); assertEquals(setOf("a", "b"), it.suggestions.toSet()) }

    @Test fun `短名字和相似名字只當建議`() {
        listOf("小美" to "p-小美", "阿明" to "p-陳小明", "大華" to "p-王大華", "小明" to "p-陳小明", "陳小明 Ming" to "p-陳小明", "Mia" to "p-Mia 林美雅").forEach { (n, id) -> val r = m(n); assertNull(n, r.auto); assertTrue("$n → ${r.suggestions}", id in r.suggestions) }
    }

    @Test fun `帳號一樣就是他`() {
        assertEquals("p-Kevin", m("kevin.example", Platform.IG).auto); assertEquals("p-Kevin", m("@Kevin.Example", Platform.THREADS).auto)
        assertNull(m("kevin.example", Platform.DC).auto)
    }

    @Test fun `完全不認識`() = m("🎉").let { assertNull(it.auto); assertTrue(it.suggestions.isEmpty()) }
}
