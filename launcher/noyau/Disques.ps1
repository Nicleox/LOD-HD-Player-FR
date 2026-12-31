# Reconnaît les 4 disques français d'après leur contenu, jamais d'après leur nom. Voir CONTRAT.md.
$script:VolumesFr = @('SCES03044', 'SCES13044', 'SCES23044', 'SCES33044')
$script:VolumesAutres = @(
  @{ Nom = 'la version américaine'; Volumes = @('SCUS94491', 'SCUS94584', 'SCUS94585', 'SCUS94586') }
  @{ Nom = 'la version anglaise (Europe)'; Volumes = @('SCES03043', 'SCES13043', 'SCES23043', 'SCES33043') }
  @{ Nom = 'la version allemande'; Volumes = @('SCES03045', 'SCES13045', 'SCES23045', 'SCES33045') }
  @{ Nom = 'la version italienne'; Volumes = @('SCES03046', 'SCES13046', 'SCES23046', 'SCES33046') }
  @{ Nom = 'la version espagnole'; Volumes = @('SCES03047', 'SCES13047', 'SCES23047', 'SCES33047') }
  @{ Nom = 'la version japonaise'; Volumes = @('SCPS10119', 'SCPS10120', 'SCPS10121', 'SCPS10122') }
  @{ Nom = 'la version asiatique'; Volumes = @('SCPS45461', 'SCPS45462', 'SCPS45463', 'SCPS45464') }
)

# Hors ligne ou à rappeler : Windows ne lit ces fichiers qu'en les téléchargeant.
$script:AttributsCloud = 0x441000
$script:CloudAnnonce = $false
$script:AideCloud = 'Ouvre OneDrive et vérifie ta connexion, puis réessaie. Tu peux aussi copier tes 4 images dans un dossier normal, par exemple C:\Jeux\Disques.'

function Get-AttributsFichier([string]$Chemin) { return [int][IO.File]::GetAttributes($Chemin) }

# Lit la description du disque (secteur 16) dans une des quatre dispositions connues. $null si ce n'est pas une image de disque.
function Read-EnteteDisque([string]$Chemin) {
  $flux = New-Object IO.FileStream($Chemin, [IO.FileMode]::Open, [IO.FileAccess]::Read, ([IO.FileShare]::ReadWrite -bor [IO.FileShare]::Delete))
  try {
    $o = New-Object byte[] 84
    foreach ($forme in @(2352, 24), @(2048, 0), @(2336, 8), @(2352, 16)) {
      $flux.Position = 16 * $forme[0] + $forme[1]
      $lu = 0
      while ($lu -lt $o.Length -and ($n = $flux.Read($o, $lu, $o.Length - $lu)) -gt 0) { $lu += $n }
      if ($lu -lt $o.Length -or $o[0] -ne 1 -or [Text.Encoding]::ASCII.GetString($o, 1, 5) -cne 'CD001') { continue }
      return @{
        Secteur = $forme[0]; Decalage = $forme[1]; Octets = $flux.Length
        Systeme = [Text.Encoding]::ASCII.GetString($o, 8, 32).Trim(); Volume = [Text.Encoding]::ASCII.GetString($o, 40, 32).Trim()
        Secteurs = [long][BitConverter]::ToUInt32($o, 80)
      }
    }
    return $null
  } finally { $flux.Dispose() }
}

# Rend le premier dossier ou fichier de ce chemin qui est un lien. Le moteur les refuse, et tout ce qui est dans OneDrive en est un.
function Find-Lien([string]$Chemin) {
  for ($c = $Chemin; $c; $c = [IO.Path]::GetDirectoryName($c)) {
    if (([IO.File]::Exists($c) -or [IO.Directory]::Exists($c)) -and ((Get-AttributsFichier $c) -band 0x400)) { return $c }
  }
  return $null
}

# Le vrai chemin derrière les liens que Windows sait nommer. Un lien qui ne dit pas sa cible (OneDrive) est laissé tel quel.
function Resolve-Chemin([string]$Chemin) {
  $c = [IO.Path]::GetFullPath($Chemin)
  for ($tour = 0; $tour -lt 20; $tour++) {
    $lien = Find-Lien $c
    if (!$lien) { break }
    $cible = [string]@(Get-Champ (Get-Item -LiteralPath $lien -Force -ErrorAction SilentlyContinue) 'Target')[0]
    if (!$cible) { break }
    $c = [IO.Path]::GetFullPath([IO.Path]::Combine([IO.Path]::GetDirectoryName($lien), $cible) + $c.Substring($lien.Length))
  }
  return $c
}

# Le dossier du jeu que le launcher remplace ou efface et où se trouve ce fichier, ou $null. Windows ne distingue pas « Disques » et « disques ».
$script:DossiersGeres = '^(disques|disques\.tmp|disques-copie\.tmp|hd|java|moteur|severed|launcher|launcher\..*|telechargements|pack4k|etat|cinematiques-outils|sauvegardes|journaux)$'
function Get-DossierGere($Chemins, [string]$Fichier) {
  foreach ($racine in $Chemins.Racine, (Resolve-Chemin $Chemins.Racine)) {
    foreach ($f in [IO.Path]::GetFullPath($Fichier), (Resolve-Chemin $Fichier)) {
      if (!$f.StartsWith($racine + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) { continue }
      $morceaux = @($f.Substring($racine.Length + 1).Split([char[]]'\/'))
      if ($morceaux.Count -gt 1 -and $morceaux[0] -match $script:DossiersGeres) { return $morceaux[0] }
    }
  }
  return $null
}

# Où conseiller de mettre les images : jamais dans le dossier du jeu.
function Get-AilleursDisques($Chemins) { if ($Chemins.Racine -ieq 'C:\Jeux') { return 'C:\Disques' }; return 'C:\Jeux\Disques' }

# Avec $Chemins, une image rangée dans un dossier que le launcher efface est refusée.
# Rend {chemin, numero, volume, octets, copie, texte}. numero vaut 0 et texte dit pourquoi quand le fichier ne convient pas.
# copie est vrai quand le moteur ne peut pas lire l'image là où elle est : Install-Disques lui en donnera une copie.
function Get-Disque([string]$Chemin, $Chemins = $null) {
  $d = @{ chemin = $Chemin; numero = 0; volume = $null; octets = [long]0; copie = $false; texte = $null; image = $false }
  $nom = [IO.Path]::GetFileName($Chemin)
  if ([IO.Path]::GetExtension($Chemin) -ieq '.cue') { $d.texte = "$nom n'est que la liste des pistes. Choisis le gros fichier .bin posé à côté."; return $d }
  if (![IO.File]::Exists($Chemin)) { $d.texte = "Ce fichier est introuvable : $Chemin"; return $d }
  $cloud = $false
  try {
    $cloud = [bool]((Get-AttributsFichier $Chemin) -band $script:AttributsCloud)
    if ($cloud -and !$script:CloudAnnonce) {
      $script:CloudAnnonce = $true
      Write-Suivi 'info' @{ texte = 'Tes images sont dans OneDrive. Il les télécharge pour les lire, cela peut prendre un moment.' }
    }
    $e = Read-EnteteDisque $Chemin
  } catch {
    $d.texte = "$nom ne peut pas être lu. Ferme les programmes qui l'utilisent, puis réessaie."
    if ($cloud) { $d.texte = "$nom est dans OneDrive et n'a pas pu être téléchargé. $script:AideCloud" }
    return $d
  }
  if (!$e) { $d.texte = "$nom n'est pas une image de disque reconnue."; return $d }
  $d.image = $true
  if ($e.Systeme -cne 'PLAYSTATION') { $d.texte = "$nom est une image de disque, mais pas d'un jeu PlayStation."; return $d }
  $d.volume = $e.Volume
  $numero = [Array]::IndexOf($script:VolumesFr, $e.Volume) + 1
  if (!$numero) {
    foreach ($r in $script:VolumesAutres) {
      $n = [Array]::IndexOf($r.Volumes, $e.Volume) + 1
      if ($n) { $d.texte = "$nom est le disque $n de $($r.Nom). Il faut la version française ($($script:VolumesFr[$n - 1]))."; return $d }
    }
    $d.texte = "$nom est un autre jeu PlayStation ($($e.Volume))."
    return $d
  }
  if ($e.Secteur -ne 2352) {
    $d.texte = "$nom est bien le disque $numero, mais dans un format réduit de $($e.Secteur) octets par secteur (souvent .iso). Il faut une image brute .bin ou .img. Refais la copie du disque au format BIN/CUE."
    return $d
  }
  if ($e.Decalage -ne 24) { $d.texte = "$nom est bien le disque $numero, mais son format n'est pas celui d'un disque PlayStation. Refais la copie du disque au format BIN/CUE."; return $d }
  if ($e.Octets -lt $e.Secteurs * 2352) { $d.texte = "$nom est bien le disque $numero, mais le fichier est incomplet. Copie-le de nouveau."; return $d }
  $gere = if ($Chemins) { Get-DossierGere $Chemins $Chemin }
  if ($gere) { $d.texte = "$nom est bien le disque $numero, mais il est dans « $gere », un dossier du jeu que le launcher remplace ou efface. Déplace tes images ailleurs, par exemple dans $(Get-AilleursDisques $Chemins), puis recommence."; return $d }
  $d.numero = $numero
  $d.octets = $e.Octets
  $d.copie = $cloud -or [bool](Find-Lien $Chemin)
  return $d
}

# Cherche dans le dossier choisi et dans ses sous-dossiers directs : beaucoup de gens rangent un disque par dossier.
function Find-Disques([string]$Dossier, $Chemins = $null) {
  if (!$Dossier -or ![IO.Directory]::Exists($Dossier)) { Stop-Tache 'dossier' 'Ce dossier est introuvable.' 'Choisis le dossier qui contient tes 4 images de disque.' }
  $dossiers = @($Dossier) + @(Get-ChildItem -LiteralPath $Dossier -Directory -ErrorAction SilentlyContinue | Sort-Object Name | ForEach-Object FullName)
  $trouves = @{}
  $problemes = New-Object System.Collections.ArrayList
  $inconnus = New-Object System.Collections.ArrayList
  foreach ($un in $dossiers) {
    foreach ($f in @(Get-ChildItem -LiteralPath $un -File -ErrorAction SilentlyContinue | Where-Object { '.bin', '.img', '.iso' -contains $_.Extension } | Sort-Object Name)) {
      Test-Annulation
      $d = Get-Disque $f.FullName $Chemins
      if ($d.numero -and $trouves.ContainsKey($d.numero)) {
        [void]$problemes.Add([ordered]@{ chemin = $d.chemin; texte = "$($f.Name) est aussi le disque $($d.numero). J'ai gardé $([IO.Path]::GetFileName($trouves[$d.numero].chemin))." })
      } elseif ($d.numero) { $trouves[$d.numero] = $d }
      elseif ($d.image) { [void]$problemes.Add([ordered]@{ chemin = $d.chemin; texte = $d.texte }) }
      else { [void]$inconnus.Add([ordered]@{ chemin = $d.chemin; texte = $d.texte }) }
    }
  }
  $manquants = @(1..4 | Where-Object { !$trouves.ContainsKey($_) })
  # Les pistes audio et les fichiers .bin d'autres programmes n'intéressent personne quand les 4 disques sont là.
  if ($manquants.Count) { $problemes.AddRange($inconnus) }
  return [ordered]@{
    disques = @(1..4 | Where-Object { $trouves.ContainsKey($_) } | ForEach-Object { [ordered]@{ numero = $_; volume = $trouves[$_].volume; chemin = $trouves[$_].chemin; copie = $trouves[$_].copie; octets = $trouves[$_].octets } })
    manquants = $manquants
    problemes = @($problemes)
  }
}

# Rend les 4 disques dans l'ordre (voir Get-Disque), ou arrête la tâche en disant tout ce qui ne va pas.
function Assert-Disques([object[]]$Images, $Chemins = $null) {
  $trouves = @{}
  $textes = New-Object System.Collections.Generic.List[string]
  foreach ($image in @($Images | Where-Object { $_ })) {
    $d = Get-Disque ([IO.Path]::GetFullPath([string]$image)) $Chemins
    if (!$d.numero) { $textes.Add($d.texte) }
    elseif ($trouves.ContainsKey($d.numero)) { $textes.Add("Le disque $($d.numero) est choisi deux fois : $([IO.Path]::GetFileName($trouves[$d.numero].chemin)) et $([IO.Path]::GetFileName($d.chemin)).") }
    else { $trouves[$d.numero] = $d }
  }
  $manquants = @(1..4 | Where-Object { !$trouves.ContainsKey($_) })
  if ($manquants.Count -eq 1) { $textes.Add("Il manque le disque $($manquants[0]).") } elseif ($manquants.Count) { $textes.Add("Il manque les disques $($manquants -join ', ').") }
  if ($textes.Count) { Stop-Tache 'disques' ($textes -join "`n") 'Il faut une image brute (.bin ou .img) de chacun des 4 disques français.' }
  return @(1..4 | ForEach-Object { $trouves[$_] })
}
# Dit si les images de la dernière demande d'installation sont toujours là. Sur un serveur éteint, la réponse peut tarder : la fenêtre n'y touche pas elle-même.
# Ne les ouvre pas : OneDrive téléchargerait plusieurs gigaoctets pour une simple question.
function Test-Reprise($Chemins, $Demande) {
  $images = @(Get-Champ $Demande 'disques' @() | Where-Object { $_ })
  $bonnes = @($images | Where-Object { [IO.File]::Exists([string]$_) -and !(Get-DossierGere $Chemins ([string]$_)) })
  return [ordered]@{ ok = $images.Count -eq 4 -and $bonnes.Count -eq 4 }
}
