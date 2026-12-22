"""Serghei's motorcycle packing list -> Kits.kt and translations (motorcycle, bicycle, hiking). Run: python3 tools/kits/kit.py"""
import os, re
F, W, M, S, C, G, B, E = "FOOD", "WATER", "MEDS", "SUPPLY", "CLOTHES", "GEAR", "BIKE", "ELECTRONICS"
# group, [ (ru, en, ro, emoji, cat, qty, unit, kcal per unit, weight g, slot) ]
def it(ru, en, ro, emoji, cat, qty=1, unit="шт", kcal=None, w=None, slot=None):
    return (ru, en, ro, emoji, cat, qty, unit, kcal, w, slot)
KIT = [
 ("Документы в дорогу", "Travel papers", "Acte de drum", [
  it("Паспорт", "Passport", "Pașaport", "🛂", G), it("Страховка", "Insurance", "Asigurare", "📄", G),
  it("Техосмотр", "Vehicle inspection", "Revizie tehnică", "📄", G), it("Грин кард", "Green card", "Carte verde", "📗", G),
  it("Ручка/бумага", "Pen / paper", "Pix / hârtie", "🖊", G)]),
 ("Документы и деньги", "Documents and money", "Documente și bani", [
  it("Техпаспорт", "Vehicle registration", "Talon auto", "📄", G), it("Права", "Driving licence", "Permis de conducere", "🪪", G),
  it("Булетин", "ID card", "Buletin", "🪪", G), it("Карта Viktoriabank", "Viktoriabank card", "Card Viktoriabank", "💳", G),
  it("Карта Moldindconbank", "Moldindconbank card", "Card Moldindconbank", "💳", G),
  it("Наличка MDL", "Cash MDL", "Numerar MDL", "💵", G), it("Наличка RON", "Cash RON", "Numerar RON", "💵", G),
  it("Наличка EUR", "Cash EUR", "Numerar EUR", "💶", G)]),
 ("Под рукой", "At hand", "La îndemână", [
  it("Зажигалка", "Lighter", "Brichetă", "🔥", G, w=20), it("Складной нож Victorinox/паракорд", "Victorinox folding knife / paracord", "Cuțit pliabil Victorinox / paracord", "🔪", G, w=120),
  it("Фонарик", "Torch", "Lanternă", "🔦", G, w=90), it("Туалетная бумага", "Toilet paper", "Hârtie igienică", "🧻", S, w=100),
  it("Влажные салфетки", "Wet wipes", "Șervețele umede", "🧻", S, w=120), it("Перчатки хирургические", "Surgical gloves", "Mănuși chirurgicale", "🧤", S, 2, "пара"),
  it("Строительные перчатки", "Work gloves", "Mănuși de lucru", "🧤", G, 1, "пара", w=80),
  it("Батончик калорийный", "Energy bar", "Baton caloric", "🍫", F, 2, kcal=200, w=50), it("Складной рюкзак", "Folding backpack", "Rucsac pliabil", "🎒", G, w=100)]),
 ("Лагерь", "Camp", "Tabără", [
  it("Стяжки для сумки", "Luggage straps", "Chingi pentru geantă", "🪢", G, 4), it("Палатка", "", "", "⛺", G, w=2000),
  it("Матрас", "Mattress", "Saltea", "🛏", G, w=600), it("Спальник", "", "", "🛌", G, w=1200),
  it("Тент/tarp", "Tarp", "Prelată / tarp", "🎪", G, w=500), it("Гамак", "", "", "🌴", G, w=600)]),
 ("Аптечка", "", "", [
  it("Парацетамол", "Paracetamol", "Paracetamol", "💊", M, 10), it("Аспирин", "Aspirin", "Aspirină", "💊", M, 10),
  it("Ибупрофен", "Ibuprofen", "Ibuprofen", "💊", M, 10), it("Лейкопластыри", "Plasters", "Plasturi", "🩹", M, 10),
  it("Цитрамон", "Citramon", "Citramon", "💊", M, 10), it("Мезим", "Mezim", "Mezim", "💊", M, 10),
  it("Активированный уголь", "Activated charcoal", "Cărbune activ", "💊", M, 10), it("Корвалол", "Corvalol", "Corvalol", "💧", M),
  it("Перекись водорода", "Hydrogen peroxide", "Apă oxigenată", "🧴", M), it("Капли для глаз", "Eye drops", "Picături pentru ochi", "👁", M),
  it("Зелёнка", "Brilliant green", "Zelenka", "🧴", M), it("Йод", "Iodine", "Iod", "🧴", M),
  it("Вата, бинт", "Cotton wool, bandage", "Vată, bandaj", "🩹", M), it("Регидрон", "Rehydron", "Rehidron", "🧂", M, 4), it("Тальк", "Talc", "Talc", "🧴", M)]),
 ("Кухня", "Kitchen", "Bucătărie", [
  it("Вилка/Ложка", "Fork / spoon", "Furculiță / lingură", "🥄", G, w=30), it("Кружка", "", "", "☕", G, w=80), it("Миска", "Bowl", "Castron", "🥣", G, w=80),
  it("Бутылка металл", "Metal bottle", "Sticlă metalică", "🍶", G, w=200), it("Доска для резки", "Cutting board", "Tocător", "🪵", G, w=100),
  it("Газ/Горелка/Переходник", "Gas / stove / adapter", "Gaz / arzător / adaptor", "🔥", G, w=600), it("Нож", "", "", "🔪", G, w=100),
  it("Зажигалка/дубль", "Lighter (spare)", "Brichetă (de rezervă)", "🔥", G, w=20), it("Полотенце", "", "", "🧺", G, w=120),
  it("Гейзерная кофеварка", "Moka pot", "Cafetieră tip geyser", "☕", G, w=350), it("Мусорные пакеты", "Rubbish bags", "Saci de gunoi", "🗑", S, 5)]),
 ("Продукты", "Provisions", "Provizii", [
  it("Соль", "", "", "🧂", F, 50, "г"), it("Перец", "Pepper", "Piper", "🌶", F, 20, "г"), it("Чай", "", "", "🫖", F, 10),
  it("Каша", "Porridge", "Terci", "🥣", F, 300, "г", kcal=3.5), it("Сублимированное мясо", "Freeze-dried meat", "Carne liofilizată", "🥩", F, 2, kcal=250, w=60),
  it("Батончик калорийный/дубль", "Energy bar (spare)", "Baton caloric (rezervă)", "🍫", F, 2, kcal=200, w=50),
  it("Мёд", "", "", "🍯", F, 150, "г", kcal=3.2), it("Кофе", "", "", "☕", F, 10, kcal=5)]),
 ("Гигиена и быт", "Hygiene", "Igienă", [
  it("Спрей против клещей/комаров", "Tick / mosquito spray", "Spray împotriva căpușelor / țânțarilor", "🦟", S, w=100),
  it("Спирали против комаров", "Mosquito coils", "Spirale anti-țânțari", "🌀", S, 5), it("Нитка с иголкой", "Needle and thread", "Ață cu ac", "🧵", G),
  it("Дезодорант", "Deodorant", "Deodorant", "🧴", S), it("Презервативы", "Condoms", "Prezervative", "📦", S, 3),
  it("Беруши", "", "", "👂", G, 2, w=2), it("Зубная щётка", "Toothbrush", "Periuță de dinți", "🪥", G),
  it("Сода пищевая", "Baking soda", "Bicarbonat de sodiu", "🧂", S), it("Мыло/Шампунь/Зубная паста", "Soap / shampoo / toothpaste", "Săpun / șampon / pastă de dinți", "🧼", S)]),
 ("Ремонт", "Repair", "Reparații", [
  it("Холодная сварка", "Cold weld", "Sudură la rece", "🧰", S), it("Эпоксидка 5 мин", "5-minute epoxy", "Rășină epoxidică 5 min", "🧪", S),
  it("Эпоксидка металл", "Metal epoxy", "Rășină epoxidică cu metal", "🧪", S), it("Стяжки!", "Zip ties!", "Coliere de plastic!", "🔗", S, 20),
  it("Армированный скотч", "Reinforced tape", "Bandă adezivă armată", "🎗", S), it("Шнур/паракорд", "Cord / paracord", "Sfoară / paracord", "🪢", G, w=100),
  it("Смазка для цепи", "Chain lube", "Lubrifiant pentru lanț", "🛢", S, w=300), it("Строительные перчатки", "", "", "🧤", G, 1, "пара", w=80),
  it("Мультитул плоскогубцы", "Multitool with pliers", "Multitool cu clește", "🔧", G, w=250),
  it("Крокодилы для прикуривания", "Jump leads", "Cabluri „crocodil” pentru pornire", "🔋", G, w=500)]),
 ("В дорогу", "On the road", "La drum", [
  it("Насос", "", "", "💨", G, w=200), it("Дождевик", "", "", "☔", C, w=400, slot="OUTER"), it("Бахилы", "Overshoes", "Botoși de ploaie", "🥾", C, 1, "пара", w=200, slot="FEET"),
  it("Вода", "", "", "💧", W, 1500, "мл"), it("Повербанк", "Power bank", "Power bank", "🔋", E, w=350), it("Зарядка", "", "", "🔌", E, w=80),
  it("Кабель USBA-TypeC", "USB-A to Type-C cable", "Cablu USB-A la Type-C", "🔌", E, w=30), it("Кабель TypeC-TypeC", "Type-C to Type-C cable", "Cablu Type-C la Type-C", "🔌", E, w=30),
  it("Трос с замком для мото", "Motorcycle cable lock", "Cablu antifurt pentru motocicletă", "🔒", G, w=800),
  it("Чехол для мото", "Motorcycle cover", "Husă pentru motocicletă", "🏍", G, w=900),
  it("Кроссовки/Слипоны", "Trainers / slip-ons", "Adidași / slip-on", "👟", C, 1, "пара", w=600, slot="FEET"),
  it("Перчатки дополнительные", "Spare gloves", "Mănuși de rezervă", "🧤", C, 1, "пара", w=200, slot="HANDS"),
  it("Шлёпанцы", "Flip-flops", "Șlapi", "🩴", C, 1, "пара", w=250, slot="FEET")]),
 ("Сменная одежда", "Spare clothes", "Haine de schimb", [
  it("Носки простые", "Thin socks", "Șosete subțiri", "🧦", C, 3, "пара", w=50, slot="SOCKS"), it("Носки тёплые", "", "", "🧦", C, 2, "пара", w=80, slot="SOCKS"),
  it("Трусы", "", "", "🩲", C, 3, w=60, slot="LEGS"), it("Майки", "Vests", "Maiouri", "🎽", C, 3, w=120, slot="TORSO"),
  it("Штанцы", "Light trousers", "Pantaloni", "👖", C, w=350, slot="LEGS"), it("Полотенце", "", "", "🧺", G, w=120)]),
 ("Экипировка", "Riding gear", "Echipament", [
  it("Штаны/две подкладки", "Trousers / two liners", "Pantaloni / două straturi", "👖", C, w=1800, slot="LEGS"),
  it("Куртка/две подкладки", "Jacket / two liners", "Geacă / două straturi", "🧥", C, w=2500, slot="OUTER"),
  it("Термобельё/верх/низ", "Thermal underwear / top / bottom", "Lenjerie termică / sus / jos", "👕", C, w=350, slot="TORSO"),
  it("Шлем/камера/повербанк", "Helmet / camera / power bank", "Cască / cameră / powerbank", "🪖", C, w=1800, slot="HEAD"),
  it("Балаклава", "Balaclava", "Cagulă", "🥷", C, w=50, slot="HEAD"), it("Перчатки", "", "", "🧤", C, 1, "пара", w=250, slot="HANDS"),
  it("Боты", "Boots", "Bocanci", "🥾", C, 1, "пара", w=1800, slot="FEET"), it("Газовый баллончик", "Pepper spray", "Spray cu gaz", "🧯", G, w=80),
  it("Бафф", "", "", "🧣", C, w=40, slot="HEAD")]),
 ("Еда на день", "Food for the day", "Mâncare pentru o zi", [
  it("Вода", "", "", "💧", W, 1500, "мл"), it("Каша/Хлопья", "Porridge / flakes", "Terci / fulgi", "🥣", F, 200, "г", kcal=3.6),
  it("Бананы", "Bananas", "Banane", "🍌", F, 3, kcal=105, w=120), it("Тунец", "Tuna", "Ton", "🐟", F, 2, kcal=200, w=160),
  it("Мясо", "Meat", "Carne", "🥩", F, 300, "г", kcal=2.0), it("Огурцы", "Cucumbers", "Castraveți", "🥒", F, 3, kcal=15, w=100)]),
]
# ---------- other items (not in the motorcycle list) ----------
EXTRA = [
 it("Подгамачник", "", "", "🧶", G, w=700), it("Одежда для сна, носки, пижама", "Sleeping clothes, socks, pyjamas", "Haine de dormit, ciorapi, pijama", "🩳", C, w=400, slot="TORSO"),
 it("Складной душ", "Folding shower", "Duș pliabil", "🚿", G, w=300), it("Газ/плитка", "Gas / stove", "Gaz / plită", "🔥", G, w=500),
 it("Соль/перец/сахар", "Salt / pepper / sugar", "Sare / piper / zahăr", "🧂", F, 100, "г"), it("Гели", "Gels", "Geluri", "⚡", F, 4, kcal=100, w=40),
 it("Электролиты", "Electrolytes", "Electroliți", "🧂", M, 6), it("Ветровка", "", "", "🧥", C, w=120, slot="OUTER"),
 it("Обувь для кемпинга/города (быстросохнущая)", "Camp / town shoes (fast dry)", "Încălțăminte camping / oraș (fast dry)", "👟", C, 1, "пара", w=500, slot="FEET"),
 it("Фонарь налобный", "", "", "🔦", G, w=90), it("Солнечная панель", "Solar panel", "Panou solar", "🔆", E, w=400),
 it("Пауэрбанки", "Power banks", "Power bank-uri", "🔋", E, 2, w=350), it("Рация", "Walkie-talkie", "Walkie-talkie", "📻", E, w=200),
 it("Светоотражающий жилет", "Reflective vest", "Vestă reflectorizantă", "🦺", C, w=150, slot="OUTER"), it("Аптечка", "", "", "⛑", G, w=250),
 it("Спасательное одеяло", "Emergency blanket", "Folie de supraviețuire", "🥇", G, w=60),
 it("Медстраховка (Приднестровье)", "Medical insurance (Transnistria)", "Asigurare medicală (Transnistria)", "📄", G),
 it("Документы", "", "", "🪪", G), it("Наличка", "Cash", "Numerar", "💵", G),
 it("Фонарик+Доп акум", "Torch + spare battery", "Lanternă + acumulator de rezervă", "🔦", G, w=140),
 it("Тёплая куртка/Пуховик", "Warm jacket / down jacket", "Geacă groasă / de puf", "🧥", C, w=450, slot="OUTER"),
 it("Тушёнка/Тунец/Сублимированное мясо", "Canned meat / tuna / freeze-dried meat", "Conservă de carne / ton / carne liofilizată", "🥫", F, 2, kcal=300, w=200),
 it("Еда в дорогу: Орешки/Батончик калорийный", "Trail food: nuts / energy bar", "Mâncare de drum: nuci / baton caloric", "🥜", F, 3, kcal=200, w=50),
]
EXTRA += [
 it("Скумбрия", "Mackerel", "Macrou", "🐟", F, 2, kcal=400, w=300), it("Лук/Зелень", "Onion / greens", "Ceapă / verdeață", "🧅", F, 300, "г", kcal=0.4),
 it("Помидоры", "Tomatoes", "Roșii", "🍅", F, 4, kcal=25, w=120), it("Баклажаны", "Aubergines", "Vinete", "🍆", F, 3, kcal=60, w=250),
 it("Напитки/Пиво/Вино/Сок", "Drinks / beer / wine / juice", "Băuturi / bere / vin / suc", "🍺", W, 2000, "мл", kcal=0.45),
 it("Кетчуп", "Ketchup", "Ketchup", "🍅", F, 300, "г", kcal=1.0), it("Майонез", "Mayonnaise", "Maioneză", "🥚", F, 200, "г", kcal=6.0),
 it("Горчица", "Mustard", "Muștar", "🌭", F, 100, "г", kcal=1.5), it("Сетка/Шампуры", "Grill grate / skewers", "Grătar / frigărui", "🍢", G, w=800),
 it("Угли/розжиг", "Charcoal / firelighter", "Cărbuni / aprinzător", "🪵", S, w=2500), it("Фольга", "Foil", "Folie de aluminiu", "🧻", S, w=100),
 it("Подстилка на землю", "Ground sheet", "Pătură de pus pe jos", "🧺", G, w=600), it("Тарелки одноразовые", "Disposable plates", "Farfurii de unică folosință", "🍽", S, 10),
 it("Вилки/ложки", "Forks / spoons", "Furculițe / linguri", "🍴", S, 10), it("Стаканы", "Cups", "Pahare", "🥤", S, 10),
 it("Молоко ультрапастеризованное", "UHT milk", "Lapte UHT", "🥛", W, 1000, "мл", kcal=0.6),
]
GROUP_TR = {g: (en, ro) for g, en, ro, _ in KIT if en}
GROUP_TR.update({
 "Отдых": ("Rest", "Odihnă"), "Готовка": ("Cooking", "Pregătirea mâncării"), "Безопасность": ("Safety", "Siguranță"), "На себе": ("On me", "Pe mine"),
 "Велосипед и ремонт": ("Bike and repair", "Bicicletă și reparații"), "Общее": ("General", "General"), "Спальня": ("Sleeping", "Dormit"),
 "Доп": ("Extras", "Extra"), "Еда и напитки": ("Food and drinks", "Mâncare și băuturi"), "Для мангала": ("For the grill", "Pentru grătar"), "Посуда и быт": ("Tableware", "Veselă"), "Аптечка и гигиена": ("First aid and hygiene", "Trusă și igienă"), "В путь": ("For the road", "De drum"),
})
ITEMS = {}
for _, _, _, items in KIT:
    for x in items: ITEMS.setdefault(x[0], x)
for x in EXTRA: ITEMS.setdefault(x[0], x)

def T(*names): return [(n, None) for n in names]
def R(name, qty=1): return [("@" + name, qty)]         # a thing from the built-in Catalog list
# Serghei's TRUE/FALSE marks in the hiking list are ignored on his request: everything is offered the same way.
KITS = {
 "MOTO": [(g, [(x[0], None) for x in items]) for g, _, _, items in KIT],
 "CYCLIST": [
  ("Отдых", T("Палатка", "Матрас", "Спальник", "Тент/tarp", "Подгамачник", "Шлёпанцы", "Одежда для сна, носки, пижама", "Складной душ", "Полотенце")),
  ("Готовка", T("Газ/плитка", "Вилка/Ложка", "Кружка", "Складной рюкзак", "Мусорные пакеты")),
  ("Еда", T("Соль/перец/сахар", "Гели", "Электролиты")),
  ("Одежда", T("Ветровка", "Обувь для кемпинга/города (быстросохнущая)")),
  ("Снаряжение", T("Фонарь налобный", "Солнечная панель", "Пауэрбанки", "Зарядка", "Рация")),
  ("Безопасность", T("Светоотражающий жилет", "Аптечка", "Спасательное одеяло", "Медстраховка (Приднестровье)")),
  ("На себе", R("Шлем") + R("Очки") + R("Перчатки") + R("Велошорты") + R("Джерси") + R("Кроссовки")),
  ("Велосипед и ремонт", R("Бутылка", 2) + R("Велосумка", 2) + R("Смазка цепи") + R("Цепь") + R("Тормозные колодки") + R("Запасная камера", 2)
     + R("Заплатки", 6) + R("Насос") + R("Мультитул") + R("Монтажки", 2) + R("Замок цепи") + R("Стяжки", 10) + R("Фара") + R("Задний фонарь") + R("Велозамок")),
  ("В путь", R("Вода", 1500) + R("Батончик", 4)),
 ],
 "HIKER": [
  ("Общее", T("Документы", "Наличка", "Зажигалка", "Складной нож Victorinox/паракорд", "Фонарик+Доп акум", "Туалетная бумага", "Влажные салфетки", "Вода")),
  ("Спальня", T("Палатка", "Гамак", "Спальник", "Матрас", "Подгамачник", "Тент/tarp")),
  ("Одежда", T("Носки простые", "Носки тёплые", "Трусы", "Майки", "Штанцы", "Бафф", "Тёплая куртка/Пуховик")),
  ("Кухня", T("Кружка", "Миска", "Газ/Горелка/Переходник", "Нож", "Вилка/Ложка", "Мусорные пакеты", "Доска для резки")),
  ("Еда", T("Каша/Хлопья", "Тушёнка/Тунец/Сублимированное мясо", "Соль", "Перец", "Чай", "Кофе", "Еда в дорогу: Орешки/Батончик калорийный", "Мёд")),
  ("Доп", T("Повербанк", "Зарядка", "Кабель USBA-TypeC", "Спрей против клещей/комаров", "Полотенце", "Бутылка металл", "Складной рюкзак", "Шлёпанцы",
     "Спирали против комаров", "Нитка с иголкой", "Дезодорант", "Беруши", "Зубная щётка", "Сода пищевая", "Мыло/Шампунь/Зубная паста", "Дождевик")),
  ("Аптечка и гигиена", T("Аспирин", "Ибупрофен", "Лейкопластыри", "Активированный уголь", "Зелёнка", "Йод", "Вата, бинт", "Тальк")),
 ],
 "BBQ": [
  ("Еда и напитки", T("Мясо", "Скумбрия") + R("Хлеб", 500) + T("Лук/Зелень", "Помидоры", "Баклажаны", "Огурцы") + R("Картошка", 1000) + T("Соль") + R("Масло", 200)
     + T("Напитки/Пиво/Вино/Сок", "Вода", "Кетчуп", "Майонез", "Горчица", "Молоко ультрапастеризованное")),
  ("Для мангала", T("Сетка/Шампуры", "Угли/розжиг", "Зажигалка", "Нож", "Фольга")),
  ("Посуда и быт", T("Подстилка на землю", "Тарелки одноразовые", "Вилки/ложки", "Стаканы", "Мусорные пакеты", "Туалетная бумага")),
 ],
}
root = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
src = os.path.join(root, 'app/src/main/java/md/serghei/tripdiary')
catalog = open(os.path.join(src, 'Catalog.kt'), encoding='utf-8').read()
def num(v): return "null" if v is None else repr(float(v))
out = ['package md.serghei.tripdiary', '', "// Generated by tools/kits/kit.py from Serghei's own packing lists. Edit the lists there.", '',
       'class KitItem(val preset: Preset, val qty: Double)',
       'class KitGroup(val title: String, val items: List<KitItem>)', '',
       'object Kits {',
       '    private fun ref(name: String, qty: Double) = KitItem(Catalog.byName(name)!!, qty)', '',
       '    fun groups(kind: Catalog.Kind): List<KitGroup> = when (kind) {']
for kind in KITS:
    if kind != 'BBQ': out.append(f'        Catalog.Kind.{kind} -> {kind.lower()}')
out += ['    }', '']
for kind, groups in KITS.items():
    out.append(f'    {"" if kind == "BBQ" else "private "}val {kind.lower()}: List<KitGroup> by lazy {{ listOf(')
    for g, items in groups:
        out.append(f'        KitGroup("{g}", listOf(')
        for name, qty in items:
            if name.startswith("@"):
                assert f'"{name[1:]}"' in catalog, name
                out.append(f'            ref("{name[1:]}", {float(qty)}),')
                continue
            ru, en, ro, emoji, cat, q0, unit, kcal, w, slot = ITEMS[name]
            sl = "null" if slot is None else f"EquipSlot.{slot}"
            out.append(f'            KitItem(Preset("{ru}", "{emoji}", ItemCat.{cat}, "{unit}", {num(kcal)}, {num(w)}, {sl}), {float(q0)}),')
        out.append('        )),')
    out.append('    ) }')
out += ['', '    /** Every thing of every kit, for the suggestions of «new thing». */',
        '    val presets: List<Preset> by lazy { (moto + cyclist + hiker + bbq).flatMap { g -> g.items.map { it.preset } }.distinctBy { it.name } }', '}', '']
open(os.path.join(src, 'Kits.kt'), 'w', encoding='utf-8').write("\n".join(out))
# translations for the keys that tools/i18n/extract.py has numbered and nobody has translated yet
tr = dict(GROUP_TR)
for ru, en, ro, *_ in ITEMS.values():
    if en: tr[ru] = (en, ro)
keys = {}
for line in open(os.path.join(root, 'tools/i18n/keys.tsv'), encoding='utf-8'):
    i, k = line.rstrip("\n").split("\t", 1); keys[k] = int(i)
done = set()
for f in os.listdir(os.path.join(root, 'tools/i18n')):
    if re.fullmatch(r'tr\d+\.txt', f) and f != 'tr25.txt':
        for l in open(os.path.join(root, 'tools/i18n', f), encoding='utf-8'):
            if '|' in l: done.add(int(l.split('|')[0]))
lines = [f"{keys[k]} | {en} | {ro}" for k, (en, ro) in tr.items() if k in keys and keys[k] not in done]
open(os.path.join(root, 'tools/i18n/tr25.txt'), 'w', encoding='utf-8').write("\n".join(sorted(lines, key=lambda l: int(l.split(' ')[0]))) + "\n")
print(len(lines), "translations; not extracted yet:", len([k for k in tr if k not in keys]))
