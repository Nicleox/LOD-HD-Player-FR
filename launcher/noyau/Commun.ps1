# Fonctions partagées par tous les lots. Voir CONTRAT.md.
Set-StrictMode -Version 2
Add-Type -AssemblyName System.Net.Http
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

$script:FichierSuivi = $null
$script:Utf8 = New-Object System.Text.UTF8Encoding($false)

# ---- Suivi ----

function Initialize-Suivi([string]$Chemin) { $script:FichierSuivi = $Chemin }

function Write-Suivi([string]$Type, [System.Collections.IDictionary]$Donnees = @{}) {
  $ligne = [ordered]@{ type = $Type }
  foreach ($cle in $Donnees.Keys) { $ligne[$cle] = $Donnees[$cle] }
  $texte = ConvertTo-Json -InputObject $ligne -Compress -Depth 12
  if (!$script:FichierSuivi) { [Console]::Out.WriteLine($texte); return }
  $octets = $script:Utf8.GetBytes($texte + "`n")
  $flux = New-Object IO.FileStream($script:FichierSuivi, [IO.FileMode]::Append, [IO.FileAccess]::Write, ([IO.FileShare]::ReadWrite -bor [IO.FileShare]::Delete))
  try { $flux.Write($octets, 0, $octets.Length) } finally { $flux.Dispose() }
}

function Write-Etape([string]$Id, [string]$Titre, [int]$N, [int]$Sur) { Write-Suivi 'etape' ([ordered]@{ id = $Id; titre = $Titre; n = $N; sur = $Sur }) }

# Un compteur qui n'écrit qu'une ligne toutes les 300 ms, et calcule le débit et le temps restant.
function New-Progres([string]$Id, [long]$Total, [string]$Unite = 'octets', [long]$Depart = 0) {
  return @{ Id = $Id; Total = $Total; Unite = $Unite; Depart = $Depart; Fait = $Depart; Chrono = [Diagnostics.Stopwatch]::StartNew(); Dernier = [long]-1000 }
}

function Step-Progres($Progres, [long]$Fait, [switch]$Force) {
  $Progres.Fait = $Fait
  $ms = $Progres.Chrono.ElapsedMilliseconds
  if (!$Force -and $ms - $Progres.Dernier -lt 300) { return }
  $Progres.Dernier = $ms
  $debit = if ($ms -gt 0) { [long](($Fait - $Progres.Depart) * 1000 / $ms) } else { [long]0 }
  $reste = if ($debit -gt 0 -and $Progres.Total -ge $Fait) { [long](($Progres.Total - $Fait) / $debit) } else { $null }
  Write-Suivi 'progres' ([ordered]@{ id = $Progres.Id; fait = $Fait; total = $Progres.Total; unite = $Progres.Unite; debit = $debit; reste = $reste })
}

# Arrête la tâche avec un message que l'utilisateur comprend. Tache.ps1 en fait une ligne 'erreur'.
function Stop-Tache([string]$Code, [string]$Texte, [string]$Aide = '') {
  $erreur = New-Object System.InvalidOperationException($Texte)
  $erreur.Data['code'] = $Code
  $erreur.Data['aide'] = $Aide
  throw $erreur
}

# À appeler dans chaque boucle longue.
function Test-Annulation {
  if ($script:FichierSuivi -and [IO.File]::Exists($script:FichierSuivi + '.annuler')) { throw (New-Object System.OperationCanceledException('Annulé.')) }
}

# ---- Chemins ----

function Get-Chemins([string]$Racine) {
  $r = [IO.Path]::GetFullPath($Racine).TrimEnd('\', '/')
  $script:RacineJeu = $r
  $c = @{ Racine = $r }
  foreach ($nom in 'launcher', 'moteur', 'java', 'hd', 'etat', 'disques', 'pack4k', 'telechargements', 'sauvegardes', 'journaux') {
    $c[$nom.Substring(0, 1).ToUpperInvariant() + $nom.Substring(1)] = [IO.Path]::Combine($r, $nom)
  }
  $c.Fichiers = [IO.Path]::Combine($r, 'disques', 'files')
  $c.Installation = [IO.Path]::Combine($r, 'installation.json')
  $c.Reglages = [IO.Path]::Combine($r, 'reglages.json')
  $c.Versions = [IO.Path]::Combine($r, 'launcher', 'versions.json')
  return $c
}

$script:RacineJeu = $null
function Stop-SiLien([string]$Chemin) {
  if (([IO.File]::Exists($Chemin) -or [IO.Directory]::Exists($Chemin)) -and ([IO.File]::GetAttributes($Chemin) -band [IO.FileAttributes]::ReparsePoint)) {
    Stop-Tache 'lien-refuse' "Ce chemin est un lien, il est refusé : $Chemin" 'Remplace ce lien par un vrai dossier, puis recommence.'
  }
}

# Contrôle tous les dossiers entre la racine du jeu et ce chemin : un lien posé là ferait écrire ou effacer ailleurs.
# La racine elle-même est contrôlée par Assert-Racine, avec un texte à elle.
function Assert-SansLien([string]$Chemin) {
  if (!$script:RacineJeu) { return }
  $c = [IO.Path]::GetFullPath($Chemin).TrimEnd('\', '/')
  if (!$c.StartsWith($script:RacineJeu + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) { return }
  for (; $c.Length -gt $script:RacineJeu.Length; $c = [IO.Path]::GetDirectoryName($c)) { Stop-SiLien $c }
}

# Assemble une racine et un chemin relatif venu d'un fichier ou d'une archive. Refuse tout ce qui en sortirait.
function Join-Sur([string]$Racine, [string]$Relatif) {
  $morceaux = $Relatif.Replace('\', '/').Split('/')
  foreach ($m in $morceaux) {
    if ($m -eq '' -or $m -eq '.' -or $m -eq '..' -or $m -match '[<>:"|?*\x00-\x1f]' -or $m -match '[. ]$' -or $m -match '^(?i:con|prn|aux|nul|com[0-9]|lpt[0-9])(\..*)?$') {
      Stop-Tache 'chemin-refuse' "Nom de fichier refusé : $Relatif"
    }
  }
  $base = [IO.Path]::GetFullPath($Racine).TrimEnd('\', '/')
  Assert-SansLien $base
  $chemin = $base
  foreach ($m in $morceaux) {
    $chemin = [IO.Path]::Combine($chemin, $m)
    Stop-SiLien $chemin
  }
  return $chemin
}

function New-Dossier([string]$Chemin) { Assert-SansLien $Chemin; [void][IO.Directory]::CreateDirectory($Chemin) }

# Windows retient parfois un fichier tout neuf quelques instants (antivirus, indexation). On insiste un peu avant d'abandonner.
$script:Patience = 5000
function Invoke-Patient([scriptblock]$Geste) {
  $attente = [Diagnostics.Stopwatch]::StartNew()
  while ($true) {
    try { & $Geste; return }
    catch {
      $cause = $_.Exception.GetBaseException()
      $passager = ($cause -is [IO.IOException] -or $cause -is [UnauthorizedAccessException]) -and $cause -isnot [IO.FileNotFoundException] -and $cause -isnot [IO.DirectoryNotFoundException]
      if (!$passager -or $attente.ElapsedMilliseconds -ge $script:Patience) { throw }
      Start-Sleep -Milliseconds 50
    }
  }
}

# ---- Effacer ----
# Règle : le launcher n'efface jamais un fichier qu'il n'a pas posé. Un joueur range parfois les siens dans nos dossiers.

$script:ImageOuArchive = '\.(bin|img|iso|cue|ccd|sub|mdf|mds|chd|zip|7z|rar)$'
$script:DossiersLauncher = 'noyau', 'images', 'titres', 'cinematiques', 'tests'
$script:TypesLauncher = '.ps1', '.xaml', '.json', '.md', '.cmd', '.txt', '.py', '.png', '.jpg', '.ico', '.gz', '.toml', '.lock'
# Le premier niveau de disques/files, tel que le moteur l'écrit. Un autre nom vient du joueur.
$script:DonneesDisques = 'characters', 'disc-region', 'encounters', 'engine', 'font.tim', 'goods', 'monsters', 'OHTA', 'OVL', 'patches', 'player_combat_script', 'retail_atlas.png', 'SCES_030.44', 'SCES_130.44', 'SCES_230.44', 'SCES_330.44', 'SECT', 'shadow.anim', 'shadow.ctmd', 'shadow.tim', 'SIM', 'STR', 'SUBMAP', 'SYSTEM.CNF', 'throw_item', 'tmp', 'version', 'XA', '.gitignore', 'desktop.ini', 'Thumbs.db'
# Ces fichiers prouvent qu'un dossier est à nous : ils partent en dernier, pour qu'une coupure pendant l'effacement se rattrape.
$script:Preuves = '.setup-extraction-v1', 'distribution-index.json', 'empreintes.json', 'pose.json'
# Le fichier provisoire que Write-Atomique laisse si le courant part au milieu, pour nos marques seulement.
$script:Provisoire = '^(versions|pose|empreintes|distribution-index)\.json\.[0-9a-f]{32}\.tmp$'

# Rend ce qui ne vient pas du launcher dans un dossier de la racine qu'il efface.
function Find-Etrangers([string]$Racine, [string]$Relatif) {
  $dossier = Join-Sur $Racine $Relatif
  if (![IO.Directory]::Exists($dossier)) { return }
  # L'explorateur de Windows pose ces deux-là tout seul.
  $noms = @([IO.Directory]::GetFileSystemEntries($dossier) | ForEach-Object { [IO.Path]::GetFileName($_) } | Where-Object { 'desktop.ini', 'Thumbs.db' -notcontains $_ })
  switch -Regex ($Relatif.Replace('\', '/')) {
    '^disques$' {
      $noms | Where-Object { $_ -ne 'files' }
      $files = [IO.Path]::Combine($dossier, 'files')
      # Plus bas, on ne peut pas savoir : ce dossier n'est jamais effacé, il est mis de côté (Move-DisquesDeCote).
      if ([IO.Directory]::Exists($files)) { [IO.Directory]::GetFileSystemEntries($files) | ForEach-Object { [IO.Path]::GetFileName($_) } | Where-Object { $script:DonneesDisques -notcontains $_ } | ForEach-Object { 'files/' + $_ } }
    }
    # Le moteur y pose aussi ses propres fichiers de travail, d'où la preuve plutôt qu'une liste.
    '^disques\.tmp$' { if ($noms -ccontains '.setup-extraction-v1') { $noms | Where-Object { $_ -match $script:ImageOuArchive } } else { $noms } }
    '^disques-copie\.tmp$' { $noms | Where-Object { $_ -cnotmatch '^copie-cd[1-4]\.bin$' } }
    '^launcher(\..+)?$' {
      # fichiers.json, écrit avec l'archive, donne ce que nous y avons mis. Sans lui, c'est une mise en place coupée : on regarde les types.
      $livres = @(Get-Champ (Read-JsonTolerant ([IO.Path]::Combine($dossier, 'fichiers.json'))) 'fichiers' | Where-Object { $_ })
      if (!$livres.Count) { $noms | Where-Object { [IO.Directory]::Exists([IO.Path]::Combine($dossier, $_)) -and $script:DossiersLauncher -cnotcontains $_ } }
      foreach ($f in [IO.Directory]::GetFiles($dossier, '*', [IO.SearchOption]::AllDirectories)) {
        $f = $f.Substring($dossier.Length + 1).Replace('\', '/')
        # Python range parfois une copie compilée à côté de nos scripts.
        if ('desktop.ini', 'Thumbs.db' -contains [IO.Path]::GetFileName($f) -or $f -cmatch '^cinematiques/__pycache__/[^/]+\.pyc$' -or $f -cmatch $script:Provisoire) { continue }
        if ($(if ($livres.Count) { $livres -notcontains $f } else { $script:TypesLauncher -notcontains [IO.Path]::GetExtension($f) })) { $f }
      }
    }
    '^cinematiques-outils/(uv|python|paquets|seedvr2|travail/.+)$' { $noms | Where-Object { $_ -match $script:ImageOuArchive } }
  }
}

function Stop-Etrangers([string]$Relatif, [object[]]$Noms) {
  $liste = @($Noms | Select-Object -First 3) -join ', '
  if ($Noms.Count -gt 3) { $liste += '...' }
  Stop-Tache 'fichiers-a-toi' "Le dossier « $Relatif » du jeu contient quelque chose que le launcher n'a pas posé : $liste. Rien n'a été effacé." 'Range-le dans un autre dossier, hors du dossier du jeu, puis recommence.'
}

# À appeler aussi avant un long travail : autant le dire tout de suite.
function Assert-Notre([string]$Racine, [string[]]$Relatifs) {
  foreach ($r in $Relatifs) { $e = @(Find-Etrangers $Racine $r); if ($e.Count) { Stop-Etrangers $r $e } }
}

# Un lien rangé dans un dossier à effacer : on enlève le lien, jamais ce qu'il désigne, sans compter sur Remove-Item pour cela.
function Remove-LiensDossier([string]$Dossier) {
  $pile = New-Object 'System.Collections.Generic.Stack[string]'
  $pile.Push($Dossier)
  while ($pile.Count) {
    foreach ($d in [IO.Directory]::GetDirectories($pile.Pop())) {
      if ([IO.File]::GetAttributes($d) -band [IO.FileAttributes]::ReparsePoint) { [IO.Directory]::Delete($d) } else { $pile.Push($d) }
    }
  }
}

function Remove-DossierSur([string]$Racine, [string]$Relatif) {
  $chemin = Join-Sur $Racine $Relatif
  Assert-Notre $Racine @($Relatif)
  Invoke-Patient {
    if (![IO.Directory]::Exists($chemin)) { return }
    Remove-LiensDossier $chemin
    foreach ($e in [IO.Directory]::GetFileSystemEntries($chemin)) { if ($script:Preuves -cnotcontains [IO.Path]::GetFileName($e)) { Remove-Item -LiteralPath $e -Recurse -Force -ErrorAction Stop } }
    Remove-Item -LiteralPath $chemin -Recurse -Force -ErrorAction Stop
  }
}

function Assert-Espace([string]$Chemin, [long]$Octets) {
  $lecteur = New-Object IO.DriveInfo([IO.Path]::GetPathRoot([IO.Path]::GetFullPath($Chemin)))
  if ($lecteur.AvailableFreeSpace -lt $Octets) {
    Stop-Tache 'espace' ("Il manque de la place : il faut {0:N1} Go, il reste {1:N1} Go." -f ($Octets / 1e9), ($lecteur.AvailableFreeSpace / 1e9)) 'Libère de la place sur ce disque, puis recommence. Ce qui est déjà téléchargé est gardé.'
  }
}

# ---- Fichiers ----

function Get-Empreinte([string]$Chemin, $Progres = $null) {
  $sha = [Security.Cryptography.SHA256]::Create()
  try {
    $flux = New-Object IO.FileStream($Chemin, [IO.FileMode]::Open, [IO.FileAccess]::Read, [IO.FileShare]::Read, 1048576)
    try {
      $tampon = New-Object byte[] 1048576
      while (($n = $flux.Read($tampon, 0, $tampon.Length)) -gt 0) {
        [void]$sha.TransformBlock($tampon, 0, $n, $null, 0)
        if ($Progres) { Step-Progres $Progres ($Progres.Fait + $n) }
        Test-Annulation
      }
      [void]$sha.TransformFinalBlock($tampon, 0, 0)
    } finally { $flux.Dispose() }
    return [BitConverter]::ToString($sha.Hash).Replace('-', '').ToLowerInvariant()
  } finally { $sha.Dispose() }
}

function Write-Atomique([string]$Chemin, [byte[]]$Octets) {
  Assert-SansLien $Chemin
  New-Dossier ([IO.Path]::GetDirectoryName($Chemin))
  $temporaire = $Chemin + '.' + [Guid]::NewGuid().ToString('N') + '.tmp'
  try {
    [IO.File]::WriteAllBytes($temporaire, $Octets)
    Invoke-Patient { if ([IO.File]::Exists($Chemin)) { [IO.File]::Replace($temporaire, $Chemin, [NullString]::Value) } else { [IO.File]::Move($temporaire, $Chemin) } }
  } finally { if ([IO.File]::Exists($temporaire)) { [IO.File]::Delete($temporaire) } }
}

function Write-Json([string]$Chemin, $Objet) { Write-Atomique $Chemin ($script:Utf8.GetBytes((ConvertTo-Json -InputObject $Objet -Depth 12) + "`n")) }

# Rend $null si le fichier manque. Un fichier abîmé arrête la tâche.
function Read-Json([string]$Chemin) {
  if (![IO.File]::Exists($Chemin)) { return $null }
  try { return (ConvertFrom-Json -InputObject ([IO.File]::ReadAllText($Chemin, $script:Utf8))) }
  catch { Stop-Tache 'json-abime' "Ce fichier est abîmé : $Chemin" }
}

# Lit une propriété qui peut manquer.
function Get-Champ($Objet, [string]$Nom, $Defaut = $null) {
  if ($null -eq $Objet) { return $Defaut }
  if ($Objet -is [System.Collections.IDictionary]) { if ($Objet.Contains($Nom)) { return $Objet[$Nom] } else { return $Defaut } }
  $p = $Objet.PSObject.Properties[$Nom]
  if ($null -eq $p) { return $Defaut }
  return $p.Value
}

# ---- Verrou ----

# Garde un fichier ouvert tant que la tâche tourne. Rend l'objet à fermer.
function Open-Verrou($Chemins) {
  New-Dossier $Chemins.Journaux
  try { return New-Object IO.FileStream([IO.Path]::Combine($Chemins.Journaux, 'tache.verrou'), [IO.FileMode]::OpenOrCreate, [IO.FileAccess]::ReadWrite, [IO.FileShare]::None) }
  catch [IO.IOException] { Stop-Tache 'occupe' 'Une autre opération est déjà en cours.' 'Attends qu''elle se termine, puis recommence.' }
}

# ---- Téléchargement ----

function New-ClientHttp {
  [Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12
  $gestion = New-Object Net.Http.HttpClientHandler; $gestion.AllowAutoRedirect = $false
  $client = New-Object Net.Http.HttpClient($gestion)
  $client.Timeout = [TimeSpan]::FromSeconds(60)
  [void]$client.DefaultRequestHeaders.UserAgent.TryParseAdd('LOD-FR-Launcher')
  return $client
}

# Où mène un renvoi. Jamais de https vers http, même en passant : .NET Framework le suivrait sans rien dire.
function Get-Renvoi([Uri]$Ici, [Uri]$Vers) {
  if (!$Vers) { throw (New-Object IO.IOException('Le serveur renvoie vers une adresse vide')) }
  $suite = New-Object Uri($Ici, $Vers)
  if ($suite.Scheme -ne 'https' -and ($suite.Scheme -ne 'http' -or $Ici.Scheme -eq 'https')) { throw (New-Object IO.IOException('Le serveur renvoie vers une adresse non protégée')) }
  return $suite
}

# Demande une adresse et suit ses renvois. $Plage : la partie voulue du fichier. $Entiere : attendre toute la réponse.
function Send-Requete($Client, [string]$Url, $Plage = $null, [switch]$Entiere) {
  $ici = [Uri]$Url
  $mode = if ($Entiere) { [Net.Http.HttpCompletionOption]::ResponseContentRead } else { [Net.Http.HttpCompletionOption]::ResponseHeadersRead }
  for ($n = 0; $n -lt 10; $n++) {
    $requete = New-Object Net.Http.HttpRequestMessage([Net.Http.HttpMethod]::Get, $ici)
    if ($Plage) { $requete.Headers.Range = $Plage }
    $reponse = $Client.SendAsync($requete, $mode).GetAwaiter().GetResult()
    if ([int]$reponse.StatusCode -notin 301, 302, 303, 307, 308) { return $reponse }
    $vers = $reponse.Headers.Location; $reponse.Dispose()
    $ici = Get-Renvoi $ici $vers
  }
  throw (New-Object IO.IOException('Le serveur renvoie sans fin d''une adresse à l''autre'))
}

# Télécharge un composant {nom, url, octets, sha256} avec reprise, puis contrôle son empreinte. Rend le chemin du fichier prêt.
function Receive-Fichier($Chemins, $Composant, [string]$Id) {
  New-Dossier $Chemins.Telechargements
  $final = Join-Sur $Chemins.Telechargements $Composant.nom
  if ([IO.File]::Exists($final)) {
    if ((New-Object IO.FileInfo($final)).Length -eq $Composant.octets -and (Get-Empreinte $final) -ceq $Composant.sha256) { return $final }
    [IO.File]::Delete($final)
  }
  $partiel = Join-Sur $Chemins.Telechargements ($Composant.sha256 + '.partiel')
  $deja = if ([IO.File]::Exists($partiel)) { (New-Object IO.FileInfo($partiel)).Length } else { [long]0 }
  if ($deja -gt $Composant.octets) { [IO.File]::Delete($partiel); $deja = [long]0 }
  Assert-Espace $Chemins.Racine ($Composant.octets - $deja)
  $client = New-ClientHttp
  $progres = New-Progres $Id $Composant.octets 'octets' $deja
  try {
    $echecs = 0
    $record = $deja
    while ($deja -lt $Composant.octets) {
      Test-Annulation
      try {
        $plage = if ($deja -gt 0) { New-Object Net.Http.Headers.RangeHeaderValue($deja, $null) }
        $reponse = Send-Requete $client $Composant.url $plage
        try {
          if ([int]$reponse.StatusCode -eq 404) { Stop-Tache 'absent' "Le fichier $($Composant.nom) n'est pas sur le serveur." 'Réessaie plus tard.' }
          if (!$reponse.IsSuccessStatusCode) { throw (New-Object IO.IOException("Réponse $([int]$reponse.StatusCode) du serveur")) }
          # Un quota dépassé ou un Wi-Fi à accepter : écrite dans le fichier, cette page ferait perdre ce qui est déjà reçu.
          if ($reponse.Content.Headers.ContentType -and $reponse.Content.Headers.ContentType.MediaType -eq 'text/html') { throw (New-Object IO.IOException('Une page web est arrivée à la place du fichier')) }
          # Un serveur qui ignore la reprise renvoie tout depuis le début.
          if ($deja -gt 0 -and [int]$reponse.StatusCode -ne 206) { $deja = [long]0 }
          $recue = $reponse.Content.Headers.ContentRange
          if ($deja -gt 0 -and $recue -and $recue.From -ne $deja) { throw (New-Object IO.IOException('Le serveur a repris au mauvais endroit')) }
          $source = $reponse.Content.ReadAsStreamAsync().GetAwaiter().GetResult()
          $mode = if ($deja -gt 0) { [IO.FileMode]::Append } else { [IO.FileMode]::Create }
          $sortie = New-Object IO.FileStream($partiel, $mode, [IO.FileAccess]::Write, [IO.FileShare]::Read)
          try {
            $tampon = New-Object byte[] 262144
            while ($true) {
              $lecture = $source.ReadAsync($tampon, 0, $tampon.Length)
              if (!$lecture.Wait(60000)) { throw (New-Object IO.IOException('Le serveur ne répond plus')) }
              $n = $lecture.Result
              if ($n -le 0) { break }
              if ($deja + $n -gt $Composant.octets) { throw (New-Object IO.IOException('Le fichier reçu est plus grand que prévu')) }
              $sortie.Write($tampon, 0, $n)
              $deja += $n
              Step-Progres $progres $deja
              Test-Annulation
            }
          } finally { $sortie.Dispose(); $source.Dispose() }
          if ($deja -lt $Composant.octets) { throw (New-Object IO.IOException('Le fichier s''arrête trop tôt')) }
        } finally { $reponse.Dispose() }
      } catch {
        $e = $_.Exception
        while ($e.InnerException -and $e -isnot [OperationCanceledException]) { $e = $e.InnerException }
        # Une erreur déjà expliquée, ou un disque plein : recommencer n'y changerait rien.
        if ($e.Data['code'] -or ($e -is [IO.IOException] -and ($e.HResult -band 0xFFFF) -in 39, 112)) { throw $e }
        if ($script:FichierSuivi -and [IO.File]::Exists($script:FichierSuivi + '.annuler')) { throw (New-Object System.OperationCanceledException('Annulé.')) }
        # Recevoir encore les mêmes premiers octets, ce n'est pas avancer.
        if ($deja -gt $record) { $echecs = 0; $record = $deja }
        $echecs++
        if ($echecs -ge 6) { Stop-Tache 'telechargement' "Le téléchargement de $($Composant.nom) a échoué : $($e.Message)" 'Vérifie ta connexion, puis recommence. Le téléchargement reprendra où il en était.' }
        Start-Sleep -Milliseconds ([Math]::Min(500 * [Math]::Pow(2, $echecs), 15000))
      }
    }
  } finally { $client.Dispose() }
  Step-Progres $progres $deja -Force
  if ((Get-Empreinte $partiel) -cne $Composant.sha256) {
    [IO.File]::Delete($partiel)
    Stop-Tache 'empreinte' "Le fichier $($Composant.nom) est arrivé abîmé." 'Il a été effacé. Recommence le téléchargement.'
  }
  Invoke-Patient { [IO.File]::Move($partiel, $final) }
  return $final
}

# ---- Archives ----

# Déplie une archive dans un dossier neuf. $Choix reçoit le nom d'une entrée et rend son chemin relatif, ou $null pour l'ignorer.
function Expand-Archive2([string]$Archive, [string]$Destination, [scriptblock]$Choix, [string]$Id) {
  New-Dossier $Destination
  $zip = [IO.Compression.ZipFile]::OpenRead($Archive)
  try {
    $total = [long]0
    foreach ($e in $zip.Entries) { $total += $e.Length }
    $progres = New-Progres $Id $total
    $tampon = New-Object byte[] 1048576
    foreach ($e in $zip.Entries) {
      Test-Annulation
      $fait = $progres.Fait
      if (!$e.FullName.EndsWith('/')) {
        $relatif = & $Choix $e.FullName
        if ($relatif) {
          $chemin = Join-Sur $Destination $relatif
          New-Dossier ([IO.Path]::GetDirectoryName($chemin))
          $entree = $e.Open()
          try {
            $sortie = New-Object IO.FileStream($chemin, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::None)
            try {
              $ecrit = [long]0
              while (($n = $entree.Read($tampon, 0, $tampon.Length)) -gt 0) {
                $ecrit += $n
                if ($ecrit -gt $e.Length) { Stop-Tache 'archive' "Archive abîmée : $([IO.Path]::GetFileName($Archive))" }
                $sortie.Write($tampon, 0, $n)
                Step-Progres $progres ($fait + $ecrit)
                Test-Annulation
              }
              if ($ecrit -ne $e.Length) { Stop-Tache 'archive' "Archive abîmée : $([IO.Path]::GetFileName($Archive))" }
            } finally { $sortie.Dispose() }
          } finally { $entree.Dispose() }
        }
      }
      Step-Progres $progres ($fait + $e.Length)
    }
    Step-Progres $progres $total -Force
  } finally { $zip.Dispose() }
}
