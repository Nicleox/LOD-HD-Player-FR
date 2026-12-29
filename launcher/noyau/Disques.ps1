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

# Rend le premier dossier ou fichier de ce chemin qui est un lien. Le moteur les refuse, et les dossiers OneDrive en sont souvent.
function Find-Lien([string]$Chemin) {
  for ($c = $Chemin; $c; $c = [IO.Path]::GetDirectoryName($c)) {
    if (([IO.File]::Exists($c) -or [IO.Directory]::Exists($c)) -and ((Get-AttributsFichier $c) -band 0x400)) { return $c }
  }
  return $null
}

# Rend {chemin, numero, volume, texte}. numero vaut 0 et texte dit pourquoi quand le fichier ne convient pas.
function Get-Disque([string]$Chemin) {
  $d = @{ chemin = $Chemin; numero = 0; volume = $null; texte = $null; image = $false }
  $nom = [IO.Path]::GetFileName($Chemin)
  if ([IO.Path]::GetExtension($Chemin) -ieq '.cue') { $d.texte = "$nom n'est que la liste des pistes. Choisis le gros fichier .bin posé à côté."; return $d }
  if (![IO.File]::Exists($Chemin)) { $d.texte = "Ce fichier est introuvable : $Chemin"; return $d }
  try {
    # À lire avant d'ouvrir : ouvrir un fichier resté dans le cloud lancerait son téléchargement.
    if ((Get-AttributsFichier $Chemin) -band 0x441000) {
      $d.image = $true
      $d.texte = "$nom est seulement dans le cloud. Copie-le dans un dossier normal de ce PC, par exemple C:\Jeux\Disques, puis choisis la copie."
      return $d
    }
    $e = Read-EnteteDisque $Chemin
  } catch { $d.texte = "$nom ne peut pas être lu. Ferme les programmes qui l'utilisent, puis réessaie."; return $d }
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
  if (Find-Lien $Chemin) {
    $d.texte = "$nom est dans un dossier OneDrive ou derrière un lien, le jeu ne peut pas le lire là. Copie tes 4 images dans un dossier normal, par exemple C:\Jeux\Disques."
    return $d
  }
  $d.numero = $numero
  return $d
}

# Cherche dans le dossier choisi et dans ses sous-dossiers directs : beaucoup de gens rangent un disque par dossier.
function Find-Disques([string]$Dossier) {
  if (!$Dossier -or ![IO.Directory]::Exists($Dossier)) { Stop-Tache 'dossier' 'Ce dossier est introuvable.' 'Choisis le dossier qui contient tes 4 images de disque.' }
  $dossiers = @($Dossier) + @(Get-ChildItem -LiteralPath $Dossier -Directory -ErrorAction SilentlyContinue | Sort-Object Name | ForEach-Object FullName)
  $trouves = @{}
  $problemes = New-Object System.Collections.ArrayList
  $inconnus = New-Object System.Collections.ArrayList
  foreach ($un in $dossiers) {
    foreach ($f in @(Get-ChildItem -LiteralPath $un -File -ErrorAction SilentlyContinue | Where-Object { '.bin', '.img', '.iso' -contains $_.Extension } | Sort-Object Name)) {
      Test-Annulation
      $d = Get-Disque $f.FullName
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
    disques = @(1..4 | Where-Object { $trouves.ContainsKey($_) } | ForEach-Object { [ordered]@{ numero = $_; volume = $trouves[$_].volume; chemin = $trouves[$_].chemin } })
    manquants = $manquants
    problemes = @($problemes)
  }
}

# Rend les 4 chemins dans l'ordre des disques, ou arrête la tâche en disant tout ce qui ne va pas.
function Assert-Disques([object[]]$Images) {
  $trouves = @{}
  $textes = New-Object System.Collections.Generic.List[string]
  foreach ($image in @($Images | Where-Object { $_ })) {
    $d = Get-Disque ([IO.Path]::GetFullPath([string]$image))
    if (!$d.numero) { $textes.Add($d.texte) }
    elseif ($trouves.ContainsKey($d.numero)) { $textes.Add("Le disque $($d.numero) est choisi deux fois : $([IO.Path]::GetFileName($trouves[$d.numero])) et $([IO.Path]::GetFileName($d.chemin)).") }
    else { $trouves[$d.numero] = $d.chemin }
  }
  $manquants = @(1..4 | Where-Object { !$trouves.ContainsKey($_) })
  if ($manquants.Count -eq 1) { $textes.Add("Il manque le disque $($manquants[0]).") } elseif ($manquants.Count) { $textes.Add("Il manque les disques $($manquants -join ', ').") }
  if ($textes.Count) { Stop-Tache 'disques' ($textes -join "`n") 'Il faut une image brute (.bin ou .img) de chacun des 4 disques français.' }
  return @(1..4 | ForEach-Object { $trouves[$_] })
}
