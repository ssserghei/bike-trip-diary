"""Saves the test table (app/build/table.xlsx) with other programs after one edit, for TableFileTest.filesSavedByOtherPrograms,
and checks that LibreOffice counts the totals as the app does. Run: gradlew testDebugUnitTest, this file, gradlew testDebugUnitTest --rerun-tasks."""
import openpyxl, os, subprocess, sys
b = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../../app/build'); o = b + '/other'; os.makedirs(o, exist_ok=True)
def lo(src, dst):
    subprocess.run(['soffice', '--headless', '--convert-to', 'xlsx:Calc MS Excel 2007 XML', '--outdir', b + '/lo', src], check=True, capture_output=True)
    os.replace(b + '/lo/' + os.path.basename(src), dst)
w = openpyxl.load_workbook(b + '/table.xlsx'); s = w.worksheets[0]
s['H6'] = 4; w.create_sheet('Мой лист')['A1'] = 'моё'; w.save(o + '/openpyxl.xlsx')
lo(o + '/openpyxl.xlsx', o + '/libre.xlsx')
bad = 0
for f in ('table', 'table2', 'table3'):
    lo(f'{b}/{f}.xlsx', f'{b}/{f}-lo.xlsx')
    a, c = (openpyxl.load_workbook(p, data_only=True) for p in (f'{b}/{f}.xlsx', f'{b}/{f}-lo.xlsx'))
    for n in range(2):
        for r in a.worksheets[n].iter_rows():
            for x in r:
                y = c.worksheets[n][x.coordinate].value
                if isinstance(x.value, (int, float)) and (not isinstance(y, (int, float)) or abs(x.value - y) > 1e-6): bad += 1; print(f, n, x.coordinate, x.value, y)
print('differences:', bad); sys.exit(bad > 0)
