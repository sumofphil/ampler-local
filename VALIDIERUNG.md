# Prüfstand für Ampler Local 0.2.1

## Bezug zum Stellar 2020

Das bereitgestellte Verbindungsprotokoll von 0.1.1 zeigt eine erfolgreiche Anmeldung, den Abruf aller bisherigen Fahrmesswerte und den Controller 190220 mit Modultyp 127. Feld 1559 wird dort als lesbar, schreibbar und benachrichtigungsfähig gemeldet. 1567 bietet Lesen und Benachrichtigungen. Das Protokoll enthält keine Profilwerte und keinen ausgelesenen Fehlerbefund.

Der Export der Testfahrt vom 27.11.2026 mit 0.2.0 umfasst 167 Sekunden und 600 Ereignisse. Alle 300 Leserückmeldungen tragen Status 0. Der Ringpuffer zeigt nur einen Ausschnitt der Fahrt. Die Messwerte, die zu den Rückmeldungen gehören, wurden damals nicht mit exportiert.

Die Codierung der sechs Profilwerte stammt aus DefaultConfigProvider und dem modultypabhängigen AmplerSettingsDisplayValueHandler der bereitgestellten Original-APK. Für 127 gelten die Bereiche 10–25 km/h, 100–250 W und 50–150 %. Der Code der Original-App schaltet Stufe 0 ab Controller 170106, Kalibrierung ab 180302, Diagnose ab 180412 und Neustart ab 160927 frei.

Im Register DDDD sind acht Datenbytes relevant. Die Diagnoseanzeige der Original-App nummeriert ab dem höchstwertigen Bit des ersten Bytes. Bekannt sind 0 bis 15 und 28 bis 31. Die Rücksetzfunktion verwendet den in der Original-App vorgesehenen Befehl 7. Der Test deckt die gemeinsame Meldung für Hallsensor und Motorkabel, hohe und unbekannte Bits ab.

## Softwareprüfungen

Die beiden JVM-Testsuiten der Version 0.2.1 bestehen 153 Einzelprüfungen. Auf Android 15 bestanden zusätzlich 42 Prüfungen mit simulierten Fahrradwerten und der gesonderte Test für das Update. Der Android-Instrumentierungstest ist mit demselben Entwicklungsschlüssel wie die persönliche App signiert. Im erfolgreichen Durchlauf blieb der Android-Absturzpuffer leer.

- Die JVM-Tests prüfen bisherige Anmeldung, Datenformate, Warteschlange, Wiederholungen, Zeitüberschreitungen, Wartungsaktionen und Sitzungsgrenzen. Zusätzlich prüfen sie alle ganzzahligen Profilwerte für beide Modulbereiche, das Erhalten anderer Bytes, geänderte Ausgangswerte, Sicherungsfehler, abweichende Bestätigungen, Diagnose-Rücklesen, Auto-Pause, Kilometerzählerwechsel, Lücken, geschätzte Wattstunden, Reichweite und die Struktur exportierter GPX-Daten.
- Die neuen JVM-Fälle prüfen zusammengehörende Messgruppen, Zeitfenster, Lastwechsel, Geschwindigkeitszunahme, erneute stärkere Spannungssenkung und das Verwerfen früherer Referenzen nach einer Unterbrechung. Ein ausbleibender RSSI-Callback gibt die Warteschlange für reguläre Messwerte frei. Eine verspätete Antwort kann diese Messwerte nicht bestätigen.
- Ein separater Android-Instrumentierungstest führt den Dienst und die echte SQLite-Speicherung mit simulierten Fahrradwerten aus. Er prüft unter anderem Stopp über die Android-Benachrichtigung, Aufzeichnung mit gesperrtem Display, GPS-Punkte, Persistenz nach Unterbrechung, unterschiedliche Räder, Werkstattbefunde und kilometerabhängige Wartungserinnerungen. Der GPX-Schreibpfad wurde mit einem lokalen Android-Testanbieter geprüft und die ausgegebene Route wieder eingelesen.
- Die SQL-Migrationsschritte wurden für die Ausgangsschemata 1 und 2 mit vorhandener Fahrt und Stichprobe geprüft. Entfernung, Spannung, Strom und Geschwindigkeitswert blieben erhalten.
- Im Android-15-Emulator wurde zuerst die signierte 0.2.0 installiert und eine Fahrt mit 1.250 Metern, einer Stichprobe mit 38,2 V und 2,5 A sowie einer Fahrradzuordnung angelegt. Die APK 0.2.1 wurde direkt darüber installiert. Alle Werte und die Zuordnung ließen sich danach wieder lesen.
- Der Fahrtdiagnosetest hat 700 einzelne Temperaturmeldungen, beide Fahrprofile, die Unterstützungsstufe, einen Nullbefund und ein gesetztes Controllerbit erfasst. Ein simulierter Lastwechsel von 40,0 auf 38,4 V ergab im Export 1,6 V Spannungsabfall. Die gewählte Exportgrenze trennte frühere und spätere Ereignisse korrekt.
- Nach einem Neustart des App-Prozesses wurde die gespeicherte Fahrt über das Fahrtenbuch geöffnet und die TXT-Datei im Android-Dateidialog unter Downloads gespeichert. Die erneut gelesene Datei enthielt alle 700 Temperaturmeldungen und das Ende der Fahrt.
- APK-Signaturverfahren v2 und v3, Ausrichtung, Paketname, Versionscode 5, minSdk 26, targetSdk 35 und Manifestberechtigungen wurden am gebauten Paket geprüft. Die App läuft offline.

Die Messdaten im Android-Test sind simuliert. Das Ansprechverhalten der RSSI-Abfrage am Handy, die regelmäßigen Controller-Befunde und die beobachteten Spannungsänderungen am Stellar lassen sich mit der nächsten realen Fahrt überprüfen.

## Integrität

Das Signierzertifikat entspricht 0.2.0. Sein SHA-256-Fingerabdruck lautet `d9b9b8139c002fed4dd6f53814ed082b702bf5d741d0ffe8bf2685ee1310c305`. Die SHA-256-Prüfsumme der ausgelieferten APK liegt unter `release/SHA256SUMS.txt`. Das Inhaltsverzeichnis der Quelltexte mit Prüfsummen befindet sich unter `release/source-manifest.json`.
