# Ce qui est installé, les réglages et les avertissements. Voir CONTRAT.md.
$script:GroupesPack4K = @('decors', 'arenes', 'monde', 'terrain', 'reperes', 'personnages', 'menus', 'combats', 'sorts', 'boss', 'ecran', 'titre')
$script:MarqueDisques = 'sces-03044-fr-v1'
# Le plus long chemin que l'installation écrit sous la racine, avec un peu de marge : hd/<version>.tmp/runtime/assets/... et les images du pack 4K.
$script:CheminLePlusLong = 110

# Un fichier abîmé vaut un fichier absent. $Abime reçoit son nom.
function Read-JsonTolerant([string]$Chemin, [System.Collections.ArrayList]$Abime) {
  try { return (Read-Json $Chemin) }
  catch {
    if ($_.Exception.Data['code'] -cne 'json-abime') { throw }
    if ($null -ne $Abime) { [void]$Abime.Add([IO.Path]::GetFileName($Chemin)) }
    return $null
  }
}

function Read-Installation($Chemins, [System.Collections.ArrayList]$Abime) {
  $lu = Read-JsonTolerant $Chemins.Installation $Abime
  $versions = [ordered]@{}
  foreach ($id in 'moteur', 'hd', 'java', 'severed', 'pack4k') { $versions[$id] = Get-Champ (Get-Champ $lu 'versions') $id }
  return [ordered]@{ schema = 1; versions = $versions; precedent = Get-Champ $lu 'precedent'; disques = Get-Champ $lu 'disques' }
}

function Get-DossierVersion($Chemins, [string]$Id, [string]$Version) {
  if ($Version -cnotmatch '^[0-9A-Za-z][0-9A-Za-z.+_-]*$') { Stop-Tache 'version' "Numéro de version refusé : $Version" }
  return Join-Sur $Chemins.Racine "$Id/$Version"
}

# Vrai si le composant est posé. Son dossier n'apparaît sous son vrai nom qu'une fois complet et contrôlé.
function Test-Composant($Chemins, [string]$Id, $Version) {
  if (!$Version) { return $false }
  $temoin = @{ java = 'bin/java.exe'; moteur = 'lod-fr.jar'; hd = 'distribution-index.json'; severed = 'gfx/intro.mp4' }[$Id]
  return [IO.File]::Exists((Join-Sur (Get-DossierVersion $Chemins $Id $Version) $temoin))
}

function Test-DonneesDisques($Chemins) {
  foreach ($f in @('version', '5'), @('disc-region', $script:MarqueDisques)) {
    $chemin = [IO.Path]::Combine($Chemins.Fichiers, $f[0])
    if (![IO.File]::Exists($chemin) -or [IO.File]::ReadAllText($chemin).Trim() -cne $f[1]) { return $false }
  }
  return $true
}

function Test-CheminLong([string]$Racine) { return $Racine.Length + 1 + $script:CheminLePlusLong -gt 259 }

function Get-AvertissementsRacine([string]$Racine) {
  $morceaux = $Racine -split '[\\/]'
  $dans = {
    param($parent)
    if (!$parent) { return $false }
    $p = $parent.TrimEnd('\', '/')
    return ($Racine + [IO.Path]::DirectorySeparatorChar).StartsWith($p + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)
  }
  $conseil = 'Déplace le dossier LOD-FR ailleurs, par exemple dans C:\Jeux.'
  if (@($morceaux | Where-Object { $_ -match '^OneDrive( - .*)?$' }).Count -or (& $dans $env:OneDrive) -or (& $dans $env:OneDriveConsumer) -or (& $dans $env:OneDriveCommercial)) {
    "Le jeu est dans OneDrive. Il serait envoyé en ligne et peut refuser de démarrer. $conseil"
  } elseif (Find-Lien $Racine) { "Le jeu est derrière un lien, il refusera de démarrer. $conseil" }
  if (& $dans ([IO.Path]::GetTempPath())) { "Le jeu est dans un dossier temporaire. Windows peut l'effacer. $conseil" }
  elseif (@($morceaux | Where-Object { 'Downloads', 'Téléchargements' -contains $_ }).Count) { "Le jeu est dans Téléchargements. Tu risques de l'effacer en faisant du rangement. $conseil" }
  if (Test-CheminLong $Racine) { "Le chemin du dossier est trop long ($($Racine.Length) caractères), l'installation serait refusée. Déplace-le dans un dossier plus court, par exemple C:\Jeux." }
}

# Appelle une fonction d'un autre lot. Absente, elle donne $Defaut ; en échec, un avertissement en plus.
function Invoke-Facultatif([string]$Fonction, [object[]]$Arguments, $Defaut, [System.Collections.ArrayList]$Avertissements) {
  if (!(Get-Command $Fonction -CommandType Function -ErrorAction SilentlyContinue)) { return $Defaut }
  try { return (& $Fonction @Arguments) }
  catch { [void]$Avertissements.Add($_.Exception.Message); return $Defaut }
}

# Ce que l'installation demanderait maintenant : le jeu, puis le pack 4K entier. Un nombre qu'on ne peut pas savoir est $null.
function Get-PlaceDemandee4K($Chemins) { try { return [long](Get-EspacePack4K $Chemins @{ groupes = $script:GroupesPack4K }) } catch { return $null } }
function Get-PlaceBase($Chemins) { try { return [long](Get-EspaceNecessaire $Chemins (Get-VersionsLivrees $Chemins) $null) } catch { return $null } }

function Get-EtatInstallation($Chemins) {
  $abimes = New-Object System.Collections.ArrayList
  $avertissements = New-Object System.Collections.ArrayList
  $avertissements.AddRange(@(Get-AvertissementsRacine $Chemins.Racine))
  $i = Read-Installation $Chemins $abimes
  $reglages = Get-Reglages $Chemins $abimes
  if ($abimes -contains 'installation.json') { [void]$avertissements.Add("Le fichier installation.json est abîmé. Relance l'installation : ce qui est déjà en place sera gardé.") }
  if ($abimes -contains 'reglages.json') { [void]$avertissements.Add('Le fichier reglages.json est abîmé. Les réglages de départ sont utilisés.') }
  $disques = Test-DonneesDisques $Chemins
  $installe = $disques -and [bool]$i.disques
  foreach ($id in 'moteur', 'hd', 'java') {
    if (!$i.versions[$id]) { $installe = $false }
    elseif (!(Test-Composant $Chemins $id $i.versions[$id])) {
      $installe = $false
      [void]$avertissements.Add("Il manque des fichiers du composant $id. Relance l'installation, elle ne refera que ce qui manque.")
    }
  }
  $pack = Invoke-Facultatif 'Get-EtatPack4K' @($Chemins) ([ordered]@{ present = $false; complet = $false; groupes = @() }) $avertissements
  $cine = Invoke-Facultatif 'Get-EtatCinematiques' @($Chemins) $null $avertissements
  return [ordered]@{
    installe = $installe
    versions = $i.versions
    precedent = $i.precedent
    disques = $disques
    place = [ordered]@{ base = Get-PlaceBase $Chemins; pack4k = Get-PlaceDemandee4K $Chemins }
    pack4k = $pack
    videos = @(Get-Champ $cine 'videos' @())
    videosPossibles = Get-Champ $cine 'possible' ([ordered]@{ ok = $false; raison = "L'amélioration des cinématiques n'est pas disponible." })
    videosPretes = Get-Champ $cine 'pretes' ([ordered]@{ disponible = $false; octets = [long]0; videos = @() })
    reglages = $reglages
    avertissements = @($avertissements)
  }
}

# ---- Réglages ----

function Test-Groupes($Groupes) { return !@($Groupes | Where-Object { $script:GroupesPack4K -cnotcontains $_ }).Count }

# Les réglages du fichier. Ce qui manque ou n'est pas valable prend la valeur de départ.
function Get-Reglages($Chemins, [System.Collections.ArrayList]$Abime) {
  $lu = Read-JsonTolerant $Chemins.Reglages $Abime
  $r = [ordered]@{ schema = 1; mode = 'hd'; formesRondes = $true; effetsHD = $true; pack4k = [ordered]@{ actif = $true; groupes = $script:GroupesPack4K }; videosHD = $true; chercherMaj = $true }
  if ('hd', 'origine' -ccontains (Get-Champ $lu 'mode')) { $r.mode = $lu.mode }
  foreach ($nom in 'formesRondes', 'effetsHD', 'videosHD', 'chercherMaj') { if ((Get-Champ $lu $nom) -is [bool]) { $r[$nom] = $lu.$nom } }
  $pack = Get-Champ $lu 'pack4k'
  if ((Get-Champ $pack 'actif') -is [bool]) { $r.pack4k.actif = $pack.actif }
  # Une liste vide est un choix, pas un champ absent.
  $groupes = @(Get-Champ $pack 'groupes' $script:GroupesPack4K)
  $r.pack4k.groupes = @($script:GroupesPack4K | Where-Object { $groupes -ccontains $_ })
  return $r
}

# La demande peut ne donner que les réglages à changer.
function Set-Reglages($Chemins, $Demande) {
  $neuf = Get-Champ $Demande 'reglages'
  if ($null -eq $neuf) { Stop-Tache 'reglages' 'Aucun réglage reçu.' }
  $r = Get-Reglages $Chemins
  $mode = Get-Champ $neuf 'mode' $r.mode
  if ('hd', 'origine' -cnotcontains $mode) { Stop-Tache 'reglages' "Mode de jeu inconnu : $mode" }
  $r.mode = $mode
  foreach ($nom in 'formesRondes', 'effetsHD', 'videosHD', 'chercherMaj') {
    $valeur = Get-Champ $neuf $nom $r[$nom]
    if ($valeur -isnot [bool]) { Stop-Tache 'reglages' "Le réglage $nom doit être vrai ou faux." }
    $r[$nom] = $valeur
  }
  $pack = Get-Champ $neuf 'pack4k'
  $actif = Get-Champ $pack 'actif' $r.pack4k.actif
  if ($actif -isnot [bool]) { Stop-Tache 'reglages' 'Le réglage du pack 4K doit être vrai ou faux.' }
  $groupes = @(Get-Champ $pack 'groupes' $r.pack4k.groupes)
  if (!(Test-Groupes $groupes)) { Stop-Tache 'reglages' "Groupe du pack 4K inconnu : $($groupes -join ', ')" }
  $r.pack4k = [ordered]@{ actif = $actif; groupes = @($script:GroupesPack4K | Where-Object { $groupes -ccontains $_ }) }
  Write-Json $Chemins.Reglages $r
  return $r
}
