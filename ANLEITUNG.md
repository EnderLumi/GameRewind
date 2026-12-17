# GameRewind – Anleitung

Diese Anleitung erklärt, wie du die Mod baust und testest. Du musst nichts programmieren.

## 1. Einmalig: Java 25 installieren

1. Öffne <https://adoptium.net/temurin/releases/?version=25&os=windows&arch=x64&package=jdk>.
2. Lade den **JDK**-Installer als **.msi** herunter und starte ihn.
3. Im Installer bei „Set JAVA_HOME variable“ auf das Symbol klicken und **„Will be installed on local hard drive“** wählen. Den Rest so lassen.
4. Danach den PC einmal neu starten (oder dich ab- und wieder anmelden).

## 2. Mod bauen

1. Öffne den Ordner **Desktop → GameRewind**.
2. Doppelklick auf **`BAUEN.bat`**.
3. Warten. Beim **ersten Mal dauert es 5–20 Minuten**, weil Minecraft, OneConfig und die Werkzeuge heruntergeladen werden. Danach geht es meist in 1–2 Minuten.
4. Am Ende steht entweder grün **FERTIG** oder rot **FEHLER**.
   - **FERTIG:** Die Mod liegt in `GameRewind\fertig\GameRewind-….jar`.
   - **FEHLER:** Schreib mir einfach „Build fertig“ – ich lese das Protokoll (`logs\build-log.txt`) selbst und repariere es.

Tipp: Wenn du mir den Pfad zu deinem OneClient-mods-Ordner gibst, lege ich eine Datei `mods-ordner.txt` an. Dann kopiert `BAUEN.bat` die neue Version automatisch dorthin und löscht die alte.

## 3. Test für Meilenstein M2 (Replay ansehen – Grundversion)

1. Doppelklick auf `BAUEN.bat` (die Mod landet automatisch im mods-Ordner).
2. Starte OneClient (1.8.9). Öffne mit **Rechte Shift-Taste** die Karte **GameRewind** → Bereich **„Viewer“**
   → **„Letzte Aufnahme ansehen“**.
   Bist du gerade in einer Welt/auf einem Server, kommt eine Meldung „Welt verlassen?“ → **„Verlassen und ansehen“**.
3. Erwartung: kurz „Lade Terrain“, dann bist du eine **fliegende Kamera** an der Stelle, an der du die
   Aufnahme gestartet hast. Du solltest die Welt, andere Spieler **mit Skins** und **dich selbst** sehen,
   die sich so bewegen wie in der Aufnahme. Oben links steht Zeit und Steuerung.
4. Steuerung:
   - Fliegen: **W A S D**, **Leertaste** hoch, **Shift** runter, **Mausrad** = Fluggeschwindigkeit
   - **K** = Pause / Weiter, **L** = 10 Sekunden vorspulen
   - Verlassen: **Esc** → **„Trennen“**
5. Probier eine Aufnahme vom Server (z. B. die von Minemen) und eine aus dem Einzelspieler.

### Außerdem neu (bitte mit testen)

6. **Clip (F8):** Auf einem Server **F8** drücken → Meldung „Clip gespeichert (30 s)“. Clips liegen in
   `.minecraft\gamerewind\clips` (Ordner und Länge einstellbar im Bereich „Clips“).
7. **Pausenmenü (Esc):** Dort sollten drei GameRewind-Knöpfe sein: „Clip letzte 30 s“, „Aufnahme starten“
   (während einer Aufnahme „Aufnahme beenden 00:01:23“) und „Aufnahmen ansehen“.
   - Beim OneClient-Pausenmenü sind es kleine Widgets, die du im HUD-Editor verschieben kannst.
   - Beim normalen Minecraft-Pausenmenü sind es einfache Knöpfe links.
   Sag mir, welches Pausenmenü du benutzt und ob die Knöpfe auftauchen.
8. **Sprache:** Stell zum Test die Minecraft-Sprache auf Englisch – die GameRewind-Texte sollten mitwechseln.
9. **Kompression:** neue Einstellung „Kompressionsstufe“ (Standard 3) im Bereich „Aufnahmen“.

**Was ich von dir brauche:** Was hat geklappt, was sah komisch aus (z. B. fehlende Blöcke, Spieler ohne Skin,
du selbst unsichtbar)? Abstürze und Logs lese ich selbst.

## 4. Test für Meilenstein M3 (Zurückspulen, kleine Clips)

Neu: Alle 30 Sekunden speichert GameRewind im Hintergrund einen **Keyframe** – eine Art Speicherstand des
ganzen Spielzustands (Welt, Spieler, Tab-Liste, Scoreboard …). Damit kann der Viewer **zurückspulen**, und
Clips sind **klein**. Im Spiel kostet das nichts Spürbares: die Arbeit macht ein eigener Hintergrund-Thread.

1. `BAUEN.bat` doppelklicken (wie immer).
2. Optional: **Rechte Shift-Taste → GameRewind → „Erweitert“ → „Performance-Overlay“** einschalten. Unten
   im Overlay steht jetzt eine Zeile **„Keyframes: …“** – die Zahl sollte alle 30 Sekunden um 1 steigen.
3. Auf einen Server gehen (z. B. Minemen) und mindestens 1–2 Minuten spielen.
4. **F8** drücken → Clip. Die Clip-Datei sollte jetzt **klein** sein (einige hundert KB statt mehrere MB).
5. **F9** → Aufnahme starten, 2–3 Minuten spielen, am besten mit einem **Weltwechsel** dabei (z. B. aus der
   Lobby in ein Spiel), dann **F9** → Aufnahme beenden.
6. Ansehen: **Rechte Shift-Taste → GameRewind → „Viewer“ → „Letzte Aufnahme ansehen“** (Clips und ältere
   Aufnahmen über die Übersicht, siehe Abschnitt 5).
7. Im Replay:
   - **J** = 10 Sekunden **zurück**, **L** = 10 Sekunden vor, **K** = Pause/Weiter.
   - Beim Zurückspulen ist kurz (Bruchteil einer Sekunde) der Erde-Ladehintergrund zu sehen – das ist normal.
   - Danach sollte alles genau so aussehen wie in diesem Moment: Blöcke, Spieler **mit Skins** an der richtigen
     Stelle, du selbst, Tab-Liste, Scoreboard rechts, Namensfarben.
   - Deine Kamera bleibt an ihrer Stelle (wenn die Welt dieselbe ist).
   - Spul auch über den Weltwechsel hin und zurück.
8. Neue Einstellungen: „Viewer“ → **„10 Sekunden zurück“** (Taste J änderbar); „Erweitert“ →
   **„Keyframe-Intervall“** (Standard 30 s; kürzer = schnelleres Zurückspulen, aber größere Dateien).

**Bitte sag mir:** Wie schnell fühlt sich ein Sprung zurück an (sofort / kurz / lange)? Fehlte nach einem
Sprung etwas (Blöcke, Spieler, Skins, Scoreboard, Tab-Liste, Teamfarben)? Die genaue Dauer jedes Sprungs
steht im Log – das lese ich selbst.

**Was noch nicht geht (kommt in den nächsten Meilensteinen):** deine eigene Sicht mit Hotbar/Inventar, in andere
Spieler wechseln.

## 5. Test: Aufnahmen-Übersicht und „zurück zur Welt“

**Wichtig vorab:** Ab jetzt werden immer nur die **neuesten 12 Aufnahmen** behalten. Wenn eine neue Aufnahme
gespeichert wird, löscht GameRewind die älteren darüber hinaus (die Zahl kannst du unter **„Aufnahmen“ →
„Behaltene Aufnahmen“** ändern, 1–100). **Clips werden nie automatisch gelöscht.** Willst du eine Aufnahme
sicher behalten, kopier sie vorher woandershin.

1. `BAUEN.bat` doppelklicken.
2. **Übersicht öffnen** – drei Wege, probier am besten alle:
   - **Rechte Shift-Taste → GameRewind → „Viewer“ → „Aufnahmen ansehen“**
   - im **Pausenmenü (Esc)** der Knopf bzw. das Widget **„Aufnahmen ansehen“**
   - nach dem Speichern einer Aufnahme oder eines Clips in der Meldung auf **„Übersicht“**
3. Erwartung: ein Fenster im Minecraft-Stil wie die Einzelspieler-Weltenliste. Oben zwei Reiter
   **„Aufnahmen (3 von 12)“** und **„Clips“**. Jede Zeile zeigt Server (bzw. „Einzelspieler: Weltname“),
   Datum, Länge, Größe und die Art (Manuelle Aufnahme / Clip).
4. Probier die Knöpfe:
   - **Ansehen** (oder Doppelklick / Enter). Bist du gerade in einer Welt, fragt es vorher.
   - **Umbenennen** → neuer Name → „Umbenennen“. Der Name ist dann auch der Dateiname.
   - **Löschen** → es fragt nach, dann ist die Datei weg.
   - **Ordner öffnen**, **Fertig** (bringt dich dorthin zurück, wo du die Übersicht geöffnet hast).
5. **Zurück zur Welt / zum Server:**
   - Geh in eine Einzelspieler-Welt, öffne von dort ein Replay, schau kurz rein, dann **Esc →
     „Replay verlassen und zurück“** (das ist der umbenannte „Trennen“-Knopf). Du solltest wieder in deiner
     Welt landen (kurz „Welt wird geladen“).
   - Dasselbe auf einem Server: nach dem Verlassen des Replays verbindet GameRewind dich wieder mit dem Server.
   - Abschalten kannst du das unter **„Viewer“ → „Danach zurück zur Welt/zum Server“**.
6. Im Replay kannst du über die Übersicht auch direkt ein **anderes Replay** öffnen – der Weg zurück bleibt
   trotzdem deine ursprüngliche Welt bzw. dein Server.

**Bitte sag mir:** Wie sieht die Übersicht aus, ist alles gut lesbar? Klappt das Zurückkehren in die Welt und
auf den Server? Welches Pausenmenü benutzt du (bei OneClients eigenem Pausenmenü heißt „Trennen“ evtl. anders)?

## 6. Test für Meilenstein M4 (Bedienung im Replay, Version 0.4.0)

1. `BAUEN.bat` doppelklicken. In der Mod-Liste von OneClient sollte jetzt **„by EnderLumi“** und die Version
   **0.4.0** stehen (die Version steht zusätzlich am Anfang der Beschreibung – sag mir, ob sie jetzt doppelt
   auftaucht, dann nehme ich sie aus der Beschreibung wieder raus).
2. Ein Replay öffnen. Neu ist die **Bedienleiste** unten (im Minecraft-Stil):
   - **Zeitleiste:** klicken = springen, **ziehen** = spulen, Maus darüber = Zeit an dieser Stelle, rechts die
     Prozentanzeige. Der rote Teil ist schon abgespielt.
   - Knöpfe: **▶ / ||** (Play/Pause), **-5 / +5** (seit 0.4.1), rechts **Tempo − 1× +** (0,25× bis 4×) und
     **Kamera − 1× +** (Fluggeschwindigkeit, so siehst du immer, wie schnell die Kamera gerade ist).
   - Oben links **„← Replay verlassen“** (bringt dich zurück in die Welt/auf den Server).
3. **Maus:** Die Maus ist jetzt frei wie bei einem Video. **Rechte Maustaste gedrückt halten = umschauen**
   (Kamera drehen); loslassen = Maus wieder frei. Fliegen geht wie immer mit **W A S D**, **Leertaste** hoch,
   **Shift** runter – auch mit freier Maus. Das **Mausrad** ändert die Kamera-Geschwindigkeit (die Anzeige
   unten rechts ändert sich mit).
4. **Tasten:** K = Pause/Weiter, J/L = 5 s zurück/vor, **←/→** = 5 s, **1–9** = auf 10–90 % springen,
   **0** = Anfang, **,** und **.** = einen Tick zurück/vor (pausiert), **+** und **-** = Tempo (seit 0.4.1),
   **F1** = Leiste ausblenden (z. B. für Screenshots), **Esc** = Pausenmenü.
5. **Auto-Ausblenden:** Während das Replay läuft und du die Maus 3 Sekunden nicht bewegst, verschwindet die
   Leiste. Maus bewegen holt sie zurück. Abschaltbar unter „Viewer“ → „Bedienung automatisch ausblenden“.
6. **Springen ohne Flackern:** Beim Zurückspulen sollte jetzt **kein Erde-Ladebildschirm** mehr kurz
   aufblitzen, und beim Ziehen auf der Zeitleiste darf der Mauszeiger nicht in die Bildmitte springen.
7. **Teleports:** Nimm auf Minemen wieder auf, wie du in einen Spielmodus teleportiert wirst. Im Replay sollte
   die Kamera jetzt **mitspringen** und nicht mehr im Void bleiben.
8. **Andere HUDs:** Im Replay sollten deine anderen OneClient-HUDs (Keystrokes, CPS …) ausgeblendet sein,
   weil sie sonst deine jetzigen Eingaben zeigen würden. Einschalten kannst du sie unter „Viewer“ →
   „Andere HUDs im Replay anzeigen“. Oben links siehst du ein kleines HUD „Ansicht: Freecam“.
9. **Performance-Overlay:** Der Schalter unter „Erweitert“ und das HUD im HUD-Editor sind jetzt verbunden:
   Schaltest du es an einer Stelle an oder aus, ändert sich die andere mit.

**Bitte sag mir:** Fühlt sich das Umschauen mit der rechten Maustaste gut an? Passt die Leiste auf deinen
Bildschirm (nichts überlappt)? Funktionieren K/J/L, während die Maus frei ist? Wie schnell ist ein Sprung
zurück jetzt?

## 7. Test für Version 0.4.1 (deine Rückmeldungen zu M4)

1. `BAUEN.bat` doppelklicken. In der Mod-Liste steht jetzt **0.4.1**.
2. **Kamera bei Respawns:** Schau dir ein Minemen-Replay an, in dem du stirbst und respawnst. Die Kamera
   bleibt jetzt, wo sie ist. Wirst du dagegen von der Lobby in ein Match gezogen (oder zurück), springt sie
   mit. Die Grenze stellst du unter **„Viewer“ → „Kamera springt mit ab (Blöcke)“** ein. Standard ist
   **256** statt der vorgeschlagenen 128, weil deine Respawns in den Aufnahmen bis zu 139 Blöcke weit waren.
3. **Spulen ohne Teleport:** Drück mehrmals **,** (einen Tick zurück) und **J** (5 s zurück). Die Kamera
   muss dabei stehen bleiben. Nur wenn du danach weiter als die eingestellte Entfernung von dir weg wärst,
   holt sie dich zurück. Bist du absichtlich weit weggeflogen, bleibt sie trotzdem, wo sie ist.
4. **Start:** Ein Replay beginnt jetzt genau aus deinen Augen in dem Moment.
5. **Knöpfe und Tasten:** Die Knöpfe unten heißen jetzt **-5 / +5**, J/L und ←/→ springen ebenfalls 5 s.
   Unter **„Viewer“** gibt es neu **„Einen Tick zurück“** (Komma), **„Einen Tick vor“** (Punkt),
   **„Schneller abspielen“** (+) und **„Langsamer abspielen“** (-). Probier sie auch, **während du die rechte
   Maustaste hältst** – sie müssen dann auch gehen. Achtung: Die **-** Taste ist auf deutschen Tastaturen auch
   Minecrafts „Befehl“-Taste; beim Umschauen kann sie deshalb den Chat öffnen. Stell sie im Zweifel um.
6. **Keine Unschärfe:** Die Spielwelt hinter der Bedienleiste sollte jetzt **scharf** sein. Die Unschärfe kam
   von der Mod „Blur“ (LegacyGuiBlur). Falls es doch noch verschwommen ist, schick mir bitte das Log. Darin
   steht dann eine Zeile „Blur compatibility: …“, mit der ich es gezielt reparieren kann.
7. **Auf 0 % springen** (Taste 0 oder Zeitleiste ganz links) schließt das Replay nicht mehr.
8. **Ruckler:** Spiel einfach normal. GameRewind schreibt jetzt alle 5 Minuten eine Zeile „Health (5 min): …“
   ins Log. Hängt das Spiel länger als 1 Sekunde, steht dort sofort „Game froze for … ms“. Wenn es wieder
   ruckelt, schick mir danach einfach das Log (`cluster-output.log`) und sag mir ungefähr die Uhrzeit.

## 8. Test für Meilenstein M5 (Ansichten, Version 0.5.0)

1. `BAUEN.bat` doppelklicken, ein Replay öffnen (am besten eins von Minemen mit Gegner).
2. **Spieler anklicken:** Fahr mit der Maus über einen Spieler: Er bekommt einen weißen Rahmen und seinen
   Namen. **Linksklick** = du siehst durch seine Augen. Du siehst dann:
   - sein Item in der Hand (auch Schlagen, Blocken, Essen),
   - unten seine Hotbar mit dem Item in **Slot 1**, seine Rüstung, und seine Herzen, falls der Server sie
     geschickt hat. Hunger und XP gibt es bei anderen nicht (der Server schickt sie nicht).
   - Beim ersten Mal kommt ein kurzer Hinweis, dass seine Blickrichtung nur ungefähr stimmt.
3. **Meine Sicht:** Taste **P**, oder klick auf dich selbst. Jetzt siehst du genau, was du gesehen hast:
   deine Hand, Hotbar, Herzen, Hunger, Rüstung, XP. Mit **E** siehst du dein Inventar in genau diesem
   Moment (nur anschauen, nichts verschieben). Bitte vergleich mit deiner Erinnerung: Passt die Blickrichtung?
4. **Zurück zur freien Kamera:** **F**, oder **Esc** in einer Spieler-Sicht. Die Kamera bleibt dort, wo du
   gerade warst.
5. **Ansicht wählen:** Taste **V** oder oben rechts der Knopf **„Ansicht: …“**. Liste mit Freecam, Meine
   Sicht und allen Spielern (Kopf und Name). Grau = gerade nicht in Sichtweite.
6. **Spulen in einer Spieler-Sicht:** Mit J/L, Komma/Punkt oder der Zeitleiste spulen. Die Sicht muss beim
   Spieler bleiben. Stirbt der Spieler, wartet die Kamera und springt zurück zu ihm, sobald er wieder da ist.
7. Die Tasten V, F und P kannst du unter **„Viewer“** ändern.

**Bitte sag mir:** Ist die Hand/das Item in der Spieler-Sicht zu sehen? (Wenn nicht, ist vermutlich
OverflowAnimations schuld; dann schick mir das Log.) Liegt das HUD richtig? Wie fühlt sich die eigene Sicht
an, ruckelt sie bei 0,25×?

## 9. Test für Version 0.5.1 (schnelles Zurückspulen, keine Unschärfe)

1. `BAUEN.bat` doppelklicken. In der Mod-Liste steht jetzt **0.5.1**.
2. **Schnelles Zurückspulen:** Öffne ein Replay und spule mit **J**, **,** (Komma) oder der Zeitleiste zurück.
   Die Welt wird jetzt **nicht mehr neu geladen**: kein kurzes Leerbild, die Gegend bleibt sichtbar, nur
   Stellen, an denen sich etwas geändert hat (abgebaute/gesetzte Blöcke), werden kurz neu aufgebaut. Die
   Kamera bleibt einfach stehen. Bitte achte darauf, ob danach alles stimmt: Blöcke, Spieler, Scoreboard
   rechts, Tab-Liste, Wetter. Wenn etwas nicht stimmt (z. B. ein Block, der eigentlich weg sein müsste),
   schreib mir, wo und wann.
3. **Mehrmals Komma drücken** (einen Tick zurück): Das sollte jetzt deutlich flüssiger gehen als vorher.
   Im Log steht bei jedem Sprung eine Zeile wie
   `Replay: jumped to 63.2 s in 41 ms (keyframe in segment 3, world kept: 80 chunks kept, 18 replaced)`.
   Schick mir bitte ein paar dieser Zeilen (vor allem die Zahl „in … ms“).
4. **Keine Unschärfe mehr – mit jeder Mod:** Die Bedienleiste ist jetzt kein Minecraft-„Bildschirm“ mehr,
   sondern wird wie die Herzen oder die Hotbar direkt aufs Spiel gemalt. Deshalb kann **keine** Blur-Mod
   das Replay dahinter verschwimmen lassen. Bitte probier es mit eingeschalteter Blur-Mod.
5. **Bedienung wie vorher:** Die Maus ist frei (Mauszeiger sichtbar), Knöpfe und Zeitleiste anklicken,
   Zeitleiste ziehen, **rechte Maustaste halten** zum Umschauen, WASD/Leertaste/Shift zum Fliegen, Mausrad
   für das Kameratempo (jetzt in denselben Stufen wie die − / + Knöpfe), ←/→ und 1–9/0 zum Springen,
   F1 blendet alles aus, Spieler anklicken für ihre Sicht, Esc in einer Spieler-Sicht zurück zur freien
   Kamera, E für dein Inventar. Bitte probier alles einmal durch.
6. **Neu/anders:** Mit **T** öffnet sich jetzt der Chat (die Bedienleiste ist dann kurz weg). Die
   **-** Taste (langsamer) soll dabei **nicht** mehr den Befehls-Chat öffnen, obwohl sie auf deutschen
   Tastaturen Minecrafts „/“-Taste ist – falls doch, sag Bescheid. Wenn du mit Alt+Tab aus dem Spiel gehst,
   öffnet sich **kein** Pausemenü, das Replay läuft weiter wie ein Video. Rechtsklick auf eine Truhe öffnet
   nichts mehr (die Kamera fasst nichts an).

**Bitte sag mir:** Wie fühlt sich das Zurückspulen jetzt an (schneller? ruckelt etwas?) und funktioniert die
Maus überall so wie vorher?

## 10. Test für Version 0.5.2 (deine Rückmeldungen zu 0.5.1)

1. `BAUEN.bat` doppelklicken. In der Mod-Liste steht jetzt **0.5.2** mit der kürzeren Beschreibung.
2. **Hotbar bleibt unten:** Geh in eine Spieler-Sicht und beweg die Maus. Die Bedienleiste liegt jetzt über
   der Hotbar, die Hotbar bleibt an ihrem Platz. Wer es anders will: **„Viewer“ → „Hotbar wandert über die
   Bedienleiste“** einschalten.
3. **Ausblenden nach … Sekunden:** Unter **„Viewer“** gibt es jetzt einen Schieberegler (0–15 s, Standard 3).
   Bei **0** verschwindet die Leiste nie von allein.
4. **Nur noch ein Fadenkreuz:** In einer Spieler-Sicht siehst du nur noch dein eigenes (das der Crosshair-Mod).
5. **Herzen auf Minemen:** Schau durch die Augen deines Gegners. Seine Herzen sollten jetzt stimmen.
   Minemen schickt die echten Leben nicht im Spieler selbst mit (dort steht immer 0 oder 1), sondern als Zahl
   unter dem Namen. Die nehme ich jetzt.
6. **F5 in einer Spieler-Sicht:** Drück F5. Du siehst den Spieler jetzt richtig mit Skin, Rüstung und Bewegung.
   Mit F5 weiter kommst du wieder in die Ego-Sicht.
7. **Rahmen beim Drüberfahren mit F5:** Fahr in F5 mit der Maus über andere Spieler. Der Rahmen muss jetzt
   genau um sie herum sein.
8. **Schwert-Schwung:** Schau in deiner Sicht (P) und in der eines Gegners, ob das Schwert beim Schlagen jetzt
   schwingt. Falls nicht, sag es mir. Dann liegt es vermutlich an OverflowAnimations, und ich schaue es mir
   gezielt an.
9. **Unsichtbare Spieler:** Wenn wieder jemand unsichtbar ist, merk dir ungefähr die Uhrzeit und schick mir
   danach das Log (`latest.log`). GameRewind schreibt jetzt hinein, warum Minecraft einen Spieler nicht zeigt
   (z. B. „not drawn by Minecraft: spectator in the tab list“). Einen bekannten Minecraft-1.8-Fehler repariert
   es sofort selbst („was missing from its chunk … added again“).
10. **Sneaken → Freecam:** Jeder Wechsel der Ansicht steht jetzt mit Grund im Log, z. B.
    `Replay: view → free camera (Esc)`. Wenn es wieder passiert, schick mir bitte das Log.

## 11. Test für Version 0.5.3 (deine Rückmeldungen zu 0.5.2)

Wichtig vorweg: Mach für diesen Test eine **neue Aufnahme** (F9 oder Clip mit F8), am besten auf Minemen mit
Laufen, Fallen, Schlagen und Blöcke abbauen. Deine eigenen Geräusche und dein eigenes Abbauen kann nur eine
Aufnahme ab 0.5.3 enthalten (warum, steht unten bei Punkt 5).

1. `BAUEN.bat` doppelklicken. In der Mod-Liste steht jetzt **0.5.3**.
2. **Unsichtbare Spieler:** Spul in der neuen und in einer alten Aufnahme oft zurück (J, ←, Zeitleiste) und
   wechsel dabei die Ansichten. Es sollte niemand mehr verschwinden. Falls doch: Uhrzeit merken und mir das Log
   (`latest.log`) schicken.
3. **Sneaken → Freecam:** In einer Spieler-Sicht **Shift** drücken. Du bist sofort in der Freecam. Esc geht
   weiterhin.
4. **Wie normales Spielen:** Schau durch deine Augen (P) und durch die deines Gegners.
   - Beim Laufen wackelt die Sicht leicht (wie im Spiel, wenn das Wackeln beim Gehen in deinen Grafik-Einstellungen an ist).
   - Wenn der Spieler getroffen wird, kippt die Sicht kurz zur Seite.
   - Beim Sprinten wird das Sichtfeld etwas breiter.
   - Der Block, auf den der Spieler schaut, hat den schwarzen Rahmen.
5. **Geräusche aus der Sicht des Spielers:**
   - In deiner Sicht: deine Schritte, dein Fallschaden und **dein eigenes „Autsch“, wenn der Gegner dich
     trifft**. Genau das fehlte: Dein eigenes Treffer-Geräusch macht nur dein eigenes Spiel. Der Server schickt
     es nur an die anderen. Deshalb war es nie in der Aufnahme. Ab 0.5.3 nimmt GameRewind es mit auf.
   - In der Sicht des Gegners: seine Schritte, sein Fallschaden, seine Abbau-Geräusche.
   - In der Freecam hörst du alle Schritte.
   - Alte Aufnahmen: Schritte, Fallen und dein „Autsch“ werden so gut es geht nachgemacht.
6. **Blöcke abbauen:**
   - Wenn der Gegner abbaut, siehst du die Risse im Block. In seiner Sicht hörst du auch das Klopfen und
     siehst die kleinen Krümel.
   - Bricht der Block, fliegen in seiner Sicht und in der Freecam die Bruchstücke. Minemen schickt diese
     Bruchstücke nämlich gar nicht mit, nur das Geräusch.
   - Dein eigenes Abbauen (Risse, Klopfen, Bruchstücke) gibt es nur in neuen Aufnahmen.
7. **Clip-Länge:** Stell 30 Sekunden ein, drück F8 und schau den Clip an. Die Zeitleiste geht jetzt von 0:00
   bis 0:30. Den Teil davor braucht die Mod nur, um die Welt aufzubauen. Er wird nicht mehr gezeigt.

## 12. Test für Version 0.5.4 (deine Rückmeldungen zu 0.5.3)

1. `BAUEN.bat` doppelklicken. In der Mod-Liste steht jetzt **0.5.4**.
2. **Gegner-Sicht ohne Verzögerung:** Geh in die Sicht deines Gegners. Die Sicht sollte jetzt genau mit ihm mitgehen,
   nicht mehr leicht hinterher. Warum es vorher so war: Der Server schickt die Position der anderen nur alle
   0,1 Sekunden, und Minecraft lässt sie dann noch weich hinterhergleiten. Gemessen in deinen Aufnahmen: im Schnitt
   gut 0,1 Sekunden und bis zu einem halben Block hinterher. Im Replay steht die nächste Position aber schon in der
   Datei, also nimmt die Mod die jetzt.
   Drück auch mal F5: Die Kamera sitzt jetzt genau am Spieler.
3. **Nur deine Infos ausgeblendet:** In der Gegner-Sicht sind Chat, Titel, Actionbar-Text und die Scoreboard-
   Seitenleiste weg. In deiner Sicht (P) und in der Freecam sind sie wieder da. Ausschalten kannst du das unter
   **„Viewer“ → „Deinen Chat und Titel in fremden Sichten ausblenden“**.
4. **Wackeln und FOV wie bei dir eingestellt:** Da du beides aus hast, darf sich in keiner Sicht etwas bewegen oder
   zoomen. Das Wackeln kommt nur, wenn das Wackeln beim Gehen in deinen Grafik-Einstellungen an ist. Das Sichtfeld rechnet Minecraft jetzt selbst
   aus, so wie für dich im Spiel. Deshalb gilt auch deine FovChanger-Einstellung.

## 13. Test für Meilenstein M6 (Spiele automatisch aufnehmen, Version 0.6.0)

Die Punkte aus Abschnitt 12 (0.5.4) gelten auch für diese Version. Du kannst also beides in einem Durchgang testen.

1. `BAUEN.bat` doppelklicken. In der Mod-Liste steht jetzt **0.6.0**.
2. **Einstellungen:** Unter **„Aufnahmen“** gibt es jetzt:
   - „Spiele automatisch aufnehmen“, „… auf Hypixel“, „… auf Minemen Club“ (alle an),
   - „Andere Server: jede Welt aufnehmen“ (aus),
   - „Popup nach einem Spiel“ und „Popup-Dauer“ (10 s).
   Unter **„Erweitert“** gibt es das „Erkennungs-Debug-Log“.
3. **Minemen:** Spiel 2–3 Duelle, wie immer, ohne F9.
   - Die Aufnahme beginnt von selbst bei „Unranked Match“ (mit Countdown).
   - Sie endet 3 Sekunden nach „Match Results“ oder dem Titel VICTORY!/DEFEAT!.
   - Danach kommt das Popup **„Spiel aufgenommen“**, z. B. „Fireball Fight · Map Tropic · gegen PlayerA · 1:28“.
   - **„Replay ansehen“** fragt erst, ob du den Server verlassen willst, und öffnet dann das Replay.
4. **Im Replay:** Auf der Zeitleiste sind jetzt feine farbige Striche:
   - grün = Kill, rot = Tod, orange = Bett zerstört, weiß = „Match started!“
   - Fahr mit der Maus drauf, dann siehst du die Chat-Zeile dazu. Klick springt hin.
   Die Zeitleiste beginnt beim Spielstart, nicht 30 Sekunden davor.
5. **Übersicht:** In der Aufnahmen-Übersicht steht bei diesen Aufnahmen „Spiel · Fireball Fight · Tropic“.
6. **Hypixel:** Spiel eine Runde Bedwars, SkyWars oder Duels.
   - Die Aufnahme beginnt, sobald du auf dem Spielserver bist (mit der Warte-Lobby davor).
   - Sie endet 3 Sekunden nach VICTORY!/GAME OVER! oder wenn du den Server verlässt („Play again“ startet gleich die nächste Aufnahme).
   - SkyBlock, Housing und Pit werden nicht aufgenommen.
7. **Deine eigene F9-Aufnahme** bleibt unberührt. Wenn sie läuft, wird ein Spiel nicht extra aufgenommen.
8. **Erkennungs-Debug-Log (für M7):** Schalte unter „Erweitert“ das **„Erkennungs-Debug-Log“** ein und spiel 2–3 Runden.
   - Gut wären auch andere Arten auf Minemen: Ranked, Party, Event, ein /duel mit einem Freund.
   - GameRewind schreibt dann jede Chat-Zeile, jeden Titel und jede Entscheidung in `logs/gamerewind-detect.log`.
   - Du musst mir nichts schicken. Ich komme an deinen OneClient-Ordner. Sag mir nur, dass du gespielt hast.
9. **Wenn etwas nicht erkannt wird:** Sag mir ungefähr die Uhrzeit. Im normalen Log steht bei jedem Server, welche Regeln gelten (`Game detection for …`), und bei jedem Spiel `Game recording started` / `finished`.
10. **Eigene Regeln (optional):** Im Ordner `config/gamerewind/` liegt `rules.default.json`.
    - Seit 0.9.4: Für einen weiteren Server legt man eine Datei in `config/gamerewind/servers/` (siehe Abschnitt 22).
    - Wer alles selbst bestimmen will, kopiert sie zu `rules.json` und ändert die Kopie.
    - Die Datei erklärt sich selbst. Das musst du aber nicht machen, das übernehme ich.

## 14. Test für Version 0.6.1 (deine Rückmeldungen zu 0.6.0)

1. `BAUEN.bat` doppelklicken. In der Mod-Liste steht jetzt **0.6.1**.
2. **Spiele direkt hintereinander:** Spiel auf Minemen oder Hypixel mehrere Runden mit „Play again“.
   - Jede Aufnahme lässt sich jetzt ansehen und hat die richtige Länge.
   - Die alten kaputten Aufnahmen gehen auch wieder auf. Sie zeigen dann die ganze Datei, also das Spiel plus ein paar Sekunden davor.
3. **Andere HUDs:** Öffne ein Replay. Deine OneClient-HUDs (Keystrokes, CPS …) sind weg.
   - Wahrscheinlich fehlte in deinem OneClient-Profil „1.9+“ das kleine GameRewind-HUD, über das das Ausblenden lief. Jetzt geht es auch ohne.
   - Mit „Andere HUDs im Replay anzeigen“ (Viewer) kommen sie wieder.
4. **Kamera beim Start:** Öffne eine Spielaufnahme. Die Kamera steht dort, wo du eine Sekunde nach dem Start bist, nicht mehr am Spawn.
5. **Einstellungen:** Es gibt den neuen Tab **„Spielaufnahmen“**. Dort ist alles zum automatischen Aufnehmen:
   - die Server,
   - andere Server,
   - Popup und Popup-Dauer,
   - das Erkennungs-Debug-Log.
6. **Gespeichert:** Die Übersicht hat jetzt drei Tabs: **Aufnahmen (12 von 12)**, **Clips (4)** und **Gespeichert (2)**.
   - Wähl eine Aufnahme aus und drück **„Speichern“**. Sie wandert nach „Gespeichert“ und wird nie automatisch gelöscht.
   - Bei Aufnahmen wird die älteste über deiner Zahl ohne Nachfrage gelöscht. Das war schon so, nur hat die Mod es nicht gezeigt.
   - Clips haben keinen Speichern-Knopf, die löscht die Mod sowieso nie.

## 15. Test für Meilenstein M7 (Minemen-Erkennung, Version 0.7.0)

Die Punkte aus Abschnitt 14 (0.6.1) gelten auch hier. Du kannst beides in einem Durchgang testen.

**Was ich gemacht habe:** Ich habe deine Minecraft-Logs der letzten zwei Wochen durch die Erkennung laufen lassen.
Darin stehen 650 Minemen-Matches: normale Queue, /duel mit Freunden und Party Split (auch Bridge).
Alle 650 werden erkannt, und jedes endet aus dem richtigen Grund.

1. `BAUEN.bat` doppelklicken. In der Mod-Liste steht jetzt **0.7.0**.
2. **Normale Duelle:** Spiel ein paar Runden, gern mit „Play again“.
   - Jede Runde wird eine eigene Aufnahme, mit Popup danach (wie bisher).
3. **Gegner verlässt im Countdown (neu):** 60 deiner 650 Matches haben nie angefangen.
   - Meist hat der Gegner im Countdown aufgegeben. Einer hat das 16-mal in 2 Minuten gemacht.
   - Bisher wurde daraus jedes Mal eine Aufnahme von ein paar Sekunden, mit Popup. Dafür hat die Mod eine ältere echte Runde gelöscht.
   - Am 9.12. zwischen 16:45 und 16:55 ist dir das dreimal passiert (laut deinem Log).
   - Jetzt: Kommt nie „Match started!“ und ist das Match nach höchstens 15 Sekunden vorbei, wird die Aufnahme verworfen. Es kommt auch kein Popup.
   - Testen musst du dafür nichts extra. Wenn es passiert, steht im normalen Log `Game recording thrown away`.
   - Ein Gegner, der erst **nach** „Match started!“ aufgibt, ist ein echtes Spiel. Diese Aufnahme bleibt.
4. **/duel und Party:** Ein Duell mit einem Freund und Party Split werden genauso aufgenommen.
   - Bei Bridge siehst du jeden Punkt auf der Zeitleiste. Orange ist dein Punkt, grau der vom Gegner. Grau ist auch „Round started!“.
5. **Noch nicht gesehen:** Ranked-Matches und Event-Matches kamen in deinen Logs nicht vor.
   - Die Regel nimmt jeden Match-Kopf mit „Map:“ und „Opponent:“. Deshalb sollten sie trotzdem gehen.
   - Wenn du mal Ranked oder ein Event spielst, schalte vorher das **„Erkennungs-Debug-Log“** im Tab „Spielaufnahmen“ ein. Sag mir dann Bescheid.

## 16. Test für Meilenstein M8 (Video-Export, Version 0.8.0)

1. `BAUEN.bat` doppelklicken. In der Mod-Liste steht jetzt **0.8.0**.
2. **Popup nach einem Spiel:** Im Tab „Spielaufnahmen“ heißt die Einstellung jetzt „Popup nach einem Spiel (Sekunden)“.
   - Du kannst sie bis auf 0 schieben. 0 heißt: kein Popup.
   - Der alte Schalter an/aus ist weg, weil 0 dasselbe macht.
3. **FFmpeg einmal einrichten.** FFmpeg ist ein kostenloses Programm, das aus den Bildern das Video macht.
   - Öffne ein Replay und klick oben rechts auf **„Exportieren“**. Unten steht „FFmpeg wurde nicht gefunden“.
   - Klick auf **„Download-Seite“**. Lade dort „ffmpeg-release-essentials.zip“ herunter (etwa 113 MB).
   - Klick auf **„Ordner für FFmpeg“**. Entpacke die Zip genau in diesen Ordner. Rechtsklick → „Alle extrahieren“ geht auch.
   - Schließ das Export-Fenster und öffne es neu. Jetzt steht dort „FFmpeg 9.1 …“ und welcher Encoder benutzt wird.
   - Mit einer NVIDIA- oder AMD-Grafikkarte sollte dort „Grafikkarte“ stehen. Dann geht der Export am schnellsten.
4. **Einen Teil markieren:** Spul im Replay an den Anfang der Stelle und drück **I**. Spul zum Ende und drück **O**.
   - Auf der Zeitleiste siehst du dann hellblaue Klammern.
   - Nochmal I oder O an derselben Stelle entfernt die Markierung.
5. **Video exportieren:** Klick auf „Exportieren“. Dort kannst du durchklicken:
   - Art: Video. Teil: der markierte.
   - Sicht: z. B. „Meine Sicht“. Mit „Sicht“ öffnet sich die Liste mit allen Spielern.
   - Minecraft-Anzeige an, Größe 1080p, 60 fps, Qualität mittel.
   - Dann „Exportieren“.
6. **Während des Exports** zeichnet das Spiel das Video Bild für Bild. Im Fenster siehst du das Video entstehen, dazu eine Benachrichtigung mit Fortschritt.
   - Minimier das Spiel nicht und drück nichts.
   - Ton gibt es ab Version 0.8.1 (siehe Abschnitt 17).
   - Abbrechen: **zweimal Esc** oder „Abbrechen“ in der Benachrichtigung. Das halbe Video wird gelöscht.
   - Am Ende kommt „Video gespeichert“ mit „Abspielen“ und „Ordner öffnen“. Die Videos liegen in `.minecraft/gamerewind/exports`.
7. **Bitte so testen:**
   - Einen kurzen Teil (10–20 Sekunden) aus deiner Sicht mit HUD, 1080p, 60 fps.
   - Einmal die freie Kamera, einmal die Sicht eines anderen Spielers.
   - Einmal Größe „Fenster“ und einmal 1440p.
8. **Im fertigen Video bitte darauf achten:**
   - Läuft es gleichmäßig, also nicht zu schnell, zu langsam oder ruckelig?
   - Gibt es am Anfang Löcher in der Welt?
   - Ist das HUD richtig groß?
   - Sind die Replay-Knöpfe oder die Benachrichtigung zu sehen? Das darf nicht sein.
9. **Replay-Datei exportieren:** Bei „Art“ auf „Replay-Datei“ klicken. Die Datei wird sofort in den Export-Ordner kopiert. Mit I/O ist es nur der markierte Teil.
10. **Aus der Aufnahmen-Übersicht:** Dort gibt es jetzt den Knopf „Exportieren“ zwischen „Ansehen“ und „Ordner“.
11. **Clips als Video (freiwillig):** Im Tab „Clips“ gibt es „Clips auch als Video“.
    - Wenn das an ist, merkt sich GameRewind jeden Clip (F8).
    - Im Hauptmenü kommt nach 5 Sekunden ein Hinweis. Kurz danach werden die Videos erstellt: Das Replay öffnet und schließt sich von selbst.
    - „Nicht jetzt“ oder zweimal Esc bricht ab.
    - Ein Video kann nicht sofort beim Spielen entstehen, weil es die Spielwelt braucht. Deshalb wartet der Clip bis zum Hauptmenü.
12. **Logs:** Du musst mir nichts schicken. Im Log steht bei jedem Export, welcher Encoder lief und wie schnell es war. Sag mir nur, dass du exportiert hast.

## 17. Test für Version 0.8.1 (deine Rückmeldungen zu 0.8.0)

1. `BAUEN.bat` doppelklicken. In der Mod-Liste steht jetzt **0.8.1**.
2. **Bogen in deiner eigenen Sicht:** Spiel eine neue Runde mit Bogen, zum Beispiel Archer auf Minemen.
   - Schau dir danach das Replay in „Meine Sicht“ an. Der Bogen soll sich jetzt spannen, wie im Spiel.
   - Das gilt auch für Essen, Trinken und Schwert-Blocken.
   - Wichtig: Das geht nur bei **neuen** Aufnahmen. In alten Aufnahmen fehlt diese Information. Der Server schickt sie für dich selbst nämlich nie. GameRewind schreibt sie ab jetzt selbst mit.
   - Bei anderen Spielern hat der Bogen schon vorher funktioniert. Das sollte so bleiben.
3. **Angel:** Schau dir einen Spieler an, der die Angel auswirft. Seine Angel in der Hand soll jetzt „ausgeworfen“ aussehen.
4. **Neues Export-Fenster:** Öffne „Exportieren“ und stell Art auf Video.
   - Neben „Sicht“ gibt es jetzt **„Ton: an/aus“**.
   - Darunter steht **„Minecraft-Anzeige (Hotbar, Herzen …): an“** oder **„aus – nur die Welt (wie F1)“**.
   - Halt die Maus auf diesen Knopf. Dann erscheint eine Erklärung: Gemeint ist nur, was Minecraft selbst zeigt. HUDs von Mods (OneClient, Keystrokes, CPS …) kommen nie ins Video.
   - Wenn deine Minecraft-Gesamtlautstärke auf 0 % steht, erscheint eine orange Warnung. Dann hätte das Video keinen Ton.
5. **Video mit Ton:** Exportier einen kurzen Teil (10–20 Sekunden) mit Ton an.
   - Während des Exports hörst du nichts. Das ist normal: Das Spiel spielt alles stumm ab und schreibt es mit.
   - Am Ende steht kurz „FFmpeg stellt das Video fertig, der Ton wird gemischt …“.
   - Im Video sollst du genau das hören, was du im Replay hörst. Die Minecraft-Hintergrundmusik ist nicht dabei.
   - Deine Lautstärke-Regler gelten auch für das Video. Wenn zum Beispiel „Spieler“ auf 50 % steht, ist es im Video auch leiser.
6. **Ton aus der Sicht eines anderen Spielers:** Exportier denselben Teil aus der Sicht des Gegners.
   - Die Geräusche sollen von dort kommen, wo er steht. Was links von ihm passiert, hörst du mehr links.
7. **Bitte darauf achten:**
   - Passt der Ton zum Bild? Zum Beispiel: Kommt der Treffer-Sound genau beim Schlag?
   - Ist der Ton zu laut, zu leise oder knackt er?
   - Wenn etwas mit dem Ton schiefgeht, wird das Video trotzdem gespeichert, nur ohne Ton. Die Meldung sagt dann warum.
8. **Logs:** Du musst mir nichts schicken. Im Log steht, wie viele Geräusche im Video sind. Sag mir nur, was dir auffällt.

## 18. Test für Meilenstein M9 (Version 0.9.0)

1. `BAUEN.bat` doppelklicken. In der Mod-Liste steht jetzt **0.9.0**.
2. **Ton im Video (jetzt wirklich):** Dein Video von 0.8.1 hatte eine Tonspur, aber sie war komplett still.
   - Das lag nicht an deinen Windows-Einstellungen. Die Mod **SoundFix** in deinem OneClient ersetzt den Ton-Teil von Minecraft. GameRewind hat an der alten Stelle zugehört und deshalb nichts gehört.
   - Jetzt hört GameRewind an einer Stelle zu, durch die jeder Ton geht, auch mit SoundFix.
   - Exportier bitte noch einmal ein kurzes Stück (10–20 Sekunden) mit „Ton: an“. Jetzt sollte man im Video alles hören.
3. **Geräusche von weit entfernten Spielern:** Der Server schickt dir Geräusche nur, wenn sie höchstens 16 Blöcke von dir weg sind. Weiter weg fehlten sie im Replay bisher.
   - Neu: Bogenschüsse, Treffer, Essen und Trinken und gesetzte Blöcke werden ergänzt. Das passiert nur, wenn das Geräusch in der Aufnahme fehlt. So gibt es nichts doppelt.
   - Test: Schau dir ein Archer-Spiel an, zum Beispiel dein Ranked-Spiel vom 10.12. um 00:03. Geh in die Sicht deines Gegners. Wenn er schießt, sollst du jetzt den Bogen hören, auch wenn er weit von dir weg war.
   - Test: Flieg mit der freien Kamera zu einem Spieler, der weit von dir weg Blöcke setzt oder getroffen wird. Du sollst das jetzt hören.
   - In **deiner eigenen Sicht** ändert sich nichts. Dort hörst du genau das, was du beim Spielen gehört hast.
4. **Hypixel-Warteraum:** Geh in ein Bed-Wars-Spiel und verlass den Warteraum, bevor es losgeht.
   - Es darf **kein** „Spiel aufgenommen“ kommen, und in der Übersicht taucht nichts Neues auf.
   - Ein richtiges Spiel wird weiter aufgenommen. Hypixel zeigt zum Start immer einen Kasten aus „▬▬▬“-Strichen. Daran erkennt GameRewind, dass das Spiel wirklich angefangen hat.
   - Neu für alle Server: Ein „Spiel“ unter 10 Sekunden, in dem nichts passiert ist (kein Start, kein Kill, kein Tod), wird verworfen. Ein kurzes echtes Spiel mit Kill bleibt.
   - Die alte Aufnahme vom 10.12. um 02:13 liegt noch in der Übersicht. Die kannst du selbst löschen.
5. **FPS-Vergleich (bitte einmal):** So sehen wir, ob GameRewind beim Spielen bremst.
   - Geh auf Minemen in die Lobby. Stell dich hin und schau immer in dieselbe Richtung.
   - Drück **F3**. Oben links steht, wie viele Bilder pro Sekunde du hast („fps“). Warte 30 Sekunden und merk dir die Zahl ungefähr.
   - Öffne die GameRewind-Einstellungen, Tab „Aufnahmen“. Schalte **„Aufnahme-Puffer aktiv“** aus.
   - Geh vom Server runter und wieder drauf. Der Puffer wird nur beim Verbinden ein- oder ausgeschaltet.
   - Stell dich an dieselbe Stelle, schau in dieselbe Richtung und merk dir wieder die fps nach 30 Sekunden.
   - Schalte „Aufnahme-Puffer aktiv“ danach wieder **an**.
   - Schreib mir beide Zahlen.
6. **Einfach normal spielen:** Spiel danach mindestens 10 Minuten mit GameRewind.
   - Alle 5 Minuten schreibt GameRewind jetzt genauere Messwerte ins Log. Dazu gehört, wie lange seine Arbeit pro Tick im Schnitt und im schlimmsten Fall gedauert hat.
   - Du musst mir nichts schicken. Sag mir nur, dass du gespielt hast.
7. **Info zur Grafikkarte:** Beim Export wird deine GTX 1080 gerade nicht benutzt, sondern der Prozessor. Grund laut FFmpeg: Dein FFmpeg (die „git“-Version vom 7.12.) ist neuer, als dein NVIDIA-Treiber unterstützt.
   - Das ist nicht schlimm, der Export lief trotzdem mit 44 Bildern pro Sekunde.
   - Mehr dazu steht in meinem Bericht. Du musst gerade nichts tun.

## 19. Test für Version 0.9.1 (deine Rückmeldungen zu 0.9.0)

1. `BAUEN.bat` doppelklicken. In der Mod-Liste steht jetzt **0.9.1**.
2. **Zeitlupe:** Öffne ein Replay mit einem Kampf und stell die Geschwindigkeit auf **0,25×** (Taste `-` oder der Knopf).
   - Die anderen Spieler sollen jetzt gleichmäßig langsam laufen. Bisher sind sie gerutscht und dann stehen geblieben.
   - Schläge, Treffer, Pfeile und Partikel sollen genauso langsam sein.
   - Die freie Kamera fliegt dabei normal schnell, und alle Tasten reagieren sofort.
   - Schau dir die Zeitlupe auch in der Sicht eines Spielers an. Schlag, Essen und Bogen in der Hand sollen langsam und flüssig sein.
   - Bei 1×, 2× und 4× ist alles wie vorher.
3. **Tick für Tick:** Drück **Punkt** und **Komma**. Jeder Druck springt genau einen Spiel-Tick weiter oder zurück.
   - Die Ticks sind jetzt die echten Ticks deines Spiels von damals, nicht mehr irgendwelche 50-ms-Schritte.
4. **Hinweis zur Grafikkarte:** Starte einen Video-Export. Das Export-Fenster sieht aus wie vorher.
   - Sobald der Export läuft, kommt eine Warnung: Deine GTX 1080 wird nicht genutzt, und warum.
   - Bei dir steht dort: Dein FFmpeg ist zu neu für deinen Treiber. Für GTX-10er-Karten gibt es keinen neueren Treiber mehr.
   - Lösung, wenn du willst: Klick in der Meldung auf **„FFmpeg 7.1.1 laden“**. Lade dort die Datei `ffmpeg-7.1.1-essentials_build.zip`.
   - Lösch im FFmpeg-Ordner (Knopf **„Ordner für FFmpeg“**) den alten Ordner und entpack die neue Zip dorthin.
   - Beim nächsten Export sollte die Meldung nicht mehr kommen. Im Export-Fenster steht dann „Grafikkarte“. Dann geht der Export viel schneller.
   - Falls die Meldung trotzdem wieder kommt, schick mir einfach das Log.
5. **Spiele unter 10 Sekunden:** Jedes erkannte Spiel, das kürzer als 10 Sekunden ist, wird jetzt verworfen. Das gilt auch, wenn darin ein Kill war.
   - Gezählt wird ab dem Start der Aufnahme, also mit dem Countdown.
   - In deinen Logs wären das 21 von 529 Minemen-Spielen gewesen.

## 20. Test für Version 0.9.2 – und alles, was noch offen ist

Für diese Version gibt es eine eigene, genaue Liste: **`TESTLISTE.md`** (im selben Ordner wie diese Anleitung).
Darin steht alles, was du seit 0.8.0 noch nicht ausprobiert hast, sortiert in kleine Blöcke. Die Abschnitte 17 bis 19
oben brauchst du dafür nicht mehr, die Liste enthält ihre Punkte.

Neu in 0.9.2 (Kurzfassung):
- **Export-Fenster:** Größe, Bilder pro Sekunde und Qualität kannst du jetzt direkt dort umklicken. Das Fenster startet
  immer mit dem, was in den Einstellungen (Tab „Export“) steht. Umklicken im Fenster ändert die Einstellungen nicht.
  Für Ton und Minecraft-Anzeige gilt dasselbe.
- **Neuer Schalter „Geräusche entfernter Spieler ergänzen“** im Tab „Viewer“ (Standard: an).
- **Alte, leere Dateien:** `BAUEN.bat` löscht beim nächsten Mal `TestClickHud.kt`, `Mixin_SoundEngine.java` und
  `ViewerScreen.java`. Du kannst sie auch selbst löschen, das ist egal.
- **Neue Dateien:** `CHANGELOG.md` (was sich in jeder Version geändert hat), `INSTALLATION.md` (Anleitung für andere
  Spieler, die die .jar schon haben), `TESTLISTE.md`.

## 21. Version 0.9.3

Was getestet werden soll, steht wieder in **`TESTLISTE.md`** (neu sortiert: oben das Neue von 0.9.3, darunter, was von
früher noch offen ist).

Neu in 0.9.3 (Kurzfassung):
- **Maus:** Verschwinden die Bedienelemente nach ein paar Sekunden, verschwindet auch die Maus – und mit ihr der
  Rahmen um Spieler, über denen sie steht. Bewegst du die Maus, kommt alles zurück.
- **Sicht anderer Spieler:** Langsame Drehungen laufen jetzt gleichmäßig statt „stehen – springen“.
- **Zeitlupe:** Die Spieler sollten nicht mehr vor und zurück springen.
- **F5 in einer Spieler-Sicht:** Beine, Körper und Kopf bewegen sich wie im echten Spiel.
- **Viel mehr Geräusche entfernter Spieler:** Blöcke abbauen, Angel (auswerfen und einholen), Werfen (Schneebälle,
  Eier, Enderperlen, Tränke), TNT platzieren und die Zündschnur, Feuer anzünden, Pfeile, die in Blöcken landen,
  Aufsammeln, Rülpsen nach dem Essen, Landen nach einem Sturz, Truhen auf/zu, Schritte auf Servern, die sie schicken.
- **Export:** Die erste Seite zeigt nichts mehr zu FFmpeg. Erst nach „Exportieren“ kommt eine zweite Seite „Vor dem
  Export“ – aber nur, wenn etwas nicht passt (FFmpeg fehlt, liegt noch als Zip im Ordner, startet nicht, nutzt deine
  Grafikkarte nicht, mehrere FFmpeg im Ordner, wenig Speicherplatz …). Die Meldung während des Exports gibt es nicht
  mehr.

## 22. Version 0.9.4

Was getestet werden soll, steht wieder in **`TESTLISTE.md`** (oben das Neue von 0.9.4).

Neu in 0.9.4 (Kurzfassung):
- **Gewonnen / Verloren:** In der Aufnahmen-Übersicht steht rechts bei jedem Spiel „Gewonnen“ (grün), „Verloren“
  (rot) oder „Unentschieden“ (gelb), in der dritten Zeile der Gegner. Auch die Meldung „Spiel aufgenommen“ sagt es.
  Das geht nur bei neuen Aufnahmen. Hast du ein Spiel vor dem Ende verlassen, steht dort nichts.
- **Minemen:** Jedes Match bekommt jetzt seinen Modus (Bed Fight, Fireball Fight, Block Fight, Bridge, Boxing, Top
  Fight, Stick Fight, Classic, Archer …), auch nach „Play again“. Vorher stand bei den meisten nur „Unranked Match“.
- **Minemen-Events** werden aufgenommen (zum Beispiel ein Sumo-Event): vom Beitreten, bis du raus bist oder wieder in
  der Lobby. Deine Runden und Kills sind auf der Zeitleiste markiert.
- **Meldungen anklicken:** Im Replay kannst du die Meldungen unten rechts direkt anklicken, ohne den Chat zu öffnen –
  auch während und nach einem Export („Fertig“, „Ordner öffnen“).
- **Neue Export-Einstellung „GUI-Größe im Video“** (Standard: Auto). Auto heißt: Hotbar, Herzen und Fadenkreuz sind im
  Video so groß wie in deinem Spielfenster – auch bei einem größeren Video. Du kannst auch fest 1× bis 6× wählen.
- **Keine Hitboxen im Video** (PolyHitbox und F3+B).
- **Zeitlupe:** Hitboxen und der Rahmen um den Spieler unter der Maus laufen jetzt so glatt wie die Spieler.
- **Das Item in der Hand zittert nicht mehr.**
- **Unsichtbare Spieler:** Ich habe die Ursache gefunden (siehe unten). Die Reparatur läuft jetzt in jedem Tick statt
  einmal pro Sekunde.

**Warum Spieler manchmal unsichtbar wurden:** Am Zurückspulen hat sich seit 0.5.3 nichts geändert (0.9.1 hat nur die
Tick-Schritte `,` und `.` dazugebracht, die genauso springen). Die Ursache ist ein Fehler in Minecraft 1.8 selbst:
Wenn der Server den Teil der Welt entlädt, in dem ein Spieler steht (passiert bei Teleports und am Rundenende),
vergisst Minecraft den Spieler halb. Er steht dann doppelt in Minecrafts Spielerliste, oder er wird an einer Stelle
eingetragen, die Minecraft nie zeichnet. GameRewind hat das bisher nur einmal pro Sekunde repariert. Jetzt passiert
es in jedem Tick, und die doppelten „Geister“ werden entfernt.

**Weitere Server hinzufügen:** Für jeden Server reicht jetzt eine eigene Datei im Ordner `config/gamerewind/servers/`
(den legt die Mod selbst an). Darin steht, woran man den Start und das Ende eines Spiels erkennt und woran man sieht,
ob man gewonnen hat. Die mitgelieferten Regeln für Hypixel und Minemen bleiben dabei erhalten und bekommen weiter
Updates. Wenn du einen neuen Server willst, sag mir einfach, welchen – mit dem Erkennungs-Debug-Log von ein paar
Spielen dort schreibe ich die Datei.

## 23. Version 0.9.5

Was getestet werden soll, steht wieder in **`TESTLISTE.md`** (oben das Neue von 0.9.5).

- **Sicht eines anderen Spielers:** Die Kamera dreht sich nicht mehr, bevor der Spieler es tut. Seit 0.9.3 hat sie
  kleine Drehungen bis zu einer halben Sekunde zu früh begonnen (zum Beispiel schon nach oben geschaut, bevor der
  Block gesetzt war). Jetzt schaut GameRewind auf die Bewegung davor und danach: Dreht der Spieler gleich danach
  schnell weiter, hat die Drehung gerade erst angefangen.
- **Zeitlupe in der Sicht eines anderen Spielers:** Die Sicht ist im Takt der Welt kurz nach vorne gesprungen und
  dann stehen geblieben. Dadurch haben auch die Hand und das Item darin gezittert. Auf Minemen passierte das in jedem
  Tick, weil Minemen Spieler mit „Teleport“-Paketen bewegt. Das ist behoben.
- **Minemen-Turniere** werden aufgenommen: jedes Match des Turniers als eigene Aufnahme, zum Beispiel „No Debuff
  (Tournament Match, 16th-Finals)“, mit Gewonnen/Verloren und Gegner.
- **Aufnahmen-Übersicht:** Der geöffnete Tab ist jetzt weiß beschriftet, die anderen grau. Das lag nicht an deinem
  Texturepack: Minecraft schreibt einen Knopf, den man gerade nicht drücken kann, immer grau.

## 24. Version 0.9.6

Was getestet werden soll, steht wieder in **`TESTLISTE.md`** (oben das Neue von 0.9.6).

- **Kein Zittern der Hand mehr in Zeitlupe** – in deiner Sicht und in der Sicht anderer Spieler. Der Schlag der Hand
  (und damit das Item darin) lief in Sprüngen, und am Ende jedes Schlags machte die Hand in einem Augenblick noch
  einen ganzen Schlag. Das war ein Fehler in GameRewind selbst. Jetzt läuft der Schlag genau so wie der des Spielers
  in der Welt. Eine deiner Mods (OverflowAnimations) rechnet den Schlag der Hand übrigens teilweise selbst aus – auch
  damit stimmt es jetzt.
- **Die Sicht eines anderen Spielers kommt einen Tick (1/20 Sekunde) später.** Ich habe nachgemessen: Die Kamera hat
  sich im Schnitt genau 1/20 Sekunde früher gedreht, als Minecraft den Kopf des Spielers dreht. Jetzt dreht sie sich
  mit dem Kopf, und der Schlag kommt nicht mehr erst, wenn die Kamera schon weiter ist. Deine eigene Sicht bleibt,
  wie sie war – sie ist ja deine echte Kamera von damals.

## 25. Version 0.9.7

Was getestet werden soll, steht wieder in **`TESTLISTE.md`** (oben das Neue von 0.9.7).

- **Video aus der freien Kamera:** Das Video beginnt genau dort, wo deine Kamera gerade ist (auch wenn du vorher in
  der Sicht eines Spielers warst: dann an seinen Augen), und die Kamera bleibt dort – sie springt nicht mehr an den
  Anfang der Aufnahme und fliegt auch nicht hinter deinem Spieler her.
- **Unsichtbare Armorstands sind nicht mehr im Video.** Im Replay siehst du sie weiter durchsichtig (die Kamera ist ein
  Zuschauer). Ihre schwebenden Texte (z. B. „Daily Streak“) bleiben im Video, so wie man sie im Spiel sieht.
- **Graue Meldung unten rechts:** Bist du in der Sicht eines Spielers, den der Server gerade nicht geschickt hat (zu
  weit weg, z. B. nach seinem Tod in Fireball Fight), steht dort „… ist gerade außerhalb der aufgenommenen
  Reichweite“. Die Kamera wartet dann, bis er wieder da ist.
- **Kurze Spiele:** Ein Spiel wird ab **9 Sekunden** behalten (vorher 10). **Sumo** wird immer behalten, sobald das
  Match begonnen hat („Match started!“). In deinem Log vom 16.12. waren 4 von 7 Sumo-Runden weggeworfen worden – mit
  den neuen Regeln sind alle 7 drin.
- **Aufnahmen-Übersicht:** Die dritte Zeile beginnt bei Spielen nicht mehr mit „Spiel“, sondern direkt mit dem Modus,
  z. B. „Bed Fight (Unranked Match) · Freeze · vs …“. Manuelle Aufnahmen (F9) und Clips heißen weiter so.
- **`INSTALLATION.md`** ist jetzt kurz und erklärt auch die Installation ohne OneClient; die **`README.md`** ist so
  geschrieben, dass du das Projekt auf GitHub hochladen kannst.

## 26. Version 0.9.8

- **Lange Zeilen in der Aufnahmen-Übersicht laufen:** Passt eine Zeile nicht ganz hinein, wartet sie kurz, läuft
  langsam bis zu ihrem Ende, wartet wieder und läuft zurück. So kannst du alles lesen. Ausschalten kannst du das in
  den Einstellungen, Tab „Viewer“: **„Lange Zeilen in der Übersicht bewegen sich“** (aus = abgeschnitten wie vorher).
- **Fürs Hochladen:** Die `README.md` hat jetzt eine Tabelle mit allen Tasten und einen kurzen Hinweis, dass die Mod
  mit KI-Hilfe entstanden ist. Die Namen anderer Spieler aus deinen Logs sind in Tests und Texten durch Platzhalter
  ersetzt. Die `.gitignore` hält Aufnahmen, Videos und Logs aus dem Upload heraus.

## 27. Version 0.9.9

- **Repariert:** Mit „Lange Zeilen in der Übersicht bewegen sich“ waren Einträge über und unter dem Listenkasten zu
  sehen. Eine andere Mod schneidet die Liste in deinem Spiel mit derselben Technik ab, die die laufenden Zeilen
  benutzen – das hat GameRewind nach der ersten laufenden Zeile ausgeschaltet. Jetzt bleibt es an.
- **Repariert:** Die Meldung „Spiel aufgenommen“ (und „Aufnahme gespeichert“) zeigt jetzt dieselbe Länge wie die
  Übersicht. Vorher zählte sie die Sekunden vor dem Spiel mit (6 bis 29 Sekunden zu viel).

## 28. Version 0.9.10

- **Logo:** GameRewind hat jetzt ein eigenes Logo: ein Zurückspul-Pfeil in Blau (#18759e) auf Schwarz. Du siehst es in
  der Mod-Liste, auf der GameRewind-Karte im OneConfig-Menü und oben in der README. Die Originaldatei liegt in
  `branding/logo.svg` (zum Ändern, z. B. mit Inkscape), dazu `branding/logo-512.png` als Bild für GitHub.

## Was in den Ordnern liegt

| Ordner/Datei | Wofür |
|---|---|
| `BAUEN.bat` | Doppelklick = Mod bauen |
| `fertig\` | Die fertige Mod-Datei (.jar) |
| `logs\` | Protokolle vom Bauen (lese ich) |
| `mods-ordner.txt` | Hierhin kopiert `BAUEN.bat` jede neue Version |
| `devrefs\` | Nachschlagewerk für mich (genaue Minecraft-/OneConfig-Namen), gehört nicht zur Mod |
| `devtools\` | Prüfprogramme für mich (testen die Keyframes mit echten Aufnahmen), gehören nicht zur Mod |
| `src\` | Der Quellcode |
| `CHANGELOG.md` | Was sich in jeder Version geändert hat (Englisch) |
| `INSTALLATION.md` | Anleitung für andere Spieler, die die .jar schon haben (Deutsch und Englisch) |
| `TESTLISTE.md` | Was du noch testen sollst |
