package at.fledermaus.detektor

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File

/**
 * Dauerhafte Ablage der Begegnungen (SQLite) und der Aufnahmen (WAV im App-Ordner).
 *
 * Datenbank-Version: 1 = Anfang, 2 = Spalte „pulsfolge“ (Durchsicht 2, Entscheidung 14),
 * 3 = Spalte „stufe“ (das Wort zur Art, Entscheidung 15; NULL = keines, so bei allen älteren Einträgen).
 * Gelesen wird immer nach Spaltennamen, damit eine ältere oder neuere Fassung der App das Log nicht zerstört.
 */
class Logbuch(context: Context) : SQLiteOpenHelper(context.applicationContext, "logbuch.db", null, VERSION) {

    val aufnahmen = File(context.filesDir, "aufnahmen")

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE begegnung (
                id INTEGER PRIMARY KEY,
                beginn INTEGER NOT NULL,
                ende INTEGER NOT NULL,
                art TEXT,
                latein TEXT,
                sicherheit REAL NOT NULL,
                rufe INTEGER NOT NULL,
                khz REAL NOT NULL,
                breite REAL,
                laenge REAL,
                genauigkeit REAL,
                aufnahme TEXT,
                pulsfolge INTEGER NOT NULL DEFAULT 0,
                stufe INTEGER
            )""",
        )
    }

    /** Schrittweise: jeder Schritt hebt von seiner Version auf die nächste, vorhandene Zeilen bleiben unverändert. */
    override fun onUpgrade(db: SQLiteDatabase, alt: Int, neu: Int) {
        if (alt < 2) {
            // Version 1 → 2: Pulsfolge. Bestehende Begegnungen sind keine (0). Nur wenn die Spalte noch fehlt
            // (sie kann nach einem Zurückstellen der Version schon da sein).
            if (!hatSpalte(db, "begegnung", "pulsfolge")) {
                db.execSQL("ALTER TABLE begegnung ADD COLUMN pulsfolge INTEGER NOT NULL DEFAULT 0")
            }
        }
        if (alt < 3) {
            // Version 2 → 3: das Wort zur Art. Ältere Begegnungen haben keines (NULL) und zeigen auch keines.
            if (!hatSpalte(db, "begegnung", "stufe")) {
                db.execSQL("ALTER TABLE begegnung ADD COLUMN stufe INTEGER")
            }
        }
    }

    /**
     * Eine ältere App-Fassung öffnet eine neuere Datenbank: nichts löschen, keine Ausnahme (die Vorgabe wirft sonst).
     * Zusätzliche Spalten stören nicht, weil nach Namen gelesen und geschrieben wird.
     */
    override fun onDowngrade(db: SQLiteDatabase, alt: Int, neu: Int) {}

    private fun hatSpalte(db: SQLiteDatabase, tabelle: String, spalte: String): Boolean {
        db.rawQuery("PRAGMA table_info($tabelle)", null).use { c ->
            val name = c.getColumnIndexOrThrow("name")
            while (c.moveToNext()) if (c.getString(name) == spalte) return true
        }
        return false
    }

    fun speichern(eintrag: LogEintrag) {
        // Aufnahme, die sich nicht schreiben ließ (oder nie geschrieben wurde): nicht darauf verweisen
        val e = if (eintrag.aufnahme != null && !File(aufnahmen, eintrag.aufnahme).isFile) {
            eintrag.copy(aufnahme = null)
        } else {
            eintrag
        }
        val w = ContentValues().apply {
            put("id", e.id)
            put("beginn", e.beginn)
            put("ende", e.ende)
            put("art", e.art)
            put("latein", e.latein)
            put("sicherheit", e.sicherheit)
            put("rufe", e.rufe)
            put("khz", e.kHz)
            put("breite", e.breite)
            put("laenge", e.laenge)
            put("genauigkeit", e.genauigkeitM)
            put("aufnahme", e.aufnahme)
            put("pulsfolge", if (e.pulsfolge) 1 else 0)
            put("stufe", e.stufe)
        }
        writableDatabase.insertWithOnConflict("begegnung", null, w, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** Neueste zuerst. */
    fun alle(): List<LogEintrag> {
        val liste = ArrayList<LogEintrag>()
        readableDatabase.query("begegnung", null, null, null, null, null, "beginn DESC").use { c ->
            while (c.moveToNext()) liste.add(lesen(c))
        }
        return liste
    }

    fun loeschen(e: LogEintrag) {
        writableDatabase.delete("begegnung", "id = ?", arrayOf(e.id.toString()))
        e.aufnahme?.let { File(aufnahmen, it).delete() }
    }

    fun aufnahme(e: LogEintrag): File? = e.aufnahme?.let { File(aufnahmen, it) }?.takeIf { it.isFile }

    /** Aufnahmen ohne Log-Zeile (verworfene Begegnungen) entfernen. */
    fun aufraeumen() {
        // zuerst die laufenden Aufnahmen festhalten, erst danach Einträge und Dateien lesen:
        // was danach anläuft, ist entweder nicht in der Dateiliste oder jünger als die Schonfrist (zaehler-Z6)
        val lauf = laufend.toSet()
        val behalten = alle().mapNotNull { it.aufnahme }.toSet()
        val dateien = aufnahmen.listFiles()?.filter { it.isFile } ?: return
        val weg = zuLoeschen(dateien.associate { it.name to it.lastModified() }, behalten, lauf, System.currentTimeMillis())
        for (f in dateien) if (f.name in weg) f.delete()
    }

    companion object {
        /** Version der Datenbank (siehe Klassenkommentar) */
        const val VERSION = 3

        /** Dateien der Begegnungen, die gerade laufen oder noch nicht gespeichert sind: nicht aufräumen. */
        private val laufend: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
        const val SCHONFRIST_MS = 60_000L

        fun laeuft(datei: String) { laufend.add(datei) }
        fun vorbei(datei: String) { laufend.remove(datei) }

        @Volatile private var instanz: Logbuch? = null

        /** Ein gemeinsamer Helfer für die ganze App (Threads dürfen ihn auch nach dem Schließen einer Seite nutzen). */
        fun holen(context: Context): Logbuch =
            instanz ?: synchronized(this) { instanz ?: Logbuch(context).also { instanz = it } }

        /**
         * Welche Aufnahmen weg dürfen: ohne Log-Zeile, nicht Teil einer laufenden Begegnung
         * und älter als die Schonfrist (eine Aufnahme wird erst kurz nach dem Planen geschrieben).
         */
        fun zuLoeschen(dateien: Map<String, Long>, behalten: Set<String>, laufend: Set<String>, jetzt: Long): Set<String> =
            dateien.filter { (name, geaendert) ->
                name !in behalten && name !in laufend && geaendert < jetzt - SCHONFRIST_MS
            }.keys
    }

    private fun lesen(c: Cursor): LogEintrag {
        fun d(n: String) = c.getColumnIndexOrThrow(n).let { if (c.isNull(it)) null else c.getDouble(it) }
        fun s(n: String) = c.getColumnIndexOrThrow(n).let { if (c.isNull(it)) null else c.getString(it) }
        return LogEintrag(
            id = c.getLong(c.getColumnIndexOrThrow("id")),
            beginn = c.getLong(c.getColumnIndexOrThrow("beginn")),
            ende = c.getLong(c.getColumnIndexOrThrow("ende")),
            art = s("art"),
            latein = s("latein"),
            sicherheit = c.getFloat(c.getColumnIndexOrThrow("sicherheit")),
            rufe = c.getInt(c.getColumnIndexOrThrow("rufe")),
            kHz = c.getFloat(c.getColumnIndexOrThrow("khz")),
            breite = d("breite"),
            laenge = d("laenge"),
            genauigkeitM = d("genauigkeit")?.toFloat(),
            aufnahme = s("aufnahme"),
            // fehlt die Spalte (Datenbank aus einer anderen Fassung), ist es keine Pulsfolge
            pulsfolge = c.getColumnIndex("pulsfolge").let { it >= 0 && !c.isNull(it) && c.getInt(it) != 0 },
            // fehlt die Spalte oder ist sie leer (älterer Eintrag), gibt es kein Wort
            stufe = c.getColumnIndex("stufe").let { if (it < 0 || c.isNull(it)) null else c.getInt(it) },
        )
    }
}
