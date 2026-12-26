package md.serghei.tripdiary

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.osmdroid.util.GeoPoint
import java.time.LocalDate

private val palette = longArrayOf(0xFFD84315, 0xFF1565C0, 0xFF2E7D32, 0xFF8E24AA, 0xFFAD1457, 0xFF00838F, 0xFFEF6C00, 0xFF5D4037)

/** A companion's own colour: the name in the chat and the ring on the map are of the same colour. */
fun mateColor(mate: Mate): Int {
    val i = Party.mates.indexOfFirst { it.key == mate.key }
    return palette[(if (i < 0) Math.floorMod(mate.key.hashCode(), palette.size) else i) % palette.size].toInt()
}

/** A place sent as a message: "📍 47.01234, 28.86543" on a line of its own, maybe under the name of the place. */
private val placeLine = Regex("""(?:.*\n)?📍 (-?\d{1,2}\.\d{3,7}), (-?\d{1,3}\.\d{3,7})""")

fun people(n: Int): String = if (n % 10 in 2..4 && n % 100 !in 12..14) "$n человека" else "$n человек"

/** One row of the chat: a day, a line of the party's story or a message. [head] starts a run of one sender. */
private class Line(val key: String, val day: LocalDate?, val msg: Msg?, val head: Boolean)

/**
 * The party chat over the whole screen, as in any messenger: the messages scroll, the field and the send button
 * stand right above the keyboard. The header is one line: the party's name, who is in reach, and the switch that
 * says whether the party sees where I am.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(state: AppState, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val me = Party.myPid(ctx)
    val mates = Party.mates.filter { it.secret.isNotBlank() }
    var to by rememberSaveable { mutableStateOf("") }
    var text by rememberSaveable { mutableStateOf("") }
    var thing by remember { mutableStateOf<Item?>(null) }
    var count by remember { mutableStateOf(1.0) }
    var menu by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var whom by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    BackHandler { onClose() }
    if (to.isNotEmpty() && mates.none { it.pid == to }) to = ""

    fun push() {
        Near.flush()
        scope.launch { if (Publisher.settings(ctx).enabled) withContext(Dispatchers.IO) { runCatching { Publisher.publish(ctx.applicationContext) } } }
    }

    val chat = Squad.chat
    val list = rememberLazyListState()
    val today = LocalDate.now(Fmt.zone)
    val lines = remember(chat, today) {
        val out = ArrayList<Line>()
        val keys = HashSet<String>()
        var day: LocalDate? = null; var from = ""; var at = 0L
        for (m in chat) {
            val d = Fmt.day(m.time)
            // A list must not meet the same key twice: a day that comes again or two messages with one id get a tail
            fun key(k: String): String { var x = k; while (!keys.add(x)) x += "'"; return x }
            if (d != day) { out += Line(key("d" + d.toEpochDay()), d, null, false); day = d; from = "" }
            val who = if (m.system) "" else m.from + "|" + m.to
            out += Line(key(m.id), null, m, m.system || who != from || m.time - at > 10 * 60_000)
            from = who; at = m.time
        }
        out.asReversed().toList()
    }
    LaunchedEffect(chat.size) {
        Squad.read(ctx)
        // New words come into sight unless the owner is reading far above
        if (list.firstVisibleItemIndex <= 4 || chat.lastOrNull()?.from == me) list.scrollToItem(0)
    }

    fun send() {
        val t = thing
        if (t == null) {
            if (text.isBlank()) return
            Squad.send(ctx, to, text); text = ""; push()
        } else {
            val n = minOf(count, state.inBag(t))
            if (n <= 0.0001) { thing = null; return }
            val words = text; val who = to
            text = ""; thing = null
            scope.launch {
                state.handOut(t, n, "отправил через чат")
                Squad.offer(ctx, who, words, Gift(id = "", to = who, from = "p:$me", fromName = Hero.name, name = t.name, cat = t.cat,
                    emoji = t.emoji, unit = t.unit, kcalPer = t.kcalPer, weightG = t.weightG, qty = n, time = System.currentTimeMillis(), consumable = t.consumable))
                Sfx.play(Sfx.Kind.GIVE)
                push()
            }
        }
    }

    // The chat lies over the map: touches between its messages must not reach what is under it
    // A surface, not a bare column: it also gives the text its colour, in the light and in the dark
    androidx.compose.material3.Surface(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }.testTag("chat"), color = scheme.background) {
    Column(Modifier.fillMaxSize()) {
        ChatHeader(state, mates, onClose) { settings = true }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(), state = list, reverseLayout = true,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 6.dp),
        ) {
            items(lines, key = { it.key }) { l ->
                val m = l.msg
                when {
                    l.day != null -> Story(when (l.day) { today -> "Сегодня"; today.minusDays(1) -> "Вчера"; else -> Fmt.date(l.day) }, strong = true)
                    m == null -> {}
                    m.system -> Story(m.text)
                    else -> Bubble(state, m, l.head, me, onPrivate = { to = it }, onPlace = { p -> state.lookAt = p; onClose() }) { push() }
                }
            }
            // Above the oldest message: what stands in the way of talking
            item(key = "top") {
                Column(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (mates.isEmpty()) Hint("В отряде пока нет спутников с ключом. Обменяйтесь приглашениями в Ещё → Отряд.")
                    else if (chat.isEmpty()) Hint("Сообщений пока нет. Написанное уходит сразу, если спутник рядом на прямой связи; иначе при встрече или через «Страницу для друзей» (зашифровано).")
                    mates.filter { it.pid !in Party.confirmed }.forEach { m ->
                        Hint("⚠️ ${m.label} ещё не принял тебя в отряд: сообщения до него не дойдут. Окажитесь рядом с открытым приложением или отправь ему своё приглашение.", warn = true)
                    }
                }
            }
        }

        Column(Modifier.fillMaxWidth().background(scheme.surfaceContainer).navigationBarsPadding().imePadding()) {
            // What goes with the message: a thing from the bag, and whom it is for when not for all
            if (to.isNotEmpty()) Row(
                Modifier.fillMaxWidth().background(scheme.tertiaryContainer).padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val name = mates.firstOrNull { it.pid == to }?.label ?: ""
                Text("🔒 Пишешь лично: $name", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = scheme.onTertiaryContainer,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                TextButton(onClick = { to = "" }) { Text("Всем") }
            }
            thing?.let { t ->
                val have = state.inBag(t)
                val step = state.portion(t).coerceAtMost(have)
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Text("🎁 " + t.emoji + " " + Lang.tr(t.name), fontSize = 14.sp, fontWeight = FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    if (have > step + 0.0001) {
                        Round("−", small = true) { count = (count - step).coerceAtLeast(step) }
                        androidx.compose.material3.Text(Lang.tr(qtyText(count, t.unit)), fontWeight = FontWeight.Bold, fontSize = 14.sp,
                            textAlign = TextAlign.Center, modifier = Modifier.widthIn(min = 64.dp).padding(horizontal = 4.dp))
                        Round("＋", small = true) { count = (count + step).coerceAtMost(have) }
                    } else androidx.compose.material3.Text(Lang.tr(qtyText(count, t.unit)), fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    TextButton(onClick = { thing = null }) { Text("✕") }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.Bottom) {
                Box(Modifier.padding(bottom = 4.dp)) {
                    Round("＋", tag = "chat-plus", enabled = mates.isNotEmpty()) { menu = true }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("🎒 Вещь из рюкзака") }, onClick = { menu = false; picking = true })
                        DropdownMenuItem(text = { Text("📍 Где я сейчас") }, onClick = {
                            menu = false
                            val l = Recorder.lastLocation?.takeIf { System.currentTimeMillis() - it.time < 300_000 } ?: Locator.lastKnown(ctx)
                            when {
                                l == null -> state.say("Не знаю, где ты: включи геолокацию")
                                // The home zone hides the place on every channel, this one too
                                Publisher.inHome(ctx, l.latitude, l.longitude) -> state.say("🏠 Ты в домашней зоне: место отсюда не отправляется")
                                else -> { Squad.send(ctx, to, "📍 %.5f, %.5f".format(java.util.Locale.US, l.latitude, l.longitude)); push() }
                            }
                        })
                        if (mates.size > 1 || to.isNotEmpty()) DropdownMenuItem(
                            text = { Text(if (to.isEmpty()) "🔒 Написать лично" else "👥 Писать всем") },
                            onClick = { menu = false; if (to.isEmpty()) whom = true else to = "" },
                        )
                    }
                    DropdownMenu(expanded = whom, onDismissRequest = { whom = false }) {
                        mates.forEach { m ->
                            DropdownMenuItem(text = { androidx.compose.material3.Text("🔒 " + m.avatar + " " + m.label) }, onClick = { to = m.pid; whom = false })
                        }
                    }
                }
                OutlinedTextField(
                    value = text, onValueChange = { text = it.take(1000) }, enabled = mates.isNotEmpty(),
                    placeholder = { Text("Сообщение") }, maxLines = 5, shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.weight(1f).padding(horizontal = 6.dp).testTag("chat-field"),
                )
                Box(Modifier.padding(bottom = 4.dp)) {
                    Round("➤", tag = "chat-send", filled = true, enabled = mates.isNotEmpty() && (thing != null || text.isNotBlank())) { send() }
                }
            }
        }
    }
    }

    if (picking) ThingPicker(state, onPick = { thing = it; count = state.portion(it).coerceAtMost(state.inBag(it)); picking = false }) { picking = false }
    if (settings) ModalBottomSheet(onDismissRequest = { settings = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Настройки отряда", fontWeight = FontWeight.Bold, fontSize = 20.sp)
            SquadSettings()
            Text("Кто в отряде", fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
            Near.status.let {}
            Party.mates.forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Face(m.avatar, Color(mateColor(m)), 36)
                    Column(Modifier.weight(1f)) {
                        androidx.compose.material3.Text(m.label, fontWeight = FontWeight.Medium, color = nameColor(m))
                        val bits = listOfNotNull(
                            if (Near.inReach(m)) "📡 рядом, на прямой связи" else null,
                            if (m.secret.isNotBlank() && m.pid !in Party.confirmed) "⚠️ ещё не принял тебя" else null,
                            locBadge(m.pid).ifBlank { null },
                        )
                        if (bits.isNotEmpty()) androidx.compose.material3.Text(bits.joinToString(" · ") { Lang.tr(it) }, fontSize = 12.sp, color = scheme.onSurfaceVariant)
                    }
                }
            }
            Text("Позвать ещё кого-то или убрать спутника можно в Ещё → Отряд.", fontSize = 12.sp, color = scheme.onSurfaceVariant)
        }
    }
}

/** The name of a companion in their own colour, readable in the light and in the dark. */
@Composable
private fun nameColor(m: Mate): Color = Color(mateColor(m)).let { if (Night.dark) lerp(it, Color.White, 0.5f) else it }

@Composable
private fun ChatHeader(state: AppState, mates: List<Mate>, onClose: () -> Unit, onSettings: () -> Unit) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    // Who is in direct reach changes together with the status of the offline link
    Near.status.let {}
    val near = Party.mates.count { Near.inReach(it) }
    Row(
        Modifier.fillMaxWidth().background(scheme.surfaceContainer).statusBarsPadding().height(56.dp).padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Text("←", fontSize = 24.sp, modifier = Modifier.clip(CircleShape).clickable { onClose() }.padding(horizontal = 14.dp, vertical = 8.dp).testTag("chat-back"))
        Face("👥", scheme.primary, 36)
        Column(Modifier.weight(1f).padding(start = 8.dp)) {
            if (Party.title.isBlank()) Text("Чат отряда", fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1)
            else androidx.compose.material3.Text(Party.title, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val all = people(Party.mates.size + 1)
            Text(if (near > 0) "$all · 📡 $near рядом" else "$all · рядом никого", fontSize = 12.sp, lineHeight = 14.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = scheme.onSurfaceVariant)
        }
        // Does the party see where I am: one touch switches it, the colour tells the answer at a glance
        val at = Recorder.lastLocation ?: Locator.lastKnown(ctx)
        val home = at != null && Publisher.inHome(ctx, at.latitude, at.longitude)
        val (label, back, ink) = when {
            !Squad.shareLoc -> Triple("🫣 Скрыт", Color(0xFF757575), Color.White)
            home -> Triple("🏠 Дома", Color(0xFFFFB300), Color.Black)
            else -> Triple("📍 Видят", Color(0xFF2E7D32), Color.White)
        }
        Text(
            label, color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(back).clickable {
                val on = !Squad.shareLoc
                Squad.setShareLoc(ctx, on); Near.flush()
                state.say(when {
                    !on -> "🫣 Отряд больше не видит, где ты. Чат и передача вещей работают как раньше"
                    home -> "🏠 Место включено, но ты в домашней зоне: отряд увидит тебя, когда выйдешь из неё"
                    else -> "📍 Отряд видит, где ты"
                })
            }.padding(horizontal = 12.dp, vertical = 8.dp).testTag("chat-place"),
        )
        androidx.compose.material3.Text("⚙", fontSize = 22.sp, modifier = Modifier.clip(CircleShape).clickable { onSettings() }.padding(horizontal = 10.dp, vertical = 8.dp).testTag("chat-settings"))
    }
}

/** An avatar in a ring of its owner's colour. */
@Composable
private fun Face(emoji: String, ring: Color, size: Int) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface).border(2.dp, ring, CircleShape),
        contentAlignment = Alignment.Center,
    ) { androidx.compose.material3.Text(emoji, fontSize = (size * 0.5f).sp) }
}

@Composable
private fun Round(sign: String, small: Boolean = false, filled: Boolean = false, enabled: Boolean = true, tag: String = "", onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier.size(if (small) 36.dp else 48.dp).clip(CircleShape)
            .background(if (!enabled) scheme.surfaceVariant else if (filled) scheme.primary else scheme.secondaryContainer)
            .clickable(enabled = enabled) { onClick() }.testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.material3.Text(sign, fontSize = if (small) 18.sp else 22.sp, fontWeight = FontWeight.Bold,
            color = if (!enabled) scheme.onSurfaceVariant.copy(alpha = 0.5f) else if (filled) scheme.onPrimary else scheme.onSecondaryContainer)
    }
}

/** A day or a line of the party's story, in the middle between the messages. */
@Composable
private fun Story(text: String, strong: Boolean = false) {
    Box(Modifier.fillMaxWidth().padding(vertical = 5.dp), contentAlignment = Alignment.Center) {
        Text(
            text, fontSize = 12.sp, lineHeight = 15.sp, textAlign = TextAlign.Center, fontWeight = if (strong) FontWeight.Bold else null,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(horizontal = 10.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun Hint(text: String, warn: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text, fontSize = 13.sp, lineHeight = 17.sp, color = if (warn) scheme.onErrorContainer else scheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (warn) scheme.errorContainer else scheme.surfaceContainerHigh).padding(10.dp),
    )
}

@Composable
private fun Bubble(state: AppState, m: Msg, head: Boolean, me: String, onPrivate: (String) -> Unit, onPlace: (GeoPoint) -> Unit, push: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val own = m.from == me
    val mate = if (own) null else Party.mates.firstOrNull { it.pid == m.from }
    val wide = (LocalConfiguration.current.screenWidthDp * 0.78f).dp
    Row(Modifier.fillMaxWidth().padding(top = if (head) 6.dp else 2.dp), horizontalArrangement = if (own) Arrangement.End else Arrangement.Start) {
        if (!own) {
            // The face stands once, at the first message of a run; a touch starts a private word to its owner
            if (head) Box(Modifier.padding(end = 6.dp).clip(CircleShape).clickable(enabled = mate != null) { mate?.let { onPrivate(it.pid) } }) {
                Face(mate?.avatar ?: "👤", mate?.let { Color(mateColor(it)) } ?: scheme.outline, 32)
            } else Spacer(Modifier.width(38.dp))
        }
        Column(
            Modifier.widthIn(min = 72.dp, max = wide).clip(RoundedCornerShape(14.dp))
                .background(if (own) scheme.primaryContainer else scheme.surfaceContainerHigh).padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            if (!own && head) androidx.compose.material3.Text(
                (if (mate != null && Squad.locOf[mate.pid] == "off") "🫣 " else "") + (mate?.label ?: m.fromName.ifBlank { Lang.tr("Спутник") }),
                fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = mate?.let { nameColor(it) } ?: scheme.onSurfaceVariant,
            )
            if (m.to.isNotEmpty()) Text(
                if (m.to == me) "🔒 лично тебе" else "🔒 лично: " + (Party.mates.firstOrNull { it.pid == m.to }?.label ?: "спутнику"),
                fontSize = 11.sp, lineHeight = 13.sp, color = scheme.onSurfaceVariant,
            )
            val ink = if (own) scheme.onPrimaryContainer else scheme.onSurface
            if (m.text.isNotEmpty()) androidx.compose.material3.Text(m.text, fontSize = 15.sp, lineHeight = 20.sp, color = ink)
            placeLine.matchEntire(m.text.trim())?.let { r ->
                val lat = r.groupValues[1].toDoubleOrNull(); val lon = r.groupValues[2].toDoubleOrNull()
                if (lat != null && lon != null) TextButton(onClick = { onPlace(GeoPoint(lat, lon)) }) { Text("🗺 Показать на карте") }
            }
            m.gift?.let { gj ->
                val g = Gift.from(gj)
                androidx.compose.material3.Text("🎁 " + g.emoji + " " + Lang.tr(g.name) + " ×" + Money.fmt(g.qty) + " " + Lang.tr(g.unit),
                    fontSize = 15.sp, fontWeight = FontWeight.Bold, color = ink)
                if (own) {
                    val st = Squad.offers[m.id]
                    when {
                        st == null -> {}
                        st == "" -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("ждёт, пока заберут", fontSize = 12.sp, color = ink)
                            TextButton(onClick = {
                                Squad.cancel(ctx, m.id)?.let { back -> scope.launch { state.receive(back.copy(fromName = "отмена передачи")); push() } }
                            }) { Text("Отменить") }
                        }
                        st == "x" -> Text("отменено, вещь вернулась к тебе", fontSize = 12.sp, color = ink)
                        else -> Text("забрал: " + (Party.mates.firstOrNull { it.pid == st }?.label ?: "спутник"), fontSize = 12.sp, color = ink)
                    }
                } else when {
                    Squad.ended[m.id] == "me" -> Text("✅ у тебя в рюкзаке", fontSize = 12.sp, color = ink)
                    Squad.ended[m.id] == "x" -> Text("отправитель отменил", fontSize = 12.sp, color = ink)
                    Squad.ended[m.id] != null -> Text("уже забрал другой", fontSize = 12.sp, color = ink)
                    m.id in Squad.claims -> Text("⏳ жду подтверждения отправителя", fontSize = 12.sp, color = ink)
                    else -> Button(onClick = { Squad.claim(ctx, m.id); push() }) { Text("🤲 Забрать") }
                }
            }
            // The time, and for my own words whether they have arrived: ✓✓ everybody has them, ✓ some, ⏳ nobody yet
            val mark = if (!own) "" else when (Squad.delivery(m)) { 2 -> "  ✓✓"; 1 -> "  ✓"; 0 -> "  ⏳"; else -> "" }
            androidx.compose.material3.Text(Fmt.time(m.time) + mark, fontSize = 10.sp, lineHeight = 12.sp, color = ink.copy(alpha = 0.65f),
                modifier = Modifier.align(Alignment.End))
        }
    }
}

/** What of the bag can go with a message: everything that lies loose in it now. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThingPicker(state: AppState, onPick: (Item) -> Unit, onClose: () -> Unit) {
    val things = state.looseStacks().filter { state.inBag(it) > 0.0001 }.sortedWith(compareBy({ it.cat.ordinal }, { it.name.lowercase() }))
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text("Какую вещь отправить", fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Text("Вещь уйдёт из твоего рюкзака и будет ждать в чате, пока её заберут. До тех пор передачу можно отменить.", fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
            if (things.isEmpty()) Text("В рюкзаке сейчас нечего отправить.", fontSize = 14.sp)
            things.forEach { i ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onPick(i) }.padding(vertical = 10.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Text(i.emoji, fontSize = 22.sp, modifier = Modifier.width(36.dp))
                    androidx.compose.material3.Text(Lang.tr(i.name), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    androidx.compose.material3.Text(Lang.tr(qtyText(state.inBag(i), i.unit)), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
