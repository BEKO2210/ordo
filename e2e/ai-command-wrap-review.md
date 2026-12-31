# Zeilenumbruch im KI-Blatt auf dem Galaxy A15

Manueller Regressionstest, Geräteprüfung ausstehend. Im Fehlerbild stand am Ende der ersten Zeile
„Lissabon n“ und am Anfang der zweiten „Reisefotos“. Der gespeicherte Text war vollständig.
Deshalb den sichtbaren Text prüfen, auch wenn der UI-Automator den ganzen Satz meldet.

1. Auf einem Testgerät mit eingerichtetem Assistenten und eingeschalteten Animationen die Ordner
   „Lissabon“ und „Reisefotos“ mit einem Testfoto im Quellordner vorbereiten.
2. Das KI-Blatt öffnen und „Verschiebe alle Fotos aus Lissabon nach Reisefotos“ eingeben.
   Mit dem Pfeil die Vorschau öffnen. Den Verschiebevorgang nicht bestätigen.
3. Das Gerät drehen und wieder ins Hochformat zurückkehren. Beim Wiederöffnen der Vorschau mit
   vorausgefülltem Feld und nach der Animation muss „nach“ vollständig lesbar sein. Kein Buchstabe
   darf unter dem Pfeil verschwinden. Die genaue Umbruchstelle hängt von der Schrift ab.
4. Über „Ändern“ zurückkehren, den Satz erneut einsetzen und mit der Tastatur zur Vorschau wechseln.
   Dieselben Sichtprüfungen im klassischen und im neuen Design mit normaler und größerer Schrift
   wiederholen. Danach abbrechen, Testdaten entfernen und die Einstellungen zurücksetzen.
