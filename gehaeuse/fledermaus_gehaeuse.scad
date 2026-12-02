// EchoHoot – Gehäuse für den gesteckten Aufbau
//
// Für: Raspberry Pi Pico 2 mit Stiftleisten, Adapterplatine (FPC, 8-polig) mit eingestecktem
// Mikrofon-Flex und sechs Steckkabel Buchse–Buchse. Alles bleibt gesteckt, nichts wird gelötet
// oder abgezogen.
//
// Zwei Teile:
//   unterteil – die Schale. Sie liegt beim Druck mit der Vorderseite auf dem Druckbett. In der
//               Vorderseite sitzen das Schallloch, das Loch vor der LED und die Fledermaus.
//   deckel    – die Rückseite. Sie wird aufgesteckt und mit zwei Schrauben (3 mm) gehalten.
//
// Lage der Teile (Blick von oben in die offene Schale, USB-Öffnung links):
//   - Der Pico liegt kopfüber (Stifte nach oben) auf vier Pfosten, die USB-Buchse an der Öffnung in der USB-Wand.
//   - Die Adapterplatine liegt daneben, ebenfalls kopfüber, auf zwei Pfosten mit Zapfen und zwei
//     Stützen. Ihre Stiftleiste zeigt zur USB-Wand, das Mikrofon-Flex nach vorn durch den Schlitz
//     in die Mikrofonkammer.
//   - Das Ende des Flex liegt flach auf dem Boden über dem Schallloch und wird mit einem Streifen
//     Klebeband gehalten.
//   - Die Kabel liegen im Kreis über der Adapterplatine, um den Niederhalter des Deckels herum.
//
// Die Maße unter „NACHMESSEN“ stammen vom gesteckten Aufbau: A bis E mit dem Lineal gemessen, die
// Löcher der Adapterplatine aus einem Foto gerechnet. Wer andere Teile verwendet, misst nach und
// trägt die Werte hier ein, siehe README.md.

// Was gezeigt wird: unterteil und deckel liegen in Drucklage (für STL), beide zeigt die
// Druckansicht, einblick die Schale mit Bauteilen und dem Deckel daneben, zusammen das Gerät
// zusammengebaut mit Bauteilen
teil = "beide"; // [unterteil, deckel, beide, einblick, zusammen]
// Nur für Bilder von "zusammen": Längsschnitt durch die Adapterplatine oder durch den Pico
schnitt = "kein"; // [kein, adapter, pico]

// ---------- NACHMESSEN ----------
adp_b = 19.0;            // A: Breite der Adapterplatine
adp_l = 26.0;            // B: Länge der Adapterplatine (Kante am Flex bis Kante an der Stiftleiste)
flex_vor = 20.0;         // C: so weit steht das Mikrofon-Flex über die Kante der Adapterplatine vor
adp_huelse_vor = 12.0;   // D: so weit stehen die Kabelhülsen über die andere Kante vor
usb_oeffnung_b = 12.0;   // E: Breite der Öffnung für den USB-Stecker (Griffstück 10 mm breit, dazu 2 mm)
usb_oeffnung_h = 9.2;    // E: Höhe der Öffnung (Griffstück 6 mm dick; die Öffnung reicht bis rund 8 mm)
adp_loch_abstand = 13.5; // Abstand der zwei Löcher der Adapterplatine, Mitte zu Mitte
adp_loch_vorn = 9.2;     // Lochmitte, gemessen ab der Kante mit dem Flex
adp_loch_d = 3.2;        // Durchmesser dieser Löcher

// ---------- Pico 2 mit Stiftleisten ----------
pico_l = 51.0;
pico_b = 21.0;
pico_d = 1.0;
loch_rand_x = 2.0;       // Befestigungslöcher: Abstand vom kurzen Rand
loch_rand_y = 4.8;       // und vom langen Rand
loch_d = 2.1;
stift_rand = 1.61;       // Mitte der Stiftreihe ab dem langen Rand
stift_erster = 1.37;     // Mitte des ersten Stifts ab dem Rand mit der USB-Buchse
raster = 2.54;
leiste_h = 2.54;         // Kunststoffleiste der Stiftleiste
stift_frei = 6.1;        // freier Stift über der Kunststoffleiste
huelse_l = 14.0;         // Länge einer Kabelhülse
usb_ueber = 1.3;         // die USB-Buchse steht über den Platinenrand
usb_mitte = 1.4;         // Mitte der Buchsenöffnung über der Bestückungsseite
led_x = 4.8;             // LED: ab dem Rand mit der USB-Buchse
led_y = 4.8;             // und ab dem langen Rand bei Pin 1
bootsel_x = 12.0;        // Taste BOOTSEL, gleiche Zählweise
bootsel_y = 7.0;

// ---------- Adapterplatine und Flex ----------
adp_d = 1.6;
adp_leiste_h = 5.1;      // gewinkelte Stiftleiste samt Kabelhülsen über der Platine
adp_leiste_versatz = 0.5; // die Stiftleiste sitzt um so viel aus der Mitte, zur Seite des Pico hin
adp_huelse_auf = 2.5;    // so weit liegen die Kabelhülsen über der Platine
flex_b = 4.5;
flex_kuerzung = 1.3;     // um so viel verkürzt der Bogen nach unten die Reichweite des Flex
schall_ab_spitze = 2.8;  // Schalleinlass des Mikrofons, gemessen ab der Spitze des Flex

// ---------- Gehäuse ----------
wand = 2.0;
boden = 1.6;             // Vorderseite (liegt auf dem Druckbett)
deckel_d = 2.0;
radius = 3.0;
spiel = 0.3;             // Luft zwischen dem Rand des Deckels und der Wand, je Seite
pico_hoch = 6.0;         // Bestückungsseite des Pico über dem Boden
adp_hoch = 6.0;          // Bestückungsseite der Adapterplatine über dem Boden
kabel_bogen = 8.0;       // Platz für den Kabelbogen über den Hülsen am Pico
seiten_frei = 1.0;       // Luft zwischen Platine und Seitenwand
spalt = 1.5;             // Luft zwischen Pico und Adapterplatine
usb_luft = 1.6;          // Platinenrand des Pico bis zur USB-Wand
schott_luft = 1.5;       // Platinenrand bis zum Schott
schott_d = 1.5;
schlitz_b = 7.0;         // Schlitz im Schott für das Flex
anschlag_luft = 0.2;     // Luft zwischen dem Rand des Pico und den zwei Anschlägen am Schott
vorne_frei = 4.0;        // Spitze des Flex bis zur Vorderwand
pfosten_d = 3.5;         // Pfosten unter den Löchern des Pico
pfosten_flach = 1.1;     // die zwei Pfosten neben der USB-Buchse reichen nur so weit zu Buchse und LED
pico_zapfen_d = loch_d - 0.5;    // Zapfen in den Löchern des Pico
adp_pfosten_d = 4.8;
adp_zapfen_d = adp_loch_d - 1.2; // Zapfen in den Löchern der Adapterplatine, mit reichlich Spiel
adp_stuetze_x = 4.8;     // zwei Stützen ohne Zapfen unter der Adapterplatine: ab der Kante mit der Stiftleiste
adp_stuetze_y = 7.7;     // und ab der Mittellinie der Platine, nach beiden Seiten
adp_stuetze_d = 3.0;
schallloch_d = 2.4;      // innen, am Mikrofon
schallloch_lang = 2.0;   // das Loch ist in Richtung des Flex um so viel verlängert
schall_weit = 1.5;       // um so viel weitet sich der Trichter nach außen, je Seite
led_fenster = true;
led_fenster_d = 0;       // 0 = offenes Loch vor der LED (für dunkles Filament); 0.4 = dünne Haut als Fenster (für helles)
led_fenster_dm = 5.0;    // Durchmesser des Fensters
led_loch_d = 3.2;        // Durchmesser des offenen Lochs (bleibt knapp neben dem Pfosten)
bootsel_loch = false;    // Loch, um BOOTSEL mit einer Büroklammer zu drücken
logo_b = 34;
logo_tiefe = 0.6;
dom_d = 6.0;             // Schraubdom
dom_rand = 3.0;          // Mitte des Schraubdoms ab den Innenwänden
schraube_kern_d = 2.6;   // Loch, in das sich die Schraube schneidet
schraube_durch_d = 3.4;  // Durchgangsloch im Deckel
schraube_kopf_d = 6.4;   // Senkung im Deckel
schraube_tiefe = 12;
rand_h = 3.0;            // Rand des Deckels, der in die Schale greift
rand_d = 1.6;
halter_spalt = 0.2;      // Luft zwischen Niederhalter und Platine
halter_d_spitze = 3.0;
halter_d_fuss = 7.0;
halter_pico_x = [5.0, 46.0]; // Niederhalter auf dem Pico, ab dem Rand mit der USB-Buchse
halter_adp_x = 10.5;     // Niederhalter auf der Adapterplatine, ab der Kante mit der Stiftleiste

$fn = 48;
eps = 0.01;

// ---------- abgeleitete Maße ----------
innen_radius = max(radius - wand, 0.5);
innen_b = seiten_frei + pico_b + spalt + adp_b + seiten_frei;
innen_h = pico_hoch + pico_d + leiste_h + huelse_l + kabel_bogen;
flex_reich = flex_vor - flex_kuerzung;
innen_l = usb_luft + pico_l + flex_reich + vorne_frei;
aussen_l = innen_l + 2 * wand;
aussen_b = innen_b + 2 * wand;
schale_h = boden + innen_h;
aussen_h = schale_h + deckel_d;

pico_x = wand + usb_luft;                // Rand des Pico mit der USB-Buchse
pico_y = wand + seiten_frei;
pico_z = boden + pico_hoch;              // Bestückungsseite, zeigt nach unten
stift_nah = pico_y + pico_b - stift_rand; // Reihe mit Pin 1 bis 20, liegt neben der Adapterplatine
stift_fern = pico_y + stift_rand;         // Reihe mit Pin 21 bis 40

adp_x1 = pico_x + pico_l;                // Kante der Adapterplatine mit dem Flex
adp_x0 = adp_x1 - adp_l;                 // Kante mit der Stiftleiste
adp_y = pico_y + pico_b + spalt;
adp_my = adp_y + adp_b / 2;
adp_z = boden + adp_hoch;                // Bestückungsseite, zeigt nach unten
kabel_wende = adp_x0 - adp_huelse_vor - wand; // Platz hinter den Hülsen für den Kabelbogen
kabel_wende_dom = adp_x0 - adp_huelse_vor - (wand + dom_rand + dom_d / 2); // dasselbe neben dem Schraubdom

schott_x = adp_x1 + schott_luft;
schott_h = innen_h - rand_h - 0.5;
spitze_x = adp_x1 + flex_reich;          // hier endet das Flex
schall_x = spitze_x - schall_ab_spitze;  // Mitte des Schalllochs

usb_my = pico_y + pico_b / 2;
usb_z0 = pico_z - usb_mitte - usb_oeffnung_h / 2;

led_gx = pico_x + led_x;
led_gy = pico_y + pico_b - led_y;

pico_loecher = [for (dx = [loch_rand_x, pico_l - loch_rand_x], dy = [loch_rand_y, pico_b - loch_rand_y])
    [pico_x + dx, pico_y + dy]];
adp_loecher = [for (s = [-1, 1]) [adp_x1 - adp_loch_vorn, adp_my + s * adp_loch_abstand / 2]];
// Schraubdome: [x, y, Richtung zur Ecke in x, Richtung zur Ecke in y]
dome = [
    [wand + dom_rand, wand + innen_b - dom_rand, -1, 1],
    [wand + innen_l - dom_rand, wand + dom_rand, 1, -1],
];

assert(kabel_wende >= 8, "Hinter den Kabelhülsen der Adapterplatine bleibt zu wenig Platz für den Kabelbogen");
assert(kabel_wende_dom >= 6, "Neben dem Schraubdom bleibt hinter den Kabelhülsen zu wenig Platz: adp_huelse_vor prüfen");
assert(adp_hoch >= adp_leiste_h + 0.4, "Die Stiftleiste der Adapterplatine steht am Boden an: adp_hoch erhöhen");
assert(usb_z0 >= boden - eps, "Die USB-Öffnung reicht in den Boden: pico_hoch erhöhen");
assert(adp_loch_abstand + adp_pfosten_d < adp_b + 2 * seiten_frei,
    "Die Pfosten der Adapterplatine stehen an der Seitenwand an: adp_loch_abstand, adp_b und adp_pfosten_d prüfen");
assert(adp_stuetze_y - adp_stuetze_d / 2 >= 5.1 + adp_leiste_versatz + 0.4,
    "Die Stützen der Adapterplatine stehen unter der Stiftleiste: adp_stuetze_y erhöhen");
assert(adp_stuetze_y <= adp_b / 2 - 1, "Die Stützen der Adapterplatine stehen neben der Platine: adp_stuetze_y verkleinern");
assert(adp_stuetze_x - adp_stuetze_d / 2 >= adp_huelse_auf + 0.7,
    "Die Stützen der Adapterplatine stehen unter den Kabelhülsen: adp_stuetze_x erhöhen");
assert(halter_adp_x > adp_stuetze_x && halter_adp_x < adp_l - adp_loch_vorn,
    "Der Niederhalter der Adapterplatine muss zwischen den Stützen und den Pfosten stehen: halter_adp_x prüfen");
assert(schall_x - schallloch_lang / 2 - schallloch_d / 2 - schall_weit > schott_x + schott_d + 3,
    "Das Schallloch liegt zu nah am Schott: flex_vor prüfen");
assert(flex_reich > 16, "Das Flex ist zu kurz für den Bogen zum Boden");
assert(boden - logo_tiefe >= 0.8 - eps, "Unter der Fledermaus bleibt zu wenig Boden");
assert(led_fenster_d < boden, "led_fenster_d muss kleiner als boden sein");
assert(spiel >= 0.1, "spiel ist zu klein, der Deckel klemmt");
assert(schnitt == "kein" || schnitt == "adapter" || schnitt == "pico", "schnitt muss kein, adapter oder pico sein");

// ---------- Hilfen ----------
module abgerundet(l, b, h, r) {
    hull() for (x = [r, l - r], y = [r, b - r]) translate([x, y, 0]) cylinder(r = r, h = h);
}

module fledermaus_2d(breite) {
    rechts = [
        [0, 0.16], [0.05, 0.28], [0.08, 0.14], [0.15, 0.12], [0.30, 0.22],
        [0.55, 0.12], [0.48, -0.02], [0.40, 0.03], [0.33, -0.08], [0.25, -0.02],
        [0.17, -0.13], [0.10, -0.06], [0.04, -0.17], [0, -0.13],
    ];
    links = [for (i = [len(rechts) - 2 : -1 : 1]) [-rechts[i][0], rechts[i][1]]];
    scale(breite / 1.1) polygon(concat(rechts, links));
}

// Pfosten mit Zapfen; der Pfosten beginnt in der Haut des Bodens, damit er auch über dem
// LED-Fenster fest steht.
module pfosten(d, h, zapfen_d, zapfen_h) {
    translate([0, 0, led_fenster_d]) cylinder(d = d, h = boden + h - led_fenster_d);
    translate([0, 0, boden + h - eps]) cylinder(d = zapfen_d, h = zapfen_h - 0.5 + eps);
    translate([0, 0, boden + h + zapfen_h - 0.5 - eps]) cylinder(d1 = zapfen_d, d2 = zapfen_d - 0.6, h = 0.5);
}

// Pfosten neben der USB-Buchse: zur Buchse, zur LED und zur Platinenmitte hin abgeflacht.
// zur_mitte: +1 oder -1, Richtung in y zur Mitte des Pico
module pfosten_usb(zur_mitte) {
    f = pfosten_flach;
    r = pfosten_d / 2;
    intersection() {
        pfosten(pfosten_d, pico_hoch, pico_zapfen_d, pico_d + 0.8);
        translate([-r - 1, zur_mitte > 0 ? -r - 1 : -f, 0]) cube([r + 1 + f, r + 1 + f, schale_h]);
    }
}

module dom_koerper(d) {
    hull() {
        translate([d[0], d[1], boden - eps]) cylinder(d = dom_d, h = innen_h + eps);
        translate([d[0] + d[2] * (dom_rand + 0.5) - 0.05, d[1] + d[3] * (dom_rand + 0.5) - 0.05, boden - eps])
            cube([0.1, 0.1, innen_h + eps]);
    }
}

// Öffnung für den USB-Stecker, oben mit kleinen Fasen (druckt ohne Stütze)
module usb_oeffnung() {
    b = usb_oeffnung_b;
    h = usb_oeffnung_h;
    f = 1.2;
    translate([-eps, usb_my, usb_z0]) rotate([90, 0, 90]) linear_extrude(wand + 2 * eps)
        polygon([[-b / 2, 0], [b / 2, 0], [b / 2, h - f], [b / 2 - f, h], [-b / 2 + f, h], [-b / 2, h - f]]);
}

// Schallloch als kurzer Trichter: innen klein, zur Vorderseite hin weiter
module schallloch() {
    hull() for (dx = [-schallloch_lang / 2, schallloch_lang / 2])
        translate([schall_x + dx, adp_my, -eps])
            cylinder(d1 = schallloch_d + 2 * schall_weit, d2 = schallloch_d, h = boden + 2 * eps);
}

// ---------- Unterteil (Schale) ----------
module unterteil() {
    difference() {
        union() {
            difference() {
                abgerundet(aussen_l, aussen_b, schale_h, radius);
                translate([wand, wand, boden]) abgerundet(innen_l, innen_b, innen_h + 1, innen_radius);
                if (led_fenster)
                    translate([led_gx, led_gy, led_fenster_d > 0 ? led_fenster_d : -eps])
                        cylinder(d = led_fenster_d > 0 ? led_fenster_dm : led_loch_d, h = boden + 1);
            }
            // Pfosten für den Pico
            for (p = pico_loecher) translate([p[0], p[1], 0]) {
                if (p[0] < pico_x + pico_l / 2) pfosten_usb(p[1] < usb_my ? 1 : -1);
                else pfosten(pfosten_d, pico_hoch, pico_zapfen_d, pico_d + 0.8);
            }
            // Pfosten für die Adapterplatine
            for (p = adp_loecher) translate([p[0], p[1], 0])
                pfosten(adp_pfosten_d, adp_hoch, adp_zapfen_d, adp_d + 0.8);
            // Zwei Stützen ohne Zapfen neben der Stiftleiste: Mit ihnen liegt die Adapterplatine auf
            // vier Punkten und kann nicht kippen
            for (s = [-1, 1]) translate([adp_x0 + adp_stuetze_x, adp_my + s * adp_stuetze_y, 0])
                cylinder(d = adp_stuetze_d, h = boden + adp_hoch);
            // Schott zwischen Kabelraum und Mikrofonkammer, mit Schlitz für das Flex
            difference() {
                translate([schott_x, wand - eps, boden - eps]) cube([schott_d, innen_b + 2 * eps, schott_h + eps]);
                translate([schott_x - eps, adp_my - schlitz_b / 2, boden]) cube([schott_d + 2 * eps, schlitz_b, schott_h + 1]);
            }
            // Zwei Anschläge am Schott: Sie stützen den Pico, wenn der USB-Stecker hineingedrückt wird
            for (dy = [3.5, pico_b - 3.5])
                translate([pico_x + pico_l + anschlag_luft, pico_y + dy - 1, boden - eps])
                    cube([schott_luft - anschlag_luft + eps, 2, pico_hoch + pico_d + 0.5 + eps]);
            // Schraubdome
            for (d = dome) dom_koerper(d);
        }
        usb_oeffnung();
        schallloch();
        // Fledermaus, 0,6 mm tief in der Vorderseite, Kopf zeigt nach vorn
        translate([aussen_l / 2 - 0.055 * logo_b / 1.1, aussen_b / 2, -eps]) rotate([0, 0, -90])
            linear_extrude(logo_tiefe + eps) fledermaus_2d(logo_b);
        // Löcher für die Schrauben
        for (d = dome) translate([d[0], d[1], schale_h - schraube_tiefe]) cylinder(d = schraube_kern_d, h = schraube_tiefe + eps);
        if (bootsel_loch)
            translate([pico_x + bootsel_x, pico_y + pico_b - bootsel_y, -eps]) cylinder(d = 3, h = boden + 2 * eps);
    }
}

// ---------- Deckel (in Einbaulage) ----------
module niederhalter(x, y, z_unten) {
    translate([x, y, z_unten]) cylinder(d1 = halter_d_spitze, d2 = halter_d_fuss, h = schale_h - z_unten + eps);
}

module deckel_einbau() {
    senk_t = min(deckel_d - 0.5, (schraube_kopf_d - schraube_durch_d) / 2);
    difference() {
        union() {
            translate([0, 0, schale_h]) abgerundet(aussen_l, aussen_b, deckel_d, radius);
            // Rand, der in die Schale greift; an den Schraubdomen ausgespart
            difference() {
                translate([wand + spiel, wand + spiel, schale_h - rand_h])
                    abgerundet(innen_l - 2 * spiel, innen_b - 2 * spiel, rand_h + eps, innen_radius);
                translate([wand + spiel + rand_d, wand + spiel + rand_d, schale_h - rand_h - eps])
                    abgerundet(innen_l - 2 * (spiel + rand_d), innen_b - 2 * (spiel + rand_d), rand_h + 3 * eps, 0.5);
                for (d = dome) {
                    a = dom_rand + dom_d / 2 + 0.6;
                    ex = d[0] + d[2] * dom_rand; // Innenecke der Schale
                    ey = d[1] + d[3] * dom_rand;
                    translate([d[2] > 0 ? ex - a : ex - 1, d[3] > 0 ? ey - a : ey - 1, schale_h - rand_h - eps])
                        cube([a + 1, a + 1, rand_h + 3 * eps]);
                }
            }
            // Niederhalter: zwei auf dem Pico, einer auf der Adapterplatine (zwischen Stützen und Pfosten)
            for (hx = halter_pico_x) niederhalter(pico_x + hx, usb_my, pico_z + pico_d + halter_spalt);
            niederhalter(adp_x0 + halter_adp_x, adp_my, adp_z + adp_d + halter_spalt);
        }
        for (d = dome) translate([d[0], d[1], schale_h - eps]) {
            cylinder(d = schraube_durch_d, h = deckel_d + 2 * eps);
            translate([0, 0, deckel_d - senk_t + eps]) cylinder(d1 = schraube_durch_d, d2 = schraube_kopf_d, h = senk_t + eps);
        }
    }
}

module deckel_drucklage() {
    translate([0, aussen_b, aussen_h]) rotate([180, 0, 0]) deckel_einbau();
}

// ---------- Bauteile als Geister (nur für Bilder) ----------
function sstufe(t) = 3 * t * t - 2 * t * t * t;

// Schnittkörper für die Schnittbilder. Jede Farbe schneidet um ein Haar versetzt (v), sonst zeigt
// die Vorschau alle Schnittflächen in einer einzigen Farbe.
module schnittkoerper(v) {
    if (schnitt == "adapter") translate([-50, -50, -10]) cube([aussen_l + 100, adp_my + 50 + v, aussen_h + 20]);
    else if (schnitt == "pico") translate([-50, -50, -10]) cube([aussen_l + 100, usb_my + 50 + v, aussen_h + 20]);
}

// Dünne Scheibe knapp vor der Schnittfläche der Schale: zeigt deren Querschnitt in dunkler Farbe
module schnittflaeche_schale() {
    y = (schnitt == "adapter" ? adp_my : usb_my) + 0.32;
    if (schnitt != "kein") color("slategray") translate([0, y, 0]) rotate([90, 0, 0]) linear_extrude(0.04)
        projection(cut = true) rotate([-90, 0, 0]) translate([0, -y, 0]) unterteil();
}

// Färbt ein Teil ein; in der Ansicht "zusammen" wird es für die Schnittbilder aufgeschnitten
module farbe(c) {
    v = (ord(c[0]) * 7 + ord(c[1]) * 3 + len(c)) % 50 * 0.01;
    color(c) difference() {
        union() { children(); }
        if (teil == "zusammen") schnittkoerper(v);
    }
}

module huelse_am_pico(n, y) {
    farbe("black") translate([pico_x + stift_erster + (n - 1) * raster - raster / 2, y - raster / 2, pico_z + pico_d + leiste_h])
        cube([raster, raster, huelse_l]);
}

module geister() {
    // Pico, kopfüber
    farbe("green") translate([pico_x, pico_y, pico_z]) cube([pico_l, pico_b, pico_d]);
    for (y = [stift_nah, stift_fern]) {
        farbe("dimgray") translate([pico_x + 0.1, y - raster / 2, pico_z + pico_d]) cube([20 * raster, raster, leiste_h]);
        farbe("gold") for (i = [0 : 19])
            translate([pico_x + stift_erster + i * raster - 0.32, y - 0.32, pico_z + pico_d]) cube([0.64, 0.64, leiste_h + stift_frei]);
    }
    for (n = [3, 4, 5, 8, 13]) huelse_am_pico(n, stift_nah);
    huelse_am_pico(5, stift_fern);
    farbe("silver") translate([pico_x - usb_ueber, usb_my - 4, pico_z - 3.0]) cube([5.6, 8.0, 3.0]);
    farbe("red") translate([led_gx - 0.4, led_gy - 0.8, pico_z - 0.6]) cube([0.8, 1.6, 0.6]);
    farbe("ivory") translate([pico_x + bootsel_x - 2.1, pico_y + pico_b - bootsel_y - 1.6, pico_z - 2.5]) cube([4.2, 3.2, 2.5]);
    // USB-Stecker
    farbe("gray") translate([-20, usb_my - 5, pico_z - usb_mitte - 3]) cube([20 + pico_x - usb_ueber - 0.1, 10, 6]);
    // Adapterplatine, kopfüber
    farbe("seagreen") difference() {
        translate([adp_x0, adp_y, adp_z]) cube([adp_l, adp_b, adp_d]);
        for (p = adp_loecher) translate([p[0], p[1], adp_z - 1]) cylinder(d = adp_loch_d, h = adp_d + 2);
    }
    farbe("ivory") translate([adp_x1 - 1.1 - 5.3, adp_my - 4.2, adp_z - 2.0]) cube([5.3, 8.4, 2.0]);
    farbe("silver") translate([adp_x0 + adp_huelse_auf, adp_my - adp_leiste_versatz - 4.7, adp_z - 1.2]) cube([4.2, 9.4, 1.2]);
    farbe("black") translate([adp_x0 - adp_huelse_vor, adp_my - adp_leiste_versatz - 5.08, adp_z - adp_leiste_h])
        cube([adp_huelse_vor + adp_huelse_auf, 10.16, 5.08]);
    // Mikrofon-Flex: Bogen nach unten, die letzten 8 mm flach auf dem Boden
    flach = 8;
    n = 14;
    fx0 = adp_x1 - 1.1;
    fz0 = adp_z - 0.65;
    fx1 = spitze_x - flach;
    fz1 = boden + 0.05;
    farbe("darkorange") {
        for (i = [0 : n - 1]) hull() for (j = [i, i + 1])
            translate([fx0 + (fx1 - fx0) * j / n, adp_my - flex_b / 2, fz0 + (fz1 - fz0) * sstufe(j / n)]) cube([0.01, flex_b, 0.15]);
        translate([fx1, adp_my - flex_b / 2, fz1]) cube([flach, flex_b, 0.15]);
    }
    farbe("silver") translate([spitze_x - 5.2, adp_my - 1.33, fz1 + 0.15]) cube([3.5, 2.65, 1.0]);
}

// ---------- Ausgabe ----------
if (teil == "unterteil") unterteil();
else if (teil == "deckel") deckel_drucklage();
else if (teil == "beide") { unterteil(); translate([0, aussen_b + 8, 0]) deckel_drucklage(); }
else if (teil == "einblick") { unterteil(); geister(); translate([0, aussen_b + 8, 0]) color("lightsteelblue") deckel_drucklage(); }
else if (teil == "zusammen") { farbe("lightsteelblue") unterteil(); schnittflaeche_schale(); geister(); farbe("steelblue") deckel_einbau(); }
else assert(false, "teil muss unterteil, deckel, beide, einblick oder zusammen sein");

echo(str("Außenmaß: ", aussen_l, " x ", aussen_b, " x ", aussen_h, " mm"));
echo(str("Innenmaß: ", innen_l, " x ", innen_b, " x ", innen_h, " mm"));
echo(str("Schallloch: ", schall_x, " mm ab der USB-Wand außen, ", adp_my, " mm ab der Seite beim Pico"));
echo(str("Platz hinter den Kabelhülsen: ", kabel_wende, " mm, neben dem Schraubdom ", kabel_wende_dom, " mm"));
