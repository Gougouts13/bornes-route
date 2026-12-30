"""Superchargeurs d'Europe (OSM) -> lignes tesla de complement.txt : tesla;lat;lon;nom;ville;points;kW;pays"""
import json, math, re, sys, collections, zipfile, io
base, dest = sys.argv[1], sys.argv[2]
net = lambda s: re.sub(r'[;\r\n\t]+', ' ', s or '').strip()
def dist(a, b): return math.hypot((a[0]-b[0])*111320, (a[1]-b[1])*111320*math.cos(math.radians(a[0])))
# --- pays
P = []
for f in json.load(open(base + '/osm/pays.geojson', encoding='utf-8'))['features']:
    q = f['properties']; g = f['geometry']; iso = q['ISO_A2_EH'] if q['ISO_A2_EH'] != '-99' else q['ISO_A2']
    for poly in (g['coordinates'] if g['type'] == 'MultiPolygon' else [g['coordinates']]):
        r = poly[0]; xs = [c[0] for c in r]; ys = [c[1] for c in r]
        if max(xs) > -26 and min(xs) < 46 and max(ys) > 33 and min(ys) < 72: P.append((iso, q['CONTINENT'], r, min(xs), max(xs), min(ys), max(ys)))
def dedans(x, y, r):
    k = False; j = len(r) - 1
    for i in range(len(r)):
        (xi, yi), (xj, yj) = r[i][:2], r[j][:2]
        if (yi > y) != (yj > y) and x < (xj-xi)*(y-yi)/(yj-yi)+xi: k = not k
        j = i
    return k
def pays(p):
    y, x = p
    for iso, c, r, a, b, d, e in P:
        if a <= x <= b and d <= y <= e and dedans(x, y, r): return iso, c
    m = min(((dist(p, (c[1], c[0])), iso, k) for iso, k, r, a, b, d, e in P if a-1 < x < b+1 and d-1 < y < e+1 for c in r), default=None)
    return (m[1], m[2]) if m and m[0] < 30000 else (None, None)
# --- villes (GeoNames)
V = collections.defaultdict(list)
for l in io.TextIOWrapper(zipfile.ZipFile(base + '/osm/cities5000.zip').open('cities5000.txt'), 'utf-8'):
    c = l.split('\t'); V[(int(float(c[4])*2), int(float(c[5])*2))].append((float(c[4]), float(c[5]), c[1]))
def ville(p):
    a, b = int(p[0]*2), int(p[1]*2)
    m = min(((dist(p, v), v[2]) for i in (-1, 0, 1) for j in (-1, 0, 1) for v in V.get((a+i, b+j), ())), default=None)
    return '' if not m or m[0] > 40000 else m[1] if m[0] < 7000 else ('près d’' if m[1][0] in 'AEIOUYÉÈÎÔ' else 'près de ') + m[1]
# --- tri
ecart = collections.Counter(); K = []
for e in json.load(open(base + '/osm/tesla_eu.json', encoding='utf-8'))['elements']:
    t = e['tags']; c = e.get('center', e); p = (c['lat'], c['lon']); txt = ' '.join(t.get(k, '') for k in ('name', 'brand', 'network', 'operator', 'description')).lower()
    kws = [float(x.replace(',', '.')) for k, v in t.items() if k.endswith('output') for x in re.findall(r'(\d+(?:[.,]\d+)?)\s*kw', v.lower())]
    cap = int(re.sub(r'\D', '', t.get('capacity', '')) or 0)
    if cap > 100: cap = 0                              # puissance saisie à la place du nombre
    kws = [k for k in kws if k <= 500]                 # puissance totale du site, pas d'une borne
    if re.search('wenea|ionity|fastned|enbw|allego', txt): ecart['autre reseau'] += 1; continue
    if t.get('access') in ('private', 'no') or 'destination' in txt: ecart['prive/destination'] += 1; continue
    if kws and max(kws) < 60: ecart['lent'] += 1; continue
    sc = 'supercharger' in txt or 'superchargeur' in txt or t.get('brand:wikidata') == 'Q17089620'
    if not sc and not (kws and max(kws) >= 100) and not (cap >= 6 and t.get('operator', '').startswith('Tesla')): ecart['non identifie'] += 1; continue
    K.append((cap, p, t, max(kws or [250])))
K.sort(key=lambda x: -x[0]); S = []
for cap, p, t, kw in K:
    s = next((s for s in S if dist(p, s[1]) < 300), None)
    if s: s[4] += 1; s[3] = max(s[3], kw); continue
    S.append([cap, p, t, kw, 1])
out = []; cp = collections.Counter()
for cap, p, t, kw, n in S:
    iso, cont = pays(p)
    if cont != 'Europe' and iso not in ('TR', 'CY', 'CN'): ecart['hors Europe ' + str(iso)] += 1; continue
    v = net(t.get('addr:city')) or ville(p); nom = net(t.get('name'))
    nom = re.sub(r'\b(tesla|superchargers?|superchargeurs?|super charger|charging station|ladestation)\b', '', nom, flags=re.I).strip(' -–,:()|')
    nom = re.sub(r', *(Austria|Germany|Deutschland|France|Italy|Italia|Spain|Norway|Sweden|Switzerland|UK|United Kingdom|Netherlands|Belgium|Denmark|Poland)$', '', nom)
    if len(nom) < 3: nom = v or 'Superchargeur'
    adr = ', '.join(x for x in (' '.join(x for x in (net(t.get('addr:street')), net(t.get('addr:housenumber'))) if x), ' '.join(x for x in (net(t.get('addr:postcode')), v) if x)) if x)
    cp[iso] += 1; out.append(f"tesla;{p[0]:.6f};{p[1]:.6f};{nom};{adr};{cap or (n if n > 1 else 0)};{int(kw)};{iso}")
C = [l for l in open(f'{dest}/complement.txt', encoding='utf-8').read().split('\n') if l and not l.startswith('tesla;')]
open(f'{dest}/complement.txt', 'w', encoding='utf-8', newline='\n').write('\n'.join(out + C) + '\n')
print(len(out), len(cp), 'pays', cp.most_common()); print(ecart); print('sans nombre', sum(o.split(';')[5] == '0' for o in out), 'kW', collections.Counter(o.split(';')[6] for o in out).most_common(8))
for o in out[::55]: print(o)
