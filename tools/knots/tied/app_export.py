"""Draws the knots tied Serghei's way into the app, with the labels in three languages.
python3 app_export.py <dst> [knot ...] → <knot>_<step>.webp, <knot>_<step>_en.webp, <knot>_<step>_ro.webp (needs numpy, pillow)."""
import os, sys
from concurrent.futures import ProcessPoolExecutor
from multiprocessing import get_context
from PIL import ImageDraw, ImageFont
from rope import picture
B = '/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf'
WORDS = {  # label on the picture: English, Romanian
    'ходовой': ('free end', 'capăt liber'), 'коренной': ('long end', 'capăt lung'), 'петелька\nсверху': ('small loop\non top', 'ochiul mic\ndeasupra'),
    'держи': ('hold', 'ține'), 'тяни на себя': ('pull to you', 'trage spre tine'), 'тяни': ('pull', 'trage'), 'дёрни': ('tug', 'smucește'),
    '← ходовой\nвнутри петли': ('← free end\ninside the loop', '← capătul liber\nîn buclă'), 'ходовой\nторчит': ('free end\nsticks out', 'capătul\niese în afară'),
    'бантик': ('bow', 'fundă'), 'держи бантик': ('hold the bow', 'ține funda'), '← бантик\nвнутри петли': ('← bow inside\nthe loop', '← funda\nîn buclă'),
    'сначала\nослабь': ('loosen\nfirst', 'întâi\nslăbește'), 'тяни коренной': ('pull the long end', 'trage capătul lung'),
    'длинный\nбантик': ('long\nbow', 'fundă\nlungă'), 'длинный\nходовой': ('long\nfree end', 'capăt liber\nlung'),
    'ещё раз': ('once more', 'încă o dată'), 'от дерева': ('from the tree', 'dinspre copac'), 'ушко': ('eye', 'ochi'), 'узел тугой': ('knot is tight', 'nod strâns'),
    'штык': ('hitch', 'semiochi'), 'два витка': ('two turns', 'două ture'), 'плотно': ('snug', 'strâns'), 'всё сидит\nплотно': ('all sits\nsnug', 'totul e\nstrâns'),
    'опора': ('post', 'stâlp'), 'ты здесь ↓': ('you are here ↓', 'ești aici ↓')}
LANG = ['ru', 'en', 'ro']; now = 'ru'; plain = ImageDraw.ImageDraw.text
def text(self, xy, t, *a, **k): return plain(self, xy, t if now == 'ru' or t not in WORDS else WORDS[t][LANG.index(now) - 1], *a, **k)
ImageDraw.ImageDraw.text = text
def here(d, XY, f):   # the person ties at the lower edge of the picture
    W, H = d.im.size; d.text((W - W // 50, H - H // 40), 'ты здесь ↓', font=ImageFont.truetype(B, W // 30), fill=(90, 105, 80), anchor='rs')
def frames(name):
    if name == 'bowline': import key_sheet as m; return m.frames(), range(7)
    if name == 'slipbowline': import slip_sheet as m; return m.frames(), range(7)
    if name == 'siberian': import pist_sheet as m; return m.frames(), (4, 5, 6)
    if name == 'kalmyk':
        import his_sheet as m
        F = [dict(f) for f in m.F]; [f.update(box=(82, 95, 324, 243)) for f in F[:4]]; F[4]['box'] = (26, 22, 358, 268.5); return F, ()
    import trucker_sheets as m
    D = m.build(); a = name == 'trucker'
    return [{**dict(box=m.BOX, size=m.SIZE, bg=m.ground if a else m.top, poles=[m.T] if a else []), **q} for q in (m.f_a if a else m.f_b)(D)], range(7)
def draw(j):
    global now
    name, i, now = j; F, H = SET[name]; f = dict(F[i], size=(800, 600)); f['extra'] = list(f.get('extra', ())) + ([here] if i in H else [])
    picture(**f).save(f'{DST}/{name}_{i + 1}{"" if now == "ru" else "_" + now}.webp', quality=80, method=6)
if __name__ == '__main__':
    DST = sys.argv[1]; SET = {k: frames(k) for k in sys.argv[2:] or ('bowline', 'slipbowline', 'siberian', 'kalmyk', 'trucker', 'truckerpull')}
    with ProcessPoolExecutor(4, get_context('fork')) as p: list(p.map(draw, [(k, i, l) for k, (F, _) in SET.items() for i in range(len(F)) for l in LANG]))
