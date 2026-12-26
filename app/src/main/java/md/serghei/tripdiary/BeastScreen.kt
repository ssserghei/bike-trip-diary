package md.serghei.tripdiary

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.material3.Text as PlainText

private val sky = Brush.verticalGradient(listOf(Color(0xFFBFE0F2), Color(0xFFE4F3D2), Color(0xFFA7CB7D)))
private val paper = Color(0xFFE9E1CF)
private val shade = Color(0xFF8D8673)
private val danger = Color(0xFFB3261E)

/** The drawing of an animal, or its dark shape while it has not been met. */
@Composable
fun BeastPicture(id: String, size: Dp, dark: Boolean = false) {
    val ctx = LocalContext.current
    val pic = remember(id) { Beasts.picture(ctx, id) } ?: return
    Image(pic, null, Modifier.size(size), colorFilter = if (dark) ColorFilter.tint(shade) else null)
}

/** A photo that fills its place, loaded off the main thread. */
@Composable
private fun PhotoFill(path: String, side: Int, modifier: Modifier = Modifier) {
    var bmp by remember(path) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(path) { bmp = withContext(Dispatchers.IO) { Photos.loadScaled(path, side)?.asImageBitmap() } }
    bmp?.let { Image(it, null, modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: Box(modifier.fillMaxSize().background(paper))
}

/** What stands for a meeting: its photo, or the drawing of the animal when there is none. */
@Composable
private fun MeetingPicture(e: Entry, drawing: Dp, side: Int, modifier: Modifier = Modifier) {
    val photo = e.photos.firstOrNull()
    Box(modifier.background(sky), contentAlignment = Alignment.Center) {
        if (photo != null) PhotoFill(photo, side) else BeastPicture(Beasts.pictureOf(e), drawing)
    }
}

/** A cell of the book. */
@Composable
private fun BeastTile(b: Beast, met: List<Entry>?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(13.dp)
    Column(
        modifier.height(102.dp).clip(shape).background(if (met != null) MaterialTheme.colorScheme.surfaceContainerLowest else paper)
            .border(if (met != null) 2.5.dp else 1.dp, if (met != null) Color(b.rarity.color) else Color(0xFFBDB196), shape).clickable { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            if (met == null) BeastPicture(b.id, 46.dp, dark = true)
            else {
                MeetingPicture(met.firstOrNull { it.photos.isNotEmpty() } ?: met[0], 50.dp, 260, Modifier.fillMaxSize())
                if (met.size > 1) PlainText("×${met.size}", color = Color.White, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).clip(CircleShape).background(Color(0xAA000000)).padding(horizontal = 6.dp, vertical = 1.dp))
            }
        }
        Text(if (met == null) "???" else b.name, fontSize = 12.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (met != null) FontWeight.Bold else FontWeight.Medium,
            color = if (met != null) MaterialTheme.colorScheme.onSurface else Color(0xFF6F6753), modifier = Modifier.padding(horizontal = 3.dp, vertical = 5.dp))
    }
}

/** Rows of four: the page scrolls as a whole, so no lazy grid here. */
@Composable
private fun <T> Rows(list: List<T>, n: Int, gap: Dp = 7.dp, cell: @Composable (T, Modifier) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        list.chunked(n).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                row.forEach { cell(it, Modifier.weight(1f)) }
                repeat(n - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Progress(part: Float, color: Color = MaterialTheme.colorScheme.primary, back: Color = MaterialTheme.colorScheme.outlineVariant) {
    Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(back)) {
        Box(Modifier.fillMaxWidth(part.coerceIn(0f, 1f)).height(8.dp).clip(CircleShape).background(color))
    }
}

@Composable
private fun RarityMark(r: Rarity) = Text(r.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
    modifier = Modifier.clip(CircleShape).background(Color(r.color)).padding(horizontal = 10.dp, vertical = 3.dp))

@Composable
fun PageHead(title: String, right: String = "", onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        PlainText("←", fontSize = 24.sp, modifier = Modifier.clip(CircleShape).clickable { onBack() }.padding(horizontal = 12.dp, vertical = 6.dp))
        Text(title, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 4.dp))
        if (right.isNotEmpty()) Text(right, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 6.dp))
    }
}

/** The big card of the bestiary at the top of the knowledge base. */
@Composable
fun BestiaryCard(state: AppState, onOpen: () -> Unit) {
    val met = remember(state.version) { Beasts.met(state.entries) }
    val last = met.values.flatten().maxByOrNull { it.time }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFF2E5139)).clickable { onOpen() }.padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("🐾 Бестиарий", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("${met.size} из ${Beasts.all.size} ›", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
        Progress(met.size / Beasts.all.size.toFloat(), Color(0xFFF2C14E), Color(0x33FFFFFF))
        // The latest acquaintances, and those still to be found to fill the row
        val show = met.keys.take(3) + Beasts.all.filter { it !in met && it.rarity != Rarity.COMMON }
        Rows(show.take(4), 4) { b, m -> BeastTile(b, met[b], m, onOpen) }
        if (last == null) Text("Встретил зверя: сними его кнопкой «Фото» на карте и нажми «🐾 Это зверь».", color = Color.White, fontSize = 13.sp, lineHeight = 18.sp)
        else PlainText(Lang.tr("Последняя встреча:") + " " + (last.title.ifBlank { Lang.tr(last.sub).lowercase() }) + ", " + Fmt.dateTime(last.time),
            color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private enum class Show(val title: String) { ALL("Все"), MET("Встретил"), WANTED("Ищу"), DANGER("⚠️ Опасные") }

/** The book of animals: those met with the owner's photos, the rest as dark shapes. */
@Composable
fun BestiaryBook(state: AppState, onBack: () -> Unit, onOpen: (Beast) -> Unit) {
    val ctx = LocalContext.current
    val met = remember(state.version) { Beasts.met(state.entries) }
    val others = remember(state.version) { Beasts.meetings(state.entries).filter { Beasts.of(it) == null }.sortedByDescending { it.time } }
    var show by remember { mutableStateOf(Show.ALL) }
    var look by remember { mutableStateOf<Entry?>(null) }
    Column(Modifier.fillMaxSize()) {
        PageHead("🐾 Бестиарий", "${met.size} из ${Beasts.all.size}", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 16.dp)) {
            Progress(met.size / Beasts.all.size.toFloat())
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Show.entries.forEach { s -> FilterChip(selected = show == s, onClick = { show = s }, label = { Text(s.title) }) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Rarity.entries.forEach { r ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(Color(r.color)))
                        Text("${r.title} +${r.xp}", fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(start = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Habitat.entries.forEach { h ->
                val list = Beasts.all.filter { b ->
                    b.habitat == h && when (show) { Show.ALL -> true; Show.MET -> b in met; Show.WANTED -> b !in met; Show.DANGER -> b.dangerous }
                }
                if (list.isEmpty()) return@forEach
                val here = Beasts.all.filter { it.habitat == h }
                Row(Modifier.padding(top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${h.emoji} ${h.title}", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text("${here.count { it in met }} из ${here.size}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
                    HorizontalDivider(Modifier.weight(1f))
                }
                // The met ones come first: the owner's own photos are what the book is opened for.
                // A dangerous animal is no riddle: under «Опасные» its name is given at once
                Rows(list.sortedBy { it !in met }, 4) { b, m ->
                    if (show == Show.DANGER && b !in met) DangerTile(b, m) { onOpen(b) } else BeastTile(b, met[b], m) { onOpen(b) }
                }
            }
            if (others.isNotEmpty() && show != Show.WANTED && show != Show.DANGER) {
                Text("✏️ Не из книги", fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
                Rows(others, 2, 9.dp) { e, m -> MeetingCard(e, m) { look = e } }
            }
            if (show == Show.MET && met.isEmpty() && others.isEmpty()) Text("Пока никого. Первая кошка ждёт у ближайшего магазина.", modifier = Modifier.padding(vertical = 20.dp))
            Button(onClick = { Beasts.ask(Entry(type = EntryType.BEAST)) }, modifier = Modifier.fillMaxWidth().padding(top = 14.dp)) { Text("🐾 Встретил зверя") }
            Text("🏅 Цели", fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
            val own = state.entries
            Beasts.goals.forEach { g ->
                val now = remember(state.version) { minOf(g.now(own), g.goal) }
                GoalLine(g, now)
            }
        }
    }
    look?.let { e -> MeetingView(state, ctx, state.entries.firstOrNull { it.id == e.id } ?: e) { look = null } }
}

@Composable
private fun DangerTile(b: Beast, modifier: Modifier, onClick: () -> Unit) = Column(
    modifier.height(102.dp).clip(RoundedCornerShape(13.dp)).background(Color(0xFFFBE9E7)).border(1.5.dp, danger, RoundedCornerShape(13.dp)).clickable { onClick() },
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { BeastPicture(b.id, 50.dp) }
    Text(b.name, fontSize = 12.sp, lineHeight = 13.sp, maxLines = 2, textAlign = TextAlign.Center, fontWeight = FontWeight.Bold, color = Color(0xFF410E0B),
        modifier = Modifier.padding(horizontal = 2.dp, vertical = 4.dp))
}

@Composable
private fun GoalLine(g: Beasts.Goal, now: Int) {
    val done = now >= g.goal
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp))
            .background(if (done) Color(0x40FFB300) else MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlainText(g.emoji, fontSize = 26.sp, modifier = Modifier.width(42.dp))
        Column(Modifier.weight(1f)) {
            Row {
                Text(g.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                Text(if (done) "✓" else "$now из ${g.goal}", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            Text(g.how, fontSize = 12.sp, lineHeight = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
            Progress(now / g.goal.toFloat())
        }
    }
}

@Composable
private fun MeetingCard(e: Entry, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerLowest).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape).clickable { onClick() }) {
        MeetingPicture(e, 74.dp, 500, Modifier.fillMaxWidth().height(100.dp))
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            if (e.title.isBlank()) Text("Без имени", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else PlainText(e.title, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            PlainText(e.note.ifBlank { " " }, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            PlainText((if (e.hasLocation) "📍 " else "🕒 ") + Fmt.dateTime(e.time), fontSize = 12.sp, lineHeight = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** One meeting: the photo in full, and the way to its place on the map. */
@Composable
private fun MeetingView(state: AppState, ctx: Context, e: Entry, onClose: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color(0xFF15160F)).systemBarsPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    if (e.title.isNotBlank()) PlainText(e.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(e.sub.ifBlank { Beasts.OTHER }, color = Color.White, fontSize = if (e.title.isBlank()) 20.sp else 14.sp)
                    PlainText(Fmt.dateTime(e.time), color = Color(0xFFCFC8B7), fontSize = 13.sp)
                }
                PlainText("✕", color = Color.White, fontSize = 20.sp, modifier = Modifier.clip(CircleShape).clickable { onClose() }.padding(12.dp))
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val photo = e.photos.firstOrNull()
                if (photo == null) BeastPicture(Beasts.pictureOf(e), 220.dp)
                else {
                    var bmp by remember(photo) { mutableStateOf<ImageBitmap?>(null) }
                    LaunchedEffect(photo) { bmp = withContext(Dispatchers.IO) { Photos.loadScaled(photo, 1600)?.asImageBitmap() } }
                    bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                }
            }
            if (e.note.isNotBlank()) PlainText(e.note, color = Color.White, fontSize = 15.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val light = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                if (e.hasLocation) OutlinedButton(onClick = {
                    onClose(); Knowledge.open = false
                    state.lookAt = org.osmdroid.util.GeoPoint(e.lat!!, e.lon!!)
                }, colors = light, modifier = Modifier.weight(1f)) { Text("🗺 На карте") }
                OutlinedButton(onClick = { onClose(); state.editing = e }, colors = light, modifier = Modifier.weight(1f)) { Text("✏️ Изменить") }
            }
        }
    }
}

private fun dial112(ctx: Context, state: AppState) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:112"))) }.onFailure { state.message = "На телефоне нет приложения для этого" }
}

/** Tells the party about a dangerous animal, with the place when the phone knows it. */
private fun warnParty(ctx: Context, state: AppState, b: Beast) {
    val loc = Recorder.lastLocation?.takeIf { System.currentTimeMillis() - it.time < 300_000 } ?: Locator.lastKnown(ctx)
    Squad.send(ctx, "", "⚠️ " + Lang.tr(b.name) + "! " + Lang.tr("Осторожно, видел здесь") +
        (loc?.let { "\n📍 %.5f, %.5f".format(java.util.Locale.US, it.latitude, it.longitude) } ?: ""))
    Near.flush()
    state.message = "⚠️ Предупредил отряд"
}

/** What to do on meeting a dangerous animal, with the calls that may be needed. Works without a network. */
@Composable
private fun AdviceBlock(state: AppState, b: Beast) {
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFFFBE9E7)).padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text("Что делать", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color(0xFF8C1D18))
            b.advice.forEachIndexed { i, s ->
                Row(Modifier.padding(vertical = 5.dp)) {
                    Box(Modifier.size(24.dp).clip(CircleShape).background(danger), contentAlignment = Alignment.Center) {
                        PlainText("${i + 1}", color = Color.White, fontSize = 13.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(s, fontSize = 15.sp, lineHeight = 20.sp, color = Color(0xFF2B1412), modifier = Modifier.padding(start = 10.dp, top = 2.dp))
                }
            }
        }
        if (b.more.isNotEmpty()) Text(b.more, fontSize = 13.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { dial112(ctx, state) }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = danger, contentColor = Color.White)) { Text("📞 112") }
            if (Party.mates.isNotEmpty()) Button(onClick = { warnParty(ctx, state, b) }, modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC2570C), contentColor = Color.White)) { Text("⚠️ Отряду") }
        }
    }
}

/** The card of one animal: all the meetings, or hints where to look for it. */
@Composable
fun BeastCard(state: AppState, b: Beast, onBack: () -> Unit, onArticle: (Article) -> Unit) {
    val ctx = LocalContext.current
    val met = remember(state.version, b) { Beasts.met(state.entries)[b].orEmpty() }
    var look by remember { mutableStateOf<Entry?>(null) }
    // A dangerous animal is named at once: its advice is of no use under «???»
    val known = met.isNotEmpty() || b.dangerous
    Column(Modifier.fillMaxSize()) {
        PageHead(if (known) b.name else "???", when {
            met.isNotEmpty() -> "встреч: ${met.size}"
            b.dangerous -> "⚠️ опасный"
            else -> "ещё не встречал"
        }, onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val best = met.firstOrNull { it.photos.isNotEmpty() }
            if (best != null) Box(Modifier.fillMaxWidth().height(210.dp).clip(RoundedCornerShape(18.dp)).clickable { look = best }) {
                PhotoFill(best.photos[0], 900)
                if (best.title.isNotBlank()) PlainText(best.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xAA000000)))).padding(start = 14.dp, end = 14.dp, top = 24.dp, bottom = 10.dp))
            } else Box(
                Modifier.fillMaxWidth().height(if (b.dangerous) 150.dp else 220.dp).clip(RoundedCornerShape(18.dp))
                    .background(if (b.dangerous) Brush.verticalGradient(listOf(Color(0xFF4A2320), Color(0xFF8C2F26))) else if (known) sky else Brush.verticalGradient(listOf(Color(0xFFD9D0BA), Color(0xFFEFE7D4)))),
                contentAlignment = Alignment.Center,
            ) { BeastPicture(b.id, if (b.dangerous) 120.dp else 160.dp, dark = !known) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RarityMark(b.rarity)
                Text(if (met.isEmpty()) "${b.habitat.emoji} ${b.habitat.title} · +${b.rarity.xp} XP" else "${b.habitat.emoji} ${b.habitat.title}",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (b.dangerous) {
                Text("Фото не нужно: опыт за встречу тот же.", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                AdviceBlock(state, b)
                b.article?.let { id -> Knowledge.all.firstOrNull { it.id == id } }?.let { a ->
                    Card(Modifier.fillMaxWidth().clickable { onArticle(a) }) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            PlainText(a.emoji, fontSize = 24.sp)
                            Text(a.title, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f).padding(start = 10.dp))
                            PlainText("›", fontSize = 20.sp)
                        }
                    }
                }
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(if (known) "Где искать" else "Подсказка", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    b.hints.forEach { Text(it, fontSize = 15.sp, lineHeight = 20.sp) }
                }
            }
            if (b.id == "cat") Beasts.goals.first { it.id == "cats10" }.let { g -> GoalLine(g, minOf(g.now(state.entries), g.goal)) }
            if (met.isNotEmpty()) Rows(met, 2, 9.dp) { e, m -> MeetingCard(e, m) { look = e } }
            Button(onClick = { Beasts.ask(Entry(type = EntryType.BEAST), b) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (b.dangerous) "🐾 Я уже далеко: отметить" else if (met.isEmpty()) "🐾 Я его встретил" else "🐾 Ещё одна встреча")
            }
        }
    }
    look?.let { e -> MeetingView(state, ctx, state.entries.firstOrNull { it.id == e.id } ?: e) { look = null } }
}

@Composable
private fun PickCell(id: String, name: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) = Column(
    modifier.clip(RoundedCornerShape(14.dp)).clickable { onClick() }.padding(vertical = 3.dp), horizontalAlignment = Alignment.CenterHorizontally,
) {
    Box(
        Modifier.size(58.dp).clip(CircleShape).background(if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
            .border(if (on) 3.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape),
        contentAlignment = Alignment.Center,
    ) { if (id.isEmpty()) PlainText("▦", fontSize = 26.sp) else BeastPicture(id, 40.dp) }
    // A long single word must not break in the middle
    Text(name, fontSize = if (name.length > 9 && ' ' !in name) 10.sp else 12.sp, lineHeight = 14.sp, maxLines = 2, textAlign = TextAlign.Center, fontWeight = if (on) FontWeight.Bold else null)
}

/**
 * «Кто это?»: turns a photo of the diary into a meeting, or writes down a meeting without a photo.
 * For a dangerous animal the advice comes before the button.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BeastSheet(state: AppState) {
    val first = Beasts.asking ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var e by remember(first) { mutableStateOf(first) }
    var pick by remember(first) { mutableStateOf(Beasts.askingFor ?: Beasts.of(first)) }
    var other by remember(first) { mutableStateOf(false) }
    var name by remember(first) { mutableStateOf(first.title) }
    var find by remember(first) { mutableStateOf("") }
    var all by remember(first) { mutableStateOf(false) }
    var busy by remember(first) { mutableStateOf(false) }
    var oldPhoto by remember(first) { mutableStateOf(false) }
    // A new meeting happens here and now; a photo of the diary has its own place
    LaunchedEffect(first) {
        if (first.id != 0L || first.hasLocation) return@LaunchedEffect
        val loc = Recorder.lastLocation?.takeIf { System.currentTimeMillis() - it.time < 120_000 } ?: Locator.current(ctx)
        if (loc != null && !e.hasLocation && !oldPhoto) e = e.copy(lat = loc.latitude, lon = loc.longitude)
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val ph = Photos.import(ctx, uri)
            if (ph == null) { state.message = "Не удалось открыть фото"; return@launch }
            // An old photo knows its own time and place. Without a place it must not get the present one
            val old = ph.timeMs != null && System.currentTimeMillis() - ph.timeMs > 600_000
            oldPhoto = old
            e = e.copy(photos = listOf(ph.path), time = ph.timeMs ?: e.time,
                lat = ph.lat ?: if (old) null else e.lat, lon = ph.lon ?: if (old) null else e.lon)
        }
    }
    val close = { Beasts.asking = null; Beasts.askingFor = null }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 14.dp).padding(bottom = 14.dp)) {
            // The list scrolls, the button below it stays in sight
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (e.photos.isNotEmpty()) Box(Modifier.size(104.dp, 78.dp).clip(RoundedCornerShape(14.dp))) { PhotoFill(e.photos[0], 400) }
                    Column(Modifier.weight(1f)) {
                        Text("Кто это?", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text((if (e.hasLocation) "📍 место есть" else "📍 без места") + " · " + Fmt.dateTime(e.time), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (Beasts.askingFor == null) {
                    OutlinedTextField(value = find, onValueChange = { find = it }, label = { Text("🔍 Найти по имени") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    val q = find.trim().lowercase()
                    val list = when {
                        q.isNotEmpty() -> Beasts.all.filter { q in it.name.lowercase() || q in Lang.tr(it.name).lowercase() }
                        all -> Beasts.all
                        // What was picked from the whole list stays in sight when the list is folded
                        else -> (listOfNotNull(pick?.takeIf { it !in Beasts.usual }) + Beasts.usual).take(8)
                    }
                    val more = q.isEmpty() && !all
                    val ids = list.map { it.id } + "other" + if (more) listOf("") else emptyList()
                    Rows(ids, 5, 4.dp) { id, m ->
                        val b = list.firstOrNull { it.id == id }
                        when (id) {
                            "" -> PickCell("", "Все ${Beasts.all.size}", false, m) { all = true }
                            "other" -> PickCell(id, "Другой", other, m) { pick = null; other = true }
                            else -> PickCell(id, b?.name.orEmpty(), pick == b, m) { pick = b; other = false }
                        }
                    }
                } else pick?.let { b ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BeastPicture(b.id, 64.dp)
                        Text(b.name, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 12.dp))
                    }
                }
                pick?.takeIf { it.dangerous }?.let { AdviceBlock(state, it) }
                if (e.photos.isEmpty() && pick?.dangerous != true) OutlinedButton(onClick = { gallery.launch("image/*") }) { Text("🖼 Взять фото из галереи") }
                OutlinedTextField(value = name, onValueChange = { name = it.take(60) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (other) "Кто это был" else "Имя, можно не писать") })
            }
            val ready = !busy && (pick != null || other && name.isNotBlank())
            Button(onClick = {
                busy = true
                scope.launch {
                    val b = pick
                    val fresh = b != null && b !in Beasts.met(state.entries.filter { it.id != e.id })
                    val done = e.copy(type = EntryType.BEAST, sub = b?.name ?: Beasts.OTHER, title = name.trim())
                    val id = state.save(done)
                    close()
                    android.util.Log.i("BEASTCHK", "saved id=$id fresh=$fresh asking=${Beasts.asking}")
                    if (fresh) { Beasts.won = done.copy(id = id); Sfx.play(Sfx.Kind.JOIN) }
                    else {
                        val n = if (b == null) 0 else Beasts.met(state.entries)[b]?.size ?: 1
                        state.message = "🐾 " + Lang.tr(b?.name ?: Beasts.OTHER) + (if (n > 1) ", " + Lang.tr("встреча") + " №$n" else "") + " · +${Beasts.AGAIN} XP"
                        Sfx.play(Sfx.Kind.ADD)
                    }
                }
            }, enabled = ready, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(50.dp)) {
                Text(if (pick?.dangerous == true) "🐾 Я уже далеко: отметить" else "🐾 В бестиарий", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** A new animal in the book: the card in full screen. Only for the first meeting, so that it does not become a bore. */
@Composable
fun BeastWon(state: AppState) {
    android.util.Log.i("BEASTCHK", "won=${Beasts.won}")
    val e = Beasts.won ?: return
    val b = Beasts.of(e) ?: return
    val ctx = LocalContext.current
    val close = { android.util.Log.i("BEASTCHK", "closed", Exception()); Beasts.won = null }
    BackHandler { close() }
    val met = remember(state.version) { Beasts.met(state.entries) }
    // The goal this animal brings closer
    val goal = remember(state.version) {
        val before = state.entries.filter { it.id != e.id }
        Beasts.goals.filter { g -> g.id != "book" && g.id != "beast1" }.map { g -> Triple(g, g.now(before), g.now(state.entries)) }.firstOrNull { (g, a, z) -> z > a && a < g.goal }
    }
    Box(
        Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF3E7050), Color(0xFF14261B)))).clickable(enabled = false) {},
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2, size.height * 0.38f); val r = size.height
            for (i in 0 until 14) {
                val a = i * 2 * Math.PI / 14
                val p = Path().apply {
                    moveTo(c.x, c.y)
                    lineTo(c.x + (r * Math.cos(a - 0.05)).toFloat(), c.y + (r * Math.sin(a - 0.05)).toFloat())
                    lineTo(c.x + (r * Math.cos(a + 0.05)).toFloat(), c.y + (r * Math.sin(a + 0.05)).toFloat())
                    close()
                }
                drawPath(p, Color(0x22F2C14E))
            }
        }
        Column(
            Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Text("НОВЫЙ ЗВЕРЬ", color = Color(0xFFF2C14E), fontSize = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Column(
                Modifier.padding(top = 16.dp).width(270.dp).shadow(12.dp, RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp)).background(Color.White)
                    .border(5.dp, Color(b.rarity.color), RoundedCornerShape(24.dp)),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MeetingPicture(e, 170.dp, 800, Modifier.fillMaxWidth().height(224.dp))
                Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(b.name, color = Color(0xFF1D1B16), fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    if (e.title.isNotBlank()) PlainText("«${e.title}»", color = Color(0xFF4B473E), fontSize = 14.sp, textAlign = TextAlign.Center)
                    RarityMark(b.rarity)
                }
            }
            PlainText("+${b.rarity.xp} XP", color = Color(0xFFF2C14E), fontSize = 32.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp))
            Text("В книге уже ${met.size} из ${Beasts.all.size}", color = Color.White, fontSize = 16.sp)
            goal?.let { (g, _, now) ->
                Column(Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0x1FFFFFFF)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row {
                        Text("${g.emoji} ${g.title}", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text("${minOf(now, g.goal)} из ${g.goal}", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    Progress(now / g.goal.toFloat(), Color(0xFFF2C14E), Color(0x33FFFFFF))
                }
            }
            Row(Modifier.padding(top = 18.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // Only a word: the place of the meeting is not told
                if (Party.mates.isNotEmpty()) Button(onClick = {
                    Squad.send(ctx, "", "🐾 " + Lang.tr("Встретил:") + " " + Lang.tr(b.name).lowercase() + (if (e.title.isNotBlank()) ", «${e.title}»" else ""))
                    Near.flush(); close(); state.message = "Рассказал отряду"
                }, modifier = Modifier.weight(1f).height(50.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0x33FFFFFF), contentColor = Color.White)) { Text("Отряду 💬") }
                Button(onClick = close, modifier = Modifier.weight(1f).height(50.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF2C14E), contentColor = Color(0xFF1D1B16))) { Text("Дальше", fontWeight = FontWeight.Bold) }
            }
        }
    }
}
