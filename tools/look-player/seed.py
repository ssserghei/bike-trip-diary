"""A database exactly as build 65 left it (schema v10), with made-up data: the new build must upgrade it.
It holds what went wrong for the owner: stocks below zero, an ended thing, gear thrown away but still listed."""
import time, math
now = int(time.time() * 1000); H = 3600_000; D = 24 * H
o = ["""CREATE TABLE entries(id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER NOT NULL, lat REAL, lon REAL, type TEXT NOT NULL,
 sub TEXT NOT NULL DEFAULT '', title TEXT NOT NULL DEFAULT '', kcal INTEGER, water INTEGER, place TEXT NOT NULL DEFAULT '',
 note TEXT NOT NULL DEFAULT '', photos TEXT NOT NULL DEFAULT '', imported INTEGER NOT NULL DEFAULT 0, track_id INTEGER,
 price REAL, currency TEXT NOT NULL DEFAULT 'MDL', qty REAL);""",
"""CREATE TABLE tracks(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, kind TEXT NOT NULL, visible INTEGER NOT NULL DEFAULT 1,
 created INTEGER NOT NULL, point_count INTEGER NOT NULL, length_m REAL NOT NULL);""",
"CREATE TABLE points(track_id INTEGER NOT NULL, seq INTEGER NOT NULL, seg INTEGER NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL, ele REAL NOT NULL, time INTEGER NOT NULL);",
"CREATE INDEX points_track ON points(track_id, seq);",
"CREATE TABLE sensors(time INTEGER NOT NULL, kind TEXT NOT NULL, value REAL NOT NULL);",
"CREATE INDEX sensors_time ON sensors(kind, time);",
"CREATE INDEX entries_time ON entries(time);",
"""CREATE TABLE items(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, cat TEXT NOT NULL, emoji TEXT NOT NULL, unit TEXT NOT NULL,
 kcal_per REAL, weight_g REAL, condition INTEGER NOT NULL DEFAULT 100, note TEXT NOT NULL DEFAULT '', archived INTEGER NOT NULL DEFAULT 0);""",
"""CREATE TABLE moves(id INTEGER PRIMARY KEY AUTOINCREMENT, item_id INTEGER NOT NULL, time INTEGER NOT NULL, delta REAL NOT NULL,
 kind TEXT NOT NULL, lat REAL, lon REAL, note TEXT NOT NULL DEFAULT '', entry_id INTEGER);""",
"CREATE INDEX moves_time ON moves(time);",
"ALTER TABLE items ADD COLUMN slot TEXT;", "ALTER TABLE items ADD COLUMN wear_mode TEXT NOT NULL DEFAULT 'NONE';", "ALTER TABLE items ADD COLUMN life REAL;",
"ALTER TABLE items ADD COLUMN expires INTEGER;", "ALTER TABLE items ADD COLUMN equipped_since INTEGER;",
"ALTER TABLE items ADD COLUMN used_h REAL NOT NULL DEFAULT 0;", "ALTER TABLE items ADD COLUMN used_km REAL NOT NULL DEFAULT 0;",
"ALTER TABLE items ADD COLUMN fresh_life REAL;", "ALTER TABLE items ADD COLUMN fresh_mark REAL NOT NULL DEFAULT 0;", "ALTER TABLE items ADD COLUMN fresh_at INTEGER;",
"ALTER TABLE items ADD COLUMN kind TEXT NOT NULL DEFAULT 'CYCLIST';",
"CREATE TABLE bag_items(bag TEXT NOT NULL, item_id INTEGER NOT NULL, PRIMARY KEY(bag, item_id));",
"ALTER TABLE bag_items ADD COLUMN qty REAL;",
"PRAGMA user_version = 10;"]
def q(v): return 'NULL' if v is None else "'" + v.replace("'", "''") + "'" if isinstance(v, str) else str(v)
def ins(t, **k): o.append(f"INSERT INTO {t}({','.join(k)}) VALUES({','.join(map(q, k.values()))});")
def track(tid, name, kind, n, t0):
    pts = [(47.01 + i * 0.0021, 28.86 + 0.02 * math.sin(i / 25)) for i in range(n)]
    ins('tracks', id=tid, name=name, kind=kind, created=now, point_count=n, length_m=n * 245.0)
    for i, (a, b) in enumerate(pts):
        ins('points', track_id=tid, seq=i, seg=0, lat=a, lon=b, ele=100 + 60 * math.sin(i / 15), time=0 if t0 is None else t0 + i * 40_000)
track(1, 'Кишинёв — Сороки', 'PLAN', 400, None)
track(2, 'Трек за сегодня', 'DONE', 90, now - 90 * 40_000)
for t, n, k, w, p, c, h in [('FOOD', 'Плацинда с творогом', 620, None, 'Садова', 25, .5), ('SPRING', 'Родник', None, None, 'у дороги', None, .8),
                            ('WATER', 'Вода', None, 500, '', None, 1), ('NOTE', 'Вид на Днестр', None, None, '', None, 1.2)]:
    ins('entries', time=int(now - h * H), lat=47.05, lon=28.87, type=t, title=n, kcal=k, water=w, place=p, price=c)
BAG = 'HIKER'
n = 0
def item(cat, name, emoji, unit, kcal=None, w=None, cond=100, limit=None, **k):
    global n; n += 1
    ins('items', id=n, kind=BAG, name=name, cat=cat, emoji=emoji, unit=unit, kcal_per=kcal, weight_g=w, condition=cond, **k)
    ins('bag_items', bag=BAG, item_id=n, qty=limit)
def move(delta, kind='add', days=2.0): ins('moves', item_id=n, time=int(now - days * D), delta=delta, kind=kind)
# What the owner saw: water and buckwheat below zero, tea that ran out, coffee cut to 5 of 10, cookies partly eaten
item('WATER', 'Вода', '💧', 'мл'); move(1500); move(-3000, 'use', 1)
item('FOOD', 'Гречка', '🍚', 'кг', 3400); move(1.0); move(-2.0, 'use', 1)
item('WATER', 'Чай', '🍵', 'мл'); move(10); move(-10, 'use', 1)
item('WATER', 'Кофе', '☕', 'шт', limit=5); move(10)
item('FOOD', 'Печенье', '🍪', 'шт', 90, 20); move(6); move(-2, 'use', 1)
item('FOOD', 'Орехи', '🥜', 'г', 6); move(300)
item('FOOD', 'Батончик', '🍫', 'шт', 210, 50); move(4)
item('FOOD', 'Сыр', '🧀', 'г', 3.5); move(200)
item('WATER', 'Вода в бутылке', '🚰', 'мл'); move(1000)
item('MEDS', 'Пластырь', '🩹', 'шт', None, 1); move(10)
item('MEDS', 'Обезболивающее', '💊', 'шт', None, 1); move(8)
item('SUPPLY', 'Соль', '🧂', 'г'); move(50)
item('SUPPLY', 'Крем от солнца', '🧴', 'мл'); move(60)
# Gear thrown away in build 65 stays as a cell with nothing behind it
item('CLOTHES', 'Трусы', '🩲', 'шт', None, 60, 12); move(1); move(-1, 'lose', 1)
item('CLOTHES', 'Дождевик', '🧥', 'шт', None, 300, 88); move(1)
item('CLOTHES', 'Носки', '🧦', 'пара', None, 60, 70); move(3)
for name, emoji, cond in [('Палатка', '⛺', 90), ('Спальник', '🛏', 85), ('Коврик', '🧘', 78), ('Горелка', '🍳', 95), ('Ложка', '🥄', 100), ('Нож', '🔪', 97), ('Котелок', '🥘', 92)]:
    item('GEAR', name, emoji, 'шт', None, 300, cond); move(1)
for name, emoji, cond in [('Пауэрбанк', '🔋', 80), ('Фонарь', '🔦', 64)]:
    item('ELECTRONICS', name, emoji, 'шт', None, 200, cond); move(1)
item('CLOTHES', 'Кепка', '🧢', 'шт', None, 80, 90, slot='HEAD', equipped_since=now - H); move(1)
# Build 68. Pies without calories of their own: two were eaten today and went to the diary without calories,
# so the satiety bar did not move. The upgrade has to give that entry its guess (2 × 250, marked «≈»)
item('FOOD', 'Пирожок', '🥟', 'шт'); move(6, days=0.5)
ins('entries', id=900, time=int(now - 0.4 * H), lat=47.05, lon=28.87, type='FOOD', title='Пирожок', place='из рюкзака')
ins('moves', item_id=n, time=int(now - 0.4 * H), delta=-2, kind='use', entry_id=900)
# Eaten past the bag the old way: the source «Угостили» once got into the name itself; a soup without calories
ins('entries', time=int(now - 26 * H), lat=47.05, lon=28.87, type='FOOD', sub='Находка', title='Угостили', kcal=300, place='нашёл по пути')
ins('entries', time=int(now - 25 * H), lat=47.05, lon=28.87, type='FOOD', sub='Находка', title='Помидор', kcal=20, place='нашёл по пути')
ins('entries', time=int(now - 24 * H), lat=47.05, lon=28.87, type='FOOD', sub='Угостили', title='Плацинда', kcal=400)
ins('entries', time=int(now - 3 * H), lat=47.05, lon=28.87, type='FOOD', title='Суп в столовой')

# Build 69. Kitchen, sleeping, hygiene and papers still lie in «Снаряжение» and «Расходники», as an older build left
# them: the upgrade has to sort them into the new sections (a rope and the salt stay where they are)
for name, emoji in [('Кружка', '☕'), ('Гамак', '🌴'), ('Зубная щётка', '🪥'), ('Полотенце', '🧺'), ('Паспорт', '📕'), ('Деньги', '💶'), ('Верёвка', '🪢')]:
    item('GEAR', name, emoji, 'шт', None, 100, 95); move(1)
item('SUPPLY', 'Туалетная бумага', '🧻', 'шт', None, 100); move(2)
item('SUPPLY', 'Газовый баллон', '🔥', 'г'); move(230)
item('SUPPLY', 'Мыло', '🧼', 'шт', None, 50); move(1)
# Food and clothes on their way out: the name and the look have to follow the state
item('FOOD', 'Яблоко', '🍎', 'шт', 80, 180, fresh_life=240, fresh_mark=200, fresh_at=now); move(3)      # гнилое
item('FOOD', 'Хлеб', '🍞', 'шт', 1200, 500, fresh_life=96, fresh_mark=45, fresh_at=now); move(1)        # чёрствый
item('FOOD', 'Лаваш', '🫓', 'шт', 700, 250, fresh_life=96, fresh_mark=80, fresh_at=now); move(2)        # заплесневелый
item('FOOD', 'Банан', '🍌', 'шт', 100, 150, fresh_life=120, fresh_mark=60, fresh_at=now); move(2)       # подвявший
item('CLOTHES', 'Футболка', '👕', 'шт', None, 150, 100, fresh_life=24, used_h=14); move(1)              # несвежая
item('CLOTHES', 'Термоноски', '🧦', 'пара', None, 80, 100, fresh_life=16, used_h=14, wear_mode='KM', life=1000, used_km=650); move(1)   # вонючие дырявые
item('CLOTHES', 'Шорты', '🩳', 'шт', None, 200, 100, wear_mode='KM', life=1000, used_km=450); move(1)   # протёртые

# ---- A made-up party: companions on the map and a chat, as the app keeps them in its settings files
import sys, json, hashlib
from xml.sax.saxutils import escape
def pid(secret): return hashlib.sha256(('id:' + secret).encode()).digest()[:8].hex()
ME = 'me-secret-0001'; me = pid(ME)
M = 60_000
def mate(name, avatar, secret, lat=None, lon=None, seen=0, near=None):
    d = {'repo': '', 'name': name, 'avatar': avatar, 'secret': secret, 'seen': seen, 'nearAt': 0}
    if lat is not None: d.update(lat=lat, lon=lon)
    if near: d.update(nearAt=near[2], nearLat=near[0], nearLon=near[1])
    return d
mates = [
    mate('Ана Быстрая', '🚴‍♀️', 's-ana', 47.2011, 28.8570, now - 2 * M),
    mate('Гергий, ХранительПалатки', '🧙', 's-gerg', 47.2150, 28.8750, now - 2 * H),
    mate('Ион Велосипедист', '🏍', 's-ion', 47.1990, 28.8600, now - 40 * M),
    mate('Оля', '🥾', 's-olya', 47.19910, 28.85700, now - 1 * M),
    mate('Дан', '🧝', 's-dan', 47.19912, 28.85703, now - 3 * M),
    mate('Нина', '🦊', 's-nina', 47.19908, 28.85696, now - 1 * M),
    mate('Петя', '🐻', 's-petya', 47.19911, 28.85690, now - 5 * M),
    mate('Вика', '🧗‍♀️', 's-vika', 47.4500, 28.6000, now - 20 * M),
    mate('Раду', '🧙‍♀️', 's-radu', near=(47.2006, 28.8552, now - 3 * H)),
]
P = {m['name'].split()[0].strip(','): pid(m['secret']) for m in mates}
def msg(t, frm, text, to='', name='', gift=None):
    d = {'id': f'{t}-{len(chat)}', 'from': frm, 'fromName': name, 'to': to, 'text': text, 'time': t}
    if gift: d['gift'] = dict(gift, id=d['id'], time=t)
    chat.append(d); return t
chat = []
y = now - 26 * H
msg(y, P['Ана'], 'Завтра выходим в 8, не проспите', name='Ана Быстрая')
t_all = msg(y + 2 * M, me, 'Буду. Палатку беру я')
msg(y + 15 * M, 'sys', '👋 🧙 Гергий, ХранительПалатки в отряде')
msg(now - 3 * H, 'sys', '✏️ Ана Быстрая: отряд теперь называется «Поход на Днестр»')
msg(now - 2 * H, P['Гергий'], 'Я у родника, вода есть', name='Гергий')
msg(now - 2 * H + M, P['Гергий'], '📍 47.21500, 28.87500', name='Гергий')
msg(now - 50 * M, P['Ана'], 'Захватишь мне батончик?', to=me, name='Ана Быстрая')
msg(now - 45 * M, me, 'Да, отправляю', to=P['Ана'])
msg(now - 40 * M, P['Ана'], 'Держи взамен', name='Ана Быстрая', gift={'to': '', 'from': 'p:' + P['Ана'], 'fromName': 'Ана Быстрая',
    'name': 'Печенье', 'cat': 'FOOD', 'emoji': '🍪', 'unit': 'шт', 'kcalPer': 90, 'weightG': 20, 'qty': 2})
# A thing handed over by a phone with an older build: no section of the new kind in it, only «Снаряжение».
# Taken, it has to land in «Кухня» by its name
msg(now - 30 * M, P['Гергий'], 'Миска лишняя, забирай', name='Гергий', gift={'to': '', 'from': 'p:' + P['Гергий'], 'fromName': 'Гергий',
    'name': 'Миска', 'cat': 'GEAR', 'emoji': '🥣', 'unit': 'шт', 'kcalPer': None, 'weightG': 120, 'qty': 1})
import base64
KEY = base64.b64encode(bytes(range(32))).decode()
def media(t, frm, text, m, to='', name='', re=None, id=None):
    msg(t, frm, text, to=to, name=name); d = chat[-1]
    d['media'] = dict(m, key=KEY)
    if id: d['id'] = id
    if re: d['re'] = re
PV = open(sys.path[0] + '/pv.txt').read()
PIC = {'k': 'p', 'b': 245000, 'w': 1280, 'h': 823, 'pv': PV}
WV = '1246845735792468642135797531'
media(now - 20 * M, P['Ана'], 'мост смыло, идите выше по течению', dict(PIC, lat=47.215, lon=28.875), name='Ана Быстрая', id='seed-photo')
msg(now - 18 * M, me, 'спасибо, обойдём'); chat[-1]['re'] = {'id': 'seed-photo', 'n': 'Ана Быстрая', 't': '📷 Фото · мост смыло, идите выше по течению'}
media(now - 15 * M, P['Гергий'], '', {'k': 'v', 'b': 26000, 's': 12, 'wv': WV}, name='Гергий', id='seed-voice')
media(now - 12 * M, P['Ана'], 'вид с перевала', PIC, name='Ана Быстрая', id='seed-coming')
t_some = msg(now - 10 * M, me, 'Привал через 2 км у моста')
likes = {'seed-photo': {P['Гергий']: '👍', P['Оля']: '👍', P['Дан']: '😮'}, 'seed-voice': {P['Ана']: '❤️'}, chat[-1]['id']: {P['Ана']: '👍'}}
acks = {P['Ана']: t_some + 1, P['Гергий']: t_all + 1, P['Ион']: t_all + 1}

def xml(d):
    r = ['<?xml version="1.0" encoding="utf-8"?>', '<map>']
    for k, v in d.items():
        if isinstance(v, bool): r.append(f'<boolean name="{k}" value="{str(v).lower()}" />')
        elif isinstance(v, int): r.append(f'<{"long" if abs(v) > 2**31 else "int"} name="{k}" value="{v}" />')
        elif isinstance(v, (set, frozenset)): r.append(f'<set name="{k}">' + ''.join(f'<string>{escape(x)}</string>' for x in sorted(v)) + '</set>')
        else: r.append(f'<string name="{k}">{escape(v)}</string>')
    return '\n'.join(r + ['</map>'])

what = sys.argv[1] if len(sys.argv) > 1 else 'sql'
if what == 'party':
    print(xml({'mates': json.dumps(mates, ensure_ascii=False), 'secret': ME, 'title': 'Поход на Днестр', 'near': False,
               'confirmed': {pid(m['secret']) for m in mates}}))
elif what == 'squad':
    print(xml({'chat': json.dumps(chat, ensure_ascii=False), 'acks': json.dumps(acks), 'unread': 2, 'likes': json.dumps(likes, ensure_ascii=False), 'share_loc': True}))
else:
    print('BEGIN;'); print('\n'.join(o)); print('COMMIT;')

