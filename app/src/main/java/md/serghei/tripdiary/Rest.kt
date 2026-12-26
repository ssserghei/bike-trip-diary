package md.serghei.tripdiary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The usual sip: of the «Глоток» button in the recording's notification and of the quick chip in the bag. How much, and from what. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SipDialog(state: AppState, onClose: () -> Unit) {
    var ml by remember { mutableStateOf(state.sipMl) }
    var src by remember { mutableStateOf(state.sipItem) }
    val drinks = remember(state.version) { state.drinks() }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("💧 Привычный глоток") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Кнопка «💧 Глоток» в уведомлении записи пишет за одно касание столько:", fontSize = 14.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(100, 150, 200, 250, 330, 500).forEach { n ->
                        FilterChip(selected = ml == n, onClick = { ml = n }, label = { Text("$n мл") })
                    }
                }
                Text("Откуда пить:", fontSize = 14.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = src == 0L || drinks.none { it.id == src }, onClick = { src = 0L }, label = { Text("Вода, где её больше") })
                    drinks.forEach { d ->
                        FilterChip(selected = src == d.id, onClick = { src = d.id }, label = { Text("${d.emoji} ${d.name}") })
                    }
                }
                Text("Пьётся то, что в рюкзаке записано в мл или л. Если воды в рюкзаке нет, глоток запишется только в дневник. " +
                    "Каждый глоток можно сразу отменить в сообщении вверху экрана.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { state.sipMl = ml; state.sipItem = src; onClose() }) { Text("Сохранить", fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onClose) { Text("Отмена") } },
    )
}
