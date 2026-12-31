package fr.rv.bornes

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.StringReader
import java.time.LocalDate

class ExtracteurTest {
    private val tete = "nom_enseigne,nom_operateur,nom_amenageur,nom_station,adresse_station,puissance_nominale," +
        "consolidated_latitude,consolidated_longitude,id_pdc_itinerance\n"
    private val socle = "TESLA SUPERCHARGER,TESLA,TESLA,Lyon,rue A,250,45.7,4.8,FRTSL001\n" +
        "LIDL,LIDL,LIDL,Lidl Lyon,rue B,120,45.8,4.8,FRLDL001\n" +
        "Izivia,Izivia,X,E.Leclerc Lyon,rue C,150,45.9,4.8,FRIZV001\n"

    private fun ex(lignes: String, comp: String = "", heb: List<Extracteur.Hebergement> = emptyList()) =
        Extracteur.extraire(StringReader(tete + socle + lignes), heb, comp, "2026-12-30")

    private fun nb(json: String) = Regex("\"b\":").findAll(json).count()

    @Test fun ruesLeclercEcartees() {
        for (s in listOf("Avenue du Général Leclerc", "27 av. du Maréchal Leclerc", "Place Leclerc", "Cours du Maréchal Leclerc",
            "Av. Du Maréchal Leclerc 27", "rue Gal Leclerc", "Boulevard du Général Leclerc", "Division Leclerc"))
            assertFalse(s, Extracteur.citeLeclerc(s))
        for (s in listOf("E.Leclerc - Chécy", "Bois-d'Arcy - E.Leclerc", "LECLERC ROQUES - P3", "CCE.Leclerc", "E. Leclerc avenue du Général Leclerc"))
            assertTrue(s, Extracteur.citeLeclerc(s))
    }

    @Test fun csvAvecGuillemetsEtRetours() {
        val l = ArrayList<List<String>>()
        Extracteur.lireCsv(StringReader("a,\"b, \"\"c\"\"\nd\",e\r\n1,,3")) { l.add(it.toList()) }
        assertEquals(listOf(listOf("a", "b, \"c\"\nd", "e"), listOf("1", "", "3")), l)
    }

    @Test fun puissanceDoublonsEtRegroupement() {
        assertEquals(3, nb(ex("")))
        assertEquals("Lidl 22 kW ignoré", 3, nb(ex("LIDL,LIDL,LIDL,Lidl X,r,22,44.0,4.0,FRLDL9\n")))
        for ((kw, n) in listOf(60 to 3, 99 to 3, 100 to 4, 175 to 4, 176 to 3, 350 to 3))
            assertEquals("Autres $kw kW", n, nb(ex("Izivia,Izivia,X,Fast,r,$kw,44.0,4.0,FRIZV9\n")))
        assertTrue("même site regroupé", ex("LIDL,LIDL,LIDL,Lidl Lyon,rue B,120,45.8001,4.8,FRLDL002\n").contains("\"120\":2"))
        assertTrue("doublon ignoré", ex("LIDL,LIDL,LIDL,Lidl Lyon,rue B,120,45.8,4.8,FR*LDL*001\n").contains("\"120\":1"))
        assertTrue("watts convertis", ex("LIDL,LIDL,LIDL,Lidl Y,r,150000,44.0,4.0,FRLDL003\n").contains("\"150\":1"))
    }

    @Test fun autresEtComplement() {
        val leclerc = ex("Total,Total,X,Massy,\"CC E.Leclerc, Massy\",150,44.0,4.0,FRTOT001\n")
        assertFalse("plus de catégorie Leclerc", leclerc.contains("\"b\":\"leclerc\""))
        assertTrue("Leclerc rangé dans Autres", leclerc.contains("\"b\":\"autres\",\"n\":\"E.Leclerc Massy\""))
        val lidl = ex("", comp = "lidl;52.5;13.4;Berlin;Hauptstr. 1, Berlin;6;22:2/150:4;DE;Lidl;1;OSM")
        assertFalse("Lidl lent écarté sans revenir par le complément", ex("LIDL,LIDL,LIDL,Lidl X,r,22,44.0,4.0,FRLDL9\n", comp = "lidl;44.0;4.0;Lidl X;r;2;0:2;FR;Lidl;0;OSM").contains("Lidl X"))
        assertFalse(ex("", comp = "lidl;38.0;23.0;Grèce;r;3;0:1/20:2;GR;Lidl;1;OSM").contains("Grèce"))
        assertTrue("puissance inconnue gardée", ex("", comp = "lidl;52.5;13.4;Berlin;r;2;0:2/22:1;DE;Lidl;1;OSM").contains("\"p\":{\"0\":2}"))
        assertTrue(lidl.contains("\"p\":{\"150\":4}") && lidl.contains("\"y\":\"DE\""))
        assertEquals("déjà connu", 3, nb(ex("", comp = "tesla;45.701;4.8;SC;Lyon;8;250")))
        assertTrue(ex("", comp = "tesla;52.5;13.4;Berlin;Berlin;8;250;DE").contains("\"y\":\"DE\""))
        assertFalse(ex("").contains("\"y\":"))
        assertEquals(4, nb(ex("", comp = "tesla;43.0;4.8;SC;Sète;8;250")))
    }

    @Test fun hebergements() {
        for (s in listOf("Parking Hôtel de Ville", "SAEMES - Parking Hôtel de Ville", "Rue de l'Hôtel", "Hôtel du Département", "Aire de camping-car",
            "Place du Camping", "HOTEL DE VILLE", "Avenue de l'Hôtel de Ville", "Hôtel-Dieu", "Mairie", "Nouveau Logis", "AUBERGENVILLE - Rue de Montgardé", "Hôtel d'entreprises"))
            assertFalse(s, Extracteur.estHebergement(s))
        for (s in listOf("Hôtel de la Plage", "B&B HOTEL MORLAIX", "Ibis Budget - Saint Etienne", "Camping Les Pins", "Gîte du Moulin", "KYRIAD - LORMONT",
            "Logis Hostellerie Bressane", "Chambre d'hôtes La Source", "Auberge du Lac", "hotelF1 - Oullins", "Hôtel de Ville - Hôtel Ibis"))
            assertTrue(s, Extracteur.estHebergement(s))
        assertEquals("B&B HOTEL MORLAIX", Extracteur.nettoyer("ENGIE Vianeo - B&B HOTEL MORLAIX"))
        assertEquals("Kyriad - Pontarlier", Extracteur.nettoyer("Kyriad - Pontarlier - powered by DRIVECO"))
        assertEquals("Hotel Aquilon", Extracteur.nettoyer("Hotel Aquilon - 44600 - 5"))
        val h = "X,X,X,Hôtel Aquilon - 5,r,22,44.0,4.0,FRHOT001\n"
        assertTrue(ex(h).contains("\"k\":\"hotel\""))
        assertTrue("hôtel sans puissance déclarée gardé", ex(h.replace(",22,", ",0,")).contains("\"p\":{\"0\":1}"))
        assertEquals("Lidl 22 kW n'est pas un hôtel", 3, nb(ex("LIDL,LIDL,LIDL,Lidl Hôtel,r,22,44.0,4.0,FRLDL7\n")))
        assertEquals("charge rapide rangée dans Autres", 4, nb(ex(h.replace(",22,", ",150,"))))
        assertFalse(ex(h.replace(",22,", ",150,")).contains("\"b\":\"hotel\""))
        val osm = listOf(Extracteur.Hebergement(44.0008, 4.0, "hotel", "Campanile", "01", ""), Extracteur.Hebergement(44.001, 4.0, "hotel", "Aquilon", "02", ""))
        assertTrue("fiche au nom concordant", ex(h, heb = osm).contains("\"tel\":\"02\""))
    }

    @Test fun fichierInattenduRefuse() {
        assertThrows(IllegalArgumentException::class.java) { Extracteur.extraire(StringReader("a,b\n1,2\n"), emptyList(), "", "") }
        assertThrows(IllegalStateException::class.java) { Extracteur.extraire(StringReader(tete), emptyList(), "", "") }
    }

    /** Fabrique assets/bornes.json : gradlew testReleaseUnitTest -PcsvIrve=chemin\irve.csv */
    @Test fun fabriquerDonnees() {
        val csv = System.getProperty("csvIrve").orEmpty()
        assumeTrue(csv.isNotEmpty())
        val a = File(System.getProperty("assets")!!)
        val t = System.currentTimeMillis()
        val json = File(csv).reader().use {
            Extracteur.extraire(it, Extracteur.lireHebergements(File(a, "hebergements.txt").readText()), File(a, "complement.txt").readText(), LocalDate.now().toString())
        }
        File(a, "bornes.json").writeText(json)
        println("bornes.json : ${nb(json)} sites, ${json.length / 1024} Ko, ${System.currentTimeMillis() - t} ms")
    }
}
