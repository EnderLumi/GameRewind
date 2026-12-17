# GameRewind – Installation

[English](#english) · [Deutsch](#deutsch)

---

## English

### Requirements

- Minecraft **1.8.9** with **Ornithe** (Gen 2)
- **Java 25** or newer
- **OneConfig** 1.11 or newer (the 1.8.9 Ornithe version)
- **Fabric Language Kotlin**

GameRewind is developed and tested for Polyfrost's OneClient, whose "1.8.9 Fabric" profile already has all of
these.

### Installing

1. Put `GameRewind-<version>.jar` into the `mods` folder.
   - **OneClient:** "1.8.9 Fabric" profile → mods folder.
   - **Other launchers (e.g. Prism):** create an Ornithe instance for 1.8.9 with the installer from
     [ornithemc.net](https://ornithemc.net/download) and set Java 25 for it. Put OneConfig (from
     [Modrinth](https://modrinth.com/mod/oneconfig), the 1.8.9 Ornithe version) and Fabric Language Kotlin into the
     `mods` folder too. OneConfig's page lists what it needs itself.
2. Start Minecraft. The settings are in the OneConfig menu (right Shift) under **GameRewind**.

### Exporting videos (optional)

Recording and watching replays need nothing else. Only **MP4 videos** need the free program **FFmpeg**:

1. Start an export in a replay. Without FFmpeg, the page "Before the export" opens.
2. Click "Download page" and download `ffmpeg-release-essentials.zip`.
3. Click "FFmpeg folder" and unpack the zip into it (`gamerewind/ffmpeg` in the game folder).
4. Click "Check again".

macOS/Linux: install FFmpeg with your package manager. GameRewind also finds it on the `PATH`.

### If the game does not start

- **Message about "java":** choose Java 25 or newer for the instance.
- **"oneconfig" or "fabric-language-kotlin" missing:** install these mods (see above).

### Uninstalling

Delete the jar from the `mods` folder. Your recordings stay in the game folder under `gamerewind/`.

---

## Deutsch

### Voraussetzungen

- Minecraft **1.8.9** mit **Ornithe** (Gen 2)
- **Java 25** oder neuer
- **OneConfig** 1.11 oder neuer (Version für 1.8.9 Ornithe)
- **Fabric Language Kotlin**

GameRewind wurde für OneClient von Polyfrost entwickelt und getestet. Dort hat das Profil „1.8.9 Fabric“ schon alles davon.

### Installieren

1. Lege `GameRewind-<Version>.jar` in den `mods`-Ordner.
   - **OneClient:** Profil „1.8.9 Fabric“ → Mods-Ordner.
   - **Andere Launcher (z. B. Prism):** Erstelle mit dem Installer von [ornithemc.net](https://ornithemc.net/download)
     eine Ornithe-Instanz für 1.8.9 und stelle dort Java 25 ein. Lege OneConfig (von
     [Modrinth](https://modrinth.com/mod/oneconfig), Version für 1.8.9 Ornithe) und Fabric Language Kotlin mit in den
     `mods`-Ordner. Was OneConfig selbst noch braucht, steht auf seiner Seite.
2. Starte Minecraft. Die Einstellungen findest du im OneConfig-Menü (rechte Shift-Taste) unter **GameRewind**.

### Videos exportieren (optional)

Aufnehmen und Replays anschauen geht ohne Zusatzprogramm. Nur für **MP4-Videos** braucht GameRewind das kostenlose
**FFmpeg**:

1. Starte im Replay einen Export. Fehlt FFmpeg, erscheint die Seite „Vor dem Export“.
2. Klick auf „Download-Seite“ und lade `ffmpeg-release-essentials.zip`.
3. Klick auf „FFmpeg-Ordner“ und entpacke die Zip dort hinein (`gamerewind/ffmpeg` im Spielordner).
4. Klick auf „Nochmal prüfen“.

macOS/Linux: Installiere FFmpeg mit dem Paketmanager. GameRewind findet es auch im `PATH`.

### Wenn es nicht startet

- **Meldung zu „java“:** Stell für die Instanz Java 25 oder neuer ein.
- **„oneconfig“ oder „fabric-language-kotlin“ fehlt:** Installiere diese Mods (siehe oben).

### Deinstallieren

Lösche die Jar aus dem `mods`-Ordner. Deine Aufnahmen bleiben im Spielordner unter `gamerewind/`.
