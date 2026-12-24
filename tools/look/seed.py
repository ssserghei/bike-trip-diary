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
print('BEGIN;'); print('\n'.join(o)); print('COMMIT;')
