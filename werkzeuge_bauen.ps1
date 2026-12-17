# GameRewind - Bau-Skript (wird von BAUEN.bat gestartet). Nur ASCII, damit Windows PowerShell 5.1 es sicher liest.
$ErrorActionPreference = 'Continue'
Set-Location -LiteralPath $PSScriptRoot

New-Item -ItemType Directory -Force -Path 'logs', 'fertig' | Out-Null
$logPath = Join-Path $PSScriptRoot 'logs\build-log.txt'
$statusPath = Join-Path $PSScriptRoot 'logs\letzter-build.txt'

Write-Host '=================================================='
Write-Host '  GameRewind wird gebaut'
Write-Host '  Beim ersten Mal 5-20 Minuten (viele Downloads).'
Write-Host '  Danach meist 1-2 Minuten.'
Write-Host '=================================================='
Write-Host ''

# --- Alte, leere Dateien entfernen (0.9.2). Claude kann auf diesem PC Dateien nur schreiben, nicht loeschen.
$veraltet = @(
    'src\main\kotlin\dev\gamerewind\ui\TestClickHud.kt',
    'src\main\java\dev\gamerewind\mixin\Mixin_SoundEngine.java',
    'src\main\java\dev\gamerewind\mc\screen\ViewerScreen.java'
)
foreach ($alt in $veraltet) {
    if (Test-Path -LiteralPath $alt -PathType Leaf) {
        Remove-Item -LiteralPath $alt -Force -ErrorAction SilentlyContinue
        if (-not (Test-Path -LiteralPath $alt)) { Write-Host "Alte Datei entfernt: $alt" }
    }
}

# --- Java finden
$java = 'java'
if ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME 'bin\java.exe'))) {
    $java = Join-Path $env:JAVA_HOME 'bin\java.exe'
}
$javaVersion = (cmd /c "`"$java`" -version 2>&1") -join "`n"
Set-Content -Path 'logs\java-version.txt' -Value $javaVersion -Encoding UTF8
if ($LASTEXITCODE -ne 0 -or -not $javaVersion) {
    Write-Host '[FEHLER] Java wurde nicht gefunden.' -ForegroundColor Red
    Write-Host 'Bitte zuerst Java 25 installieren (ANLEITUNG.md, Schritt 1) und den PC neu starten.'
    Set-Content -Path $statusPath -Value "FEHLER: Java nicht gefunden ($(Get-Date -Format s))" -Encoding UTF8
    exit 1
}
$major = 0
if ($javaVersion -match 'version "(\d+)') { $major = [int]$Matches[1] }
Write-Host "Gefundenes Java: Version $major"
if ($major -lt 17) {
    Write-Host '[FEHLER] Java ist zu alt (mindestens 17, empfohlen 25).' -ForegroundColor Red
    Write-Host 'Bitte Java 25 installieren (ANLEITUNG.md, Schritt 1).'
    Set-Content -Path $statusPath -Value "FEHLER: Java $major ist zu alt ($(Get-Date -Format s))" -Encoding UTF8
    exit 1
}

# --- Bauen
# exportDevRefs first and --continue: the lookup file is created even if compiling fails
$tasks = 'build'
if (-not (Test-Path 'devrefs\devrefs.zip')) { $tasks = 'exportDevRefs build --continue' }
Write-Host "Starte Gradle ($tasks) ... das Protokoll landet in logs\build-log.txt"
Write-Host ''

$start = Get-Date
$writer = New-Object System.IO.StreamWriter($logPath, $false, (New-Object System.Text.UTF8Encoding($false)))
try {
    cmd /c "gradlew.bat $tasks --stacktrace --console=plain 2>&1" | ForEach-Object {
        Write-Host $_
        $writer.WriteLine($_)
    }
    $code = $LASTEXITCODE
} finally {
    $writer.Close()
}
$minutes = [math]::Round(((Get-Date) - $start).TotalMinutes, 1)

if ($code -ne 0) {
    Write-Host ''
    Write-Host "[FEHLER] Der Bau ist fehlgeschlagen (nach $minutes min)." -ForegroundColor Red
    Write-Host 'Sag Claude Bescheid - das Protokoll liegt in logs\build-log.txt.'
    Set-Content -Path $statusPath -Value "FEHLER: Gradle-Code $code nach $minutes min ($(Get-Date -Format s))" -Encoding UTF8
    exit $code
}

# --- JAR einsammeln
Remove-Item -Path 'fertig\GameRewind-*.jar' -ErrorAction SilentlyContinue
$jar = Get-ChildItem -Path 'build\libs' -Filter 'GameRewind-*.jar' |
    Where-Object { $_.Name -notmatch '-(sources|dev)\.jar$' } |
    Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (-not $jar) {
    Write-Host '[FEHLER] Bau erfolgreich, aber keine JAR-Datei gefunden.' -ForegroundColor Red
    Set-Content -Path $statusPath -Value "FEHLER: keine JAR in build\libs ($(Get-Date -Format s))" -Encoding UTF8
    exit 1
}
Copy-Item -LiteralPath $jar.FullName -Destination 'fertig\' -Force
$copied = "fertig\$($jar.Name)"

# --- optional direkt in den mods-Ordner kopieren
$modsHint = ''
if (Test-Path 'mods-ordner.txt') {
    $mods = (Get-Content -Path 'mods-ordner.txt' -TotalCount 1).Trim().Trim('"')
    if ($mods -and (Test-Path -LiteralPath $mods -PathType Container)) {
        Get-ChildItem -LiteralPath $mods -Filter 'GameRewind-*.jar' | Remove-Item -ErrorAction SilentlyContinue
        Copy-Item -LiteralPath $jar.FullName -Destination $mods -Force
        $modsHint = "Auch kopiert nach: $mods"
    } else {
        $modsHint = "mods-ordner.txt zeigt auf keinen vorhandenen Ordner: $mods"
    }
}

Write-Host ''
Write-Host "FERTIG nach $minutes min!" -ForegroundColor Green
Write-Host "Die Mod liegt hier: $copied"
if ($modsHint) { Write-Host $modsHint }
Set-Content -Path $statusPath -Value "OK: $($jar.Name), $minutes min ($(Get-Date -Format s)). $modsHint" -Encoding UTF8
exit 0
