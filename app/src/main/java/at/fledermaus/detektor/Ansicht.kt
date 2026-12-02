package at.fledermaus.detektor

import android.graphics.Outline
import android.os.Build
import android.text.Layout
import android.text.TextPaint
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.TextView
import kotlin.math.abs

/**
 * Rundet die Ecken einer View ab (clipToOutline als XML-Attribut gibt es erst ab Android 12); beschneidet auch die Kinder.
 * Der Radius folgt der aktuellen Dichte; nach einer Änderung ohne neue Größe der View invalidateOutline() aufrufen.
 */
fun View.runden(radiusDp: Int) {
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radiusDp * view.resources.displayMetrics.density)
        }
    }
    clipToOutline = true
}

/**
 * Gibt allen [knoepfe]n eine gemeinsame Schriftgröße: die größte von 14 sp abwärts (in 0,5-sp-Schritten, höchstens
 * bis 9 sp), bei der jeder Knopf seinen Text in einer Zeile unterbringt. Mit autoSize hätte jeder Knopf eine andere
 * Größe bekommen. [texte] nennt je Knopf alle Texte, die er zeigen kann; es zählt der breiteste, damit die Größe beim
 * Umschalten nicht springt. Ein Knopf, der noch nicht vermessen ist (Breite 0), gilt als passend.
 */
fun gemeinsameSchrift(knoepfe: List<TextView>, texte: (TextView) -> List<CharSequence> = { listOf(it.text) }) {
    if (knoepfe.isEmpty()) return
    val papier = TextPaint(knoepfe[0].paint)
    val dm = knoepfe[0].resources.displayMetrics
    val alle = knoepfe.map { it to texte(it) }
    fun passt(px: Float): Boolean {
        papier.textSize = px
        return alle.all { (k, t) ->
            val platz = k.width - k.paddingLeft - k.paddingRight
            k.width == 0 || t.all { Layout.getDesiredWidth(it, papier) <= platz }
        }
    }
    var sp = 14f
    while (sp > 9f && !passt(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, dm))) sp -= 0.5f
    val px = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, dm)
    for (k in knoepfe) if (abs(k.textSize - px) > 0.01f) k.setTextSize(TypedValue.COMPLEX_UNIT_PX, px)
}

/**
 * Größen in sp rechnet Android beim Aufbau des Layouts einmal in Pixel um. Eine Activity, die bei einer Änderung der
 * Schriftgröße nicht neu erzeugt wird, merkt sich darum die sp-Werte, solange sie noch stimmen, und setzt sie bei jeder
 * Änderung mit [neuSetzen] neu. Sonst behielten sie ihre alte Größe in Pixeln. Erfasst werden die Schriftgrößen aller
 * Texte unter [wurzel] außer [ausser] und Breite, Höhe und Abstand nach oben der Views mit android:tag="mitSchrift"
 * (Symbole neben einem Text, mit festen Maßen in sp). Anlegen, bevor Code eine dieser Größen ändert.
 */
class SpMasse(wurzel: View, ausser: Collection<View> = emptyList()) {
    private val schrift = HashMap<TextView, Float>()

    /** je View: Breite, Höhe und Abstand nach oben in sp */
    private val symbole = HashMap<View, FloatArray>()

    init {
        val dm = wurzel.resources.displayMetrics
        fun sammeln(v: View) {
            if (v is TextView && v !in ausser) schrift[v] = pxZuSp(v.textSize, dm)
            if (v.tag == "mitSchrift") {
                val lp = v.layoutParams as ViewGroup.MarginLayoutParams
                symbole[v] = intArrayOf(lp.width, lp.height, lp.topMargin).map { pxZuSp(it.toFloat(), dm) }.toFloatArray()
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) sammeln(v.getChildAt(i))
        }
        sammeln(wurzel)
    }

    /** Setzt alle gemerkten Größen mit der aktuellen Schrifteinstellung neu. */
    fun neuSetzen() {
        for ((t, sp) in schrift) t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        for ((v, m) in symbole) {
            val dm = v.resources.displayMetrics
            v.layoutParams = (v.layoutParams as ViewGroup.MarginLayoutParams).apply {
                width = spZuPx(m[0], dm)
                height = spZuPx(m[1], dm)
                topMargin = spZuPx(m[2], dm)
            }
        }
    }
}

/** Pixel in sp. Ab Android 14 wächst große Schrift nicht mehr gleichmäßig, dort rechnet das System zurück. */
@Suppress("DEPRECATION")
private fun pxZuSp(px: Float, dm: DisplayMetrics): Float =
    if (Build.VERSION.SDK_INT >= 34) TypedValue.deriveDimension(TypedValue.COMPLEX_UNIT_SP, px, dm) else px / dm.scaledDensity

/** sp in ganze Pixel, gerundet wie beim Aufbau des Layouts: ein Wert über 0 ergibt mindestens 1 Pixel. */
private fun spZuPx(sp: Float, dm: DisplayMetrics): Int {
    val px = (TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, dm) + 0.5f).toInt()
    return if (px == 0 && sp > 0f) 1 else px
}
