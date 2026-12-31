package fr.rv.bornes

import java.io.Reader
import java.text.Normalizer
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot

/**
 * Extrait de la base nationale IRVE (CSV data.gouv.fr) les sites Tesla de 100 kW et plus, les sites Lidl de plus de 22 kW,
 * les autres enseignes de 100 à 175 kW (Leclerc compris), et les hébergements ayant une borne lente (50 kW au plus) pour la nuit.
 * Aucune dépendance Android : le même code sert dans l'appli et pour fabriquer bornes.json.
 */
object Extracteur {
    const val PUISSANCE_MINI = 100.0
    const val PUISSANCE_MAXI_AUTRES = 175.0
    const val PUISSANCE_LENTE = 22
    const val PUISSANCE_MAXI_NUIT = 50.0
    private const val RAYON_SITE_M = 150.0

    class Hebergement(val lat: Double, val lon: Double, val type: String, val nom: String, val tel: String, val web: String) {
        val mots = mots(nom)
    }



    private class Site(
        val marque: String, val lat: Double, val lon: Double, val nom: String,
        val adresse: String, val operateur: String,
    ) {
        val puissances = sortedMapOf<Int, Int>()
        var pays = "FR"; var type = ""; var tel = ""; var web = ""
        var tarif = ""; var horaires = ""; var acces = ""; var date = ""; var source = "IRVE"
        var ccs = false; var cb = false; var gratuit = false
    }

    /** « avenue du Maréchal Leclerc », « place Leclerc »… : des rues, pas des magasins. */
    private val RUE = Regex(
        "(g[eé]n[eé]ral|mar[eé]chal|\\b(mal|mar|mle|gal|gén|gen|division|avenue|av|rue|boulevard|bd|place|cours|quai|allées?|route|r))\\b\\.?" +
            "\\s+((du|de|la|le|général|general|gal|maréchal|marechal|mal|philippe)\\.?\\s+)*leclerc", RegexOption.IGNORE_CASE)

    /** « E.Leclerc », toujours l'enseigne ; le E ne doit pas finir un autre mot (« rue Leclerc »). */
    private val E_LECLERC = Regex("(^|[^\\p{L}])e[. ]{1,2}leclerc", RegexOption.IGNORE_CASE)

    fun citeLeclerc(texte: String): Boolean =
        RUE.replace(texte, " ").contains("leclerc", ignoreCase = true)

    private const val LIEU = "(de l['’ ]?|du |des |de la |de |d['’])?"
    /** Hôtel de ville, rue de l'Hôtel, parking du camping… : pas des hébergements. */
    private val PAS_HEBERGEMENT = Regex(
        "h[oôÔ]tel[s]?[ -]*(de |du |des |de la |d['’]|de l['’])?[ -]*(ville|d[ée]partement|r[ée]gion|police|m[ée]tropole|agglo\\p{L}*|imp[oô]ts|finances|postes?|ventes?|monnaies?|entreprises?|dieu|communautaire|communaut[ée])" +
            "|(rue|avenue|av\\.?|place|pl\\.?|route|chemin|impasse|all[ée]es?|boulevard|bd|quai|square|passage) " + LIEU + "(grand |vieil |ancien )?(h[oôÔ]tel|camping|g[iîÎ]te|auberge|logis|mercure|ch[aâ]teau)" +
            "|parking " + LIEU + "h[oôÔ]tel|camping[- ]?car|nouveau logis", RegexOption.IGNORE_CASE)
    private val HEBERGEMENT = Regex(
        "h[oôÔ]tel|hostel|camping|\\bg[iîÎ]tes?\\b|chambres? d['’ ]?h[oôÔ]te|\\bauberges?\\b|village (de )?vacances|r[ée]sidence de tourisme|(^|- )logis\\b|glamping|bed (&|and) breakfast" +
            "|\\b(ibis|novotel|mercure|campanile|kyriad|b ?& ?b|best western|premi[eèÈ]re classe|holiday inn|radisson|pullman|sofitel|relais.{1,4}ch[aâ]teaux|golden tulip|center parcs|belambra|huttopia|vvf|appart['’ ]?city)\\b",
        RegexOption.IGNORE_CASE)
    private val CAMPING = Regex("camping|huttopia|glamping", RegexOption.IGNORE_CASE)
    private val AUTRE = Regex("g[iîÎ]te|chambres? d|auberge|hostel\\b|village|vvf|belambra|center parcs|breakfast", RegexOption.IGNORE_CASE)

    fun estHebergement(texte: String): Boolean = texte.isNotEmpty() && HEBERGEMENT.containsMatchIn(PAS_HEBERGEMENT.replace(texte, " "))

    private val MOTS_VIDES = setOf("hotel", "hotels", "camping", "gite", "gites", "auberge", "restaurant", "chambre", "chambres", "hotes", "saint", "sainte",
        "logis", "ville", "parking", "borne", "bornes", "france", "domaine", "residence", "avec", "vianeo", "engie", "powered", "driveco", "greenspot", "totem")

    private fun mots(s: String): Set<String> =
        Normalizer.normalize(s.replace(Regex("b ?& ?b", RegexOption.IGNORE_CASE), "bandb"), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
            .lowercase(Locale.ROOT).split(Regex("[^a-z0-9]+")).filter { it.length >= 4 && it !in MOTS_VIDES }.toSet()

    /** Retire les mentions d'exploitant et les numéros de borne : « ENGIE Vianeo - B&B HOTEL MORLAIX » → « B&B HOTEL MORLAIX ». */
    fun nettoyer(nom: String): String = nom
        .replace(Regex("^(ENGIE Vianeo|Indelec|e-?Totem|Greenspot|Bump|Borne-Elec\\.fr|borneco|Freshmile|Izivia( \\p{L}+)?|Porsche Destination Charging)[ -]+", RegexOption.IGNORE_CASE), "")
        .replace(Regex(" *- *powered by.*$| *- *\\d+ ?kW.*$", RegexOption.IGNORE_CASE), "")
        .replace(Regex("( *- *\\d{5})?( *- *\\d{0,2}| +[A-Z]-?\\d)?$"), "")
        .replace('_', ' ').trim().ifEmpty { nom }

    fun lireHebergements(texte: String): List<Hebergement> = texte.lines().filter { it.isNotBlank() }.map {
        val c = it.split(';'); Hebergement(c[0].toDouble(), c[1].toDouble(), c[2], c[3], c[4], c[5])
    }

    fun distance(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double =
        hypot((aLat - bLat) * 111320, (aLon - bLon) * 111320 * cos(aLat * PI / 180))


    /** Lecture d'un CSV ligne à ligne : guillemets, virgules et retours à la ligne protégés. */
    fun lireCsv(entree: Reader, ligne: (List<String>) -> Unit) {
        val r = entree.buffered(1 shl 16)
        val champs = ArrayList<String>(64)
        val sb = StringBuilder()
        var protege = false
        var c = r.read()
        while (c != -1) {
            val ch = c.toChar()
            if (protege) {
                if (ch == '"') {
                    c = r.read()
                    if (c == '"'.code) sb.append('"') else { protege = false; continue }
                } else sb.append(ch)
            } else when (ch) {
                '"' -> protege = true
                ',' -> { champs.add(sb.toString()); sb.setLength(0) }
                '\r' -> {}
                '\n' -> { champs.add(sb.toString()); sb.setLength(0); ligne(champs); champs.clear() }
                else -> sb.append(ch)
            }
            c = r.read()
        }
        if (sb.isNotEmpty() || champs.isNotEmpty()) { champs.add(sb.toString()); ligne(champs) }
    }

    /** Le fichier Tesla est publié avec des accents abîmés (« Accčs », « ŕ »). */
    private fun propre(s: String) = s.replace('č', 'è').replace('ŕ', 'à').replace('ę', 'ê').replace('ů', 'ù')
        .replace(Regex("\\s+"), " ").trim()

    private fun vrai(s: String) = s.equals("true", true) || s == "1"

    fun extraire(csv: Reader, hebergements: List<Hebergement>, complement: String, date: String): String {
        var col: Map<String, Int> = emptyMap()
        val sites = ArrayList<Site>()
        val vus = HashSet<String>()
        // Sites rangés par case d'environ 500 m : on ne compare une borne qu'à ses voisines.
        val cases = HashMap<Long, ArrayList<Site>>()
        fun case(lat: Double, lon: Double, dy: Int = 0, dx: Int = 0) =
            (floor(lat * 200).toLong() + dy) * 1_000_000 + floor(lon * 200).toLong() + dx
        fun voisins(lat: Double, lon: Double) = sequence {
            for (dy in -1..1) for (dx in -1..1) cases[case(lat, lon, dy, dx)]?.let { yieldAll(it) }
        }
        fun ajouter(s: Site) { sites.add(s); cases.getOrPut(case(s.lat, s.lon)) { ArrayList() }.add(s) }
        val connus = HashMap<String, Boolean>()   // les mêmes noms reviennent à chaque borne d'un site

        lireCsv(csv) { l ->
            if (col.isEmpty()) {
                col = l.mapIndexed { i, n -> n.trim('\uFEFF', ' ') to i }.toMap()
                for (n in listOf("nom_enseigne", "puissance_nominale", "consolidated_latitude"))
                    require(n in col) { "Colonne $n absente : le format de la base a changé" }
                return@lireCsv
            }
            fun v(n: String) = col[n]?.let { l.getOrNull(it) } ?: ""

            var kw = v("puissance_nominale").replace(',', '.').toDoubleOrNull() ?: return@lireCsv
            if (kw > 1000) kw /= 1000            // certains exploitants déclarent des watts
            if (kw < 0) return@lireCsv         // 0 = non déclarée
            val lat = v("consolidated_latitude").toDoubleOrNull() ?: return@lireCsv
            val lon = v("consolidated_longitude").toDoubleOrNull() ?: return@lireCsv
            if (lat == 0.0 && lon == 0.0) return@lireCsv

            val nom = propre(v("nom_station"))
            val adresse = propre(v("adresse_station"))
            val exploitant = listOf(v("nom_enseigne"), v("nom_operateur"), v("nom_amenageur"))

            val enseigne = when {
                exploitant.any { it.contains("tesla", true) } -> "tesla"
                exploitant.any { it.contains("lidl", true) } || nom.contains("lidl", true) -> "lidl"
                exploitant.any(::citeLeclerc) || E_LECLERC.containsMatchIn(nom) || E_LECLERC.containsMatchIn(adresse) ||
                    (citeLeclerc(nom) && !RUE.containsMatchIn(adresse)) -> "leclerc"
                else -> null
            }
            var fiche: Hebergement? = null
            var nomNuit = ""
            val marque = if (enseigne == "lidl") "lidl" else if (kw >= PUISSANCE_MINI) {
                if (enseigne == "tesla") "tesla" else if (kw <= PUISSANCE_MAXI_AUTRES) "autres" else return@lireCsv
            } else {
                if (enseigne != null || kw > PUISSANCE_MAXI_NUIT) return@lireCsv
                val champ = listOf(nom, propre(v("nom_enseigne")), propre(v("nom_amenageur"))).firstOrNull { connus.getOrPut(it) { estHebergement(it) } }
                if (champ == null && !v("implantation_station").contains("la client", true)) return@lireCsv
                val proches = hebergements.filter { kotlin.math.abs(it.lat - lat) < 0.003 && distance(lat, lon, it.lat, it.lon) < 250 }
                if (champ != null) {
                    val m = mots("$nom $champ")
                    // La fiche OSM (téléphone, site) n'est reprise que si le nom concorde, ou s'il n'y a qu'un seul voisin immédiat.
                    fiche = proches.map { it to it.mots.intersect(m).size }.filter { it.second > 0 }
                        .maxWithOrNull(compareBy({ it.second }, { -distance(lat, lon, it.first.lat, it.first.lon) }))?.first
                        ?: proches.singleOrNull()?.takeIf { distance(lat, lon, it.lat, it.lon) < 80 }
                    nomNuit = fiche?.nom ?: nettoyer(champ)
                } else {
                    fiche = proches.minByOrNull { distance(lat, lon, it.lat, it.lon) }?.takeIf { distance(lat, lon, it.lat, it.lon) < 60 } ?: return@lireCsv
                    nomNuit = fiche!!.nom
                }
                "hotel"
            }
            // Un même point de charge est parfois publié par deux plateformes.
            val id = v("id_pdc_itinerance").uppercase(Locale.ROOT).filter(Char::isLetterOrDigit)
            if (id.length > 5 && !vus.add(id)) return@lireCsv

            val operateur = propre(v("nom_enseigne").ifBlank { v("nom_operateur") })
            val site = voisins(lat, lon).firstOrNull {
                it.marque == marque && (if (marque == "hotel") it.nom.equals(nomNuit, true) else it.operateur.equals(operateur, true)) && distance(it.lat, it.lon, lat, lon) < RAYON_SITE_M
            } ?: run {
                val ville = propre(v("consolidated_code_postal") + " " + v("consolidated_commune"))
                val commune = v("consolidated_commune")
                val complete = if (commune.isNotBlank() && !adresse.contains(commune, true)) "$adresse, $ville" else adresse
                val enseigneNom = if (enseigne == "leclerc" && !nom.contains("leclerc", true)) "E.Leclerc $nom" else nom
                Site(marque, lat, lon, nomNuit.ifEmpty { enseigneNom.removeSuffix(", France") }, complete, operateur).also { s ->
                    if (marque == "hotel") {
                        s.type = fiche?.type ?: if (CAMPING.containsMatchIn(nomNuit)) "camping" else if (AUTRE.containsMatchIn(nomNuit)) "autre" else "hotel"
                        s.tel = fiche?.tel ?: ""; s.web = fiche?.web ?: ""
                    }
                    ajouter(s)
                }
            }
            site.puissances.merge(Math.round(kw).toInt(), 1, Int::plus)
            if (site.tarif.isEmpty()) site.tarif = propre(v("tarification")).take(200)
            if (site.horaires.isEmpty()) site.horaires = propre(v("horaires"))
            if (site.acces.isEmpty()) site.acces = propre(v("condition_acces"))
            if (v("date_maj") > site.date) site.date = v("date_maj")
            site.ccs = site.ccs || vrai(v("prise_type_combo_ccs"))
            site.cb = site.cb || vrai(v("paiement_cb"))
            site.gratuit = site.gratuit || vrai(v("gratuit"))
        }

        // Superchargeurs et Lidl d'Europe, hébergements connus d'OpenStreetMap mais absents de la base nationale.
        complement.lines().filter { it.isNotBlank() }.forEach { t ->
            val c = t.split(';')
            val lat = c[1].toDouble(); val lon = c[2].toDouble()
            if (sites.none { it.marque == c[0] && distance(it.lat, it.lon, lat, lon) < when (c[0]) { "hotel" -> 200; "lidl" -> 300; else -> 600 } })
                sites.add(Site(c[0], lat, lon, c[3], c[4], when (c[0]) { "tesla" -> "TESLA SUPERCHARGER"; "lidl" -> c[8]; else -> "" }).apply {
                    // Lidl : « 22:2/150:4 » (puissance:nombre) ; 0 = non déclaré.
                    if (c[0] == "lidl") c[6].split('/').forEach { val (p, n) = it.split(':'); puissances[p.toInt()] = n.toInt() }
                    else puissances[c[6].toInt()] = c[5].toInt()
                    ccs = if (c[0] == "lidl") c[9] == "1" else c[0] != "hotel"
                    source = if (c[0] == "lidl") c[10] else "OSM"
                    if (c[0] == "tesla" || c[0] == "lidl") pays = c.getOrElse(7) { "FR" }
                    if (c[0] == "hotel") { type = c[7]; tel = c[8]; web = c[9] }
                })
        }
        // Lidl : pas de borne lente. Retirées ici seulement, pour que le complément ne ramène pas un site déjà écarté.
        for (s in sites) if (s.marque == "lidl") {
            // 20 kW est une prise CCS lente : ce qui reste non déclaré à côté est de l'alternatif, encore plus lent.
            val lent = 20 in s.puissances
            s.puissances.keys.removeAll { it in 1..PUISSANCE_LENTE || (it == 0 && lent) }
        }
        sites.removeAll { it.marque == "lidl" && it.puissances.isEmpty() }
        for (m in listOf("tesla", "autres", "lidl"))
            check(sites.any { it.marque == m }) { "Aucune borne $m dans le fichier reçu" }

        return buildString {
            append("{\"date\":").append(q(date)).append(",\"sites\":[")
            sites.forEachIndexed { i, s ->
                if (i > 0) append(",\n")
                append("{\"b\":").append(q(s.marque)).append(",\"n\":").append(q(s.nom)).append(",\"a\":").append(q(s.adresse))
                append(",\"la\":").append(String.format(Locale.ROOT, "%.6f", s.lat))
                append(",\"lo\":").append(String.format(Locale.ROOT, "%.6f", s.lon))
                append(",\"o\":").append(q(s.operateur)).append(",\"p\":{")
                append(s.puissances.entries.joinToString(",") { "\"${it.key}\":${it.value}" }).append("}")
                append(",\"t\":").append(q(s.tarif)).append(",\"h\":").append(q(s.horaires)).append(",\"c\":").append(q(s.acces))
                append(",\"m\":").append(q(s.date)).append(",\"s\":").append(q(s.source))
                append(",\"ccs\":").append(s.ccs).append(",\"cb\":").append(s.cb).append(",\"g\":").append(s.gratuit)
                if (s.pays != "FR") append(",\"y\":").append(q(s.pays))
                if (s.marque == "hotel") append(",\"k\":").append(q(s.type)).append(",\"tel\":").append(q(s.tel)).append(",\"web\":").append(q(s.web))
                append("}")
            }
            append("]}")
        }
    }

    private fun q(s: String) = buildString {
        append('"')
        for (c in s) when {
            c == '"' || c == '\\' -> append('\\').append(c)
            c < ' ' -> append(' ')
            else -> append(c)
        }
        append('"')
    }
}
