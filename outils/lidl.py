"""Bornes Lidl d'Europe -> lignes lidl de complement.txt : lidl.py <sources> <assets> <pays.geojson> <rg_cities1000.csv>
lidl;lat;lon;nom;adresse;points;puissance:nombre/…;pays;exploitant;CCS(0|1);source
Les registres officiels allemand et néerlandais passent avant OpenStreetMap. L'extracteur écarte les sites français déjà dans la base nationale."""
import collections, csv, json, math, re, sys
base, dest, fpays, fvilles = sys.argv[1:5]
net = lambda s: re.sub(r'[;\s]+', ' ', s or '').strip()
def dist(a, b): return math.hypot((a[0]-b[0])*111320, (a[1]-b[1])*111320*math.cos(math.radians(a[0])))
def grille(l, pas):
    g = collections.defaultdict(list)
    for x in l: g[int(x[0][0]//pas), int(x[0][1]//pas)].append(x)
    return g
def autour(g, p, pas):
    a, b = int(p[0]//pas), int(p[1]//pas); return [x for i in (-1, 0, 1) for j in (-1, 0, 1) for x in g.get((a+i, b+j), ())]
# --- pays et villes
P = []
for f in json.load(open(fpays, encoding='utf-8'))['features']:
    q = f['properties']; g = f['geometry']; iso = q['ISO_A2_EH'] if q['ISO_A2_EH'] != '-99' else q['ISO_A2']
    for poly in (g['coordinates'] if g['type'] == 'MultiPolygon' else [g['coordinates']]):
        r = poly[0]; xs = [c[0] for c in r]; ys = [c[1] for c in r]
        if max(xs) > -26 and min(xs) < 46 and max(ys) > 33 and min(ys) < 72: P.append((iso, r, min(xs), max(xs), min(ys), max(ys)))
def dedans(x, y, r):
    k = False; j = len(r) - 1
    for i in range(len(r)):
        (xi, yi), (xj, yj) = r[i][:2], r[j][:2]
        if (yi > y) != (yj > y) and x < (xj-xi)*(y-yi)/(yj-yi)+xi: k = not k
        j = i
    return k
def pays(p):
    y, x = p
    for iso, r, a, b, d, e in P:
        if a <= x <= b and d <= y <= e and dedans(x, y, r): return iso
    m = min(((dist(p, (c[1], c[0])), iso) for iso, r, a, b, d, e in P if a-1 < x < b+1 and d-1 < y < e+1 for c in r), default=(1e9, ''))
    return m[1] if m[0] < 30000 else ''
V = grille([((float(r['lat']), float(r['lon'])), r['name']) for r in csv.DictReader(open(fvilles, encoding='utf-8'))], .2)
def ville(p):
    m = min(((dist(p, v[0]), v[1]) for v in autour(V, p, .2)), default=None)
    return m[1] if m and m[0] < 8000 else ''
# --- fiches : (position, {kW: nombre}, nom, adresse, ville, exploitant, ccs, source)
F = []; ecart = collections.Counter()
nombre = lambda s: float(s.replace(',', '.'))
# Une clé publique coupée laisse parfois un guillemet ouvert : on le referme pour ne pas avaler la ligne suivante.
lignes = [l + '"' if l.count('"') % 2 else l for l in open(f'{base}/allemagne_lidl.csv', encoding='utf-8').read().split('\n')]
for r in csv.DictReader(lignes, delimiter=';'):
    if 'lidl' not in (r['Betreiber'] + r['Anzeigename (Karte)'] + r['Standortbezeichnung']).lower() or r['Status'] != 'In Betrieb': ecart['DE hors Lidl'] += 1; continue
    k = collections.Counter(); ccs = False
    for i in range(1, 7):
        if r[f'Steckertypen{i}']:
            w = [nombre(x) for x in re.findall(r'\d+(?:[.,]\d+)?', r[f'Nennleistung Stecker{i}'] or '')]
            k[round(max(w or [0]))] += 1; ccs |= 'Combo' in r[f'Steckertypen{i}']
    manque = int(r['Anzahl Ladepunkte'] or 0) - sum(k.values())
    if manque > 0: k[0] += manque
    F.append(((nombre(r['Breitengrad']), nombre(r['Längengrad'])), k, '', net(f"{r['Straße']} {r['Hausnummer']}, {r['Postleitzahl']} {r['Ort']}"), net(r['Ort']),
              'Lidl' if 'lidl' in r['Betreiber'].lower() else net(r['Betreiber']), ccs, 'Bundesnetzagentur (registre allemand)'))
for s in json.load(open(f'{base}/paysbas_lidl.json', encoding='utf-8')):
    k = collections.Counter(); ccs = False
    for e in s.get('evses') or []:
        if e.get('status') == 'REMOVED': continue
        k[round(max((c.get('max_electric_power') or c.get('max_voltage', 0) * c.get('max_amperage', 0) * (3 if c.get('power_type') == 'AC_3_PHASE' else 1) for c in e['connectors']), default=0) / 1000)] += 1
        ccs |= any('COMBO' in c['standard'] for c in e['connectors'])
    if not k: continue
    F.append(((float(s['coordinates']['latitude']), float(s['coordinates']['longitude'])), k, '', net(f"{s.get('address') or ''}, {s.get('postal_code') or ''} {s.get('city') or ''}").strip(' ,'), net(s.get('city')),
              net((s.get('operator') or {}).get('name')) or 'Lidl', ccs, 'NDW (registre néerlandais)'))
officiels = len(F)
def osm(e, exploitant=None):
    t = e['tags']; c = e.get('center', e); p = (c['lat'], c['lon'])
    if t.get('access') in ('private', 'no') or t.get('bicycle') in ('yes', 'designated') and t.get('motorcar') != 'yes' and not any(k.startswith('socket:type2') for k in t): ecart['privé ou vélo'] += 1; return
    k = collections.Counter()
    sortes = [x for x in ('type2_combo', 'type2', 'type2_cable') if t.get('socket:' + x, 'no') not in ('no', '0')] or [x for x in ('chademo',) if t.get('socket:' + x, 'no') not in ('no', '0')]
    for x in sortes:
        o = t.get(f'socket:{x}:output', '').lower().replace(',', '.')
        w = [float(v) / (1 if u in ('kw', 'kva') or float(v) < 1000 else 1000) for v, u in re.findall(r'(\d+(?:\.\d+)?)\s*(kw|kva|w)?', o)]
        w = [v for v in w if 2 <= v <= 400]
        n = re.sub(r'\D', '', t['socket:' + x]) or '0'
        k[round(max(w or [0]))] += int(n) if int(n) < 50 else 0
    if not k:
        n = int(re.sub(r'\D', '', t.get('capacity', '')) or 0); k[0] = n if n < 50 else 0
    v = net(t.get('addr:city')); rue = net(f"{t.get('addr:street', '')} {t.get('addr:housenumber', '')}")
    F.append((p, k, net(t.get('name:en') or t.get('name')), ', '.join(x for x in (rue, net(f"{t.get('addr:postcode', '')} {v}")) if x), v, exploitant or net(t.get('operator') or t.get('brand')) or 'Lidl', 'type2_combo' in sortes, 'OSM'))
B = json.load(open(f'{base}/lidl_bornes.json', encoding='utf-8')); vus = {(e['type'], e['id']) for e in B}
for e in B: osm(e)
for e in json.load(open(f'{base}/lidl_proches.json', encoding='utf-8')):
    if (e['type'], e['id']) in vus: continue
    t = e['tags']; qui = ' '.join(t.get(x, '') for x in ('operator', 'brand', 'network', 'name')).strip()
    if '*LDL*' in t.get('ref:EU:EVSE', '') or '-LDL-' in t.get('ref:EU:EVSE', ''): osm(e, 'Lidl'); ecart['+ référence Lidl'] += 1
    # Au pied d'un magasin et sans aucun nom : retenue, mais la fiche le dit. Autre enseigne nommée : écartée.
    elif not qui: osm(e, 'Non déclaré (borne au pied du magasin Lidl)'); ecart['+ anonyme au pied du magasin'] += 1
    elif re.search(r'pod ?point', qui, re.I): osm(e, 'Pod Point'); ecart['+ Pod Point'] += 1
    else: ecart['autre réseau près du magasin'] += 1
# --- un site par magasin : les fiches à moins de 200 m, la source officielle d'abord
S = []; g = collections.defaultdict(list)
for i, (p, k, nom, adr, v, op, ccs, src) in enumerate(F):
    a, b = int(p[0]//.005), int(p[1]//.005)
    s = next((s for x in range(-1, 2) for y in range(-1, 2) for s in g.get((a+x, b+y), ()) if dist(p, s['p']) < 200), None)
    if s:
        if s['src'] == src:                                # même source : autres bornes du même parking
            if not op.startswith('Non déclaré') or s['op'].startswith('Non déclaré'): s['k'].update(k); s['ccs'] |= ccs
        s['adr'] = s['adr'] or adr; s['v'] = s['v'] or v; continue
    s = dict(p=p, k=collections.Counter(k), nom=nom, adr=adr, v=v, op=op, ccs=ccs, src=src)
    for w in k: s['k'][w] = k[w]
    S.append(s); g[a, b].append(s)
out = []; cp = collections.Counter()
for s in S:
    iso = pays(s['p'])
    if len(iso) != 2: ecart['pays inconnu'] += 1; continue
    if iso == 'FR' and s['op'].startswith('Non déclaré'): ecart['FR anonyme : la base nationale suffit'] += 1; continue
    if iso == 'RU': iso = 'EE'                             # Narva, sur la frontière : Lidl n'est pas présent en Russie
    v = s['v'] or ville(s['p'])
    k = {w: n for w, n in s['k'].items()}
    if len(k) > 1 and not k.get(0): k.pop(0, None)
    nom = s['nom'] if re.search('lidl', s['nom'], re.I) and len(s['nom']) > 6 and not re.search('gmbh|kwh|station|charg|stiftung', s['nom'], re.I) else ('Lidl ' + (v or s['adr'])).strip()
    adr = s['adr'] or v
    cp[iso] += 1
    out.append(f"lidl;{s['p'][0]:.6f};{s['p'][1]:.6f};{nom};{adr};{sum(k.values())};{'/'.join(f'{w}:{n}' for w, n in sorted(k.items()))};{iso};{s['op']};{int(s['ccs'])};{s['src']}")
C = [l for l in open(f'{dest}/complement.txt', encoding='utf-8').read().split('\n') if l and not l.startswith('lidl;')]
open(f'{dest}/complement.txt', 'w', encoding='utf-8', newline='\n').write('\n'.join(C + out) + '\n')
print('fiches', len(F), 'dont officielles', officiels, '-> sites', len(out)); print(len(cp), 'pays', cp.most_common()); print(ecart)
print('puissance non déclarée', sum(o.split(';')[6].startswith('0:') and '/' not in o.split(';')[6] for o in out)); print(collections.Counter(w.split(':')[0] for o in out for w in o.split(';')[6].split('/')).most_common(25))
for o in out[::190]: print(o)
