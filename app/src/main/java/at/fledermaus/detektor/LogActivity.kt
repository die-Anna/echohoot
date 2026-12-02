package at.fledermaus.detektor

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.Layout
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Liste der Begegnungen nach Nächten, Teilen als CSV, Einzelansicht mit Aufnahme und Ort. */
class LogActivity : Activity() {

    private lateinit var logbuch: Logbuch
    private lateinit var liste: ListView
    private lateinit var leer: TextView
    private lateinit var ortKasten: CheckBox
    private var zeilen: List<Any> = emptyList()   // String = Nacht-Überschrift, LogEintrag = Begegnung
    private val zone = ZoneId.systemDefault()
    private val uhr = DateTimeFormatter.ofPattern("HH:mm")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        logbuch = Logbuch.holen(this)

        val wurzel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.grund))
            // fitsSystemWindows ersetzt das eigene padding durch die Systemränder: der Außenabstand steht im inneren Behälter
            fitsSystemWindows = true
        }
        val innen = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), 0)
        }
        wurzel.addView(innen, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val kopf = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        // „Log“ so schmal wie nötig, der Schalter nimmt den Rest und darf umbrechen (sein Text kann lang werden)
        kopf.addView(text("Log", 22f, getColor(R.color.text)).apply { setTypeface(null, Typeface.BOLD) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = dp(8) })
        ortKasten = CheckBox(this).apply {
            text = ORT_TEXT
            textSize = 13f
            // Deutsche Silbentrennung: Bei großer Schrift bricht „Handy-Einstellungen“ sonst mitten im Wort
            textLocale = Locale.GERMAN
            hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NORMAL
            setTextColor(getColor(R.color.text))
            isChecked = Einstellungen.ortAn(this@LogActivity)
            setOnCheckedChangeListener { _, an ->
                Einstellungen.ortSetzen(this@LogActivity, an)
                if (an && !Ortung(this@LogActivity).erlaubt()) ortErfragen(this@LogActivity)
            }
        }
        kopf.addView(ortKasten, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        kopf.addView(knopfNeu().apply {
            text = "Teilen"
            setOnClickListener { teilen() }
        })
        innen.addView(kopf)

        leer = text("Noch keine Begegnungen. Sobald das Kästchen Rufe hört, stehen sie hier. Die Demo schreibt nichts ins Log.", 16f, getColor(R.color.leise))
            .apply { setPadding(0, dp(24), 0, 0) }
        innen.addView(leer)
        liste = ListView(this).apply {
            dividerHeight = 0
            adapter = Anzeige()
            setOnItemClickListener { _, _, pos, _ -> (zeilen[pos] as? LogEintrag)?.let { zeigen(it) } }
        }
        innen.addView(liste, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(wurzel)
    }

    override fun onResume() {
        super.onResume()
        ortTextSetzen()
        neuLaden()
    }

    /** Die Antwort auf die Standortfrage aus [ortErfragen]: der Schalter zeigt sofort, ob es geklappt hat. */
    override fun onRequestPermissionsResult(code: Int, rechte: Array<out String>, ergebnis: IntArray) {
        super.onRequestPermissionsResult(code, rechte, ergebnis)
        ortTextSetzen()
    }

    /**
     * Der Schalter bleibt, wie die Person ihn gesetzt hat; der Text sagt ehrlich, ob der Ort auch gespeichert werden kann.
     * Hat die App noch nie nach dem Standort gefragt, steht kein Hinweis da: Sie fragt beim ersten Zuhören selbst.
     */
    private fun ortTextSetzen() {
        ortKasten.text = ortText(Ortung(this).erlaubt(), Einstellungen.ortGefragt(this))
    }

    private fun neuLaden() {
        Thread {
            val alle = try {
                logbuch.aufraeumen()
                logbuch.alle()
            } catch (x: Exception) {
                hinweis("Log lässt sich nicht lesen: ${x.message ?: x.javaClass.simpleName}")
                return@Thread
            }
            val neu = ArrayList<Any>()
            var nacht: LocalDate? = null
            for (e in alle) {
                val n = nachtVon(e.beginn, zone)
                if (n != nacht) {
                    nacht = n
                    val anzahl = alle.count { nachtVon(it.beginn, zone) == n }
                    neu.add(nachtText(n) + " · $anzahl\u00A0" + if (anzahl == 1) "Begegnung" else "Begegnungen")
                }
                neu.add(e)
            }
            runOnUiThread {
                zeilen = neu
                (liste.adapter as BaseAdapter).notifyDataSetChanged()
                leer.visibility = if (neu.isEmpty()) View.VISIBLE else View.GONE
            }
        }.start()
    }

    private inner class Anzeige : BaseAdapter() {
        override fun getCount() = zeilen.size
        override fun getItem(p: Int) = zeilen[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(p: Int) = if (zeilen[p] is String) 0 else 1
        override fun isEnabled(p: Int) = zeilen[p] is LogEintrag

        override fun getView(p: Int, alt: View?, eltern: ViewGroup): View {
            val z = zeilen[p]
            if (z is String) {
                val t = (alt as? TextView) ?: text("", 15f, getColor(R.color.bernstein)).apply {
                    setTypeface(null, Typeface.BOLD)
                    setPadding(0, dp(16), 0, dp(4))
                }
                t.text = z
                return t
            }
            val e = z as LogEintrag
            val zeile = (alt as? LinearLayout) ?: neueZeile()
            val bild = zeile.getChildAt(0) as ImageView
            val spalte = zeile.getChildAt(1) as LinearLayout
            val art = e.art?.let { Arten.nachName(it) }
            if (art != null) bild.setImageResource(art.foto.bild) else bild.setImageDrawable(null)
            (spalte.getChildAt(0) as TextView).text =
                "${uhr.format(zeit(e.beginn))}–${uhr.format(zeit(e.ende))}  ${e.artOder("Art unklar")}"
            (spalte.getChildAt(1) as TextView).text = zusammenfassung(e)
            return zeile
        }

        private fun neueZeile() = LinearLayout(this@LogActivity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
            addView(ImageView(this@LogActivity).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(getColor(R.color.karte))
                runden(8)
            }, LinearLayout.LayoutParams(dp(64), dp(48)).apply { marginEnd = dp(10) })
            addView(LinearLayout(this@LogActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(text("", 16f, getColor(R.color.text)))
                addView(text("", 13f, getColor(R.color.leise)))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    private fun zusammenfassung(e: LogEintrag, mitSicherheit: Boolean = true): String {
        val teile = ArrayList<String>()
        if (mitSicherheit) e.wort()?.let { teile.add(it) }
        // Zahl und Einheit hängen mit geschütztem Leerzeichen zusammen, damit große Schrift sie nicht trennt
        teile.add("${e.rufe}\u00A0" + if (e.rufe == 1) "Ruf" else "Rufe")
        teile.add("%.0f\u00A0kHz".format(e.kHz))
        if (e.breite != null) teile.add("Ort")
        if (e.aufnahme != null) teile.add("Aufnahme")
        return teile.joinToString(" · ")
    }

    private fun zeigen(e: LogEintrag) {
        val inhalt = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), 0)
        }
        val datei = logbuch.aufnahme(e)
        val pcm = datei?.let { runCatching { Wav.lesen(it) }.getOrNull() }
        if (pcm != null) {
            inhalt.addView(ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_XY
                setImageBitmap(SpectrogramView.bild(pcm.first))
                runden(8)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(180)))
            inhalt.addView(text("Aufnahme: 1\u00A0s, 0–96\u00A0kHz · unter 15\u00A0kHz gefiltert", 11f, getColor(R.color.leise)))
        }
        val tag = DateTimeFormatter.ofPattern("d.M.yyyy, HH:mm:ss")
        val sb = StringBuilder()
        sb.append(tag.format(zeit(e.beginn))).append(" bis ").append(DateTimeFormatter.ofPattern("HH:mm:ss").format(zeit(e.ende))).append('\n')
        if (e.latein != null) {
            // „Pipistrellus pipistrellus · ziemlich sicher“; Einträge ohne Wort (ältere Fassung) zeigen nur den Namen
            sb.append(e.latein).append(e.wort()?.let { " · $it" } ?: "").append('\n')
        }
        sb.append(zusammenfassung(e, mitSicherheit = false))
        if (e.breite != null && e.laenge != null) {
            sb.append("\n").append(String.format(Locale.ROOT, "%.5f, %.5f", e.breite, e.laenge))
            e.genauigkeitM?.let { sb.append(" (± %.0f m)".format(it)) }
        }
        inhalt.addView(text(sb.toString(), 14f, getColor(R.color.text)).apply { setPadding(0, dp(8), 0, dp(8)) })

        val knoepfe = LinearLayout(this)
        fun knopf(t: String, an: Boolean, aktion: () -> Unit) = knoepfe.addView(knopfNeu().apply {
            text = t
            isEnabled = an
            setOnClickListener { aktion() }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            .apply { marginStart = dp(3); marginEnd = dp(3) })
        knopf("Anhören", pcm != null) { pcm?.let { Zeitlupe.abspielen(it.first, it.second) } }
        knopf("Karte", e.breite != null) { karte(e) }
        inhalt.addView(knoepfe)

        lateinit var dialog: AlertDialog
        knopf("Löschen", true) {
            AlertDialog.Builder(this)
                .setMessage("Diese Begegnung samt Aufnahme löschen? Das lässt sich nicht rückgängig machen.")
                .setPositiveButton("Löschen") { _, _ ->
                    Thread {
                        try {
                            logbuch.loeschen(e)
                        } catch (x: Exception) {
                            hinweis("Löschen missglückt: ${x.message ?: x.javaClass.simpleName}")
                        }
                        runOnUiThread { dialog.dismiss(); neuLaden() }
                    }.start()
                }
                .setNegativeButton("Abbrechen", null)
                .show()
        }
        // Bei großer Schrift bekommen die drei Knöpfe eine gemeinsame kleinere Schrift, statt Wörter zu kürzen
        knoepfe.addOnLayoutChangeListener { _, links, _, rechts, _, altLinks, _, altRechts, _ ->
            if (rechts - links != altRechts - altLinks) {
                knoepfe.post { gemeinsameSchrift((0 until knoepfe.childCount).map { knoepfe.getChildAt(it) as TextView }) }
            }
        }
        dialog = AlertDialog.Builder(this)
            .setTitle(e.artOder("Art unklar"))
            .setView(inhalt)
            .setNegativeButton("Schließen", null)
            .show()
    }

    private fun karte(e: LogEintrag) {
        val b = e.breite ?: return
        val l = e.laenge ?: return
        val ort = String.format(Locale.ROOT, "%.6f,%.6f", b, l)
        val name = Uri.encode(e.artOder("Fledermaus"))
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$ort?q=$ort($name)")))
        } catch (_: Exception) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.openstreetmap.org/?mlat=$b&mlon=$l#map=17/$b/$l")))
            } catch (_: Exception) {
                hinweis("Keine Karten-App und kein Browser gefunden")
            }
        }
    }

    private fun teilen() {
        Thread {
            val alle: List<LogEintrag>
            val f: File
            val uri: Uri
            try {
                alle = logbuch.alle()
                val ordner = DateiProvider.ordner(cacheDir)
                ordner.listFiles()?.forEach { it.delete() }
                f = File(ordner, "fledermaus-log-" + DateTimeFormatter.ofPattern("yyyy-MM-dd").format(LocalDate.now()) + ".csv")
                f.writeText(Csv.erzeugen(alle, zone), Charsets.UTF_8)
                uri = DateiProvider.uri(f)
            } catch (x: Exception) {
                hinweis("Teilen missglückt: ${x.message ?: x.javaClass.simpleName}")
                return@Thread
            }
            runOnUiThread {
                val senden = Intent(Intent.ACTION_SEND).apply {
                    type = "text/csv"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "Fledermaus-Log")
                    clipData = ClipData.newRawUri(f.name, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                try {
                    startActivity(Intent.createChooser(senden, "Log teilen (${alle.size} Begegnungen)"))
                } catch (_: Exception) {
                    hinweis("Keine App zum Teilen gefunden")
                }
            }
        }.start()
    }

    /** Kurze Meldung, auch aus anderen Threads. */
    private fun hinweis(text: String) {
        runOnUiThread { Toast.makeText(this, text, Toast.LENGTH_LONG).show() }
    }

    private fun zeit(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone)

    private fun text(t: String, sp: Float, farbe: Int) = TextView(this).apply {
        text = t
        textSize = sp
        setTextColor(farbe)
    }

    /** Runder Knopf im selben Aussehen wie auf dem Hauptbildschirm (Stil „Knopf“) */
    private fun knopfNeu() = Button(this, null, 0, R.style.Knopf)

    private fun dp(x: Int) = (x * resources.displayMetrics.density).toInt()

    companion object {
        private const val ORT_TEXT = "Ort speichern"
        private const val ORT_TEXT_OHNE_ERLAUBNIS = "Ort speichern (Standort nicht erlaubt: in den Handy-Einstellungen freigeben)"

        /**
         * Text des Schalters „Ort speichern“. Der Hinweis auf die Handy-Einstellungen kommt erst, wenn die App schon
         * gefragt und nichts bekommen hat ([gefragt]); vorher wäre er falsch, weil die Frage noch kommt.
         */
        fun ortText(erlaubt: Boolean, gefragt: Boolean): String =
            if (erlaubt || !gefragt) ORT_TEXT else ORT_TEXT_OHNE_ERLAUBNIS

        /** Eine Nacht reicht von Mittag bis Mittag; benannt nach dem Abend. */
        fun nachtVon(ms: Long, zone: ZoneId): LocalDate =
            Instant.ofEpochMilli(ms).atZone(zone).minusHours(12).toLocalDate()

        fun nachtText(abend: LocalDate): String {
            val morgen = abend.plusDays(1)
            val von = if (abend.monthValue == morgen.monthValue) "${abend.dayOfMonth}."
            else "${abend.dayOfMonth}.${abend.monthValue}."
            return "Nacht vom $von auf ${morgen.dayOfMonth}.${morgen.monthValue}.${morgen.year}"
        }

        /** Fragt nach der Standort-Erlaubnis (Antwort kommt in onRequestPermissionsResult, wird nicht gebraucht). */
        fun ortErfragen(a: Activity) {
            Einstellungen.gefragtSetzen(a)
            a.requestPermissions(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 7,
            )
        }
    }
}

object Einstellungen {
    private fun p(c: Context) = c.getSharedPreferences("einstellungen", Context.MODE_PRIVATE)
    fun ortAn(c: Context) = p(c).getBoolean("ort", true)
    fun ortSetzen(c: Context, an: Boolean) = p(c).edit().putBoolean("ort", an).apply()
    fun ortGefragt(c: Context) = p(c).getBoolean("ort_gefragt", false)
    fun gefragtSetzen(c: Context) = p(c).edit().putBoolean("ort_gefragt", true).apply()
    fun benachrichtigungGefragt(c: Context) = p(c).getBoolean("benachrichtigung_gefragt", false)
    fun benachrichtigungGefragtSetzen(c: Context) = p(c).edit().putBoolean("benachrichtigung_gefragt", true).apply()
    /** Arten der Nacht als Text (siehe [Nachtliste.speichern]) */
    fun nachtListe(c: Context): String? = p(c).getString("nachtliste", null)
    fun nachtListeSetzen(c: Context, text: String) = p(c).edit().putString("nachtliste", text).apply()
}
