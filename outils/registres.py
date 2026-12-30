"""Réduit les registres officiels à leurs lignes Lidl : registres.py <dossier>"""
import csv, io, json, os, sys
base = sys.argv[1]
def reduire(entree, sortie, f):
    if not os.path.exists(f'{base}/{entree}'): return
    with open(f'{base}/{sortie}', 'w', encoding='utf-8') as s: s.write(f(open(f'{base}/{entree}', 'rb').read()))
    os.remove(f'{base}/{entree}')
def allemagne(b):
    try: t = b.decode('utf-8-sig')
    except UnicodeDecodeError: t = b.decode('cp1252')
    t = t[t.index('Ladeeinrichtungs-ID;'):]
    r = csv.reader(io.StringIO(t, newline=''), delimiter=';'); s = io.StringIO(); w = csv.writer(s, delimiter=';', lineterminator='\n'); w.writerow(next(r))
    for x in r:                                            # certaines clés publiques contiennent un retour à la ligne
        if 'lidl' in ' '.join(x).lower(): w.writerow([c.replace('\n', ' ') for c in x])
    return s.getvalue()
reduire('allemagne.csv', 'allemagne_lidl.csv', allemagne)
reduire('paysbas.json', 'paysbas_lidl.json', lambda b: json.dumps([x for x in json.loads(b) if 'lidl' in json.dumps(x).lower()], ensure_ascii=False))
