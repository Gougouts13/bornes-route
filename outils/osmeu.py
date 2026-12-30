import sys, json, urllib.request, urllib.parse, collections
base = sys.argv[1]
f = 'nwr[amenity=charging_station]'
Q = '[out:json][timeout:50][bbox:34,-25,71.5,45];(' + ''.join(f + s + ';' for s in (
    '["brand:wikidata"="Q17089620"]', '[brand="Tesla Supercharger"]', '[network="Tesla Supercharger"]', '[brand=Tesla]', '[operator=Tesla]', '[operator="Tesla, Inc."]', '[network=Tesla]',
    '[brand="Tesla, Inc."]', '["operator:wikidata"="Q478214"]', '["brand:wikidata"="Q478214"]')) + ');out center tags;'
for host in ('https://overpass-api.de/api/interpreter', 'https://overpass.private.coffee/api/interpreter'):
    try:
        d = json.load(urllib.request.urlopen(urllib.request.Request(host, urllib.parse.urlencode({'data': Q}).encode(), {'User-Agent': 'irve-app-build/1.0'}), timeout=55)); break
    except Exception as e: print(host, repr(e))
else: sys.exit('echec')
json.dump(d, open(base + '/osm/tesla_eu.json', 'w', encoding='utf-8'), ensure_ascii=False)
E = d['elements']; print(len(E), d.get('remark'))
for k in ('brand', 'network', 'operator', 'access'): print(k, collections.Counter(e['tags'].get(k) for e in E).most_common(8))
