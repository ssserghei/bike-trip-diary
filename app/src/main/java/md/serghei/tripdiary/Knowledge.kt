package md.serghei.tripdiary

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** One page of the offline knowledge base. */
class Article(
    val id: String,
    val section: Section,
    val emoji: String,
    val title: String,
    val use: String,
    val steps: List<String>,
    val tip: String = "",
    /** Knots only. A knot has a picture for every step: assets/knots/<id>_<step>.webp. */
    val traits: Set<Trait> = emptySet(),
    /** A short name for every step, easy to remember. */
    val names: List<String> = emptyList(),
    /** The step whose picture shows the finished knot. */
    val look: Int = steps.size,
)

enum class Section(val emoji: String, val title: String, val doneWord: String, val about: String) {
    KNOTS("🪢", "Узлы", "Умею вязать", "гамак, тент, дрова, петли…"),
    REPAIR("🔧", "Ремонт в пути", "Умею", "камера, цепь, тросик…"),
    AID("⛑", "Первая помощь", "Знаю", "раны, перегрев, укусы…"),
    CAMP("⛺", "Лагерь", "Знаю", "палатка, тент, вода…"),
}

object Knowledge {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("knowledge", Context.MODE_PRIVATE)

    /** Ids of articles marked as learned. */
    var learned by mutableStateOf<Set<String>>(emptySet())
        private set
    /** The knowledge screen is open. */
    var open by mutableStateOf(false)
    var page by mutableStateOf<KnowPage>(KnowPage.Home)

    fun load(ctx: Context) { learned = prefs(ctx).getStringSet("learned", emptySet())!!.toSet() }

    fun toggle(ctx: Context, id: String) {
        learned = if (id in learned) learned - id else learned + id
        prefs(ctx).edit().putStringSet("learned", learned).apply()
    }

    fun count(s: Section) = all.count { it.section == s && it.id in learned }
    fun total(s: Section) = all.count { it.section == s }

    const val REPAIR_MARK = "Ремонт"

    val all: List<Article> = Knots.all + listOf(
        // ---------- repair ----------
        Article("patch", Section.REPAIR, "🩹", "Заклеить камеру",
            "Прокол в пути, запасной камеры нет или она уже использована.",
            listOf(
                "Сними колесо, сдуй камеру до конца, монтажками поддень один борт покрышки и вынь камеру.",
                "Накачай камеру и найди прокол: на слух, губами или в воде. Отметь место.",
                "Обязательно найди причину: проведи пальцами (осторожно) по внутренней стороне покрышки, вынь шип или стекло. Проверь ободную ленту.",
                "Зачисти место шкуркой шире заплатки, намажь клей тонким слоем и дай подсохнуть 3–5 минут, пока не перестанет блестеть.",
                "Прижми заплатку и сильно дави минуту, особенно края. Плёнку сверху можно не снимать.",
                "Слегка подкачай камеру, уложи в покрышку, заправь борт руками от ниппеля по кругу. Проверь, что камера нигде не зажата, и накачай.",
            ),
            "Самоклеящиеся заплатки — временная мера до первого ремонта. Два прокола рядом, как «укус змеи», — это пробой об обод: качай сильнее."),
        Article("tube", Section.REPAIR, "🛞", "Заменить камеру",
            "Быстрее заплатки: поставить запасную, а пробитую заклеить вечером в лагере.",
            listOf(
                "Переключись на самую маленькую звезду сзади, открой тормоз (если ободной), сними колесо.",
                "Сдуй камеру, сними один борт покрышки монтажками, начиная напротив ниппеля.",
                "Вынь камеру. Найди и убери то, что её пробило.",
                "Чуть подкачай новую камеру, чтобы держала форму. Вставь ниппель, уложи камеру в покрышку.",
                "Заправь борт руками, заканчивая у ниппеля. Монтажкой — только в крайнем случае: легко прикусить камеру.",
                "Накачай наполовину, проверь, что борт сел ровно по кругу, докачай. Поставь колесо, закрой тормоз.",
            )),
        Article("chain", Section.REPAIR, "⛓", "Порвалась цепь",
            "Цепь лопнула или звено погнулось. Нужны выжимка и замок цепи под свою скорость (9/10/11/12).",
            listOf(
                "Сними цепь со звёзд, найди повреждённое звено.",
                "Выжимкой выдави пины так, чтобы убрать повреждённое звено целиком: на обоих концах цепи должны остаться внутренние (узкие) звенья.",
                "Соедини концы замком: вставь половинки с двух сторон и защёлкни.",
                "Чтобы замок сел, поставь его на верхнюю ветвь, зажми задний тормоз и надави на педаль.",
                "Цепь стала короче на звено: не включай «большая спереди + большая сзади».",
            ),
            "Без замка: не выдавливай пин до конца, оставь его в наружной щёчке и вдави обратно. Это доехать до магазина."),
        Article("cable", Section.REPAIR, "🎛", "Лопнул тросик переключателя",
            "Переключатель ушёл на крайнюю звезду и не переключается.",
            listOf(
                "Есть запасной тросик: вынь обрывки из шифтера, вставь новый, проведи через рубашки и зажми болтом на переключателе на самой маленькой звезде.",
                "Нет тросика: винтом ограничения «H» на заднем переключателе подвинь его на удобную среднюю звезду.",
                "Не хватает хода винта — зажми обрывок тросика под болт, натянув рукой до нужной звезды.",
                "Передний переключатель без тросика падает на малую звезду — на ней и доедешь.",
            )),
        Article("spoke", Section.REPAIR, "🕸", "Лопнула спица, колесо «восьмёркой»",
            "Колесо задевает тормоз или раму после удара или с тяжёлым багажом.",
            listOf(
                "Лопнувшую спицу примотай к соседней или выкрути, чтобы не попала в переключатель.",
                "Найди место, где обод уходит в сторону. Чтобы сдвинуть его влево, подтяни на четверть оборота спицы, идущие к левому фланцу, и на столько же отпусти правые (и наоборот).",
                "Крути понемногу, по четверти оборота, и каждый раз проверяй вращением.",
                "Ободной тормоз разведи пошире. Сними с колеса лишний вес и езжай аккуратно до мастерской.",
            ),
            "Ниппель, если смотреть со стороны покрышки, закручивается по часовой стрелке; со стороны втулки — наоборот."),
        Article("brakes", Section.REPAIR, "🛑", "Тормоза: скрип, слабо тормозят",
            "Дисковые тормоза скрипят или «проваливаются» после дождя, грязи, длинного спуска.",
            listOf(
                "Посмотри колодки: накладки тоньше 1 мм — менять сразу, иначе убьёшь ротор.",
                "Замасленный ротор протри чистой тканью со спиртом. Смазку для цепи рядом с тормозом не распыляй.",
                "Трёт колодка: ослабь два болта калипера, зажми ручку тормоза и, не отпуская, затяни болты.",
                "Новые колодки прикатай: 15–20 разгонов и плавных торможений почти до остановки.",
                "Ручка гидравлики проваливается до руля — в системе воздух, это уже в мастерскую. На спуске тормози импульсами и обоими тормозами.",
            )),
        Article("lube", Section.REPAIR, "🛢", "Смазать цепь",
            "Цепь скрипит, после дождя или каждые 200–300 км.",
            listOf(
                "Протри цепь тряпкой, прокручивая педали назад, пока тряпка не перестанет сильно чернеть.",
                "Капни по капле на каждый ролик с внутренней стороны нижней ветви. Один полный оборот цепи.",
                "Прокрути педали с минуту, переключи несколько передач.",
                "Через 5–10 минут насухо вытри цепь снаружи: смазка нужна внутри роликов, снаружи она только собирает пыль.",
            ),
            "В рюкзаке «потрать» смазку — счётчик километров до следующей смазки начнётся заново."),

        // ---------- first aid ----------
        Article("bleed", Section.AID, "🩸", "Сильное кровотечение",
            "Кровь течёт струёй или быстро пропитывает повязку. Счёт на минуты.",
            listOf(
                "Сразу сильно прижми рану ладонью через чистую ткань или бинт. Дави прямо на рану.",
                "Не отпуская, наложи тугую давящую повязку. Промокла — клади новый слой сверху, старый не снимай.",
                "Уложи человека, подними раненую конечность выше сердца.",
                "Кровь бьёт из руки или ноги и давление не помогает — жгут выше раны, запиши время наложения.",
                "Звони 112. Не давай пить, укрой от холода, не оставляй одного.",
            ),
            "Это памятка, а не замена курсам первой помощи. При любых сомнениях звони 112."),
        Article("wound", Section.AID, "🧴", "Ссадины и «асфальтовая болезнь»",
            "Упал, содрал кожу. Самая частая травма велосипедиста.",
            listOf(
                "Вымой руки или надень перчатки. Промой рану большим количеством чистой воды, смой песок и грязь.",
                "Обработай антисептиком (хлоргексидин, мирамистин). Йод и зелёнку — только по краям, не в рану.",
                "Закрой стерильной салфеткой или неприлипающей повязкой, закрепи бинтом или пластырем.",
                "Меняй повязку раз в день и когда промокла.",
                "К врачу: рана глубокая или зияет, не удаётся вымыть грязь, через день-два покраснение, отёк, гной, температура. Проверь, когда была прививка от столбняка.",
            )),
        Article("heat", Section.AID, "🥵", "Тепловой удар и перегрев",
            "Жара, подъём, мало пил: головная боль, тошнота, слабость, судороги, кожа горячая.",
            listOf(
                "Остановись, уйди в тень, сними шлем и лишнюю одежду.",
                "Охлаждай: мокрая ткань на голову, шею, подмышки, пах; обмахивай.",
                "Пей небольшими глотками воду или изотоник, если человек в сознании и его не рвёт.",
                "Не продолжай путь в этот день в жару.",
                "Спутанное сознание, человек перестал потеть, температура под 40°, обморок — звони 112 и охлаждай не переставая.",
            )),
        Article("cold", Section.AID, "🥶", "Переохлаждение",
            "Мокрый, ветер, долгий спуск: сильная дрожь, вялость, невнятная речь, неловкие движения.",
            listOf(
                "Укройся от ветра и дождя: палатка, тент, здание.",
                "Сними мокрое, надень сухое, шапку. Заверни в спальник, под низ — коврик.",
                "Дай тёплое сладкое питьё и еду. Алкоголь нельзя.",
                "Грей туловище: тёплая бутылка к груди и подмышкам, тепло другого человека. Не растирай и не суй руки-ноги в горячую воду.",
                "Дрожь прекратилась, а человеку не лучше, сонливость, спутанность — звони 112.",
            )),
        Article("dehydr", Section.AID, "💧", "Обезвоживание",
            "Жажда, тёмная моча, редко ходишь в туалет, головная боль, судороги в ногах.",
            listOf(
                "Остановись в тени и пей понемногу, но часто: полстакана каждые 10–15 минут.",
                "Добавь соли: изотоник, регидрон или щепотка соли с ложкой сахара на пол-литра воды.",
                "Съешь что-нибудь солёное.",
                "Дальше пей по расписанию, не дожидаясь жажды: глоток каждые 15 минут, в жару 0,5–1 л в час.",
                "Рвота, понос, не можешь пить, путается сознание — к врачу или 112.",
            ),
            "Следи за шкалой «Вода» у героя: она примерно про то же."),
        Article("tick", Section.AID, "🕷", "Клещ",
            "Нашёл присосавшегося клеща после травы, леса, ночёвки.",
            listOf(
                "Возьми пинцет или выкручиватель клещей. Захвати клеща как можно ближе к коже.",
                "Тяни плавно вверх, слегка покачивая. Не дави на брюшко, не заливай маслом, не жги.",
                "Обработай место антисептиком, вымой руки.",
                "Запиши дату и место укуса (заметкой в дневнике).",
                "В течение месяца следи: красное пятно, расходящееся кольцом, температура, ломота — к врачу, скажи про клеща.",
            ),
            "Осматривай себя каждый вечер: подмышки, пах, под коленями, за ушами, линия волос."),
        Article("dog", Section.AID, "🐕", "Укус собаки",
            "Укусила собака или другое животное.",
            listOf(
                "Промывай рану проточной водой с мылом не меньше 10–15 минут. Это главное.",
                "Обработай антисептиком, наложи чистую повязку. Сильное кровотечение — давящая повязка.",
                "В тот же день обратись в травмпункт: нужна оценка риска бешенства и столбняка. Прививки от бешенства работают, только если начать вовремя.",
                "Если можно, узнай, чья собака и привита ли она.",
            ),
            "От стаи: слезь с велосипеда, поставь его между собой и собаками, не беги и не смотри в глаза, уходи спокойно."),
        Article("fracture", Section.AID, "🦴", "Подозрение на перелом или вывих",
            "После падения: сильная боль, отёк, неестественное положение, не можешь опереться или пошевелить.",
            listOf(
                "Не вправляй и не проверяй «а так болит?».",
                "Обездвижь в том положении, как есть: шина из палки, насоса, свёрнутого коврика с захватом суставов выше и ниже. Руку — на косынку.",
                "Приложи холод через ткань на 15–20 минут.",
                "Открытая рана — закрой чистой повязкой, не вдавливай.",
                "Удар головой с потерей сознания, боль в шее или спине, онемение — не двигай человека, звони 112.",
            ),
            "Ключица — частая травма велосипедиста: рука на косынке, к врачу в тот же день."),
        Article("sos", Section.AID, "🆘", "Как вызвать помощь",
            "112 работает во всех странах Европы, в Молдове и Румынии, в том числе без сим-карты и с заблокированного телефона.",
            listOf(
                "Скажи, что случилось и сколько пострадавших.",
                "Назови место: координаты с карты в телефоне, ближайшее село, номер дороги и километр.",
                "Отвечай на вопросы и не клади трубку первым.",
                "Нет связи: поднимись выше, выйди на открытое место, отправь SMS — оно проходит при слабом сигнале.",
                "Сигнал бедствия: шесть свистков или вспышек в минуту, минута паузы, повтор.",
            )),

        // ---------- camp ----------
        Article("site", Section.CAMP, "🏕", "Где ставить палатку",
            "Место для дикой ночёвки.",
            listOf(
                "Ищи место за час до темноты, а воду набери заранее.",
                "Ровно, сухо, не в низине и не в русле: туда стекают холодный воздух и дождевая вода.",
                "Посмотри вверх: никаких сухих веток и одиноких высоких деревьев над палаткой.",
                "Не на тропе, не на поле с посевами, не на виду у дороги. Спросить хозяина — нормально и часто кончается ужином.",
                "Вход ставь от ветра. Утром забери весь мусор и не оставляй следов.",
            )),
        Article("tarp", Section.CAMP, "🎪", "Растянуть тент",
            "Навес от дождя и солнца из тента, верёвки и двух опор.",
            listOf(
                "Натяни коньковую верёвку между двумя деревьями на высоте груди: выбленка на одном, регулируемый узел на другом.",
                "Перекинь тент через верёвку, закрепи по коньку схватывающими петлями, чтобы не съезжал.",
                "Растяни углы оттяжками под 45° от тента, колышки вбивай под углом от палатки.",
                "Одну сторону опусти ниже — с наветренной. Сделай уклон, чтобы вода стекала, а не копилась лужей.",
                "Под ветер подтяни оттяжки регулируемыми узлами.",
            ),
            "На каждую оттяжку повесь по палочке-«капельнику»: вода не побежит по верёвке под тент."),
        Article("water", Section.CAMP, "🚰", "Обеззаразить воду",
            "Вода из ручья, колодца, озера, когда нет уверенности.",
            listOf(
                "Мутную воду сначала процеди через ткань и дай отстояться.",
                "Кипячение: довести до бурного кипения и держать минуту (в горах выше 2000 м — три минуты).",
                "Фильтр с порами 0,1–0,2 микрона убирает бактерии и простейших, но не вирусы.",
                "Таблетки (хлор, диоксид хлора): строго по инструкции, обычно ждать 30 минут, в холодной воде дольше.",
                "Бери воду выше по течению от сёл и пастбищ. Колодец во дворе, которым пользуются хозяева, обычно безопасен.",
            )),
        Article("fire", Section.CAMP, "🔥", "Костёр без беды",
            "Развести и потушить костёр.",
            listOf(
                "Сначала узнай, можно ли: в жару и в лесах часто полный запрет. В сомнении — горелка.",
                "Место: старое кострище или голая земля, в 5 м от палатки и деревьев, не на торфе и не на корнях.",
                "Растопка: береста, сухие еловые веточки, щепа; потом ветки толщиной с палец, потом дрова.",
                "Не оставляй без присмотра, держи рядом воду.",
                "Туши водой, размешай угли, залей снова. Готово, когда золу можно тронуть рукой.",
            )),
        Article("storm", Section.CAMP, "⛈", "Гроза в пути",
            "Гром слышен меньше чем через 30 секунд после молнии — гроза ближе 10 км.",
            listOf(
                "Уйди с вершин, гребней, открытых полей и от воды. Спустись ниже.",
                "Не прячься под одиноким деревом, у опор ЛЭП, под навесом на вершине.",
                "Лучшее укрытие — здание или машина. В лесу — среди невысоких деревьев.",
                "Отойди от велосипеда и металлических вещей на 20–30 м.",
                "На открытом месте: присядь на корточки на коврик, ноги вместе, голову пригни. Группе разойтись на несколько метров.",
                "Жди 30 минут после последнего грома.",
            )),
        Article("food", Section.CAMP, "🐻", "Еда и звери ночью",
            "Чтобы ночью в палатку не пришли лисы, собаки, кабаны, а в горах Румынии — медведи.",
            listOf(
                "Не храни еду, мусор, зубную пасту в палатке.",
                "Сложи пахнущее в мешок и подвесь на ветку: 3–4 м над землёй и 1–2 м от ствола. Верёвку перекинь с камнем, закрепи выбленкой и полуштыками.",
                "Готовь и ешь в стороне от палатки.",
                "В медвежьих местах (Карпаты) ночуй в кемпингах и у людей, а не в диком лесу.",
            )),
    )
}

/** Where the knowledge base is open: its first page, a section, the bestiary or one animal. Kept while an entry is being edited. */
sealed class KnowPage {
    object Home : KnowPage()
    class Of(val section: Section) : KnowPage()
    object Book : KnowPage()
    class Animal(val beast: Beast) : KnowPage()
}

/** Full-screen knowledge base: the bestiary and the sections → a page → an article. */
@Composable
fun KnowledgeScreen(state: AppState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var article by remember { mutableStateOf<Article?>(null) }
    fun up() {
        when {
            article != null -> article = null
            Knowledge.page is KnowPage.Animal -> Knowledge.page = KnowPage.Book
            Knowledge.page != KnowPage.Home -> Knowledge.page = KnowPage.Home
            else -> Knowledge.open = false
        }
    }
    BackHandler { up() }

    val a = article
    val page = Knowledge.page
    if (a == null && page == KnowPage.Book) { BestiaryBook(state, ::up) { Knowledge.page = KnowPage.Animal(it) }; return }
    if (a == null && page is KnowPage.Animal) { BeastCard(state, page.beast, ::up) { article = it }; return }
    if (a == null && page is KnowPage.Of && page.section == Section.KNOTS) { KnotsPage(::up) { article = it }; return }
    if (a != null && a.section == Section.KNOTS) { KnotCard(state, a, ::up); return }
    // Every page starts from its top
    val scroll = androidx.compose.runtime.key(page, a) { rememberScrollState() }
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (a == null && page is KnowPage.Of) {
            val s = page.section
            PageHead("${s.emoji} ${s.title}", "${Knowledge.count(s)} из ${Knowledge.total(s)}", ::up)
            Knowledge.all.filter { it.section == s }.forEach { art ->
                Card(Modifier.fillMaxWidth().clickable { article = art }) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(art.emoji, fontSize = 24.sp)
                        Column(Modifier.padding(start = 10.dp).weight(1f)) {
                            Text(art.title, fontWeight = FontWeight.Medium)
                            Text(art.use, fontSize = 12.sp, maxLines = 2, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (art.id in Knowledge.learned) Text("✅", fontSize = 20.sp)
                    }
                }
            }
        } else if (a == null) {
            PageHead("📚 База знаний", onBack = ::up)
            Text("Работает без интернета. Отмечай, что освоил — за это дают достижения.", fontSize = 13.sp)
            BestiaryCard(state) { Knowledge.page = KnowPage.Book }
            Section.entries.forEach { s ->
                Card(Modifier.fillMaxWidth().clickable { Knowledge.page = KnowPage.Of(s) }) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(s.emoji, fontSize = 28.sp)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text(s.title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Text(s.about, fontSize = 13.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("${Knowledge.count(s)} из ${Knowledge.total(s)}  ›", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        } else {
            TextButton(onClick = { article = null }) { Text("← ${a.section.emoji} ${a.section.title}") }
            Text("${a.emoji} ${a.title}", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(a.use, fontSize = 14.sp)
            a.steps.forEachIndexed { i, step ->
                Row {
                    Text("${i + 1}.", fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 8.dp))
                    Text(step, fontSize = 15.sp)
                }
            }
            if (a.tip.isNotBlank()) Text("💡 ${a.tip}", fontSize = 14.sp, color = MaterialTheme.colorScheme.primary)
            val done = a.id in Knowledge.learned
            Button(onClick = {
                Knowledge.toggle(ctx, a.id)
                if (!done) { Sfx.play(Sfx.Kind.ADD); state.bump() }
            }, modifier = Modifier.fillMaxWidth()) {
                Text(if (done) "✅ ${a.section.doneWord} (снять отметку)" else "☐ ${a.section.doneWord} — отметить")
            }
            if (a.section == Section.REPAIR) {
                OutlinedButton(onClick = {
                    scope.launch {
                        state.repaired(a.title)
                        state.message = "🔧 Записал в дневник: ${a.title}"
                        Sfx.play(Sfx.Kind.EQUIP)
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("🔧 Сделал это в пути — записать в дневник") }
            }
        }
    }
}
