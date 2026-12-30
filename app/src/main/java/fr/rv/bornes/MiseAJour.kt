package fr.rv.bornes

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Mise à jour de l'appli : dernière version publiée sur GitHub, téléchargée puis installée (Android demande confirmation). */
object MiseAJour {
    class Version(val code: Int, val nom: String, val apk: String, val notes: String)

    private fun ouvrir(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15000
        readTimeout = 60000
        setRequestProperty("User-Agent", "BornesRoute")
    }

    /** Dernière version publiée, ou null s'il n'y en a aucune. L'étiquette « v5 » porte le versionCode. */
    fun derniere(): Version? {
        val c = ouvrir("https://api.github.com/repos/${BuildConfig.DEPOT}/releases/latest")
        c.setRequestProperty("Accept", "application/vnd.github+json")
        try {
            if (c.responseCode == 404) return null
            if (c.responseCode != 200) throw IOException("GitHub répond ${c.responseCode}")
            return lire(c.inputStream.reader().readText())
        } finally { c.disconnect() }
    }

    fun lire(texte: String): Version? {
        val j = JSONObject(texte)
        val code = j.getString("tag_name").removePrefix("v").toIntOrNull() ?: return null
        val f = j.getJSONArray("assets")
        val apk = (0 until f.length()).map { f.getJSONObject(it) }.firstOrNull { it.getString("name").endsWith(".apk") }
            ?.getString("browser_download_url") ?: return null
        if (!apk.startsWith("https://github.com/${BuildConfig.DEPOT}/")) return null
        return Version(code, j.optString("name", "version $code"), apk, j.optString("body", ""))
    }

    fun installer(ctx: Context, v: Version, avancement: (Int) -> Unit) {
        val fichier = File(ctx.cacheDir, "maj.apk")
        val c = ouvrir(v.apk)
        try {
            if (c.responseCode != 200) throw IOException("GitHub répond ${c.responseCode}")
            val total = c.contentLengthLong
            var recu = 0L
            var dernier = -1
            fichier.outputStream().use { sortie ->
                val t = ByteArray(1 shl 16)
                while (true) {
                    val n = c.inputStream.read(t)
                    if (n < 0) break
                    sortie.write(t, 0, n)
                    recu += n
                    val p = if (total > 0) (recu * 100 / total).toInt() else 0
                    if (p != dernier) { dernier = p; avancement(p) }
                }
            }
            if (total > 0 && recu != total) throw IOException("téléchargement interrompu")
        } finally { c.disconnect() }

        val inst = ctx.packageManager.packageInstaller
        val id = inst.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            .apply { setAppPackageName(ctx.packageName) })
        inst.openSession(id).use { s ->
            s.openWrite("bornes.apk", 0, fichier.length()).use { o -> fichier.inputStream().use { it.copyTo(o) }; s.fsync(o) }
            // FLAG_MUTABLE : Android y ajoute l'écran de confirmation ; l'intention ne vise que notre propre récepteur.
            s.commit(PendingIntent.getBroadcast(ctx, id, Intent(ctx, ResultatInstallation::class.java),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT).intentSender)
        }
        fichier.delete()
    }
}

/** Affiche la confirmation demandée par Android, ou l'échec de l'installation. */
class ResultatInstallation : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirmer = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                ctx.startActivity(confirmer.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> Unit
            else -> Toast.makeText(ctx, "Installation échouée : " + (intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""), Toast.LENGTH_LONG).show()
        }
    }
}
