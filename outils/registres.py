"""Réduit les registres officiels à leurs lignes Lidl : registres.py <dossier>"""
import json, os, sys
base = sys.argv[1]
def reduire(entree, sortie, f):
    if not os.path.exists(f'{base}/{entree}'): return
    with open(f'{base}/{sortie}', 'w', encoding='utf-8') as s: s.write(f(open(f'{base}/{entree}', 'rb').read()))
    os.remove(f'{base}/{entree}')
def allemagne(b):
    try: t = b.decode('utf-8-sig')
    except UnicodeDecodeError: t = b.decode('cp1252')
    l = t.split('\n'); i = next(i for i, x in enumerate(l) if x.count(';') > 10 and 'reite' in x)
    return '\n'.join([l[i]] + [x for x in l[i+1:] if 'lidl' in x.lower()])
reduire('allemagne.csv', 'allemagne_lidl.csv', allemagne)
reduire('paysbas.json', 'paysbas_lidl.json', lambda b: json.dumps([x for x in json.loads(b) if 'lidl' in json.dumps(x).lower()], ensure_ascii=False))
