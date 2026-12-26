package md.serghei.tripdiary

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.asImageBitmap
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
import androidx.compose.material3.OutlinedButton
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
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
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
    // The message being answered, the photo about to go and whether its place goes with it
    var reply by remember { mutableStateOf<Msg?>(null) }
    var photo by remember { mutableStateOf<Photos.Imported?>(null) }
    var placed by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<String?>(null) }
    val voice = remember { VoiceNote(ctx.applicationContext) }
    var rec by remember { mutableStateOf(Rec.NONE) }
    BackHandler { if (rec != Rec.NONE) { voice.drop(); rec = Rec.NONE } else onClose() }
    if (to.isNotEmpty() && mates.none { it.pid == to }) to = ""
    // The answer to a private word is private as well: said to all, it would show them what it answers
    if (reply?.let { it.to.isNotEmpty() && to.isEmpty() } == true) reply = null
    fun answer(m: Msg) { if (m.to.isNotEmpty()) to = if (m.from == me) m.to else m.from; reply = m }
    fun quote(): org.json.JSONObject? = reply?.let { r ->
        org.json.JSONObject().put("id", r.id).put("n", if (r.from == me) Hero.name else mates.firstOrNull { it.pid == r.from }?.label ?: r.fromName).put("t", r.brief.take(80))
    }

    // With the chat in sight the mailbox is looked into more often
    androidx.compose.runtime.DisposableEffect(Unit) { Box.watching = true; Box.poke(ctx); onDispose { Box.watching = false } }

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
            Squad.send(ctx, to, text, quote()); text = ""; reply = null; push()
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

    // ---------- photos ----------
    fun shotPlace() = (Recorder.lastLocation ?: Locator.lastKnown(ctx))?.takeIf { System.currentTimeMillis() - it.time < 300_000 }
    fun take(uri: android.net.Uri, own: Boolean) {
        scope.launch {
            val into = java.io.File(ctx.cacheDir, "chatpic").apply { mkdirs() }
            val p = Photos.import(ctx, uri, 1280, 72, into)
            if (p == null) { state.say("Не удалось прочитать фото"); return@launch }
            // A shot made just now is where the phone is; the place of an old picture is only what it says itself
            val here = if (own && p.lat == null) shotPlace() else null
            val lat = p.lat ?: here?.latitude; val lon = p.lon ?: here?.longitude
            val ok = lat != null && lon != null && !Publisher.inHome(ctx, lat, lon)
            thing = null
            photo = Photos.Imported(p.path, p.timeMs, lat.takeIf { ok }, lon.takeIf { ok })
            placed = ok && Squad.shareLoc
        }
    }
    var shot by rememberSaveable { mutableStateOf<String?>(null) }
    val camera = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.TakePicture()) { ok ->
        val uri = shot?.let { android.net.Uri.parse(it) } ?: return@rememberLauncherForActivityResult
        shot = null
        if (ok) take(uri, true) else Photos.deleteGalleryUri(ctx, uri)
    }
    val gallery = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) take(uri, false)
    }
    fun sendFile(f: java.io.File, words: String, card: () -> org.json.JSONObject) {
        val who = to; val re = quote()
        reply = null
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { Squad.sendMedia(ctx.applicationContext, who, words, f, card(), re) }.isSuccess }
            if (ok) push() else state.say("Не получилось отправить: проверь, есть ли место в телефоне")
        }
    }
    fun sendPhoto() {
        val p = photo ?: return
        val words = text; val where = placed
        text = ""; photo = null
        sendFile(java.io.File(p.path), words) {
            Media.stamp(p.path).put("k", Media.PHOTO).also { if (where && p.lat != null && p.lon != null) it.put("lat", p.lat).put("lon", p.lon) }
        }
    }

    // ---------- voice ----------
    val mic = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
        state.say(if (ok) "🎤 Теперь держи кнопку и говори" else "Без разрешения на микрофон голосовое не записать")
    }
    fun startVoice(): Boolean {
        if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            mic.launch(android.Manifest.permission.RECORD_AUDIO); return false
        }
        VoicePlayer.stop()
        if (!voice.start()) { state.say("Микрофон занят другим приложением"); return false }
        rec = Rec.HELD
        return true
    }
    fun dropVoice() { voice.drop(); rec = Rec.NONE }
    fun sendVoice() {
        val f = voice.stop()
        rec = Rec.NONE
        if (f == null) { state.say("Слишком коротко. Держи 🎤, пока говоришь"); return }
        val sec = voice.seconds; val wave = voice.wave()
        val g = java.io.File(ctx.cacheDir, "voice-${System.currentTimeMillis()}.tmp")
        f.renameTo(g); voice.drop()
        sendFile(g, "") { org.json.JSONObject().put("k", Media.VOICE).put("s", sec).put("wv", wave) }
    }
    LaunchedEffect(rec) {
        while (rec == Rec.HELD || rec == Rec.FREE) {
            voice.tick()
            if (voice.seconds >= VoiceNote.LIMIT) { voice.stop(); rec = Rec.READY }
            kotlinx.coroutines.delay(100)
        }
    }
    // The phone gives the microphone to the open app only: gone from the screen, the recording ends and waits to be sent
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) {
        if (rec == Rec.HELD || rec == Rec.FREE) rec = if (voice.stop() != null) Rec.READY else Rec.NONE
    }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { voice.drop(); VoicePlayer.stop() } }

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
                    else -> Bubble(state, m, l.head, me, onPrivate = { to = it }, onPlace = { p -> state.lookAt = p; onClose() },
                        onReply = { answer(m) }, onPhoto = { viewing = it },
                        onQuote = { id -> lines.indexOfFirst { it.msg?.id == id }.let { i -> if (i >= 0) scope.launch { list.animateScrollToItem(i) } } }) { push() }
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
            reply?.let { r ->
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Quote(if (r.from == me) Lang.tr("Ты") else mates.firstOrNull { it.pid == r.from }?.label ?: r.fromName, r.brief, scheme.onSurface, Modifier.weight(1f))
                    TextButton(onClick = { reply = null }) { Text("✕") }
                }
            }
            photo?.let { p ->
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.clip(RoundedCornerShape(10.dp))) { Thumb(p.path, 64) { viewing = p.path } }
                    Column(Modifier.weight(1f)) {
                        Text("📷 Фото", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        if (p.lat != null) androidx.compose.material3.FilterChip(selected = placed, onClick = { placed = !placed },
                            label = { Text(if (placed) "📍 с местом на карте" else "📍 без места") }, modifier = Modifier.testTag("chat-photo-place"))
                        else Text("места у снимка нет", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { java.io.File(p.path).delete(); photo = null }) { Text("✕") }
                }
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
              // The recording lies over the field instead of taking its place: the keyboard stays, and the button does not run away from the finger
              Box(Modifier.weight(1f)) {
               Row(verticalAlignment = Alignment.Bottom) {
                Box(Modifier.padding(bottom = 4.dp)) {
                    Round("＋", tag = "chat-plus", enabled = mates.isNotEmpty()) { menu = true }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("📷 Снять фото") }, onClick = {
                            menu = false
                            val uri = Photos.newGalleryUri(ctx)
                            if (uri == null) state.say("Не удалось создать файл для фото")
                            else {
                                shot = uri.toString()
                                runCatching { camera.launch(uri) }.onFailure { shot = null; Photos.deleteGalleryUri(ctx, uri); state.say("В телефоне нет приложения камеры") }
                            }
                        })
                        DropdownMenuItem(text = { Text("🖼 Фото из галереи") }, onClick = { menu = false; gallery.launch("image/*") })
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
               }
               if (rec != Rec.NONE) Row(
                   Modifier.matchParentSize().background(scheme.surfaceContainer).pointerInput(Unit) { detectTapGestures { } }.testTag("chat-rec"),
                   verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
               ) {
                   if (rec == Rec.HELD) Box(Modifier.padding(start = 12.dp).size(12.dp).clip(CircleShape).background(Color(0xFFD32F2F)))
                   else Round("🗑", tag = "chat-rec-drop") { dropVoice() }
                   androidx.compose.material3.Text(Media.clock(voice.seconds), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                   Wave(voice.bars.takeLast(18), 1f, if (rec == Rec.READY) scheme.outline else Color(0xFFD32F2F))
                   Text(when (rec) { Rec.HELD -> "‹ влево: отмена\n↑ вверх: без пальца"; Rec.READY -> "готово, можно отправлять"; else -> "идёт запись" },
                       fontSize = 12.sp, lineHeight = 15.sp, color = scheme.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.weight(1f).padding(end = 6.dp))
               }
              }
                Box(Modifier.padding(bottom = 4.dp)) {
                    when {
                        rec == Rec.FREE || rec == Rec.READY -> Round("➤", tag = "chat-send", filled = true) { sendVoice() }
                        rec == Rec.HELD || (thing == null && photo == null && text.isBlank() && mates.isNotEmpty()) ->
                            MicButton(rec == Rec.HELD, start = { startVoice() }, cancel = { dropVoice() }, free = { if (rec == Rec.HELD) rec = Rec.FREE }, send = { if (rec == Rec.HELD) sendVoice() })
                        else -> Round("➤", tag = "chat-send", filled = true, enabled = mates.isNotEmpty() && (thing != null || photo != null || text.isNotBlank())) {
                            if (photo != null) sendPhoto() else send()
                        }
                    }
                }
            }
        }
    }
    }

    if (picking) ThingPicker(state, onPick = { photo = null; thing = it; count = state.portion(it).coerceAtMost(state.inBag(it)); picking = false }) { picking = false }
    viewing?.let { PhotoViewer(it) { viewing = null } }
    if (settings) ModalBottomSheet(onDismissRequest = { settings = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Настройки отряда", fontWeight = FontWeight.Bold, fontSize = 20.sp)
            SquadSettings()
            if (Box.there(ctx)) { PartyPeople(state); if (!Box.active) OutlinedButton(onClick = { state.inviteOpen = true }) { Text("🔗 Пригласить по ссылке") } }
            val others = Party.mates.filter { !Box.has(it.pid) }
            if (others.isNotEmpty()) Text(if (Box.active) "Ещё не в почтовом ящике" else "Кто в отряде", fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
            Near.status.let {}
            others.forEach { m ->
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
            LinkState()
            Text("Позвать ещё кого-то или убрать спутника можно в Ещё → Отряд.", fontSize = 12.sp, color = scheme.onSurfaceVariant)
        }
    }
}

/** The direct link as it is now, a new search by hand, and its journal to send when phones do not meet. */
@Composable
private fun LinkState() {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    Text("📡 Связь рядом", fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
    val trouble = Near.trouble(ctx)
    Text(if (trouble != null) "⚠️ $trouble" else "Статус: ${Near.status}", fontSize = 13.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { Near.restart(ctx) }) { Text("🔄 Искать заново") }
        TextButton(onClick = { open = !open }) { Text("Журнал связи") }
    }
    if (open) {
        val lines = Near.log
        androidx.compose.material3.Text(lines.takeLast(12).joinToString("\n"), fontSize = 11.sp, lineHeight = 15.sp, color = scheme.onSurfaceVariant)
        if (lines.isNotEmpty()) TextButton(onClick = {
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, lines.joinToString("\n"))
            ctx.startActivity(android.content.Intent.createChooser(send, null))
        }) { Text("Отправить журнал") }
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
            val trouble = Near.trouble(ctx)
            Text(if (near > 0) "$all · 📡 $near рядом" else if (trouble != null) "⚠️ $trouble" else "$all · рядом никого", fontSize = 12.sp, lineHeight = 14.sp, maxLines = 1,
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

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun Bubble(state: AppState, m: Msg, head: Boolean, me: String, onPrivate: (String) -> Unit, onPlace: (GeoPoint) -> Unit,
                   onReply: () -> Unit, onPhoto: (String) -> Unit, onQuote: (String) -> Unit, push: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val own = m.from == me
    val mate = if (own) null else Party.mates.firstOrNull { it.pid == m.from }
    val wide = (LocalConfiguration.current.screenWidthDp * 0.78f).dp
    var menu by remember { mutableStateOf(false) }
    val heart = { Squad.like(ctx, m.id, "❤️"); push() }
    // Pulled to the right, a message lets go of an answer to it
    var pull by remember { mutableStateOf(0f) }
    val reach = with(androidx.compose.ui.platform.LocalDensity.current) { 56.dp.toPx() }
    Row(
        Modifier.fillMaxWidth().padding(top = if (head) 6.dp else 2.dp)
            .draggable(rememberDraggableState { pull = (pull + it).coerceIn(0f, reach * 1.3f) }, Orientation.Horizontal,
                onDragStopped = { if (pull >= reach) onReply(); pull = 0f })
            .offset { androidx.compose.ui.unit.IntOffset(pull.toInt(), 0) },
        horizontalArrangement = if (own) Arrangement.End else Arrangement.Start,
    ) {
        if (!own) {
            // The face stands once, at the first message of a run; a touch starts a private word to its owner
            if (head) Box(Modifier.padding(end = 6.dp).clip(CircleShape).clickable(enabled = mate != null) { mate?.let { onPrivate(it.pid) } }) {
                Face(mate?.avatar ?: "👤", mate?.let { Color(mateColor(it)) } ?: scheme.outline, 32)
            } else Spacer(Modifier.width(38.dp))
        }
        Column(
            Modifier.widthIn(min = 72.dp, max = wide).clip(RoundedCornerShape(14.dp))
                .background(if (own) scheme.primaryContainer else scheme.surfaceContainerHigh)
                .combinedClickable(interactionSource = null, indication = null, onLongClick = { menu = true }, onDoubleClick = heart) { }
                .padding(horizontal = 10.dp, vertical = 6.dp),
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
            MessageMenu(m, own, menu, onReply, push) { menu = false }
            m.re?.let { q ->
                val src = Squad.chat.firstOrNull { it.id == q.optString("id") }
                Quote(if (src?.from == me) Lang.tr("Ты") else q.optString("n").take(40), q.optString("t").take(80), ink,
                    Modifier.padding(vertical = 2.dp).clickable(enabled = src != null) { onQuote(q.optString("id")) })
            }
            m.media?.let { card ->
                if (card.optString("k") == Media.VOICE) VoiceBody(m, card, ink)
                else PhotoBody(m, card, wide - 20.dp, onPhoto, onPlace, onLong = { menu = true }, onTwice = heart)
                val note = fileNote(ctx, m, card, own)
                if (note.isNotEmpty()) Text(note, fontSize = 11.sp, lineHeight = 14.sp, color = ink.copy(alpha = 0.75f))
            }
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
            // The time, and for my own words whether they have arrived: ✓✓ everybody has them, ✓ some, or it waits in the mailbox, ⏳ not sent yet
            val mark = if (!own) "" else when (Squad.delivery(m)) { 2 -> "  ✓✓"; 1 -> "  ✓"; 0 -> if (Box.isPosted(m.id) && (m.media == null || Box.isFiled(m.id))) "  ✓" else "  ⏳"; else -> "" }
            val signs = Squad.likes[m.id]
            if (!signs.isNullOrEmpty()) Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                signs.values.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.forEach { (sign, n) ->
                    val mine = signs[me] == sign
                    androidx.compose.material3.Text("$sign $n", fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        color = if (mine) scheme.onPrimary else ink,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(if (mine) scheme.primary else scheme.onSurface.copy(alpha = 0.08f))
                            .clickable { menu = true }.padding(horizontal = 8.dp, vertical = 3.dp).testTag("chat-like"))
                }
            }
            androidx.compose.material3.Text(Fmt.time(m.time) + mark, fontSize = 10.sp, lineHeight = 12.sp, color = ink.copy(alpha = 0.65f),
                modifier = Modifier.align(Alignment.End))
        }
    }
}

/** What a held microphone button is doing: nothing, held by a finger, recording by itself, finished and waiting. */
private enum class Rec { NONE, HELD, FREE, READY }

/**
 * Hold and speak, let go and it is sent. Left drops it, up lets the finger go while it records. A short tap
 * records by itself too: in gloves a long hold is not for everybody.
 */
@Composable
private fun MicButton(on: Boolean, start: () -> Boolean, cancel: () -> Unit, free: () -> Unit, send: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val begin by androidx.compose.runtime.rememberUpdatedState(start)
    val drop by androidx.compose.runtime.rememberUpdatedState(cancel)
    val loose by androidx.compose.runtime.rememberUpdatedState(free)
    val done by androidx.compose.runtime.rememberUpdatedState(send)
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(if (on) Color(0xFFD32F2F) else scheme.primary)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    if (!begin()) return@awaitEachGesture
                    while (true) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: continue
                        val d = c.position - down.position
                        c.consume()
                        when {
                            !c.pressed -> { if (c.uptimeMillis - down.uptimeMillis < 350) loose() else done(); break }
                            d.x < -90.dp.toPx() -> { drop(); break }
                            d.y < -70.dp.toPx() -> { loose(); break }
                        }
                    }
                }
            }.testTag("chat-mic"),
        contentAlignment = Alignment.Center,
    ) { androidx.compose.material3.Text("🎤", fontSize = 21.sp) }
}

/** Whose words are being answered, with a bar at the side. */
@Composable
private fun Quote(name: String, words: String, ink: Color, modifier: Modifier = Modifier) {
    val bar = MaterialTheme.colorScheme.primary
    Column(
        modifier.clip(RoundedCornerShape(6.dp)).background(ink.copy(alpha = 0.06f))
            .drawBehind { drawRect(bar, size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height)) }
            .padding(start = 9.dp, end = 8.dp, top = 3.dp, bottom = 3.dp),
    ) {
        androidx.compose.material3.Text(name, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        androidx.compose.material3.Text(quoteWords(words), fontSize = 13.sp, lineHeight = 16.sp, color = ink.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** «📷 Фото» and «🎤 Голосовое» at the start are the app's words and are translated; what people wrote is not. */
private fun quoteWords(s: String): String {
    if (!s.startsWith("📷") && !s.startsWith("🎤")) return s
    val i = s.indexOf(" · ")
    return if (i < 0) Lang.tr(s) else Lang.tr(s.substring(0, i)) + s.substring(i)
}

/** The bars of a voice message; the part already heard is bright. */
@Composable
private fun Wave(bars: List<Int>, heard: Float, color: Color) {
    Row(Modifier.height(28.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        bars.forEachIndexed { i, h ->
            Box(Modifier.width(3.dp).height((4 + h * 2.6f).dp).clip(CircleShape).background(color.copy(alpha = if (i < heard * bars.size) 1f else 0.35f)))
        }
    }
}

@Composable
private fun VoiceBody(m: Msg, card: org.json.JSONObject, ink: Color) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val here = m.id in Media.ready
    val on = VoicePlayer.id == m.id
    val bars = remember(m.id) { card.optString("wv").take(28).map { (it - '0').coerceIn(0, 9) }.ifEmpty { List(28) { 2 } } }
    Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(if (here) scheme.primary else scheme.outline)
                .clickable(enabled = here) { VoicePlayer.toggle(ctx, m.id) }.testTag("chat-play"),
            contentAlignment = Alignment.Center,
        ) {
            // Drawn, not typed: as a character the triangle comes out as a coloured emoji
            androidx.compose.foundation.Canvas(Modifier.size(18.dp)) {
                if (on) {
                    drawRect(scheme.onPrimary, size = androidx.compose.ui.geometry.Size(size.width * 0.32f, size.height))
                    drawRect(scheme.onPrimary, topLeft = androidx.compose.ui.geometry.Offset(size.width * 0.62f, 0f), size = androidx.compose.ui.geometry.Size(size.width * 0.32f, size.height))
                } else drawPath(androidx.compose.ui.graphics.Path().apply {
                    moveTo(size.width * 0.15f, 0f); lineTo(size.width, size.height / 2); lineTo(size.width * 0.15f, size.height); close()
                }, scheme.onPrimary)
            }
        }
        Wave(bars, if (on) VoicePlayer.at else if (here) 1f else 0f, scheme.primary)
        val sec = card.optInt("s").coerceIn(0, 3600)
        androidx.compose.material3.Text(Media.clock(if (on) (sec * VoicePlayer.at).toInt() else sec), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = ink)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PhotoBody(m: Msg, card: org.json.JSONObject, wide: androidx.compose.ui.unit.Dp, onOpen: (String) -> Unit, onPlace: (GeoPoint) -> Unit,
                      onLong: () -> Unit, onTwice: () -> Unit) {
    val ctx = LocalContext.current
    val here = m.id in Media.ready
    val path = Media.file(ctx, m.id).path
    var pic by remember(m.id) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    LaunchedEffect(m.id, here) {
        pic = withContext(Dispatchers.IO) { (if (here) Photos.loadScaled(path, 900) else Media.preview(card))?.asImageBitmap() }
    }
    val ratio = (card.optInt("w", 4).coerceAtLeast(1).toFloat() / card.optInt("h", 3).coerceAtLeast(1)).coerceIn(0.5f, 2.2f)
    Box(
        Modifier.padding(vertical = 2.dp).width(minOf(wide, 320.dp * ratio)).aspectRatio(ratio).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .combinedClickable(onLongClick = onLong, onDoubleClick = onTwice) { if (here) onOpen(path) }.testTag("chat-photo"),
    ) {
        pic?.let { androidx.compose.foundation.Image(it, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop) }
        val lat = card.optDouble("lat"); val lon = card.optDouble("lon")
        // NaN, when there is no place, is inside no range
        if (lat in -85.0..85.0 && lon in -180.0..180.0) Text("📍 на карте", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xB3000000))
                .clickable { onPlace(GeoPoint(lat, lon)) }.padding(horizontal = 10.dp, vertical = 6.dp))
    }
}

/** Where the file of a message is now, when it is not where it should be. Empty when all is well. */
private fun fileNote(ctx: android.content.Context, m: Msg, card: org.json.JSONObject, own: Boolean): String {
    val size = Media.size(card.optInt("b"))
    val old = System.currentTimeMillis() - m.time > 7L * 24 * 3600 * 1000
    if (!own) {
        if (m.id in Media.ready) return ""
        val p = Media.progress[m.id]
        return when {
            p != null -> "⬇ $size · ${(p * 100).toInt()} %"
            old -> "файл так и не дошёл"
            else -> "⬇ $size · жду связи"
        }
    }
    if (Squad.delivery(m) != 0 || old) return ""
    return when {
        Box.isFiled(m.id) -> "📮 лежит в почтовом ящике"
        Box.active && Media.far(ctx) -> "📮 если рядом никого, уйдёт через почтовый ящик"
        m.id in Squad.onPage -> "🌐 лежит на странице, скачают, когда будет интернет"
        Media.canFar(ctx) -> "🌐 если рядом никого, уйдёт через интернет"
        else -> "передам, когда окажемся рядом"
    }
}

private val signs = listOf("❤️", "👍", "😂", "😮", "😢", "🔥")

/** Long press on a message: a sign under it, an answer, a copy, away with it. */
@Composable
private fun MessageMenu(m: Msg, own: Boolean, open: Boolean, onReply: () -> Unit, push: () -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    val me = Party.myPid(ctx)
    val now = Squad.likes[m.id] ?: emptyMap()
    DropdownMenu(expanded = open, onDismissRequest = onClose) {
        Row(Modifier.padding(horizontal = 6.dp)) {
            signs.forEach { s ->
                androidx.compose.material3.Text(s, fontSize = 25.sp, modifier = Modifier.clip(CircleShape)
                    .background(if (now[me] == s) scheme.secondaryContainer else Color.Transparent)
                    .clickable { Squad.like(ctx, m.id, s); push(); onClose() }.padding(horizontal = 7.dp, vertical = 7.dp))
            }
        }
        // Who put what
        now.entries.groupBy { it.value }.forEach { (s, who) ->
            androidx.compose.material3.Text(s + " " + who.joinToString { w -> if (w.key == me) Lang.tr("Ты") else Party.mates.firstOrNull { it.pid == w.key }?.label ?: "?" },
                fontSize = 13.sp, color = scheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 280.dp).padding(horizontal = 14.dp, vertical = 3.dp))
        }
        DropdownMenuItem(text = { Text("↩️ Ответить") }, onClick = { onClose(); onReply() })
        if (m.text.isNotBlank()) DropdownMenuItem(text = { Text("📋 Скопировать") }, onClick = { onClose(); clip.setText(androidx.compose.ui.text.AnnotatedString(m.text)) })
        // A thing on its way would be lost together with its message
        if (m.gift == null) DropdownMenuItem(text = { Text("🗑 Удалить у себя") }, onClick = {
            onClose(); if (VoicePlayer.id == m.id) VoicePlayer.stop(); Squad.delete(ctx, m); if (own) push()
        })
    }
}

/** What of the bag can go with a message: everything that lies loose in it now. */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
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
