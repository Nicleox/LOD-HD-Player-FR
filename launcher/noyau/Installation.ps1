# Installe, contrôle et répare. Voir CONTRAT.md.
$script:NombreFichiersDisques = 114279
# Place prise par les données des disques, avec les fichiers de travail de l'extraction.
$script:OctetsDisques = [long]4500000000
# Taille dépliée par rapport à l'archive, quand versions.json ne donne pas octetsInstalles.
$script:Deplie = @{ java = 3.5; severed = 0.1; hd = 2.8 }
$script:FichiersSevered = @('gfx/intro.mp4', 'patches/replacements/chester.tim')

function Get-VersionsLivrees($Chemins) {
  $v = Read-Json $Chemins.Versions
  if (!$v) { Stop-Tache 'versions' 'Le fichier launcher\versions.json manque.' "Décompresse de nouveau l'archive de LOD-FR." }
  return $v.composants
}

# Un antivirus garde parfois un fichier tout neuf ouvert quelques secondes.
function Move-DossierSur([string]$Source, [string]$Cible) {
  for ($essai = 1; ; $essai++) {
    try { [IO.Directory]::Move($Source, $Cible); return }
    catch { if ($essai -ge 20) { Stop-Tache 'occupe-fichier' "Windows refuse de ranger le dossier $([IO.Path]::GetFileName($Cible))." 'Ferme le jeu et les fenêtres ouvertes sur ce dossier, puis recommence.' } }
    Start-Sleep -Milliseconds 500
  }
}

# ---- À nous ou pas ----

# pose.json dit quelle version le launcher a posée dans ce dossier. Une copie sous un autre nom, ou un dossier du joueur, n'est donc jamais prise pour une vieille version.
function Write-Pose([string]$Dossier, [string]$Id, [string]$Version) { Write-Json ([IO.Path]::Combine($Dossier, 'pose.json')) ([ordered]@{ schema = 1; composant = $Id; version = $Version }) }

function Test-Pose([string]$Dossier, [string]$Id, [string]$Version) {
  $p = Read-JsonTolerant ([IO.Path]::Combine($Dossier, 'pose.json'))
  return (Get-Champ $p 'composant') -ceq $Id -and (Get-Champ $p 'version') -ceq $Version
}

# Les fichiers de ce dossier absents de $Connus. Les nôtres et ceux de l'explorateur ne comptent pas.
function Find-Inconnus([string]$Dossier, [string[]]$Connus) {
  $noms = New-Object 'System.Collections.Generic.HashSet[string]' ([StringComparer]::OrdinalIgnoreCase)
  foreach ($n in $Connus) { [void]$noms.Add($n) }
  foreach ($f in [IO.Directory]::GetFiles($Dossier, '*', [IO.SearchOption]::AllDirectories)) {
    $relatif = $f.Substring($Dossier.Length + 1).Replace('\', '/')
    if (!$noms.Contains($relatif) -and $script:Preuves -cnotcontains $relatif -and $relatif -cnotmatch $script:Provisoire -and 'desktop.ini', 'Thumbs.db' -notcontains [IO.Path]::GetFileName($f)) { $relatif }
  }
}

# Ce qui ne vient pas du launcher dans un dossier de version, d'après la liste écrite quand il a été posé.
# Sans liste, un dossier que nous savons être à nous est le reste d'une coupure ; un autre ne l'est pas.
function Find-EtrangersVersion([string]$Dossier, [bool]$ANous) {
  foreach ($l in @('distribution-index.json', 'files'), @('empreintes.json', 'fichiers')) {
    $f = [IO.Path]::Combine($Dossier, $l[0])
    if (![IO.File]::Exists($f)) { continue }
    $lu = Get-Champ (Read-JsonTolerant $f) $l[1]
    # Liste illisible, coupée pendant son écriture par exemple : comme s'il n'y en avait pas.
    if ($null -eq $lu) { continue }
    $connus = @(if ($l[1] -ceq 'files') { $lu | Where-Object { $_ } | ForEach-Object { $_.path } } elseif ($lu) { $lu.PSObject.Properties | ForEach-Object { $_.Name } })
    return Find-Inconnus $Dossier $connus
  }
  if (!$ANous) { [IO.Directory]::GetFileSystemEntries($Dossier) | Where-Object { [IO.Directory]::Exists($_) -or [IO.Path]::GetFileName($_) -cnotmatch $script:Provisoire } | ForEach-Object { [IO.Path]::GetFileName($_) } }
}

# Efface <composant>/<nom>, où <nom> est une version, ou une version suivie de .tmp ou de .old.
function Remove-Version($Chemins, [string]$Id, [string]$Nom, [bool]$ANous = $false) {
  $dossier = Join-Sur $Chemins.Racine "$Id/$Nom"
  if (![IO.Directory]::Exists($dossier)) { return }
  # Sans liste, pose.json ne suffit que pour un reste de coupure (.tmp, .old) : une version installée a toujours la sienne.
  $e = @(Find-EtrangersVersion $dossier ($ANous -or ($Nom -cmatch '\.(tmp|old)$' -and (Test-Pose $dossier $Id ($Nom -creplace '\.(tmp|old)$', '')))))
  if ($e.Count) { Stop-Etrangers "$Id/$Nom" $e }
  Remove-DossierSur $Chemins.Racine "$Id/$Nom"
}

# ---- Empreintes ----

function Write-Empreintes([string]$Dossier) {
  $liste = [ordered]@{}
  foreach ($f in @([IO.Directory]::GetFiles($Dossier, '*', [IO.SearchOption]::AllDirectories) | Sort-Object)) {
    $relatif = $f.Substring($Dossier.Length + 1).Replace('\', '/')
    if ('empreintes.json', 'pose.json' -cnotcontains $relatif) { $liste[$relatif] = Get-Empreinte $f }
  }
  Write-Json ([IO.Path]::Combine($Dossier, 'empreintes.json')) @{ schema = 1; fichiers = $liste }
}

# Rend les fichiers absents ou changés d'une liste de {path, bytes ou $null, sha256}.
function Find-Changes([string]$Dossier, $Liste, $Progres = $null) {
  foreach ($e in $Liste) {
    Test-Annulation
    $chemin = Join-Sur $Dossier $e.path
    $taille = Get-Champ $e 'bytes'
    if (![IO.File]::Exists($chemin) -or ($null -ne $taille -and (New-Object IO.FileInfo($chemin)).Length -ne $taille)) { $e.path }
    elseif ((Get-Empreinte $chemin $Progres) -cne $e.sha256) { $e.path }
  }
}

function Find-ChangesEmpreintes([string]$Dossier) {
  $lu = Get-Champ (Read-JsonTolerant ([IO.Path]::Combine($Dossier, 'empreintes.json'))) 'fichiers'
  if ($null -eq $lu) { return 'empreintes.json' }
  return Find-Changes $Dossier @($lu.PSObject.Properties | ForEach-Object { @{ path = $_.Name; sha256 = $_.Value } })
}

# ---- Paquet HD ----

# L'index n'est digne de confiance que parce qu'il sort d'une archive dont l'empreinte est contrôlée. Ne garde que ce qui sert.
function Read-IndexHd([string]$Texte) {
  $index = ConvertFrom-Json -InputObject $Texte
  if ((Get-Champ $index 'schema') -cne 'sc-hd-content-addressed-v1') { Stop-Tache 'paquet-hd' 'Ce paquet HD est dans un format inconnu.' 'Mets à jour LOD-FR.' }
  $utiles = @($index.files | Where-Object { $_.path -cmatch '^(runtime/(assets|lib|notices)|state)/' })
  foreach ($e in $utiles) {
    if ($e.sha256 -cnotmatch '^[0-9a-f]{64}$' -or 'object', 'local' -cnotcontains $e.kind -or ($e.kind -ceq 'local' -and $script:FichiersSevered -cnotcontains $e.path.Substring(6))) {
      Stop-Tache 'paquet-hd' "Le paquet HD demande un fichier inconnu : $($e.path)" 'Mets à jour LOD-FR.'
    }
  }
  return , $utiles
}

function Get-IndexHd($Chemins, [string]$Version) {
  return , (Read-IndexHd ([IO.File]::ReadAllText((Join-Sur (Get-DossierVersion $Chemins 'hd' $Version) 'distribution-index.json'), $script:Utf8)))
}

function Copy-Controle($Entree, [string]$Chemin, $Attendu, $Progres) {
  New-Dossier ([IO.Path]::GetDirectoryName($Chemin))
  $sha = [Security.Cryptography.SHA256]::Create()
  $sortie = New-Object IO.FileStream($Chemin, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::None)
  try {
    $tampon = New-Object byte[] 1048576
    $ecrit = [long]0
    while ($ecrit -le $Attendu.bytes -and ($n = $Entree.Read($tampon, 0, $tampon.Length)) -gt 0) {
      $sortie.Write($tampon, 0, $n)
      [void]$sha.TransformBlock($tampon, 0, $n, $null, 0)
      $ecrit += $n
      Step-Progres $Progres ($Progres.Fait + $n)
      Test-Annulation
    }
    [void]$sha.TransformFinalBlock($tampon, 0, 0)
    if ($ecrit -ne $Attendu.bytes -or [BitConverter]::ToString($sha.Hash).Replace('-', '').ToLowerInvariant() -cne $Attendu.sha256) {
      Stop-Tache 'archive' "Ce fichier du paquet HD est abîmé : $($Attendu.path)" 'Recommence. Si cela se répète, le disque du PC a peut-être un problème.'
    }
  } finally { $sortie.Dispose(); $sha.Dispose() }
}

# Les deux fichiers que le paquet HD ne contient pas : dans severed/, ou dans une version HD déjà installée.
function Find-FichierSevered($Chemins, $Attendu) {
  $relatif = $Attendu.path.Substring(6)
  foreach ($endroit in @('severed', ''), @('hd', 'state')) {
    $parent = [IO.Path]::Combine($Chemins.Racine, $endroit[0])
    if (![IO.Directory]::Exists($parent)) { continue }
    foreach ($d in [IO.Directory]::GetDirectories($parent)) {
      $f = [IO.Path]::Combine($d, $endroit[1], $relatif)
      if ([IO.File]::Exists($f) -and (Get-Empreinte $f) -ceq $Attendu.sha256) { return $f }
    }
  }
  return $null
}

function Expand-PaquetHd($Chemins, [string]$Archive, [string]$Destination) {
  $zip = [IO.Compression.ZipFile]::OpenRead($Archive)
  try {
    $entree = $zip.GetEntry('distribution-index.json')
    if (!$entree -or $entree.Length -gt 2000000) { Stop-Tache 'paquet-hd' 'Le paquet HD ne contient pas sa liste de fichiers.' }
    $lecteur = New-Object IO.StreamReader($entree.Open(), $script:Utf8)
    try { $texte = $lecteur.ReadToEnd() } finally { $lecteur.Dispose() }
    $index = Read-IndexHd $texte
    $total = [long]0
    foreach ($e in $index) { $total += $e.bytes }
    $progres = New-Progres 'hd' $total
    foreach ($e in $index) {
      $chemin = Join-Sur $Destination $e.path
      if ($e.kind -ceq 'local') {
        $source = Find-FichierSevered $Chemins $e
        if (!$source) { Stop-Tache 'severed' "Il manque un fichier de Severed Chains : $($e.path.Substring(6))" "Relance l'installation." }
        $flux = [IO.File]::OpenRead($source)
      } else {
        $objet = $zip.GetEntry("objects/sha256/$($e.sha256.Substring(0, 2))/$($e.sha256)")
        if (!$objet) { Stop-Tache 'archive' "Le paquet HD est incomplet : $($e.path)" }
        $flux = $objet.Open()
      }
      try { Copy-Controle $flux $chemin $e $progres } finally { $flux.Dispose() }
    }
    Step-Progres $progres $total -Force
    # En dernier : sa présence dit que le composant est complet.
    Write-Atomique ([IO.Path]::Combine($Destination, 'distribution-index.json')) ($script:Utf8.GetBytes($texte))
  } finally { $zip.Dispose() }
}

# ---- Composants ----

<#
Pose java, severed, hd ou moteur dans <composant>/<version>. Ne fait rien s'il y est déjà, sauf avec -Remplacer.
Travaille dans <version>.tmp puis renomme : un dossier au vrai nom est toujours complet.
#>
function Install-Composant($Chemins, [string]$Id, $Composant, [switch]$Remplacer) {
  if ('java', 'severed', 'hd', 'moteur' -cnotcontains $Id) { Stop-Tache 'composant' "Composant inconnu : $Id" }
  $version = [string]$Composant.version
  $dossier = Get-DossierVersion $Chemins $Id $version
  if (!$Remplacer -and (Test-Composant $Chemins $Id $version)) { return }
  if (!(Get-Champ $Composant 'url')) { Stop-Tache 'moteur-absent' "Il manque des fichiers de LOD-FR : $Id/$version" "Décompresse de nouveau l'archive de LOD-FR dans ce dossier, en remplaçant les fichiers." }
  if ($Id -ceq 'hd' -and ![IO.Directory]::Exists([IO.Path]::Combine($Chemins.Racine, 'severed'))) { Install-Composant $Chemins 'severed' (Get-VersionsLivrees $Chemins).severed }
  $archive = Receive-Fichier $Chemins $Composant $Id
  $parent = [IO.Path]::Combine($Chemins.Racine, $Id)
  New-Dossier $parent
  Remove-Version $Chemins $Id "$version.tmp"
  $neuf = Join-Sur $parent "$version.tmp"
  Write-Pose $neuf $Id $version
  Write-Suivi 'info' @{ texte = 'Mise en place des fichiers.' }
  try {
    switch -CaseSensitive ($Id) {
      'hd' { Expand-PaquetHd $Chemins $archive $neuf }
      'java' { Expand-Archive2 $archive $neuf { param($n) $n.Substring($n.IndexOf('/') + 1) } $Id }
      'severed' { Expand-Archive2 $archive $neuf { param($n) if ($script:FichiersSevered -ccontains $n) { $n } } $Id }
      'moteur' { Expand-Archive2 $archive $neuf { param($n) if ($n -cmatch "^[^/]+/moteur/$([regex]::Escape($version))/(.+)$") { $Matches[1] } } $Id }
    }
    if ($Id -cne 'hd') { Write-Empreintes $neuf }
    if (!(Test-Composant $Chemins $Id "$version.tmp")) { Stop-Tache 'archive' "L'archive $($Composant.nom) ne contient pas ce qui est attendu." 'Mets à jour LOD-FR.' }
    if ([IO.Directory]::Exists($dossier)) {
      $e = @(Find-Inconnus $dossier @([IO.Directory]::GetFiles($neuf, '*', [IO.SearchOption]::AllDirectories) | ForEach-Object { $_.Substring($neuf.Length + 1).Replace('\', '/') }))
      if ($e.Count) { Stop-Etrangers "$Id/$version" $e }
      Remove-Version $Chemins $Id "$version.old"
    }
  } catch { Remove-Version $Chemins $Id "$version.tmp" $true; throw }
  $remplace = [IO.Directory]::Exists($dossier)
  if ($remplace) { Move-DossierSur $dossier "$dossier.old" }
  Move-DossierSur $neuf $dossier
  if ($remplace) { Remove-Version $Chemins $Id "$version.old" $true }
  # L'archive du moteur contient aussi le launcher : la mise à jour en a encore besoin.
  if ($Id -cne 'moteur') { [IO.File]::Delete($archive) }
}

# Tous les fichiers gérés de etat/ : {path relatif à etat, sha256, source}.
function Get-FichiersGeres($Chemins, [string]$VersionHd, [string]$VersionMoteur) {
  $hd = Get-DossierVersion $Chemins 'hd' $VersionHd
  foreach ($e in (Get-IndexHd $Chemins $VersionHd)) {
    if ($e.path -clike 'state/*') { @{ path = $e.path.Substring(6); sha256 = $e.sha256; source = Join-Sur $hd $e.path } }
  }
  $lang = [IO.Path]::Combine((Get-DossierVersion $Chemins 'moteur' $VersionMoteur), 'lang')
  foreach ($f in @([IO.Directory]::GetFiles($lang, '*.fr.lang') | Sort-Object)) { @{ path = 'lang/' + [IO.Path]::GetFileName($f); sha256 = Get-Empreinte $f; source = $f } }
}

function Copy-Gere($Gere, [string]$Destination) {
  $octets = [IO.File]::ReadAllBytes($Gere.source)
  Write-Atomique (Join-Sur $Destination $Gere.path) $octets
}

function Update-EtatGere($Chemins, [string]$VersionHd, [string]$VersionMoteur) {
  New-Dossier $Chemins.Etat
  $geres = @(Get-FichiersGeres $Chemins $VersionHd $VersionMoteur)
  $noms = @{}
  foreach ($g in $geres) { $noms[$g.path] = $true }
  # Un correctif abandonné par la nouvelle version serait encore appliqué. N'efface que ce qu'une autre version avait posé, à l'identique.
  $retirer = {
    param($relatif, $sha256)
    $chemin = Join-Sur $Chemins.Etat $relatif
    if ([IO.File]::Exists($chemin) -and (Get-Empreinte $chemin) -ceq $sha256) { [IO.File]::Delete($chemin) }
  }
  foreach ($d in [IO.Directory]::GetDirectories($Chemins.Hd)) {
    $autre = [IO.Path]::GetFileName($d)
    if ($autre -ceq $VersionHd -or $autre -cmatch '\.(tmp|old)$' -or !(Test-Composant $Chemins 'hd' $autre)) { continue }
    foreach ($e in (Get-IndexHd $Chemins $autre)) {
      if ($e.path -cnotlike 'state/*' -or $noms.ContainsKey($e.path.Substring(6))) { continue }
      & $retirer $e.path.Substring(6) $e.sha256
    }
  }
  foreach ($d in [IO.Directory]::GetDirectories($Chemins.Moteur)) {
    $autre = [IO.Path]::GetFileName($d)
    if ($autre -ceq $VersionMoteur -or $autre -cmatch '\.(tmp|old)$') { continue }
    $liste = Get-Champ (Read-JsonTolerant ([IO.Path]::Combine($d, 'empreintes.json'))) 'fichiers'
    if ($null -eq $liste) { continue }
    foreach ($p in $liste.PSObject.Properties) { if ($p.Name -clike 'lang/*.fr.lang' -and !$noms.ContainsKey($p.Name)) { & $retirer $p.Name $p.Value } }
  }
  foreach ($g in $geres) {
    Test-Annulation
    $chemin = Join-Sur $Chemins.Etat $g.path
    if (![IO.File]::Exists($chemin) -or (Get-Empreinte $chemin) -cne $g.sha256) { Copy-Gere $g $Chemins.Etat }
  }
}

# ---- Disques ----

# Compte les fichiers déjà écrits, sans ceux que le moteur ne compte pas non plus.
function Measure-Extraction([string]$Files) {
  $n = 0
  try {
    foreach ($f in [IO.Directory]::GetFiles($Files)) { if ('version', '.gitignore' -cnotcontains [IO.Path]::GetFileName($f)) { $n++ } }
    foreach ($d in [IO.Directory]::GetDirectories($Files)) {
      if ('patches', 'tmp' -cnotcontains [IO.Path]::GetFileName($d)) { $n += [IO.Directory]::GetFiles($d, '*', [IO.SearchOption]::AllDirectories).Length }
    }
  } catch [IO.IOException] { }
  return $n
}

# Un dossier provisoire encore ouvert ne doit pas cacher le résultat : il sera effacé à la prochaine installation.
function Remove-Provisoire($Chemins, [string]$Nom) {
  try { Remove-DossierSur $Chemins.Racine $Nom }
  catch { Write-Suivi 'attention' @{ texte = "Le dossier provisoire $Nom n'a pas pu être effacé. Il le sera à la prochaine installation." } }
}

# Une lecture dans OneDrive peut durer : l'annulation est vue pendant l'attente.
function Read-Bloc($Flux, [byte[]]$Tampon) {
  Test-Annulation
  $lecture = $Flux.ReadAsync($Tampon, 0, $Tampon.Length)
  while (!$lecture.IsCompleted) {
    [void][Threading.Tasks.Task]::WaitAny([Threading.Tasks.Task[]]@($lecture), 200)
    Test-Annulation
  }
  return $lecture.GetAwaiter().GetResult()
}

# Rend les 4 chemins à donner au moteur. Les images qu'il ne peut pas lire sur place sont copiées, l'original est seulement lu.
function Copy-Images($Chemins, [object[]]$Images) {
  $aCopier = @($Images | Where-Object { $_.copie })
  if ($aCopier.Count) {
    $total = [long]0
    foreach ($d in $aCopier) { $total += $d.octets }
    Write-Suivi 'info' @{ texte = "Copie de tes images dans le dossier du jeu ($($aCopier.Count) sur 4). Elle sera effacée ensuite." }
    New-Dossier (Join-Sur $Chemins.Racine 'disques-copie.tmp')
    $progres = New-Progres 'disques' $total
    $tampon = New-Object byte[] 1048576
  }
  foreach ($d in $Images) {
    if (!$d.copie) { $d.chemin; continue }
    $copie = Join-Sur $Chemins.Racine "disques-copie.tmp/copie-cd$($d.numero).bin"
    $echec = { Stop-Tache 'disque-copie' "Le disque $($d.numero) n'a pas pu être lu : $([IO.Path]::GetFileName($d.chemin))." $script:AideCloud }
    $flux = $null
    $sortie = $null
    try {
      try { $flux = New-Object IO.FileStream($d.chemin, [IO.FileMode]::Open, [IO.FileAccess]::Read, ([IO.FileShare]::ReadWrite -bor [IO.FileShare]::Delete)) } catch { & $echec }
      $sortie = New-Object IO.FileStream($copie, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::None)
      while ($true) {
        try { $n = Read-Bloc $flux $tampon } catch [OperationCanceledException] { throw } catch { & $echec }
        if ($n -le 0) { break }
        $sortie.Write($tampon, 0, $n)
        Step-Progres $progres ($progres.Fait + $n)
      }
    } finally { if ($sortie) { $sortie.Dispose() }; if ($flux) { $flux.Dispose() } }
    $controle = Get-Disque $copie
    if ((New-Object IO.FileInfo($copie)).Length -ne $d.octets -or $controle.numero -ne $d.numero) { Stop-Tache 'disque-copie' "La copie du disque $($d.numero) est incomplète ou abîmée." $script:AideCloud }
    $copie
  }
  if ($aCopier.Count) { Step-Progres $progres $total -Force }
}

# Parmi plus de 100000 fichiers, rien ne dit si l'un d'eux est au joueur. On n'efface donc jamais disques/ : il change de nom. Rend ce nom, ou $null.
function Move-DisquesDeCote($Chemins) {
  Assert-Notre $Chemins.Racine @('disques')
  if (![IO.Directory]::Exists($Chemins.Disques)) { return $null }
  # Pas de recherche dans les sous-dossiers : elle les garderait ouverts, et Windows refuserait de changer le nom.
  if (![IO.Directory]::GetFileSystemEntries($Chemins.Disques).Length) { [IO.Directory]::Delete($Chemins.Disques); return $null }
  $base = 'disques.avant-' + [DateTime]::Now.ToString('yyyyMMdd-HHmmss', [Globalization.CultureInfo]::InvariantCulture)
  $nom = $base
  for ($i = 2; [IO.Directory]::Exists([IO.Path]::Combine($Chemins.Racine, $nom)); $i++) { $nom = "${base}_$i" }
  Move-DossierSur $Chemins.Disques (Join-Sur $Chemins.Racine $nom)
  return $nom
}

# $Images : les 4 disques rendus par Assert-Disques.
function Install-Disques($Chemins, $Versions, [object[]]$Images) {
  # Hors de disques.tmp : le moteur refuse une image placée dans son dossier de sortie.
  try { Invoke-Extraction $Chemins $Versions @(Copy-Images $Chemins $Images) }
  finally { Remove-Provisoire $Chemins 'disques-copie.tmp' }
}

function Invoke-Extraction($Chemins, $Versions, [string[]]$Images) {
  Remove-DossierSur $Chemins.Racine 'disques.tmp'
  $neuf = Join-Sur $Chemins.Racine 'disques.tmp'
  New-Dossier $neuf
  [IO.File]::WriteAllText([IO.Path]::Combine($neuf, '.setup-extraction-v1'), 'lod-fr')
  foreach ($g in @(Get-FichiersGeres $Chemins $Versions.hd $Versions.moteur)) {
    if ($g.path -cmatch '^(patches/|lang/|gfx/fonts/|log4j2\.xml$)') { Copy-Gere $g $neuf }
  }
  $files = [IO.Path]::Combine($neuf, 'files')
  $progres = New-Progres 'disques' $script:NombreFichiersDisques 'elements'
  $phases = [ordered]@{
    'Populating initial file tree' = 'Lecture des 4 disques. La barre ne bougera que plus tard, à l''écriture des fichiers.'
    'Performing leaf transformations' = 'Conversion des fichiers. Cette partie est longue.'
    'Replacements completed' = 'Écriture des fichiers du jeu.'
    'Applying script patches' = 'Application des correctifs.'
    'Applied \d+ script patches' = 'Contrôle des fichiers écrits.'
  }
  $suivi = @{ Chrono = [Diagnostics.Stopwatch]::StartNew(); Prochain = [long]1000 }
  $rappels = @{
    Ligne = { param($ligne) foreach ($motif in $phases.Keys) { if ($ligne -cmatch $motif) { Write-Suivi 'info' @{ texte = $phases[$motif] } } } }
    Battement = {
      if ($suivi.Chrono.ElapsedMilliseconds -lt $suivi.Prochain) { return }
      $avant = $suivi.Chrono.ElapsedMilliseconds
      Step-Progres $progres ([Math]::Min((Measure-Extraction $files), $progres.Total))
      $apres = $suivi.Chrono.ElapsedMilliseconds
      # Compter plus de 100000 fichiers prend du temps sur un disque lent : jamais plus d'un dixième du temps.
      $suivi.Prochain = $apres + [Math]::Max(1000, 10 * ($apres - $avant))
    }
  }
  $journal = New-Journal $Chemins 'disques'
  $arguments = @(Get-OptionsJava '3g') + @('-cp', (Get-Classpath $Versions.moteur $Versions.hd), 'legend.game.release.ReleaseExtraction', (ConvertTo-Base64Utf8 $neuf)) + @($Images | ForEach-Object { ConvertTo-Base64Utf8 $_ })
  try {
    $r = Invoke-Java (Get-CheminJava $Chemins $Versions.java) $neuf $arguments $journal $rappels
    if ($r.code -ne 0 -or !(Test-DonneesDisques @{ Fichiers = $files })) {
      $tout = $r.lignes -join "`n"
      $texte = 'La lecture des disques a échoué.'; $aide = "$(Format-RaisonMoteur (Get-RaisonMoteur $r.lignes)) Reprends l'installation. Si ça se répète, une de tes images de disque est peut-être abîmée : copie-la à nouveau."
      if ($tout -cmatch 'OutOfMemoryError|Ran out of memory') { $texte = 'La lecture des disques a échoué : le PC manque de mémoire. Ferme les autres programmes, puis recommence.'; $aide = '' }
      elseif ($tout -cmatch 'not enough space|No space left|Espace insuffisant') { $texte = 'La lecture des disques a échoué : il ne reste plus de place.'; $aide = 'Libère de la place, puis reprends l''installation.' }
      elseif ($tout -cmatch 'not the expected French version') { $texte = "La lecture des disques a échoué : le disque 1 n'est pas l'édition française attendue (SCES-03044)."; $aide = 'Choisis un autre disque 1, puis recommence.' }
      Stop-Tache 'extraction' $texte "$aide`nJournal : $journal"
    }
    Step-Progres $progres ([Math]::Min((Measure-Extraction $files), $progres.Total)) -Force
    # L'extraction vient d'appliquer les corrections de scripts de cette version.
    Write-MarqueScripts $files $Versions
  } catch {
    Write-Suivi 'info' @{ texte = 'Nettoyage des fichiers provisoires.' }
    Remove-Provisoire $Chemins 'disques.tmp'
    throw
  }
  # Le moteur a contrôlé ces fichiers : disques/ n'existe qu'à partir d'ici.
  $cote = Move-DisquesDeCote $Chemins
  if ($cote) { Write-Suivi 'attention' @{ texte = "Les anciennes données de tes disques sont gardées dans le dossier $cote. Si tu n'y avais rien ajouté, tu peux l'effacer." } }
  New-Dossier $Chemins.Disques
  Move-DossierSur $files $Chemins.Fichiers
  Remove-Provisoire $Chemins 'disques.tmp'
}

# ---- Installation complète ----

# $Images : les disques à lire, rendus par Assert-Disques.
function Get-EspaceNecessaire($Chemins, $Composants, $Demande, [object[]]$Images = @()) {
  $total = [long]0
  foreach ($id in 'java', 'severed', 'hd') {
    $c = $Composants.$id
    if (Test-Composant $Chemins $id $c.version) { continue }
    $deja = [long]0
    foreach ($nom in $c.nom, ($c.sha256 + '.partiel')) {
      $f = [IO.Path]::Combine($Chemins.Telechargements, $nom)
      if ([IO.File]::Exists($f)) { $deja = [Math]::Max($deja, (New-Object IO.FileInfo($f)).Length) }
    }
    $total += [Math]::Max([long]0, $c.octets - $deja) + [long](Get-Champ $c 'octetsInstalles' ($c.octets * $script:Deplie[$id]))
  }
  if (!(Test-DonneesDisques $Chemins)) { $total += $script:OctetsDisques }
  foreach ($d in $Images) { if ($d.copie) { $total += $d.octets } }
  $pack = Get-Champ $Demande 'pack4k'
  if ((Get-Champ $pack 'choisi' $false) -and (Get-Command 'Get-EspacePack4K' -CommandType Function -ErrorAction SilentlyContinue)) { $total += [long](Get-EspacePack4K $Chemins $pack) }
  return $total
}

function New-Raccourci($Chemins) {
  $bureau = [Environment]::GetFolderPath([Environment+SpecialFolder]::DesktopDirectory)
  $lien = (New-Object -ComObject WScript.Shell).CreateShortcut([IO.Path]::Combine($bureau, 'Legend of Dragoon FR.lnk'))
  $lien.TargetPath = [IO.Path]::Combine($Chemins.Racine, 'Legend of Dragoon FR.cmd')
  $lien.WorkingDirectory = $Chemins.Racine
  # Réduite : la fenêtre noire du .cmd ne s'affiche pas devant.
  $lien.WindowStyle = 7
  $icone = [IO.Path]::Combine($Chemins.Launcher, 'images', 'icone.ico')
  if ([IO.File]::Exists($icone)) { $lien.IconLocation = "$icone,0" }
  $lien.Save()
}

function Assert-Racine($Chemins) {
  $r = $Chemins.Racine
  if (Test-CheminLong $r) { Stop-Tache 'chemin-long' "Le chemin de ce dossier est trop long ($($r.Length) caractères)." 'Déplace le dossier LOD-FR dans un endroit plus court, par exemple C:\Jeux, puis recommence.' }
  if (Find-Lien $r) { Stop-Tache 'racine-lien' 'Ce dossier est dans OneDrive ou derrière un lien. Le jeu refuserait de démarrer.' 'Déplace le dossier LOD-FR dans un dossier normal, par exemple C:\Jeux, puis recommence.' }
}

function Install-Tout($Chemins, $Demande) {
  Assert-Racine $Chemins
  # Restes d'une coupure : à enlever avant de mesurer la place.
  foreach ($nom in 'disques.tmp', 'disques-copie.tmp') { Remove-DossierSur $Chemins.Racine $nom }
  $c = Get-VersionsLivrees $Chemins
  $versions = [ordered]@{ moteur = $c.moteur.version; hd = $c.hd.version; java = $c.java.version; severed = $c.severed.version }
  $pack = Get-Champ $Demande 'pack4k'
  $avecPack = [bool](Get-Champ $pack 'choisi' $false)
  $avecRaccourci = [bool](Get-Champ $Demande 'raccourci' $false)
  Install-Composant $Chemins 'moteur' $c.moteur
  $images = @()
  if (!(Test-DonneesDisques $Chemins)) {
    $images = @(Assert-Disques @(Get-Champ $Demande 'disques' @()) $Chemins)
    Assert-Notre $Chemins.Racine @('disques')
  }
  $place = Get-EspaceNecessaire $Chemins $c $Demande $images
  if ($place) { Write-Suivi 'info' @{ texte = ('Place nécessaire sur ce disque : {0:N1} Go.' -f ($place / 1e9)) } }
  Assert-Espace $Chemins.Racine $place

  $sur = 6 + [int]$avecRaccourci + [int]$avecPack
  $n = 0
  $deja = { Write-Suivi 'info' @{ texte = 'Déjà fait.' } }
  foreach ($e in @('java', 'Installation de Java'), @('severed', 'Fichiers de Severed Chains'), @('hd', 'Modèles HD')) {
    $n++
    Write-Etape $e[0] $e[1] $n $sur
    if (Test-Composant $Chemins $e[0] $versions[$e[0]]) { & $deja } else { Install-Composant $Chemins $e[0] $c.($e[0]) }
  }
  Write-Etape 'disques' 'Lecture de tes 4 disques' (++$n) $sur
  if ($images.Count) { Install-Disques $Chemins $versions $images } else { & $deja }
  Write-Etape 'etat' 'Préparation du jeu' (++$n) $sur
  Update-EtatGere $Chemins $versions.hd $versions.moteur
  Write-Etape 'controle' 'Contrôle final' (++$n) $sur
  $i = Read-Installation $Chemins
  $pareil = $i.disques -ceq $script:MarqueDisques
  foreach ($id in $versions.Keys) { if ($i.versions[$id] -cne $versions[$id]) { $pareil = $false } }
  if ($pareil) { & $deja }
  else {
    $r = Test-Moteur $Chemins $versions 'hd'
    if (!$r.ok) { Stop-Tache 'controle' "Le contrôle final a échoué. Le jeu n'est pas prêt." "$(Format-RaisonMoteur $r.raison) Reprends l'installation. Si ça se répète, signale-le sur la page du projet avec le journal.`nJournal : $($r.journal)" }
    # Le moteur livré dans l'archive n'a pas encore de liste d'empreintes. Il vient de prouver qu'il marche.
    $moteur = Get-DossierVersion $Chemins 'moteur' $versions.moteur
    if (![IO.File]::Exists([IO.Path]::Combine($moteur, 'empreintes.json'))) { Write-Empreintes $moteur }
    if (!(Test-Pose $moteur 'moteur' $versions.moteur)) { Write-Pose $moteur 'moteur' $versions.moteur }
    foreach ($id in $versions.Keys) { $i.versions[$id] = $versions[$id] }
    $i.disques = $script:MarqueDisques
    Write-Json $Chemins.Installation $i
  }
  if ($avecRaccourci) {
    Write-Etape 'raccourci' 'Raccourci sur le Bureau' (++$n) $sur
    try { New-Raccourci $Chemins } catch { Write-Suivi 'attention' @{ texte = "Le raccourci n'a pas pu être créé. Ouvre « Legend of Dragoon FR.cmd » dans le dossier du jeu." } }
  }
  if ($avecPack) {
    Write-Etape 'pack4k' 'Pack 4K' (++$n) $sur
    if (Get-Command 'Install-Pack4K' -CommandType Function -ErrorAction SilentlyContinue) {
      [void](Install-Pack4K $Chemins $pack)
      $choix = @{ actif = $true }
      if ($null -ne (Get-Champ $pack 'groupes')) { $choix.groupes = @($pack.groupes) }
      [void](Set-Reglages $Chemins @{ reglages = @{ pack4k = $choix } })
    } else { Write-Suivi 'attention' @{ texte = "Le pack 4K n'est pas disponible dans cette version." } }
  }
  return Get-EtatInstallation $Chemins
}

# ---- Vérifier et réparer ----

function Test-Installation($Chemins, $Demande) {
  $reparer = [bool](Get-Champ $Demande 'reparer' $false)
  $i = Read-Installation $Chemins
  $v = $i.versions
  if (!$v.moteur -or !$v.hd -or !$v.java) { Stop-Tache 'pas-installe' "Le jeu n'est pas encore installé." "Lance d'abord l'installation." }
  $livres = Get-VersionsLivrees $Chemins
  $problemes = New-Object System.Collections.Generic.List[string]
  $repares = New-Object System.Collections.Generic.List[string]
  $noms = [ordered]@{ java = 'Java'; moteur = 'le moteur du jeu'; hd = 'les modèles HD' }
  $sain = $true
  $n = 0
  $sur = 5 + [int][bool]$v.pack4k
  foreach ($id in $noms.Keys) {
    Write-Etape $id "Contrôle : $($noms[$id])" (++$n) $sur
    $changes = @('tout')
    if (Test-Composant $Chemins $id $v[$id]) {
      $dossier = Get-DossierVersion $Chemins $id $v[$id]
      if ($id -ceq 'hd') {
        try { $index = Get-IndexHd $Chemins $v.hd } catch [OperationCanceledException] { throw } catch { $index = $null }
        if ($null -ne $index) {
          $total = [long]0
          foreach ($e in $index) { $total += $e.bytes }
          $changes = @(Find-Changes $dossier $index (New-Progres 'hd' $total))
        }
      } else { $changes = @(Find-ChangesEmpreintes $dossier) }
    }
    if (!$changes.Count) { continue }
    $problemes.Add($(if ($changes[0] -ceq 'tout') { "Il manque des fichiers : $($noms[$id])." } else { "Fichiers absents ou abîmés dans $($noms[$id]) : $($changes.Count), par exemple $($changes[0])." }))
    $composant = $livres.$id
    if (!$reparer) { $sain = $false }
    elseif ($composant.version -cne $v[$id] -or !(Get-Champ $composant 'url')) {
      $sain = $false
      $problemes.Add("Pour réparer $($noms[$id]), décompresse de nouveau l'archive de LOD-FR dans ce dossier, puis relance l'installation.")
    } else {
      Install-Composant $Chemins $id $composant -Remplacer
      $repares.Add("Réinstallé : $($noms[$id]).")
    }
  }

  Write-Etape 'etat' 'Contrôle : les fichiers de réglage du moteur' (++$n) $sur
  if ($sain) {
    $changes = @(Find-Changes $Chemins.Etat @(Get-FichiersGeres $Chemins $v.hd $v.moteur))
    if ($changes.Count) {
      $problemes.Add("Fichiers absents ou abîmés dans etat : $($changes.Count), par exemple $($changes[0]).")
      if ($reparer) { Update-EtatGere $Chemins $v.hd $v.moteur; $repares.Add('Fichiers remis en place dans etat. Tes sauvegardes sont intactes.') } else { $sain = $false }
    }
  }

  Write-Etape 'disques' 'Contrôle : les données de tes disques' (++$n) $sur
  $abimes = !(Test-DonneesDisques $Chemins)
  if (!$abimes -and $sain) {
    $r = Test-Moteur $Chemins $v 'native'
    # Le reste vient d'être contrôlé : un refus qui parle de disques/ ou de l'extraction vise ces données.
    if (!$r.ok -and ($r.raison -cmatch 'extracted|native-data|French discs' -or $r.raison.Contains($Chemins.Fichiers))) { $abimes = $true }
    elseif (!$r.ok) { $problemes.Add("Le moteur refuse de démarrer. $(Format-RaisonMoteur $r.raison) Journal : $($r.journal)") }
  }
  if ($abimes) {
    $problemes.Add("Les données de tes disques sont abîmées ou absentes. Relance l'installation et choisis tes 4 disques : seule cette partie sera refaite.")
    # Sans cela, l'installation les croirait bonnes et sauterait l'étape.
    if ($reparer) {
      $cote = Move-DisquesDeCote $Chemins; $i.disques = $null; Write-Json $Chemins.Installation $i
      if ($cote) { $problemes.Add("Les anciennes données sont gardées dans le dossier $cote. Si tu n'y avais rien ajouté, tu peux l'effacer.") }
    }
  }

  if ($v.pack4k -and (Get-Command 'Test-Pack4K' -CommandType Function -ErrorAction SilentlyContinue)) {
    Write-Etape 'pack4k' 'Contrôle : le pack 4K' (++$n) $sur
    $p = Test-Pack4K $Chemins $reparer
    foreach ($t in @(Get-Champ $p 'problemes' @())) { $problemes.Add($t) }
    foreach ($t in @(Get-Champ $p 'repares' @())) { $repares.Add($t) }
  }
  return [ordered]@{ problemes = $problemes.ToArray(); repares = $repares.ToArray() }
}
