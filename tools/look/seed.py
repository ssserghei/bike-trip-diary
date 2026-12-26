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
item('FOOD', 'Пирожок', '🥟', 'шт'); move(6)
ins('entries', id=900, time=int(now - 0.4 * H), lat=47.05, lon=28.87, type='FOOD', title='Пирожок', place='из рюкзака')
ins('moves', item_id=n, time=int(now - 0.4 * H), delta=-2, kind='use', entry_id=900)
# Eaten past the bag the old way: the source «Угостили» once got into the name itself; a soup without calories
ins('entries', time=int(now - 26 * H), lat=47.05, lon=28.87, type='FOOD', sub='Находка', title='Угостили', kcal=300, place='нашёл по пути')
ins('entries', time=int(now - 25 * H), lat=47.05, lon=28.87, type='FOOD', sub='Находка', title='Помидор', kcal=20, place='нашёл по пути')
ins('entries', time=int(now - 24 * H), lat=47.05, lon=28.87, type='FOOD', sub='Угостили', title='Плацинда', kcal=400)
ins('entries', time=int(now - 3 * H), lat=47.05, lon=28.87, type='FOOD', title='Суп в столовой')

# ---- Places along a route, as an older build left them: hotels and guest houses all under the tent
import sqlite3, os
ROUTE = [(47.62,25.70),(47.585,25.62),(47.53,25.55),(47.49,25.47),(47.45,25.40),(47.43,25.32),(47.38,25.34),(47.345,25.36),(47.33,25.30),(47.33,25.20),(47.325,25.13)]
o.append("DELETE FROM tracks; DELETE FROM points; UPDATE entries SET lat=47.47+id%4*0.01, lon=25.36-id%3*0.02;")
ins('entries', time=now-H, lat=47.40, lon=25.45, type='BEAST', sub='Аист', title='Аист')
rp = [(a[0]+(b[0]-a[0])*k/20, a[1]+(b[1]-a[1])*k/20) for a, b in zip(ROUTE, ROUTE[1:]) for k in range(20)]
ins('tracks', id=3, name='Via Transilvanica', kind='PLAN', created=now, point_count=len(rp), length_m=78000)
for i, (a, b) in enumerate(rp): ins('points', track_id=3, seq=i, seg=0, lat=a, lon=b, ele=800, time=0)
db = sqlite3.connect(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'region.find'))
for sub, name, a, b in db.execute("SELECT sub,name,lat,lon FROM p WHERE kind IN ('SLEEP','WATER','SHOP') AND sub<>'Приют в горах'").fetchall():
    if min(math.hypot((a-y)*110540, (b-x)*75300) for y, x in rp) > 2000: continue
    t = 'CAMP' if sub in ('Отель', 'Гостевой дом', 'Кемпинг') else 'SHOP' if sub in ('Магазин', 'Рынок') else 'SPRING'
    ins('entries', time=now, lat=a, lon=b, type=t, sub=sub, title=name or sub, place='OSM', imported=1, track_id=3)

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
t_some = msg(now - 10 * M, me, 'Привал через 2 км у моста')
msg(now - 1 * M, me, 'Кто-нибудь видит Иона?')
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
    print(xml({'chat': json.dumps(chat, ensure_ascii=False), 'acks': json.dumps(acks), 'unread': 2, 'share_loc': True}))
else:
    print('BEGIN;'); print('\n'.join(o)); print('COMMIT;')

