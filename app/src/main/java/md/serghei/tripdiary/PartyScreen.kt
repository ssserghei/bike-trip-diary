package md.serghei.tripdiary

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Choosing a name and an avatar: shown on first start and from «Ещё → Отряд». */
@Composable
fun HeroScreen(onDone: () -> Unit, onCancel: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(Hero.name) }
    var avatar by remember { mutableStateOf(Hero.avatar) }
    var weight by remember { mutableStateOf(Money.fmt(Hero.weight)) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Новый герой", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text("Выбери имя и аватар. Их увидят спутники по отряду и друзья на странице похода.", fontSize = 14.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(84.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) { Text(avatar, fontSize = 48.sp) }
            OutlinedTextField(
                value = name, onValueChange = { name = it.take(24) }, label = { Text("Имя героя") }, singleLine = true,
                modifier = Modifier.padding(start = 12.dp).fillMaxWidth(),
            )
        }
        OutlinedTextField(
            value = weight, onValueChange = { v -> weight = v.filter { it.isDigit() || it == '.' || it == ',' }.take(5) },
            label = { Text("Вес, кг (для шкал сытости и воды)") }, singleLine = true,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
        )
        Hero.groups.forEach { (title, list) ->
            Text(title, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 4.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                list.forEach { a ->
                    val sel = a == avatar
                    Box(
                        Modifier.size(56.dp).clip(RoundedCornerShape(14.dp))
                            .background(if (sel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                            .border(if (sel) 3.dp else 0.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp))
                            .clickable { avatar = a },
                        contentAlignment = Alignment.Center,
                    ) { Text(a, fontSize = 30.sp) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            Button(onClick = {
                Hero.save(ctx, name, avatar, weight.replace(',', '.').toDoubleOrNull()?.takeIf { it in 30.0..250.0 })
                Sfx.play(Sfx.Kind.JOIN)
                onDone()
            }, enabled = name.isNotBlank(), modifier = Modifier.height(52.dp)) { Text("В путь!", fontSize = 17.sp) }
            if (onCancel != null) TextButton(onClick = onCancel) { Text("Отмена") }
        }
        Box(Modifier.height(40.dp))
    }
}

/** «Ещё → Отряд»: hero, invitation, companions, sound. */
@Composable
fun PartySection(state: AppState, onEditHero: () -> Unit) {
    val ctx = LocalContext.current
    var adding by remember { mutableStateOf(false) }
    var after by remember { mutableStateOf(false) }
    val publishing = Publisher.settings(ctx).enabled
    var near by remember { mutableStateOf(Near.enabled(ctx)) }
    val nearPerm = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { Near.restart(ctx) }

    Text("Отряд", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
    var title by remember { mutableStateOf(Party.title) }
    OutlinedTextField(value = title, onValueChange = { title = it.take(40); Party.setTitle(ctx, title) }, label = { Text("Название отряда") },
        singleLine = true, modifier = Modifier.fillMaxWidth())
    Party.joiners.forEach { j ->
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(8.dp)) {
                Text("👥 ${j.avatar} ${j.label} принял твоё приглашение и просится в отряд", fontWeight = FontWeight.Medium)
                var loc by remember { mutableStateOf(true) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(checked = loc, onCheckedChange = { loc = it })
                    Text("📍 Передавать ему мои координаты", fontSize = 13.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        Squad.setLoc(ctx, j.pid, loc)
                        Party.answer(ctx, j, true)?.let { state.message = it }
                        Sfx.play(Sfx.Kind.JOIN)
                        Party.mates.firstOrNull { it.secret == j.secret }?.let { Near.welcome(it) }
                    }) { Text("Принять") }
                    OutlinedButton(onClick = { Party.answer(ctx, j, false) }) { Text("Отклонить") }
                }
            }
        }
    }
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(Hero.avatar, fontSize = 36.sp)
            Column(Modifier.padding(start = 10.dp).weight(1f)) {
                Text(Hero.name.ifBlank { "Герой без имени" }, fontWeight = FontWeight.Bold)
                Text(if (Party.mates.isEmpty()) "Пока идёшь один" else "В отряде: ${Party.mates.size + 1}", fontSize = 13.sp)
            }
            TextButton(onClick = onEditHero) { Text("Изменить") }
        }
    }
    Text(
        "Спутники видят друг друга на карте и передают вещи из рюкзака. Каналов два.\n" +
            "📡 Рядом, без интернета: телефоны сами находят друг друга по Bluetooth и Wi-Fi (десятки метров) " +
            "и обмениваются позицией и передачами. Всё шифруется ключом вашей пары (AES-256), посторонний телефон ничего не прочтёт. " +
            "Работает, пока приложение открыто или идёт запись трека.\n" +
            "🌐 Далеко, через интернет: если у спутника включена «Страница для друзей», его позиция читается с неё раз в 2 минуты. Это необязательно.",
        fontSize = 13.sp,
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("📡 Офлайн-связь рядом", modifier = Modifier.weight(1f))
        Switch(checked = near, onCheckedChange = {
            near = it
            Near.setEnabled(ctx, it)
            if (it && !Near.hasPermissions(ctx)) nearPerm.launch(Near.permissions())
        })
    }
    Text("Статус: ${Near.status}", fontSize = 13.sp)
    if (near && !Near.hasPermissions(ctx)) {
        TextButton(onClick = { nearPerm.launch(Near.permissions()) }) { Text("Дать разрешения для офлайн-связи") }
    }
    if (!publishing) Text("Страница для друзей выключена: вдали друг от друга спутники тебя не видят, рядом — видят.", fontSize = 12.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Lang.tr(Party.invite(ctx)))
            ctx.startActivity(Intent.createChooser(send, "Позвать в отряд"))
        }) { Text("📨 Позвать в отряд") }
        OutlinedButton(onClick = { adding = true }) { Text("＋ Добавить спутника") }
    }
    var chat by remember { mutableStateOf(false) }
    var seeBag by remember { mutableStateOf<Mate?>(null) }
    if (Party.mates.isNotEmpty()) {
        OutlinedButton(onClick = { chat = true }) {
            Text("💬 Чат отряда")
            if (Squad.unread > 0) androidx.compose.material3.Text("  ●" + Squad.unread, color = MaterialTheme.colorScheme.error)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("🎒 Показывать мою раскладку всему отряду", modifier = Modifier.weight(1f))
            Switch(checked = Squad.shareAll, onCheckedChange = { Squad.setShareAll(ctx, it); Near.flush() })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("🙈 Не показывать документы, деньги и аптечку", modifier = Modifier.weight(1f))
            Switch(checked = Squad.hide, onCheckedChange = { Squad.setHide(ctx, it); Near.flush() })
        }
        Text("Спутник видит только открытую раскладку и только список вещей. На публичную страницу она не попадает.", fontSize = 12.sp)
    }
    if (chat) ChatDialog(state) { chat = false }
    seeBag?.let { m -> Squad.bags[m.pid]?.let { MateBagDialog(m, it) { seeBag = null } } }
    Party.mates.forEach { m ->
        if (m.pid in Squad.requests) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(8.dp)) {
                    Text("🎒 ${m.avatar} ${m.label} просит показать твою раскладку", fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { Squad.allow(ctx, m.pid, true); Near.flush() }) { Text("Разрешить") }
                        OutlinedButton(onClick = { Squad.allow(ctx, m.pid, false) }) { Text("Отказать") }
                    }
                }
            }
        }
        if (m.secret.isNotBlank()) Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                m.pid in Squad.bags -> TextButton(onClick = { seeBag = m }) { Text("🎒 Раскладка: ${m.label}") }
                m.pid in Squad.asked -> Text("🎒 Запрос отправлен: ${m.label}", fontSize = 12.sp)
                else -> TextButton(onClick = { Squad.ask(ctx, m.pid); Near.flush(); state.message = "🎒 Запрос уйдёт при ближайшей связи" }) { Text("🎒 Запросить раскладку: ${m.label}") }
            }
            TextButton(onClick = { Squad.setLoc(ctx, m.pid, m.pid in Squad.noLoc); Near.flush() }) {
                Text(if (m.pid in Squad.noLoc) "📍 Место скрыто" else "📍 Место видно")
            }
            if (!Squad.shareAll && m.pid in Squad.allowed) TextButton(onClick = { Squad.allow(ctx, m.pid, false); Near.flush() }) { Text("Закрыть мою") }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(m.avatar, fontSize = 26.sp)
            Column(Modifier.padding(start = 8.dp).weight(1f)) {
                Text(m.label, fontWeight = FontWeight.Medium)
                val where = when {
                    m.nearAt > 0 && System.currentTimeMillis() - m.nearAt < 90_000 -> "📡 рядом, на связи"
                    m.nearAt > 0 -> "🤝 последний контакт ${Fmt.dateTime(m.nearAt)}"
                    m.seen > 0 -> "позиция от ${Fmt.dateTime(m.seen)}"
                    m.error != null -> m.error
                    else -> "ещё не видно"
                }
                val key = if (m.secret.isBlank()) "🔓 нет ключа: попроси новое приглашение" else "🔐 ключ есть"
                Text(listOf(m.repo, where, key).filter { it.isNotBlank() }.joinToString(" · "), fontSize = 12.sp)
            }
            TextButton(onClick = { Party.remove(ctx, m) }) { Text("Убрать") }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("🔊 Игровые звуки", modifier = Modifier.weight(1f))
        Switch(checked = Hero.sound, onCheckedChange = { Hero.setSound(ctx, it); if (it) Sfx.play(Sfx.Kind.ADD) })
    }

    if (after) {
        AlertDialog(
            onDismissRequest = { after = false },
            title = { Text("Остался один шаг") },
            text = { Text("Спутник тоже должен принять тебя. Рядом это происходит само: откройте приложение на обоих телефонах, у него появится запрос «просится в отряд». Если вы далеко друг от друга, отправь ему своё приглашение.") },
            confirmButton = {
                TextButton(onClick = {
                    after = false
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Lang.tr(Party.invite(ctx)))
                    ctx.startActivity(Intent.createChooser(send, "Позвать в отряд"))
                }) { Text("📨 Отправить своё приглашение") }
            },
            dismissButton = { TextButton(onClick = { after = false }) { Text("Мы рядом") } },
        )
    }
    if (adding) {
        var text by remember { mutableStateOf("") }
        var shareLoc by remember { mutableStateOf(true) }
        val parsed = Party.parse(text)
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("Новый спутник") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Вставь приглашение, которое прислал спутник, целиком. Чтобы заработала офлайн-связь и шифрование, " +
                        "обменяться приглашениями должны оба: ты ему и он тебе.", fontSize = 13.sp)
                    OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("Приглашение") }, minLines = 3)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Checkbox(checked = shareLoc, onCheckedChange = { shareLoc = it })
                        Text("📍 Передавать ему мои координаты", fontSize = 13.sp)
                    }
                    Text("Без галочки чат и передача вещей работают, а твоё место спутник напрямую не получает. Он всё равно увидит вещь, которую ты оставил на земле, флажок встречи и твою «Страницу для друзей», если она включена: она открыта всем.", fontSize = 12.sp)
                    if (text.isNotBlank()) Text(if (parsed != null) "${parsed.avatar} ${parsed.label}" + (if (parsed.secret.isNotBlank()) " · 🔐 с ключом" else " · без ключа") else "Не понимаю этот текст", fontSize = 13.sp)
                }
            },
            confirmButton = {
                TextButton(enabled = parsed != null, onClick = {
                    parsed?.let { Squad.setLoc(ctx, it.pid, shareLoc); state.message = Party.add(ctx, it); Sfx.play(Sfx.Kind.JOIN); Near.restart(ctx) }
                    adding = false
                    after = true
                }) { Text("Принять в отряд") }
            },
            dismissButton = { TextButton(onClick = { adding = false }) { Text("Отмена") } },
        )
    }
}
