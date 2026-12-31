"""Télécharge les sources utiles aux bornes Lidl d'Europe : telecharger.py <dossier>
OpenStreetMap (toute l'Europe) et registres officiels allemand et néerlandais."""
import gzip, json, os, re, sys, time, urllib.parse, urllib.request
base = sys.argv[1]; os.makedirs(base, exist_ok=True)
UA = {'User-Agent': 'BornesRoute-donnees/1.5 (+https://github.com/Gougouts13/bornes-route)'}
def lire(url, data=None, delai=600):
    return urllib.request.urlopen(urllib.request.Request(url, data, UA), timeout=delai).read()
# Registres officiels : facultatifs, un site en panne ne bloque pas le reste.
def registre(nom, f):
    try: b = f(); open(f'{base}/{nom}', 'wb').write(b); print(nom, len(b), flush=True)
    except Exception as e: print('REGISTRE ABSENT', nom, repr(e)[:300], flush=True)
def allemagne():
    p = lire('https://www.bundesnetzagentur.de/DE/Fachthemen/ElektrizitaetundGas/E-Mobilitaet/start.html').decode('utf-8', 'replace')
    u = re.findall(r'https?://[^"\' ]+Ladesaeulenregister[^"\' ]*\.csv[^"\' ]*', p)
    print('allemagne', u); return lire(u[0].replace('&amp;', '&'))
registre('allemagne.csv', allemagne)
registre('paysbas.json', lambda: gzip.decompress(lire('https://opendata.ndw.nu/charging_point_locations_ocpi.json.gz')))
HOTES = ('https://overpass-api.de', 'https://overpass.private.coffee')
# L'Europe par morceaux (sud, ouest, nord, est) : une requête entière dépasse souvent le temps permis.
ZONES = ['34,-25,44,3', '34,3,44,20', '34,20,44,45', '44,-25,49,5', '44,5,49,12', '44,12,49,45', '49,-25,52,-1', '49,-1,51,7', '51,-1,54,7', '49,7,51,12', '51,7,54,12',
         '49,12,54,45', '52,-25,60,-1', '54,-1,60,14', '54,14,71.5,45', '60,-25,71.5,14']
LIDL = 'nwr[shop=supermarket]["brand:wikidata"="Q151954"]'
Q = {
    'lidl_bornes': ('nwr[amenity=charging_station][~"^(brand|operator|network|name)$"~"lidl",i];out center tags;', True),
    # Bornes du parking d'un magasin Lidl, même si leur fiche ne nomme que l'exploitant. Facultatif.
    'lidl_magasins': (LIDL + ';out center tags;', False),
    'lidl_proches': (LIDL + '->.m;nwr[amenity=charging_station](around.m:70);out center tags;', False),
}
for nom, (q, requis) in Q.items():
    E = {}; rates = 0; t0 = time.time()
    for z in ZONES:
        if not requis and time.time() - t0 > 420: rates += 1; continue   # facultatif : on n'attend pas plus
        for essai in range(8 if requis else 4):
            hote = HOTES[essai % 2]
            try:
                d = json.loads(lire(hote + '/api/interpreter', urllib.parse.urlencode({'data': f'[out:json][timeout:90][bbox:{z}];{q}'}).encode(), 100))
                if d.get('remark'): raise ValueError(d['remark'])
                for e in d['elements']: E[e['type'], e['id']] = e
                break
            except Exception as e: print(nom, z, hote, repr(e)[:200], flush=True); time.sleep(8)
        else:
            rates += 1; print('ZONE MANQUANTE', nom, z, flush=True)
            if requis: sys.exit(f'{nom} : OpenStreetMap ne répond pas')
        time.sleep(2)
    json.dump(list(E.values()), open(f'{base}/{nom}.json', 'w', encoding='utf-8'), ensure_ascii=False)
    print(nom, len(E), 'zones manquantes', rates, round(time.time() - t0), 's', flush=True)
