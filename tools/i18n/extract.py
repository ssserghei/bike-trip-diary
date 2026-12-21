"""Collects Russian string literals from the Kotlin sources into keys.tsv (id, key).
Interpolations ($x, ${...}) and format specs (%d, %.1f, %s) become {} in the key."""
import re, glob, sys, os
SRC = os.path.join(os.path.dirname(__file__), '../../app/src/main/java/md/serghei/tripdiary')
CYR = re.compile('[а-яА-ЯёЁ]')
FMT = re.compile(r'%[-+0-9.,]*[dsf]')

def parse_string(s, i, out):
    """s[i] is the opening quote. Returns (key, next index)."""
    i += 1; key = []
    while i < len(s):
        c = s[i]
        if c == '\\':
            n = s[i+1]
            key.append({'n': '\n', 't': '\t', '"': '"', '\\': '\\', '$': '$'}.get(n, n)); i += 2
        elif c == '"':
            k = FMT.sub('{}', ''.join(key))
            if CYR.search(k): out.append(k)
            return i + 1
        elif c == '$' and s[i+1] == '{':
            i = parse_code(s, i + 2, out, True); key.append('{}')
        elif c == '$' and (s[i+1].isalpha() or s[i+1] == '_'):
            j = i + 1
            while s[j].isalnum() or s[j] == '_': j += 1
            key.append('{}'); i = j
        else:
            key.append(c); i += 1
    return i

def parse_code(s, i, out, inner):
    depth = 0
    while i < len(s):
        c = s[i]
        if s.startswith('"""', i):
            i = s.index('"""', i + 3) + 3
        elif c == '"': i = parse_string(s, i, out)
        elif c == "'":
            i += 3 if s[i+1] == '\\' else 2
            i = s.index("'", i - 1) + 1
        elif s.startswith('//', i): i = s.index('\n', i)
        elif s.startswith('/*', i): i = s.index('*/', i) + 2
        elif c == '{': depth += 1; i += 1
        elif c == '}':
            if inner and depth == 0: return i + 1
            depth -= 1; i += 1
        else: i += 1
    return i

# Ids of keys already in keys.tsv never change (the translations refer to them); new keys are appended
path = os.path.join(os.path.dirname(__file__), 'keys.tsv')
keys = []
if os.path.exists(path):
    for line in open(path, encoding='utf-8'):
        keys.append(line.rstrip('\n').split('\t', 1)[1].replace('\\n', '\n'))
old = len(keys)
for f in sorted(glob.glob(SRC + '/*.kt')):
    if f.endswith('I18n.kt'): continue
    out = []; parse_code(open(f).read() + '\n', 0, out, False)
    for k in out:
        if k not in keys: keys.append(k)
with open(path, 'w', encoding='utf-8') as w:
    for n, k in enumerate(keys):
        w.write(str(n) + '\t' + k.replace('\n', '\\n') + '\n')
print(len(keys), 'keys,', len(keys) - old, 'new')
