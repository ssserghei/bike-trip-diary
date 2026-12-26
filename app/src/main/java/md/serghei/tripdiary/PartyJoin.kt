package md.serghei.tripdiary

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box as Pile
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Why the mailbox said no, in words. */
private fun reason(e: Throwable): String = when ((e as? Box.Refused)?.code) {
    null -> "Нет связи с почтовым ящиком. Проверь интернет и попробуй ещё раз."
    "link_off", "no_party" -> "Ссылка больше не действует. Попроси новую."
    "full" -> "В отряде больше нет мест"
    "not_admin", "not_owner", "not_allowed" -> "У тебя нет на это прав"
    "people_changed", "old_key" -> "Состав отряда только что изменился, попробуй ещё раз"
    "bad_link" -> "Ссылка скопирована не целиком"
    else -> "Почтовый ящик не ответил, попробуй позже"
}

/** Runs something that talks to the mailbox; what goes wrong is said at the top of the screen. */
private fun CoroutineScope.box(state: AppState, busy: (Boolean) -> Unit, then: () -> Unit = {}, what: () -> Unit) = launch {
    busy(true)
    val r = withContext(Dispatchers.IO) { runCatching { what() } }
    busy(false)
    r.onSuccess { then() }.onFailure { state.say(reason(it)) }
}

private fun share(ctx: Context, url: String) {
    val name = Party.title
    val words = Lang.tr(if (name.isBlank()) "🏕 Заходи в наш отряд в Rucksaga:" else "🏕 Заходи в отряд «$name» в Rucksaga:")
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "$words\n$url"), null))
}

/** All the ways to call somebody into the party: the link, its code for a camera, and the rules of the link. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InviteSheet(state: AppState, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    var busy by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf(false) }
    var days by remember { mutableStateOf(7) }
    val inv = Box.invite
    val url = Box.url(ctx)
    val may = !Box.active || Box.admin(ctx)
    fun make(d: Int, ask: Boolean, then: () -> Unit = {}) { scope.box(state, { busy = it }, then) { Box.newInvite(app, d, ask) } }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.88f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Пригласить в отряд", fontWeight = FontWeight.Bold, fontSize = 20.sp)
            if (!may) {
                Text("Приглашают владелец и админы отряда. Попроси кого-то из них дать ссылку.", fontSize = 15.sp)
                return@Column
            }
            Button(enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), onClick = {
                if (url != null) share(ctx, url) else make(days, inv?.approve == true) { Box.url(ctx)?.let { share(ctx, it) } }
            }) { if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = scheme.onPrimary, strokeWidth = 2.dp) else Text("🔗 Отправить ссылку", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
            Text("Одна ссылка на всех: Телеграм, WhatsApp, SMS. Кто нажмёт, окажется в отряде, отвечать на неё не нужно.", fontSize = 13.sp, color = scheme.onSurfaceVariant)
            OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), onClick = {
                if (url != null) code = !code else make(days, inv?.approve == true) { code = true }
            }) { Text(if (code && url != null) "Спрятать QR-код" else "🔳 Показать QR-код") }
            if (code && url != null) {
                Code(url)
                Text("Наведи камеру другого телефона. Дальше всё то же, что и по ссылке.", fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
            HorizontalDivider()
            Text("Правила ссылки", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            if (inv != null && url != null) Text("Действует до ${Fmt.dateTime(inv.expires)}", fontSize = 14.sp)
            else Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Сколько дней действует:", fontSize = 14.sp)
                listOf(1, 7, 30).forEach { d -> FilterChip(selected = days == d, onClick = { days = d }, label = { androidx.compose.material3.Text("$d") }) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text("✋ Впускать только с моего согласия", fontSize = 15.sp)
                    Text("Для открытого чата: по ссылке можно только попроситься. Переключишь, и ссылка станет новой.", fontSize = 12.sp, color = scheme.onSurfaceVariant)
                }
                Switch(checked = inv?.approve == true, enabled = !busy, onCheckedChange = { make(days, it) })
            }
            if (url != null) TextButton(enabled = !busy, onClick = { scope.box(state, { busy = it }, { code = false; state.say("🚫 Ссылка отключена. Кто уже в отряде, остаётся") }) { Box.dropInvite(app) } }) {
                Text("🚫 Отключить ссылку", color = scheme.error)
            }
            Text("Новички видят только то, что написано после их прихода. Место каждого скрыто, пока он сам его не покажет.", fontSize = 12.sp, color = scheme.onSurfaceVariant)
        }
    }
}

/** The link as a square code for any phone's camera. Always dark on white, or cameras do not take it. */
@Composable
private fun Code(url: String) {
    val m = remember(url) {
        com.google.zxing.qrcode.encoder.Encoder.encode(url, com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.M).matrix
    }
    Pile(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(260.dp).clip(RoundedCornerShape(14.dp)).background(Color.White).padding(18.dp)) {
            val s = size.width / m.width
            for (y in 0 until m.height) for (x in 0 until m.width) if (m.get(x, y).toInt() == 1)
                drawRect(Color.Black, Offset(x * s, y * s), Size(s + 0.6f, s + 0.6f))
        }
    }
}

/** Somebody tapped a link to a party: what it is, who calls, and one button. */
@Composable
fun JoinSheet(state: AppState) {
    val link = Box.opened ?: return
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    var offer by remember(link) { mutableStateOf<Box.Offer?>(null) }
    var wrong by remember(link) { mutableStateOf<String?>(null) }
    var tries by remember(link) { mutableStateOf(0) }
    var busy by remember(link) { mutableStateOf(false) }
    var place by remember(link) { mutableStateOf(false) }
    val same = Box.active && Box.party == link.party
    LaunchedEffect(link, tries) {
        wrong = null
        withContext(Dispatchers.IO) { runCatching { Box.look(app, link) } }.onSuccess { offer = it }.onFailure { wrong = reason(it) }
    }
    // Not a bottom sheet: one that grows while it is opening keeps its first height, and the button stays below the screen
    Dialog(onDismissRequest = { Box.opened = null }) { Surface(shape = RoundedCornerShape(26.dp), color = scheme.surface, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Pile(Modifier.size(84.dp).clip(CircleShape).background(scheme.secondaryContainer), contentAlignment = Alignment.Center) { androidx.compose.material3.Text("🏕", fontSize = 44.sp) }
            val f = offer
            when {
                wrong != null -> {
                    Text(wrong!!, fontSize = 16.sp, textAlign = TextAlign.Center)
                    Button(onClick = { tries++ }) { Text("Ещё раз") }
                    TextButton(onClick = { Box.opened = null }) { Text("Закрыть") }
                }
                f == null -> CircularProgressIndicator()
                else -> {
                    if (f.name.isBlank()) Text("Приглашение в отряд", fontWeight = FontWeight.Bold, fontSize = 23.sp)
                    else androidx.compose.material3.Text(f.name, fontWeight = FontWeight.Bold, fontSize = 23.sp, textAlign = TextAlign.Center)
                    Text(people(f.people) + if (f.by.isBlank()) "" else " · зовёт ${f.by}", fontSize = 15.sp, color = scheme.onSurfaceVariant)
                    if (same) {
                        Text("Ты уже в этом отряде", fontSize = 16.sp)
                        Button(onClick = { Box.opened = null; state.chatOpen = true }) { Text("💬 Открыть чат") }
                        return@Column
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("📍 Показывать, где я", fontSize = 16.sp)
                            Text("Можно включить потом, когда поедете", fontSize = 13.sp, color = scheme.onSurfaceVariant)
                        }
                        Switch(checked = place, onCheckedChange = { place = it })
                    }
                    Text("Отряд увидит твоё имя, значок и то, что ты пишешь в чат. Рюкзак и дневник остаются только у тебя.", fontSize = 13.sp, color = scheme.onSurfaceVariant)
                    if (Box.active) Text("Сейчас ты в отряде «${Party.title}». Rucksaga пока держит один отряд: из него ты выйдешь.", fontSize = 14.sp, color = scheme.error)
                    Button(enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), onClick = {
                        var inside = false
                        scope.box(state, { busy = it }, {
                            Box.opened = null
                            Sfx.play(Sfx.Kind.JOIN)
                            Near.restart(ctx)
                            if (inside) state.chatOpen = true else state.say("✋ Просьба отправлена. Когда админ впустит, отряд появится сам")
                        }) {
                            if (Box.active) Box.leave(app)
                            // The place is hidden until its owner says otherwise, also from this party
                            Squad.setShareLoc(app, place)
                            inside = Box.join(app, f)
                        }
                    }) { Text(if (f.approve) "✋ Попроситься в отряд" else if (Box.active) "Выйти и вступить" else "Вступить", fontWeight = FontWeight.Bold, fontSize = 17.sp) }
                    TextButton(onClick = { Box.opened = null }) { Text("Не сейчас") }
                }
            }
        }
    } }
}

/** The party of the mailbox: who asks to come in, who is here and what each may do. */
@Composable
fun PartyPeople(state: AppState) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val me = Party.myPid(ctx)
    var busy by remember { mutableStateOf(false) }
    var one by remember { mutableStateOf<Box.Person?>(null) }
    var sure by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    Box.waiting?.let { w ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("✋ Ждёшь, когда впустят в отряд «$w»", fontSize = 14.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { Box.stopWaiting(app) }) { Text("Не ждать") }
        }
    }
    if (!Box.active) return
    val mine = Box.myRole(ctx)
    if (Box.offline) Text("🌐 Почтовый ящик сейчас недоступен. Сообщения уйдут, когда появится интернет.", fontSize = 12.sp, color = scheme.error)
    if (Box.asks.isNotEmpty()) {
        Text("Просятся в отряд", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Box.asks.forEach { a ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                androidx.compose.material3.Text(a.avatar, fontSize = 24.sp)
                androidx.compose.material3.Text(a.name, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Button(enabled = !busy, onClick = { scope.box(state, { busy = it }) { Box.answer(app, a, true) } }) { Text("Впустить") }
                TextButton(enabled = !busy, onClick = { scope.box(state, { busy = it }) { Box.answer(app, a, false) } }) { Text("Отказать") }
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Люди · ${Box.people.size}", fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
        if (Box.admin(ctx)) TextButton(onClick = { state.inviteOpen = true }) { Text("＋ Пригласить") }
    }
    Box.people.forEach { p ->
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(enabled = p.id != me) { one = p }.padding(vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            androidx.compose.material3.Text(p.avatar, fontSize = 26.sp)
            Column(Modifier.weight(1f)) {
                androidx.compose.material3.Text(p.name, fontWeight = FontWeight.Medium)
                val m = Party.mates.firstOrNull { it.pid == p.id }
                val bits = listOfNotNull(if (p.id == me) "это ты" else null, if (m != null && Near.inReach(m)) "📡 рядом, на прямой связи" else null, locBadge(p.id).ifBlank { null })
                if (bits.isNotEmpty()) androidx.compose.material3.Text(bits.joinToString(" · ") { Lang.tr(it) }, fontSize = 12.sp, color = scheme.onSurfaceVariant)
            }
            when (p.role) { "owner" -> Badge("👑 владелец"); "admin" -> Badge("⭐ админ") }
        }
    }
    TextButton(enabled = !busy, onClick = {
        val next = Box.people.filter { it.id != me }.let { l -> l.firstOrNull { it.role == "admin" } ?: l.firstOrNull() }
        sure = (if (mine == "owner" && next != null) "Выйти из отряда? Владельцем станет ${next.name}. Чтобы выбрать другого, сначала передай отряд ему." else "Выйти из отряда? Чат останется на этом телефоне.") to
            { scope.box(state, { busy = it }) { Box.leave(app, next?.id?.takeIf { mine == "owner" }) } }
    }) { Text("🚪 Выйти из отряда", color = scheme.error) }

    one?.let { p ->
        val out = p.role != "owner" && (mine == "owner" || (mine == "admin" && p.role == "member"))
        AlertDialog(
            onDismissRequest = { one = null },
            title = { androidx.compose.material3.Text("${p.avatar} ${p.name}") },
            text = {
                Column {
                    @Composable fun line(t: String, red: Boolean = false, go: () -> Unit) = Text(t, fontSize = 17.sp, color = if (red) scheme.error else scheme.onSurface,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { one = null; go() }.padding(vertical = 13.dp, horizontal = 4.dp))
                    line(if (p.id in Squad.noLoc) "📍 Показывать здесь моё место" else "🫣 Скрыть здесь моё место") { Squad.setLoc(ctx, p.id, p.id in Squad.noLoc); Near.flush() }
                    if (mine == "owner") {
                        if (p.role == "admin") line("Снять права админа") { scope.box(state, { busy = it }) { Box.setRole(app, p.id, "member") } }
                        else line("⭐ Сделать админом") { scope.box(state, { busy = it }) { Box.setRole(app, p.id, "admin") } }
                        line("👑 Передать отряд") { sure = "Передать отряд? Владельцем станет ${p.name}, а ты останешься админом." to { scope.box(state, { busy = it }) { Box.setRole(app, p.id, "owner") } } }
                    }
                    if (out) line("🚪 Убрать из отряда", true) { sure = "Убрать из отряда: ${p.name}? Новых сообщений этот человек не увидит, а ссылка-приглашение перестанет работать." to { scope.box(state, { busy = it }) { Box.expel(app, p.id) } } }
                }
            },
            confirmButton = { TextButton(onClick = { one = null }) { Text("Закрыть") } },
        )
    }
    sure?.let { (q, go) ->
        AlertDialog(onDismissRequest = { sure = null }, text = { Text(q, fontSize = 16.sp) },
            confirmButton = { TextButton(onClick = { sure = null; go() }) { Text("Да") } },
            dismissButton = { TextButton(onClick = { sure = null }) { Text("Отмена") } })
    }
}

@Composable
private fun Badge(t: String) = Text(t, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSecondaryContainer,
    modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 9.dp, vertical = 2.dp))
