package at.fledermaus.detektor

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/**
 * Gibt Dateien aus dem Export-Ordner (Cache) an andere Apps weiter, zum Beispiel die CSV beim Teilen.
 * Nicht exportiert; Zugriff nur über die beim Teilen erteilte Leseerlaubnis.
 */
class DateiProvider : ContentProvider() {

    override fun onCreate() = true

    private fun datei(uri: Uri): File {
        val name = uri.lastPathSegment ?: throw FileNotFoundException()
        if (!NAME.matches(name)) throw FileNotFoundException(name)
        val f = File(ordner(context!!.cacheDir), name)
        if (!f.isFile) throw FileNotFoundException(name)
        return f
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("nur lesen")
        return ParcelFileDescriptor.open(datei(uri), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, spalten: Array<String>?, a: String?, b: Array<String>?, c: String?): Cursor {
        val f = datei(uri)
        val namen = spalten ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val werte = namen.map {
            when (it) {
                OpenableColumns.DISPLAY_NAME -> f.name
                OpenableColumns.SIZE -> f.length()
                else -> null
            }
        }
        return MatrixCursor(namen, 1).apply { addRow(werte) }
    }

    override fun getType(uri: Uri) = when {
        uri.path?.endsWith(".csv") == true -> "text/csv"
        uri.path?.endsWith(".wav") == true -> "audio/wav"
        else -> "application/octet-stream"
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, a: String?, b: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, a: String?, b: Array<String>?) = 0

    companion object {
        const val AUTORITAET = "at.fledermaus.detektor.dateien"
        internal val NAME = Regex("[A-Za-z0-9_.-]+\\.(csv|wav)")

        fun ordner(cache: File) = File(cache, "export").apply { mkdirs() }
        fun uri(f: File): Uri = Uri.parse("content://$AUTORITAET/${f.name}")
    }
}
