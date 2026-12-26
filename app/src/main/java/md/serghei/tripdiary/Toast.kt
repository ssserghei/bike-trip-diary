package md.serghei.tripdiary

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val pill = Color(0xF21C2B23)
private val ink = Color(0xFFF4F1E8)

/**
 * Messages of the app: a narrow dark strip near the top, between the buttons of the map, never over the big buttons
 * at the bottom. It goes away by itself and a touch removes it at once. When several came in a row, the last one is
 * shown with a counter, and a touch unfolds the rest. A message from the party chat opens the chat.
 */
@Composable
fun TopNotes(state: AppState, modifier: Modifier = Modifier) {
    // The scope belongs to the screen, not to a message: «Отменить» takes its message away at once, and a scope
    // that went with it stopped the work halfway: the bag was put back, but the screen went on showing the old numbers
    val scope = rememberCoroutineScope()
    val notes = state.notes
    val last = notes.lastOrNull() ?: return
    var open by remember { mutableStateOf(false) }
    val unfolded = open && notes.size > 1
    // Long enough to read, and longer when there is something to take back
    val ms = if (last.undo != null || last.photo != null) 10_000 else (3200 + last.text.length * 45).coerceAtMost(8000)
    var left by remember(last.id) { mutableFloatStateOf(1f) }
    LaunchedEffect(last.id, unfolded) {
        // While the list is read nothing disappears
        if (unfolded) return@LaunchedEffect
        // A plain clock, not an animation: with animations switched off on the phone (as battery savers do)
        // an animated timer would end at once and the message would never be seen
        val t0 = android.os.SystemClock.uptimeMillis()
        while (true) {
            val gone = (android.os.SystemClock.uptimeMillis() - t0).toFloat() / ms
            if (gone >= 1f) break
            left = 1f - gone
            kotlinx.coroutines.delay(80)
        }
        open = false
        state.seen(last.id)
    }

    fun back(n: Note) {
        val u = n.undo ?: return
        open = false
        // Only this message goes: the others keep their own «Отменить»
        state.seen(n)
        scope.launch { state.undo(u); Sfx.play(Sfx.Kind.LOSE); state.say("↩️ Отменил: всё как было") }
    }

    Column(
        modifier.statusBarsPadding().padding(top = 56.dp, start = 62.dp, end = 62.dp).widthIn(max = 420.dp)
            .shadow(6.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).background(pill)
            .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(16.dp)).testTag("note"),
    ) {
        if (unfolded) notes.dropLast(1).takeLast(6).forEach { n ->
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Text(Lang.tr(n.text), color = ink.copy(alpha = 0.8f), fontSize = 13.sp, lineHeight = 16.sp, maxLines = 3,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (n.undo != null) Action("Отменить") { back(n) }
            }
        }
        Row(
            Modifier.fillMaxWidth().clickable {
                when {
                    notes.size > 1 -> open = !open
                    last.text.startsWith("💬") -> { state.seen(); state.chatOpen = true }
                    else -> state.seen()
                }
            }.padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            last.photo?.photos?.firstOrNull()?.let { p -> Box(Modifier.padding(end = 8.dp).clip(RoundedCornerShape(9.dp))) { Thumb(p, 40) } }
            androidx.compose.material3.Text(Lang.tr(last.text), color = ink, fontSize = 14.sp, lineHeight = 18.sp, maxLines = if (unfolded) 5 else 3,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (notes.size > 1 && !unfolded) androidx.compose.material3.Text(Lang.tr("ещё ${notes.size - 1}"), color = ink.copy(alpha = 0.7f), fontSize = 12.sp,
                maxLines = 1, modifier = Modifier.padding(start = 6.dp))
            if (last.undo != null) Action("Отменить") { back(last) }
            last.photo?.let { ph -> Action("🐾 Это зверь") { state.seen(last); Beasts.ask(ph) } }
            Box(
                Modifier.padding(start = 4.dp).size(30.dp).clip(CircleShape).background(Color(0x26FFFFFF)).clickable { open = false; state.seen() },
                contentAlignment = Alignment.Center,
            ) { androidx.compose.material3.Text("✕", color = ink, fontSize = 13.sp) }
        }
        // The thin line shows how long the message will stay
        Box(Modifier.padding(horizontal = 12.dp).padding(bottom = 5.dp).fillMaxWidth().height(2.dp).clip(RoundedCornerShape(1.dp)).background(Color(0x33FFFFFF))) {
            Box(Modifier.fillMaxWidth(if (unfolded) 1f else left).height(2.dp).background(ink.copy(alpha = 0.85f)))
        }
    }
}

@Composable
private fun Action(label: String, onClick: () -> Unit) {
    Text(
        label, color = Color(0xFFFFD27A), fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(10.dp)).clickable { onClick() }.padding(horizontal = 8.dp, vertical = 6.dp).testTag("undo"),
    )
}
