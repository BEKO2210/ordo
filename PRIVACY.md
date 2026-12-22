# Datenschutzerklärung – Ordo

Ordo zeigt keine Werbung, kein Tracking und keine Analyse und schickt deine Dateien nicht an den Entwickler. Sie
bleiben auf dem Gerät, außer du spielst eine auf dem Fernseher, schickst sie an einen Server, den du einrichtest,
oder lässt den eingebauten FTP-Server eingeschaltet. Die App verbindet sich nur, wenn du es selbst auslöst: mit
einem Server, den du einrichtest; über den FTP-Server, solange er an ist; mit einer Suche nach Computern im WLAN,
die jede Adresse im Heimnetz fragt; mit einem Fernseher, wenn du „Auf Fernseher abspielen“ öffnest (die Suche) und
einen auswählst (dann gehen Titel oder Video, Cover oder Untertitel und der Titel an dieses Gerät); einmal für das
Sprachmodell der KI-Befehle; einmal für das kleine Stimmmodell von „Dialog freistellen plus“, wenn du im Videoplayer
auf „Laden“ tippst (Android hängt die Android-Version und das Modell des Handys an diese Anfrage); einmal für jedes
Modell des Werkzeugs „KI“ im Bildeditor, wenn du es zum ersten Mal benutzt und bestätigst; und wenn du bei einem Foto
oder Video auf „Adresse anzeigen“ tippst. Das Stimmmodell kommt von GitHub, die anderen Modelle kommen von Hugging Face.
Deine Bilder werden dabei nie hochgeladen.

Die vollständige Erklärung steht in der App unter **Menü → Impressum & Datenschutz** und im Web:

- Deutsch: <https://beko2210.github.io/ordo/datenschutz.html>
- English: <https://beko2210.github.io/ordo/privacy.html>
- Impressum: <https://beko2210.github.io/ordo/impressum.html>

Quelle der Texte: [`app/src/main/res/values-de/legal.xml`](app/src/main/res/values-de/legal.xml) und
[`app/src/main/res/values/legal.xml`](app/src/main/res/values/legal.xml). Die Webseiten erzeugt
`utils/legal-pages.py` daraus.
