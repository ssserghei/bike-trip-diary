"""Joins keys.tsv with the hand-written translations (tr*.txt: id | en | ro) into the app asset."""
import glob, os, re, sys
here = os.path.dirname(os.path.abspath(__file__))
keys = {}
for line in open(os.path.join(here, 'keys.tsv'), encoding='utf-8'):
    n, k = line.rstrip('\n').split('\t', 1); keys[int(n)] = k
tr = {}
for f in sorted(glob.glob(os.path.join(here, 'tr*.txt'))):
    for line in open(f, encoding='utf-8'):
        if not line.strip(): continue
        parts = [p.strip() for p in line.rstrip('\n').split(' | ')]
        if len(parts) != 3: sys.exit(f'bad line in {f}: {line}')
        tr[int(parts[0])] = parts[1:]
# These files hold the Russian text itself instead of an id, so branches that add keys do not clash.
# A key may be written without the spaces around it: they are put back below.
ids = {k: n for n, k in keys.items()}
bare = {k.strip(' '): n for n, k in keys.items()}
for name in ('maps.tsv', 'bag-chat.tsv', 'search.tsv', 'food-follow.tsv', 'bag-stop.tsv', 'beasts.tsv', 'chat-media.tsv', 'places.tsv', 'near-link.tsv', 'party-join.tsv', 'player.tsv', 'knots.tsv', 'excel.tsv'):
    for line in open(os.path.join(here, name), encoding='utf-8'):
        if not line.strip(): continue
        ru, en, ro = line.rstrip('\n').split('\t')
        n = ids.get(ru) or bare.get(ru.strip(' '))
        if n is None: sys.exit(f'{name}: no such key: {ru}')
        tr[n] = [en, ro]
bad = 0; out = []
for n, k in keys.items():
    if n not in tr: continue
    lead = k[:len(k) - len(k.lstrip(' '))]
    body = k.strip(' ')
    tail = ''
    while body.endswith('\\n'): body = body[:-2]; tail = '\\n' + tail
    trail_sp = k[len(k.rstrip(' ')):] if not tail else ''
    row = [k]
    for t in tr[n]:
        while t.endswith('\\n'): t = t[:-2].rstrip()
        lead_nl = ''
        if body.startswith('\\n') and not t.startswith('\\n'): lead_nl = '\\n'
        if t.count('{}') != k.count('{}'):
            print('placeholders differ:', n, k, '=>', t); bad += 1
        row.append(lead + lead_nl + t + tail + trail_sp)
    out.append('\t'.join(row))
missing = [n for n in keys if n not in tr]
print(len(out), 'translated;', len(missing), 'left in Russian:', missing[:80])
if bad: sys.exit(1)
dst = os.path.join(here, '../../app/src/main/assets'); os.makedirs(dst, exist_ok=True)
open(os.path.join(dst, 'i18n.tsv'), 'w', encoding='utf-8').write('\n'.join(out) + '\n')
