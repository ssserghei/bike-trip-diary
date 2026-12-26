import sys, openpyxl
op, path, *a = sys.argv[1:]
w = openpyxl.load_workbook(path); s = w.worksheets[0]
key = {str(s.cell(1, c).value): c for c in range(1, s.max_column + 1) if s.cell(1, c).value}
rows = [r for r in range(6, s.max_row + 1) if s.cell(r, key['name']).value]
def row(n): return next((r for r in rows if s.cell(r, key['name']).value == n), None)
lay = [k for k in key if k.startswith('@')]
if op == 'show':
    print('@@X', path, len(rows), 'things, sheets', w.sheetnames)
    for n in a:
        r = row(n); print('@@X', n, None if r is None else {k: s.cell(r, c).value for k, c in key.items() if s.cell(r, c).value is not None and k != 'name'})
else:
    if op == 'set':
        v = a[2]
        try: v = float(v)
        except ValueError: pass
        s.cell(row(a[0]), key[a[1]]).value = v
    elif op == 'add': r = rows[-1] + 1; s.cell(r, key['name']).value = a[0]; s.cell(r, key[lay[0]]).value = float(a[1])
    elif op == 'del': s.delete_rows(row(a[0]))
    elif op == 'cut': s.delete_rows(rows[3], len(rows))
    w.save(path)
