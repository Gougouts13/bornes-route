import sys, json, urllib.request, urllib.parse, collections
which, out = sys.argv[1], sys.argv[2]
A = 'area["ISO3166-1"="FR"][admin_level=2]->.f;'
Q = {
 'magasins': '[out:json][timeout:45][bbox:41.2,-5.3,51.2,9.7];(nwr["brand:wikidata"="Q1273376"];nwr[brand="E.Leclerc"][shop~"^(supermarket|hypermarket|mall)$"];);out center tags;',
 'bornes': '[out:json][timeout:90];' + A + 'nwr[amenity=charging_station](area.f)->.c;(' + ''.join(f'nwr.c[{k}~"leclerc|tesla|lidl",i];' for k in ('name','brand','operator','network')) + ');out center tags;',
}
err = None
for host in ('https://overpass-api.de/api/interpreter', 'https://overpass.private.coffee/api/interpreter'):
    try:
        req = urllib.request.Request(host, urllib.parse.urlencode({'data': Q[which]}).encode(), {'User-Agent': 'irve-app-build/1.0'})
        d = json.load(urllib.request.urlopen(req, timeout=50)); break
    except Exception as e: print(host, repr(e))
else: sys.exit('echec')
json.dump(d, open(out, 'w', encoding='utf-8'), ensure_ascii=False)
E = d['elements']; print(which, len(E), d.get('remark'))
for t in ('shop','brand','operator','network'):
    print(t, collections.Counter(e['tags'].get(t) for e in E).most_common(14))
