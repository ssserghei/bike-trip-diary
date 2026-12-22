package md.serghei.tripdiary

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * SOS: a ready SMS with coordinates for chosen contacts. The app never sends anything itself:
 * it opens the phone's SMS app with the text filled in, and the user presses «send» there.
 * Needs only the mobile network, no internet.
 */
object Sos {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("sos", Context.MODE_PRIVATE)
    fun contacts(ctx: Context): String = prefs(ctx).getString("contacts", "") ?: ""
    fun saveContacts(ctx: Context, v: String) { prefs(ctx).edit().putString("contacts", v).apply() }

    /** Phone numbers from free text: separated by commas, spaces inside a number are fine. */
    fun numbers(text: String): List<String> =
        text.split(',', ';', '\n').map { n -> n.filter { it.isDigit() || it == '+' } }.filter { it.length >= 3 }

    fun text(ctx: Context): String {
        val loc = Recorder.lastLocation?.takeIf { System.currentTimeMillis() - it.time < 300_000 } ?: Locator.lastKnown(ctx)
        val who = if (Hero.isSet) Hero.name else ""
        val head = Lang.tr("SOS! Нужна помощь.") + (if (who.isNotBlank()) " $who." else "")
        if (loc == null) return head + " " + Lang.tr("Координаты неизвестны: телефон не поймал спутники.")
        val lat = "%.5f".format(java.util.Locale.US, loc.latitude)
        val lon = "%.5f".format(java.util.Locale.US, loc.longitude)
        val age = (System.currentTimeMillis() - loc.time) / 60_000
        return head + " " + Lang.tr("Координаты:") + " $lat, $lon (±${loc.accuracy.toInt()} m" +
            (if (age >= 2) ", $age min" else "") + "). https://maps.google.com/?q=$lat,$lon"
    }
}

@Composable
fun SosDialog(state: AppState, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var contacts by remember { mutableStateOf(Sos.contacts(ctx)) }
    var text by remember { mutableStateOf(Sos.text(ctx)) }
    val nums = Sos.numbers(contacts)
    fun open(i: Intent) = runCatching { ctx.startActivity(i) }.onFailure { state.message = "На телефоне нет приложения для этого" }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("🆘 SOS") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Сообщение само не уходит. Кнопка открывает СМС с готовым текстом, отправляешь ты. Интернет не нужен, нужна сотовая связь.", fontSize = 12.sp)
                OutlinedTextField(value = contacts, onValueChange = { contacts = it; Sos.saveContacts(ctx, it) },
                    label = { Text("Кому: номера через запятую") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text("Текст сообщения") }, modifier = Modifier.fillMaxWidth())
                Button(
                    onClick = {
                        open(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + nums.joinToString(";"))).putExtra("sms_body", text))
                    },
                    enabled = nums.isNotEmpty(), modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828), contentColor = Color.White),
                ) { Text("✉️ Открыть СМС (${nums.size})") }
                if (nums.isEmpty()) Text("Впиши хотя бы один номер. Он сохранится на будущее.", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { open(Intent(Intent.ACTION_DIAL, Uri.parse("tel:112"))) }, modifier = Modifier.fillMaxWidth()) {
                    Text("📞 Набрать 112")
                }
                OutlinedButton(onClick = {
                    open(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
                }, modifier = Modifier.fillMaxWidth()) { Text("📤 Отправить другим способом") }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Закрыть") } },
    )
}
