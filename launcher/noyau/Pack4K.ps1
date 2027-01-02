# Pack 4K de qmqz : lecture du zip à distance ou sur le disque, téléchargement des seuls fichiers qui manquent, options du jeu.
# launcher/pack4k.json (tools/french/catalogue_4k.py) dit quels fichiers prendre et leurs empreintes.

# En dessous de cet écart, lire et jeter coûte moins qu'une nouvelle demande au serveur.
$script:Saut4K = [long]4MB

# ---- Sources : un zip sur le disque ou une adresse, lus par plages ----

function Stop-Archive([string]$Raison) { Stop-Tache 'archive' "Ce fichier zip ne peut pas être utilisé : $Raison." 'Télécharge à nouveau le pack 4K, puis choisis le fichier .zip complet.' }

function Open-SourceFichier([string]$Archive) {
  if (![IO.File]::Exists($Archive)) { Stop-Tache 'archive-absente' "Le fichier du pack 4K est introuvable : $Archive" 'Choisis à nouveau le fichier .zip.' }
  $flux = New-Object IO.FileStream($Archive, [IO.FileMode]::Open, [IO.FileAccess]::Read, [IO.FileShare]::Read, 1048576)
  return @{ Genre = 'fichier'; Flux = $flux; Taille = $flux.Length; Reponse = $null }
}

# Interroge l'adresse avec un seul octet : taille, nom et date du fichier.
function Open-SourceHttp([string]$Url, [int]$Secondes = 60) {
  $client = New-ClientHttp
  $client.Timeout = [TimeSpan]::FromSeconds($Secondes)
  return @{ Genre = 'http'; Client = $client; Url = $Url; Taille = [long]0; Nom = $null; Modifie = $null; Reponse = $null }
}

function Close-Reponse($Source) { if ($Source.Reponse) { $Source.Reponse.Dispose(); $Source.Reponse = $null } }

function Close-Source($Source) {
  Close-Reponse $Source
  if ($Source.Genre -eq 'fichier') { $Source.Flux.Dispose() } else { $Source.Client.Dispose() }
}

# Rend un flux placé sur $Debut. Le serveur doit répondre 206 avec la bonne plage : Drive envoie une page web quand il refuse.
function Open-Plage($Source, [long]$Debut, [long]$Longueur) {
  if ($Source.Genre -eq 'fichier') { [void]$Source.Flux.Seek($Debut, [IO.SeekOrigin]::Begin); return $Source.Flux }
  Close-Reponse $Source
  $reponse = Send-Requete $Source.Client $Source.Url (New-Object Net.Http.Headers.RangeHeaderValue($Debut, ($Debut + $Longueur - 1)))
  $Source.Reponse = $reponse
  $code = [int]$reponse.StatusCode
  if ($code -ge 500 -or $code -eq 408) { throw (New-Object IO.IOException("Réponse $code du serveur")) }
  $plage = $reponse.Content.Headers.ContentRange
  $type = $reponse.Content.Headers.ContentType
  if ($code -ne 206 -or !$plage -or !$plage.HasLength -or $plage.From -ne $Debut -or ($type -and $type.MediaType -eq 'text/html')) {
    Stop-Tache 'refus' "Le serveur n'a pas donné le fichier (réponse $code)."
  }
  if ($Source.Taille -and $plage.Length -ne $Source.Taille) { Stop-Tache 'pack-change' 'Le pack 4K vient de changer chez son auteur.' 'Recommence l''installation du pack.' }
  if (!$Source.Taille) {
    $Source.Taille = [long]$plage.Length
    $disposition = $reponse.Content.Headers.ContentDisposition
    if ($disposition -and $disposition.FileName) { $Source.Nom = $disposition.FileName.Trim('"') }
    if ($reponse.Content.Headers.LastModified) { $Source.Modifie = $reponse.Content.Headers.LastModified.UtcDateTime.ToString('yyyy-MM-ddTHH:mm:ssZ', [Globalization.CultureInfo]::InvariantCulture) }
  }
  return $reponse.Content.ReadAsStreamAsync().GetAwaiter().GetResult()
}

# ---- Lecteur : avance dans une source, et reprend tout seul au même octet après une coupure ----

function New-Lecteur($Source) { return @{ Source = $Source; Flux = $null; Position = [long]0; Fin = [long]0; Echecs = 0; Rebut = (New-Object byte[] 262144) } }

function Close-Lecteur($Lecteur) { $Lecteur.Flux = $null; Close-Reponse $Lecteur.Source }

# Va lire [$Debut, $Fin[. Garde le flux ouvert si la suite est juste devant.
function Set-Lecteur($Lecteur, [long]$Debut, [long]$Fin) {
  if ($Lecteur.Flux -and $Fin -le $Lecteur.Fin -and $Debut -ge $Lecteur.Position -and $Debut - $Lecteur.Position -le $script:Saut4K) {
    while ($Lecteur.Position -lt $Debut) { [void](Read-Lecteur $Lecteur $Lecteur.Rebut 0 ($Debut - $Lecteur.Position)) }
    return
  }
  Close-Lecteur $Lecteur
  $Lecteur.Position = $Debut
  $Lecteur.Fin = $Fin
}

# Lit au moins un octet, au plus $Max. Rend le nombre lu.
function Read-Lecteur($Lecteur, [byte[]]$Tampon, [int]$Place, [long]$Max) {
  $n = [int][Math]::Min([Math]::Min($Max, $Lecteur.Fin - $Lecteur.Position), [long]($Tampon.Length - $Place))
  if ($n -le 0) { Stop-Archive 'il est incomplet' }
  while ($true) {
    Test-Annulation
    $lu = 0
    try {
      if (!$Lecteur.Flux) { $Lecteur.Flux = Open-Plage $Lecteur.Source $Lecteur.Position ($Lecteur.Fin - $Lecteur.Position) }
      # Le réseau donne de petits morceaux : on remplit le tampon avant de le rendre, sinon PowerShell devient le frein.
      $flux = $Lecteur.Flux
      while ($lu -lt $n) {
        $lecture = $flux.ReadAsync($Tampon, $Place + $lu, $n - $lu)
        if (!$lecture.Wait(60000)) { throw (New-Object IO.IOException('Le serveur ne répond plus')) }
        $morceau = $lecture.Result
        if ($morceau -le 0) { throw (New-Object IO.IOException('Le fichier s''arrête trop tôt')) }
        $lu += $morceau
      }
      $Lecteur.Position += $lu
      $Lecteur.Echecs = 0
      return $lu
    } catch {
      # Ce qui est arrivé avant la coupure est bon à prendre. L'appel suivant rouvrira la suite.
      if ($lu) { Close-Lecteur $Lecteur; $Lecteur.Position += $lu; $Lecteur.Echecs = 0; return $lu }
      $e = $_.Exception
      while ($e.InnerException) { $e = $e.InnerException }
      Close-Lecteur $Lecteur
      if ($e.Data['code']) { throw $e }
      if ($Lecteur.Source.Genre -eq 'fichier') { Stop-Archive $e.Message }
      Test-Annulation
      $Lecteur.Echecs++
      if ($Lecteur.Echecs -ge 6) { Stop-Tache 'telechargement' "Le téléchargement du pack 4K a échoué : $($e.Message)" 'Vérifie ta connexion, puis recommence. Le téléchargement reprendra où il en était.' }
      Start-Sleep -Milliseconds ([Math]::Min(500 * [Math]::Pow(2, $Lecteur.Echecs), 15000))
    }
  }
}

function Read-Exact($Lecteur, [int]$Nombre) {
  $octets = New-Object byte[] $Nombre
  $fait = 0
  while ($fait -lt $Nombre) { $fait += Read-Lecteur $Lecteur $octets $fait ($Nombre - $fait) }
  return , $octets
}

# ---- Répertoire central du zip ----

function Get-U16([byte[]]$O, [int]$P) { return [int][BitConverter]::ToUInt16($O, $P) }
function Get-U32([byte[]]$O, [int]$P) { return [long][BitConverter]::ToUInt32($O, $P) }
function Get-U64([byte[]]$O, [int]$P) {
  $v = [BitConverter]::ToInt64($O, $P)
  if ($v -lt 0) { Stop-Archive 'son sommaire est abîmé' }
  return $v
}

# Rend les fichiers du zip dans l'ordre où ils y sont rangés. Refuse tout ce qui n'est pas simple et cohérent.
function Read-Centrale($Lecteur, [string]$Racine) {
  $taille = $Lecteur.Source.Taille
  if ($taille -lt 22) { Stop-Archive 'ce n''est pas un zip' }
  $debutQueue = [Math]::Max([long]0, $taille - 65557)
  Set-Lecteur $Lecteur $debutQueue $taille
  $queue = Read-Exact $Lecteur ([int]($taille - $debutQueue))
  $p = $queue.Length - 22
  while ($p -ge 0 -and !($queue[$p] -eq 0x50 -and (Get-U32 $queue $p) -eq 0x06054b50 -and $p + 22 + (Get-U16 $queue ($p + 20)) -eq $queue.Length)) { $p-- }
  if ($p -lt 0) { Stop-Archive 'ce n''est pas un zip complet' }
  $nombre = [long](Get-U16 $queue ($p + 10)); $longueur = Get-U32 $queue ($p + 12); $debut = Get-U32 $queue ($p + 16)
  $finCentrale = $debutQueue + $p
  if ($p -ge 20 -and (Get-U32 $queue ($p - 20)) -eq 0x07064b50) {
    $finCentrale = Get-U64 $queue ($p - 12)
    if ($finCentrale -gt $debutQueue + $p - 76) { Stop-Archive 'son sommaire est abîmé' }
    Set-Lecteur $Lecteur $finCentrale ($finCentrale + 56)
    $z = Read-Exact $Lecteur 56
    if ((Get-U32 $z 0) -ne 0x06064b50 -or (Get-U32 $z 16) -ne 0 -or (Get-U32 $z 20) -ne 0) { Stop-Archive 'son sommaire est abîmé' }
    $nombre = Get-U64 $z 32; $longueur = Get-U64 $z 40; $debut = Get-U64 $z 48
  } elseif ((Get-U16 $queue ($p + 4)) -ne 0 -or (Get-U16 $queue ($p + 6)) -ne 0) { Stop-Archive 'il est en plusieurs morceaux' }
  if ($longueur -gt 64MB -or $nombre * 46 -gt $longueur -or $debut + $longueur -ne $finCentrale) { Stop-Archive 'son sommaire est abîmé' }
  if (!$longueur) { return }

  Set-Lecteur $Lecteur $debut ($debut + $longueur)
  $c = Read-Exact $Lecteur ([int]$longueur)
  $vus = New-Object 'System.Collections.Generic.HashSet[string]' ([StringComparer]::OrdinalIgnoreCase)
  $entrees = New-Object System.Collections.Generic.List[object]
  $p = 0
  for ($i = 0; $i -lt $nombre; $i++) {
    if ($p + 46 -gt $c.Length -or (Get-U32 $c $p) -ne 0x02014b50) { Stop-Archive 'son sommaire est abîmé' }
    $drapeaux = Get-U16 $c ($p + 8); $methode = Get-U16 $c ($p + 10)
    $comprime = Get-U32 $c ($p + 20); $octets = Get-U32 $c ($p + 24); $place = Get-U32 $c ($p + 42)
    $n = Get-U16 $c ($p + 28); $m = Get-U16 $c ($p + 30); $suite = $p + 46 + $n + $m + (Get-U16 $c ($p + 32))
    if ($suite -gt $c.Length) { Stop-Archive 'son sommaire est abîmé' }
    $codage = if ($drapeaux -band 0x800) { $script:Utf8 } else { [Text.Encoding]::GetEncoding(28591) }
    $nom = $codage.GetString($c, $p + 46, $n)
    # Zip64 : les valeurs trop grandes pour 32 bits sont dans un champ à part, dans cet ordre.
    $x = $p + 46 + $n; $finExtra = $x + $m
    while ($x + 4 -le $finExtra) {
      $genre = Get-U16 $c $x; $l = Get-U16 $c ($x + 2); $x += 4
      if ($x + $l -gt $finExtra) { Stop-Archive 'son sommaire est abîmé' }
      if ($genre -eq 1) {
        $q = $x
        if ($octets -eq 4294967295) { if ($q + 8 -gt $x + $l) { Stop-Archive 'son sommaire est abîmé' }; $octets = Get-U64 $c $q; $q += 8 }
        if ($comprime -eq 4294967295) { if ($q + 8 -gt $x + $l) { Stop-Archive 'son sommaire est abîmé' }; $comprime = Get-U64 $c $q; $q += 8 }
        if ($place -eq 4294967295) { if ($q + 8 -gt $x + $l) { Stop-Archive 'son sommaire est abîmé' }; $place = Get-U64 $c $q }
      }
      $x += $l
    }
    if ($drapeaux -band 0x2041) { Stop-Archive 'il est protégé par un mot de passe' }
    [void](Join-Sur $Racine $nom.TrimEnd('/'))
    if (!$vus.Add($nom)) { Stop-Archive "il contient deux fois $nom" }
    if ($methode -ne 0 -and $methode -ne 8) { Stop-Archive "$nom est compressé d'une façon inconnue" }
    if ($methode -eq 0 -and $comprime -ne $octets) { Stop-Archive 'son sommaire est abîmé' }
    $entrees.Add(@{ Nom = $nom; Debut = $place; Comprime = $comprime; Octets = $octets; Crc = ('{0:x8}' -f (Get-U32 $c ($p + 16))); Methode = $methode; Fiche = $debut + $p; Limite = [long]0; Fin = [long]0 })
    $p = $suite
  }
  if ($p -ne $c.Length) { Stop-Archive 'son sommaire est abîmé' }
  $tries = @($entrees | Sort-Object { $_.Debut })
  for ($i = 0; $i -lt $tries.Count; $i++) {
    $e = $tries[$i]
    $e.Limite = if ($i + 1 -lt $tries.Count) { $tries[$i + 1].Debut } else { $debut }
    if ($e.Debut + 30 + $e.Comprime -gt $e.Limite) { Stop-Archive 'ses fichiers se chevauchent' }
  }
  return $tries
}

# Lit l'en-tête placé devant le contenu et rend la position du contenu.
function Read-EnTete($Lecteur, $Entree) {
  $h = Read-Exact $Lecteur 30
  $n = Get-U16 $h 26; $m = Get-U16 $h 28
  $debut = $Entree.Debut + 30 + $n + $m
  if ((Get-U32 $h 0) -ne 0x04034b50 -or (Get-U16 $h 8) -ne $Entree.Methode -or $debut + $Entree.Comprime -gt $Entree.Limite) { Stop-Archive "$($Entree.Nom) est abîmé" }
  [void](Read-Exact $Lecteur ($n + $m))
  return $debut
}

# ---- Catalogue et état du pack ----

function Read-Catalogue4K($Chemins) {
  $c = Read-Json ([IO.Path]::Combine($Chemins.Launcher, 'pack4k.json'))
  if ((Get-Champ $c 'schema') -ne 1) { Stop-Tache 'catalogue' 'La liste du pack 4K est absente ou abîmée.' 'Télécharge à nouveau le launcher.' }
  return $c
}

function Get-FichiersGroupes($Catalogue, [string[]]$Groupes) { return @($Catalogue.fichiers | Where-Object { $Groupes -ccontains $_.groupe }) }

# Fichiers présents : chemin relatif avec des barres obliques, et leurs informations. Une seule lecture des dossiers, rapide.
function Get-Presents4K($Chemins) {
  $presents = @{}
  $racine = New-Object IO.DirectoryInfo($Chemins.Pack4k)
  if (!$racine.Exists) { return $presents }
  $debut = $racine.FullName.TrimEnd('\', '/').Length + 1
  foreach ($f in $racine.EnumerateFiles('*', [IO.SearchOption]::AllDirectories)) {
    if (!($f.Attributes -band [IO.FileAttributes]::ReparsePoint)) { $presents[$f.FullName.Substring($debut).Replace('\', '/')] = $f }
  }
  return $presents
}

function Test-Taille4K($Presents, $Fichier) { return ($Presents.ContainsKey($Fichier.chemin) -and $Presents[$Fichier.chemin].Length -eq $Fichier.octets) }

# etat.json : les groupes voulus, et les fichiers dont l'empreinte a déjà été contrôlée, avec leur taille et leur date.
function Read-Etat4K($Chemins) {
  $etat = @{ Groupes = @(); Verifies = @{} }
  $lu = $null
  try { $lu = Read-Json ([IO.Path]::Combine($Chemins.Pack4k, 'etat.json')) } catch { Write-Suivi 'attention' @{ texte = 'Le suivi du pack 4K était abîmé. Ses fichiers seront contrôlés à nouveau.' } }
  if ($lu) {
    $etat.Groupes = @(Get-Champ $lu 'groupes' @())
    foreach ($p in (Get-Champ $lu 'verifies' (New-Object psobject)).PSObject.Properties) { $etat.Verifies[$p.Name] = $p.Value }
  }
  return $etat
}

function Save-Etat4K($Chemins, $Etat) {
  Write-Json ([IO.Path]::Combine($Chemins.Pack4k, 'etat.json')) ([ordered]@{ schema = 1; groupes = @($Etat.Groupes); verifies = $Etat.Verifies })
}

function Get-Marque($Info, [string]$Sha256) { return '{0}|{1}|{2}' -f $Info.Length, $Info.LastWriteTimeUtc.Ticks, $Sha256 }

# Groupes dont tous les fichiers sont là, à la bonne taille.
function Get-GroupesPresents($Catalogue, $Presents) {
  $manque = @{}
  foreach ($f in $Catalogue.fichiers) { if (!(Test-Taille4K $Presents $f)) { $manque[$f.groupe] = $true } }
  return @($Catalogue.groupes | ForEach-Object { $_.id } | Where-Object { !$manque.ContainsKey($_) })
}

function Get-EtatPack4K($Chemins) {
  $catalogue = Read-Catalogue4K $Chemins
  $groupes = @(Get-GroupesPresents $catalogue (Get-Presents4K $Chemins))
  $voulus = @((Read-Etat4K $Chemins).Groupes)
  $manque = @($voulus | Where-Object { $groupes -cnotcontains $_ }).Count -gt 0
  # La fenêtre installe toujours le pack entier : une partie que le launcher ne connaissait pas encore à ce moment-là se propose, sans dire que des fichiers manquent.
  $absents = @($catalogue.groupes | ForEach-Object { $_.id } | Where-Object { $groupes -cnotcontains $_ })
  $present = $groupes.Count -gt 0 -or $voulus.Count -gt 0
  # Suivi perdu (etat.json effacé) : les fichiers sont là, mais le jeu ne s'en sert plus. « Compléter » les contrôle et refait le suivi, sans rien télécharger.
  $nouveaux = @(if ($voulus.Count -and !$manque) { $absents })
  return [ordered]@{ present = $present; complet = ($groupes.Count -gt 0 -and $voulus.Count -gt 0 -and !$manque -and !$absents.Count); groupes = $groupes; nouveaux = $nouveaux }
}

# ---- Installation ----

function Request-Pack4K($Composant) {
  Write-Suivi 'fichier-requis' ([ordered]@{ id = 'pack4k'; texte = 'Google Drive refuse le téléchargement automatique pour le moment. Télécharge le pack 4K avec ton navigateur, puis choisis le fichier .zip.'; url = $Composant.page; nom = $Composant.nom; octets = $Composant.octets })
  Stop-Tache 'fichier-requis' 'Google Drive refuse le téléchargement automatique du pack 4K.' 'Le plus souvent, trop de joueurs ont pris ce fichier récemment. Réessaie demain, ou télécharge-le avec ton navigateur puis choisis-le ici.'
}

# Rend les fichiers à prendre : absents, d'une autre taille, ou dont l'empreinte est mauvaise.
function Find-Manquants4K($Chemins, $Fichiers, $Etat) {
  $presents = Get-Presents4K $Chemins
  $aLire = New-Object System.Collections.Generic.List[object]
  $manquants = New-Object System.Collections.Generic.List[object]
  $total = [long]0
  foreach ($f in $Fichiers) {
    if (!(Test-Taille4K $presents $f)) { $manquants.Add($f) }
    elseif ($Etat.Verifies[$f.chemin] -cne (Get-Marque $presents[$f.chemin] $f.sha256)) { $aLire.Add($f); $total += $f.octets }
  }
  if ($aLire.Count) {
    $progres = New-Progres 'pack4k-controle' $total
    foreach ($f in $aLire) {
      $info = $presents[$f.chemin]
      if ((Get-Empreinte (Join-Sur $Chemins.Pack4k $f.chemin) $progres) -ceq $f.sha256) { $Etat.Verifies[$f.chemin] = Get-Marque $info $f.sha256 }
      else { $Etat.Verifies.Remove($f.chemin); $manquants.Add($f) }
    }
    Step-Progres $progres $total -Force
  }
  return $manquants.ToArray()
}

function Get-Partiel4K($Chemins, $Fichier) { return Join-Sur $Chemins.Telechargements ('pack4k-' + $Fichier.sha256 + '.partiel') }

function Get-Longueur([string]$Chemin) { if ([IO.File]::Exists($Chemin)) { return (New-Object IO.FileInfo($Chemin)).Length }; return [long]0 }

# Déplie $Source dans $Destination et rend l'empreinte. S'arrête si le contenu dépasse la taille annoncée.
function Expand-Deflate([string]$Source, [string]$Destination, [long]$Octets) {
  $sha = [Security.Cryptography.SHA256]::Create()
  $entree = New-Object IO.Compression.DeflateStream((New-Object IO.FileStream($Source, [IO.FileMode]::Open, [IO.FileAccess]::Read, [IO.FileShare]::Read, 1048576)), [IO.Compression.CompressionMode]::Decompress)
  try {
    $sortie = New-Object IO.FileStream($Destination, [IO.FileMode]::Create, [IO.FileAccess]::Write, [IO.FileShare]::None)
    try {
      $tampon = New-Object byte[] 1048576
      $ecrit = [long]0
      while (($n = $entree.Read($tampon, 0, $tampon.Length)) -gt 0) {
        $ecrit += $n
        if ($ecrit -gt $Octets) { return $null }
        $sortie.Write($tampon, 0, $n)
        [void]$sha.TransformBlock($tampon, 0, $n, $null, 0)
        Test-Annulation
      }
      $sortie.Flush($true)
    } finally { $sortie.Dispose() }
    [void]$sha.TransformFinalBlock((New-Object byte[] 0), 0, 0)
    return [BitConverter]::ToString($sha.Hash).Replace('-', '').ToLowerInvariant()
  } catch [IO.InvalidDataException] { return $null }
  finally { $entree.Dispose(); $sha.Dispose() }
}

# Télécharge une entrée du zip, la contrôle et la met en place. Le contenu reçu reste dans telechargements/ : une coupure ne perd rien.
function Receive-Entree($Chemins, $Lecteur, $Entree, $Fichier, $Progres, $Tampon) {
  $partiel = Get-Partiel4K $Chemins $Fichier
  $deplie = $partiel + '.deplie'
  $repris = Get-Longueur $partiel
  if ($repris -gt $Entree.Comprime) { [IO.File]::Delete($partiel); $repris = [long]0 }
  $fait = $Progres.Fait
  $sha = [Security.Cryptography.SHA256]::Create()
  try {
    $sortie = New-Object IO.FileStream($partiel, [IO.FileMode]::OpenOrCreate, [IO.FileAccess]::ReadWrite, [IO.FileShare]::Read)
    try {
      while (($n = $sortie.Read($Tampon, 0, $Tampon.Length)) -gt 0) { [void]$sha.TransformBlock($Tampon, 0, $n, $null, 0); Test-Annulation }
      if ($repris -lt $Entree.Comprime) {
        Set-Lecteur $Lecteur $Entree.Debut $Entree.Fin
        $contenu = Read-EnTete $Lecteur $Entree
        if ($repris) { Set-Lecteur $Lecteur ($contenu + $repris) $Entree.Fin }
        $recu = $repris
        while ($recu -lt $Entree.Comprime) {
          $n = Read-Lecteur $Lecteur $Tampon 0 ($Entree.Comprime - $recu)
          $sortie.Write($Tampon, 0, $n)
          [void]$sha.TransformBlock($Tampon, 0, $n, $null, 0)
          $recu += $n
          Step-Progres $Progres ($fait + $recu - $repris)
        }
        # Sans cela, une panne de courant peut laisser un fichier de la bonne taille mais vide.
        $sortie.Flush($true)
      }
    } finally { $sortie.Dispose() }
    [void]$sha.TransformFinalBlock($Tampon, 0, 0)
    $empreinte = [BitConverter]::ToString($sha.Hash).Replace('-', '').ToLowerInvariant()
  } finally { $sha.Dispose() }
  $pret = $partiel
  if ($Entree.Methode -eq 8) { $empreinte = Expand-Deflate $partiel $deplie $Entree.Octets; $pret = $deplie }
  if ($empreinte -cne $Fichier.sha256) {
    foreach ($f in $partiel, $deplie) { [IO.File]::Delete($f) }
    # Le morceau gardé d'une fois précédente pouvait être mauvais : on reprend ce fichier depuis le début, une seule fois.
    if ($repris) { $Progres.Fait = $fait - $repris; Receive-Entree $Chemins $Lecteur $Entree $Fichier $Progres $Tampon; return }
    Stop-Tache 'empreinte' "Un fichier du pack 4K est arrivé abîmé : $($Fichier.chemin)" 'Il a été effacé. Recommence, les autres fichiers sont gardés.'
  }
  $final = Join-Sur $Chemins.Pack4k $Fichier.chemin
  New-Dossier ([IO.Path]::GetDirectoryName($final))
  Invoke-Patient { if ([IO.File]::Exists($final)) { [IO.File]::Replace($pret, $final, [NullString]::Value) } else { [IO.File]::Move($pret, $final) } }
  [IO.File]::Delete($partiel)
}

# Prend dans le zip les fichiers demandés. Rend ceux que le zip n'a pas, ou plus dans la version testée.
function Receive-Fichiers4K($Chemins, $Fichiers, [string]$Archive, $Etat) {
  $composant = (Read-Json $Chemins.Versions).composants.pack4k
  $source = $null
  try {
    if ($Archive) { $source = Open-SourceFichier $Archive } else { $source = Open-SourceHttp $composant.url }
    $lecteur = New-Lecteur $source
    if (!$Archive) { Set-Lecteur $lecteur 0 1; [void](Read-Exact $lecteur 1) }
    $index = @{}
    foreach ($e in @(Read-Centrale $lecteur $Chemins.Pack4k)) { $index[$e.Nom] = $e }

    $changes = New-Object System.Collections.Generic.List[object]
    $prises = New-Object System.Collections.Generic.List[object]
    $total = [long]0; $deja = [long]0; $place = [long]0; $plusGros = [long]0
    foreach ($f in $Fichiers) {
      $e = $index[$f.chemin]
      if (!$e -or $e.Nom -cne $f.chemin -or $e.Octets -ne $f.octets -or $e.Crc -cne $f.crc32) { $changes.Add($f); continue }
      $prises.Add(@{ Entree = $e; Fichier = $f })
      $total += $e.Comprime
      $deja += [Math]::Min((Get-Longueur (Get-Partiel4K $Chemins $f)), $e.Comprime)
      $place += $f.octets
      if ($e.Methode -eq 8) { $plusGros = [Math]::Max($plusGros, $e.Comprime) }
    }
    if ($prises.Count) {
      New-Dossier $Chemins.Telechargements
      Assert-Espace $Chemins.Racine ($place + $plusGros - $deja)
      $ordre = @($prises | Sort-Object { $_.Entree.Debut })
      # Des fichiers voisins se lisent d'un seul trait : chaque entrée reçoit la fin de sa série.
      for ($i = $ordre.Count - 1; $i -ge 0; $i--) {
        $e = $ordre[$i].Entree
        $e.Fin = $e.Limite
        if ($i + 1 -lt $ordre.Count -and $ordre[$i + 1].Entree.Debut - $e.Limite -le $script:Saut4K) { $e.Fin = $ordre[$i + 1].Entree.Fin }
      }
      $progres = New-Progres 'pack4k' $total 'octets' $deja
      $tampon = New-Object byte[] 262144
      foreach ($p in $ordre) {
        Receive-Entree $Chemins $lecteur $p.Entree $p.Fichier $progres $tampon
        $Etat.Verifies[$p.Fichier.chemin] = Get-Marque (New-Object IO.FileInfo((Join-Sur $Chemins.Pack4k $p.Fichier.chemin))) $p.Fichier.sha256
      }
      Step-Progres $progres $total -Force
    }
    return $changes.ToArray()
  } catch {
    if ($_.Exception.Data['code'] -ceq 'refus') { Request-Pack4K $composant }
    throw
  } finally { if ($source) { Close-Source $source } }
}

# Met en place les fichiers de ces groupes et le module des titres. Rend les fichiers introuvables dans le zip.
function Complete-Pack4K($Chemins, $Catalogue, [string[]]$Groupes, [string]$Archive, $Etat) {
  $absents = @()
  try {
    Write-Etape 'pack4k-controle' 'Contrôle des fichiers déjà là' 1 3
    $manquants = @(Find-Manquants4K $Chemins (Get-FichiersGroupes $Catalogue $Groupes) $Etat)
    Write-Etape 'pack4k' 'Pack 4K' 2 3
    if ($manquants.Count) { $absents = @(Receive-Fichiers4K $Chemins $manquants $Archive $Etat) }
    if ($absents.Count -and $absents.Count -eq $manquants.Count) {
      Stop-Tache 'pack-change' 'Ce pack 4K n''est pas la version prévue pour ce launcher.' 'Cherche une mise à jour du launcher. Si tu as choisi un fichier, vérifie que c''est le bon.'
    }
  } finally { Save-Etat4K $Chemins $Etat }
  Write-Etape 'pack4k-titres' 'Titres de régions en français' 3 3
  $titres = @($Catalogue.fichiers | Where-Object { $_.chemin -ceq $Catalogue.titres.source })[0]
  if ($Groupes -ccontains $titres.groupe -and @($absents | Where-Object { $_.chemin -ceq $titres.chemin }).Count -eq 0) { New-ModuleTitres $Chemins $Catalogue }
  return $absents
}

function Set-VersionPack4K($Chemins, $Version) {
  $installation = Read-Json $Chemins.Installation
  # Pendant la première installation, c'est Install-Tout qui écrit ce fichier.
  if (!$installation) { return }
  Add-Member -InputObject $installation.versions -NotePropertyName 'pack4k' -NotePropertyValue $Version -Force
  Write-Json $Chemins.Installation $installation
}

function Get-EtatOuVide($Chemins) { if (Get-Command Get-EtatInstallation -ErrorAction Ignore) { return (Get-EtatInstallation $Chemins) }; return [ordered]@{} }

function Install-Pack4K($Chemins, $Demande) {
  $catalogue = Read-Catalogue4K $Chemins
  $connus = @($catalogue.groupes | ForEach-Object { $_.id })
  $demandes = @(Get-Champ $Demande 'groupes' @() | Where-Object { $_ })
  foreach ($g in $demandes) { if ($connus -cnotcontains $g) { Stop-Tache 'demande' "Partie inconnue du pack 4K : $g" } }
  if (!$demandes.Count) { Stop-Tache 'demande' 'Choisis au moins une partie du pack 4K.' }
  $etat = Read-Etat4K $Chemins
  $presents = @(Get-GroupesPresents $catalogue (Get-Presents4K $Chemins))
  $etat.Groupes = @($connus | Where-Object { $demandes -ccontains $_ -or ($etat.Groupes -ccontains $_ -and $presents -ccontains $_) })
  # Noté avant de commencer : une installation coupée se voit et se complète.
  Save-Etat4K $Chemins $etat
  $absents = @(Complete-Pack4K $Chemins $catalogue $demandes ([string](Get-Champ $Demande 'archive')) $etat)
  if ($absents.Count) {
    Write-Suivi 'attention' @{ texte = "$($absents.Count) fichiers du pack 4K ont changé chez leur auteur et ne sont pas installés. Le jeu garde ses images d'origine à leur place. Une prochaine mise à jour du launcher les ajoutera." }
  } else { Set-VersionPack4K $Chemins $catalogue.version }
  return (Get-EtatOuVide $Chemins)
}

# Efface les fichiers du pack et les dossiers devenus vides. Un joueur range parfois son ZIP ou ses propres modules ici : ils restent.
function Remove-FichiersPack4K($Chemins) {
  [void](Join-Sur $Chemins.Racine 'pack4k')
  if (![IO.Directory]::Exists($Chemins.Pack4k)) { return }
  $catalogue = Read-Catalogue4K $Chemins
  $verifies = (Read-Etat4K $Chemins).Verifies
  $octets = @{ $catalogue.titres.chemin = $catalogue.titres.octets }
  foreach ($f in $catalogue.fichiers) { $octets[$f.chemin] = $f.octets }
  $presents = Get-Presents4K $Chemins
  $restes = @(foreach ($n in $presents.Keys) {
    $info = $presents[$n]
    # La taille du catalogue, ou la taille et la date notées après contrôle pour un fichier d'un catalogue plus ancien.
    $aNous = $n -ceq 'etat.json' -or ($octets.ContainsKey($n) -and $octets[$n] -eq $info.Length) -or ($verifies.ContainsKey($n) -and ([string]$verifies[$n]).StartsWith((Get-Marque $info '')))
    if (!$aNous) { $n; continue }
    $chemin = Join-Sur $Chemins.Pack4k $n
    Invoke-Patient { [IO.File]::Delete($chemin) }
  })
  foreach ($d in @([IO.Directory]::GetDirectories($Chemins.Pack4k, '*', [IO.SearchOption]::AllDirectories) | Sort-Object Length -Descending) + $Chemins.Pack4k) {
    if (![IO.Directory]::GetFileSystemEntries($d).Length) { Invoke-Patient { [IO.Directory]::Delete($d) } }
  }
  if ($restes.Count) { Write-Suivi 'attention' @{ texte = "Le pack 4K est effacé. Le dossier pack4k garde ce que le launcher n'y a pas posé ($(if ($restes.Count -gt 1) { "$($restes.Count) fichiers" } else { '1 fichier' })), par exemple $(@($restes | Sort-Object)[0])." } }
}

function Remove-Pack4K($Chemins) {
  Set-VersionPack4K $Chemins $null
  Remove-FichiersPack4K $Chemins
  if ([IO.Directory]::Exists($Chemins.Telechargements)) { foreach ($f in [IO.Directory]::GetFiles($Chemins.Telechargements, 'pack4k-*.partiel*')) { [IO.File]::Delete($f) } }
  return (Get-EtatOuVide $Chemins)
}

# Place que prendra Install-Pack4K avec la même demande.
function Get-EspacePack4K($Chemins, $Demande) {
  $catalogue = Read-Catalogue4K $Chemins
  $presents = Get-Presents4K $Chemins
  $total = [long]0
  foreach ($f in @(Get-FichiersGroupes $catalogue @(Get-Champ $Demande 'groupes' @()))) { if (!(Test-Taille4K $presents $f)) { $total += $f.octets - (Get-Longueur (Get-Partiel4K $Chemins $f)) } }
  return $total
}

# ---- Contrôle complet ----

# Une ligne par groupe : un pack à moitié effacé donnerait sinon des centaines de lignes. Mêmes noms que dans la fenêtre.
$script:NomsGroupes4K = @{ decors = 'Lieux et villes'; arenes = 'Arènes de combat'; monde = 'Carte du monde'; terrain = 'Effets dans les lieux'; reperes = 'Repères'; personnages = 'Personnages et ennemis'; menus = 'Menus et dialogues'; combats = 'Affichage des combats'; sorts = 'Sorts'; boss = 'Attaques des boss'; ecran = 'Effets d''écran'; titre = 'Image de titre' }
function Format-Problemes4K($Fichiers) {
  return @($Fichiers | Group-Object groupe | ForEach-Object { $nom = $script:NomsGroupes4K[$_.Name]; if (!$nom) { $nom = $_.Name }; "Pack 4K, partie « $nom » : fichiers manquants ou abîmés ($($_.Count))." })
}

function Test-Pack4K($Chemins, $Reparer) {
  $resultat = [ordered]@{ problemes = @(); repares = @() }
  $catalogue = Read-Catalogue4K $Chemins
  $etat = Read-Etat4K $Chemins
  $groupes = @($catalogue.groupes | ForEach-Object { $_.id } | Where-Object { $etat.Groupes -ccontains $_ })
  if (!$groupes.Count) { return $resultat }
  $etat.Verifies = @{}
  $mauvais = @(Find-Manquants4K $Chemins (Get-FichiersGroupes $catalogue $groupes) $etat)
  Save-Etat4K $Chemins $etat
  if (!$mauvais.Count) { return $resultat }
  $resultat.problemes = @(Format-Problemes4K $mauvais)
  if (!$Reparer) { return $resultat }
  try {
    $reste = @(Complete-Pack4K $Chemins $catalogue $groupes '' $etat)
    $resultat.problemes = @(Format-Problemes4K $reste)
    $resultat.repares = @(Format-Problemes4K @($mauvais | Where-Object { $reste -notcontains $_ }) | ForEach-Object { $_.Replace('manquants ou abîmés', 'remis en place') })
  } catch {
    if (!$_.Exception.Data['code']) { throw }
    Write-Suivi 'attention' @{ texte = "Le pack 4K n'a pas pu être réparé : $($_.Exception.Message) Ouvre la page du pack 4K pour le compléter." }
  }
  return $resultat
}

# ---- Options du jeu ----

# Windows remplace les lettres hors de sa page de codes dans une ligne de commande : le moteur accepte alors le chemin en Base64.
function Format-Option4K($Options, [string]$Propriete, [string]$Valeur) {
  if ($Valeur -match '[^\x20-\x7e]') {
    $Valeur = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($Valeur))
    $Propriete = $Options.encode.Replace('{propriete}', $Propriete)
  }
  return "-D$Propriete=$Valeur"
}

# Rend une option par ligne, sans guillemets. Les modules sont du code : leur empreinte est contrôlée à chaque lancement.
function Get-Options4K($Chemins, $Reglages) {
  $choix = Get-Champ $Reglages 'pack4k'
  if ((Get-Champ $choix 'actif') -ne $true) { return }
  $catalogue = Read-Catalogue4K $Chemins
  $presents = Get-Presents4K $Chemins
  $installes = @((Read-Etat4K $Chemins).Groupes)
  $actifs = @($catalogue.groupes | Where-Object { @(Get-Champ $choix 'groupes' @()) -ccontains $_.id -and $installes -ccontains $_.id })
  if (!$actifs.Count) { return }
  $parChemin = @{}
  foreach ($f in $catalogue.fichiers) { $parChemin[$f.chemin] = $f }
  $ecarter = { param($id, $raison) Write-Suivi 'attention' @{ texte = "Pack 4K : « $id » est laissé de côté, $raison. Lance « Vérifier » pour réparer." } }

  $textures = @{}
  foreach ($t in $catalogue.options.textures) {
    $manque = 0
    foreach ($f in $catalogue.fichiers) { if ($f.chemin.StartsWith($t.dossier + '/', [StringComparison]::Ordinal) -and !(Test-Taille4K $presents $f)) { $manque++ } }
    $textures[$t.module] = @{ Texture = $t; Manque = $manque; Dossier = Join-Sur $Chemins.Pack4k $t.dossier }
  }

  $total = [long]0
  foreach ($g in $actifs) { foreach ($id in $g.modules) { $total += $parChemin[$catalogue.modules.$id].octets } }
  $progres = New-Progres 'pack4k-controle' $total
  $dossiers = New-Object System.Collections.Generic.List[string]
  $options = New-Object System.Collections.Generic.List[string]
  $ids = New-Object System.Collections.Generic.List[string]
  foreach ($g in $actifs) {
    foreach ($id in $g.modules) {
      $f = $parChemin[$catalogue.modules.$id]
      if ($id -ceq $catalogue.titres.module) {
        try { New-ModuleTitres $Chemins $catalogue; $f = $null; $relatif = $catalogue.titres.chemin }
        catch { if ($_.Exception -is [OperationCanceledException]) { throw }; & $ecarter $id 'les titres en français n''ont pas pu être préparés'; continue }
      } else { $relatif = $f.chemin }
      if ($f) {
        if (!(Test-Taille4K $presents $f)) { & $ecarter $id 'son fichier manque ou n''a pas la bonne taille'; continue }
        if ((Get-Empreinte (Join-Sur $Chemins.Pack4k $relatif) $progres) -cne $f.sha256) { & $ecarter $id 'son fichier a été modifié'; continue }
      }
      if ($textures.ContainsKey($id)) {
        $t = $textures[$id]
        if (![IO.Directory]::Exists($t.Dossier) -or ($t.Manque -and $t.Texture.entier)) { & $ecarter $id 'il manque des images'; continue }
        if ($t.Manque) { Write-Suivi 'attention' @{ texte = "Pack 4K : $($t.Manque) images manquent dans $($t.Texture.dossier). Le jeu garde celles d'origine à leur place." } }
        $dossiers.Add((Format-Option4K $catalogue.options $t.Texture.propriete $t.Dossier.Replace('\', '/')))
      }
      $ids.Add($id)
      $options.Add((Format-Option4K $catalogue.options $catalogue.options.module.Replace('{id}', $id) (Join-Sur $Chemins.Pack4k $relatif).Replace('\', '/')))
    }
  }
  if (!$ids.Count) { return }
  return $dossiers.ToArray() + $options.ToArray() + "-D$($catalogue.options.liste)=$($ids -join ',')"
}
