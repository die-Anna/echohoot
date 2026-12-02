package at.fledermaus.detektor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import android.os.SystemClock

/**
 * Hält den letzten Standort bereit, solange der Detektor läuft.
 * Nur Android-eigene Ortung (GPS und Netz), keine Google-Dienste.
 */
class Ortung(context: Context) {
    private val ctx = context.applicationContext
    private val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    @Volatile private var letzte: Location? = null
    private var laeuft = false

    private val hoerer = LocationListener { l -> if (besser(l, letzte)) letzte = l }

    fun erlaubt() =
        ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /**
     * Auch für derzeit ausgeschaltete Anbieter anmelden (das ist erlaubt): Wird GPS später eingeschaltet,
     * kommen die Standorte von selbst. Mehrfaches Aufrufen schadet nicht.
     */
    @Suppress("MissingPermission")
    fun starten() {
        if (laeuft || !erlaubt()) return
        var angemeldet = false
        for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            try {
                if (p !in lm.allProviders) continue
                lm.getLastKnownLocation(p)?.let { if (besser(it, letzte)) letzte = it }
                // Mindestabstand 0: Das System vergleicht sonst gegen den zuletzt gelieferten Ort, und im Stehen
                // kämen kaum neue (dann fehlte nach 15 Minuten der Ort im Log)
                lm.requestLocationUpdates(p, 30_000L, 0f, hoerer, Looper.getMainLooper())
                angemeldet = true
            } catch (_: Exception) {
                // Anbieter fehlt oder Erlaubnis wurde inzwischen entzogen
            }
        }
        laeuft = angemeldet
    }

    /**
     * Beim Zurückkommen in die App: Wurde die Erlaubnis inzwischen erteilt, startet die Ortung jetzt; läuft sie
     * schon, wird der letzte bekannte Ort neu gelesen (im Stehen kommt sonst nichts nach). Wurde die Erlaubnis
     * entzogen, wird abgemeldet.
     */
    @Suppress("MissingPermission")
    fun auffrischen() {
        if (!erlaubt()) {
            stoppen()
            return
        }
        if (!laeuft) {
            starten()
            return
        }
        for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            try {
                if (p !in lm.allProviders) continue
                lm.getLastKnownLocation(p)?.let { if (besser(it, letzte)) letzte = it }
            } catch (_: Exception) {
            }
        }
    }

    /** Ob die Ortung am Handy eingeschaltet ist (Android 9 und älter kennen die Frage nicht: dann ja). */
    fun ortsdienstAn(): Boolean = try {
        if (Build.VERSION.SDK_INT >= 28) lm.isLocationEnabled else true
    } catch (_: Exception) {
        false
    }

    fun stoppen() {
        if (!laeuft) return
        laeuft = false
        try {
            lm.removeUpdates(hoerer)
        } catch (_: Exception) {
        }
    }

    /** Standort, wenn er höchstens [MAX_ALTER_MS] alt ist. */
    fun aktuell(): Location? = letzte?.takeIf { alterMs(it) <= MAX_ALTER_MS }

    private fun alterMs(l: Location) = (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000

    /** Neuer ist besser, außer er ist deutlich ungenauer und kaum neuer. */
    private fun besser(neu: Location, alt: Location?): Boolean {
        if (alt == null) return true
        val neuer = alterMs(alt) - alterMs(neu)
        if (neuer > 120_000) return true
        return neu.accuracy <= alt.accuracy * 1.5f || neuer > 30_000
    }

    companion object {
        const val MAX_ALTER_MS = 15 * 60_000L
    }
}
