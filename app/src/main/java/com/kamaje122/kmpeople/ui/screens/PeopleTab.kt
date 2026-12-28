package com.kamaje122.kmpeople.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kamaje122.kmpeople.core.Matcher
import com.kamaje122.kmpeople.core.Phone
import com.kamaje122.kmpeople.core.SyncState
import com.kamaje122.kmpeople.data.Person
import com.kamaje122.kmpeople.data.Platform
import com.kamaje122.kmpeople.ui.ChatThread
import com.kamaje122.kmpeople.ui.HomeState
import com.kamaje122.kmpeople.ui.MainViewModel
import com.kamaje122.kmpeople.ui.common.Avatar
import com.kamaje122.kmpeople.ui.common.KmButton
import com.kamaje122.kmpeople.ui.common.PlatformTag
import com.kamaje122.kmpeople.ui.common.Tone
import com.kamaje122.kmpeople.ui.common.When
import com.kamaje122.kmpeople.ui.theme.LocalKm

/** 找人：名字、本名、綽號、電話、工作、認識關係都找得到。 */
fun Person.matches(q: String): Boolean {
    val k = q.trim().lowercase(); if (k.isEmpty()) return true
    val digits = k.filter(Char::isDigit)
    return listOf(name, realName, nick, job, tags, email).any { it.lowercase().contains(k) } ||
        (Matcher.clean(k).isNotEmpty() && Matcher.clean(name).contains(Matcher.clean(k))) || (digits.length >= 3 && accounts(Platform.SMS).any { it.filter(Char::isDigit).contains(digits) }) ||
        (k.length >= 3 && k.all { it.code < 128 } && Platform.entries.any { x -> own(x).any { Matcher.account(it).lowercase().contains(k) } })
}

/** 通訊錄名稱的第一個字當分區標題；英文不分大小寫。 */
private fun section(p: Person) = com.kamaje122.kmpeople.core.Avatars.initial(p.name)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PeopleTab(vm: MainViewModel, home: HomeState, go: (String) -> Unit) {
    val s = LocalKm.current
    val sync by vm.syncState.collectAsStateWithLifecycle()
    var q by rememberSaveable { mutableStateOf("") }
    var tag by rememberSaveable { mutableStateOf("") }
    val tags = remember(home.contacts) { home.contacts.flatMap { it.tagList }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key to it.value } }
    val list = remember(home.contacts, q, tag) { home.contacts.filter { (tag.isEmpty() || tag in it.tagList) && it.matches(q) } }
    val birthdays = remember(home.contacts) { home.contacts.mapNotNull { p -> When.birthday(p.birthday)?.takeIf { it.first <= 30 }?.let { p to it } }.sortedBy { it.second.first } }
    val groups = remember(list) { list.groupBy(::section) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Column {
                    Text("通訊錄" + if (home.contacts.isEmpty()) "" else "　${home.contacts.size} 人", fontWeight = FontWeight.Bold)
                    if (s.notionDb.isNotEmpty()) Text(when (val x = sync) { is SyncState.Running -> "正在讀取 Notion… ${if (x.count > 0) "${x.count} 筆" else ""}"; is SyncState.Failed -> "⚠️ ${x.message}"; else -> "Notion「${s.notionDbName}」・${When.ago(s.lastSync)}更新" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            actions = { if (s.notionDb.isNotEmpty()) { if (sync is SyncState.Running) CircularProgressIndicator(Modifier.padding(12.dp).width(24.dp).heightIn(max = 24.dp), strokeWidth = 3.dp) else IconButton({ vm.syncNow() }) { Icon(Icons.Filled.Refresh, "重新讀取 Notion") } } },
        )
        if (home.contacts.isEmpty()) {
            if (sync is SyncState.Running) Empty("📇", "正在讀取 Notion 通訊錄…", "")
            else Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Empty("📇", "通訊錄還是空的", "連接 Notion 之後，每個人的電話、生日、關係都會自動出現。")
                KmButton("連接 Notion", { go("setup/1") }, icon = "🔗", tone = Tone.FILLED)
            }
            return
        }
        SearchField(q, "找名字、綽號、電話、關係", Modifier.padding(horizontal = 16.dp)) { q = it }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(12.dp, 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            tags.take(20).forEach { (t, n) -> FilterChip(tag == t, { tag = if (tag == t) "" else t }, { Text("$t $n") }) }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 88.dp)) {
            if (q.isEmpty() && tag.isEmpty() && birthdays.isNotEmpty()) item("birthday") {
                Heading("🎂 30 天內生日")
                LazyRow(Modifier.padding(bottom = 8.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(birthdays, { it.first.id }) { (p, b) ->
                        Surface({ go("chat/${p.id}") }, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.tertiaryContainer) {
                            Column(Modifier.width(96.dp).padding(8.dp, 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Avatar(p.name, p.id, home.thread(p.id)?.rooms.orEmpty().map { it.id }, 44.dp, emoji = p.icon)
                                Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                                Text(if (b.first == 0) "今天！" else "${b.first} 天後", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
            if (list.isEmpty()) item { Empty("🔍", "找不到", "") }
            groups.forEach { (k, ps) ->
                stickyHeader("h$k") { Heading("$k　${ps.size}") }
                items(ps, { it.id }) { p -> PersonRow(p, home.thread(p.id), { go("chat/${p.id}") }) }
            }
        }
    }
}

@Composable
fun PersonRow(p: Person, t: ChatThread?, onClick: () -> Unit, showCall: Boolean = true) {
    val ctx = LocalContext.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 64.dp).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Avatar(p.name, p.id, t?.rooms.orEmpty().map { it.id }, 46.dp, emoji = p.icon, stamp = t?.lastAt ?: 0)
        Column(Modifier.weight(1f)) {
            Text(p.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = (listOf(p.nick, p.job).filter { it.isNotEmpty() } + p.tagList.take(2)).joinToString("・")
            if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { t?.platforms?.take(3)?.forEach { PlatformTag(it) } }
        if (showCall && p.phone.isNotEmpty()) IconButton({ Phone.dial(ctx, p.phone) }) { Icon(Icons.Filled.Call, "打電話給 ${p.name}", tint = MaterialTheme.colorScheme.primary) }
    }
}
