package at.fledermaus.detektor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

/**
 * Hält die App im Vordergrund, solange der Pico zuhört, damit Android sie bei ausgeschaltetem
 * Bildschirm nicht anhält. Die Arbeit selbst (Quelle, Analyse, Ton, Log) bleibt in der [MainActivity];
 * der Dienst zeigt nur die Benachrichtigung („EchoHoot hört zu“, antippen öffnet die App, „Stopp“ beendet das Zuhören)
 * und hält den Prozessor wach. Wird die App weggewischt, endet auch der Dienst.
 */
class HoerDienst : Service() {
    private var wachhalter: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == AKTION_STOPP) {
            // Die Quelle gehört der Activity: sie soll stoppen (und beendet dann den Dienst)
            sendBroadcast(Intent(AKTION_STOPP_MELDUNG).setPackage(packageName))
            stopSelf()
            return START_NOT_STICKY
        }
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(KANAL, "Zuhören", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Zeigt, dass EchoHoot im Hintergrund zuhört"
                setShowBadge(false)
            },
        )
        val oeffnen = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopp = PendingIntent.getService(
            this, 1, Intent(this, HoerDienst::class.java).setAction(AKTION_STOPP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(this, KANAL)
            .setSmallIcon(R.drawable.ic_zuhoeren)
            .setContentTitle("EchoHoot hört zu")
            .setContentText("Antippen öffnet die App")
            .setContentIntent(oeffnen)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "Stopp", stopp).build())
            .build()
        // Typ „location“ nur, wenn der Ort gespeichert werden soll und die Erlaubnis da ist (ab Android 10; damit kommt
        // der Ort auch bei dunklem Bildschirm). Wirft das (ab Android 14 verlangt startForeground die Voraussetzungen
        // jedes Typs, bei Start aus dem Hintergrund mit „Während der Nutzung“ gilt das nicht), geht es nur mit
        // „connectedDevice“: Das Zuhören darf daran nie scheitern.
        val warSchonDa = zustand.laeuft
        val ergebnis = Vordergrund.versuchen(ortTypGewuenscht(this)) { mitOrtTyp ->
            if (Build.VERSION.SDK_INT >= 29) {
                val typ = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
                    if (mitOrtTyp) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
                startForeground(ID, n, typ)
            } else {
                startForeground(ID, n)
            }
        }
        // Ein erneuter Aufruf (Typ wechseln) darf einen laufenden Dienst nicht beenden, wenn er scheitert
        val imVordergrund = ergebnis != Vordergrund.Ergebnis.GESCHEITERT || warSchonDa
        if (ergebnis != Vordergrund.Ergebnis.GESCHEITERT) {
            mitOrt = ergebnis == Vordergrund.Ergebnis.MIT_ORT
            ortTypGesichert = mitOrt && appSichtbar
        }
        // Erst jetzt ist die Frist von startForegroundService erfüllt: ein aufgeschobener Stopp darf nachgeholt werden
        val stoppNachholen = zustand.vordergrund(imVordergrund)
        if (!imVordergrund || stoppNachholen) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (wachhalter == null) {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            wachhalter = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "EchoHoot:zuhoeren").apply {
                acquire(MAX_STUNDEN * 3_600_000L)
            }
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // App weggewischt: alles beenden
        sendBroadcast(Intent(AKTION_STOPP_MELDUNG).setPackage(packageName))
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        wachhalter?.takeIf { it.isHeld }?.release()
        wachhalter = null
        zustand.beendet()
        mitOrt = false
        ortTypGesichert = false
        super.onDestroy()
    }

    companion object {
        private val zustand = DienstZustand()

        /** Ob der Dienst wirklich im Vordergrund läuft (startForeground ist gelungen und er läuft noch). */
        val laeuft: Boolean get() = zustand.laeuft

        /** Ob ein Start gerade unterwegs ist (startForegroundService gerufen, startForeground noch nicht). */
        val startet: Boolean get() = zustand.startet

        /** Ob der Dienst zusätzlich den Typ „location“ trägt (gesetzt im Dienst nach startForeground). */
        @Volatile var mitOrt = false
            private set

        /** Ob dieser Typ bei sichtbarer App angemeldet wurde (nur dann ist der Standortzugriff sicher). */
        @Volatile private var ortTypGesichert = false

        /** Von der MainActivity gesetzt (onResume/onPause): Die App ist gerade sichtbar. */
        @Volatile var appSichtbar = false

        /** Soll der Dienst den Typ „location“ tragen? Nur ab Android 10, mit Schalter, Erlaubnis und eingeschalteter Ortung. */
        internal fun ortTypGewuenscht(sdk: Int, ortAn: Boolean, erlaubt: Boolean, ortsdienstAn: Boolean) =
            sdk >= 29 && ortAn && erlaubt && ortsdienstAn

        private fun ortTypGewuenscht(c: Context): Boolean = try {
            val o = Ortung(c)
            ortTypGewuenscht(Build.VERSION.SDK_INT, Einstellungen.ortAn(c), o.erlaubt(), o.ortsdienstAn())
        } catch (_: Exception) {
            false
        }

        /**
         * Bei sichtbarer App: Passt der Typ des laufenden Dienstes nicht mehr zum Wunsch (Ort speichern umgeschaltet,
         * Erlaubnis oder Ortung später erteilt, Start aus dem Hintergrund ohne Typ), meldet ein erneuter Start
         * den Typ neu (startForeground darf mit anderem Typ wiederholt werden).
         */
        fun typPruefen(c: Context) {
            if (!appSichtbar || (!zustand.laeuft && !zustand.startet)) return
            val wunsch = ortTypGewuenscht(c)
            if (wunsch == mitOrt && (!wunsch || ortTypGesichert)) return
            starten(c)
        }

        const val AKTION_STOPP = "at.fledermaus.detektor.STOPP"
        /** Rundruf an die Activity: Zuhören beenden */
        const val AKTION_STOPP_MELDUNG = "at.fledermaus.detektor.STOPP_MELDUNG"
        private const val KANAL = "zuhoeren"
        private const val ID = 1
        private const val MAX_STUNDEN = 12

        /** Gibt false zurück, wenn Android den Dienststart verweigert (dann läuft das Zuhören nur im Vordergrund). */
        fun starten(c: Context): Boolean {
            zustand.startAngefordert()
            return try {
                c.startForegroundService(Intent(c, HoerDienst::class.java))
                true
            } catch (_: Exception) {
                zustand.startAbgelehnt()
                false
            }
        }

        /**
         * Beendet den Dienst. Ist ein Start noch unterwegs, wird der Stopp aufgeschoben und im Dienst nach
         * startForeground nachgeholt: Ein stopService davor beendet die App mit einer Ausnahme.
         */
        fun beenden(c: Context) {
            if (!zustand.stoppAngefordert()) return
            try {
                c.stopService(Intent(c, HoerDienst::class.java))
            } catch (_: Exception) {
            }
        }
    }
}

/** Der Versuch, in den Vordergrund zu gehen, mit Rückfall von „connectedDevice + location“ auf „connectedDevice“. */
internal object Vordergrund {
    enum class Ergebnis { MIT_ORT, NUR_GERAET, GESCHEITERT }

    /** [aufrufen] bekommt, ob der Typ „location“ dabei sein soll, und wirft, wenn Android ablehnt. */
    fun versuchen(mitOrt: Boolean, aufrufen: (Boolean) -> Unit): Ergebnis {
        if (mitOrt) {
            try {
                aufrufen(true)
                return Ergebnis.MIT_ORT
            } catch (_: RuntimeException) {
                // weiter mit dem Rückfall
            }
        }
        return try {
            aufrufen(false)
            Ergebnis.NUR_GERAET
        } catch (_: RuntimeException) {
            Ergebnis.GESCHEITERT
        }
    }
}

/**
 * Was die Activity über den Dienst wissen muss, ohne Android: läuft er im Vordergrund, ist ein Start unterwegs,
 * wurde währenddessen ein Stopp verlangt. Alles hinter einer Sperre, weil Activity, Dienst und Rundrufe
 * es aus verschiedenen Stellen benutzen.
 */
internal class DienstZustand {
    @Volatile var laeuft = false
        private set
    private var ausstehend = 0
    private var stoppGewuenscht = false

    val startet: Boolean
        @Synchronized get() = ausstehend > 0

    /** Vor startForegroundService. Ein neuer Start nimmt einen früheren Stoppwunsch zurück. */
    @Synchronized fun startAngefordert() {
        ausstehend++
        stoppGewuenscht = false
    }

    /** startForegroundService hat selbst eine Ausnahme geworfen: es kommt kein onStartCommand. */
    @Synchronized fun startAbgelehnt() {
        if (ausstehend > 0) ausstehend--
    }

    /** true: der Dienst darf sofort gestoppt werden; false: der Stopp wird nach dem Start nachgeholt. */
    @Synchronized fun stoppAngefordert(): Boolean {
        if (ausstehend == 0) return true
        stoppGewuenscht = true
        return false
    }

    /**
     * Im Dienst nach dem Versuch, in den Vordergrund zu gehen. Gibt true zurück, wenn der Dienst sich jetzt
     * beenden soll (Versuch gescheitert oder aufgeschobener Stopp, und kein weiterer Start mehr unterwegs).
     */
    @Synchronized fun vordergrund(geklappt: Boolean): Boolean {
        if (!geklappt) {
            ausstehend = 0
            stoppGewuenscht = false
            laeuft = false
            return true
        }
        if (ausstehend > 0) ausstehend--
        val stopp = stoppGewuenscht && ausstehend == 0
        if (stopp) {
            stoppGewuenscht = false
            laeuft = false
        } else {
            laeuft = true
        }
        return stopp
    }

    /** onDestroy des Dienstes. */
    @Synchronized fun beendet() {
        // Android verwirft wartende Starts, wenn der Dienst zerstört wird: Zähler und Stoppwunsch dürfen nicht stehen bleiben
        laeuft = false
        ausstehend = 0
        stoppGewuenscht = false
    }
}
