package at.fledermaus.detektor

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.text.style.ReplacementSpan

/**
 * Ein Symbol mitten im Text. Beim Knopf steht es so am Textanfang und wandert mit dem Text in die Mitte;
 * als Compound-Drawable klebte es am Knopfrand. Der Span liegt auf einem Leerzeichen, damit Vorlesehilfen nur den Text lesen.
 * Die Größe steht in den Grenzen von [bild] ([Drawable.setBounds]), [abstand] ist der Platz zwischen Symbol und Text in Pixeln.
 */
class SymbolSpan(private val bild: Drawable, private val abstand: Int) : ReplacementSpan() {

    override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int =
        bild.bounds.width() + abstand

    override fun draw(
        canvas: Canvas, text: CharSequence?, start: Int, end: Int,
        x: Float, top: Int, y: Int, bottom: Int, paint: Paint,
    ) {
        // senkrecht auf die Mitte zwischen Oberlänge und Unterlänge, nicht auf die Grundlinie
        val fm = paint.fontMetrics
        val mitte = y + (fm.ascent + fm.descent) / 2f
        canvas.save()
        canvas.translate(x, mitte - bild.bounds.height() / 2f)
        bild.draw(canvas)
        canvas.restore()
    }
}
