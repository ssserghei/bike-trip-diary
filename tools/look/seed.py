"""SQL with made-up data for screenshots on an emulator."""
import time, math
now = int(time.time() * 1000); H = 3600_000; M = 60_000
o = []
def q(v): return 'NULL' if v is None else "'" + v.replace("'", "''") + "'" if isinstance(v, str) else str(v)
def ins(t, **k): o.append(f"INSERT INTO {t}({','.join(k)}) VALUES({','.join(map(q, k.values()))});")
def track(tid, name, kind, n, t0):
    pts = [(47.01 + i * 0.0021, 28.86 + 0.02 * math.sin(i / 25)) for i in range(n)]
    ins('tracks', id=tid, name=name, kind=kind, created=now, point_count=n, length_m=n * 245.0)
    for i, (a, b) in enumerate(pts):
        ins('points', track_id=tid, seq=i, seg=0, lat=a, lon=b, ele=100 + 60 * math.sin(i / 15), time=0 if t0 is None else t0 + i * 40_000)
track(1, 'Кишинёв — Сороки', 'PLAN', 400, None)
track(2, 'Трек за сегодня', 'DONE', 90, now - 90 * 40_000)
E = [('FOOD', 'Плацинда с творогом', 620, None, 'Садова', 25, .5), ('SPRING', 'Родник', None, None, 'у дороги', None, .8), ('WATER', 'Вода', None, 500, '', None, 1),
     ('NOTE', 'Вид на Днестр', None, None, '', None, 1.2), ('EXPENSE', 'Продукты', None, None, 'Кишинёв', 86, 1.4), ('SUPPLY', 'Крем от солнца', None, None, '', None, 1.5),
     ('CAMP', 'Дикая палатка', None, None, 'у озера', None, 24), ('FOOD', 'Гречка с тушёнкой', 780, None, '', None, 25), ('WATER', 'Вода', None, 750, '', None, 26)]
for t, n, k, w, p, c, h in E:
    ins('entries', time=int(now - h * H), lat=47.05, lon=28.87, type=t, title=n, kcal=k, water=w, place=p, price=c, qty=1 if t == 'SUPPLY' else None)
for t, n, i in [('SPRING', 'Колодец', 110), ('DANGER', 'Собаки', 130), ('SHOP', 'Linella', 150), ('CAMP', 'Кемпинг у озера', 200), ('SPRING', 'Колонка', 230), ('SHOP', 'Рынок', 260)]:
    ins('entries', time=now, lat=47.01 + i * 0.0021, lon=28.863 + 0.02 * math.sin(i / 25), type=t, title=n, imported=1, track_id=1)
I = [('FOOD', 'Батончик', '🍫', 'шт', 6, 210, 50), ('FOOD', 'Орехи', '🥜', 'г', 300, 6, None), ('FOOD', 'Крупа', '🍚', 'г', 500, 3.4, None), ('FOOD', 'Сыр', '🧀', 'г', 200, 3.5, None),
     ('FOOD', 'Мёд', '🍯', 'г', 250, 3, None), ('FOOD', 'Лапша', '🍝', 'пачка', 4, 350, 90), ('WATER', 'Вода', '💧', 'мл', 1500, None, None), ('MEDS', 'Пластырь', '🩹', 'шт', 10, None, 1),
     ('MEDS', 'Обезболивающее', '💊', 'шт', 8, None, 1), ('SUPPLY', 'Крем от солнца', '🧴', 'мл', 60, None, None), ('SUPPLY', 'Электролит', '🧂', 'шт', 5, None, 5)]
G = [('CLOTHES', 'Дождевик', '🧥', 88), ('CLOTHES', 'Перчатки', '🧤', 76), ('CLOTHES', 'Шорты', '🩳', 81), ('GEAR', 'Палатка', '⛺', 90), ('GEAR', 'Спальник', '🛏', 85), ('GEAR', 'Коврик', '🧘', 78),
     ('GEAR', 'Горелка', '🍳', 95), ('GEAR', 'Ложка', '🥄', 100), ('GEAR', 'Нож', '🔪', 97), ('BIKE', 'Мультитул', '🔧', 93), ('BIKE', 'Камера', '🛞', 100), ('BIKE', 'Насос', '🧰', 89),
     ('ELECTRONICS', 'Пауэрбанк', '🔋', 80), ('ELECTRONICS', 'Фонарь', '🔦', 64)]
W = [('Кепка', '🧢', 'HEAD', 90, 'CLOTHES'), ('Футболка', '👕', 'TORSO', 60, 'CLOTHES'), ('Велошорты', '🩳', 'LEGS', 81, 'CLOTHES'), ('Носки', '🧦', 'SOCKS', 30, 'CLOTHES'),
     ('Кроссовки', '👟', 'FEET', 70, 'CLOTHES'), ('Цепь', '⛓', 'BIKE', 34, 'BIKE')]
n = 0
def item(**k):
    global n; n += 1
    ins('items', id=n, kind='CYCLIST', **k); ins('bag_items', bag='CYCLIST', item_id=n)
def move(q): ins('moves', item_id=n, time=now - H, delta=q, kind='add')
for c, a, e, u, k, kc, w in I: item(name=a, cat=c, emoji=e, unit=u, kcal_per=kc, weight_g=w); move(k)
for c, a, e, s in G: item(name=a, cat=c, emoji=e, unit='шт', weight_g=300, condition=s); move(1)
for a, e, sl, s, c in W: item(name=a, cat=c, emoji=e, unit='шт', weight_g=200, condition=s, slot=sl, equipped_since=now - H); move(1)
print('BEGIN;'); print('\n'.join(o)); print('COMMIT;')
