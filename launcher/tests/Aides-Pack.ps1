# Aides des tests du pack 4K et des mises à jour : un serveur local qui sert des plages, et de faux packs.

# $Fichiers : chemin de l'adresse vers contenu. $Etat.Coupes : numéro de demande vers nombre d'octets avant la coupure.
# $Etat.Html : chemins refusés comme le fait Drive, avec une page web et le code 200. HtmlApres : pareil, mais après une coupure.
# $Etat.Annuler : fichier d'annulation créé à la demande numéro AnnulerA.
function Start-ServeurPlages([hashtable]$Fichiers) {
  $ecoute = New-Object Net.Sockets.TcpListener([Net.IPAddress]::Loopback, 0); $ecoute.Start()
  $etat = [hashtable]::Synchronized(@{ Fichiers = $Fichiers; Demandes = (New-Object System.Collections.ArrayList); Coupes = @{}; Html = @(); HtmlApres = @(); Renvois = @{}; Annuler = $null; AnnulerA = 0; Decale = 0; Date = 'Sun, 20 Dec 2026 07:46:42 GMT'; Nom = 'Pack 1816.zip' })
  $ps = [PowerShell]::Create()
  [void]$ps.AddScript({
    param($ecoute, $etat)
    while ($true) {
      try { $c = $ecoute.AcceptTcpClient() } catch { return }
      try {
        $f = $c.GetStream(); $lecteur = New-Object IO.StreamReader($f, [Text.Encoding]::ASCII)
        $chemin = $lecteur.ReadLine().Split(' ')[1]; $debut = [long]0; $fin = [long]-1; $plage = $false
        while (($l = $lecteur.ReadLine())) { if ($l -match '^Range: bytes=(\d+)-(\d*)') { $plage = $true; $debut = [long]$Matches[1]; if ($Matches[2]) { $fin = [long]$Matches[2] } } }
        $numero = $etat.Demandes.Add("$chemin $debut-$fin") + 1
        if ($etat.Annuler -and $numero -eq $etat.AnnulerA) { [IO.File]::WriteAllText($etat.Annuler, '') }
        $contenu = $etat.Fichiers[$chemin]; $plus = ''
        if ($etat.Html -contains $chemin) { $tete = '200 OK'; $type = 'text/html; charset=utf-8'; $contenu = [Text.Encoding]::ASCII.GetBytes('<html>Quota</html>'); $debut = 0; $n = $contenu.Length }
        elseif ($etat.Renvois[$chemin]) { $tete = '302 Found'; $type = 'text/plain'; $plus = "Location: $($etat.Renvois[$chemin])`r`n"; $contenu = New-Object byte[] 0; $debut = 0; $n = 0 }
        elseif ($null -eq $contenu) { $tete = '404 Not Found'; $type = 'text/plain'; $contenu = New-Object byte[] 0; $debut = 0; $n = 0 }
        else {
          $type = 'application/octet-stream'
          if ($fin -lt 0 -or $fin -ge $contenu.Length) { $fin = $contenu.Length - 1 }
          $n = [int]($fin - $debut + 1); $tete = '200 OK'
          if ($plage) { $tete = '206 Partial Content'; $plus = "Content-Range: bytes $(if ($debut) { $debut + $etat.Decale } else { 0 })-$fin/$($contenu.Length)`r`n" }
          $plus += "Content-Disposition: attachment; filename=`"$($etat.Nom)`"`r`nLast-Modified: $($etat.Date)`r`n"
        }
        $t = [Text.Encoding]::ASCII.GetBytes("HTTP/1.1 $tete`r`nContent-Type: $type`r`n${plus}Content-Length: $n`r`nConnection: close`r`n`r`n"); $f.Write($t, 0, $t.Length)
        if ($etat.Coupes.ContainsKey($numero)) { $n = [Math]::Min($n, $etat.Coupes[$numero]); $etat.Html = @($etat.HtmlApres) }
        $f.Write($contenu, $debut, $n); $f.Flush()
      } catch { } finally { $c.Close() }
    }
  }).AddArgument($ecoute).AddArgument($etat)
  [void]$ps.BeginInvoke()
  return @{ Base = "http://127.0.0.1:$($ecoute.LocalEndpoint.Port)"; Etat = $etat; Ecoute = $ecoute; Ps = $ps }
}
function Stop-ServeurPlages($Serveur) { $Serveur.Ecoute.Stop(); $Serveur.Ps.Dispose() }

function New-Octets([int]$Taille, [int]$Graine) { $o = New-Object byte[] $Taille; (New-Object Random $Graine).NextBytes($o); return , $o }
function Get-ShaOctets([byte[]]$Octets) { $s = [Security.Cryptography.SHA256]::Create(); return [BitConverter]::ToString($s.ComputeHash($Octets)).Replace('-', '').ToLowerInvariant() }

# Rend la somme CRC-32 et la forme comprimée, en les faisant calculer par le zip de .NET.
function Get-Comprime([byte[]]$Octets) {
  $m = New-Object IO.MemoryStream; $z = New-Object IO.Compression.ZipArchive($m, [IO.Compression.ZipArchiveMode]::Create, $true)
  $s = $z.CreateEntry('x').Open(); $s.Write($Octets, 0, $Octets.Length); $s.Dispose(); $z.Dispose(); $o = $m.ToArray()
  $c = [int][BitConverter]::ToUInt32($o, $o.Length - 6)
  $n = [int][BitConverter]::ToUInt32($o, $c + 20); $debut = 30 + [BitConverter]::ToUInt16($o, 26) + [BitConverter]::ToUInt16($o, 28)
  $r = New-Object byte[] $n; [Array]::Copy($o, $debut, $r, 0, $n)
  return @{ Crc = [BitConverter]::ToUInt32($o, $c + 16); Octets = $r }
}

# Écrit un zip à la main, pour choisir la méthode, le format zip64 et les défauts. Chaque entrée : Nom, Octets, et au choix Deflate, Drapeaux, Methode, Avant.
function New-ZipBrut($Entrees, [switch]$Zip64, [string]$Commentaire = '', [int]$NombreAnnonce = -1) {
  $m = New-Object IO.MemoryStream; $w = New-Object IO.BinaryWriter($m); $fiches = @()
  foreach ($e in $Entrees) {
    $c = Get-Comprime $e.Octets; $methode = 0; $corps = [byte[]]$e.Octets
    if ($e['Deflate']) { $methode = 8; $corps = [byte[]]$c.Octets }
    if ($e.ContainsKey('Methode')) { $methode = $e.Methode }
    if ($e['Avant']) { $w.Write([byte[]](New-Object byte[] $e.Avant)) }
    $nom = [Text.Encoding]::UTF8.GetBytes($e.Nom); $place = $m.Position; $drapeaux = [uint16](0x800 -bor [int]$e['Drapeaux'])
    $w.Write([uint32]0x04034b50); $w.Write([uint16]20); $w.Write($drapeaux); $w.Write([uint16]$methode); $w.Write([uint32]0); $w.Write([uint32]$c.Crc)
    $w.Write([uint32]$corps.Length); $w.Write([uint32]$e.Octets.Length); $w.Write([uint16]$nom.Length); $w.Write([uint16]4); $w.Write($nom); $w.Write([uint32]0)
    $w.Write($corps)
    $fiches += @{ Nom = $nom; Place = $place; Crc = $c.Crc; Corps = $corps.Length; Octets = $e.Octets.Length; Methode = $methode; Drapeaux = $drapeaux }
  }
  $debut = $m.Position
  foreach ($f in $fiches) {
    $w.Write([uint32]0x02014b50); $w.Write([uint16]45); $w.Write([uint16]45); $w.Write($f.Drapeaux); $w.Write([uint16]$f.Methode); $w.Write([uint32]0); $w.Write([uint32]$f.Crc)
    if ($Zip64) { $w.Write([uint32]::MaxValue); $w.Write([uint32]::MaxValue) } else { $w.Write([uint32]$f.Corps); $w.Write([uint32]$f.Octets) }
    $w.Write([uint16]$f.Nom.Length); $w.Write([uint16]$(if ($Zip64) { 28 } else { 0 })); $w.Write([uint16]0); $w.Write([uint32]0); $w.Write([uint32]0)
    if ($Zip64) { $w.Write([uint32]::MaxValue) } else { $w.Write([uint32]$f.Place) }
    $w.Write($f.Nom)
    if ($Zip64) { $w.Write([uint16]1); $w.Write([uint16]24); $w.Write([long]$f.Octets); $w.Write([long]$f.Corps); $w.Write([long]$f.Place) }
  }
  $long = $m.Position - $debut; $nombre = if ($NombreAnnonce -ge 0) { $NombreAnnonce } else { $fiches.Count }
  if ($Zip64) {
    $z = $m.Position
    $w.Write([uint32]0x06064b50); $w.Write([long]44); $w.Write([uint16]45); $w.Write([uint16]45); $w.Write([uint32]0); $w.Write([uint32]0); $w.Write([long]$nombre); $w.Write([long]$nombre); $w.Write([long]$long); $w.Write([long]$debut)
    $w.Write([uint32]0x07064b50); $w.Write([uint32]0); $w.Write([long]$z); $w.Write([uint32]1)
    $nombre = 65535; $long = [uint32]::MaxValue; $debut = [uint32]::MaxValue
  }
  $t = [Text.Encoding]::UTF8.GetBytes($Commentaire)
  $w.Write([uint32]0x06054b50); $w.Write([uint32]0); $w.Write([uint16]$nombre); $w.Write([uint16]$nombre); $w.Write([uint32]$long); $w.Write([uint32]$debut); $w.Write([uint16]$t.Length); $w.Write($t)
  $w.Flush()
  return , $m.ToArray()
}

# Un petit pack complet, son catalogue et nos titres, dans une racine d'essai. Rend le zip et ses contenus.
function New-FauxPack($Chemins, [switch]$Zip64, [string[]]$Deflate = @()) {
  $contenus = [ordered]@{
    'Lisez.txt' = (New-Octets 300 1); 'ArenaHD/Sky/000.png' = (New-Octets 5000 2); 'ArenaHD/Surface/000.png' = (New-Octets 4000 3)
    'Disc1-4K/005.zip' = (New-Octets 600000 4); 'Disc1-4K/006.zip' = (New-Octets 7000 5); 'Discs2-4-4K/aa.zip' = (New-Octets 6000 6)
    'mods/Arene.jar' = (New-Octets 900 7); 'mods/Decor1.jar' = (New-Octets 800 8); 'mods/Decor2.jar' = (New-Octets 700 9); 'mods/Menus.jar' = (New-Octets 650 10)
  }
  $titres = @(0, 1 | ForEach-Object { @{ entree = "t/name$_.rgba"; octets = (New-Octets 400 (20 + $_)) } })
  $anglais = @(@{ Nom = 'a.class'; Octets = (New-Octets 90 30) }) + @(0, 1 | ForEach-Object { @{ Nom = "t/name$_.rgba"; Octets = (New-Octets 400 (31 + $_)) } }) + @(@{ Nom = 'b.txt'; Octets = (New-Octets 50 33) })
  $contenus['mods/Warp.jar'] = New-ZipBrut $anglais
  $francais = New-ZipBrut @($anglais | ForEach-Object { $a = $_; $t = @($titres | Where-Object { $_.entree -eq $a.Nom }); if ($t.Count) { @{ Nom = $a.Nom; Octets = $t[0].octets } } else { $a } })
  $groupe = @{ 'ArenaHD/Sky/000.png' = 'arenes'; 'ArenaHD/Surface/000.png' = 'arenes'; 'mods/Arene.jar' = 'arenes'; 'mods/Warp.jar' = 'monde'; 'mods/Decor1.jar' = 'decors'; 'mods/Decor2.jar' = 'decors'; 'Disc1-4K/005.zip' = 'decors'; 'Disc1-4K/006.zip' = 'decors'; 'Discs2-4-4K/aa.zip' = 'decors' }
  $fichiers = @($contenus.Keys | Where-Object { $groupe[$_] } | ForEach-Object { [ordered]@{ chemin = $_; groupe = $groupe[$_]; octets = $contenus[$_].Length; sha256 = (Get-ShaOctets $contenus[$_]); crc32 = ('{0:x8}' -f (Get-Comprime $contenus[$_]).Crc) } })
  Write-Json ([IO.Path]::Combine($Chemins.Launcher, 'pack4k.json')) ([ordered]@{
    schema = 1; version = '1816'
    groupes = @(@{ id = 'decors'; modules = @('disc1_scenery', 'later_scenery') }, @{ id = 'arenes'; modules = @('seraphim_arenas') }, @{ id = 'monde'; modules = @('warp_fx') })
    modules = @{ disc1_scenery = 'mods/Decor1.jar'; later_scenery = 'mods/Decor2.jar'; seraphim_arenas = 'mods/Arene.jar'; warp_fx = 'mods/Warp.jar' }
    options = @{ module = 'scenery.module.{id}'; liste = 'scenery.managed'; encode = 'scenery.utf8.{propriete}'; textures = @(
        @{ propriete = 'disc1.textures'; dossier = 'Disc1-4K'; module = 'disc1_scenery'; entier = $false }, @{ propriete = 'later.textures'; dossier = 'Discs2-4-4K'; module = 'later_scenery'; entier = $false }, @{ propriete = 'arena.textures'; dossier = 'ArenaHD'; module = 'seraphim_arenas'; entier = $true }) }
    titres = @{ module = 'warp_fx'; source = 'mods/Warp.jar'; chemin = 'mods/Warp-FR.jar'; octets = $francais.Length; sha256 = (Get-ShaOctets $francais) }
    fichiers = $fichiers })
  $dossier = [IO.Path]::Combine($Chemins.Launcher, 'titres'); New-Dossier $dossier
  $liste = @(); $i = 0
  foreach ($t in $titres) {
    $s = New-Object IO.Compression.GZipStream([IO.File]::Create([IO.Path]::Combine($dossier, "n$i.gz")), [IO.Compression.CompressionMode]::Compress); $s.Write($t.octets, 0, $t.octets.Length); $s.Dispose()
    $liste += @{ entree = $t.entree; fichier = "n$i.gz"; crc32 = ('{0:x8}' -f (Get-Comprime $t.octets).Crc); sha256 = (Get-ShaOctets $t.octets) }; $i++
  }
  Write-Json ([IO.Path]::Combine($dossier, 'titres.json')) @{ schema = 1; titres = $liste }
  $zip = New-ZipBrut @($contenus.Keys | ForEach-Object { @{ Nom = $_; Octets = $contenus[$_]; Deflate = ($Deflate -contains $_) } }) -Zip64:$Zip64
  return @{ Zip = $zip; Contenus = $contenus; Francais = $francais }
}
function Set-VersionsPack($Chemins, [string]$Url) { Write-Json $Chemins.Versions @{ schema = 1; composants = @{ pack4k = @{ version = '1816'; nom = 'Pack 1816.zip'; url = $Url; octets = 5; page = 'https://exemple.invalid/dossier' } } } }
function Get-Relatifs([string]$Dossier) { return @(Get-ChildItem -LiteralPath $Dossier -Recurse -File | ForEach-Object { $_.FullName.Substring($Dossier.Length + 1).Replace('\', '/') } | Sort-Object) }
