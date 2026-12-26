package md.serghei.tripdiary

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import androidx.compose.material3.Text as PlainText

private val sheet = Color(0xFFFBF3E2)

@Composable
private fun KnotPicture(id: String, step: Int, modifier: Modifier, small: Boolean = false) {
    val ctx = LocalContext.current
    val bmp = remember(id, step, small, Lang.code) { Knots.picture(ctx, id, step, small) }
    Box(modifier.aspectRatio(4f / 3).clip(RoundedCornerShape(if (small) 8.dp else 14.dp)).background(sheet)) {
        if (bmp != null) Image(bmp, null, Modifier.fillMaxSize())
    }
}

/** One knot in a list: its finished look, the name and why to take it. */
@Composable
private fun KnotRow(a: Article, note: String, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onOpen() }.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        KnotPicture(a.id, a.look, Modifier.width(92.dp), small = true)
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(a.title, fontWeight = FontWeight.Medium, fontSize = 16.sp)
            Text(note, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 3, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        PlainText(if (a.id in Knowledge.learned) "✅" else "›", fontSize = 18.sp, modifier = Modifier.padding(start = 6.dp))
    }
}

/** The knots to learn first, larger than the rest. */
@Composable
private fun MainKnots(onOpen: (Article) -> Unit) {
    Text("⭐ Два главных узла", fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
    Text("Выучи сначала их: длинный конец обоим не мешает.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Knots.main.forEach { (id, why) ->
            val a = Knots.of(id)
            Card(Modifier.weight(1f).fillMaxHeight().clickable { onOpen(a) }, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    KnotPicture(id, a.look, Modifier.fillMaxWidth())
                    Row {
                        Text(a.title, fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 19.sp, modifier = Modifier.weight(1f))
                        if (id in Knowledge.learned) PlainText("✅", fontSize = 16.sp)
                    }
                    Text(why, fontSize = 13.sp, lineHeight = 17.sp)
                }
            }
        }
    }
    Text("Остальные факультативно", fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
}

/** The knots: by what has to be done, by how a knot behaves, or all of them. */
@Composable
fun KnotsPage(onBack: () -> Unit, onOpen: (Article) -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize()) {
        PageHead("🪢 Узлы", "${Knowledge.count(Section.KNOTS)} из ${Knowledge.total(Section.KNOTS)}", onBack)
        Column(
            Modifier.weight(1f).verticalScroll(Knots.scroll).padding(horizontal = 12.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MainKnots(onOpen)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                KnotView.entries.forEach { v -> FilterChip(selected = Knots.view == v, onClick = { Knots.view = v }, label = { Text(v.title) }) }
            }
            when (Knots.view) {
                KnotView.DEEDS -> {
                    Text("Что вы хотите сделать?", fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
                    Choice(Purpose.entries, Knots.purpose, { "${it.emoji} ${it.title}" }) { Knots.purpose = it }
                    Purpose.entries.filter { Knots.purpose == null || Knots.purpose == it }.forEach { p ->
                        if (Knots.purpose == null) Text("${p.emoji} ${p.title}", fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(top = 8.dp))
                        Knots.deeds.filter { it.purpose == p }.forEach { d ->
                            Card(Modifier.fillMaxWidth()) {
                                Text(d.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 2.dp))
                                d.knots.forEach { (id, why) -> val a = Knots.of(id); KnotRow(a, why) { onOpen(a) } }
                            }
                        }
                    }
                }
                KnotView.KINDS -> {
                    Text("Каким должен быть узел?", fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
                    Choice(Kind.entries, Knots.kind, { "${it.emoji} ${it.title}" }) { Knots.kind = it }
                    Choice(Tail.entries, Knots.tail, { "${it.emoji} ${it.title}" }) { Knots.tail = it }
                    Text("Ходовой: свободный конец, которым вяжут. Коренной: часть верёвки, которая идёт к гамаку или грузу.", fontSize = 13.sp, color = muted)
                    Kind.entries.filter { Knots.kind == null || Knots.kind == it }.forEach { k ->
                        val parts = Tail.entries.filter { Knots.tail == null || Knots.tail == it }.map { it to Knots.sorted(k, it) }.filter { it.second.isNotEmpty() }
                        if (parts.isEmpty() && Knots.kind == null) return@forEach
                        Text("${k.emoji} ${k.title}", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(top = 10.dp))
                        Text(k.about, fontSize = 13.sp, color = muted)
                        if (parts.isEmpty()) Text("Таких узлов здесь нет.", fontSize = 15.sp)
                        parts.forEach { (t, knots) ->
                            Card(Modifier.fillMaxWidth()) {
                                Text("${t.emoji} ${t.title}", fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 2.dp))
                                knots.forEach { a -> KnotRow(a, a.use) { onOpen(a) } }
                            }
                        }
                    }
                }
                KnotView.ALL -> Card(Modifier.fillMaxWidth().padding(top = 4.dp)) { (Knots.all.filter { a -> Knots.main.none { it.first == a.id } }).forEach { a -> KnotRow(a, a.use) { onOpen(a) } } }
            }
        }
    }
}

/** Chips of which one or none is chosen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Choice(all: List<T>, now: T?, name: (T) -> String, pick: (T?) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        all.forEach { v -> FilterChip(selected = now == v, onClick = { pick(if (now == v) null else v) }, label = { Text(name(v)) }) }
    }
}

/** One knot: a big picture per step, turned with the buttons or a swipe, so that the rope can stay in the hands. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun KnotCard(state: AppState, a: Article, onBack: () -> Unit) = key(a.id) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val pager = rememberPagerState { a.steps.size }
    // Both hands are busy with the rope: the screen must not go dark
    val view = LocalView.current
    DisposableEffect(view) {
        val was = view.keepScreenOn; view.keepScreenOn = true
        onDispose { view.keepScreenOn = was }
    }
    Column(Modifier.fillMaxSize()) {
        PageHead(a.title, onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            HorizontalPager(pager, pageSpacing = 12.dp) { n -> KnotPicture(a.id, n + 1, Modifier.fillMaxWidth()) }
            val n = pager.currentPage
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { scope.launch { pager.animateScrollToPage(n - 1) } }, enabled = n > 0) { Text("← Назад") }
                Text("Шаг ${n + 1} из ${a.steps.size}", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                if (n < a.steps.lastIndex) Button(onClick = { scope.launch { pager.animateScrollToPage(n + 1) } }) { Text("Дальше →") }
                else OutlinedButton(onClick = { scope.launch { pager.animateScrollToPage(0) } }) { Text("↺ Сначала") }
            }
            // The place for three lines is kept, so that what is below does not jump from step to step
            Column(Modifier.heightIn(min = if (a.names.isEmpty()) 72.dp else 98.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                a.names.getOrNull(n)?.let { Text(it, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary) }
                Text(a.steps[n], fontSize = 17.sp, lineHeight = 23.sp)
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(a.use, fontSize = 15.sp, lineHeight = 20.sp)
                    if (a.tip.isNotBlank()) Text("💡 ${a.tip}", fontSize = 14.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.primary)
                }
            }
            val kind = Knots.kindOf(a.id); val tail = Knots.tailOf(a.id)
            val badge = Modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
            // A tap on the group opens the list of such knots
            fun show(k: Kind?, t: Tail?) { Knots.view = KnotView.KINDS; Knots.kind = k; Knots.tail = t; scope.launch { Knots.scroll.scrollTo(0) }; onBack() }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${kind.emoji} ${kind.title}", fontSize = 13.sp, modifier = badge.clickable { show(kind, null) }.padding(horizontal = 10.dp, vertical = 6.dp))
                Text("${tail.emoji} ${tail.title}", fontSize = 13.sp, modifier = badge.clickable { show(null, tail) }.padding(horizontal = 10.dp, vertical = 6.dp))
                a.traits.forEach { t -> Text("${t.emoji} ${t.title}", fontSize = 13.sp, modifier = badge.padding(horizontal = 10.dp, vertical = 6.dp)) }
            }
            Text(Knots.tailNote(a.id), fontSize = 13.sp, color = muted)
            val deeds = Knots.deedsOf(a.id)
            if (deeds.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("Пригодится, чтобы", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                deeds.forEach { d -> Text("${d.purpose.emoji} ${d.title}", fontSize = 14.sp, color = muted) }
            }
            val done = a.id in Knowledge.learned
            Button(onClick = {
                Knowledge.toggle(ctx, a.id)
                if (!done) { Sfx.play(Sfx.Kind.ADD); state.bump() }
            }, modifier = Modifier.fillMaxWidth()) {
                Text(if (done) "✅ ${a.section.doneWord} (снять отметку)" else "☐ ${a.section.doneWord} — отметить")
            }
        }
    }
}
