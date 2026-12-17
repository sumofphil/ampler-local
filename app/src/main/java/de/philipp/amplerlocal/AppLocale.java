package de.philipp.amplerlocal;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

final class AppLocale {
    static final String PREFS="language";
    static final String LANGUAGE="language";
    static final String SYSTEM="system";
    static final String GERMAN="de";
    static final String ENGLISH="en";

    private AppLocale() {}

    static String language(Context context) {
        SharedPreferences prefs=context.getSharedPreferences(PREFS,Context.MODE_PRIVATE);
        String value=prefs.getString(LANGUAGE,SYSTEM);
        if(SYSTEM.equals(value)) {
            String locale=Locale.getDefault().getLanguage();
            return locale.startsWith("de")?GERMAN:ENGLISH;
        }
        return GERMAN.equals(value)||ENGLISH.equals(value)?value:ENGLISH;
    }

    static Context apply(Context context) {
        return apply(context,language(context));
    }

    static Context apply(Context context,String language) {
        Locale locale=new Locale(language);
        Locale.setDefault(locale);
        Configuration config=new Configuration(context.getResources().getConfiguration());
        config.setLocale(locale);
        return context.createConfigurationContext(config);
    }

    static void setLanguage(Context context,String language) {
        context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putString(LANGUAGE,language).apply();
        apply(context,language);
    }

    static Locale numberLocale(Context context) {
        return GERMAN.equals(language(context))?Locale.GERMANY:Locale.US;
    }

    static String tr(Context context,String text) {
        if(ENGLISH.equals(language(context))) {
            for(Map.Entry<String,String> entry:translations().entrySet()) {
                if(text.equals(entry.getKey())) return entry.getValue();
            }
        }
        return text;
    }

    private static Map<String,String> translations() {
        Map<String,String> m=new HashMap<>();
        m.put("Rad","Bike");
        m.put("Profile","Profiles");
        m.put("Fahrten","Rides");
        m.put("Werkstatt","Workshop");
        m.put("Nicht verbunden","Not connected");
        m.put("Schalte dein Fahrrad ein und starte die Suche.","Turn on your bicycle and start the search.");
        m.put("AKKUSTAND","BATTERY");
        m.put("Persönliche Reichweite · noch keine Fahrtdaten","Personal range · no ride data yet");
        m.put("Fahrraddaten","Bike data");
        m.put("Aktualisieren","Refresh");
        m.put("Noch keine Messwerte","No measurements yet");
        m.put("Geschwindigkeit","Speed");
        m.put("Gesamtstrecke","Total distance");
        m.put("Spannung","Voltage");
        m.put("Temperatur","Temperature");
        m.put("Strom","Current");
        m.put("Leistung","Power");
        m.put("Steuerung","Controls");
        m.put("Verbinde dein Fahrrad, um Licht und Stufe zu steuern.","Connect your bicycle to control the light and assist level.");
        m.put("Licht","Light");
        m.put("An","On");
        m.put("Aus","Off");
        m.put("Unterstützung","Assist");
        m.put("Stufe 0","Level 0");
        m.put("Stufe 1","Level 1");
        m.put("Stufe 2","Level 2");
        m.put("Fahrrad suchen","Search for bicycle");
        m.put("Suche beenden","Stop search");
        m.put("Gespeichertes Fahrrad verbinden","Connect saved bicycle");
        m.put("Verbindung trennen","Disconnect");
        m.put("QR-Freigabe importieren","Import QR grant");
        m.put("Freigabe entfernen","Remove grant");
        m.put("Auch andere BLE-Geräte anzeigen","Also show other BLE devices");
        m.put("Meine Räder","My bicycles");
        m.put("Sicherung","Backup");
        m.put("Wiederherstellen","Restore");
        m.put("Demo ansehen","View demo");
        m.put("Rad vergessen","Forget bicycle");
        m.put("Schnelleinrichtung","Quick setup");
        m.put("Bluetooth-Einrichtung prüfen","Check Bluetooth setup");
        m.put("Diagnose & Protokoll","Diagnostics & log");
        m.put("Exportieren","Export");
        m.put("Vorschau kopieren","Copy preview");
        m.put("Fahrtenbuch","Ride log");
        m.put("Route mit Handy-GPS aufzeichnen","Record route with phone GPS");
        m.put("Fahrt starten","Start ride");
        m.put("Fahrt beenden","End ride");
        m.put("Gespeicherte Fahrten","Saved rides");
        m.put("Weitere Fahrten","More rides");
        m.put("Vergleichen","Compare");
        m.put("GPX exportieren","Export GPX");
        m.put("CSV exportieren","Export CSV");
        m.put("PDF-Bericht","PDF report");
        m.put("Fahrtdiagnose exportieren","Export ride diagnostics");
        m.put("Fahrtdetails","Ride details");
        m.put("Fahrtenvergleich","Ride comparison");
        m.put("Schließen","Close");
        m.put("Fahrprofile","Ride profiles");
        m.put("Vom Rad lesen","Read from bicycle");
        m.put("Vorlagen öffnen","Open presets");
        m.put("Beide Stufen aufs Rad übertragen","Transfer both levels to bicycle");
        m.put("Als Vorlage speichern","Save as preset");
        m.put("Normal · Stufe 1","Normal · Level 1");
        m.put("Boost · Stufe 2","Boost · Level 2");
        m.put("Fahrwerkstatt","Workshop");
        m.put("Controller-Diagnose","Controller diagnostics");
        m.put("Befund lesen","Read fault report");
        m.put("Fehler zurücksetzen","Clear faults");
        m.put("Wartungsbuch","Maintenance log");
        m.put("Arbeit eintragen","Add maintenance");
        m.put("Wartungsmitteilungen erlauben","Allow maintenance notifications");
        m.put("Protokollfeld 1567","Log field 1567");
        m.put("Rohwert lesen","Read raw value");
        m.put("Drehmomentsensor kalibrieren","Calibrate torque sensor");
        m.put("Software-Neustart","Software restart");
        m.put("LED ist grün – abschließen","LED is green – finish");
        m.put("Deaktivieren","Disable");
        m.put("Deutsch","German");
        m.put("English","English");
        m.put("Sprache","Language");
        m.put("Automatisch","Automatic");
        m.put("Noch keine Fahrradzuordnung","No bicycle saved yet");
        m.put("Gerade aktualisiert","Updated just now");
        m.put("Letzter Messwert vor ","Last measurement ");
        m.put("Reichweite · benötigt eine aufgezeichnete Vergleichsfahrt","Range · requires a comparison ride");
        m.put("Geschätzte Reichweite","Estimated range");
        m.put("Für die Wartung zuerst das Fahrrad verbinden.","Connect your bicycle before maintenance.");
        m.put("Controller-Version wird geprüft …","Checking controller version …");
        m.put("Bluetooth-Vorgang läuft …","Bluetooth operation running …");
        m.put("Demo: Die Steuerung ist deaktiviert.","Demo: controls are disabled.");
        m.put("Vorschau ohne Fahrrad. Die angezeigten Werte sind erfunden.","Preview without bicycle. The values are simulated.");
        m.put("DEMO · Beispieldaten","DEMO · Sample data");
        m.put("Keine Geräte angezeigt. Optional auch andere BLE-Geräte einblenden.","No devices found. Optionally show other BLE devices.");
        m.put("Wähle dein Fahrrad:","Choose your bicycle:");
        m.put("Suche läuft","Search running");
        m.put("Aufzeichnung startet …","Starting recording …");
        m.put("Zum Aufzeichnen zuerst das Fahrrad verbinden.","Connect the bicycle before starting a ride.");
        m.put("Fahrt bereit · Auto-Pause unter 1 km/h","Ride ready · auto-pause below 1 km/h");
        m.put("Hier erscheinen deine beendeten Fahrten.","Completed rides appear here.");
        m.put("Für den Vergleich eine zweite Fahrt aufzeichnen.","Record a second ride for comparison.");
        m.put("Zweite Fahrt wählen","Choose second ride");
        m.put("Verlauf ab Fahrtbeginn","Progress from ride start");
        m.put("Normal und Boost nach Tempo","Normal and Boost by speed");
        m.put("Fahrt ohne Route aufzeichnen?","Record ride without route?");
        m.put("Lokale Vorlage","Local preset");
        m.put("Entwurf geändert","Draft changed");
        m.put("Eingelesener Stand","Read state");
        m.put("Lokale Vorlage","Local preset");
        m.put("Vorlage gespeichert","Preset saved");
        m.put("Vorlage in den Editor laden","Load preset into editor");
        m.put("Vorlage ersetzen?","Replace preset?");
        m.put("Zuerst ein Fahrrad verbinden.","Connect a bicycle first.");
        m.put("Noch keine Einträge.","No entries yet.");
        m.put("Keine Wartung fällig.","No maintenance due.");
        m.put("Wartung fällig","Maintenance due");
        m.put("Als erledigt eintragen","Mark as completed");
        m.put("Wartung als erledigt eintragen?","Mark maintenance as completed?");
        m.put("Arbeit eintragen","Add maintenance");
        m.put("Kilometerstand","Odometer");
        m.put("Erinnerung nach km (optional)","Reminder after km (optional)");
        m.put("Notiz (optional)","Note (optional)");
        m.put("Speichern","Save");
        m.put("Abbrechen","Cancel");
        m.put("Übertragen","Transfer");
        m.put("Erledigt","Completed");
        m.put("Ja","Yes");
        m.put("OK","OK");
        m.put("aus","off");
        m.put("an","on");
        m.put("unbekannt","unknown");
        m.put("Motor aus","Motor off");
        m.put("Kalibrierung","Calibration");
        m.put("Diagnose zurücksetzen","Reset diagnostics");
        m.put("Neustart","Restart");
        m.put("G1 · Die Werkstattfunktionen sind für dieses Profil nicht verfügbar.","G1 · Workshop functions are unavailable for this profile.");
        m.put("Drehmomentsensor kalibrieren","Calibrate torque sensor");
        m.put("Software-Neustart auslösen?","Restart software?");
        m.put("Kalibrierung starten","Start calibration");
        m.put("Neustart auslösen","Restart software");
        m.put("Gespeichertes Rad entfernen?","Forget saved bicycle?");
        m.put("Meine Räder","My bicycles");
        m.put("Wiederherstellung abgeschlossen","Restore completed");
        m.put("Freigabe auf diesem Handy entfernen","Remove grant from this device");
        m.put("Standortdienste einschalten","Enable location services");
        m.put("Bluetooth-Zugriff fehlt","Bluetooth access missing");
        m.put("Sicherung wiederherstellen?","Restore backup?");
        m.put("Fahrprofile übertragen?","Transfer ride profiles?");
        m.put("Vorlage speichern","Save preset");
        m.put("Vorlage ersetzen?","Replace preset?");
        m.put("Vorlage in den Editor laden","Load preset into editor");
        m.put("Fehlermeldungen zurücksetzen?","Clear faults?");
        m.put("Wartung als erledigt eintragen?","Mark maintenance as completed?");
        m.put("Fahrt ohne Route aufzeichnen?","Record ride without route?");
        m.put("Zweite Fahrt wählen","Choose second ride");
        return m;
    }
}
