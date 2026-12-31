'use strict';
// Calculs purs (sans carte ni réseau).
const Calculs = {
  // Points de charge retenus pour un site. Autres : de 100 kW à `max` ; Lidl : à partir de `lidlMin`.
  // `lidlMin` 0 : plus de 22 kW, ou puissance inconnue mais prise CCS déclarée ; -1 : aussi toutes les puissances inconnues.
  // Tesla ne déclare que du 250 kW : ses bornes ne sont pas plafonnées, on les masque avec le bouton Tesla.
  retenus(site, max, lidlMin = 0) {
    let nb = 0, kw = 0, sortes = 0;
    // Hébergement : bornes lentes ; 0 = puissance non déclarée.
    if (site.b === 'hotel' || (site.b === 'lidl' && lidlMin <= 0)) {
      if (site.b === 'lidl' && !lidlMin && !site.ccs && !Object.keys(site.p).some(p => +p)) return null;
      for (const [p, n] of Object.entries(site.p)) { nb += n; kw = Math.max(kw, +p); sortes++; } return { nb, kw, mixte: sortes > 1 }; }
    for (const [p, n] of Object.entries(site.p)) {
      const v = +p;
      if (site.b === 'lidl' ? v < lidlMin : v < 100 || (site.b !== 'tesla' && v > max)) continue;
      nb += n; kw = Math.max(kw, v); sortes++;
    }
    return kw ? { nb, kw, mixte: sortes > 1 } : null;
  },

  // Distances cumulées (m) le long d'un tracé [[lon,lat],…]
  cumul(c) {
    const r = [0];
    for (let i = 1; i < c.length; i++) {
      const k = Math.cos(c[i][1] * Math.PI / 180);
      r.push(r[i - 1] + Math.hypot((c[i][0] - c[i - 1][0]) * k, c[i][1] - c[i - 1][1]) * 111320);
    }
    return r;
  },

  // Point du tracé le plus proche : { ecart (m), pos (m depuis le départ) }
  projeter(lat, lon, c, cum) {
    const k = Math.cos(lat * Math.PI / 180);
    let best = Infinity, pos = 0;
    for (let i = 1; i < c.length; i++) {
      const ax = (c[i - 1][0] - lon) * k, ay = c[i - 1][1] - lat, bx = (c[i][0] - lon) * k, by = c[i][1] - lat;
      const dx = bx - ax, dy = by - ay, l = dx * dx + dy * dy;
      const t = l ? Math.max(0, Math.min(1, -(ax * dx + ay * dy) / l)) : 0;
      const d = (ax + t * dx) ** 2 + (ay + t * dy) ** 2;
      if (d < best) { best = d; pos = cum[i - 1] + t * (cum[i] - cum[i - 1]); }
    }
    return { ecart: Math.sqrt(best) * 111320, pos };
  },

  // Le tracé relie-t-il bien les points demandés ? L'IGN s'arrête à la frontière sans le signaler.
  relie(c, dep, arr) {
    const d = (p, [x, y]) => Math.hypot((x - p.lon) * Math.cos(p.lat * Math.PI / 180), y - p.lat) * 111320;
    return c.length > 1 && d(dep, c[0]) < 3000 && d(arr, c[c.length - 1]) < 3000;
  },

  // Sites à moins de `largeur` mètres du tracé, dans l'ordre du trajet
  surTrajet(sites, c, cum, largeur) {
    let x0 = 180, x1 = -180, y0 = 90, y1 = -90;
    for (const [x, y] of c) { x0 = Math.min(x0, x); x1 = Math.max(x1, x); y0 = Math.min(y0, y); y1 = Math.max(y1, y); }
    const my = largeur / 111320, mx = my / Math.cos(Math.max(Math.abs(y0), Math.abs(y1)) * Math.PI / 180);
    const r = [];
    for (const s of sites) {
      if (s.lo < x0 - mx || s.lo > x1 + mx || s.la < y0 - my || s.la > y1 + my) continue;
      const p = Calculs.projeter(s.la, s.lo, c, cum);
      if (p.ecart <= largeur) r.push({ s, ...p });
    }
    return r.sort((a, b) => a.pos - b.pos);
  },

  // Plus long tronçon sans borne, départ et arrivée compris
  plusLongVide(positions, total) {
    let de = 0, r = { de: 0, a: total };
    let max = -1;
    for (const p of [...positions, total]) { if (p - de > max) { max = p - de; r = { de, a: p }; } de = p; }
    return r;
  },
};
if (typeof module !== 'undefined') module.exports = Calculs;
