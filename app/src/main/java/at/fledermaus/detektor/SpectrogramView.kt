package at.fledermaus.detektor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View

/**
 * Laufendes Spektrogramm: Zeit nach rechts, Frequenz nach oben (0–96 kHz).
 * Antippen stellt die Überlagerungsfrequenz ein.
 */
class SpectrogramView(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    var beiAntippen: ((Float) -> Unit)? = null
    @Volatile var markeHz = 0f

    private val spalten = 600
    private val bild = Bitmap.createBitmap(spalten, Spektrum.BINS, Bitmap.Config.ARGB_8888)
    private val pixel = IntArray(Spektrum.BINS)
    private var schreibPos = 0
    private val sperre = Any()

    /** Zwei FFT-Spalten werden zu einer zusammengefasst (Maximum). */
    private var halbe: FloatArray? = null

    private val bunt = IntArray(256) { farbe(it / 255f) }
    private val pinsel = Paint(Paint.FILTER_BITMAP_FLAG)
    /** Beschriftungen der Skala (10 bis 90 kHz), einmal angelegt: onDraw legt nichts an. */
    private val achsenText = Array(9) { if (it == 8) "90 kHz" else "${(it + 1) * 10}" }
    private val achse = Paint().apply {
        color = Color.argb(140, 255, 255, 255)
        textSize = achsenSchrift()
        isAntiAlias = true
    }
    private val marke = Paint().apply {
        color = Color.argb(200, 0, 255, 120)
        strokeWidth = 3f
    }
    private val quelle = Rect()
    private val ziel = Rect()

    var dbUnten = -110f
    var dbOben = -30f

    /** Wird aus dem Daten-Thread aufgerufen. */
    fun spalte(db: FloatArray) {
        val h = halbe
        if (h == null) {
            halbe = db.copyOf()
            return
        }
        halbe = null
        val spanne = dbOben - dbUnten
        for (k in 0 until Spektrum.BINS) {
            val wert = maxOf(h[k], db[k])
            val i = (((wert - dbUnten) / spanne) * 255).toInt().coerceIn(0, 255)
            pixel[Spektrum.BINS - 1 - k] = bunt[i]
        }
        synchronized(sperre) {
            bild.setPixels(pixel, 0, 1, schreibPos, 0, 1, Spektrum.BINS)
            schreibPos = (schreibPos + 1) % spalten
        }
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.BLACK)
        val b = width
        val hoehe = height
        synchronized(sperre) {
            // älterer Teil: schreibPos bis Ende, neuerer Teil: 0 bis schreibPos
            val alt = spalten - schreibPos
            val xTeil = b * alt / spalten
            quelle.set(schreibPos, 0, spalten, Spektrum.BINS)
            ziel.set(0, 0, xTeil, hoehe)
            canvas.drawBitmap(bild, quelle, ziel, pinsel)
            quelle.set(0, 0, schreibPos, Spektrum.BINS)
            ziel.set(xTeil, 0, b, hoehe)
            canvas.drawBitmap(bild, quelle, ziel, pinsel)
        }
        val maxHz = Protokoll.ABTASTRATE / 2f
        // Schrift in sp: folgt der Schriftgröße des Handys (die Activity wird bei deren Änderung nicht neu gebaut)
        // und nie größer als der Abstand der Markierungen erlaubt (bei großer Schrift und wenig Höhe überdecken sich sonst die Zahlen)
        achse.textSize = minOf(achsenSchrift(), hoehe * 10f / 96f * 0.7f).coerceAtLeast(1f)
        val dichte = resources.displayMetrics.density
        var khz = 10
        while (khz < 96) {
            val y = hoehe * (1 - khz * 1000 / maxHz)
            canvas.drawLine(0f, y, 6 * dichte, y, achse)
            // die Einheit steht nur am obersten Strich
            canvas.drawText(achsenText[khz / 10 - 1], 8 * dichte, y + achse.textSize * 0.35f, achse)
            khz += 10
        }
        if (markeHz > 0) {
            val y = hoehe * (1 - markeHz / maxHz)
            canvas.drawLine(b - 60f, y, b.toFloat(), y, marke)
        }
    }

    /** 11 sp in Pixeln, nach der aktuellen Schriftgröße des Handys. */
    private fun achsenSchrift() =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, resources.displayMetrics)

    override fun onTouchEvent(e: MotionEvent): Boolean {
        // Liegt die Ansicht in einem Rollbereich, soll Ziehen die Hörfrequenz setzen und nicht den Bereich rollen
        if (e.action == MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
        if (e.action == MotionEvent.ACTION_DOWN || e.action == MotionEvent.ACTION_MOVE) {
            val hz = (1 - e.y / height) * Protokoll.ABTASTRATE / 2f
            beiAntippen?.invoke(hz.coerceIn(Heterodyn.MIN_HZ, Heterodyn.MAX_HZ))
            return true
        }
        return super.onTouchEvent(e)
    }

    companion object {
        /** Schwarz, Blau, Violett, Rot, Gelb, Weiß. */
        private val STUETZEN = arrayOf(
            floatArrayOf(0f, 0f, 0f, 0f),
            floatArrayOf(0.25f, 20f, 20f, 140f),
            floatArrayOf(0.5f, 150f, 30f, 160f),
            floatArrayOf(0.7f, 240f, 60f, 40f),
            floatArrayOf(0.88f, 255f, 210f, 40f),
            floatArrayOf(1f, 255f, 255f, 255f),
        )

        fun farbe(x: Float): Int {
            for (i in 1 until STUETZEN.size) {
                val a = STUETZEN[i - 1]
                val z = STUETZEN[i]
                if (x <= z[0]) {
                    val t = (x - a[0]) / (z[0] - a[0])
                    return Color.rgb(
                        (a[1] + t * (z[1] - a[1])).toInt(),
                        (a[2] + t * (z[2] - a[2])).toInt(),
                        (a[3] + t * (z[3] - a[3])).toInt(),
                    )
                }
            }
            return Color.WHITE
        }

        /**
         * Spektrogramm einer Aufnahme als Bild (Zeit nach rechts, 0–96 kHz nach oben).
         * Der Farbbereich richtet sich nach dem lautesten Wert, damit leise Aufnahmen sichtbar bleiben.
         */
        fun bild(pcm: ShortArray): Bitmap {
            val spalten = ArrayList<FloatArray>()
            Spektrum { spalten.add(it.copyOf()) }.werte(pcm, pcm.size)
            val b = Bitmap.createBitmap(maxOf(spalten.size, 1), Spektrum.BINS, Bitmap.Config.ARGB_8888)
            val oben = spalten.maxOfOrNull { s -> s.max() } ?: -30f
            val unten = oben - 70f
            val pixel = IntArray(Spektrum.BINS)
            spalten.forEachIndexed { x, db ->
                for (k in 0 until Spektrum.BINS) {
                    val i = (((db[k] - unten) / 70f) * 255).toInt().coerceIn(0, 255)
                    pixel[Spektrum.BINS - 1 - k] = farbe(i / 255f)
                }
                b.setPixels(pixel, 0, 1, x, 0, 1, Spektrum.BINS)
            }
            return b
        }
    }
}
