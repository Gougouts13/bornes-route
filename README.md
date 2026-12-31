# RV Bornes

Application Android (8 ou plus) qui montre les bornes de recharge le long d'un trajet :

- **Recharge rapide** : Superchargeurs Tesla et bornes Lidl (toutes puissances) en Europe ; « Autres » : toutes les autres enseignes de 100 à 175 kW en France, Leclerc compris ;
- **Hôtels et campings** : hébergements en France avec une borne pour la nuit ;
- adresses de départ et d'arrivée gardées en mémoire sur le téléphone, effaçables une par une ou toutes ;
- étapes, détour en minutes, plus long tronçon sans borne ;
- ouverture dans Google Maps, envoi de la destination à une Tesla par l'appli Tesla ;
- mise à jour depuis l'onglet « À propos » de l'appli.

## Installer

Télécharger `RV_Bornes.apk` depuis la [dernière version](https://github.com/Gougouts13/bornes-route/releases/latest), l'ouvrir sur le téléphone et accepter l'installation. Ensuite, les nouvelles versions sont proposées dans l'appli.

## Compiler

JDK 17 et SDK Android 35, puis `gradlew assembleRelease`. La clé de signature n'est pas dans le dépôt : créer `keystore.properties` avec `storeFile`, `storePassword`, `keyAlias` et `keyPassword`.

Refaire la liste des bornes depuis le fichier CSV de la base nationale : `gradlew testReleaseUnitTest -PcsvIrve=irve.csv`.

## Données et services

- [Base nationale des IRVE](https://www.data.gouv.fr/datasets/5448d3e0c751df01f85d0572), data.gouv.fr, Licence Ouverte 2.0
- © les contributeurs d'[OpenStreetMap](https://www.openstreetmap.org/copyright), licence ODbL : Superchargeurs et Lidl hors de France, hébergements, carte hors de France. Les fichiers `bornes.json`, `complement.txt` et `hebergements.txt`, qui en sont tirés, sont sous ODbL.
- Bornes Lidl : [registre de la Bundesnetzagentur](https://www.bundesnetzagentur.de) (Allemagne, CC BY 4.0) et [NDW](https://opendata.ndw.nu) (Pays-Bas)
- [IGN Géoplateforme](https://geoservices.ign.fr) : carte, adresses et trajets en France
- [Photon](https://photon.komoot.io) et [OSRM](https://project-osrm.org) : adresses et trajets hors de France
- [GeoNames](https://www.geonames.org), CC BY 4.0 : noms de villes
- [Leaflet](https://leafletjs.com) (BSD 2 clauses) et Leaflet.markercluster (MIT)

Application personnelle, sans lien avec Tesla, E.Leclerc ou Lidl. Les données peuvent être incomplètes : vérifier l'état d'une borne avant de compter dessus.
