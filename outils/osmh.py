import sys, json, urllib.request, urllib.parse
base, noms = sys.argv[1], sys.argv[2:]
B = '[out:json][timeout:50][bbox:41.2,-5.3,51.2,9.7];'
Q = {'hotels': B + 'nwr[tourism~"^(hotel|motel)$"][name];out center tags;',
     'camp': B + 'nwr[tourism=camp_site][name];out center tags;',
     'gites': B + 'nwr[tourism~"^(guest_house|hostel|chalet)$"][name];out center tags;',
     'clients': '[out:json][timeout:50];area["ISO3166-1"="FR"][admin_level=2]->.f;nwr[amenity=charging_station](area.f)->.c;(nwr.c[access=customers];nwr.c[name~"h[oô]tel|destination|camping|g[iî]te|auberge|logis",i];nwr.c[network~"destination",i];nwr.c[operator~"h[oô]tel|camping",i];);out center tags;'}
for n in noms:
    for host in ('https://overpass-api.de/api/interpreter', 'https://overpass.private.coffee/api/interpreter'):
        try:
            d = json.load(urllib.request.urlopen(urllib.request.Request(host, urllib.parse.urlencode({'data': Q[n]}).encode(), {'User-Agent': 'irve-app-build/1.0'}), timeout=55)); break
        except Exception as e: print(n, host, repr(e))
    else: print(n, 'ECHEC'); continue
    json.dump(d, open(f'{base}/osm/{n}.json', 'w', encoding='utf-8'), ensure_ascii=False)
    print(n, len(d['elements']), d.get('remark'))
