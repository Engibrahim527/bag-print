package com.ibrahim.bagprint

import android.annotation.SuppressLint
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import org.json.JSONObject
import java.io.File

@SuppressLint("StaticFieldLeak")
object App {
    lateinit var ctx: Context
}

object Storage {
    private fun dir() = File(App.ctx.filesDir, "designs").apply { mkdirs() }
    private fun current() = File(App.ctx.filesDir, "current.json")

    fun saveCurrent(d: Design) { try { current().writeText(d.toJson().toString()) } catch (_: Throwable) { } }

    fun loadCurrent(): Design? = try { if (current().exists()) Design.fromJson(JSONObject(current().readText())) else null } catch (_: Throwable) { null }

    fun save(d: Design) {
        d.updated = System.currentTimeMillis()
        File(dir(), d.id + ".json").writeText(d.toJson().toString())
    }

    fun list(): List<Design> = dir().listFiles { f -> f.name.endsWith(".json") }?.mapNotNull {
        try { Design.fromJson(JSONObject(it.readText())) } catch (_: Throwable) { null }
    }?.sortedByDescending { it.updated } ?: emptyList()

    fun delete(d: Design) { File(dir(), d.id + ".json").delete() }

    fun shareDir() = File(App.ctx.cacheDir, "share").apply { mkdirs() }
}

/** Serves exported files to other apps (WhatsApp, Telegram, Drive...). */
class ShareProvider : ContentProvider() {
    companion object {
        const val AUTH = "com.ibrahim.bagprint.v32.share"
        fun uriFor(f: File): Uri = Uri.parse("content://$AUTH/" + Uri.encode(f.name))
        fun mime(name: String) = when (name.substringAfterLast('.').lowercase()) {
            "png" -> "image/png"; "svg" -> "image/svg+xml"; "pdf" -> "application/pdf"; "jpg" -> "image/jpeg"; "mp4" -> "video/mp4"; else -> "application/octet-stream"
        }
    }

    private fun fileFor(uri: Uri): File {
        val name = File(uri.lastPathSegment ?: "").name
        return File(File(context!!.cacheDir, "share"), name)
    }

    override fun onCreate() = true
    override fun getType(uri: Uri) = mime(uri.lastPathSegment ?: "")
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val f = fileFor(uri)
        if (!f.exists()) return null
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val f = fileFor(uri)
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val c = MatrixCursor(cols)
        c.addRow(cols.map { when (it) { OpenableColumns.DISPLAY_NAME -> f.name; OpenableColumns.SIZE -> f.length(); else -> null } }.toTypedArray())
        return c
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
