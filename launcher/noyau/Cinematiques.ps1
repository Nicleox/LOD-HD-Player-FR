# Amélioration des cinématiques sur le PC de l'utilisateur (expérimental). Voir CONTRAT.md.
# Tout est dans cinematiques-outils/, qu'on peut effacer d'un coup. Les vidéos finies vont dans etat/videos.

$script:MemoireMinimum = 16000     # Mo : une carte de 16 Go en annonce entre 16 000 et 16 380
$script:PiloteMinimum = 570        # demandé par CUDA 12.8
$script:PlaceTravail = 10000000000 # images et plans de la plus longue vidéo
$script:PlaceParImage = 200000     # vidéo finie
$script:AttenteReprise = 15        # secondes de calme avant de reprendre la carte graphique
$script:SilenceMaximum = 900       # secondes sans avancer : la mémoire vidéo déborde et Windows rame sans rien dire

function Get-CheminsCinematiques($Chemins) {
  $o = [IO.Path]::Combine($Chemins.Racine, 'cinematiques-outils')
  $c = @{ Outils = $o; Scripts = [IO.Path]::Combine($Chemins.Launcher, 'cinematiques'); Videos = [IO.Path]::Combine($Chemins.Etat, 'videos') }
  foreach ($nom in 'uv', 'python', 'paquets', 'seedvr2', 'modeles', 'roues', 'miroir', 'cache', 'tmp', 'travail') { $c[$nom] = [IO.Path]::Combine($o, $nom) }
  $c.Marque = [IO.Path]::Combine($o, 'pret.json')
  $c.Mesure = [IO.Path]::Combine($o, 'mesure.json')
  return $c
}

function Read-ListeCinematiques($C) { return , @(Read-Json ([IO.Path]::Combine($C.Scripts, 'liste.json')) | ForEach-Object { $_ }) }
function Read-OutilsCinematiques($C) { return Read-Json ([IO.Path]::Combine($C.Scripts, 'outils.json')) }

# ---- Programmes extérieurs ----

function Format-Argument([string]$Texte) {
  if ($Texte -and $Texte -notmatch '[\s"]') { return $Texte }
  return '"' + (($Texte -replace '(\\*)"', '$1$1\"') -replace '(\\+)$', '$1$1') + '"'
}

function Start-Outil([string[]]$Commande, [string]$Dossier, $Environnement = @{}) {
  $i = New-Object Diagnostics.ProcessStartInfo
  $i.FileName = $Commande[0]
  $i.Arguments = @($Commande | Select-Object -Skip 1 | ForEach-Object { Format-Argument $_ }) -join ' '
  $i.WorkingDirectory = $Dossier
  $i.UseShellExecute = $false
  $i.CreateNoWindow = $true
  $i.RedirectStandardInput = $true
  $i.RedirectStandardOutput = $true
  $i.RedirectStandardError = $true
  $i.StandardOutputEncoding = $script:Utf8
  $i.StandardErrorEncoding = $script:Utf8
  # Les réglages de l'utilisateur pour ses propres outils ne doivent rien changer ici.
  foreach ($nom in @($i.EnvironmentVariables.Keys)) {
    if ($nom -match '^(?i:UV_.*|PIP_.*|PYTHON.*|CUDA_.*|JAVA_TOOL_OPTIONS|_JAVA_OPTIONS|JDK_JAVA_OPTIONS|CLASSPATH)$') { $i.EnvironmentVariables.Remove($nom) }
  }
  foreach ($nom in $Environnement.Keys) { $i.EnvironmentVariables[$nom] = [string]$Environnement[$nom] }
  $p = [Diagnostics.Process]::Start($i)
  $p.StandardInput.Close()
  return @{ P = $p; Sortie = $p.StandardOutput.ReadToEndAsync(); Erreur = $p.StandardError.ReadToEndAsync() }
}

# Arrête un programme et tout ce qu'il a lancé.
function Stop-Arbre($Processus) {
  if ($Processus.HasExited) { return }
  try {
    if ($PSVersionTable.PSVersion.Major -ge 6) { $Processus.Kill($true) }
    else {
      $t = Start-Outil @([IO.Path]::Combine([Environment]::SystemDirectory, 'taskkill.exe'), '/PID', [string]$Processus.Id, '/T', '/F') ([Environment]::SystemDirectory)
      [void]$t.P.WaitForExit(10000)
      if (!$Processus.WaitForExit(2000)) { $Processus.Kill() }
    }
  } catch { if (!$Processus.HasExited) { throw } }
  [void]$Processus.WaitForExit(10000)
}

# Lance un programme sans fenêtre et attend sa fin. $Tour est appelé chaque seconde avec la durée écoulée : s'il rend un texte, le programme est arrêté et ce texte est le motif.
function Invoke-Outil([string[]]$Commande, [string]$Dossier, [string]$Journal, $Environnement = @{}, [scriptblock]$Tour = $null) {
  $outil = Start-Outil $Commande $Dossier $Environnement
  $duree = [Diagnostics.Stopwatch]::StartNew()
  $motif = $null
  try {
    while (!$outil.P.WaitForExit(1000)) {
      Test-Annulation
      if ($Tour) { $motif = & $Tour $duree.Elapsed.TotalSeconds; if ($motif) { break } }
    }
  } finally {
    Stop-Arbre $outil.P
    [void][Threading.Tasks.Task]::WaitAll([Threading.Tasks.Task[]]@($outil.Sortie, $outil.Erreur), 5000)
    $texte = ''
    foreach ($t in $outil.Sortie, $outil.Erreur) { if ($t.IsCompleted) { $texte += $t.Result } }
    if ($texte) {
      New-Dossier ([IO.Path]::GetDirectoryName($Journal))
      [IO.File]::AppendAllText($Journal, "== $([DateTime]::Now.ToString('s')) $([IO.Path]::GetFileName($Commande[0]))`r`n$texte`r`n", $script:Utf8)
    }
  }
  $code = if ($motif) { -1 } else { $outil.P.ExitCode }
  return @{ Code = $code; Motif = $motif; Secondes = $duree.Elapsed.TotalSeconds }
}

# ---- Ce que ce PC permet ----

function Get-CommandeNvidia {
  $f = [IO.Path]::Combine([Environment]::SystemDirectory, 'nvidia-smi.exe')
  if ([IO.File]::Exists($f)) { return , @($f) }
  return , @()
}

# Les cartes NVIDIA : numero, nom, memoire (Mo), pilote. Une carte en veille met plus d'une seconde à répondre : passé le délai, le registre suffit.
function Get-CartesNvidia([int]$Delai) {
  $commande = Get-CommandeNvidia
  if (!$commande.Count) { return , @() }
  $outil = Start-Outil ($commande + @('--query-gpu=index,memory.total,driver_version,name', '--format=csv,noheader,nounits')) ([IO.Path]::GetTempPath())
  if ($outil.P.WaitForExit($Delai)) {
    $cartes = @($outil.Sortie.Result -split "`n" | Where-Object { $_ -match '^\s*(\d+),\s*(\d+),\s*(\d+\.\d+)[\d.]*,\s*(.+?)\s*$' } | ForEach-Object {
      @{ numero = [int]$Matches[1]; memoire = [long]$Matches[2]; pilote = [double]::Parse($Matches[3], [Globalization.CultureInfo]::InvariantCulture); nom = $Matches[4] }
    })
    if ($cartes.Count) { return , $cartes }
  } else { Stop-Arbre $outil.P }
  return , (Get-CartesRegistre)
}

function Get-CartesRegistre {
  $cle = 'HKLM:\SYSTEM\CurrentControlSet\Control\Class\{4d36e968-e325-11ce-bfc1-08002be10318}'
  $cartes = @()
  foreach ($k in @(Get-ChildItem -Path $cle -ErrorAction SilentlyContinue | Where-Object { $_.PSChildName -match '^\d{4}$' })) {
    $v = Get-ItemProperty -LiteralPath $k.PSPath -ErrorAction SilentlyContinue
    $memoire = Get-Champ $v 'HardwareInformation.qwMemorySize'
    if ((Get-Champ $v 'ProviderName') -ne 'NVIDIA' -or !$memoire) { continue }
    # 32.0.15.9597 est le pilote 595.97
    $chiffres = ([string](Get-Champ $v 'DriverVersion' '')).Replace('.', '')
    $pilote = if ($chiffres.Length -ge 5) { [int]$chiffres.Substring($chiffres.Length - 5) / 100 } else { 0 }
    $cartes += @{ numero = 0; memoire = [long]($memoire / 1MB); pilote = $pilote; nom = [string](Get-Champ $v 'DriverDesc' 'NVIDIA') }
  }
  return , $cartes
}

# torch en a besoin, et Windows ne l'a pas toujours.
function Test-VisualC {
  if ([Environment]::OSVersion.Platform -ne 'Win32NT') { return $true }
  foreach ($f in 'msvcp140.dll', 'vcruntime140.dll', 'vcruntime140_1.dll') { if (![IO.File]::Exists([IO.Path]::Combine([Environment]::SystemDirectory, $f))) { return $false } }
  return $true
}

function Get-PlaceLibre([string]$Chemin) { return (New-Object IO.DriveInfo([IO.Path]::GetPathRoot([IO.Path]::GetFullPath($Chemin)))).AvailableFreeSpace }

function Get-TailleOutils($Outils) {
  $t = @{ Telecharge = [long]0; Installe = [long]$Outils.installe.paquets + 150000000 }
  foreach ($f in @($Outils.uv) + @($Outils.python) + @($Outils.seedvr2) + @($Outils.paquets)) { $t.Telecharge += [long]$f.octets }
  foreach ($m in @($Outils.modeles)) { $t.Telecharge += [long]$m.octets; $t.Installe += [long]$m.octets }
  return $t
}

function Test-OutilsPrets($C) {
  if ((Get-Champ (Read-Json $C.Marque) 'outils') -cne (Get-Empreinte ([IO.Path]::Combine($C.Scripts, 'outils.json')))) { return $false }
  # Sans lui, rien d'autre ne sera pris à sa place : on réinstalle.
  $binaires = Join-Sur $C.paquets 'imageio_ffmpeg/binaries'
  if (![IO.Directory]::Exists($binaires)) { return $false }
  $ffmpeg = @([IO.Directory]::GetFiles($binaires, 'ffmpeg-*') | Where-Object { (New-Object IO.FileInfo($_)).Length })
  if ($ffmpeg.Count -ne 1) { return $false }
  Stop-SiLien $ffmpeg[0]
  foreach ($m in @((Read-OutilsCinematiques $C).modeles)) {
    $f = New-Object IO.FileInfo([IO.Path]::Combine($C.modeles, $m.nom))
    if (!$f.Exists -or $f.Length -ne $m.octets) { return $false }
  }
  return $true
}

function Get-U32Grand([byte[]]$Octets, [int]$Place) { return [BitConverter]::ToUInt32([byte[]]($Octets[$Place + 3], $Octets[$Place + 2], $Octets[$Place + 1], $Octets[$Place]), 0) }

# Les boîtes d'un fichier MP4 entre deux positions. Une boîte qui dépasse trahit un fichier coupé.
function Read-BoitesMp4($Flux, [long]$Debut, [long]$Fin) {
  $o = New-Object byte[] 16
  while ($Debut -lt $Fin) {
    $Flux.Position = $Debut
    if ($Flux.Read($o, 0, 16) -lt 8) { throw (New-Object IO.InvalidDataException) }
    $tete = 8
    $taille = [long](Get-U32Grand $o 0)
    if ($taille -eq 1) { $tete = 16; $taille = [long](Get-U32Grand $o 8) * 4294967296 + (Get-U32Grand $o 12) }
    if ($taille -lt $tete -or $Debut + $taille -gt $Fin) { throw (New-Object IO.InvalidDataException) }
    @{ Type = [Text.Encoding]::ASCII.GetString($o, 4, 4); Debut = $Debut + $tete; Fin = $Debut + $taille }
    $Debut += $taille
  }
}

# Le nombre d'images d'une vidéo entière, ou 0 si elle est vide, coupée ou illisible. Ne lit que la table des matières : quelques millisecondes.
function Get-ImagesVideo([string]$Fichier) {
  $flux = $null
  try {
    $flux = New-Object IO.FileStream($Fichier, [IO.FileMode]::Open, [IO.FileAccess]::Read, ([IO.FileShare]::ReadWrite -bor [IO.FileShare]::Delete))
    $boites = @(Read-BoitesMp4 $flux 0 $flux.Length)
    if (!@($boites | Where-Object { $_.Type -ceq 'mdat' }).Count) { return 0 }
    # Une coupure de courant laisse parfois un fichier de la bonne taille, fini par des zéros.
    $o = New-Object byte[] 64
    [void]$flux.Seek(-64, [IO.SeekOrigin]::End)
    [void]$flux.Read($o, 0, 64)
    if (!@($o | Where-Object { $_ }).Count) { return 0 }
    foreach ($nom in 'moov', 'trak', 'mdia', 'minf', 'stbl', 'stsz') {
      $b = @($boites | Where-Object { $_.Type -ceq $nom })
      if (!$b.Count) { return 0 }
      if ($nom -cne 'stsz') { $boites = @(Read-BoitesMp4 $flux $b[0].Debut $b[0].Fin) }
    }
    $flux.Position = $b[0].Debut + 8
    if ($flux.Read($o, 0, 4) -ne 4) { return 0 }
    return [int](Get-U32Grand $o 0)
  } catch { return 0 }
  finally { if ($flux) { $flux.Dispose() } }
}

# images.json, à côté des vidéos, garde le nombre d'images lu sur les disques du joueur. Sans lui, le nombre prévu par la liste sert.
function Read-ComptesVideos($C) {
  $comptes = [ordered]@{}
  $lu = Read-JsonTolerant ([IO.Path]::Combine($C.Videos, 'images.json'))
  if ($lu) { foreach ($p in $lu.PSObject.Properties) { $comptes[$p.Name] = $p.Value } }
  return $comptes
}
function Write-CompteVideo($C, [string]$Nom, [int]$Images) {
  $comptes = Read-ComptesVideos $C
  $comptes[$Nom] = $Images
  Write-Json ([IO.Path]::Combine($C.Videos, 'images.json')) $comptes
}

# Entière : 6 images pour 5 du disque, ou autant. Les disques européens mélangent des images voisines pour passer de 15 à 12,5 par seconde.
# Une vidéo rendue sans ces doubles (nettoyer.py) en a donc plus, et le jeu la lit à sa vraie vitesse (FmvTiming.unmixedPictures).
function Test-VideoEntiere([string]$Fichier, [int]$Attendues) {
  if ($Attendues -le 0 -or ![IO.File]::Exists($Fichier)) { return $false }
  $n = Get-ImagesVideo $Fichier
  return $n -eq $Attendues -or $n -eq [Math]::Floor($Attendues * 6 / 5)
}

# Une vidéo est faite si elle est entière et a toutes ses images.
function Get-VideosFaites($C) {
  $comptes = Read-ComptesVideos $C
  $faites = foreach ($v in (Read-ListeCinematiques $C)) {
    $f = [IO.Path]::Combine($C.Videos, $v.nom + '.mp4')
    $attendues = if ($comptes.Contains($v.nom)) { $comptes[$v.nom] } else { $v.images }
    if (Test-VideoEntiere $f $attendues) { $v.nom }
  }
  return , @($faites | Where-Object { $_ })
}

function Get-PossibiliteCinematiques($Chemins, [int]$Delai) {
  $c = Get-CheminsCinematiques $Chemins
  $non = { param($raison) return @{ ok = $false; raison = $raison; carte = $null } }
  $cartes = @((Get-CartesNvidia $Delai) | Sort-Object { $_.memoire } -Descending)
  if (!$cartes.Count) { return & $non 'Il faut une carte graphique NVIDIA avec au moins 16 Go de mémoire.' }
  $carte = $cartes[0]
  if ($carte.memoire -lt $script:MemoireMinimum) {
    return & $non ("Ta carte {0} a {1} Go de mémoire, et il en faut 16. Les cartes plus petites n'ont pas été essayées, elles sont donc refusées dans cette version bêta." -f $carte.nom, [Math]::Round($carte.memoire / 1024))
  }
  if ($carte.pilote -lt $script:PiloteMinimum) { return & $non "Le pilote de ta carte NVIDIA est trop ancien. Installe la version $($script:PiloteMinimum) ou une plus récente." }
  if (!(Test-VisualC)) { return & $non 'Il manque « Microsoft Visual C++ Redistributable x64 ». Installe-le depuis le site de Microsoft, puis recommence.' }
  $liste = Read-ListeCinematiques $c
  foreach ($v in $liste) {
    if (![IO.File]::Exists([IO.Path]::Combine($Chemins.Fichiers, 'STR', $v.nom + '.IKI'))) { return & $non 'Installe d''abord le jeu avec tes 4 disques.' }
  }
  $faites = Get-VideosFaites $c
  $images = 0
  foreach ($v in $liste) { if ($faites -notcontains $v.nom) { $images += $v.rendues } }
  if ($images) {
    $place = $script:PlaceTravail + $images * $script:PlaceParImage
    if (!(Test-OutilsPrets $c)) { $place += (Get-TailleOutils (Read-OutilsCinematiques $c)).Installe }
    $libre = Get-PlaceLibre $Chemins.Racine
    if ($libre -lt $place) { return & $non ("Il faut {0:N0} Go libres sur ce disque, il en reste {1:N0}." -f [Math]::Ceiling($place / 1e9), [Math]::Floor($libre / 1e9)) }
  }
  return @{ ok = $true; raison = ''; carte = $carte }
}

function Get-EtatCinematiques($Chemins) {
  $c = Get-CheminsCinematiques $Chemins
  $p = Get-PossibiliteCinematiques $Chemins 300
  $prets = Test-OutilsPrets $c
  $octets = if ($prets) { [long]0 } else { (Get-TailleOutils (Read-OutilsCinematiques $c)).Telecharge }
  $faites = Get-VideosFaites $c
  return [ordered]@{ videos = $faites; possible = [ordered]@{ ok = $p.ok; raison = $p.raison }; outils = $prets; aTelecharger = $octets; pretes = Get-VideosPretes $Chemins $c $faites }
}

# ---- Installation des outils ----

function Get-CheminPython($C, $Outils) { return [IO.Path]::Combine($C.python, "cpython-$($Outils.python.version)-windows-x86_64-none", 'python.exe') }
function Get-CommandeUv($C) { return , @([IO.Path]::Combine($C.uv, 'uv.exe')) }

# -I : ni variables PYTHON*, ni paquets de l'utilisateur.
function Get-CommandePython($C) { return , @((Get-CheminPython $C (Read-OutilsCinematiques $C)), '-I', '-X', 'utf8', [IO.Path]::Combine($C.Scripts, 'ameliorer.py')) }

function Receive-Outil($Chemins, [string]$Dossier, $Fichier, [string]$Id) {
  $ici = $Chemins.Clone()
  $ici.Telechargements = $Dossier
  return Receive-Fichier $ici $Fichier $Id
}

function Initialize-Cinematiques($Chemins) {
  $c = Get-CheminsCinematiques $Chemins
  if (Test-OutilsPrets $c) { return @{ ok = $true } }
  $p = Get-PossibiliteCinematiques $Chemins 20000
  if (!$p.ok) { Stop-Tache 'cinematiques-impossible' $p.raison }
  $o = Read-OutilsCinematiques $c
  if ($c.paquets.Length + 1 + $o.installe.cheminLePlusLong -gt 250) {
    Stop-Tache 'chemin-long' 'Le dossier du jeu a un nom trop long pour ces outils.' 'Déplace-le plus près du début du disque, par exemple dans C:\Jeux, puis recommence.'
  }
  $journal = [IO.Path]::Combine($Chemins.Journaux, 'cinematiques-outils.log')
  $tailles = Get-TailleOutils $o
  Write-Suivi 'info' @{ texte = ("{0:N1} Go à télécharger, {1:N1} Go une fois installés. Tout est dans le dossier cinematiques-outils, que tu peux effacer quand tu as fini." -f ($tailles.Telecharge / 1e9), ($tailles.Installe / 1e9)) }

  Write-Etape 'cinematiques-telecharger' 'Téléchargement de l''outil' 1 4
  $miroir = Join-Sur $c.miroir $o.python.dossier
  $zipUv = Receive-Outil $Chemins $c.miroir $o.uv 'cinematiques-telecharger'
  $zipSeedvr2 = Receive-Outil $Chemins $c.miroir $o.seedvr2 'cinematiques-telecharger'
  [void](Receive-Outil $Chemins $miroir $o.python 'cinematiques-telecharger')
  foreach ($f in @($o.paquets)) { [void](Receive-Outil $Chemins $c.roues $f 'cinematiques-telecharger') }

  Write-Etape 'cinematiques-installer' 'Installation de l''outil' 2 4
  foreach ($nom in 'uv', 'python', 'paquets', 'seedvr2', 'cache', 'tmp') { Remove-DossierSur $Chemins.Racine "cinematiques-outils/$nom" }
  New-Dossier $c.tmp
  Expand-Archive2 $zipUv $c.uv { param($n) if ($n -ceq 'uv.exe') { $n } } 'cinematiques-installer'
  $debut = $o.seedvr2.racine + '/'
  Expand-Archive2 $zipSeedvr2 $c.seedvr2 { param($n) if ($n.StartsWith($debut) -and $n -notmatch '^[^/]+/(docs|example_workflows|\.github)/') { $n.Substring($debut.Length) } } 'cinematiques-installer'
  # Tout vient des fichiers déjà contrôlés : uv n'a pas le droit d'aller en ligne, de compiler, ni d'écrire ailleurs que dans ce dossier.
  $environnement = @{
    UV_CACHE_DIR = $c.cache; UV_NO_CONFIG = '1'; UV_OFFLINE = '1'; UV_PYTHON_INSTALL_REGISTRY = '0'; UV_PYTHON_INSTALL_BIN = '0'
    UV_PYTHON_INSTALL_MIRROR = (New-Object Uri($c.miroir)).AbsoluteUri; TEMP = $c.tmp; TMP = $c.tmp
  }
  $commandes = @(
    @('python', 'install', "cpython-$($o.python.version)-windows-x86_64-none", '--install-dir', 'python'),
    @('pip', 'sync', [IO.Path]::Combine($c.Scripts, 'dependances.txt'), '--python', (Get-CheminPython $c $o), '--target', 'paquets', '--require-hashes', '--no-build', '--no-index', '--find-links', 'roues')
  )
  foreach ($arguments in $commandes) {
    if ((Invoke-Outil ((Get-CommandeUv $c) + $arguments) $c.Outils $journal $environnement).Code) {
      Stop-Tache 'cinematiques-installation' 'L''installation de l''outil a échoué.' "Recommence. Si l'erreur revient, le détail est dans $journal"
    }
  }

  Write-Etape 'cinematiques-controler' 'Essai de la carte graphique' 3 4
  if ((Invoke-Outil ((Get-CommandePython $c) + @('controle', '--outils', $c.Outils, '--parent', [string]$PID)) $c.Outils $journal (Get-EnvironnementCarte $p.carte)).Code) {
    Stop-Tache 'cinematiques-carte' 'L''outil est installé, mais il n''arrive pas à se servir de ta carte graphique.' "Mets à jour le pilote NVIDIA, redémarre le PC, puis recommence. Le détail est dans $journal"
  }

  Write-Etape 'cinematiques-modele' 'Téléchargement du modèle' 4 4
  foreach ($m in @($o.modeles)) { [void](Receive-Outil $Chemins $c.modeles $m 'cinematiques-modele') }
  Write-Json $c.Marque @{ outils = (Get-Empreinte ([IO.Path]::Combine($c.Scripts, 'outils.json'))) }
  foreach ($nom in 'roues', 'miroir', 'cache') { Remove-DossierSur $Chemins.Racine "cinematiques-outils/$nom" }
  return @{ ok = $true }
}

# ---- Pauses ----

function Test-JeuOuvert($Chemins) {
  $dossier = $Chemins.Java + [IO.Path]::DirectorySeparatorChar
  foreach ($p in @(Get-Process -Name 'java', 'javaw' -ErrorAction SilentlyContinue)) {
    $f = try { $p.Path } catch { $null }
    if ($f -and $f.StartsWith($dossier, [StringComparison]::OrdinalIgnoreCase)) { return $true }
  }
  return $false
}

function Test-SurBatterie {
  if ([Environment]::OSVersion.Platform -ne 'Win32NT') { return $false }
  Add-Type -AssemblyName System.Windows.Forms
  return [Windows.Forms.SystemInformation]::PowerStatus.PowerLineStatus -eq 'Offline'
}

function Get-RaisonPause($Chemins) {
  if (Test-JeuOuvert $Chemins) { return 'En pause pendant que tu joues.' }
  if (Test-SurBatterie) { return 'En pause : le PC est sur batterie. Branche-le pour continuer.' }
  return $null
}

function Wait-Libre($Chemins) {
  $raison = Get-RaisonPause $Chemins
  if (!$raison) { return }
  Write-Suivi 'info' @{ texte = $raison }
  $calme = 0
  while ($calme -lt $script:AttenteReprise) {
    Test-Annulation
    Start-Sleep -Seconds 1
    $nouvelle = Get-RaisonPause $Chemins
    if ($nouvelle) { $calme = 0; if ($nouvelle -ne $raison) { $raison = $nouvelle; Write-Suivi 'info' @{ texte = $raison } } } else { $calme++ }
  }
  Write-Suivi 'info' @{ texte = 'Le calcul reprend.' }
}

# Comme Invoke-Outil, mais rend la carte graphique dès que le jeu s'ouvre ou que le PC passe sur batterie, et recommence ensuite.
function Invoke-Calcul($Chemins, [string[]]$Commande, [string]$Dossier, [string]$Journal, $Environnement, [scriptblock]$Suivre = $null) {
  while ($true) {
    Wait-Libre $Chemins
    $r = Invoke-Outil $Commande $Dossier $Journal $Environnement { param($secondes) if (Get-RaisonPause $Chemins) { return 'pause' }; if ($Suivre) { & $Suivre $secondes } }
    if ($r.Motif -ne 'pause') { return $r }
  }
}

# ---- Avancement ----

# Le calcul avance par groupes de 45 images, dont 4 communes avec le précédent. Un plan de 12 images coûte autant qu'un plan de 45 :
# le temps restant se compte en groupes, pas en images. Même découpage que dans ameliorer.py.
function Get-Groupes([int]$Images) {
  if ($Images -le 250) { return 1 + [int][Math]::Ceiling([Math]::Max(0, $Images - 45) / 41) }
  $n = 0
  for ($fait = 0; $fait -lt $Images; $fait += 164) {
    $morceau = [Math]::Min(164, $Images - $fait)
    if ($fait) { $morceau += 4 }
    $n += 1 + [int][Math]::Ceiling([Math]::Max(0, $morceau - 45) / 41)
  }
  return $n
}

function Write-Avance($Avance, [int]$Images = 0, [int]$Groupes = 0, [double]$Fraction = 0, [double]$Secondes = 0) {
  $parGroupe = 0
  if ($Avance.Groupes -gt 0) { $parGroupe = $Avance.Secondes / $Avance.Groupes }
  elseif ($Fraction -ge 0.15) { $parGroupe = $Secondes / ($Fraction * $Groupes) }
  $reste = if ($parGroupe -gt 0) { [long](($Avance.GroupesRestants - $Fraction * $Groupes) * $parGroupe) } else { $null }
  $debit = if ($parGroupe -gt 0 -and $Avance.GroupesTotal -gt 0) { [Math]::Round($Avance.Total / $Avance.GroupesTotal / $parGroupe, 2) } else { 0 }
  Write-Suivi 'progres' ([ordered]@{ id = 'cinematiques'; fait = $Avance.Fait + [long][Math]::Floor($Fraction * $Images); total = $Avance.Total; unite = 'elements'; debit = $debit; reste = $reste })
}

# ---- Traitement ----

function Get-EnvironnementCarte($Carte) { return @{ CUDA_DEVICE_ORDER = 'PCI_BUS_ID'; CUDA_VISIBLE_DEVICES = [string]$Carte.numero } }

# Chemins relatifs au dossier de travail : java.exe lit mal les noms que la page de code de Windows n'a pas.
function Get-CommandeExport($Chemins, [string]$Nom) {
  $v = (Read-Json $Chemins.Installation).versions
  $java = Get-CheminJava $Chemins $v.java
  # Ces deux-là sont relatifs dans la commande, mais leur numéro est contrôlé pareil.
  foreach ($id in 'moteur', 'hd') { [void](Get-DossierVersion $Chemins $id $v.$id) }
  $classes = "../../../moteur/$($v.moteur)/lod-fr.jar" + [IO.Path]::PathSeparator + "../../../hd/$($v.hd)/runtime/lib/*"
  return , @($java, '-Xmx2g', '-cp', $classes, 'legend.game.fmv.VideoExport', "../../../disques/files/STR/$Nom.IKI", 'images.rgba')
}

function Test-ImagesExportees([string]$Dossier) {
  $infos = Read-JsonTolerant ([IO.Path]::Combine($Dossier, 'images.rgba.json'))
  $f = New-Object IO.FileInfo([IO.Path]::Combine($Dossier, 'images.rgba'))
  return $infos -and $f.Exists -and $f.Length -eq [long]$infos.width * $infos.height * $infos.frames * 4
}

function Invoke-Plan($Chemins, $C, [string]$Dossier, [string]$Journal, $Environnement, $Plan, [int]$Numero, $Avance) {
  $images = $Plan.fin - $Plan.debut
  $groupes = Get-Groupes $images
  $fini = [IO.Path]::Combine($Dossier, ('{0:000}.mkv' -f $Numero))
  if (![IO.File]::Exists($fini)) {
    $suivi = [IO.Path]::Combine($Dossier, 'avancement.txt')
    for ($essai = 1; ; $essai++) {
      [IO.File]::Delete($suivi)
      $etat = @{ Lignes = -1; Depuis = 0 }
      $suivre = {
        param($secondes)
        $lignes = @(if ([IO.File]::Exists($suivi)) { ([IO.File]::ReadAllText($suivi) -split "`n") | Where-Object { $_ } })
        # Moins de temps qu'avant : le calcul est reparti du début après une pause.
        if ($lignes.Count -ne $etat.Lignes -or $secondes -lt $etat.Depuis) {
          $etat.Lignes = $lignes.Count
          $etat.Depuis = $secondes
          $fraction = if ($lignes.Count) { [double]::Parse($lignes[-1], [Globalization.CultureInfo]::InvariantCulture) } else { 0 }
          Write-Avance $Avance $images $groupes $fraction $secondes
        } elseif ($secondes - $etat.Depuis -gt $script:SilenceMaximum) { return 'bloque' }
      }
      try {
        $r = Invoke-Calcul $Chemins ((Get-CommandePython $C) + @('plan', $Dossier, [string]$Numero, '--outils', $C.Outils, '--parent', [string]$PID)) $Dossier $Journal $Environnement $suivre
      } finally {
        foreach ($reste in '.images', '.source.rgb', '.source.mkv', '.part.mkv', '.txt') { Remove-Item -LiteralPath ([IO.Path]::Combine($Dossier, ('{0:000}' -f $Numero) + $reste)) -Recurse -Force -ErrorAction SilentlyContinue }
      }
      if (!$r.Code -and [IO.File]::Exists($fini)) { break }
      if ($essai -ge 3) { throw (New-Object InvalidOperationException("Le plan $($Numero + 1) n'a pas pu être amélioré.")) }
    }
    $Avance.Secondes += $r.Secondes
    $Avance.Groupes += $groupes
    Write-Json $C.Mesure @{ secondes = $Avance.Secondes; groupes = $Avance.Groupes }
  }
  $Avance.Fait += $images
  $Avance.GroupesRestants -= $groupes
  Write-Avance $Avance
}

function Invoke-Cinematique($Chemins, $C, $Video, $Environnement, $Avance) {
  $dossier = [IO.Path]::Combine($C.travail, $Video.nom)
  $journal = [IO.Path]::Combine($Chemins.Journaux, "cinematiques-$($Video.nom).log")
  New-Dossier $dossier
  Assert-Espace $Chemins.Racine 5000000000
  if (!(Test-ImagesExportees $dossier)) {
    Wait-Libre $Chemins
    $r = Invoke-Outil (Get-CommandeExport $Chemins $Video.nom) $dossier $journal
    if ($r.Code -or !(Test-ImagesExportees $dossier)) { throw (New-Object InvalidOperationException('La vidéo du disque n''a pas pu être lue.')) }
  }
  $attendues = [int](Read-Json ([IO.Path]::Combine($dossier, 'images.rgba.json'))).frames
  $final = [IO.Path]::Combine($C.Videos, $Video.nom + '.mp4')
  if (Test-VideoEntiere $final $attendues) {
    # Elle était bonne : ces disques n'ont pas le nombre d'images prévu par la liste.
    Write-CompteVideo $C $Video.nom $attendues
    Remove-DossierSur $Chemins.Racine "cinematiques-outils/travail/$($Video.nom)"
    return
  }
  $description = [IO.Path]::Combine($dossier, 'video.json')
  $v = Read-JsonTolerant $description
  if ((Get-Champ $v 'disque') -ne $attendues -or !@(Get-Champ $v 'plans' | Where-Object { $_ }).Count) {
    $r = Invoke-Calcul $Chemins ((Get-CommandePython $C) + @('plans', $dossier, '--outils', $C.Outils, '--parent', [string]$PID)) $dossier $journal @{}
    if ($r.Code) { throw (New-Object InvalidOperationException('La vidéo n''a pas pu être découpée.')) }
  }
  $v = Read-Json $description
  $plans = @($v.plans)
  if ([IO.Directory]::GetFiles($dossier, '???.mkv').Length) {
    Write-Suivi 'info' @{ texte = 'Contrôle de ce qui est déjà fait.' }
    $r = Invoke-Calcul $Chemins ((Get-CommandePython $C) + @('verifier', $dossier, '--outils', $C.Outils, '--parent', [string]$PID)) $dossier $journal @{}
    if ($r.Code) { throw (New-Object InvalidOperationException('Les plans déjà faits n''ont pas pu être contrôlés.')) }
  }
  # La liste donne des nombres prévus, pas forcément ceux de ces disques.
  $groupes = 0
  foreach ($p in $plans) { $groupes += Get-Groupes ($p.fin - $p.debut) }
  $Avance.Total += $v.images - $Video.rendues
  $Avance.GroupesTotal += $groupes - $Video.groupes
  $Avance.GroupesRestants += $groupes - $Video.groupes
  for ($n = 0; $n -lt $plans.Count; $n++) { Invoke-Plan $Chemins $C $dossier $journal $Environnement $plans[$n] $n $Avance }

  $r = Invoke-Calcul $Chemins ((Get-CommandePython $C) + @('assembler', $dossier, '--outils', $C.Outils, '--parent', [string]$PID)) $dossier $journal @{}
  if ($r.Code) { throw (New-Object InvalidOperationException('Les plans n''ont pas pu être réunis.')) }
  $obtenues = Get-Champ (Read-Json ([IO.Path]::Combine($dossier, 'video.mp4.json'))) 'images'
  if ($obtenues -ne $v.images) { throw (New-Object InvalidOperationException("La vidéo finie a $obtenues images au lieu de $($v.images).")) }
  Install-Video $C $Video ([IO.Path]::Combine($dossier, 'video.mp4')) $attendues
  Remove-DossierSur $Chemins.Racine "cinematiques-outils/travail/$($Video.nom)"
}

# Met dans le jeu une vidéo déjà contrôlée. $Attendues : son nombre d'images sur le disque. Un fichier qui serait déjà là n'est jamais perdu.
function Install-Video($C, $Video, [string]$Source, [int]$Attendues) {
  New-Dossier $C.Videos
  $final = [IO.Path]::Combine($C.Videos, $Video.nom + '.mp4')
  $partiel = $final + '.partiel'
  if ([IO.File]::Exists($partiel)) { [IO.File]::Delete($partiel) }
  Invoke-Patient { [IO.File]::Move($Source, $partiel) }
  if ([IO.File]::Exists($final)) {
    if (!(New-Object IO.FileInfo($final)).Length) { [IO.File]::Delete($final) }
    else {
      # Coupée, ou faite par le joueur : pas à nous d'en décider.
      $garde = "$($Video.nom).avant-$([DateTime]::Now.ToString('yyyyMMdd-HHmmss', [Globalization.CultureInfo]::InvariantCulture)).mp4"
      Invoke-Patient { [IO.File]::Move($final, [IO.Path]::Combine($C.Videos, $garde)) }
      Write-Suivi 'attention' @{ texte = "$($Video.titre) : la vidéo qui était là n'avait pas toutes ses images. Elle est gardée sous le nom $garde, dans etat\videos." }
    }
  }
  Write-CompteVideo $C $Video.nom $Attendues
  Invoke-Patient { [IO.File]::Move($partiel, $final) }
}

# Sépare les vidéos demandées en déjà faites et à faire, dans l'ordre du jeu. Sans demande, toutes.
function Read-DemandeVideos($C, $Demande) {
  $liste = Read-ListeCinematiques $C
  $noms = @(if ($null -eq $Demande) { $liste | ForEach-Object { $_.nom } } else { Get-Champ $Demande 'videos' | Where-Object { $_ } })
  foreach ($nom in $noms) { if (@($liste | Where-Object { $_.nom -ceq $nom }).Count -ne 1) { Stop-Tache 'cinematique-inconnue' "Cinématique inconnue : $nom" } }
  $dejaLa = Get-VideosFaites $C
  $demandees = @($liste | Where-Object { $noms -ccontains $_.nom })
  return @{ Faites = @($demandees | Where-Object { $dejaLa -ccontains $_.nom } | ForEach-Object { $_.nom }); AFaire = @($demandees | Where-Object { $dejaLa -cnotcontains $_.nom }) }
}

# Une vidéo déjà faite n'est pas refaite.
function Invoke-Cinematiques($Chemins, $Demande) {
  $c = Get-CheminsCinematiques $Chemins
  $tri = Read-DemandeVideos $c $Demande
  $faites = New-Object System.Collections.ArrayList; $faites.AddRange($tri.Faites)
  $echecs = New-Object System.Collections.ArrayList
  $aFaire = $tri.AFaire
  if ($aFaire.Count) {
    $p = Get-PossibiliteCinematiques $Chemins 20000
    if (!$p.ok) { Stop-Tache 'cinematiques-impossible' $p.raison }
    [void](Initialize-Cinematiques $Chemins)
    $environnement = Get-EnvironnementCarte $p.carte
    $mesure = Read-Json $c.Mesure
    $avance = @{ Fait = [long]0; Total = [long]0; GroupesRestants = 0; GroupesTotal = 0; Secondes = [double](Get-Champ $mesure 'secondes' 0); Groupes = [int](Get-Champ $mesure 'groupes' 0) }
    foreach ($v in $aFaire) { $avance.Total += $v.rendues; $avance.GroupesTotal += $v.groupes }
    $avance.GroupesRestants = $avance.GroupesTotal
    for ($n = 0; $n -lt $aFaire.Count; $n++) {
      $v = $aFaire[$n]
      Write-Etape 'cinematiques' $v.titre ($n + 1) $aFaire.Count
      Write-Avance $avance
      try {
        Invoke-Cinematique $Chemins $c $v $environnement $avance
        [void]$faites.Add($v.nom)
      } catch [OperationCanceledException] { throw }
      catch {
        # Une vidéo ratée garde l'originale dans le jeu. Les autres continuent.
        [void]$echecs.Add([ordered]@{ nom = $v.nom; texte = $_.Exception.Message })
        Write-Suivi 'attention' @{ texte = "$($v.titre) : $($_.Exception.Message) Le jeu garde l'originale." }
      }
      if ($faites -ccontains $v.nom) { Write-Suivi 'video' @{ nom = $v.nom } }
      # Ce qui reste après celle-ci, qu'elle soit finie ou ratée
      $avance.Fait = $avance.Total
      $avance.GroupesRestants = 0
      foreach ($s in @($aFaire | Select-Object -Skip ($n + 1))) { $avance.Fait -= $s.rendues; $avance.GroupesRestants += $s.groupes }
    }
    Write-Avance $avance
  }
  return [ordered]@{ faites = @($faites); echecs = @($echecs) }
}

# ---- Pack des cinématiques déjà faites ----
# Chaque vidéo est chiffrée, et sa clé vient du fichier d'origine sur les disques du joueur. Fabriqué par tools/french/pack_videos.py.

# Rend pack.json, ou rien s'il manque, n'est pas publié ou contient quelque chose d'inattendu : la fenêtre ne propose alors pas le téléchargement.
function Read-PackCinematiques($C) {
  $pack = Read-JsonTolerant ([IO.Path]::Combine($C.Scripts, 'pack.json'))
  $publie = Get-Champ $pack 'publie'
  $fichiers = @(Get-Champ $pack 'fichiers' | Where-Object { $_ })
  if ((Get-Champ $pack 'schema') -ne 1 -or $publie -isnot [bool] -or !$publie -or !$fichiers.Count) { return }
  $restants = @(Read-ListeCinematiques $C | ForEach-Object { $_ } | ForEach-Object { $_.nom })
  foreach ($f in $fichiers) {
    $nom = [string](Get-Champ $f 'nom')
    # http seulement pour un serveur d'essai sur ce PC.
    if ($restants -cnotcontains $nom -or [string](Get-Champ $f 'url') -cnotmatch '^(https://[^/\s@]+|http://127\.0\.0\.1(:\d+)?)/\S+$') { return }
    foreach ($n in 'octets', 'octetsVideo') { if ([string](Get-Champ $f $n) -cnotmatch '^[1-9][0-9]{0,11}$') { return } }
    foreach ($n in 'sha256', 'sha256Video') { if ([string](Get-Champ $f $n) -cnotmatch '^[0-9a-f]{64}$') { return } }
    $restants = @($restants | Where-Object { $_ -cne $nom })
  }
  return $pack
}

# Les fichiers qu'une vidéo du pack laisse dans telechargements/ : le début reçu, le fichier entier, la vidéo déverrouillée.
function Get-FichiersPack($Chemins, $Fichier) {
  $t = $Chemins.Telechargements
  return @{ Partiel = Join-Sur $t ($Fichier.sha256 + '.partiel'); Recu = Join-Sur $t ($Fichier.nom + '.lodv'); Clair = Join-Sur $t ($Fichier.sha256Video + '.mp4') }
}
function Get-DejaRecu($Chemins, $Fichier) {
  $f = Get-FichiersPack $Chemins $Fichier
  return [Math]::Min([long]$Fichier.octets, [Math]::Max((Get-Longueur $f.Recu), (Get-Longueur $f.Partiel)))
}
# Sans insister : un reste retenu par un antivirus ne gâche pas une vidéo réussie. Il partira au téléchargement suivant.
function Remove-Reste([string]$Reste) { if ([IO.File]::Exists($Reste)) { try { Invoke-Patient { [IO.File]::Delete($Reste) } } catch { } } }
function Remove-RestesPack($Chemins, $Fichier) { foreach ($f in (Get-FichiersPack $Chemins $Fichier).Values) { Remove-Reste $f } }

# Ce que la fenêtre peut proposer : les vidéos du pack pas encore dans le jeu, et ce qu'il reste à télécharger pour chacune.
function Get-VideosPretes($Chemins, $C, $Faites) {
  $r = [ordered]@{ disponible = $false; octets = [long]0; videos = @() }
  $pack = Read-PackCinematiques $C
  if (!$pack) { return $r }
  $r.disponible = $true
  $r.videos = @(foreach ($f in $pack.fichiers) { if ($Faites -cnotcontains $f.nom) { [ordered]@{ nom = $f.nom; octets = [long]$f.octets - (Get-DejaRecu $Chemins $f) } } })
  foreach ($v in $r.videos) { $r.octets += $v.octets }
  return $r
}

# La clé d'une vidéo : HMAC-SHA256 du fichier entier des disques. Lu par morceaux, il fait jusqu'à 110 Mo.
function Get-CleVideo([string]$Nom, [string]$Iki) {
  $hmac = New-Object Security.Cryptography.HMACSHA256(, $script:Utf8.GetBytes("LOD-FR videos 1|$Nom"))
  try {
    $flux = New-Object IO.FileStream($Iki, [IO.FileMode]::Open, [IO.FileAccess]::Read, [IO.FileShare]::Read, 1048576)
    try {
      $tampon = New-Object byte[] 1048576
      while (($n = $flux.Read($tampon, 0, $tampon.Length)) -gt 0) { [void]$hmac.TransformBlock($tampon, 0, $n, $null, 0); Test-Annulation }
      [void]$hmac.TransformFinalBlock($tampon, 0, 0)
    } finally { $flux.Dispose() }
    return , $hmac.Hash
  } finally { $hmac.Dispose() }
}

# Déverrouille dans $Sortie et rend l'empreinte de ce qui est écrit, ou $null si la clé ne va pas. Les 16 premiers octets sont le départ du chiffrement.
function Expand-Video([string]$Verrouille, [byte[]]$Cle, [string]$Sortie) {
  $sha = [Security.Cryptography.SHA256]::Create(); $aes = [Security.Cryptography.Aes]::Create(); $clair = $null
  $entree = New-Object IO.FileStream($Verrouille, [IO.FileMode]::Open, [IO.FileAccess]::Read, [IO.FileShare]::Read, 1048576)
  try {
    $depart = New-Object byte[] 16
    # Au moins un bloc derrière le départ, et des blocs entiers.
    if ($entree.Length -lt 32 -or $entree.Length % 16 -or $entree.Read($depart, 0, 16) -ne 16) { return $null }
    $aes.Mode = [Security.Cryptography.CipherMode]::CBC; $aes.Padding = [Security.Cryptography.PaddingMode]::PKCS7; $aes.Key = $Cle; $aes.IV = $depart
    $clair = New-Object Security.Cryptography.CryptoStream($entree, $aes.CreateDecryptor(), [Security.Cryptography.CryptoStreamMode]::Read)
    $flux = New-Object IO.FileStream($Sortie, [IO.FileMode]::Create, [IO.FileAccess]::Write, [IO.FileShare]::None)
    try {
      $tampon = New-Object byte[] 1048576
      while (($n = $clair.Read($tampon, 0, $tampon.Length)) -gt 0) {
        $flux.Write($tampon, 0, $n)
        [void]$sha.TransformBlock($tampon, 0, $n, $null, 0)
        Test-Annulation
      }
      # Sans cela, une panne de courant peut laisser un fichier de la bonne taille mais vide.
      $flux.Flush($true)
    } finally { $flux.Dispose() }
    [void]$sha.TransformFinalBlock($tampon, 0, 0)
    return [BitConverter]::ToString($sha.Hash).Replace('-', '').ToLowerInvariant()
  } catch [Security.Cryptography.CryptographicException] { return $null }
  finally {
    # Arrêté avant la fin, il peut se plaindre une deuxième fois en se fermant : la vraie raison est déjà connue.
    if ($clair) { try { $clair.Dispose() } catch { } }
    $entree.Dispose(); $aes.Dispose(); $sha.Dispose()
  }
}

function Receive-Cinematique($Chemins, $C, $Video, $Fichier) {
  $iki = Join-Sur $Chemins.Fichiers "STR/$($Video.nom).IKI"
  if (![IO.File]::Exists($iki)) { Stop-Tache 'disque-manque' 'la vidéo d''origine manque dans les données de tes disques, et c''est elle qui ouvre la version HD.' 'Va dans Outils et clique sur « Vérifier et réparer », puis recommence.' }
  [void](Join-Sur $C.Videos ($Video.nom + '.mp4'))
  $clair = (Get-FichiersPack $Chemins $Fichier).Clair
  # Laissé par une coupure de courant : il prendrait la place d'une vidéo.
  Remove-Reste $clair
  Assert-Espace $Chemins.Racine ($Fichier.octets - (Get-DejaRecu $Chemins $Fichier) + $Fichier.octetsVideo)
  $recu = Receive-Fichier $Chemins @{ nom = $Fichier.nom + '.lodv'; url = $Fichier.url; octets = [long]$Fichier.octets; sha256 = $Fichier.sha256 } 'cinematiques-telecharger'
  Write-Suivi 'info' @{ texte = 'Déverrouillage avec tes disques.' }
  try {
    if ((Expand-Video $recu (Get-CleVideo $Video.nom $iki) $clair) -cne $Fichier.sha256Video) {
      # Le fichier reçu est le bon : le reprendre ne changerait rien, et il est gros.
      Remove-RestesPack $Chemins $Fichier
      Stop-Tache 'verrou' 'cette vidéo ne s''ouvre pas avec tes disques. Ils sont d''une autre édition, ou leur copie est abîmée.' "Si tu peux, copie de nouveau le CD $($Video.cd), puis installe le jeu dans un nouveau dossier."
    }
    if (!(Test-VideoEntiere $clair $Video.images)) { Remove-RestesPack $Chemins $Fichier; Stop-Tache 'pack' 'la vidéo reçue n''a pas toutes ses images.' 'Cherche une mise à jour du launcher.' }
    Install-Video $C $Video $clair $Video.images
  } finally { Remove-Reste $clair }
  Remove-RestesPack $Chemins $Fichier
}

# Télécharge les cinématiques déjà faites. Une vidéo déjà dans le jeu n'est ni reprise ni remplacée.
function Receive-Cinematiques($Chemins, $Demande) {
  $c = Get-CheminsCinematiques $Chemins
  $tri = Read-DemandeVideos $c $Demande
  $faites = New-Object System.Collections.ArrayList; $faites.AddRange($tri.Faites)
  $echecs = New-Object System.Collections.ArrayList
  $absentes = 0; $pannes = 0
  $pack = Read-PackCinematiques $c
  $pasPret = { Stop-Tache 'cinematiques-absentes' 'Les cinématiques prêtes ne sont pas encore disponibles.' 'Réessaie plus tard.' }
  if ($tri.AFaire.Count) {
    if (!$pack) { & $pasPret }
    if (Test-JeuOuvert $Chemins) { Stop-Tache 'jeu-ouvert' 'Le jeu est ouvert.' 'Ferme-le, puis recommence.' }
  }
  if ($pack) { foreach ($f in $pack.fichiers) { if ($tri.Faites -ccontains $f.nom) { Remove-RestesPack $Chemins $f } } }
  for ($n = 0; $n -lt $tri.AFaire.Count; $n++) {
    $v = $tri.AFaire[$n]
    Write-Etape 'cinematiques-telecharger' $v.titre ($n + 1) $tri.AFaire.Count
    try {
      $f = @($pack.fichiers | Where-Object { $_.nom -ceq $v.nom })
      if (!$f.Count) { Stop-Tache 'absent' 'elle n''est pas encore prête.' 'Réessaie plus tard.' }
      Receive-Cinematique $Chemins $c $v $f[0]
      [void]$faites.Add($v.nom); $pannes = 0
    } catch [OperationCanceledException] { throw }
    catch {
      # Une erreur levée dans une méthode .NET arrive emballée.
      $e = $_.Exception.GetBaseException()
      $code = [string]$e.Data['code']
      # Deux de suite : c'est la connexion, inutile d'attendre autant pour chacune des autres.
      if ($code -ceq 'telechargement') { $pannes++; if ($pannes -ge 2) { throw } } else { $pannes = 0 }
      if ($code -ceq 'absent') { $absentes++ }
      $texte = "$($e.Message) $($e.Data['aide'])".Trim()
      [void]$echecs.Add([ordered]@{ nom = $v.nom; texte = $texte })
      Write-Suivi 'attention' @{ texte = "$($v.titre) : $texte Le jeu garde l'originale." }
    }
    if ($faites -ccontains $v.nom) { Write-Suivi 'video' @{ nom = $v.nom } }
  }
  # Rien sur le serveur : le pack n'est pas en ligne, ce n'est pas une affaire de vidéos.
  if ($absentes -and $absentes -eq $tri.AFaire.Count) { & $pasPret }
  return [ordered]@{ faites = @($faites); echecs = @($echecs) }
}
