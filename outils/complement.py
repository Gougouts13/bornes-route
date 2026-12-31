"""Produit complement.txt : sites Tesla et Leclerc connus d'OpenStreetMap.
L'extracteur n'ajoute que ceux absents de la base nationale."""
import json, re, sys
base, dest = sys.argv[1], sys.argv[2]
net = lambda s: re.sub(r'[;\r\n]+', ' ', s or '').strip()
E = json.load(open(f'{base}/osm/bornes.json', encoding='utf-8'))['elements']
out = []
for e in E:
    t = e['tags']; c = e.get('center', e)
    if t.get('access') in ('private', 'no'): continue
    txt = ' '.join(t.get(k, '') for k in ('name', 'brand', 'operator', 'network')).lower()
    cap = re.sub(r'\D', '', t.get('capacity', '')) or '0'
    ville = net(t.get('addr:city'))
    kws = [float(x.replace(',', '.')) for k, v in t.items() if k.startswith('socket:type2_combo') and k.endswith('output') for x in re.findall(r'(\d+(?:[.,]\d+)?)\s*kw', v.lower())]
    if 'supercharger' in txt and 'destination' not in txt:
        out.append(('tesla', c['lat'], c['lon'], net(t.get('name') or 'Superchargeur Tesla'), ville, cap, int(max(kws or [250]))))
    elif 'leclerc' in (t.get('brand', '') + t.get('operator', '') + t.get('network', '')).lower():
        ok = [k for k in kws if 100 <= k <= 175]
        if ok:
            n = re.sub(r'\D', '', t.get('socket:type2_combo', '')) or '0'
            out.append(('autres', c['lat'], c['lon'], net(t.get('name') or 'E.Leclerc'), ville, n, int(max(ok))))
with open(f'{dest}/complement.txt', 'w', encoding='utf-8', newline='\n') as f:
    for b, la, lo, n, v, cap, kw in out: f.write(f'{b};{la:.6f};{lo:.6f};{n};{v};{cap};{kw}\n')
print(len(out)); [print(o) for o in out if o[0] == 'autres']
