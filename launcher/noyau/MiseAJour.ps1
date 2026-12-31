# Mises à jour et retour à la version d'avant. Voir CONTRAT.md.
# versions.json décrit un ensemble testé : moteur, modèles HD, Java et Severed Chains changent toujours ensemble, avec le launcher.

$script:Ensemble = @('java', 'severed', 'hd', 'moteur')
$script:SauvegardesGardees = 10

# ---- Lecture des versions publiées ----

# Rend 1, 0 ou -1. Une version « -beta » vient avant la version finale du même numéro.
function Compare-Version([string]$A, [string]$B) {
  $lues = foreach ($v in $A, $B) {
    $m = [regex]::Match($v, '^v?(\d+(?:\.\d+)*)(?:-([0-9A-Za-z.-]+))?(?:\+.*)?$')
    if (!$m.Success) { Stop-Tache 'versions' "Numéro de version illisible : $v" }
    @{ Nombres = @($m.Groups[1].Value.Split('.') | ForEach-Object { [long]$_ }); Suite = $m.Groups[2].Value }
  }
  for ($i = 0; $i -lt [Math]::Max($lues[0].Nombres.Count, $lues[1].Nombres.Count); $i++) {
    $x, $y = foreach ($l in $lues) { if ($i -lt $l.Nombres.Count) { $l.Nombres[$i] } else { [long]0 } }
    if ($x -ne $y) { return [Math]::Sign($x - $y) }
  }
  $a1 = $lues[0].Suite; $b1 = $lues[1].Suite
  if (!$a1 -or !$b1) { return [Math]::Sign([int]!$a1 - [int]!$b1) }
  $p = $a1.Split('.'); $q = $b1.Split('.')
  for ($i = 0; $i -lt [Math]::Max($p.Count, $q.Count); $i++) {
    if ($i -ge $p.Count) { return -1 }
    if ($i -ge $q.Count) { return 1 }
    $n = 0
    if ([int]::TryParse($p[$i], [ref]$n) -and [int]::TryParse($q[$i], [ref]$n)) { $c = [int]$p[$i] - [int]$q[$i] } else { $c = [string]::CompareOrdinal($p[$i], $q[$i]) }
    if ($c) { return [Math]::Sign($c) }
  }
  return 0
}

function Read-Distant([string]$Url) {
  $client = New-ClientHttp
  try {
    $client.Timeout = [TimeSpan]::FromSeconds(15)
    $client.MaxResponseContentBufferSize = 2000000
    $reponse = $client.GetAsync($Url).GetAwaiter().GetResult()
    Assert-ReponseSure $reponse $Url
    if ([int]$reponse.StatusCode -eq 404) { throw (New-Object IO.FileNotFoundException('Page absente (404).')) }
    [void]$reponse.EnsureSuccessStatusCode()
    return $script:Utf8.GetString($reponse.Content.ReadAsByteArrayAsync().GetAwaiter().GetResult()).TrimStart([char]0xFEFF)
  } finally { $client.Dispose() }
}

# Rend {Texte, Versions} du versions.json publié, une fois tout ce qui servira contrôlé.
function Read-VersionsPubliees($Chemins) {
  # Le serveur répond, mais la page n'existe pas : ce n'est pas une panne de connexion.
  try { $texte = Read-Distant (Read-Json $Chemins.Versions).surveillance.moteur }
  catch [IO.FileNotFoundException] { Stop-Tache 'pas-publie' 'Aucune version de LOD-FR n''est publiée pour l''instant.' 'Il n''y a rien à installer. Réessaie plus tard.' }
  $v = ConvertFrom-Json -InputObject $texte
  if ((Get-Champ $v 'schema') -ne 1) { Stop-Tache 'versions' 'La liste des versions publiées est dans un format plus récent.' 'Télécharge le nouveau launcher sur sa page.' }
  [void](Compare-Version $v.version $v.version)
  foreach ($id in $script:Ensemble) {
    $c = Get-Champ $v.composants $id
    $adresse = New-Object Uri([string](Get-Champ $c 'url' 'manque:'))
    if ([string](Get-Champ $c 'version') -cnotmatch '^[0-9A-Za-z][0-9A-Za-z.+_-]*$' -or [string](Get-Champ $c 'sha256') -cnotmatch '^[0-9a-f]{64}$' -or (Get-Champ $c 'octets' 0) -le 0 -or !($adresse.Scheme -ceq 'https' -or $adresse.IsLoopback)) {
      Stop-Tache 'versions' "La liste des versions publiées est abîmée ($id)." 'Réessaie plus tard.'
    }
  }
  return @{ Texte = $texte; Versions = $v }
}

# PowerShell 7 transforme les dates du JSON, pas Windows PowerShell 5.1.
function Format-DateJson($Valeur) { if ($Valeur -is [DateTime]) { return $Valeur.ToUniversalTime().ToString('yyyy-MM-ddTHH:mm:ssZ', [Globalization.CultureInfo]::InvariantCulture) }; return [string]$Valeur }

function Find-MisesAJour($Chemins) {
  $resultat = [ordered]@{ composants = @() }
  $installation = Read-Json $Chemins.Installation
  if (!$installation) { return $resultat }
  $locales = Read-Json $Chemins.Versions
  try { $reference = (Read-VersionsPubliees $Chemins).Versions }
  catch {
    if ($_.Exception.Data['code'] -cne 'pas-publie') {
      Write-Suivi 'attention' @{ texte = 'Les mises à jour n''ont pas pu être cherchées. Vérifie ta connexion, puis réessaie.' }
      return $resultat
    }
    # Rien de plus récent chez nous : la liste livrée fait foi, et les autres projets se regardent quand même.
    Write-Suivi 'attention' @{ texte = $_.Exception.Message }; $reference = $locales
  }
  if ((Compare-Version $reference.version $locales.version) -lt 0) { $reference = $locales }

  $noms = [ordered]@{ moteur = 'LOD-FR'; hd = 'Modèles HD'; java = 'Java'; severed = 'Severed Chains'; pack4k = 'Pack 4K' }
  $liste = foreach ($id in $noms.Keys) {
    $installee = Get-Champ $installation.versions $id
    $c = Get-Champ $reference.composants $id
    if (!$installee -or !$c) { continue }
    [ordered]@{
      id = $id; nom = $noms[$id]; installee = $installee; disponible = $c.version
      etat = $(if ($c.version -ceq $installee) { 'a-jour' } else { 'disponible' })
      octets = Get-Champ $c 'octets'; nouveautes = @($(if ($id -ceq 'moteur') { Get-Champ $reference 'nouveautes' @() })); page = Get-Champ $c 'page'
    }
  }
  $resultat.composants = @($liste)

  # Ce qui est plus récent chez les autres projets, mais pas encore essayé avec le nôtre : montré, jamais installé.
  $hd = @($liste | Where-Object { $_.id -ceq 'hd' -and $_.etat -ceq 'a-jour' })
  if ($hd.Count) {
    try {
      $l = ConvertFrom-Json -InputObject (Read-Distant $locales.surveillance.hd)
      if ((Compare-Version $l.version $hd[0].disponible) -gt 0) { $hd[0].disponible = $l.version; $hd[0].etat = 'non-testee'; $hd[0].octets = $l.bytes }
    } catch { Write-Suivi 'attention' @{ texte = 'La dernière version des modèles HD n''a pas pu être lue.' } }
  }
  $pack = @($liste | Where-Object { $_.id -ceq 'pack4k' -and $_.etat -ceq 'a-jour' })
  if ($pack.Count) {
    $c = $reference.composants.pack4k
    $source = Open-SourceHttp $c.url 15
    try {
      [void](Open-Plage $source 0 1)
      if ($source.Taille -ne $c.octets -or $source.Nom -cne $c.nom -or $source.Modifie -cne (Format-DateJson $c.modifie)) {
        $pack[0].disponible = 'version du ' + ([string]$source.Modifie -replace '^(\d+)-(\d+)-(\d+).*$', '$3.$2.$1'); $pack[0].etat = 'non-testee'; $pack[0].octets = $source.Taille
      }
    } catch { Write-Suivi 'attention' @{ texte = 'La dernière version du pack 4K n''a pas pu être lue.' } }
    finally { Close-Source $source }
  }
  return $resultat
}

# ---- Dossiers ----

# Un antivirus ou l'explorateur peut garder un dossier ouvert un instant.
function Move-Dossier([string]$Source, [string]$Destination) {
  for ($essai = 1; $true; $essai++) {
    try { [IO.Directory]::Move($Source, $Destination); return }
    catch {
      if ($essai -ge 20) { Stop-Tache 'dossier-occupe' "Windows refuse de déplacer le dossier $([IO.Path]::GetFileName($Source))." 'Ferme les autres fenêtres ouvertes sur ce dossier, puis recommence. Rien n''est perdu.' }
      Start-Sleep -Milliseconds 250
    }
  }
}

function Copy-Dossier([string]$Source, [string]$Destination) {
  New-Dossier $Destination
  $racine = New-Object IO.DirectoryInfo($Source)
  $debut = $racine.FullName.TrimEnd('\', '/').Length + 1
  foreach ($f in $racine.GetFiles('*', [IO.SearchOption]::AllDirectories)) {
    $cible = Join-Sur $Destination $f.FullName.Substring($debut)
    New-Dossier ([IO.Path]::GetDirectoryName($cible))
    [IO.File]::Copy($f.FullName, $cible)
  }
}

function Get-DossierRacine($Chemins, [string]$Nom) { return [IO.Path]::Combine($Chemins.Racine, $Nom) }
function Test-DossierRacine($Chemins, [string]$Nom) { return [IO.Directory]::Exists((Get-DossierRacine $Chemins $Nom)) }
function Move-DossierRacine($Chemins, [string]$De, [string]$Vers) { Move-Dossier (Get-DossierRacine $Chemins $De) (Get-DossierRacine $Chemins $Vers) }

# ---- Copies des parties ----

# Nom et empreinte de chaque fichier, pour comparer deux dossiers de parties.
function Get-Contenu([string]$Dossier) {
  $racine = New-Object IO.DirectoryInfo($Dossier)
  $debut = $racine.FullName.TrimEnd('\', '/').Length + 1
  return (@($racine.GetFiles('*', [IO.SearchOption]::AllDirectories) | ForEach-Object { $_.FullName.Substring($debut) + '|' + (Get-Empreinte $_.FullName) } | Sort-Object) -join "`n")
}

$script:NomCopie = '^\d{4}-\d\d-\d\d_\d\d-\d\d-\d\d(_\d+)?'
function Get-EmpreinteCopie($Chemins, [string]$Nom) { return Get-EmpreinteOctets ($script:Utf8.GetBytes((Get-Contenu ([IO.Path]::Combine($Chemins.Sauvegardes, $Nom))))) }

function Get-Copies($Chemins) {
  if (![IO.Directory]::Exists($Chemins.Sauvegardes)) { return }
  return @([IO.Directory]::GetDirectories($Chemins.Sauvegardes) | ForEach-Object { [IO.Path]::GetFileName($_) } | Where-Object { $_ -cmatch "$script:NomCopie$" } | Sort-Object -Descending)
}

# Copie etat/saves dans sauvegardes/<date>. Rend le nom de la copie, ou $null s'il n'y a pas encore de partie.
function Save-Parties($Chemins) {
  $parties = [IO.Path]::Combine($Chemins.Etat, 'saves')
  if (![IO.Directory]::Exists($parties) -or ![IO.Directory]::GetFiles($parties, '*', [IO.SearchOption]::AllDirectories).Length) { return $null }
  # Rien n'a changé depuis la dernière copie : une nouvelle chasserait une copie utile, par exemple après dix essais coupés.
  $copies = @(Get-Copies $Chemins)
  if ($copies.Count -and (Get-Contenu ([IO.Path]::Combine($Chemins.Sauvegardes, $copies[0]))) -ceq (Get-Contenu $parties)) { return $copies[0] }
  $date = [DateTime]::Now.ToString('yyyy-MM-dd_HH-mm-ss', [Globalization.CultureInfo]::InvariantCulture)
  $nom = $date
  for ($i = 2; [IO.Directory]::Exists([IO.Path]::Combine($Chemins.Sauvegardes, $nom)); $i++) { $nom = "${date}_$i" }
  # Copiée sous un autre nom puis renommée : une copie qui porte une date est toujours entière.
  if ([IO.Directory]::Exists($Chemins.Sauvegardes)) {
    foreach ($d in [IO.Directory]::GetDirectories($Chemins.Sauvegardes)) { $n = [IO.Path]::GetFileName($d); if ($n -cmatch "$script:NomCopie\.tmp$") { Remove-DossierSur $Chemins.Sauvegardes $n } }
  }
  $enCours = [IO.Path]::Combine($Chemins.Sauvegardes, "$nom.tmp")
  Copy-Dossier $parties $enCours
  Move-Dossier $enCours ([IO.Path]::Combine($Chemins.Sauvegardes, $nom))

  # copies.json garde l'empreinte de chaque copie : une copie faite ou complétée par le joueur ne s'efface pas.
  $liste = [IO.Path]::Combine($Chemins.Sauvegardes, 'copies.json')
  $notees = [ordered]@{}
  $lu = Get-Champ (Read-JsonTolerant $liste) 'copies'
  if ($lu) { foreach ($p in $lu.PSObject.Properties) { $notees[$p.Name] = $p.Value } }
  $notees[$nom] = Get-EmpreinteCopie $Chemins $nom
  $utile = Get-Champ (Get-Champ (Read-Json $Chemins.Installation) 'precedent') 'sauvegarde'
  $copies = @(Get-Copies $Chemins)
  for ($i = $script:SauvegardesGardees; $i -lt $copies.Count; $i++) {
    if ($copies[$i] -ceq $utile -or $copies[$i] -ceq $nom) { continue }
    $vide = ![IO.Directory]::GetFiles([IO.Path]::Combine($Chemins.Sauvegardes, $copies[$i]), '*', [IO.SearchOption]::AllDirectories).Length
    if ($vide -or $notees[$copies[$i]] -ceq (Get-EmpreinteCopie $Chemins $copies[$i])) { Remove-DossierSur $Chemins.Sauvegardes $copies[$i]; $notees.Remove($copies[$i]) }
  }
  Write-Json $liste ([ordered]@{ schema = 1; copies = $notees })
  return $nom
}

# ---- Bascule ----
# Tout est prêt à côté avant de commencer : dossiers de version, launcher.nouveau/. mise-a-jour.json dit alors où aller, et permet de finir
# après une coupure. launcher.nouveau/ n'existe qu'entier : si launcher/ manque, il suffit de le renommer.

function Get-JournalMaj($Chemins) { return [IO.Path]::Combine($Chemins.Racine, 'mise-a-jour.json') }
function Remove-JournalMaj($Chemins) { $journal = Get-JournalMaj $Chemins; Invoke-Patient { [IO.File]::Delete($journal) } }

# installation.json écrit, la bascule est validée : on ne revient plus en arrière. Un journal encore tenu par un autre programme s'effacera à la tâche suivante.
function Clear-JournalMaj($Chemins) { try { Remove-JournalMaj $Chemins } catch { } }

# Avant la validation, installation.json donne encore les versions de départ. Sinon, le journal n'est qu'un reste.
function Test-BasculeValidee($Chemins, $Journal) {
  $i = Read-JsonTolerant $Chemins.Installation
  if (!$i) { return $false }
  foreach ($id in $script:Ensemble) { if ((Get-Champ $i.versions $id) -cne (Get-Champ $Journal.avant $id)) { return $true } }
  return $false
}

function Switch-Launcher($Chemins) {
  if (!(Test-DossierRacine $Chemins 'launcher.nouveau')) { return }
  if (Test-DossierRacine $Chemins 'launcher') {
    if (Test-DossierRacine $Chemins 'launcher.precedent') { Move-DossierRacine $Chemins 'launcher.precedent' 'launcher.ancien' }
    Move-DossierRacine $Chemins 'launcher' 'launcher.precedent'
  }
  Move-DossierRacine $Chemins 'launcher.nouveau' 'launcher'
}

function Complete-Bascule($Chemins, $Journal) {
  # Quelques secondes à ne pas couper en deux : une annulation demandée ici est ignorée.
  function Test-Annulation { }
  if ($Journal.launcher) { Switch-Launcher $Chemins }
  Update-EtatGere $Chemins $Journal.apres.hd $Journal.apres.moteur
  Write-Json $Chemins.Installation $Journal.installation
  Clear-JournalMaj $Chemins
}

function Undo-Bascule($Chemins, $Journal) {
  function Test-Annulation { }
  if ($Journal.launcher) {
    if (!(Test-DossierRacine $Chemins 'launcher.nouveau')) { Move-DossierRacine $Chemins 'launcher' 'launcher.nouveau' }
    if (!(Test-DossierRacine $Chemins 'launcher')) { Move-DossierRacine $Chemins 'launcher.precedent' 'launcher' }
    if (Test-DossierRacine $Chemins 'launcher.ancien') { Move-DossierRacine $Chemins 'launcher.ancien' 'launcher.precedent' }
  }
  Update-EtatGere $Chemins $Journal.avant.hd $Journal.avant.moteur
  Remove-JournalMaj $Chemins
  Remove-DossierSur $Chemins.Racine 'launcher.nouveau'
}

function Start-Bascule($Chemins, $Journal) {
  Write-Json (Get-JournalMaj $Chemins) $Journal
  try { Complete-Bascule $Chemins $Journal }
  catch {
    $erreur = $_
    # Si le retour échoue aussi, le journal reste : Resume-MiseAJour finira au prochain lancement.
    try { Undo-Bascule $Chemins $Journal } catch { Write-Suivi 'attention' @{ texte = 'La mise à jour s''est arrêtée au milieu. Elle sera terminée au prochain lancement.' } }
    throw $erreur
  }
}

# Finit une mise à jour ou un retour coupé au mauvais moment. À appeler au début de toute tâche qui prend le verrou.
function Resume-MiseAJour($Chemins) {
  $journal = Read-Json (Get-JournalMaj $Chemins)
  if (!$journal) { return }
  if (Test-BasculeValidee $Chemins $journal) { Clear-JournalMaj $Chemins; return }
  Write-Suivi 'info' @{ texte = 'La mise à jour avait été coupée. Elle se termine maintenant.' }
  try { Complete-Bascule $Chemins $journal }
  catch {
    Undo-Bascule $Chemins $journal
    Write-Suivi 'attention' @{ texte = "La mise à jour coupée n'a pas pu être terminée. Tu gardes la version d'avant. Détail : $($_.Exception.Message)" }
  }
}

# ---- Mise à jour ----

# launcher.nouveau/ : le launcher de l'archive, avec le versions.json publié. Lui seul connaît l'adresse et l'empreinte de cette archive.
function New-LauncherNouveau($Chemins, [string]$Archive, $Publiees) {
  Expand-Archive2 $Archive (Get-DossierRacine $Chemins 'launcher.tmp') { param($n) if ($n -cmatch '^[^/]+/launcher/(.+)$') { $Matches[1] } } 'launcher'
  $dossier = Get-DossierRacine $Chemins 'launcher.tmp'
  foreach ($f in 'Tache.ps1', 'Fenetre.ps1', 'noyau/Commun.ps1', 'versions.json') { if (![IO.File]::Exists((Join-Sur $dossier $f))) { Stop-Tache 'archive' "L'archive de la mise à jour est incomplète : launcher/$f manque." 'Réessaie plus tard.' } }
  $livrees = Read-Json (Join-Sur $dossier 'versions.json')
  foreach ($id in $script:Ensemble) { if ($livrees.composants.$id.version -cne $Publiees.Versions.composants.$id.version) { Stop-Tache 'archive' "L'archive de la mise à jour ne correspond pas aux versions publiées ($id)." 'Réessaie plus tard.' } }
  Write-Atomique (Join-Sur $dossier 'versions.json') ($script:Utf8.GetBytes($Publiees.Texte))
  Move-DossierRacine $Chemins 'launcher.tmp' 'launcher.nouveau'
}

function Clear-Restes($Chemins) { foreach ($n in 'launcher.tmp', 'launcher.nouveau', 'launcher.ancien') { Remove-DossierSur $Chemins.Racine $n } }

# Un lien arrêterait la bascule au milieu, puis le retour en arrière aussi.
function Assert-EtatSansLien($Chemins) { foreach ($n in 'lang', 'patches', 'gfx') { Assert-SansLien ([IO.Path]::Combine($Chemins.Etat, $n)) } }

# Le ménage vient après : un fichier encore ouvert ne doit pas faire échouer une mise à jour réussie.
# N'efface que des versions posées par le launcher : elles portent leur nom dans pose.json, ou $Avant (l'installation d'avant) les connaît.
function Clear-Versions($Chemins, $Installation, $Avant) {
  try {
    Clear-Restes $Chemins
    foreach ($id in $script:Ensemble) {
      $garder = @((Get-Champ $Installation.versions $id), (Get-Champ $Installation.precedent $id))
      $connues = @((Get-Champ (Get-Champ $Avant 'versions') $id), (Get-Champ (Get-Champ $Avant 'precedent') $id))
      $parent = Get-DossierRacine $Chemins $id
      if (![IO.Directory]::Exists($parent)) { continue }
      foreach ($d in [IO.Directory]::GetDirectories($parent)) {
        $n = [IO.Path]::GetFileName($d)
        if ($garder -ccontains $n -or !($connues -ccontains $n -or (Test-Pose $d $id ($n -creplace '\.(tmp|old)$', '')))) { continue }
        try { Remove-Version $Chemins $id $n }
        catch { if ($_.Exception.Data['code'] -cne 'fichiers-a-toi') { throw }; Write-Suivi 'attention' @{ texte = $_.Exception.Message } }
      }
    }
  } catch { Write-Suivi 'attention' @{ texte = "D'anciens fichiers n'ont pas pu être effacés. Ils le seront la prochaine fois." } }
}

function New-Installation($Actuelle, $Versions, $Precedent) {
  $v = [ordered]@{}
  foreach ($id in 'moteur', 'hd', 'java', 'severed') { $v[$id] = Get-Champ $Versions $id }
  $v.pack4k = Get-Champ $Actuelle.versions 'pack4k'
  return [ordered]@{ schema = 1; versions = $v; precedent = $Precedent; disques = Get-Champ $Actuelle 'disques' }
}

function Update-Ensemble($Chemins, $Installation, $Publiees, [bool]$AvecLauncher) {
  $c = $Publiees.Versions.composants
  $apres = [ordered]@{}
  foreach ($id in $script:Ensemble) { $apres[$id] = $c.$id.version }
  # Un dossier de version n'a son nom qu'une fois complet : ce qui est là n'est pas repris.
  $aPoser = @($script:Ensemble | Where-Object { !(Test-DossierRacine $Chemins ([IO.Path]::Combine($_, $c.$_.version))) })

  Assert-Notre $Chemins.Racine @('launcher.tmp', 'launcher.nouveau', 'launcher.ancien', 'launcher.precedent')
  Assert-EtatSansLien $Chemins
  Write-Etape 'sauvegarde' 'Copie de tes sauvegardes' 1 4
  $copie = Save-Parties $Chemins
  Write-Etape 'telechargement' 'Téléchargement' 2 4
  Clear-Restes $Chemins
  $place = [long]0
  foreach ($id in $aPoser) { $place += $c.$id.octets + [long](Get-Champ $c.$id 'octetsInstalles' (3.5 * $c.$id.octets)) }
  Assert-Espace $Chemins.Racine $place
  $archive = $null
  foreach ($id in $script:Ensemble) {
    if ($aPoser -ccontains $id -or ($id -ceq 'moteur' -and $AvecLauncher)) { $archive = Receive-Fichier $Chemins $c.$id $id }
  }
  Write-Etape 'mise-en-place' 'Mise en place à côté de l''ancienne version' 3 4
  foreach ($id in $aPoser) { Install-Composant $Chemins $id $c.$id }
  if ($AvecLauncher) { New-LauncherNouveau $Chemins $archive $Publiees }

  Write-Etape 'bascule' 'Passage à la nouvelle version' 4 4
  $avant = [ordered]@{}
  foreach ($id in $script:Ensemble) { $avant[$id] = Get-Champ $Installation.versions $id }
  # Sans l'ancien launcher, l'ancien moteur tournerait avec une liste de versions qui n'est pas la sienne : pas de retour possible.
  $precedent = $null
  if ($AvecLauncher) { $precedent = [ordered]@{ moteur = $avant.moteur; hd = $avant.hd; java = $avant.java; severed = $avant.severed; sauvegarde = $copie } }
  $neuve = New-Installation $Installation $apres $precedent
  Start-Bascule $Chemins ([ordered]@{ schema = 1; launcher = $AvecLauncher; avant = $avant; apres = $apres; installation = $neuve })
  if ($archive) { [IO.File]::Delete($archive) }
  Clear-Versions $Chemins $neuve $Installation
}

function Add-Relancer($Etat, [bool]$Relancer) {
  if ($Etat -is [System.Collections.IDictionary]) { $Etat['relancer'] = $Relancer } else { Add-Member -InputObject $Etat -NotePropertyName 'relancer' -NotePropertyValue $Relancer -Force }
  return $Etat
}

function Update-Composants($Chemins, $Demande) {
  Resume-MiseAJour $Chemins
  $ids = @(Get-Champ $Demande 'composants' @() | Where-Object { $_ })
  foreach ($id in $ids) { if (($script:Ensemble + 'pack4k') -cnotcontains $id) { Stop-Tache 'demande' "Composant inconnu : $id" } }
  if (!$ids.Count) { Stop-Tache 'demande' 'Aucune mise à jour choisie.' }
  $installation = Read-Json $Chemins.Installation
  if (!$installation) { Stop-Tache 'pas-installe' 'Le jeu n''est pas encore installé.' 'Lance d''abord l''installation.' }
  try { $publiees = Read-VersionsPubliees $Chemins }
  catch {
    if ($_.Exception.Data['code']) { throw }
    Stop-Tache 'hors-ligne' 'Les versions publiées n''ont pas pu être lues.' 'Vérifie ta connexion, puis recommence.'
  }
  $ecart = Compare-Version $publiees.Versions.version (Read-Json $Chemins.Versions).version
  $relancer = $false
  if ($ecart -ge 0) {
    $change = $ecart -gt 0
    foreach ($id in $script:Ensemble) { if ((Get-Champ $installation.versions $id) -cne $publiees.Versions.composants.$id.version) { $change = $true } }
    if ($change) { Update-Ensemble $Chemins $installation $publiees ($ecart -gt 0); $relancer = $ecart -gt 0 }
  }
  $groupes = @((Read-Etat4K $Chemins).Groupes)
  if ($ids -ccontains 'pack4k' -and $groupes.Count) {
    # Le reste est déjà en place : un refus de Drive ne doit pas passer pour un échec de toute la mise à jour.
    try { [void](Install-Pack4K $Chemins @{ archive = $null; groupes = $groupes }) }
    catch {
      if (!$_.Exception.Data['code']) { throw }
      Write-Suivi 'attention' @{ texte = "Le pack 4K n'est pas encore à jour : $($_.Exception.Message) Ouvre la page du pack 4K pour le compléter." }
    }
  }
  return (Add-Relancer (Get-EtatOuVide $Chemins) $relancer)
}

# ---- Retour à la version d'avant ----

function Restore-Precedent($Chemins) {
  Resume-MiseAJour $Chemins
  $installation = Read-Json $Chemins.Installation
  $precedent = Get-Champ $installation 'precedent'
  if (!$precedent) { Stop-Tache 'pas-de-precedent' 'Il n''y a pas de version précédente à remettre.' }
  $ancien = Read-Json ([IO.Path]::Combine((Get-DossierRacine $Chemins 'launcher.precedent'), 'versions.json'))
  $complet = $ancien -and $ancien.composants.moteur.version -ceq $precedent.moteur
  $apres = [ordered]@{}
  foreach ($id in $script:Ensemble) {
    $apres[$id] = Get-Champ $precedent $id
    if (!$apres[$id] -or !(Test-DossierRacine $Chemins ([IO.Path]::Combine($id, $apres[$id])))) { $complet = $false }
  }
  if (!$complet) { Stop-Tache 'precedent-incomplet' 'La version précédente n''est plus complète sur ce PC.' 'Garde la version actuelle, ou télécharge l''ancienne sur la page du projet.' }

  Assert-EtatSansLien $Chemins
  # Le launcher quitté sera effacé à la fin.
  Assert-Notre $Chemins.Racine @('launcher.tmp', 'launcher.nouveau', 'launcher.ancien', 'launcher.precedent', 'launcher')
  Write-Etape 'sauvegarde' 'Copie de tes sauvegardes' 1 2
  $sauvegarde = Get-Champ $precedent 'sauvegarde'
  if ($sauvegarde -and ![IO.Directory]::Exists([IO.Path]::Combine($Chemins.Sauvegardes, $sauvegarde))) { $sauvegarde = $null }
  [void](Save-Parties $Chemins)
  Write-Etape 'bascule' 'Retour à la version d''avant' 2 2
  Clear-Restes $Chemins
  Copy-Dossier (Get-DossierRacine $Chemins 'launcher.precedent') (Get-DossierRacine $Chemins 'launcher.tmp')
  Move-DossierRacine $Chemins 'launcher.tmp' 'launcher.nouveau'
  $avant = [ordered]@{}
  foreach ($id in $script:Ensemble) { $avant[$id] = Get-Champ $installation.versions $id }
  Start-Bascule $Chemins ([ordered]@{ schema = 1; launcher = $true; avant = $avant; apres = $apres; installation = (New-Installation $installation $apres $null) })
  # Les parties ne reculent jamais. Une partie trop récente pour l'ancien moteur s'affiche comme illisible, sans plantage.
  $texte = 'Tes parties sont inchangées.'
  if ($sauvegarde) { $texte += " Si l'une d'elles ne s'ouvre pas dans cette version, une copie d'avant la mise à jour est dans sauvegardes\$sauvegarde." }
  Write-Suivi 'info' @{ texte = $texte }
  # La version quittée reste dans ses dossiers : y revenir ne téléchargera presque rien.
  try { foreach ($n in 'launcher.precedent', 'launcher.ancien') { Remove-DossierSur $Chemins.Racine $n } } catch { Write-Suivi 'attention' @{ texte = "D'anciens fichiers n'ont pas pu être effacés. Ils le seront la prochaine fois." } }
  return (Add-Relancer (Get-EtatOuVide $Chemins) $true)
}
