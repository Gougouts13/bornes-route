# Refaire les listes tirées d'OpenStreetMap

`base` est un dossier de travail contenant `irve/irve.csv` (base nationale) et `osm/` (avec `pays.geojson` de Natural Earth et `cities5000.zip` de GeoNames).
`assets` est `app/src/main/assets`. Dans l'ordre :

    python osm.py bornes base/osm/bornes.json
    python osmh.py base camp gites clients hotels
    python osmeu.py base
    python complement.py base assets
    python heb.py base assets
    python eu.py base assets

Lidl en Europe (`ne_10m_admin_0_countries.geojson` de Natural Earth, `rg_cities1000.csv` du paquet Python reverse_geocoder) :

    python telecharger.py sources
    python registres.py sources
    python lidl.py sources assets pays.geojson rg_cities1000.csv

La tâche GitHub « Bornes et APK » télécharge ces sources (message de commit contenant `[sources]`) et compile un APK non signé.

Puis `gradlew testReleaseUnitTest -PcsvIrve=base/irve/irve.csv` refait `bornes.json`.