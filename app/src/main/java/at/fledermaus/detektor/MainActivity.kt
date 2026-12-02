package at.fledermaus.detektor

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.graphics.Typeface
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.Manifest
import android.content.pm.PackageManager
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.widget.Toast
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.TextView
import java.io.File
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var usb: UsbManager
    private lateinit var status: TextView
    private lateinit var frequenz: TextView
    private lateinit var regler: SeekBar
    private lateinit var bild: SpectrogramView
    private lateinit var knopfTon: Button
    /** Zeile 3 der Artenkarte („Bisher: …“) */
    private lateinit var artText: TextView
    private lateinit var artName: TextView
    private lateinit var artZeile1: TextView
    private lateinit var artZeile2: TextView
    private lateinit var artReihe2: View
    private lateinit var artReihe3: View
    private lateinit var artTrenner: View
    private lateinit var artWeiter: ImageView
    private lateinit var artBild: ImageView
    private lateinit var artFoto: TextView
    private lateinit var artRahmen: View
    private lateinit var knopfzeile: View
    /** Die fünf Knöpfe der Knopfzeile: USB, Demo, Ton, Log, Hilfe */
    private lateinit var knoepfe: List<Button>
    /** Größen in sp aus dem Layout (Texte außer den Knöpfen, Symbole neben Texten), für eine Änderung im laufenden Betrieb */
    private lateinit var spMasse: SpMasse
    /** Ob die Knöpfe Symbole tragen: bei großer Schrift oder schmalem Bildschirm entfallen sie, damit der Text nie abgeschnitten wird (siehe [anpassen]) */
    private var symbole = true
    /** Art, deren Foto gerade zu sehen ist */
    private var gezeigt: Art? = null
    private var letzteErkennungMs = 0L
    /** Arten dieser Nacht (12:00 bis 12:00) mit Anzahl der Rufe, bleibt über Neustarts der Seite erhalten */
    private val nachtListe = Nachtliste()
    private var nachtGeaendert = false
    /** Wann die Nachtliste zuletzt aus [erkennungZeigen] gesichert wurde (SystemClock.elapsedRealtime) */
    private var letzteSicherungMs = 0L
    /** Zählt die gestarteten Quellen hoch; Ergebnisse einer früheren Quelle kommen mit ihrer alten Nummer an und werden verworfen */
    @Volatile private var startNr = 0
    /** Nur für die Demo: erfundene Arten kommen nie in die Nachtliste */
    private val demoGehoert = LinkedHashMap<String, Int>()

    private val heterodyn = Heterodyn()
    private val zeitlupe = Zeitlupe()
    private val aufnahme = Aufnahme()
    private lateinit var logbuch: Logbuch
    private lateinit var ortung: Ortung
    private lateinit var zaehler: Begegnungszaehler
    /** Ob die laufende Quelle ins Log schreibt (Demo nur in Testbauten) */
    @Volatile private var logAn = false
    private var modus = Hoermodus.ECHTZEIT
    /** Bis wann die von Hand eingestellte Hörfrequenz Vorrang vor der Automatik hat */
    private var vonHandBis = 0L
    private var quelle: Quelle? = null
    /** Meldungen der Statuszeile je Herkunft (Quelle, Ton, App); die der App laufen nach [MELDUNG_MS] ab */
    private val meldungen = Meldungen()
    private val haupt = Handler(Looper.getMainLooper())

    private val empfaenger = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            when (intent.action) {
                AKTION_ERLAUBNIS -> {
                    val g = geraetAus(intent)
                    if (g != null && intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                        starten(UsbQuelle(usb, g))
                    } else {
                        meldungen.setzen(Meldungen.Von.APP, "USB-Zugriff nicht erlaubt", MELDUNG_MS)
                    }
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    // nur wenn es unser Pico war, nicht irgendein anderes USB-Gerät
                    val q = quelle
                    val g = geraetAus(intent)
                    if (q is UsbQuelle && g != null && g.deviceName == q.geraet.deviceName) {
                        stoppen()
                        meldungen.setzen(Meldungen.Von.APP, "Kästchen abgesteckt", MELDUNG_MS)
                    }
                }
                HoerDienst.AKTION_STOPP_MELDUNG -> {
                    // „Stopp“ in der Benachrichtigung
                    if (quelle != null) {
                        stoppen()
                        meldungen.setzen(Meldungen.Von.APP, "Zuhören beendet", MELDUNG_MS)
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        usb = getSystemService(USB_SERVICE) as UsbManager
        status = findViewById(R.id.status)
        frequenz = findViewById(R.id.frequenz)
        regler = findViewById(R.id.regler)
        bild = findViewById(R.id.spektrogramm)
        knopfTon = findViewById(R.id.knopf_ton)
        bild.runden(12)
        logbuch = Logbuch.holen(this)
        nachtListe.laden(Einstellungen.nachtListe(this))
        ortung = Ortung(this)
        zaehler = Begegnungszaehler(
            begonnen = { id ->
                val name = "$id.wav"
                // bei fast vollem Speicher keine Tonaufnahme (der Log-Eintrag wird trotzdem geschrieben)
                val platz = Aufnahme.platzReicht(filesDir.usableSpace)
                if (!platz && Aufnahme.platzHinweisFaellig()) hinweis(Aufnahme.TEXT_SPEICHER_VOLL)
                val wav = if (platz && aufnahme.planen(File(logbuch.aufnahmen, name))) name else null
                if (wav != null) Logbuch.laeuft(wav)   // bis zum Speichern nicht aufräumen
                val ort = if (Einstellungen.ortAn(this)) ortung.aktuell() else null
                Zusatz(ort?.latitude, ort?.longitude, ort?.accuracy, wav)
            },
            beendet = { e ->
                Thread {
                    try {
                        logbuch.speichern(e)
                    } catch (x: Exception) {
                        hinweis(Aufnahme.TEXT_SPEICHERN_FEHLT)
                    } finally {
                        e.aufnahme?.let { Logbuch.vorbei(it) }
                    }
                }.start()
            },
            verworfen = { e ->
                e.aufnahme?.let {
                    File(logbuch.aufnahmen, it).delete()
                    Logbuch.vorbei(it)
                }
            },
        )
        findViewById<Button>(R.id.knopf_log).setOnClickListener {
            startActivity(Intent(this, LogActivity::class.java))
        }
        findViewById<Button>(R.id.knopf_hilfe).setOnClickListener {
            startActivity(Intent(this, HilfeActivity::class.java))
        }
        artText = findViewById(R.id.art)
        artName = findViewById(R.id.art_name)
        artZeile1 = findViewById(R.id.art_zeile1)
        artZeile2 = findViewById(R.id.art_zeile2)
        artReihe2 = findViewById(R.id.art_reihe2)
        artReihe3 = findViewById(R.id.art_reihe3)
        artTrenner = findViewById(R.id.art_trenner)
        artWeiter = findViewById(R.id.art_weiter)
        artBild = findViewById(R.id.art_bild)
        artFoto = findViewById(R.id.art_foto)
        artRahmen = findViewById(R.id.art_rahmen)
        // Der Rahmen rundet Foto und Platzhalter zugleich
        artRahmen.runden(10)
        // Deutsche Silbentrennung auch auf einem Handy, das auf Englisch eingestellt ist
        for (t in listOf(artName, artZeile1, artZeile2, artText)) t.textLocale = Locale.GERMAN
        knopfzeile = findViewById(R.id.knopfzeile)
        knoepfe = listOf(R.id.knopf_usb, R.id.knopf_demo, R.id.knopf_ton, R.id.knopf_log, R.id.knopf_hilfe)
            .map { findViewById<Button>(it) }
        // Die Knöpfe bekommen ihre Größe aus schriftAnpassen()
        spMasse = SpMasse(findViewById(android.R.id.content), ausser = knoepfe)
        // Die Knopfbreiten hängen nur von der Zeilenbreite ab, nicht von der Schrift: so gibt es keine Endlosschleife
        knopfzeile.addOnLayoutChangeListener { _, links, _, rechts, _, altLinks, _, altRechts, _ ->
            if (rechts - links != altRechts - altLinks) knopfzeile.post { schriftAnpassen() }
        }
        anpassen(resources.configuration)
        val zuWikipedia = View.OnClickListener {
            gezeigt?.let { oeffnen("https://de.wikipedia.org/wiki/" + Uri.encode(it.wikipedia)) }
        }
        artName.setOnClickListener(zuWikipedia)
        artBild.setOnClickListener(zuWikipedia)
        artWeiter.setOnClickListener(zuWikipedia)
        keineRufeZeigen()
        artFoto.setOnClickListener {
            gezeigt?.let { oeffnen("https://commons.wikimedia.org/wiki/File:" + Uri.encode(it.foto.datei)) }
        }

        // ein Schritt je kHz, von der tiefsten bis zur höchsten Hörfrequenz
        regler.max = ((Heterodyn.MAX_HZ - Heterodyn.MIN_HZ) / 1000).toInt()
        regler.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, wert: Int, vomNutzer: Boolean) {
                if (vomNutzer) frequenzSetzen(Heterodyn.MIN_HZ + wert * 1000f, vonHand = true)
            }

            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
        bild.beiAntippen = { hz -> frequenzSetzen(hz, vonHand = true) }
        frequenzSetzen(heterodyn.frequenzHz, vonHand = false)

        findViewById<Button>(R.id.knopf_usb).setOnClickListener { usbVerbinden() }
        findViewById<Button>(R.id.knopf_demo).setOnClickListener {
            if (quelle is DemoQuelle) stoppen() else starten(DemoQuelle())
        }
        knopfTon.setOnClickListener {
            modusSetzen(Hoermodus.entries[(modus.ordinal + 1) % Hoermodus.entries.size])
        }
        modusSetzen(modus)

        val filter = IntentFilter(AKTION_ERLAUBNIS).apply {
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(HoerDienst.AKTION_STOPP_MELDUNG)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(empfaenger, filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(empfaenger, filter)
        }
        // Nach einem Neuerstellen (savedInstanceState != null) ist der alte Anstecken-Intent längst erledigt
        if (savedInstanceState == null) angestecktPruefen(intent) else intent?.action = null
    }

    /**
     * Die Activity wird bei Änderungen von Schrift, Größe und Dichte nicht neu erzeugt (sonst endete das Zuhören).
     * Nachgezogen werden Schrift, Symbole und Rundungen; Abstände und Höhen in dp behalten nach einer Änderung der
     * Dichte bis zum nächsten Start ihre alte Größe in Pixeln.
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        spMasse.neuSetzen()
        bild.invalidateOutline()
        artRahmen.invalidateOutline()
        anpassen(newConfig)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        angestecktPruefen(intent)
    }

    override fun onResume() {
        super.onResume()
        HoerDienst.appSichtbar = true
        // „Ort speichern“ kann im Log umgeschaltet, die Standorterlaubnis in den Einstellungen geändert worden sein
        if (quelle != null && logAn) {
            if (Einstellungen.ortAn(this)) ortung.auffrischen() else ortung.stoppen()
        }
        // Wurde der Dienststart beim Anstecken abgelehnt (z. B. App im Hintergrund), jetzt noch einmal versuchen
        if (quelle is UsbQuelle && !HoerDienst.laeuft && !HoerDienst.startet) HoerDienst.starten(this)
        // Der Dienst trägt den Typ „location“ nur, wenn Schalter und Erlaubnis es hergeben: gegebenenfalls neu anmelden
        if (quelle is UsbQuelle) HoerDienst.typPruefen(this)
        statusZeigen()
    }

    override fun onPause() {
        super.onPause()
        HoerDienst.appSichtbar = false
        nachtSichern()
        haupt.removeCallbacksAndMessages(null)
    }

    /**
     * „Zurück“ lässt das Zuhören weiterlaufen: Mit USB-Quelle und einem Dienst, der wirklich im Vordergrund läuft
     * ([HoerDienst.laeuft]), geht die App nur in den Hintergrund (Benachrichtigung bleibt). Sonst (Demo, kein Dienst,
     * Start noch unterwegs, nichts läuft) wird die Activity beendet (finish; super.onBackPressed() täte das ab Android 12
     * bei einer vom Symbol gestarteten Wurzel-Activity nicht, sondern legte die App nur in den Hintergrund)
     * und onDestroy stoppt. Setzt enableOnBackInvokedCallback="false" im Manifest voraus.
     */
    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        if (quelle is UsbQuelle && HoerDienst.laeuft) moveTaskToBack(true) else finish()
    }

    override fun onDestroy() {
        nachtSichern()
        stoppen()
        unregisterReceiver(empfaenger)
        super.onDestroy()
    }

    private fun angestecktPruefen(intent: Intent?) {
        if (intent?.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            val g = geraetAus(intent)
            // erledigt: derselbe Intent darf nicht noch einmal auslösen
            intent.action = null
            g?.let { starten(UsbQuelle(usb, it)) }
        }
    }

    /** Kurze Meldung, auch aus anderen Threads. */
    private fun hinweis(text: String) {
        runOnUiThread { Toast.makeText(this, text, Toast.LENGTH_LONG).show() }
    }

    private fun nachtSichern() {
        if (nachtGeaendert) {
            nachtGeaendert = false
            Einstellungen.nachtListeSetzen(this, nachtListe.speichern())
        }
    }

    private fun usbVerbinden() {
        val g = usb.deviceList.values.firstOrNull { UsbQuelle.finden(it) != null }
        if (g == null) {
            meldungen.setzen(Meldungen.Von.APP, "Kein Kästchen gefunden. Datenkabel, Adapter und OTG-Einstellung prüfen.", MELDUNG_MS)
            return
        }
        if (usb.hasPermission(g)) {
            starten(UsbQuelle(usb, g))
        } else {
            val pi = PendingIntent.getBroadcast(
                this, 0,
                Intent(AKTION_ERLAUBNIS).setPackage(packageName),
                PendingIntent.FLAG_MUTABLE,
            )
            usb.requestPermission(g, pi)
        }
    }

    private fun starten(q: Quelle) {
        stoppen()
        meldungen.leeren()
        if (q is DemoQuelle) demoGehoert.clear()
        logAn = q !is DemoQuelle || (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val fragen = ArrayList<String>()
        if (logAn && Einstellungen.ortAn(this)) {
            if (ortung.erlaubt()) ortung.starten()
            else if (!Einstellungen.ortGefragt(this)) {
                Einstellungen.gefragtSetzen(this)
                fragen.add(Manifest.permission.ACCESS_FINE_LOCATION)
                fragen.add(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
        }
        // Benachrichtigung („EchoHoot hört zu“) ab Android 13: einmal fragen; ohne Erlaubnis läuft alles weiter
        if (q is UsbQuelle && Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !Einstellungen.benachrichtigungGefragt(this)
        ) {
            Einstellungen.benachrichtigungGefragtSetzen(this)
            fragen.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        // alles in einer Anfrage: Android erlaubt nur eine gleichzeitig
        if (fragen.isNotEmpty()) requestPermissions(fragen.toTypedArray(), 7)

        // Der Wächter sieht jeden Ruf, auch bei ausgeschaltetem Log, und wird nur im Daten-Thread benutzt;
        // an die Anzeige geht nur der fertige Wert. Für jede gestartete Quelle neu.
        val waechter = Pulswaechter()
        // Hörbar und gespeichert wird nur, was durch den Ultraschallfilter geht; das Bild und die Ruferkennung
        // sehen weiter alles.
        // Für jede gestartete Quelle neu: Der Filter wird nur in ihrem Daten-Thread benutzt.
        val filter = Ultraschallfilter()
        // Nummer und Art dieser Quelle gelten für alle ihre Ergebnisse (sie kommen später im UI-Thread an, dann kann
        // schon eine andere Quelle laufen)
        val nummer = ++startNr
        val demo = q is DemoQuelle
        val analyse = Rufanalyse { e ->
            // Daten-Thread. Ein später Ruf einer schon gestoppten Quelle (ihr Thread hing über die Wartezeit von
            // stoppen() hinaus) darf weder eine Begegnung eröffnen noch etwas anzeigen: seine Zeiten gehören zur alten Quelle.
            if (nummer != startNr) return@Rufanalyse
            val puls = waechter.ruf(e.letzterRuf)
            zeitlupe.rufGefunden()
            if (logAn) zaehler.ruf(e.letzterRuf, System.currentTimeMillis(), puls)
            val pulsfolge = puls.gesperrt
            runOnUiThread { erkennungZeigen(e, pulsfolge, nummer, demo) }
        }
        val spektrum = Spektrum { db ->
            bild.spalte(db)
            analyse.spalte(db)
        }
        heterodyn.beiProblem = { text -> meldungen.setzen(Meldungen.Von.TON, text) }
        heterodyn.starten()
        quelle = q
        q.starten(
            empfaenger = { werte, n ->
                // Ein Fehler hier darf den Daten-Thread (und damit die App) nicht beenden
                try {
                    spektrum.werte(werte, n)
                    val ton = filter.filtern(werte, n)
                    heterodyn.werte(ton, n)
                    zeitlupe.werte(ton, n)
                    if (logAn) {
                        aufnahme.werte(ton, n)
                        zaehler.pruefen(System.currentTimeMillis())
                    }
                } catch (e: Exception) {
                    meldungen.setzen(
                        Meldungen.Von.QUELLE,
                        "Fehler bei der Verarbeitung: ${e.message ?: e.javaClass.simpleName}",
                    )
                }
            },
            fehler = { text -> meldungen.setzen(Meldungen.Von.QUELLE, text) },
        )
        if (q is UsbQuelle) {
            if (!q.aktiv) {
                stoppen()   // die Meldung der Quelle bleibt noch kurz stehen (stoppen befristet sie)
            } else if (!HoerDienst.starten(this)) {
                // Die Statuszeile zeigt dazu dauerhaft „· ohne Hintergrunddienst“; das hier sagt, was zu tun ist
                hinweis("Zuhören im Hintergrund ist nicht möglich: Bildschirm eingeschaltet lassen und die App im Vordergrund halten")
            }
        }
    }

    private fun stoppen() {
        startNr++   // Ergebnisse der Quelle, die jetzt endet, gelten ab hier nicht mehr (auch nicht, wenn ihr Thread noch hängt)
        nachtSichern()
        quelle?.stoppen()
        quelle = null
        // Meldungen von Quelle und Ton nicht ewig stehen lassen
        meldungen.befristen(MELDUNG_MS)
        heterodyn.stoppen()
        zaehler.beenden()
        aufnahme.stoppen()
        ortung.stoppen()
        HoerDienst.beenden(this)
    }

    override fun onRequestPermissionsResult(code: Int, rechte: Array<out String>, ergebnis: IntArray) {
        super.onRequestPermissionsResult(code, rechte, ergebnis)
        if (quelle != null && logAn && Einstellungen.ortAn(this)) ortung.auffrischen()
        // Erlaubnis erst jetzt erteilt: der Dienst läuft schon ohne Typ „location“ (ist die App noch nicht wieder
        // sichtbar, holt onResume das gleich danach nach)
        if (quelle is UsbQuelle) HoerDienst.typPruefen(this)
    }

    private fun modusSetzen(m: Hoermodus) {
        modus = m
        heterodyn.an = m == Hoermodus.ECHTZEIT
        zeitlupe.an = m == Hoermodus.ZEITLUPE
        knopfSetzen(knopfTon, m.text, tonSymbol(m))
        frequenzSetzen(heterodyn.frequenzHz, vonHand = false)
    }

    private fun frequenzSetzen(gewuenschtHz: Float, vonHand: Boolean) {
        if (vonHand) vonHandBis = System.currentTimeMillis() + VON_HAND_MS
        // nie unter die Grenze des Ultraschallfilters: Dort läge die Mitte des Hörfensters im stark gedämpften Bereich
        val hz = maxOf(gewuenschtHz, Heterodyn.MIN_HZ)
        heterodyn.frequenzHz = hz
        bild.markeHz = hz
        regler.progress = ((hz - Heterodyn.MIN_HZ) / 1000).toInt()
        // Vorlesehilfen nennen sonst die Stellung des Reglers in Prozent; ersetzen lässt sich das erst ab Android 11
        if (Build.VERSION.SDK_INT >= 30) regler.stateDescription = "%.1f\u00A0kHz".format(hz / 1000)
        frequenzAnzeigen()
        bild.invalidate()
    }

    /** Auch ohne neuen Ruf aufrufen, damit „(automatisch)“ nach den 15 s von Hand wieder erscheint. */
    private fun frequenzAnzeigen() {
        frequenz.text = when (modus) {
            Hoermodus.ECHTZEIT -> {
                val auto = System.currentTimeMillis() >= vonHandBis
                val voll = "Hörfrequenz: %.1f\u00A0kHz%s".format(heterodyn.frequenzHz / 1000, if (auto) " (automatisch)" else "")
                // Zahl mit Einheit fett und weiß, „(automatisch)“ im Akzent, der Rest bleibt, wie er ist
                val zahlVon = "Hörfrequenz: ".length
                val zahlBis = voll.length - (if (auto) " (automatisch)".length else 0)
                SpannableString(voll).apply {
                    setSpan(StyleSpan(Typeface.BOLD), zahlVon, zahlBis, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    setSpan(ForegroundColorSpan(getColor(R.color.weiss)), zahlVon, zahlBis, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    if (auto) setSpan(ForegroundColorSpan(getColor(R.color.akzent)), zahlBis, voll.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            Hoermodus.ZEITLUPE -> "Zeitlupe: nach einem Ruf ein kurzes Stück 10× langsamer (ca. 6 s)"
            Hoermodus.AUS -> "Ton aus"
        }
    }

    /**
     * [pulsfolge] = der Wächter ([Pulswaechter]) war bei diesem Ruf aktiv: keine Art, Text statt Artname.
     * [nummer] und [demo] gehören zur Quelle, die das Ergebnis geliefert hat (siehe [startNr]); ein Ergebnis einer
     * gestoppten oder ersetzten Quelle ändert weder Anzeige noch Nachtliste noch Demo-Zählung.
     */
    private fun erkennungZeigen(e: Erkennung, pulsfolge: Boolean, nummer: Int, demo: Boolean) {
        if (nummer != startNr || quelle == null) return
        letzteErkennungMs = System.currentTimeMillis()
        val r = e.letzterRuf
        // Automatik: Hörfrequenz auf die lauteste Frequenz des Rufs, auf 0,5 kHz gerundet
        if (modus == Hoermodus.ECHTZEIT && System.currentTimeMillis() >= vonHandBis) {
            frequenzSetzen(Math.round(r.fMaxEkHz * 2) / 2f * 1000f, vonHand = false)
        }
        val messung = "%.0f\u00A0kHz · %.0f\u00A0ms · %d\u00A0%s"
            .format(r.fMaxEkHz, r.dauerMs, e.rufe, if (e.rufe == 1) "Ruf" else "Rufe")
        if (pulsfolge) {
            // weder Nachtliste noch Demo-Zählung; kein Foto, kein Nachweis, kein Link
            karteZeigen(Pulswaechter.TEXT_ANZEIGE, "", messung, bisherText(demo))
            pulsfolgeZeigen()
            return
        }
        val art = e.art
        if (art == null) {
            karteZeigen("Ruf erkannt, Art unklar", "", messung, bisherText(demo))
        } else {
            if (demo) {
                demoGehoert[art.name] = (demoGehoert[art.name] ?: 0) + 1
            } else {
                nachtListe.zaehlen(art.name, System.currentTimeMillis())
                nachtGeaendert = true
                // Läuft das Zuhören im Hintergrund weiter, ruft niemand statusZeigen() auf: dann hier sichern, aber
                // höchstens alle 30 Sekunden (UI-Thread wie der Rest)
                val jetzt = android.os.SystemClock.elapsedRealtime()
                if (jetzt - letzteSicherungMs >= SICHERN_ALLE_MS) {
                    letzteSicherungMs = jetzt
                    nachtSichern()
                }
            }
            // das Wort aus der gemeinsamen Regel (wie im Log), ohne Prozentzahl
            val wort = Wortregel.wort(e.stufe ?: Wortregel.VIELLEICHT)
            karteZeigen(art.name, "$wort · ${art.latein}", messung, bisherText(demo))
        }
        artZeigen(art)
    }

    /**
     * Füllt die Artenkarte: Name und drei Zeilen darunter (Wort und lateinischer Name, Messwerte, bisher Gehörtes).
     * Eine leere Zeile verschwindet samt Symbol; die Trennlinie steht nur zwischen Zeile 1 und Zeile 2.
     */
    private fun karteZeigen(name: String, zeile1: String, zeile2: String, zeile3: String) {
        artName.text = name
        artZeile1.text = zeile1
        artZeile1.visibility = if (zeile1.isEmpty()) View.GONE else View.VISIBLE
        artZeile2.text = zeile2
        artReihe2.visibility = if (zeile2.isEmpty()) View.GONE else View.VISIBLE
        artText.text = zeile3
        artReihe3.visibility = if (zeile3.isEmpty()) View.GONE else View.VISIBLE
        // die dritte Zeile steht unter dem Foto und nicht mehr in derselben Spalte
        artTrenner.visibility = if (zeile1.isNotEmpty() && zeile2.isNotEmpty()) View.VISIBLE else View.GONE
    }

    /**
     * Zustand ohne Erkennung, auch beim Start: nur „Gerade keine Rufe“ und was bisher zu hören war. Foto und Nachweis
     * bleiben, wie sie sind: das Foto der zuletzt gezeigten Art, nach einer Pulsfolge der Platzhalter.
     */
    private fun keineRufeZeigen() {
        karteZeigen("Gerade keine Rufe", "", "", bisherText())
        weiterZeigen(false)
    }

    /** Foto und Link bleiben stehen, bis eine andere Art erkannt wird; das „›“ ist da, wenn es einen Link gibt. */
    private fun artZeigen(art: Art?) {
        weiterZeigen(art != null)
        if (art == null || art == gezeigt) return
        gezeigt = art
        artBild.setImageResource(art.foto.bild)
        artBild.visibility = View.VISIBLE
        artFoto.text = art.foto.nachweis
        artFoto.visibility = View.VISIBLE
    }

    /**
     * Pulsfolge: kein Foto und kein Bildnachweis; ein Tipp auf Name oder Foto öffnet nichts (auch nicht die zuletzt gezeigte Art).
     * Statt des Fotos erscheint der Platzhalter; der Nachweis bleibt unsichtbar stehen, damit die Karte nicht springt.
     */
    private fun pulsfolgeZeigen() {
        weiterZeigen(false)
        gezeigt = null
        artBild.visibility = View.GONE
        artFoto.visibility = View.INVISIBLE
    }

    /**
     * „›“ rechts in der Karte: unsichtbar ist auch nicht antippbar; der Platz bleibt, damit der Text nicht springt.
     * Der Name ist nur antippbar, solange das „›“ da ist (nicht bei „Gerade keine Rufe“); das Foto, solange es zu sehen ist.
     */
    private fun weiterZeigen(an: Boolean) {
        artWeiter.visibility = if (an) View.VISIBLE else View.INVISIBLE
        artName.isClickable = an
    }

    /**
     * Stellt alles ein, was von Schrift und Bildschirmbreite abhängt: ob die Knöpfe Symbole tragen, die Fotogröße,
     * die Knopftexte und die gemeinsame Schriftgröße der Knopfzeile. Beim Start und bei jeder Änderung der Konfiguration.
     */
    private fun anpassen(konfig: Configuration) {
        symbole = konfig.fontScale <= 1.3f && konfig.screenWidthDp >= 360
        // Bei großer Schrift oder schmalem Schirm bleibt mehr Platz für den Text neben dem Foto
        val klein = konfig.screenWidthDp < 380 || konfig.fontScale > 1.15f
        val d = resources.displayMetrics.density
        artRahmen.layoutParams = artRahmen.layoutParams.apply {
            width = ((if (klein) 96 else 120) * d).toInt()
            height = ((if (klein) 72 else 90) * d).toInt()
        }
        knopfSetzen(findViewById(R.id.knopf_usb), "USB", R.drawable.ic_usb)
        knopfSetzen(findViewById(R.id.knopf_demo), "Demo", R.drawable.ic_wiedergabe)
        knopfSetzen(findViewById(R.id.knopf_log), "Log", R.drawable.ic_liste)
        knopfSetzen(knopfTon, modus.text, tonSymbol(modus))
        // Gemessen wird erst nach dem Layout mit den neuen Texten
        knopfzeile.post { schriftAnpassen() }
    }

    private fun tonSymbol(m: Hoermodus): Int =
        if (m == Hoermodus.AUS) R.drawable.ic_lautsprecher_aus else R.drawable.ic_lautsprecher

    private fun tonText(m: Hoermodus): CharSequence = knopfText(m.text, tonSymbol(m))

    /** Setzt den Knopftext mit Symbol ([knopfText]); Bedienungshilfen bekommen dann den Text ohne das Leerzeichen davor. */
    private fun knopfSetzen(k: Button, text: String, symbol: Int) {
        val t = knopfText(text, symbol)
        k.text = t
        k.contentDescription = if (t.length != text.length) text else null
    }

    /**
     * Knopftext mit Symbol am Anfang (16 dp, 5 dp Abstand), sofern Symbole an sind. Das Symbol sitzt auf einem
     * geschützten Leerzeichen: So steht es mit dem Text gemeinsam in der Knopfmitte, und zwischen Symbol und Text
     * bricht nichts um.
     */
    private fun knopfText(text: String, symbol: Int): CharSequence {
        if (!symbole) return text
        val d = getDrawable(symbol)?.mutate() ?: return text
        val dichte = resources.displayMetrics.density
        val s = (16 * dichte).toInt()
        d.setBounds(0, 0, s, s)
        return SpannableString("\u00A0$text").apply {
            setSpan(SymbolSpan(d, (5 * dichte).toInt()), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    /** Eine gemeinsame Schriftgröße für die Knopfzeile; beim Ton-Knopf zählt der breiteste seiner drei Texte. */
    private fun schriftAnpassen() {
        val tonTexte = Hoermodus.entries.map { tonText(it) }
        gemeinsameSchrift(knoepfe) { k -> if (k === knopfTon) tonTexte else listOf(k.text) }
    }

    private fun oeffnen(adresse: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(adresse)))
        } catch (_: Exception) {
            meldungen.setzen(Meldungen.Von.APP, "Kein Browser gefunden", MELDUNG_MS)
        }
    }

    private fun bisherText(demo: Boolean = quelle is DemoQuelle): String =
        Nachtliste.bisherText(if (demo) demoGehoert else nachtListe.aktuell(System.currentTimeMillis()))

    private fun statusZeigen() {
        if (letzteErkennungMs > 0 && System.currentTimeMillis() - letzteErkennungMs > 4000) {
            letzteErkennungMs = 0
            keineRufeZeigen()
        }
        val text = meldungen.aktuell() ?: quelle?.zustand() ?: "Bereit: Kästchen anstecken oder Demo starten"
        // Läuft eine USB-Quelle ohne Hintergrunddienst (und ist der Start nicht gerade unterwegs), steht es bei jedem Text dabei
        val ohneDienst = quelle is UsbQuelle && !HoerDienst.laeuft && !HoerDienst.startet
        status.text = if (ohneDienst) "$text · ohne Hintergrunddienst" else text
        frequenzAnzeigen()
        nachtSichern()
        haupt.postDelayed({ statusZeigen() }, 500)
    }

    @Suppress("DEPRECATION")
    private fun geraetAus(intent: Intent): UsbDevice? =
        if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }

    private companion object {
        const val AKTION_ERLAUBNIS = "at.fledermaus.detektor.USB_ERLAUBNIS"
        const val VON_HAND_MS = 15_000L
        /** So lange bleibt eine einmalige Meldung in der Statuszeile stehen */
        const val MELDUNG_MS = 10_000L
        /** Die Nachtliste wird aus der Anzeige heraus höchstens so oft gesichert */
        const val SICHERN_ALLE_MS = 30_000L
    }
}

enum class Hoermodus(val text: String) {
    ECHTZEIT("Echtzeit"),
    ZEITLUPE("Zeitlupe"),
    AUS("Ton aus"),
}
