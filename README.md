<p align="center">
  <img src="app/src/main/assets/symbol.png" width="120" alt="EchoHoot-Symbol: eine Eule mit Kopfhörern">
</p>

<h1 align="center">EchoHoot</h1>

<p align="center"><b>Fledermäuse hören – mit dem Handy und einem kleinen Kästchen.</b></p>

<p align="center">
  <a href="https://github.com/die-Anna/echohoot/releases/latest/download/EchoHoot-release.apk"><b>App laden</b></a>
  (Android 8.0 oder neuer) &nbsp;·&nbsp;
  <a href="https://github.com/die-Anna/echohoot/releases/latest/download/anleitung.pdf">Anleitung als PDF</a>
</p>

<p align="center">
  <img src="bilder/erkennung.jpg" width="260" alt="Die App zeigt die Rufe als Bild, darunter die vermutete Art">
  &nbsp;
  <img src="bilder/log.jpg" width="260" alt="Das Log einer Nacht mit sieben Begegnungen">
  <br>
  <sub>Artfotos: Manuel Werner, Mnolf, Jeffdelonge · Wikimedia Commons · CC BY-SA 3.0 (Nachweis unter „Lizenz“)</sub>
</p>

Fledermäuse rufen im Ultraschall, viel zu hoch für unsere Ohren. EchoHoot holt die Rufe herunter: Ein kleines
Kästchen mit Ultraschall-Mikrofon steckt am Handy, und die App zeigt die Rufe als Bild, lässt sie dich hören und
schlägt vor, welche Art gerade vorbeifliegt. Jede Begegnung landet im Log der Nacht, auf Wunsch mit Ort und Aufnahme.

Gespräche bleiben draußen: Hörbar und gespeichert wird nur, was über etwa 15 kHz liegt. Ohne Kästchen zeigt die
App mit „Demo“, wie es aussieht.

Die App gibt es nicht im Play Store. Lade die Datei am Handy, tipp sie an und installiere sie; Android fragt dabei
einmal, ob der Browser Apps installieren darf.

## Selbst bauen

<p align="center">
  <img src="gehaeuse/vorschau_einblick.png" width="420" alt="Blick ins offene Gehäuse mit Pico und Adapterplatine">
</p>

Im Kästchen steckt ein Raspberry Pi Pico 2. Er liest das Mikrofon, rechnet die Daten auf 192 kHz herunter und
schickt sie per USB ans Handy. Gelötet wird nichts, alles wird gesteckt. Das brauchst du:

- Raspberry Pi Pico 2 H (die Fassung mit Stiftleisten)
- Ultraschall-Mikrofon KAS-700-0164 von Syntiant (ein SPH0641LU4H-1 auf einem Flex)
- Adapterplatine für Flachbandleiter (FPC), 8-polig, Raster 0,5 mm, mit Stiftleiste 2 × 4 im Raster 2,54 mm
- 6 Steckkabel Buchse–Buchse, möglichst kurz (bis 10 cm)
- Datenkabel USB-A auf Micro-USB (ein reines Ladekabel geht nicht)
- OTG-Adapter von der Buchse deines Handys (meist USB-C) auf USB-A
- Gehäuse aus dem 3D-Drucker, dazu zwei Schrauben 3 × 10–12 mm oder ein Gummiringerl

### 1. Firmware auf den Pico

Zuerst bekommt der Pico seine Firmware, noch ohne Mikrofon. Lade
[EchoHoot-firmware.uf2](https://github.com/die-Anna/echohoot/releases/latest/download/EchoHoot-firmware.uf2),
halte die Taste BOOTSEL am Pico, steck ihn per USB an den PC und lass los. Er zeigt sich als Laufwerk `RP2350`;
zieh die Datei dort hinein. Der Pico startet neu, seine LED blinkt langsam.

<details>
<summary>Firmware selbst bauen</summary>

Aus dem Ordner `firmware`, entweder in VS Code mit der Erweiterung „Raspberry Pi Pico“ (Ordner `firmware` öffnen,
Board `pico2`, SDK 2.2.0, „Compile“) oder mit Docker (PowerShell, Linux oder macOS, im Hauptordner):

```sh
docker build -t fledermaus-pico firmware/docker
docker run --rm -v "$PWD/firmware:/src" fledermaus-pico sh -c "cmake -S . -B build-docker -G Ninja && cmake --build build-docker"
```

Das Ergebnis heißt `fledermaus_ep512.uf2` und liegt in `firmware/build-docker` (bzw. `firmware/build`).

</details>

### 2. Stecken

<p align="center">
  <img src="bilder/steckplan.png" width="540" alt="Steckplan: welche Stifte der Adapterplatine an welche Pins des Pico kommen">
</p>

- Gesteckt wird nur ohne Strom, also mit abgezogenem USB-Kabel.
- In der üblichen Zählung (Pinout von Raspberry Pi) kommt P an Pin 36, K an Pin 4, D an Pin 5 und die drei Massen
  an Pin 3, 8 und 13.
- Die Nummern an der Adapterplatine gelten für die Platine, mit der EchoHoot gebaut ist. Sieht deine anders aus,
  schau vorher nach, welcher Stift zu welchem Buchstaben am Flex führt (G P D K S G): Sind P und G vertauscht,
  kann das Mikrofon kaputtgehen.
- Ins Schallloch des Mikrofons kommt nichts, auch kein Draht und keine Druckluft.

### 3. Ausprobieren

App installieren (Link ganz oben). Den OTG-Adapter ins Handy stecken, das Datenkabel in den Adapter und ins
Kästchen. Beim ersten Mal fragt Android, ob EchoHoot das USB-Gerät öffnen darf: ja, und merken lassen. Dann hört
die App zu, und die LED am Pico blinkt schnell. Startet sie nicht von selbst: App öffnen, „USB“ antippen.

Jetzt einen Schlüsselbund eine Handbreit vor dem Mikrofon schütteln: Im Bild blitzen helle Striche auf. Das ist
noch keine Fledermaus, aber das Kästchen hört.

### 4. Ins Gehäuse

Die Teile `gehaeuse/unterteil.stl` und `gehaeuse/deckel.stl` drucken: PLA oder PETG, 0,2 mm Schichthöhe, mindestens
drei Wandlinien, ohne Stützen, so hingelegt, wie sie in der Datei liegen (kein leitfähiges Filament).

Beim Einbau bleiben alle Kabel stecken. Pico und Adapterplatine kommen kopfüber auf ihre Zapfen, das Flex läuft
durch den Schlitz in die Mikrofonkammer und liegt dort flach, der dunkle Punkt im Flex über dem Schallloch. Ein
Streifen Klebeband hält es fest; das Schallloch selbst bleibt frei. Die Kabel in lockeren Runden über die
Adapterplatine legen und vor dem Zumachen noch einmal die Probe mit dem Schlüsselbund machen. Den Deckel so
aufsetzen, dass die zwei Kegel über dem Pico sitzen, und zuschrauben.

Das Gehäuse ist gezeichnet, aber noch nicht gedruckt ausprobiert. Die Maße stehen in
`gehaeuse/fledermaus_gehaeuse.scad` (OpenSCAD).

## Lizenz

Code und Gehäuse stehen unter der [MIT-Lizenz](LICENSE). Anleitung, Steckplan, Gehäusebilder und App-Symbol stehen
unter [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/deed.de), die zwei Bilder aus der App unter
CC BY-SA 3.0. Die Artfotos in der App kommen von Wikimedia Commons; wer sie gemacht hat und unter welcher Lizenz sie
stehen, zeigt die App am Ende der Anleitung unter „Lizenzen und Nachweise“.

<details>
<summary>Genauer</summary>

- **Bilder aus der App** (`bilder/erkennung.jpg`, `bilder/log.jpg`): Sie zeigen Artfotos unter
  [CC BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/deed.de) und stehen deshalb als Ganzes ebenfalls
  unter dieser Lizenz. Die Fotos, verkleinert und beschnitten:
  [Großes Mausohr](https://commons.wikimedia.org/wiki/File:Myotis.jpg) von Manuel Werner,
  [Großer Abendsegler](https://commons.wikimedia.org/wiki/File:Nyctalus_noctula.jpg) von Mnolf,
  [Zwergfledermaus](https://commons.wikimedia.org/wiki/File:Pipistrellus_pipistrellus01.jpg) von Jeffdelonge.
- **Artfotos** in `app/src/main/res/drawable-nodpi/`: jeweils die Lizenz von Wikimedia Commons (CC BY-SA 3.0 oder
  CC0); Urheber, Lizenz und Link zu jedem Foto stehen in `app/src/main/assets/lizenzen.html`.
- **App-Symbol** (`app/src/main/assets/symbol.png` und die Launcher-Symbole in `app/src/main/res/mipmap-*`): mit
  ChatGPT erstellt; soweit daran Rechte bestehen, gilt CC BY 4.0.
- **Gradle Wrapper** (`app/gradlew`, `app/gradlew.bat`, `app/gradle/wrapper/`): Apache 2.0 (Gradle), Hinweis im
  Kopf der Skripte; der Lizenztext steht in `app/src/main/assets/lizenzen.html`.
- **`firmware/pico_sdk_import.cmake`** stammt aus dem Raspberry Pi Pico SDK: BSD-3-Clause, Text im Kopf der Datei.
- **Fremde Teile in der fertigen App und Firmware:** in der App die Kotlin-Standardbibliothek und JetBrains Java
  Annotations (Apache 2.0); in der Firmware Teile des Raspberry Pi Pico SDK (BSD-3-Clause, darin TinyUSB und printf
  von Marco Paland unter MIT), vier kleine Funktionen der C-Bibliothek newlib (memcpy und strlen von ARM Ltd unter
  einer BSD-Lizenz, memmove und memset ohne eigenen Hinweis) und Laufzeitteile von GCC (GCC Runtime Library
  Exception). Hinweise und Lizenztexte stehen in `app/src/main/assets/lizenzen.html`, die App zeigt sie unter
  „Lizenzen und Nachweise“. Wer App oder Firmware als fertige Datei weitergibt, gibt diese Hinweise mit.
- **Anleitung als PDF** (im Release): Sie enthält eingebettete Teile der Windows-Schriften Segoe UI und Bahnschrift
  (© Microsoft); die CC-BY-Lizenz gilt für diese Schriftteile nicht.

</details>
