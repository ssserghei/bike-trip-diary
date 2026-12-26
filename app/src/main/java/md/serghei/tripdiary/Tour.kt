package md.serghei.tripdiary

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * A quick tour for a new user: what the app is for and what it can do. It only shows pictures drawn here,
 * with made-up numbers; nothing is written to the bag, the tracks or the page for friends.
 */
object Tour {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tour", Context.MODE_PRIVATE)
    var open by mutableStateOf(false)
    fun offered(ctx: Context) = prefs(ctx).getBoolean("offered", false)
    fun setOffered(ctx: Context) = prefs(ctx).edit().putBoolean("offered", true).apply()

    class Slide(val emoji: String, val title: String, val text: String, val picture: Int = 0)

    val slides = listOf(
        Slide("🎒", "Что такое Rucksaga", "Дневник похода и немного игра. Пешком, на велосипеде или на мотоцикле: приложение записывает путь, помнит, что ты ел, пил и сколько потратил, следит за снаряжением и за тобой самим. Работает без интернета."),
        Slide("🗺", "Карта и запись пути", "Красная кнопка на карте начинает запись трека. На ходу отмечаешь покрытие дороги, а пройденный путь красится по скорости, покрытию, пульсу, высоте или дням. Готовый маршрут можно загрузить из файла GPX и идти по нему.", 1),
        Slide("⚡", "Заметки на ходу", "Большие кнопки внизу рассчитаны на палец в перчатке: «📷 Фото» и «⚡ Событие»: купил в дороге, погода, опасность, родник, ночлег. Долгий тап по карте ставит точку: отметить место, позвать отряд на встречу или узнать расстояние."),
        Slide("❤️", "Состояние героя", "Полосы вверху карты: пульс с нагрудного датчика, вода, сытость и выносливость. Поел, попил, отдохнул, и полосы растут. Пороги пульса подают сигнал, если сердце ушло слишком высоко или ты перестал работать.", 2),
        Slide("🎒", "Рюкзак", "Список сборов и инвентарь в одном. На привале нажми на еду или воду и сдвинь ползунок: сколько съел и выпил. Одна кнопка запишет всё разом. Вещи перетаскиваются: на героя, чтобы надеть, или на «выбросить» и «передать». Одежда пачкается и изнашивается, еда портится быстрее в жару: яблоко станет гнилым, носки вонючими. Есть готовые наборы и несколько раскладок под разные походы.", 3),
        Slide("📊", "Итоги и герой", "За день, этап и всю поездку: километры, набор высоты, калории, вода, расходы по валютам, графики пульса и температуры. Герой получает опыт и уровни, ачивки, задания дня и «боссов» на подъёмах."),
        Slide("👥", "Отряд", "Позови спутников приглашением. Вы видите друг друга на карте, переписываетесь в чате, передаёте вещи из рук в руки или оставляете их на земле. Рядом телефоны связываются сами, без интернета. Всё шифруется ключом вашей пары."),
        Slide("📴", "Когда нет сети", "Офлайн-карта страны, вода и магазины впереди по маршруту, прогноз, на сколько хватит запасов. Кнопка SOS готовит сообщение с координатами. В базе знаний узлы, ремонт, первая помощь и лагерь."),
        Slide("🔒", "Твои данные", "Всё хранится на телефоне, резервная копия раз в день ложится в «Загрузки». Страница для друзей включается отдельно и показывает путь с задержкой и без домашней зоны. Рюкзак на неё не попадает. Тур можно открыть снова: «Ещё» → «Быстрый тур»."),
    )
}

@Composable
private fun DemoBar(emoji: String, level: Float, color: Color, thick: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
        androidx.compose.material3.Text(emoji, fontSize = 12.sp, modifier = Modifier.width(22.dp))
        Box(Modifier.weight(1f).height(if (thick) 14.dp else 7.dp).clip(RoundedCornerShape(4.dp)).background(color.copy(alpha = 0.22f))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(level).background(color))
        }
    }
}

@Composable
private fun DemoCell(emoji: String, name: String, level: Float) {
    Column(
        Modifier.size(62.dp, 58.dp).clip(RoundedCornerShape(8.dp)).border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)).padding(3.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        androidx.compose.material3.Text(emoji, fontSize = 18.sp)
        Text(name, fontSize = 8.sp, lineHeight = 9.sp, maxLines = 1)
        Box(Modifier.padding(top = 2.dp).fillMaxWidth(0.8f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x33000000))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(level).background(Color.hsv(120f * level, 0.8f, 0.75f)))
        }
    }
}

/** Offers the tour once after the first start and shows it whenever [Tour.open] is set. */
@Composable
fun TourHost() {
    val ctx = LocalContext.current
    var ask by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (!Tour.offered(ctx)) ask = true }
    if (ask && !Tour.open) {
        AlertDialog(
            onDismissRequest = { ask = false; Tour.setOffered(ctx) },
            title = { Text("🎓 Быстрый тур?") },
            text = { Text("За минуту покажу, зачем это приложение и что оно умеет. Данные тура ненастоящие и никуда не записываются.") },
            confirmButton = { Button(onClick = { ask = false; Tour.setOffered(ctx); Tour.open = true }) { Text("Показать") } },
            dismissButton = { TextButton(onClick = { ask = false; Tour.setOffered(ctx) }) { Text("Не сейчас") } },
        )
    }
    if (!Tour.open) return
    var step by remember { mutableIntStateOf(0) }
    val s = Tour.slides[step]
    val last = step == Tour.slides.size - 1
    AlertDialog(
        onDismissRequest = { Tour.open = false },
        title = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.material3.Text(s.emoji, fontSize = 44.sp)
                Text(s.title, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (s.picture) {
                    1 -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(44.dp).clip(CircleShape).background(Color(0xFFD32F2F)), contentAlignment = Alignment.Center) {
                            androidx.compose.material3.Text("⏺", fontSize = 18.sp, color = Color.White)
                        }
                        Text("12,4 км · 1:05 в движении", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                    2 -> Column {
                        DemoBar("❤️", 0.55f, Color(0xFFE53935), thick = true)
                        DemoBar("💧", 0.7f, Color(0xFF1E88E5))
                        DemoBar("🍗", 0.4f, Color(0xFFEF6C00))
                        DemoBar("⚡", 0.8f, Color(0xFF43A047))
                    }
                    3 -> Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        DemoCell("🧦", "Носки ×6", 0.9f)
                        DemoCell("⛺", "Палатка", 0.7f)
                        DemoCell("🍞", "Хлеб", 0.35f)
                        DemoCell("🔋", "Пауэрбанк 87 %", 0.87f)
                    }
                }
                Text(s.text, fontSize = 15.sp)
                androidx.compose.material3.Text(
                    Tour.slides.indices.joinToString(" ") { if (it == step) "●" else "○" },
                    fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(onClick = { if (last) { Tour.open = false; step = 0 } else step++ }) { Text(if (last) "Готово" else "Дальше") }
        },
        dismissButton = {
            Row {
                if (step > 0) TextButton(onClick = { step-- }) { Text("Назад") }
                if (!last) TextButton(onClick = { Tour.open = false; step = 0 }) { Text("Пропустить") }
            }
        },
    )
}
