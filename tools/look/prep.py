"""in: the country's places -> /tmp/in.txt; out: /tmp/out.tsv -> /tmp/Romania.find; route: SQL of the long route"""
import sqlite3, sys, glob, re, zipfile, time
if sys.argv[1] == 'in':
    s = sqlite3.connect(glob.glob('/tmp/poi/*.poi')[0])
    cols = [r[1] for r in s.execute('PRAGMA table_info(poi_index)')]
    pt = "i.lat,i.lon" if 'lat' in cols else "(i.minLat+i.maxLat)/2,(i.minLon+i.maxLon)/2"
    with open('/tmp/in.txt', 'w') as f:
        for d, a, b in s.execute(f"SELECT d.data,{pt} FROM poi_data d JOIN poi_index i ON i.id=d.id"):
            f.write(f"{a}\x01{b}\x01{(d or '')}".replace('\n', ' ').replace('\r', '\x02') + '\n')
elif sys.argv[1] == 'out':
    d = sqlite3.connect('/tmp/Romania.find'); d.execute("CREATE TABLE p (kind TEXT, sub TEXT, name TEXT, ru TEXT, k TEXT, lat REAL, lon REAL, area TEXT, rank INTEGER)")
    d.executemany("INSERT INTO p VALUES(?,?,?,?,?,?,?,?,?)", [r for r in (l.rstrip('\n').split('\t') for l in open('/tmp/out.tsv')) if len(r) == 9])
    d.execute("CREATE INDEX p_kind ON p (kind, lat)"); d.commit(); print(d.execute("SELECT count(*) FROM p").fetchone())
else:
    s = zipfile.ZipFile('tools/look/route.kmz').read('doc.kml').decode()
    c = re.search(r'<coordinates>(.*?)</coordinates>', s, re.S)[1].split()
    print("BEGIN; DELETE FROM tracks; DELETE FROM points; DELETE FROM entries WHERE imported=1;")
    print(f"INSERT INTO tracks(id,name,kind,created,point_count,length_m) VALUES(9,'Via Maior','PLAN',{int(time.time()*1000)},{len(c)},1397000);")
    for i, x in enumerate(c):
        v = x.split(','); print(f"INSERT INTO points VALUES(9,{i},0,{v[1]},{v[0]},0,0);")
    print("COMMIT;")
