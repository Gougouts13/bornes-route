package fr.rv.bornes

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : AppCompatActivity() {
    private lateinit var web: WebView
    private val majEnCours = AtomicBoolean(false)
    private val installEnCours = AtomicBoolean(false)
    @Volatile private var nouvelle: MiseAJour.Version? = null
    private var reponsePosition: ((Boolean) -> Unit)? = null

    private val fichierMaj get() = File(filesDir, "bornes.json")

    private val demandePosition = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        reponsePosition?.invoke(r.values.any { it })
        reponsePosition = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this)
        val cadre = FrameLayout(this).apply { setBackgroundColor(Color.WHITE); addView(web) }
        setContentView(cadre)
        WindowCompat.getInsetsController(window, cadre).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        ViewCompat.setOnApplyWindowInsetsListener(cadre) { v, i ->
            val b = i.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            v.setPadding(b.left, b.top, b.right, b.bottom)
            WindowInsetsCompat.CONSUMED
        }

        val assets = WebViewAssetLoader.AssetsPathHandler(this)
        val chargeur = WebViewAssetLoader.Builder()
            .addPathHandler("/donnees/") { bornes() }
            .addPathHandler("/assets/", assets)
            .build()

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            setGeolocationEnabled(true)
            allowFileAccess = false
            allowContentAccess = false
            textZoom = 100
            // Les serveurs OpenStreetMap demandent que chaque appli s'identifie.
            userAgentString += " RVBornes/" + packageManager.getPackageInfo(packageName, 0).versionName
        }
        web.addJavascriptInterface(Pont(), "Android")
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
                chargeur.shouldInterceptRequest(request.url)

            // Seules nos pages s'affichent dans l'appli ; tout autre lien part au navigateur.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (request.url.host == "appassets.androidplatform.net") return false
                ouvrir(request.url)
                return true
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
                val droits = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                if (droits.any { ContextCompat.checkSelfPermission(this@MainActivity, it) == PackageManager.PERMISSION_GRANTED }) {
                    callback.invoke(origin, true, false)
                } else {
                    reponsePosition = { ok -> callback.invoke(origin, ok, false) }
                    demandePosition.launch(droits)
                }
            }
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                web.evaluateJavascript("window.retour ? retour() : false") { if (it != "true") finish() }
            }
        })
        web.loadUrl("https://appassets.androidplatform.net/assets/www/index.html")
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }

    /** Données mises à jour depuis le téléphone si elles existent, sinon celles livrées avec l'appli. */
    private fun bornes(): WebResourceResponse {
        val livrees = assets.open("bornes.json")
        val flux = try {
            if (fichierMaj.exists() && fichierMaj.lastModified() > packageManager.getPackageInfo(packageName, 0).lastUpdateTime && dateDe(fichierMaj.inputStream()) >= dateDe(assets.open("bornes.json"))) fichierMaj.inputStream() else livrees
        } catch (e: Exception) { livrees }
        return WebResourceResponse("application/json", "utf-8", flux)
    }

    private fun dateDe(flux: java.io.InputStream): String =
        flux.use { val t = ByteArray(40); val n = it.read(t); String(t, 0, maxOf(n, 0)) }.substringAfter("\"date\":\"").substringBefore('"')

    private fun ouvrir(uri: Uri) {
        try { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
        catch (e: ActivityNotFoundException) { Toast.makeText(this, "Aucune application de navigation installée", Toast.LENGTH_LONG).show() }
    }

    private fun annoncer(ok: Boolean, message: String) = runOnUiThread {
        if (!isDestroyed) web.evaluateJavascript("finMaj($ok, ${JSONObject.quote(message)})", null)
    }

    private fun js(code: String) = runOnUiThread { if (!isDestroyed) web.evaluateJavascript(code, null) }

    inner class Pont {
        @JavascriptInterface fun version(): String = BuildConfig.VERSION_NAME

        /** Cherche une nouvelle version sur GitHub ; répond par versionTrouvee(nom, notes) ou versionAbsente(erreur). */
        @JavascriptInterface fun chercherVersion() {
            Thread {
                try {
                    val v = MiseAJour.derniere()?.takeIf { it.code > BuildConfig.VERSION_CODE }
                    nouvelle = v
                    js(if (v == null) "versionAbsente('')" else "versionTrouvee(${JSONObject.quote(v.nom)}, ${JSONObject.quote(v.notes)})")
                } catch (e: Exception) { js("versionAbsente('pas de réponse de GitHub, vérifiez la connexion Internet')") }
            }.start()
        }

        @JavascriptInterface fun installerVersion() {
            val v = nouvelle ?: return
            if (!installEnCours.compareAndSet(false, true)) return
            Thread {
                try {
                    MiseAJour.installer(this@MainActivity, v) { js("versionProgres($it)") }
                    js("versionPrete()")
                } catch (e: Exception) { js("versionEchec(${JSONObject.quote(e.message ?: "pas de connexion")})") }
                finally { installEnCours.set(false) }
            }.start()
        }

        /** Ouvre l'appli de navigation (Google Maps, Waze…) vers une borne. */
        @JavascriptInterface fun yAller(lat: Double, lon: Double, nom: String) = runOnUiThread {
            ouvrir(Uri.parse("geo:$lat,$lon?q=$lat,$lon(${Uri.encode(nom)})"))
        }

        @JavascriptInterface fun ouvrirTrajet(url: String) {
            if (url.startsWith("https://www.google.com/maps/dir/")) runOnUiThread { ouvrir(Uri.parse(url)) }
        }

        /** Menu de partage d'Android : SMS, WhatsApp, courriel… */
        @JavascriptInterface fun partager(texte: String) = runOnUiThread {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, texte), "Partager le trajet"))
        }

        /** Partage vers l'appli Tesla, qui transmet la destination à la voiture ; sinon, menu de partage. */
        @JavascriptInterface fun partagerTesla(texte: String) = runOnUiThread {
            val envoi = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, texte)
            try { startActivity(Intent(envoi).setPackage("com.teslamotors.tesla")) }
            catch (e: ActivityNotFoundException) {
                Toast.makeText(this@MainActivity, "Appli Tesla introuvable : choisissez une autre application", Toast.LENGTH_LONG).show()
                startActivity(Intent.createChooser(envoi, "Partager la destination"))
            }
        }

        @JavascriptInterface fun mettreAJour() {
            if (!majEnCours.compareAndSet(false, true)) return
            Thread {
                try {
                    val c = URL(URL_IRVE).openConnection() as HttpURLConnection
                    c.connectTimeout = 20000
                    c.readTimeout = 60000
                    val json = try {
                        check(c.responseCode == 200) { "le site data.gouv.fr répond ${c.responseCode}" }
                        Extracteur.extraire(
                            c.inputStream.reader(),

                            Extracteur.lireHebergements(assets.open("hebergements.txt").reader().readText()),
                            assets.open("complement.txt").reader().readText(),
                            LocalDate.now().toString(),
                        )
                    } finally { c.disconnect() }
                    val nouveau = Regex("\"b\":").findAll(json).count()
                    val livre = Regex("\"b\":").findAll(assets.open("bornes.json").reader().readText()).count()
                    check(nouveau > livre / 2) { "fichier reçu incomplet ($nouveau sites)" }
                    val tmp = File(filesDir, "bornes.tmp")
                    tmp.writeText(json)
                    check(tmp.renameTo(fichierMaj)) { "enregistrement impossible" }
                    annoncer(true, "$nouveau sites à jour")
                } catch (e: Exception) {
                    annoncer(false, "Mise à jour impossible : ${e.message ?: "pas de connexion"}. Les bornes déjà présentes restent utilisables.")
                } finally { majEnCours.set(false) }
            }.start()
        }
    }

    private companion object {
        const val URL_IRVE = "https://www.data.gouv.fr/api/1/datasets/r/eb76d20a-8501-400e-b336-d85724de5435"
    }
}
