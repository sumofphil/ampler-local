# Ampler Local 0.2.7

## Sprachen

Die Oberfläche folgt standardmäßig der Android-Systemsprache. Deutsch und Englisch werden unterstützt; am Seitenende unter **Sprache** lässt sich die App dauerhaft auf eine Sprache festlegen.

Beim Stellar 2021 liest die App über das G1-Profil Akkustand, Kilometerstand, Licht, Unterstützungsstufe und Firmware. Unter **Rad → QR-Freigabe importieren** lässt sich ein Screenshot aus **Share Bike** auswählen. Die App prüft Fahrradkennung, Generation, Format und Ablauf und speichert den Zugangsschlüssel mit dem Android Keystore verschlüsselt. Anschließend **Fahrrad suchen** antippen und das eingeschaltete Rad auswählen. Erst nach passender ausgesendeter Kennung und bestätigter Anmeldung sind Licht und Stufe bedienbar. Jeder Schaltbefehl wird anhand des zurückgelesenen Zustands geprüft. Über **Freigabe entfernen** lässt sich der lokale Eintrag löschen. Die Bildauswahl benötigt weder Kamera- noch allgemeinen Fotozugriff.

Lokale Android-App für ältere Ampler-Räder mit Comodule-Bluetooth. Diese Version erweitert die persönliche Offline-App für den Stellar 2020 mit Controller 190220 und Modultyp 127. Die App braucht im Betrieb weder ein Konto noch eine Internetverbindung.

## Installieren

Die APK auf dem Android-Handy öffnen und **Aktualisieren** wählen. Android 8 oder neuer wird benötigt. Paketname und Signierzertifikat entsprechen Version 0.2.0. Die vorhandene Fahrradzuordnung und das Fahrtenbuch werden übernommen. Das Original von Ampler hat einen eigenen Paketnamen.

Unter **Rad** das Fahrrad einschalten und über die gespeicherte Schaltfläche oder die Suche verbinden. Für die Suche benötigt die App auf Android 12 und neuer die Berechtigung „Geräte in der Nähe“. Unter Android 8–11 sind Standortberechtigung und eingeschaltete Standortdienste für die Bluetooth-Suche erforderlich.

## Die vier Ansichten

| Ansicht | Funktionen |
|---|---|
| Rad | Akkustand, geschätzte persönliche Reichweite, Geschwindigkeit, Kilometerstand, Spannung, Temperatur, Strom, Leistung, Licht und Unterstützungsstufen. Unter **Diagnose & Protokoll** lässt sich die gesamte letzte Verbindung als TXT exportieren. Die letzten 40 Meldungen sind als Vorschau kopierbar. |
| Profile | Normal und Boost auslesen, anpassen, als benannte Vorlagen speichern und auf das Fahrrad übertragen. |
| Fahrten | Aufzeichnung mit Auto-Pause und optionaler GPS-Route. Gespeicherte Fahrten enthalten Zeit, Entfernung, Verbrauch, Diagramme und die Fahrtdiagnose als TXT. Zwei Fahrten lassen sich vergleichen. Für Fahrten mit gültigen GPS-Punkten steht ein GPX-Export bereit. |
| Werkstatt | Fehlerbits lesen und quittieren, Arbeiten und km-Intervalle eintragen, das unbekannte Feld 1567 lesen, Drehmomentsensor kalibrieren und Software-Neustart anfordern. |

### Fahrprofile

Nach Anmeldung und erfolgreicher Controllerabfrage liest die App beide Stufen aus. Für Modul 127 stehen je Stufe 10–25 km/h, 100–250 W und 50–150 % zur Verfügung. Normal und Boost liegen gemeinsam in den ersten sechs Bytes von Feld 1559. Der Editor berücksichtigt die in der Original-App für den Modultyp hinterlegte Skalierung.

„Vorlagen öffnen“ lädt den Entwurf in den Editor. Erst „Beide Stufen aufs Rad übertragen“ ändert Einstellungen am Fahrrad. Die App liest den aktuellen Stand erneut und bricht bei einer zwischenzeitlichen Änderung ab. Sie speichert vor dem Schreiben die Vorlage **Vor letzter Änderung**, übernimmt unveränderte Bytes einschließlich zusätzlicher Rahmenbytes aus der Live-Antwort und liest das Ergebnis vom Rad zurück. Der bestätigte oder abweichende Iststand erscheint im Editor. Die automatische Sicherung lässt sich wie jede Vorlage laden und zurückspielen. Eigene Vorlagen bleiben je Rad und Modultyp gespeichert.

Stufe 0 schaltet ab Controller 170106 die Unterstützung aus. Das Licht ist separat bedienbar. Die App prüft den vom Fahrrad zurückgelesenen Schaltzustand.

### Fahrten und Diagramme

Im verbundenen Zustand unter **Fahrten** die Aufzeichnung starten. Ohne gewählte Route stammen die Fahrdaten vom Fahrrad. Für eine Route zusätzlich die GPS-Option aktivieren und präzisen Standort erlauben. Die App nutzt dafür den GPS-Empfänger des Handys. Die laufende Aufzeichnung funktioniert mit gesperrtem Display und kann über die App oder die Android-Benachrichtigung beendet werden. Ohne gestartete Fahrt endet die Verbindung beim Verlassen der App.

Die App tastet die zuletzt empfangenen, zeitlich gültigen Messwerte während einer Fahrt alle zwei Sekunden ab. Unter 1 km/h pausiert die Fahrzeit. Die Strecke stammt bevorzugt aus Differenzen des Kilometerzählers. Bei fehlenden oder unplausiblen Zählerdifferenzen nutzt die App die Geschwindigkeit. Die Energie wird aus Spannung mal Strom über die Messzeit integriert, auch im Stand, falls Verbrauch messbar ist. Für Wh/km zählt die Strecke mit gültiger elektrischer Messung. Fahrtdetails und Diagnoseexport zeigen Gesamtdauer, Zeit ohne Raddaten und den zeitlichen Anteil der Energiemessung an der gesamten Aufzeichnung. Alte Fahrten ohne Lückenmarkierungen weisen verfügbare Schätzwerte als solche aus. Beim Wiederverbinden zeigt die App die Anzahl der Versuche und die Zeit seit dem letzten Messwert. Nach Prozessende bleibt die Fahrt bis zum letzten gespeicherten Messpunkt erhalten.

Für die persönliche Reichweitenschätzung zählt die tatsächlich gefahrene Strecke je verbrauchtem Prozentpunkt. Die erste geeignete Vergleichsfahrt muss mindestens 1 km und 3 Prozentpunkte umfassen. Die App verwendet beendete Fahrten dieses Rads mit durchgehender Messung und ohne größeren Anstieg des gemeldeten Akkustands. Meldet das Rad nach einer Verbindungspause einen höheren Wert, erscheint ein entsprechender Hinweis in den Fahrtdetails und im Diagnoseexport. Die Schätzung ändert sich mit dem aktuellen Akkustand.

Eine gespeicherte Fahrt antippen. Die Diagramme zeigen Geschwindigkeit, Leistung und Spannung über der Strecke ab Fahrtbeginn. „Vergleichen“ legt eine zweite Fahrt darüber. Der Modusvergleich mittelt Leistung und Spannung je Geschwindigkeitsbereich getrennt für Normal und Boost. Die App zeichnet GPS-Punkte bei Bewegung mit brauchbarer Positionsgenauigkeit auf und trennt GPX-Abschnitte an Pausen und Empfangslücken.

### Wartungsbuch und Diagnose

Für eine Testfahrt unter **Fahrten → Fahrt starten** die Aufzeichnung einschalten. Sie läuft bei gesperrtem Display weiter. Nach **Fahrt beenden** die gespeicherte Fahrt öffnen und **Fahrtdiagnose exportieren** wählen. Die Datei enthält den Zeitraum der Fahrt einschließlich Auto-Pausen, Verbindungsabbrüchen und Wiederverbindungen. GPS ist dafür optional. Auch ohne gestartete Fahrt zeichnet **Rad → Diagnose & Protokoll** die aktuelle Bluetooth-Verbindung auf, solange sie besteht.

Jeder empfangene Fahrmesswert erhält Zeitstempel, Wert und Einheit. Die tabulatorgetrennten Zeilen enthalten zusätzlich die verstrichenen Millisekunden. Die App protokolliert beide bestätigten Fahrprofile und die gemeldete Unterstützungsstufe. Sie fragt die Bluetooth-Signalstärke bei freier Verbindung etwa alle 15 Sekunden und die Controller-Fehlerbits bei unterstützter Firmware etwa einmal pro Minute ab. Auch ein bestätigter Nullbefund wird erfasst. Fehlt die RSSI-Rückmeldung, laufen die normalen Abfragen weiter. Der Export fasst die Messbereiche und gesetzten Fehlerbits zusammen. Bei Fahrten aus älteren App-Versionen exportiert er die damals gespeicherten Stichproben.

Die Angabe **Spannungsabfall bei Beschleunigung** vergleicht zwei beobachtete Zustände. Der Strom steigt von höchstens 1 A auf mindestens 3 A und das Tempo um mindestens 2 km/h. Beide Zustände müssen innerhalb von 15 Sekunden beobachtet werden. Je Zustand dürfen die Zeitstempel für Spannung, Strom und Tempo höchstens zwei Sekunden auseinanderliegen. Das Protokoll nennt beide Spannungen, Ströme und Geschwindigkeiten. Die etwa fünfsekündige Bluetooth-Abfrage kann kurzzeitige Spitzen übersehen.

Das Register DDDD liefert die Fehlerbits. Die Original-App kennt 20 Bedeutungen und verwendet die Diagnose ab Controller 180412. Die Anzeige zählt bekannte Fehlerbits und unbekannte Bits getrennt. Unbekannte Bitpositionen und die Rohmaske bleiben einsehbar. Das Zurücksetzen ist nur bei einem bekannten gesetzten Fehlerbit verfügbar. Neu beobachtete Befunde und durch die grüne LED bestätigte Kalibrierungen werden mit Zeit und verfügbarem Kilometerstand ins Wartungsbuch übernommen. Vor einem manuellen Zurücksetzen prüft und sichert die App den aktuellen Befund. Anschließend liest sie das Register erneut. Die Oberfläche zeigt auch weiterhin gesetzte Fehler an.

Unter **Arbeit eintragen** Bezeichnung und optional Notiz, Kilometerstand und Wiederholungsintervall erfassen. Beim Erreichen der Kilometergrenze erscheint die Arbeit im Wartungsbuch als fällig. Bei erteilter Berechtigung wird außerdem lokal benachrichtigt, wenn die App den Kilometerstand erhält. „Als erledigt eintragen“ beginnt das nächste Intervall am zuletzt erfassten Stand.

Feld 1567 liefert in der Werkstattansicht auf ausdrücklichen Abruf die Länge und Hex-Bytes. Die Bedeutung der Daten ist unbekannt. Die App bietet für dieses Feld ausschließlich einen Lesezugriff.

Für die Drehmomentsensor-Kalibrierung das Rad ruhig abstellen, die Pedale entlasten und die linke Kurbel waagerecht nach vorn ausrichten. Nach dem Start die grüne LED abwarten und den Abschluss in der App bestätigen. Beim Software-Neustart werden laut Hersteller Einstellungen zurückgesetzt und das Rad schaltet sich aus. Anschließend am Rahmenknopf einschalten und neu verbinden. Beide Aktionen verlangen eine Bestätigung. [Ampler-Handbuch](https://assets.ampler.bike/fd/DE_CurtStoutStellar_2021_V3.0.pdf)

## Speicherung

Die App speichert Fahrradzuordnung, Vorlagen, Fahrten, optionale GPS-Punkte und Wartungseinträge privat auf dem Handy. Zu einer gestarteten Fahrt gehörende Diagnoseereignisse bleiben im Fahrtenbuch. Bei Beginn einer neuen Verbindung werden ältere Ereignisse außerhalb von Fahrten auf die letzten drei Sitzungen begrenzt. Die App schreibt eingehende Ereignisse gebündelt, spätestens nach etwa 750 ms bei laufendem Prozess. Bei einem erzwungenen Prozessende kann der jüngste Schreibblock fehlen. Die TXT-Diagnose enthält keine GPS-Koordinaten, Bluetooth-Adressen oder Anmeldedaten. Die installierte App enthält keine Internetberechtigung. TXT und GPX landen am gewählten Speicherort. „Rad vergessen“ löst die lokale Verbindungszuordnung. Bei erneuter Verbindung desselben Rads steht sein Archiv wieder zur Verfügung.

## Bauen und prüfen

Linux x86_64, Python 3 und Java ab 17 mit keytool werden benötigt. Der erste Build lädt die gepinnten Android-Buildwerkzeuge und ECJ, prüft ihre SHA-256-Summen und legt sie unter `.toolchain` ab.

```bash
python3 tools/build.py
python3 tools/build.py --offline
```

Der Build führt beide JVM-Testsuiten aus, kompiliert Java gegen API 35, erstellt die Ressourcen und DEX-Datei, richtet die APK aus und prüft ihre Signatur. Die Ergebnisse liegen unter `build/Ampler_Local_0.2.7.apk` und `build/SHA256SUMS.txt`.

Ein separater Android-Instrumentierungstest steht unter `tests/android/DeviceFlows.java`. Er ist für einen leeren Emulator vorgesehen und erstellt dort Beispieldaten. `python3 tools/build_device_tests.py` erzeugt nach dem App-Build eine eigene Test-APK in `build/device-tests/tests.apk`. Diese Installationsdatei gehört ausschließlich zum Test. Die ausgelieferte App enthält keinen Einspeisepfad für simulierte Fahrdaten des Tests.

Für selbst gebaute Updates auf die persönliche Entwicklungsfassung vor dem Build die bisherige private Datei `signing/local-development.p12` einsetzen. Sie liegt auch im persönlichen Quellpaket von 0.2.0. Bei einem ersten Build ohne diese Datei erzeugt das Skript einen eigenen Entwicklungsschlüssel. Der Quellcode einschließlich Grafiken ist eigenständig. Die Lizenz steht in `LICENSE`.

Der QR-Import verwendet ZXing Core 3.5.3 (Apache License 2.0). Die Lizenz liegt in den APK-Assets unter `ZXing-LICENSE.txt`.
