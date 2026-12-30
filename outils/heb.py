"""hebergements.txt : hébergements OSM à moins de 250 m d'une borne lente (nom, type, téléphone, site).
complement.txt : + bornes d'hébergements connues d'OSM (l'extracteur écarte les doublons)."""
import csv, json, math, re, sys, collections
csv.field_size_limit(10**9)
base, dest = sys.argv[1], sys.argv[2]
net = lambda s: re.sub(r'[;\r\n\t]+', ' ', s or '').strip()
load = lambda n: json.load(open(f'{base}/osm/{n}.json', encoding='utf-8'))['elements']
def pos(e): c = e.get('center', e); return c['lat'], c['lon']
def dist(a, b): return math.hypot((a[0]-b[0])*111320, (a[1]-b[1])*111320*math.cos(math.radians(a[0])))
G = lambda p: (int(p[0]*200), int(p[1]*200))          # mailles d'environ 500 m
def autour(g, p):
    a, b = G(p); return [x for i in (-1, 0, 1) for j in (-1, 0, 1) for x in g.get((a+i, b+j), ())]
L = []
for n in ('hotels', 'camp', 'gites'):
    for e in load(n):
        t = e['tags']; k = {'hotel': 'hotel', 'motel': 'hotel', 'camp_site': 'camping'}.get(t['tourism'], 'autre')
        w = t.get('website') or t.get('contact:website') or ''
        if w and not re.match(r'https?://', w): w = 'https://' + w
        tel = (t.get('phone') or t.get('contact:phone') or '').split(';')[0]
        L.append((pos(e), k, net(t['name']), net(tel), net(w)[:200], net(t.get('addr:city'))))
lg = collections.defaultdict(list)
for x in L: lg[G(x[0])].append(x)
garde = {}; lents = collections.defaultdict(list)
with open(f'{base}/irve/irve.csv', encoding='utf-8-sig', newline='') as f:
    for r in csv.DictReader(f):
        try: kw = float(r['puissance_nominale']); p = (float(r['consolidated_latitude']), float(r['consolidated_longitude']))
        except ValueError: continue
        if kw <= 50 or 1000 < kw <= 50000:
            if p not in lents[G(p)]:
                lents[G(p)].append(p)
                for x in autour(lg, p):
                    if dist(p, x[0]) < 250: garde[x] = 1
NOM = re.compile(r'h[oô]tel(?! de ville)|camping|g[iî]te|auberges?\b|logis h', re.I)
out = []
for e in load('clients'):
    t = e['tags']; p = pos(e); txt = ' '.join(t.get(k, '') for k in ('name', 'network', 'operator', 'brand'))
    if re.search(r'lidl|leclerc|supercharger|carrefour|auchan|intermarch|renault|peugeot|super u|hyper u', txt, re.I) or t.get('access') in ('private', 'no') or t.get('bicycle') == 'yes' and t.get('motorcar') != 'yes': continue
    kws = [float(x.replace(',', '.')) for k, v in t.items() if k.endswith('output') for x in re.findall(r'(\d+(?:[.,]\d+)?)\s*kw', v.lower())]
    if kws and min(kws) > 50: continue
    v = sorted((dist(p, x[0]), x) for x in autour(lg, p)); h = v[0][1] if v and v[0][0] < (200 if re.search('destination', txt, re.I) or NOM.search(txt) else 60) else None
    if not h and not NOM.search(t.get('name', '')): continue
    cap = re.sub(r'\D', '', t.get('capacity', '')) or '0'
    kw = int(max([k for k in kws if k <= 50] or [0]))
    nom = h[2] if h else net(t['name'])
    out.append(('hotel', *p, nom, h[5] if h else '', cap, kw, h[1] if h else ('camping' if 'camping' in nom.lower() else 'hotel'), h[3] if h else '', h[4] if h else ''))
with open(f'{dest}/hebergements.txt', 'w', encoding='utf-8', newline='\n') as f:
    for (la, lo), k, n, tel, w, v in garde: f.write(f'{la:.5f};{lo:.5f};{k};{n};{tel};{w}\n')
C = [l for l in open(f'{dest}/complement.txt', encoding='utf-8').read().split('\n') if l and not l.startswith('hotel;')]
with open(f'{dest}/complement.txt', 'w', encoding='utf-8', newline='\n') as f:
    for l in C: f.write(l + '\n')
    for o in out: f.write(f'{o[0]};{o[1]:.6f};{o[2]:.6f};' + ';'.join(map(str, o[3:])) + '\n')
print('OSM', len(L), 'gardes', len(garde), 'bornes OSM hebergement', len(out), collections.Counter(o[7] for o in out))
for o in out[::25]: print(o)
