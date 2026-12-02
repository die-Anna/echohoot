package at.fledermaus.detektor

/**
 * Typische Rufmerkmale heimischer Arten bzw. Gruppen (Ortungsrufe im freien Flug).
 * Richtwerte aus der Literatur (Skiba, Barataud, Bestimmungsschlüssel der Koordinationsstellen),
 * bewusst etwas weit gefasst. Arten mit sehr ähnlichen Rufen sind zu Gruppen zusammengefasst.
 *
 * Werte: lauteste Frequenz (kHz), Dauer (ms), Bandbreite (kHz), Endfrequenz (kHz).
 */
data class Art(
    val name: String,
    val latein: String,
    val fMaxE: ClosedFloatingPointRange<Float>,
    val dauer: ClosedFloatingPointRange<Float>,
    val bandbreite: ClosedFloatingPointRange<Float>,
    val fEnde: ClosedFloatingPointRange<Float>,
    /** Titel des Artikels in der deutschen Wikipedia */
    val wikipedia: String,
    val foto: Foto,
)

/**
 * Frei lizenziertes Foto von Wikimedia Commons, fix in der App (geht auch ohne Netz).
 * [datei] ist der Dateiname auf Commons, dort stehen Lizenztext und Herkunft.
 */
data class Foto(
    val bild: Int,
    val zeigt: String,
    val urheber: String,
    val lizenz: String,
    val datei: String,
) {
    val nachweis get() = "Foto: $zeigt · $urheber · $lizenz · Wikimedia Commons"
}

object Arten {
    val alle = listOf(
        Art("Zwergfledermaus", "Pipistrellus pipistrellus", 42f..51f, 3f..10f, 3f..40f, 42f..50f,
            "Zwergfledermaus",
            Foto(R.drawable.art_zwerg, "Zwergfledermaus", "Jeffdelonge", "CC BY-SA 3.0", "Pipistrellus_pipistrellus01.jpg"),
        ),
        Art("Mückenfledermaus", "Pipistrellus pygmaeus", 51f..62f, 3f..10f, 3f..40f, 50f..60f,
            "Mückenfledermaus",
            Foto(R.drawable.art_muecken, "Mückenfledermaus", "Evgeniy Yakhontov", "CC BY-SA 3.0", "Pipistrellus_pygmaeus01.jpg"),
        ),
        Art("Rauhaut- oder Weißrandfledermaus", "Pipistrellus nathusii / kuhlii", 35f..42f, 4f..12f, 3f..35f, 34f..41f,
            "Rauhautfledermaus",
            Foto(R.drawable.art_rauhaut, "Rauhautfledermaus", "Mnolf", "CC BY-SA 3.0", "Pipistrellus_nathusii.jpg"),
        ),
        Art("Alpenfledermaus", "Hypsugo savii", 30f..36f, 5f..14f, 2f..25f, 29f..35f,
            "Alpenfledermaus",
            Foto(R.drawable.art_alpen, "Alpenfledermaus", "Royonx", "CC0", "Vespere_de_Savi.jpg"),
        ),
        Art("Großer Abendsegler", "Nyctalus noctula", 17f..24f, 10f..30f, 1f..12f, 16.5f..21.5f,
            "Großer_Abendsegler",
            Foto(R.drawable.art_abendsegler, "Großer Abendsegler", "Mnolf", "CC BY-SA 3.0", "Nyctalus_noctula.jpg"),
        ),
        Art("Kleiner Abendsegler oder Zweifarbfledermaus", "Nyctalus leisleri / Vespertilio murinus", 22f..28f, 7f..20f, 2f..15f, 21f..27f,
            "Kleiner_Abendsegler",
            Foto(R.drawable.art_kleiner_abendsegler, "Kleiner Abendsegler", "Manuel Werner", "CC BY-SA 3.0", "Nyctalus_leisleri.jpg"),
        ),
        Art("Breitflügel- oder Nordfledermaus", "Eptesicus serotinus / nilssonii", 25f..33f, 6f..16f, 8f..35f, 22f..30f,
            "Breitflügelfledermaus",
            Foto(R.drawable.art_breitfluegel, "Breitflügelfledermaus", "Mnolf", "CC BY-SA 3.0", "Eptesicus_serotinus.jpg"),
        ),
        Art("Mausohr-Art", "Myotis (Art nach Ruf kaum bestimmbar)", 30f..60f, 1.5f..8f, 35f..100f, 18f..40f,
            "Mausohren",
            Foto(R.drawable.art_myotis, "Großes Mausohr", "Manuel Werner", "CC BY-SA 3.0", "Myotis.jpg"),
        ),
    )

    fun nachName(name: String): Art? = alle.firstOrNull { it.name == name }

    /** Zugehörigkeit 1 im Bereich, außerhalb über 20 % der Bereichsmitte linear auf 0. */
    private fun passt(wert: Float, b: ClosedFloatingPointRange<Float>): Float {
        if (wert in b) return 1f
        val toleranz = maxOf(0.2f * (b.start + b.endInclusive) / 2f, 1f)
        val abstand = if (wert < b.start) b.start - wert else wert - b.endInclusive
        return (1f - abstand / toleranz).coerceAtLeast(0f)
    }

    fun bewerten(r: Ruf): List<Pair<Art, Float>> =
        alle.map { a ->
            a to passt(r.fMaxEkHz, a.fMaxE) * passt(r.dauerMs, a.dauer) *
                passt(r.bandbreiteKHz, a.bandbreite) * passt(r.fEndeKHz, a.fEnde)
        }.sortedByDescending { it.second }
}
