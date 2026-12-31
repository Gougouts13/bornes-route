'use strict';
const $ = id => document.getElementById(id);
const NOMS = { tesla: 'Tesla', lidl: 'Lidl' };
const GEO = 'https://data.geopf.fr/';                 // IGN : France
const PHOTON = 'https://photon.komoot.io/api/';       // adresses hors de France
const OSRM = 'https://router.project-osrm.org/route/v1/driving/';   // trajets hors de France
const nomPays = (() => { const n = new Intl.DisplayNames(['fr'], { type: 'region' }); return c => { try { return n.of(c); } catch { return c; } }; })();
const html = t => String(t ?? '').replace(/[&<>"']/g, c => `&#${c.charCodeAt(0)};`);
const km = m => m < 9950 ? (m / 1000).toFixed(1).replace('.', ',') : String(Math.round(m / 1000));
const duree = s => { const m = Math.round(s / 60); return m < 60 ? `${m} min` : `${Math.floor(m / 60)} h ${String(m % 60).padStart(2, '0')}`; };

const etat = Object.assign({ marques: { tesla: true, lidl: true, autres: true }, max: 175, lidlMin: 0, largeur: 2000, rubrique: 'route', types: { hotel: true, camping: true, autre: true }, largeurNuit: 5000, depart: null, arrivee: null, trajet: null, lieux: null },
  JSON.parse(localStorage.getItem('etat') || '{}'));
if (etat.max > 175) etat.max = 175;
etat.marques = { tesla: etat.marques.tesla, lidl: etat.marques.lidl, autres: etat.marques.autres ?? true };   // avant la 1.5 : Leclerc à part
const retenus = s => Calculs.retenus(s, etat.max, etat.lidlMin);
const nuit = () => etat.rubrique === 'nuit';
const genre = s => s.b === 'hotel' ? s.k : s.b;   // couleur et filtre
const garder = () => localStorage.setItem('etat', JSON.stringify(etat));

let donnees = { date: '', sites: [] };
let base = null;      // trajet direct : sert à trouver les bornes
let trajet = null;    // trajet affiché, étapes comprises
let etapes = [];      // sites choisis
let numero = 0;       // ignore les réponses réseau dépassées

/* ---------- Carte ---------- */
const carte = L.map('carte', { zoomControl: false, zoomSnap: 0.5, minZoom: 5, maxZoom: 19 }).setView([46.6, 2.4], 6);
const fond = L.tileLayer(GEO + 'wmts?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=GEOGRAPHICALGRIDSYSTEMS.PLANIGNV2&STYLE=normal&TILEMATRIXSET=PM&FORMAT=image/png&TILEMATRIX={z}&TILEROW={y}&TILECOL={x}',
  { maxZoom: 19, attribution: '© IGN · data.gouv.fr · © OpenStreetMap' }).addTo(carte);
// L'IGN n'a pas de carte détaillée hors de France : la case manquante vient d'OpenStreetMap.
fond.on('tileerror', ({ tile, coords }) => {
  if (tile.dataset.osm) return;
  tile.dataset.osm = 1;
  tile.src = `https://tile.openstreetmap.org/${coords.z}/${coords.x}/${coords.y}.png`;
});
const groupes = L.markerClusterGroup({
  maxClusterRadius: 45, disableClusteringAtZoom: 12, showCoverageOnHover: false,
  iconCreateFunction: g => { const n = g.getChildCount(), t = n < 10 ? 36 : n < 100 ? 42 : 50; return L.divIcon({ html: String(n), className: 'groupe', iconSize: [t, t] }); },
}).addTo(carte);
const traceFond = L.polyline([], { color: '#fff', weight: 9 }).addTo(carte);
const trace = L.polyline([], { color: '#0e3b43', weight: 5 }).addTo(carte);
const bouts = L.layerGroup().addTo(carte);
const surRoute = L.layerGroup().addTo(carte);
let moi = null;

function marqueur(s, r) {
  const e = etapes.includes(s);
  const icone = L.divIcon({ html: r.kw ? String(r.kw) : '?', className: 'borne' + (e ? ' etape' : ''), iconSize: [38, 38], iconAnchor: [2, 36] });
  const m = L.marker([s.la, s.lo], { icon: icone, title: s.n, zIndexOffset: e ? 1000 : 0 });
  m.on('add', () => { m.getElement().dataset.b = genre(s); });
  return m.on('click', () => fiche(s));
}

function visibles() {
  const r = [];
  for (const s of donnees.sites) { if ((s.b === 'hotel') !== nuit() || !(nuit() ? etat.types[s.k] : etat.marques[s.b])) continue; const c = retenus(s); if (c) r.push([s, c]); }
  return r;
}

function dessiner() {
  groupes.clearLayers(); surRoute.clearLayers();
  const v = visibles();
  if (!base) {
    $('liste').hidden = true;
    groupes.addLayers(v.map(([s, c]) => marqueur(s, c)));
  } else {
    const compte = new Map(v);
    for (const e of etapes) if (!compte.has(e)) compte.set(e, Calculs.retenus(e, Infinity, -1));
    // Les étapes choisies restent listées, même hors du filtre de distance.
    const libres = [...compte.keys()].filter(s => !etapes.includes(s));
    const l = [...Calculs.surTrajet(libres, base.c, base.cum, nuit() ? etat.largeurNuit : etat.largeur),
      ...etapes.map(s => ({ s, ...Calculs.projeter(s.la, s.lo, base.c, base.cum) }))].sort((x, y) => x.pos - y.pos);
    for (const x of l) surRoute.addLayer(marqueur(x.s, compte.get(x.s)));
    lister(l, compte);
  }
  carte.invalidateSize();
}

function lister(l, compte) {
  const vide = Calculs.plusLongVide(l.map(x => x.pos), base.total);
  const large = nuit() ? etat.largeurNuit : etat.largeur, quoi = nuit() ? 'hébergement' : 'site';
  const alerte = nuit() ? 'Borne pour la charge de nuit' : l.length ? `Plus long tronçon sans borne : ${km(vide.a - vide.de)} km (du km ${km(vide.de)} au km ${km(vide.a)})` : '';
  $('liste').innerHTML = `<div class="entete"><div><b>${l.length} ${quoi}${l.length > 1 ? 's' : ''} sur le trajet</b><small>${alerte}</small></div>
    <select id="largeur" aria-label="Distance maximale à la route">${(nuit() ? [2, 5, 10, 20] : [1, 2, 5, 10]).map(n => `<option value="${n * 1000}"${n * 1000 === large ? ' selected' : ''}>à ${n} km</option>`).join('')}</select></div>` +
    (l.length ? l.map((x, i) => {
      const c = compte.get(x.s), e = etapes.includes(x.s);
      return `<button class="site${e ? ' etape' : ''}" data-i="${i}" data-b="${genre(x.s)}"><span class="km">${km(x.pos)}<small>km</small></span>
        <span class="txt"><b><i class="marque"></i>${html(titre(x.s))}</b>${x.s.b === 'hotel' && x.s.a ? `<span class="lieu">${html(x.s.a)}</span>` : x.s.b === 'autres' && x.s.o ? `<span class="lieu">${html(x.s.o)}</span>` : x.s.y ? `<span class="lieu">${html(nomPays(x.s.y))}</span>` : ''}<span>${points(c)} · à ${km(x.ecart)} km de la route</span></span>${e ? '<em>Étape</em>' : ''}</button>`;
    }).join('') : '<p class="vide">Aucune borne à cette distance de la route. Élargissez la recherche ci-dessus, ou réactivez un filtre.</p>') +
    '<div class="pied"><button class="principal" id="partir">Google Maps</button><button class="tesla" id="versTesla">Tesla</button><button class="second" id="partager">Partager</button></div>';
  $('liste').hidden = false;
  $('largeur').onchange = e => { etat[nuit() ? 'largeurNuit' : 'largeur'] = +e.target.value; garder(); dessiner(); };
  $('partir').onclick = partir;
  $('versTesla').onclick = panneauTesla;
  $('partager').onclick = () => Android.partager(lienTrajet());
  $('liste').querySelectorAll('.site').forEach(b => { b.onclick = () => { const x = l[+b.dataset.i]; carte.setView([x.s.la, x.s.lo], Math.max(carte.getZoom(), 12)); fiche(x.s, x); }; });
}

const points = c => !c.kw ? `${c.nb ? c.nb + ' borne' + (c.nb > 1 ? 's' : '') : 'Borne'}, puissance non déclarée` : c.mixte ? `${c.nb ? c.nb + ' bornes, j' : 'J'}usqu'à ${c.kw} kW` : `${c.nb ? c.nb + ' × ' : ''}${c.kw} kW`;
const titre = s => s.b === 'hotel' || s.b === 'autres' ? s.n : s.n.toLowerCase().includes(s.b) ? s.n : `${NOMS[s.b]} ${s.n}`;

/* ---------- Fiches ---------- */
function ouvrirFiche(contenu) { $('fiche').innerHTML = contenu; $('fiche').scrollTop = 0; $('fiche').hidden = $('voile').hidden = false; }
function fermerFiche() { $('fiche').hidden = $('voile').hidden = true; }
$('voile').onclick = fermerFiche;

function fiche(s) {
  const tous = Object.entries(s.p).map(([p, n]) => +p ? `${n ? n + ' × ' : ''}${p} kW` : points({ kw: 0, nb: n })).join(', ');
  const h = s.b === 'hotel', kw = h ? Calculs.retenus(s).kw : 0;
  const TYPES = { hotel: 'Hôtel', camping: 'Camping', autre: "Gîte, auberge ou chambre d'hôtes" };
  const ligne = (t, v) => v ? `<dt>${t}</dt><dd>${html(v)}</dd>` : '';
  const e = etapes.includes(s);
  ouvrirFiche(`<h2 data-b="${genre(s)}"><i class="marque"></i>${html(titre(s))}</h2><p class="gris">${html([s.a, s.y && nomPays(s.y)].filter(Boolean).join(', '))}</p>

    <dl>${ligne('Bornes', tous)}${h ? ligne('Type', TYPES[s.k]) + ligne('Nuit de 10 h', kw ? `environ ${Math.round(Math.min(kw, 11) * 10)} kWh` : '') : ''}
    ${h && s.tel ? `<dt>Téléphone</dt><dd><a href="tel:${html(s.tel.replace(/[^+\d]/g, ''))}">${html(s.tel)}</a></dd>` : ''}${h && /^https?:/.test(s.web) ? `<dt>Site</dt><dd><a href="${html(s.web)}">Ouvrir le site</a></dd>` : ''}
    ${h ? '' : ligne('Prise', s.ccs ? 'Combo CCS' : 'CCS non déclarée')}${ligne('Exploitant', s.b === 'autres' || (s.b === 'lidl' && !/lidl/i.test(s.o)) || (h && s.o.toLowerCase() !== s.n.toLowerCase()) ? s.o : '')}
    ${ligne('Tarif', s.t || (s.g ? 'Gratuit' : ''))}${ligne('Horaires', s.h)}${ligne('Accès', s.c)}${ligne('Carte bancaire', s.cb ? 'Acceptée' : '')}
    ${ligne('Déclaré le', s.m ? s.m.slice(0, 10).split('-').reverse().join('/') : 'Source ' + ({ OSM: 'OpenStreetMap' }[s.s] || s.s))}</dl>
    ${h ? '<p class="note">Avant de réserver, demandez si la borne est disponible pour les clients et à quel prix.</p>' : ''}
    <div class="actions"><button class="principal" id="yaller">Y aller</button><button class="tesla" id="teslaUn">Envoyer à ma Tesla</button>
    ${base ? `<button class="second" id="etape">${e ? "Retirer l'étape" : 'Ajouter comme étape'}</button>` : ''}<button class="second" id="fermer">Fermer</button></div>`);
  $('fermer').onclick = fermerFiche;
  $('yaller').onclick = () => Android.yAller(s.la, s.lo, titre(s));
  $('teslaUn').onclick = () => Android.partagerTesla(lienTesla(s));
  if (base) $('etape').onclick = () => { fermerFiche(); basculer(s); };
}
// Ajoute ou retire une étape, puis recalcule le trajet.
async function basculer(s) {
  const avant = etapes, e = etapes.includes(s);
  if (!e && etapes.length >= 9) return dire('Google Maps accepte 9 étapes au maximum.');
  const n = ++numero;
  etapes = (e ? etapes.filter(x => x !== s) : [...etapes, s]).sort((a, b) => place(a) - place(b));
  tracer();                                              // l'étape s'affiche tout de suite, le détour suit
  dire('Calcul du trajet…', 45000);
  try {
    const t = await itineraire(etapes, base.moteur);
    // Une étape à l'étranger change de calculateur : on refait aussi le trajet direct, pour un détour comparable.
    const b = t.moteur === base.moteur ? base : await itineraire([], t.moteur);
    if (n !== numero) return;
    base = b; trajet = t; taire();
  } catch (x) { if (n !== numero) return; etapes = avant; dire('Trajet non recalculé : ' + x.message); }
  tracer();
}
const place = x => Calculs.projeter(x.la, x.lo, base.c, base.cum).pos;

/* ---------- Tesla ---------- */
const lienTesla = x => `https://maps.google.com/?q=${(x.lat ?? x.la).toFixed(6)},${(x.lon ?? x.lo).toFixed(6)}`;
const cle = x => `${x.lat ?? x.la},${x.lon ?? x.lo}`;
let envoyes = [];
// L'appli Tesla transmet une destination à la fois : on envoie les arrêts l'un après l'autre.
function panneauTesla() {
  const arrets = [...etapes, etat.arrivee];
  const suivant = arrets.findIndex(x => !envoyes.includes(cle(x)));
  ouvrirFiche(`<h2>Envoyer à ma Tesla</h2>
    <p class="gris">La voiture reçoit une destination à la fois. Envoyez le premier arrêt, puis le suivant au moment de repartir.</p>
    ${arrets.map((x, i) => `<div class="arret${envoyes.includes(cle(x)) ? ' fait' : ''}"><div><b>${html(x.n ? titre(x) : x.nom)}</b><small>${x.n ? 'Étape ' + (i + 1) : 'Arrivée'}</small></div>
      <button class="second" data-a="${i}">Adresse</button><button class="${i === suivant ? 'tesla' : 'second'}" data-g="${i}">Envoyer</button></div>`).join('')}
    <p class="gris">« Envoyer » transmet la position GPS. Si la voiture ne la comprend pas, essayez « Adresse ».</p>
    <div class="actions">${etapes.length ? '<button class="second" id="tout">Tout le trajet (essai)</button>' : ''}<button class="second" id="fermer">Fermer</button></div>`);
  const envoyer = (x, texte) => { if (!envoyes.includes(cle(x))) envoyes.push(cle(x)); retenir(); panneauTesla(); Android.partagerTesla(texte); };
  $('fiche').querySelectorAll('[data-g]').forEach(b => { b.onclick = () => { const x = arrets[+b.dataset.g]; envoyer(x, lienTesla(x)); }; });
  $('fiche').querySelectorAll('[data-a]').forEach(b => { b.onclick = () => { const x = arrets[+b.dataset.a]; envoyer(x, x.n ? x.a || titre(x) : x.nom); }; });
  $('fermer').onclick = fermerFiche;
  if (etapes.length) $('tout').onclick = () => Android.partagerTesla(lienTrajet());
}
// Le trajet en cours survit à la fermeture de l'appli.
function retenir() { etat.trajet = base ? { etapes: etapes.map(cle), envoyes } : null; garder(); }
const retrouver = cles => cles.map(k => donnees.sites.find(s => cle(s) === k)).filter(Boolean);

function reglages() {
  const nb = { tesla: 0, lidl: 0, autres: 0, hotel: 0 };
  for (const s of donnees.sites) if (retenus(s)) nb[s.b]++;
  ouvrirFiche(`<h2>Réglages</h2>
    <label>Autres : jusqu'à<select id="max"><option value="150">150 kW</option><option value="175">175 kW</option></select></label>
    <label>Lidl<select id="lidlMin"><option value="0">Plus de 22 kW</option><option value="50">50 kW</option><option value="100">100 kW</option><option value="-1">Aussi puissance inconnue</option></select></label>
    <p class="gris">« Autres » regroupe toutes les enseignes de 100 à 175 kW, Leclerc compris. Les bornes Lidl de 22 kW et moins sont retirées. Un « ? » sur la carte : puissance non déclarée. Les Superchargeurs Tesla (souvent 250 kW) restent tous affichés tant que le bouton Tesla est actif.</p>
    <p class="note">Avec ce réglage : ${nb.tesla} sites Tesla en Europe, dont ${donnees.sites.filter(s => s.b === 'tesla' && !s.y).length} en France.<br>${nb.lidl} sites Lidl en Europe, dont ${donnees.sites.filter(s => s.b === 'lidl' && !s.y && retenus(s)).length} en France.<br>${nb.autres} autres sites en France.<br>Et ${nb.hotel} hôtels, campings et autres hébergements.<br>Liste du ${donnees.date.split('-').reverse().join('/')}.</p>
    <div class="actions"><button class="principal" id="maj">Mettre les bornes à jour</button><button class="second" id="fermer">Fermer</button></div>`);
  $('max').value = String(etat.max);
  $('max').onchange = e => { etat.max = +e.target.value; garder(); dessiner(); reglages(); };
  $('lidlMin').value = String(etat.lidlMin);
  $('lidlMin').onchange = e => { etat.lidlMin = +e.target.value; garder(); dessiner(); reglages(); };
  $('fermer').onclick = fermerFiche;
  $('maj').onclick = () => { $('maj').disabled = true; $('maj').textContent = 'Téléchargement…'; Android.mettreAJour(); };
}
$('reglages').onclick = reglages;
window.finMaj = async (ok, texte) => { fermerFiche(); if (ok) {
  const cles = etapes.map(cle);
  await charger(); etapes = retrouver(cles);
  if (base && etapes.length < cles.length) { trajet = base; try { trajet = await itineraire(etapes, base.moteur); } catch { etapes = []; } }
  tracer();
} dire(texte, ok ? 4000 : 9000); };

/* ---------- Nouvelle version de l'appli ---------- */
let demande = false;   // recherche demandée par le bouton, et non faite au démarrage
let version = null;
const jour = () => new Date().toDateString();
window.versionTrouvee = (nom, notes) => {
  version = { nom, notes }; etat.verifie = jour(); garder();
  $('version').textContent = `${nom} est disponible : installer`; $('version').hidden = false; $('apropos').classList.add('neuf');
  carte.invalidateSize();
  if (demande) { demande = false; proposerVersion(); }
};
window.versionAbsente = erreur => {
  if (!erreur) { etat.verifie = jour(); garder(); }
  if (!demande) return;
  demande = false;
  const t = erreur ? `Recherche impossible : ${erreur}.` : `Vous avez la dernière version (${Android.version()}).`;
  if ($('etatMaj')) { $('etatMaj').textContent = t; $('majAppli').disabled = false; $('majAppli').textContent = 'Mettre le logiciel à jour'; } else dire(t);
};
function proposerVersion() {
  ouvrirFiche(`<h2>${html(version.nom)}</h2><p style="white-space:pre-line">${html(version.notes)}</p>
    <p class="gris">Vos réglages et votre trajet sont conservés. Android demande une confirmation ; la première fois, il faut aussi autoriser RV Bornes à installer des applications.</p>
    <div class="actions"><button class="principal" id="installer">Installer</button><button class="second" id="fermer">Plus tard</button></div>`);
  $('fermer').onclick = fermerFiche;
  $('installer').onclick = () => { $('installer').disabled = true; $('installer').textContent = 'Téléchargement…'; Android.installerVersion(); };
}
$('version').onclick = proposerVersion;
$('apropos').onclick = () => {
  ouvrirFiche(`<div class="apropos"><h2>RV Bornes</h2><p>Version ${html(Android.version())}</p><p class="auteur">Fait par Herve.g</p>
    <div class="actions"><button class="principal" id="majAppli">${version ? 'Installer ' + html(version.nom) : 'Mettre le logiciel à jour'}</button></div>
    <p class="gris" id="etatMaj" role="status">${version ? 'Une nouvelle version est disponible.' : 'Recherche la dernière version publiée et l\'installe.'}</p></div>
    <p class="gris">Bornes : base nationale IRVE (data.gouv.fr) et © OpenStreetMap. Carte, adresses et trajets : IGN en France ; OpenStreetMap, Photon et OSRM ailleurs. Lidl : aussi les registres officiels allemand et néerlandais. Autres et hébergements : France uniquement. Vérifiez l'état d'une borne dans l'appli de l'enseigne avant de compter dessus.</p>
    <div class="actions"><button class="second" id="fermer">Fermer</button></div>`);
  $('fermer').onclick = fermerFiche;
  $('majAppli').onclick = () => {
    if (version) return proposerVersion();
    demande = true; $('majAppli').disabled = true; $('majAppli').textContent = 'Recherche…'; Android.chercherVersion();
  };
};
window.versionProgres = p => { if ($('installer')) $('installer').textContent = `Téléchargement ${p} %`; };
window.versionPrete = () => { if ($('installer')) { $('installer').disabled = false; $('installer').textContent = 'Installer'; } };
window.versionEchec = e => { fermerFiche(); dire(`Mise à jour impossible : ${e}.`, 9000); };

/* ---------- Adresses ---------- */
let minuterie = 0;
async function json(url) {
  let r;
  try { r = await fetch(url, { signal: AbortSignal.timeout(20000) }); } catch { throw new Error('pas de réponse, vérifiez la connexion Internet'); }
  if (!r.ok) throw new Error(r.status === 400 || r.status === 404 ? 'trajet ou adresse introuvable ' : `le service de carte répond ${r.status}`);
  return r.json();
}
async function chercher(q, n = 6) {
  const r = await json(`${GEO}geocodage/search?limit=${n}&autocomplete=1&q=${encodeURIComponent(q)}`);
  return r.features.map(f => ({ nom: f.properties.label, detail: f.properties.context || '', lat: f.geometry.coordinates[1], lon: f.geometry.coordinates[0], pays: 'FR', ville: f.properties.type === 'municipality' }));
}
const FRANCE = ['FR', 'GP', 'MQ', 'GF', 'RE', 'YT'];
async function chercherEurope(q, n) {
  const r = await json(`${PHOTON}?limit=${n}&lang=fr&bbox=-25,34,45,71.5&q=${encodeURIComponent(q)}`);
  return r.features.filter(f => !FRANCE.includes(f.properties.countrycode)).map(f => {
    const p = f.properties, rue = [p.street, p.housenumber].filter(Boolean).join(' ');
    return { nom: [p.name || rue, p.name && rue, p.type === 'city' ? '' : p.city].filter(Boolean).join(', '), detail: [p.state, p.country].filter(Boolean).join(', '),
      lat: f.geometry.coordinates[1], lon: f.geometry.coordinates[0], pays: p.countrycode, ville: ['city', 'town', 'village'].includes(p.osm_value) || p.type === 'city' };
  });
}
const simple = t => t.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase().replace(/[^a-z0-9]+/g, ' ').trim();
// Communes françaises du nom exact, puis villes étrangères du nom exact, puis le reste.
async function chercherPartout(q) {
  const [f, e] = await Promise.allSettled([chercher(q, 4), chercherEurope(q, 6)]);
  if (f.status === 'rejected' && e.status === 'rejected') throw f.reason;
  const s = simple(q), exact = x => x.ville && simple(x.nom) === s ? 0 : 1, vus = new Set();
  return [...(f.value || []), ...(e.value || [])].map((x, i) => [exact(x), i, x]).sort((a, b) => a[0] - b[0] || a[1] - b[1]).map(x => x[2])
    .filter(x => { const k = x.nom + x.detail; return !vus.has(k) && vus.add(k); }).slice(0, 7);
}
// Adresses déjà utilisées, de la plus récente à la plus ancienne. « Ma position » change : on ne la garde pas.
const memeLieu = (a, b) => Math.abs(a.lat - b.lat) < 1e-4 && Math.abs(a.lon - b.lon) < 1e-4;
function memoriser(...lieux) {
  for (const x of lieux) if (x && x.nom !== 'Ma position') etat.lieux = [x, ...etat.lieux.filter(y => !memeLieu(x, y))].slice(0, 30);
}
if (!etat.lieux) { etat.lieux = []; memoriser(etat.depart, etat.arrivee); }
function connus(cote, q) {
  const autre = etat[cote === 'depart' ? 'arrivee' : 'depart'], s = simple(q);
  return etat.lieux.filter(x => !(autre && memeLieu(x, autre)) && (!s || (' ' + simple(x.nom + ' ' + (x.detail || ''))).includes(' ' + s)));
}
// `q` vide : toutes les adresses gardées ; sinon celles qui correspondent, puis les réponses du service d'adresses.
function proposer(cote, q, trouves = []) {
  const c = $(cote), p = $('propositions'), gardes = connus(cote, q).slice(0, q ? 3 : 30);
  const l = [...gardes, ...trouves.filter(x => !gardes.some(y => memeLieu(x, y)))];
  const bas = !q && (c.value || gardes.length);
  if (!l.length && !bas) { p.hidden = true; return; }
  p.innerHTML = l.map((x, i) => `<li data-i="${i}"><div>${i < gardes.length ? '<i>↺</i>' : ''}${html(x.nom)}<small>${html(x.detail)}</small></div>${i < gardes.length ? `<button type="button" data-o="${i}" aria-label="Oublier ${html(x.nom)}">✕</button>` : ''}</li>`).join('') +
    (bas ? `<li class="bas">${c.value ? '<button type="button" id="vider">Vider le champ</button>' : ''}${gardes.length ? '<button type="button" id="oublier">Tout oublier</button>' : ''}</li>` : '');
  p.style.top = c.parentElement.offsetTop + c.parentElement.offsetHeight + 'px';
  if (p.hidden) p.scrollTop = 0;
  p.hidden = false;
  p.querySelectorAll('[data-i]').forEach(li => { li.onclick = () => { choisir(cote, l[+li.dataset.i]); if (cote === 'depart' && !etat.arrivee) $('arrivee').focus(); else c.blur(); }; });
  p.querySelectorAll('[data-o]').forEach(b => { b.onclick = ev => { ev.stopPropagation(); const x = l[+b.dataset.o]; etat.lieux = etat.lieux.filter(y => y !== x); garder(); proposer(cote, q, trouves); }; });
  if ($('vider')) $('vider').onclick = () => { choisir(cote, null); c.focus(); proposer(cote, ''); };
  if ($('oublier')) $('oublier').onclick = () => {
    if (!$('oublier').dataset.sur) { $('oublier').dataset.sur = 1; $('oublier').textContent = 'Confirmer : tout oublier'; return; }
    etat.lieux = []; garder(); proposer(cote, '');
  };
}
// Toucher la liste ne ferme pas le clavier ; toucher ailleurs ferme la liste.
$('propositions').onmousedown = e => e.preventDefault();
document.addEventListener('pointerdown', e => { if (!e.target.closest('#propositions, .champ input')) $('propositions').hidden = true; }, true);
for (const cote of ['depart', 'arrivee']) {
  const c = $(cote);
  c.oninput = () => {
    etat[cote] = null; clearTimeout(minuterie);
    const q = c.value.trim();
    proposer(cote, q);
    if (q.length < 3) return;
    minuterie = setTimeout(async () => {
      let l; try { l = await chercherPartout(q); } catch { return; }
      if (c.value.trim() !== q || document.activeElement !== c) return;
      proposer(cote, q, l);
    }, 300);
  };
  c.onfocus = () => { clearTimeout(minuterie); c.select(); proposer(cote, ''); };
}
function choisir(cote, lieu) { etat[cote] = lieu; $(cote).value = lieu ? lieu.nom : ''; $('propositions').hidden = true; garder(); }

function position() {
  return new Promise((ok, non) => navigator.geolocation.getCurrentPosition(
    p => ok({ lat: p.coords.latitude, lon: p.coords.longitude }),
    e => non(new Error(e.code === 1 ? 'Localisation refusée : autorisez-la dans les réglages du téléphone.' : 'Position introuvable : activez la localisation du téléphone.')),
    { enableHighAccuracy: true, timeout: 20000, maximumAge: 60000 }));
}
function situer(p) {
  if (moi) moi.setLatLng([p.lat, p.lon]); else moi = L.circleMarker([p.lat, p.lon], { radius: 8, color: '#fff', weight: 3, fillColor: '#1a73e8', fillOpacity: 1 }).addTo(carte);
}
$('ici').onclick = async () => { dire('Recherche de votre position…', 20000); try { const p = await position(); situer(p); choisir('depart', { nom: 'Ma position', ...p }); taire(); } catch (e) { dire(e.message); } };
$('moi').onclick = async () => { dire('Recherche de votre position…', 20000); try { const p = await position(); situer(p); carte.setView([p.lat, p.lon], 12); taire(); } catch (e) { dire(e.message); } };
$('inverser').onclick = () => { const a = etat.depart, b = etat.arrivee, ta = $('depart').value, tb = $('arrivee').value; etat.depart = b; etat.arrivee = a; $('depart').value = tb; $('arrivee').value = ta; garder(); };

/* ---------- Itinéraire ---------- */
async function itineraire(par, moteur) {
  const etranger = [etat.depart, etat.arrivee].some(x => x.pays && !FRANCE.includes(x.pays)) || par.some(x => x.y);
  if (moteur !== 'osrm' && !etranger) {
    const t = await itineraireIgn(par).catch(e => { if (/connexion/.test(e.message)) throw e; return null; });
    if (t && Calculs.relie(t.c, etat.depart, etat.arrivee)) return t;
  }
  const p = x => `${(x.lon ?? x.lo).toFixed(6)},${(x.lat ?? x.la).toFixed(6)}`;
  const r = await json(`${OSRM}${[etat.depart, ...par, etat.arrivee].map(p).join(';')}?overview=full&geometries=geojson`);
  const v = r.routes[0], c = v.geometry.coordinates;
  if (!Calculs.relie(c, etat.depart, etat.arrivee)) throw new Error('aucune route trouvée entre ces deux lieux');
  const cum = Calculs.cumul(c);
  return { c, cum, total: cum[cum.length - 1], distance: v.distance, duree: v.duration, moteur: 'osrm' };
}
async function itineraireIgn(par) {
  const p = x => `${(x.lon ?? x.lo).toFixed(6)},${(x.lat ?? x.la).toFixed(6)}`;
  const r = await json(`${GEO}navigation/itineraire?resource=bdtopo-osrm&profile=car&optimization=fastest&geometryFormat=geojson&getSteps=false&distanceUnit=meter&timeUnit=second` +
    `&start=${p(etat.depart)}&end=${p(etat.arrivee)}` + (par.length ? `&intermediates=${encodeURIComponent(par.map(p).join('|'))}` : ''));
  const c = r.geometry.coordinates, cum = Calculs.cumul(c);
  return { c, cum, total: cum[cum.length - 1], distance: r.distance, duree: r.duration, moteur: 'ign' };
}
$('recherche').onsubmit = async ev => {
  ev.preventDefault();
  document.activeElement.blur(); $('propositions').hidden = true; clearTimeout(minuterie);
  const n = ++numero;
  $('calculer').disabled = true; dire('Calcul du trajet…', 30000);
  try {
    for (const cote of ['depart', 'arrivee']) if (!etat[cote]) {
      const q = $(cote).value.trim(), nom = cote === 'depart' ? 'de départ' : "d'arrivée";
      if (!q) throw new Error(`indiquez le lieu ${nom}`);
      const l = q.length < 3 ? [] : await chercherPartout(q);
      if (!l.length) throw new Error(`lieu ${nom} introuvable`);
      choisir(cote, l[0]);
    }
    const t = await itineraire([]);
    if (n !== numero) return;
    base = trajet = t; etapes = []; envoyes = [];
    memoriser(etat.depart, etat.arrivee);
    garder(); taire(); tracer(); $('liste').scrollTop = 0;
    carte.fitBounds(trace.getBounds(), { padding: [30, 30] });
  } catch (e) { dire('Trajet impossible : ' + e.message + '.'); }
  finally { $('calculer').disabled = false; }
};
function tracer() {
  retenir();
  bouts.clearLayers();
  const actif = !!base;
  $('recherche').hidden = actif; $('resume').hidden = !actif;
  const pts = actif ? trajet.c.map(([x, y]) => [y, x]) : [];
  traceFond.setLatLngs(pts); trace.setLatLngs(pts);
  if (actif) {
    for (const l of [etat.depart, etat.arrivee]) L.circleMarker([l.lat, l.lon], { radius: 8, color: '#0e3b43', weight: 4, fillColor: '#fff', fillOpacity: 1 }).addTo(bouts);
    const plus = etapes.length ? ` · ${etapes.length} étape${etapes.length > 1 ? 's' : ''} (+${Math.max(0, Math.round((trajet.duree - base.duree) / 60))} min)` : '';
    const noms = !etapes.length ? `<b>${html(etat.depart.nom)} → ${html(etat.arrivee.nom)}</b>` : `<ul class="parcours"><li><i class="pt dep"></i><b>${html(etat.depart.nom)}</b></li>
      ${etapes.map((s, i) => `<li data-b="${genre(s)}"><i class="num">${i + 1}</i><button class="nom" data-v="${i}">${html(titre(s))}</button><small>km ${km(place(s))}</small><button class="oter" data-x="${i}" aria-label="Retirer l'étape ${html(titre(s))}">✕</button></li>`).join('')}
      <li><i class="pt arr"></i><b>${html(etat.arrivee.nom)}</b></li></ul>`;
    document.body.classList.toggle('etapes', etapes.length > 0);
    $('resume').innerHTML = `<div>${noms}<span>${km(trajet.distance)} km · ${duree(trajet.duree)}${plus}</span></div><button class="second" id="modifier">Modifier</button>`;
    $('modifier').onclick = effacerTrajet;
    $('resume').querySelectorAll('[data-v]').forEach(b => { b.onclick = () => { const s = etapes[+b.dataset.v]; carte.setView([s.la, s.lo], Math.max(carte.getZoom(), 12)); fiche(s); }; });
    $('resume').querySelectorAll('[data-x]').forEach(b => { b.onclick = () => basculer(etapes[+b.dataset.x]); });
  }
  dessiner();
}
function effacerTrajet() { numero++; base = trajet = null; etapes = []; envoyes = []; tracer(); }
function lienTrajet() {
  const p = x => `${x.lat ?? x.la},${x.lon ?? x.lo}`;
  return 'https://www.google.com/maps/dir/?api=1&travelmode=driving' +
    (etat.depart.nom === 'Ma position' ? '' : `&origin=${encodeURIComponent(p(etat.depart))}`) + `&destination=${encodeURIComponent(p(etat.arrivee))}` +
    (etapes.length ? `&waypoints=${encodeURIComponent(etapes.map(p).join('|'))}` : '');
}
function partir() { Android.ouvrirTrajet(lienTrajet()); }

/* ---------- Divers ---------- */
let fin = 0;
function dire(t, ms = 6000) { $('message').textContent = t; $('message').hidden = false; clearTimeout(fin); fin = setTimeout(taire, ms); }
function taire() { clearTimeout(fin); $('message').hidden = true; }
$('message').onclick = taire;
function montrerRubrique() {
  document.querySelectorAll('#rubriques [data-r]').forEach(b => b.setAttribute('aria-selected', b.dataset.r === etat.rubrique));
  document.querySelectorAll('#filtres [data-b]').forEach(b => { b.hidden = (b.dataset.b in etat.types) !== nuit(); });
}
document.querySelectorAll('#rubriques [data-r]').forEach(b => { b.onclick = () => { etat.rubrique = b.dataset.r; garder(); montrerRubrique(); dessiner(); $('liste').scrollTop = 0; }; });
montrerRubrique();
document.querySelectorAll('#filtres [data-b]').forEach(b => {
  const choix = b.dataset.b in etat.types ? etat.types : etat.marques;
  b.setAttribute('aria-pressed', choix[b.dataset.b]);
  b.onclick = () => { const m = b.dataset.b; choix[m] = !choix[m]; b.setAttribute('aria-pressed', choix[m]); garder(); dessiner(); };
});
// Touche Retour du téléphone : ferme ce qui est ouvert ; renvoie false s'il n'y a rien à fermer.
window.retour = () => {
  if (!$('fiche').hidden) { fermerFiche(); return true; }
  if (!$('propositions').hidden) { $('propositions').hidden = true; return true; }
  if (base) { effacerTrajet(); return true; }
  return false;
};
window.addEventListener('resize', () => carte.invalidateSize());
async function charger() {
  try { donnees = await (await fetch('/donnees/bornes.json?' + Date.now())).json(); } catch { dire('Liste des bornes illisible. Réinstallez l’application.', 20000); }
}
(async () => {
  // « Ma position » enregistrée hier n'est plus la bonne : on la redemande.
  const repris = etat.depart && etat.arrivee ? etat.trajet : null;
  if (!repris && etat.depart && etat.depart.nom === 'Ma position') etat.depart = null;
  for (const c of ['depart', 'arrivee']) if (etat[c]) $(c).value = etat[c].nom;
  await charger(); dessiner();
  // Une fois par jour ; tant qu'une nouvelle version n'est pas installée, le bandeau revient le lendemain.
  if (etat.verifie !== jour()) Android.chercherVersion();
  if (!repris) return;
  const n = ++numero;
  dire('Reprise de votre trajet…', 45000);
  try {
    const e = retrouver(repris.etapes), t = await itineraire(e), b = e.length ? await itineraire([], t.moteur) : t;
    if (n !== numero) return;
    base = b; trajet = t; etapes = e; envoyes = repris.envoyes || [];
    taire(); tracer(); carte.fitBounds(trace.getBounds(), { padding: [30, 30] });
  } catch (x) { if (n === numero) dire('Trajet précédent non repris : ' + x.message + '.'); }
})();
