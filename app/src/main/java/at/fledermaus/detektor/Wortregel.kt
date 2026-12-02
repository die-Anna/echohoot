package at.fledermaus.detektor

/**
 * Die drei Wörter („ziemlich sicher“, „wahrscheinlich“, „vielleicht“) für Anzeige und Log aus EINER Regel
 * (Durchsicht 2, Entscheidung 15; zaehler-Z2, fehlalarm-N2). Das Wort sagt, wie eindeutig die Rufe zu einer Art
 * passen, es ist keine Wahrscheinlichkeit; eine Prozentzahl gibt es nirgends mehr.
 *
 * Eingang sind drei Werte über die Rufe, die die Anzeige (3-Sekunden-Fenster, [Rufanalyse]) oder die Begegnung
 * ([Begegnungszaehler]) umfasst:
 * - Suchruf: ein Ruf, dessen Beginn mindestens [SUCH_MS] nach dem Beginn des vorigen Rufs liegt (der erste Ruf
 *   gilt als Suchruf). Dichte kurze Rufe kurz vor einem Fang (Fangversuch) passen schlecht zu jeder Art und
 *   würden das Wort sonst grundlos drücken.
 * - p25: mittlere Bewertung der gezeigten Art über die Suchrufe, n25: Zahl der Suchrufe.
 * - z: Summe der zweitbesten Art geteilt durch die Summe der gezeigten Art, über alle Rufe.
 *
 * Modellwerte der Durchsicht (künstliche Signale, echter Code): Fledermäuse in der Anzeige 15867/2123/1 statt
 * 5831/12160/0 Anzeigen mit „ziemlich sicher“/„wahrscheinlich“/„vielleicht“; Heuschrecken 9/225/104 statt 128/159/51.
 * Am Gerät nicht gemessen.
 */
object Wortregel {
    /** Mindestabstand zum Beginn des vorigen Rufs, ab dem ein Ruf als Suchruf zählt (ms). */
    const val SUCH_MS = 25.0

    const val VIELLEICHT = 0
    const val WAHRSCHEINLICH = 1
    const val ZIEMLICH_SICHER = 2

    /** Stufe 2: Passung der Suchrufe, Abstand zur zweitbesten Art und Zahl der Suchrufe. */
    const val SICHER_PASSUNG = 0.75f
    const val SICHER_ZWEITE = 0.6f
    const val SICHER_RUFE = 3

    /** Stufe 1: mindestens ein Suchruf und diese mittlere Passung. */
    const val WAHRSCHEINLICH_PASSUNG = 0.55f

    /** Stufe der gezeigten Art: 2 = ziemlich sicher, 1 = wahrscheinlich, 0 = vielleicht. */
    fun stufe(p25: Float, z: Float, n25: Int): Int = when {
        p25 >= SICHER_PASSUNG && z <= SICHER_ZWEITE && n25 >= SICHER_RUFE -> ZIEMLICH_SICHER
        n25 >= 1 && p25 >= WAHRSCHEINLICH_PASSUNG -> WAHRSCHEINLICH
        else -> VIELLEICHT
    }

    fun wort(stufe: Int): String = when {
        stufe >= ZIEMLICH_SICHER -> "ziemlich sicher"
        stufe == WAHRSCHEINLICH -> "wahrscheinlich"
        else -> "vielleicht"
    }
}
