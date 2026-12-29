# Faux disques, faux paquets et faux Java pour les tests. Aucun contenu du jeu.

# Chargé par plusieurs fichiers de tests : le programme déjà compilé le reste.
if (!(Get-Variable -Name FauxJavaPret -Scope Script -ErrorAction SilentlyContinue)) { $script:FauxJavaPret = $false }

# À charger avec « . $script:DansOneDrive » : les attributs relevés sur un vrai PC, pour tout chemin qui contient OneDrive.
$script:DansOneDrive = {
  $script:CloudAnnonce = $false
  function Get-AttributsFichier([string]$Chemin) {
    if ($Chemin -cnotmatch 'OneDrive') { return 0x20 }
    if ([IO.Directory]::Exists($Chemin)) { return 0x100410 }
    return 0x501620
  }
}

# À charger avec « . $script:SansAutres » : les fonctions des autres lots, sans leurs fichiers.
$script:SansAutres = {
  function Get-EtatPack4K { return @{ present = $false; complet = $false; groupes = @() } }
  function Get-Options4K { }
  function Get-EtatCinematiques { return @{ videos = @(); possible = @{ ok = $false; raison = 'test' } } }
}

# Une image de quelques secteurs qui ne contient que la description du disque.
function New-Image([string]$Chemin, [string]$Volume, [int]$Secteur = 2352, [int]$Decalage = 24, [string]$Systeme = 'PLAYSTATION', [int]$Secteurs = 20, [int]$Annonces = 20) {
  New-Dossier ([IO.Path]::GetDirectoryName($Chemin))
  $o = New-Object byte[] ($Secteur * $Secteurs)
  $d = 16 * $Secteur + $Decalage
  $o[$d] = 1; $o[$d + 6] = 1
  [void][Text.Encoding]::ASCII.GetBytes('CD001', 0, 5, $o, $d + 1)
  [void][Text.Encoding]::ASCII.GetBytes($Systeme.PadRight(32), 0, 32, $o, $d + 8)
  [void][Text.Encoding]::ASCII.GetBytes($Volume.PadRight(32), 0, 32, $o, $d + 40)
  [BitConverter]::GetBytes([uint32]$Annonces).CopyTo($o, $d + 80)
  [IO.File]::WriteAllBytes($Chemin, $o)
  return $Chemin
}
function New-Images([string]$Dossier) {
  $n = 0
  foreach ($v in 'SCES03044', 'SCES13044', 'SCES23044', 'SCES33044') { $n++; New-Image ([IO.Path]::Combine($Dossier, "cd$n.bin")) $v }
}
function Get-ShaTexte([string]$Texte) { $s = [Security.Cryptography.SHA256]::Create(); return [BitConverter]::ToString($s.ComputeHash([Text.Encoding]::UTF8.GetBytes($Texte))).Replace('-', '').ToLowerInvariant() }
function New-Zip([string]$Chemin, $Entrees) {
  New-Dossier ([IO.Path]::GetDirectoryName($Chemin))
  $z = [IO.Compression.ZipFile]::Open($Chemin, 'Create')
  try { foreach ($n in $Entrees.Keys) { $f = $z.CreateEntry($n).Open(); $o = [Text.Encoding]::UTF8.GetBytes($Entrees[$n]); $f.Write($o, 0, $o.Length); $f.Dispose() } } finally { $z.Dispose() }
}

# $Autres : fichiers à ajouter ou à changer dans le faux paquet. $Objets : contenus à mettre sous une empreinte qui n'est pas la leur.
function New-PaquetHd([string]$Chemin, $Autres = @{}, $Objets = @{}) {
  $fichiers = [ordered]@{
    'Play HD.cmd' = 'non'; 'runtime/Launch-HDRelease.ps1' = 'non'; 'runtime/lod-game-abc.jar' = 'non'
    'runtime/assets/a/mesh.bin' = 'modele'; 'runtime/assets/b/mesh.bin' = 'modele'; 'runtime/lib/x.jar' = 'jar'; 'runtime/notices/n.txt' = 'notice'
    'state/.hd-state-v1' = 'sc-hd-m3-2b'; 'state/log4j2.xml' = '<x/>'; 'state/lang/unpacker.en.lang' = 'en'; 'state/gfx/fonts/default.json' = '{}'
    'state/gfx/ui/ui.png' = 'ui'; 'state/patches/scripts.csv' = 'csv'
  }
  foreach ($n in $Autres.Keys) { $fichiers[$n] = $Autres[$n] }
  $liste = @(foreach ($n in $fichiers.Keys) { [ordered]@{ path = $n; bytes = $fichiers[$n].Length; kind = 'object'; sha256 = Get-ShaTexte $fichiers[$n] } })
  $liste += [ordered]@{ path = 'state/gfx/intro.mp4'; bytes = 5; kind = 'local'; sha256 = Get-ShaTexte 'intro' }
  $liste += [ordered]@{ path = 'state/patches/replacements/chester.tim'; bytes = 7; kind = 'local'; sha256 = Get-ShaTexte 'chester' }
  $entrees = [ordered]@{ 'distribution-index.json' = (ConvertTo-Json -Depth 5 -InputObject @{ schema = 'sc-hd-content-addressed-v1'; files = $liste }); 'Play HD.cmd' = 'non' }
  foreach ($n in $fichiers.Keys) { $s = Get-ShaTexte $fichiers[$n]; $entrees["objects/sha256/$($s.Substring(0, 2))/$s"] = $fichiers[$n] }
  foreach ($n in $Objets.Keys) { $s = Get-ShaTexte $n; $entrees["objects/sha256/$($s.Substring(0, 2))/$s"] = $Objets[$n] }
  New-Zip $Chemin $entrees
}
function New-Composant([string]$Chemin, [string]$Version) {
  return [ordered]@{ version = $Version; nom = [IO.Path]::GetFileName($Chemin); url = 'http://127.0.0.1:9/absent'; octets = (New-Object IO.FileInfo($Chemin)).Length; sha256 = Get-Empreinte $Chemin }
}

# Une racine comme après décompression, avec les archives déjà téléchargées.
function New-FausseRacine([string]$Dossier) {
  $c = Get-Chemins ([IO.Path]::Combine($Dossier, 'LOD FR'))
  $t = $c.Telechargements
  New-Zip "$t/java.zip" ([ordered]@{ 'jdk-25-jre/release' = 'JAVA_VERSION="25"'; 'jdk-25-jre/bin/java.exe' = 'java' })
  New-Zip "$t/severed.zip" ([ordered]@{ 'autre.txt' = 'non'; 'gfx/intro.mp4' = 'intro'; 'patches/replacements/chester.tim' = 'chester' })
  New-PaquetHd "$t/hd.zip"
  New-Dossier "$($c.Moteur)/1.0/lang"
  [IO.File]::WriteAllText("$($c.Moteur)/1.0/lod-fr.jar", 'moteur')
  [IO.File]::WriteAllText("$($c.Moteur)/1.0/lang/core.fr.lang", 'fr')
  Write-Json $c.Versions @{ schema = 1; composants = [ordered]@{
      moteur = @{ version = '1.0'; nom = 'LOD-FR-v1.0.zip' }; java = New-Composant "$t/java.zip" '25.0+2'
      severed = New-Composant "$t/severed.zip" '3.0'; hd = New-Composant "$t/hd.zip" '0.3-beta'; pack4k = @{ version = '1'; nom = 'pack.zip'; octets = 1000 } } }
  return @{ C = $c; Images = @(New-Images ([IO.Path]::Combine($Dossier, 'mes disques'))) }
}

<#
Un faux Java. FAUX_NOTES reçoit une ligne "classe<TAB>arguments" par appel, FAUX_JAVA choisit la panne, FAUX_ANNULER le fichier à créer.
Sous Windows c'est un vrai programme, compilé par Windows PowerShell 5.1.
#>
function New-FauxJava([string]$Chemin) {
  New-Dossier ([IO.Path]::GetDirectoryName($Chemin))
  if ([IO.Path]::DirectorySeparatorChar -eq '/') {
    [IO.File]::WriteAllText($Chemin, (@'
#!/bin/sh
classe=; for a in "$@"; do case "$a" in legend.game.release.*) classe=${a##*.};; --verify-only) classe=Controle;; esac; done
{ printf '%s' "$classe"; printf '\t%s' "$@"; printf '\n'; } >> "$FAUX_NOTES"
echo "$PWD" > "$FAUX_NOTES.dossier"; echo "$TEMP" > "$FAUX_NOTES.temp"; echo "$JAVA_TOOL_OPTIONS" > "$FAUX_NOTES.options"
refus() { echo "$1" >&2; exit "$2"; }
attendre() { echo $$ > "$FAUX_NOTES.pid"; : > "$FAUX_ANNULER"; exec sleep "$1"; }
case "$classe:$FAUX_JAVA" in
  ReleaseExtraction:erreur) refus 'Exception in thread "main" X: The program on disc 1 is not the expected French version (SCES-03044)' 1;;
  ReleaseExtraction:lent) mkdir files; echo un > files/1; attendre 60;;
  ReleaseExtraction:*)
    echo '10:00:00 [main] INFO : Performing leaf transformations...'; mkdir -p files/SECT files/patches files/tmp
    echo 5 > files/version; printf sces-03044-fr-v1 > files/disc-region; echo a > files/SECT/1; echo b > files/patches/1; echo c > files/tmp/1
    [ "$FAUX_JAVA" = incomplet ] && rm files/version
    printf '\033[32mINFO\033[0m : Applied 341 script patches, skipped 12\n'; echo 'é accentué';;
  Controle:refus) refus 'Dart Remaster HD Beta M3-2C preflight failure: Missing or changed release file: x' 2;;
  Controle:disques) refus 'Dart Remaster HD Beta M3-2C preflight failure: Expected 114279 extracted files, found 3.' 2;;
  FrenchScripts:corrections) refus 'Caused by: java.io.IOException: patch' 1;;
  ReleaseRuntime:refus) refus 'Dart Remaster HD Beta M3-2C preflight failure: Missing or changed release file: x' 2;;
  ReleaseRuntime:plante) echo 'Starting game...'; exit 1;;
  ReleaseRuntime:partie) echo 'Starting game...'; sleep 1; : > "$FAUX_ANNULER"; sleep 1; echo fini > "$FAUX_NOTES.fini";;
  ReleaseRuntime:*) echo 'Starting game...';;
esac
exit 0
'@).Replace("`r`n", "`n"))
    & chmod +x $Chemin
    return
  }
  $source = @'
using System; using System.IO; using System.Linq; using System.Text; using System.Threading; using System.Diagnostics;
static class FauxJava {
  static string E(string n) { return Environment.GetEnvironmentVariable(n) ?? ""; }
  static int Refus(string t, int c) { Console.Error.WriteLine(t); return c; }
  static void Attendre() { File.WriteAllText(E("FAUX_NOTES") + ".pid", Process.GetCurrentProcess().Id.ToString()); File.WriteAllText(E("FAUX_ANNULER"), ""); Thread.Sleep(60000); }
  static int Main(string[] a) {
    Console.OutputEncoding = new UTF8Encoding(false);
    string n = E("FAUX_NOTES"), m = E("FAUX_JAVA"), c = a.Where(x => x.StartsWith("legend.game.release.")).Select(x => x.Substring(20)).FirstOrDefault() ?? "";
    if (a.Contains("--verify-only")) c = "Controle";
    File.AppendAllText(n, c + "\t" + string.Join("\t", a) + "\n");
    File.WriteAllText(n + ".dossier", Environment.CurrentDirectory); File.WriteAllText(n + ".temp", E("TEMP")); File.WriteAllText(n + ".options", E("JAVA_TOOL_OPTIONS"));
    if (c == "ReleaseExtraction") {
      if (m == "erreur") return Refus("Exception in thread \"main\" X: The program on disc 1 is not the expected French version (SCES-03044)", 1);
      Directory.CreateDirectory("files");
      if (m == "lent") { File.WriteAllText("files/1", "un"); Attendre(); return 0; }
      Console.WriteLine("10:00:00 [main] INFO : Performing leaf transformations...");
      foreach (string d in new[] { "files/SECT", "files/patches", "files/tmp" }) { Directory.CreateDirectory(d); File.WriteAllText(d + "/1", "a"); }
      if (m != "incomplet") File.WriteAllText("files/version", "5");
      File.WriteAllText("files/disc-region", "sces-03044-fr-v1");
      Console.WriteLine("\u001b[32mINFO\u001b[0m : Applied 341 script patches, skipped 12"); Console.WriteLine("\u00e9 accentu\u00e9");
    }
    if (c == "Controle" && m == "refus" || c == "ReleaseRuntime" && m == "refus") return Refus("Dart Remaster HD Beta M3-2C preflight failure: Missing or changed release file: x", 2);
    if (c == "Controle" && m == "disques") return Refus("Dart Remaster HD Beta M3-2C preflight failure: Expected 114279 extracted files, found 3.", 2);
    if (c == "FrenchScripts" && m == "corrections") return Refus("Caused by: java.io.IOException: patch", 1);
    if (c == "ReleaseRuntime") {
      Console.WriteLine("Starting game...");
      if (m == "plante") return 1;
      if (m == "partie") { Thread.Sleep(1000); File.WriteAllText(E("FAUX_ANNULER"), ""); Thread.Sleep(1000); File.WriteAllText(n + ".fini", "fini"); }
    }
    return 0;
  }
}
'@
  $depot = [IO.Path]::Combine([IO.Path]::GetTempPath(), 'lodfr-faux-java.exe')
  if (!$script:FauxJavaPret) {
    $cs = [IO.Path]::ChangeExtension($depot, '.cs')
    [IO.File]::WriteAllText($cs, $source)
    & "$env:SystemRoot\System32\WindowsPowerShell\v1.0\powershell.exe" -NoProfile -Command "Add-Type -Path '$cs' -ReferencedAssemblies System.Core -OutputAssembly '$depot' -OutputType ConsoleApplication"
    [IO.File]::Delete($cs)
    if ($LASTEXITCODE -or ![IO.File]::Exists($depot)) { throw 'Le faux Java ne se compile pas.' }
    $script:FauxJavaPret = $true
  }
  [IO.File]::Copy($depot, $Chemin, $true)
}

function Set-Panne([string]$Dossier, [string]$Panne) {
  $env:FAUX_NOTES = [IO.Path]::Combine($Dossier, 'appels.txt'); $env:FAUX_JAVA = $Panne; $env:FAUX_ANNULER = [IO.Path]::Combine($Dossier, 's.jsonl.annuler')
}
# Les classes appelées depuis le début, dans l'ordre.
function Get-Appels { if ([IO.File]::Exists($env:FAUX_NOTES)) { [IO.File]::ReadAllLines($env:FAUX_NOTES) | ForEach-Object { $_.Split("`t")[0] } } }
function Get-Arguments([string]$Classe) { return , @(([IO.File]::ReadAllLines($env:FAUX_NOTES) | Where-Object { $_.StartsWith("$Classe`t") } | Select-Object -Last 1).Split("`t") | Select-Object -Skip 1) }

# Lance Tache.ps1 dans un autre processus, comme la fenêtre.
function Invoke-Tache([string]$Dossier, [string]$Racine, [string]$Action, $Demande = $null, [string]$Launcher = [IO.Path]::GetDirectoryName($PSScriptRoot)) {
  $suivi = [IO.Path]::Combine($Dossier, 's.jsonl')
  if ([IO.File]::Exists($suivi)) { [IO.File]::Delete($suivi) }
  $arguments = @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', [IO.Path]::Combine($Launcher, 'Tache.ps1'), '-Racine', $Racine, '-Action', $Action, '-Suivi', $suivi)
  if ($null -ne $Demande) { $f = [IO.Path]::Combine($Dossier, 'demande.json'); Write-Json $f $Demande; $arguments += '-Demande', $f }
  $i = New-Object Diagnostics.ProcessStartInfo((Get-Process -Id $PID).Path)
  $i.Arguments = ($arguments | ForEach-Object { Format-Argument $_ }) -join ' '
  $i.UseShellExecute = $false; $i.CreateNoWindow = $true
  $p = [Diagnostics.Process]::Start($i); $p.WaitForExit()
  $lignes = @(if ([IO.File]::Exists($suivi)) { Lire-Suivi $suivi })
  return @{ code = $p.ExitCode; lignes = $lignes; derniere = $(if ($lignes.Count) { $lignes[-1] }) }
}
