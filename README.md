# Intrepid Multitool

Android-App für Technikinteressierte im LCARS-Design (Star Trek: TNG/Voyager).

| Speedtest | WiFi Scanner | Atomuhr | Zeitwaage | Gitarre | Intervall | QR-Code | Tricorder |
|---|---|---|---|---|---|---|---|
| ![](app/src/test/snapshots/images/me.winterkind.multitool_ScreenshotTest_speedtest.png) | ![](app/src/test/snapshots/images/me.winterkind.multitool_ScreenshotTest_wifi.png) | ![](app/src/test/snapshots/images/me.winterkind.multitool_ScreenshotTest_clock.png) | ![](app/src/test/snapshots/images/me.winterkind.multitool_ScreenshotTest_timegrapher.png) | ![](app/src/test/snapshots/images/me.winterkind.multitool_ScreenshotTest_tunerTooLow.png) | ![](app/src/test/snapshots/images/me.winterkind.multitool_ScreenshotTest_timerRunning.png) | ![](app/src/test/snapshots/images/me.winterkind.multitool_ScreenshotTest_qrGenerator.png) | ![](app/src/test/snapshots/images/me.winterkind.multitool_ScreenshotTest_tricorderBio.png) |

## Funktionen

1. **Speedtest:** Ping, Jitter, Download und Upload gegen den eigenen Server
   `home.winterkind.me` (Oracle Cloud, Niederlande, Caddy). Die Server-Einrichtung steht in
   [server/README.md](server/README.md).
2. **WiFi Scanner:** zeigt alle WLANs in Reichweite mit Kanal, Frequenz, Kanalbreite,
   Verschlüsselung, Wi-Fi-Standard und Signalstärke. Umschaltbar zwischen *Alle*, *2,4 GHz*,
   *5 GHz* und *6 GHz*, mit Kanalbelegungs-Diagramm pro Band. Ein Tipp auf ein Netz öffnet die
   Detailanalyse: Signal, Frequenzbereich, Standard und Antennen-Streams, Kanalbelegung und
   Auslastung, Sicherheit (WPA2/WPA3, Management-Frame-Schutz, WPS), Roaming (802.11k/r/v),
   Hersteller (IEEE-OUI-Datenbank), Gerätemodell aus WPS, vermuteter Chipsatz und eine
   Schätzung der erreichbaren Bandbreite.
3. **Atomuhr:** gleicht die Uhr in der Kopfzeile per SNTP mit den Stratum-1-Zeitservern der
   Physikalisch-Technischen Bundesanstalt (`ptbtime1–3.ptb.de`) ab. Angezeigt werden Offset,
   Laufzeit und Genauigkeit.
4. **Zeitwaage:** misst über das Mikrofon die Gangabweichung mechanischer Uhren. Erkennt die
   Schlagzahl (18.000–36.000 A/h) automatisch und zeigt Gang (s/Tag, COSC-Bereich markiert),
   Taktabweichung je Schlag und Abfallfehler (ms) als Zahl, Skala und klassische
   Zeitwaagen-Spur. Die Auswertung ist mit synthetischen Uhrensignalen getestet.
5. **Gitarre:** Stimmgerät für Akustikgitarren in Standardstimmung (E2 A2 D3 G3 B3 E4,
   A4 = 440 Hz). Bandpass 70–1000 Hz (8. Ordnung gegen Netzbrummen) und adaptives Noise-Gate
   gegen Hintergrundgeräusche, empfindlich bis ca. −66 dBFS, leise und ausklingende Saiten bleiben
   sichtbar;
   Tonhöhe per YIN-Algorithmus, Saite wird automatisch erkannt. Zeigt Abweichung in Cent,
   „zu tief / gestimmt / zu hoch“ und welche Saiten bereits gestimmt sind.
6. **Intervall:** Intervall-Timer für Sport und Dehnübungen. Presets mit Name, Aufwärmzeit,
   Durchläufen, Rundendauer und Pause anlegen, ändern und löschen (lokal gespeichert, drei
   Vorlagen: Tabata, Dehnen, HIIT 40/20). Großer Countdown mit Phasenfarbe, Ablauf- und
   Rundenanzeige, Pause/Überspringen/Stopp. Eigene, im Code erzeugte Signaltöne im Stil einer
   Bordkonsole: Los, Pause, Countdown in den letzten 3 Sekunden, Abschluss.
7. **QR-Code:** QR-Code-Generator mit allen Gestaltungsoptionen der Web-App
   [haigerman/qr-generator](https://github.com/haigerman/qr-generator): sechs Muster, fünf
   Eckrahmen und vier Eckmitten, Farbvorlagen, Farbverlauf (linear/kreisförmig), eigene
   Eckfarbe, transparenter Hintergrund, Logo (Größe, Abstand, Punkte ausblenden), runde Form,
   Fehlerkorrektur, Rand und abgerundeter Hintergrund. Links, E-Mail-Adressen und
   Telefonnummern werden erkannt; jeder Code wird nach jeder Änderung auf Lesbarkeit geprüft.
   Export als PNG, JPG oder SVG (512–4096 px): Teilen an andere Apps (WhatsApp, Signal,
   E-Mail, OpenCloud …), Speichern in Bilder/Intrepid bzw. Download/Intrepid oder
   „Speichern unter …“.
8. **Tricorder:** Tricorder-Attrappe mit den Modi GEO, MET und BIO: rotierender Sensor-Sweep
   mit Kontakten, Oszilloskop (im BIO-Modus EKG), Frequenzspektrum, LCARS-Zahlenkolonnen und
   wechselnde Statusmeldungen. Magnetfeld, Luftdruck, Licht und Bewegung kommen aus den
   Sensoren des Handys, alle anderen Werte sind erfunden. Solange der Tricorder geöffnet ist,
   läuft der Scanner-Sound in Endlosschleife.

## Build

- Android Studio oder `./gradlew assembleDebug` (JDK 17+, Android SDK 35)
- minSdk 26 (Android 8.0), targetSdk 35
- Screenshots neu erzeugen: `./gradlew recordPaparazziDebug`

### GitHub Actions

- **Build APK** (`build.yml`): jeder Push baut eine signierte APK und hängt sie als Artefakt an
  den Workflow-Lauf.
- **Release** (`release.yml`): eine Änderung der Datei `VERSION` auf `main` (oder ein manueller
  Start unter Actions → Release) baut die APK und veröffentlicht sie als GitHub Release
  `vX.Y.Z`. Dort findet Obtainium die Updates.

Benötigte Repository-Secrets, gleich wie in den anderen Projekten:
`SIGNING_KEYSTORE_BASE64`, `SIGNING_KEYSTORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`.

Die App hält den Bildschirm an, solange sie im Vordergrund ist.

## Lizenzen

**Tricorder-Sound:** „tricorder.mp3“ von **chrishailey** –
<https://freesound.org/s/632136/> – Lizenz:
[Creative Commons Attribution 4.0](https://creativecommons.org/licenses/by/4.0/).
Änderung: für die lückenlose Endlosschleife von MP3 in OGG Vorbis umgewandelt
(`app/src/main/res/raw/tricorder.ogg`), der Klang selbst ist unverändert. Die Namensnennung
steht auch in der App unten im Tricorder-Bereich.

QR-Code-Zeichnung portiert aus [qr-code-styling](https://github.com/kozakdenys/qr-code-styling)
1.9.2 von Denys Kozak (MIT, `LICENSE-qr-code-styling.txt`); QR-Kodierung und Lesbarkeitstest mit
[ZXing](https://github.com/zxing/zxing) (Apache-2.0).

Hersteller-Datenbank: IEEE OUI-Register über das npm-Paket *oui-data* (BSD-2-Clause,
`app/src/main/assets/oui-LICENSE.txt`).

Schrift *Antonio* (Vernon Adams) unter der SIL Open Font License 1.1.
Star Trek und LCARS sind Marken von CBS Studios / Paramount. Dies ist ein privates Fanprojekt
ohne Verbindung zu den Rechteinhabern.
