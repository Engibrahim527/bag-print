package com.ibrahim.bagprint

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** What version.json, next to the published APK, says about the newest version. */
class Release(val code: Long, val name: String, val apk: String, val sha256: String, val notes: String, val base: String)

/**
 * Updates the installed app in place. Android itself refuses an APK signed with another key,
 * and the file must also match the checksum in version.json.
 */
object Updater {
    /** Where updates may be published; the newest found wins, so either repository can be used. */
    var bases = listOf("https://raw.githubusercontent.com/Engibrahim527/bag-print/main/apk/", "https://raw.githubusercontent.com/Engibrahim527/bag-print-app/main/")
    const val ACTION = "com.ibrahim.bagprint.INSTALL_STATUS"

    /** When to look for an update by itself again (elapsed time): the app often stays open for days, so starting it is not enough. */
    @Volatile var nextCheck = 0L
    const val EVERY = 10 * 60_000L
    const val AFTER_LATER = 6 * 60 * 60_000L

    fun installedCode(c: Context): Long = c.packageManager.getPackageInfo(c.packageName, 0).let { if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else @Suppress("DEPRECATION") it.versionCode.toLong() }
    fun installedName(c: Context): String = c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: ""

    private fun open(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000; readTimeout = 30_000; useCaches = false
        if (responseCode != 200) { disconnect(); throw java.io.IOException("HTTP $responseCode") }
    }

    /** The newest version if it is newer than [installed], else null. Call off the main thread. */
    fun check(installed: Long): Release? {
        var error: Throwable? = null
        val found = bases.mapNotNull { b -> try { read(b) } catch (t: Throwable) { error = t; null } }
        if (found.isEmpty()) throw error ?: java.io.IOException("no source")
        return found.maxByOrNull { it.code }?.takeIf { it.code > installed }
    }

    private fun read(base: String): Release {
        val o = JSONObject(open(base + "version.json").inputStream.use { it.readBytes() }.toString(Charsets.UTF_8))
        val r = Release(o.getLong("code"), o.getString("name"), o.getString("apk"), o.getString("sha256").lowercase(), o.optString("notes", ""), base)
        require(Regex("[A-Za-z0-9._-]+\\.apk").matches(r.apk)) { "bad file name" }
        return r
    }

    fun download(r: Release, to: File, progress: (Int) -> Unit) {
        val con = open(r.base + r.apk)
        val total = con.contentLength
        val md = MessageDigest.getInstance("SHA-256")
        con.inputStream.use { i -> to.outputStream().use { out ->
            val buf = ByteArray(1 shl 16); var done = 0L; var last = -1
            while (true) {
                val n = i.read(buf); if (n < 0) break
                out.write(buf, 0, n); md.update(buf, 0, n); done += n
                if (total > 0) { val p = (done * 100 / total).toInt(); if (p != last) { last = p; progress(p) } }
            }
        } }
        val got = md.digest().joinToString("") { "%02x".format(it) }
        if (got != r.sha256) { to.delete(); throw java.io.IOException("الملف لم يكتمل") }
    }

    fun install(c: Context, apk: File) {
        val pi = c.packageManager.packageInstaller
        val p = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        p.setAppPackageName(c.packageName)
        // once the app has updated itself, later updates need no question from Android
        if (Build.VERSION.SDK_INT >= 31) p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = pi.createSession(p)
        pi.openSession(id).use { s ->
            s.openWrite("app", 0, apk.length()).use { out -> apk.inputStream().use { it.copyTo(out) }; s.fsync(out) }
            val i = Intent(c, InstallReceiver::class.java).setAction(ACTION)
            val fl = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            s.commit(PendingIntent.getBroadcast(c, id, i, fl).intentSender)
        }
    }
}

/** Android's answer to an install: it wants the user's yes, or it failed. On success the app is simply restarted. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val ask = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                c.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> {}
            else -> Toast.makeText(c, "لم يكتمل التحديث: " + (i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""), Toast.LENGTH_LONG).show()
        }
    }
}
