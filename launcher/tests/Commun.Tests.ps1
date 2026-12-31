# Un petit serveur HTTP local, dans un autre processus léger (fil), qui sait couper et reprendre.
function Start-Serveur([byte[]]$Contenu, [int]$CoupeApres = 0, [bool]$Reprise = $true) {
  $ecoute = New-Object Net.Sockets.TcpListener([Net.IPAddress]::Loopback, 0); $ecoute.Start()
  $etat = [hashtable]::Synchronized(@{ Demandes = 0; Plages = New-Object System.Collections.ArrayList })
  $ps = [PowerShell]::Create()
  [void]$ps.AddScript({
    param($ecoute, $contenu, $coupe, $reprise, $etat)
    while ($true) {
      try { $c = $ecoute.AcceptTcpClient() } catch { return }
      try {
        $f = $c.GetStream(); $lecteur = New-Object IO.StreamReader($f, [Text.Encoding]::ASCII); $debut = 0
        while (($l = $lecteur.ReadLine())) { if ($l -match '^Range: bytes=(\d+)-') { $debut = [int]$Matches[1] } }
        $etat.Demandes++; [void]$etat.Plages.Add($debut)
        if (!$reprise) { $debut = 0 }
        $tete = if ($debut) { "HTTP/1.1 206 Partial Content`r`nContent-Range: bytes $debut-$($contenu.Length - 1)/$($contenu.Length)`r`n" } else { "HTTP/1.1 200 OK`r`n" }
        $t = [Text.Encoding]::ASCII.GetBytes($tete + "Content-Length: $($contenu.Length - $debut)`r`nConnection: close`r`n`r`n"); $f.Write($t, 0, $t.Length)
        $n = $contenu.Length - $debut; if ($coupe -and $etat.Demandes -eq 1) { $n = $coupe }
        $f.Write($contenu, $debut, $n); $f.Flush()
      } catch { } finally { $c.Close() }
    }
  }).AddArgument($ecoute).AddArgument($Contenu).AddArgument($CoupeApres).AddArgument($Reprise).AddArgument($etat)
  [void]$ps.BeginInvoke()
  return @{ Url = "http://127.0.0.1:$($ecoute.LocalEndpoint.Port)/f"; Etat = $etat; Arret = { $ecoute.Stop(); $ps.Dispose() }.GetNewClosure() }
}
function New-Contenu([int]$Taille) { $o = New-Object byte[] $Taille; (New-Object Random 7).NextBytes($o); return , $o }
function Get-Sha([byte[]]$Octets) { $s = [Security.Cryptography.SHA256]::Create(); return [BitConverter]::ToString($s.ComputeHash($Octets)).Replace('-', '').ToLowerInvariant() }

Test 'Join-Sur refuse de sortir de la racine' {
  param($d)
  foreach ($r in '../a', 'a/../../b', 'C:/x', '/x', 'a//b', 'a:flux', 'nul', 'COM1.txt', 'a/. ', 'a.', '') { Refuse 'chemin-refuse' { Join-Sur $d $r } }
  Egal ([IO.Path]::Combine($d, 'mods', "l'été.jar")) (Join-Sur $d "mods\l'été.jar")
}
Test 'Liens : toute la chaîne depuis la racine est contrôlée, pas la racine elle-même' {
  param($d)
  $sorte = if ([IO.Path]::DirectorySeparatorChar -eq '/') { 'SymbolicLink' } else { 'Junction' }
  New-Dossier "$d/ailleurs/b"; New-Dossier "$d/vraie"; $r = [IO.Path]::Combine($d, 'racine'); [void](New-Item -ItemType $sorte -Path $r -Value ([IO.Path]::Combine($d, 'vraie')))
  try {
    $c = Get-Chemins $r; New-Dossier $c.Etat; Write-Json $c.Reglages @{ a = 1 }
    $l = [IO.Path]::Combine($r, 'sauvegardes'); [void](New-Item -ItemType $sorte -Path $l -Value ([IO.Path]::Combine($d, 'ailleurs')))
    try {
      Refuse 'lien-refuse' { Join-Sur $c.Sauvegardes 'b' }; Refuse 'lien-refuse' { Join-Sur "$($c.Sauvegardes)/b" 'c' }; Refuse 'lien-refuse' { New-Dossier "$($c.Sauvegardes)/n" }
      Refuse 'lien-refuse' { Write-Json "$($c.Sauvegardes)/b/x.json" @{} }; Refuse 'lien-refuse' { Remove-DossierSur $c.Sauvegardes 'b' }
    } finally { [IO.Directory]::Delete($l) }
    Egal @('b') @(Get-ChildItem -LiteralPath "$d/ailleurs" -Recurse | ForEach-Object Name)
    # Un lien rangé dans un dossier à effacer : le lien part, pas ce qu'il désigne.
    New-Dossier "$($c.Racine)/telechargements/x"; [IO.File]::WriteAllText("$d/ailleurs/b/a.txt", 'à moi'); [void](New-Item -ItemType $sorte -Path ([IO.Path]::Combine($c.Telechargements, 'x', 'l')) -Value ([IO.Path]::Combine($d, 'ailleurs')))
    Remove-DossierSur $c.Telechargements 'x'; Egal 'à moi' ([IO.File]::ReadAllText("$d/ailleurs/b/a.txt")); Egal $false ([IO.Directory]::Exists("$($c.Telechargements)/x"))
  } finally { [IO.Directory]::Delete($r) }
}
Test 'Suivi : une ligne JSON par événement, avec les accents' {
  param($d)
  $s = [IO.Path]::Combine($d, 's.jsonl'); Initialize-Suivi $s
  Write-Etape 'java' 'Java à installer' 1 3; Write-Suivi 'fin' @{ ok = $true; resultat = @{ liste = @('un') } }
  $l = Lire-Suivi $s; Egal 2 $l.Count; Egal 'Java à installer' $l[0].titre; Egal @('un') $l[1].resultat.liste
}
Test 'Annulation : le fichier .annuler arrête la tâche' {
  param($d)
  $s = [IO.Path]::Combine($d, 's.jsonl'); Initialize-Suivi $s; Test-Annulation
  [IO.File]::WriteAllText($s + '.annuler', '')
  $vu = $false; try { Test-Annulation } catch [OperationCanceledException] { $vu = $true }
  Vrai $vu 'annulation vue'
}
Test 'JSON : aller-retour atomique, absent et abîmé' {
  param($d)
  $f = [IO.Path]::Combine($d, 'a', 'x.json'); Egal $null (Read-Json $f)
  Write-Json $f @{ nom = 'é' }; Write-Json $f @{ nom = 'è' }; Egal 'è' (Read-Json $f).nom
  Egal 1 @(Get-ChildItem -LiteralPath ([IO.Path]::GetDirectoryName($f))).Count
  [IO.File]::WriteAllText($f, '{'); Refuse 'json-abime' { Read-Json $f }
  Egal 'non' (Get-Champ (ConvertFrom-Json '{"a":1}') 'b' 'non')
}
Test 'Écriture : un fichier retenu un instant par un autre programme n''arrête rien' {
  param($d)
  $f = [IO.Path]::Combine($d, 'x.json'); Write-Json $f @{ nom = 'un' }
  $etat = [hashtable]::Synchronized(@{ Tenu = $false }); $ps = [PowerShell]::Create()
  [void]$ps.AddScript({ param($f, $etat) $h = [IO.File]::Open($f, 'Open', 'Read', 'None'); $etat.Tenu = $true; Start-Sleep -Milliseconds 400; $h.Dispose() }).AddArgument($f).AddArgument($etat)
  $fil = $ps.BeginInvoke(); while (!$etat.Tenu) { Start-Sleep -Milliseconds 5 }
  Write-Json $f @{ nom = 'deux' }; [void]$ps.EndInvoke($fil); $ps.Dispose(); Egal 'deux' (Read-Json $f).nom
  # Une panne qui dure finit par se dire, et une erreur d'une autre sorte n'attend pas.
  $avant = $script:Patience; $script:Patience = 200; $n = @{ Essais = 0 }
  try {
    $vu = $false; try { Invoke-Patient { $n.Essais++; throw (New-Object IO.IOException 'tenu') } } catch { $vu = "$_" -match 'tenu' }
    Vrai ($vu -and $n.Essais -gt 1) 'plusieurs essais, puis l''erreur'
    foreach ($e in (New-Object IO.FileNotFoundException 'absent'), (New-Object InvalidOperationException 'autre')) { $n.Essais = 0; try { Invoke-Patient { $n.Essais++; throw $e } } catch { }; Egal 1 $n.Essais }
  } finally { $script:Patience = $avant }
}
Test 'Verrou : une seule tâche à la fois' {
  param($d)
  $c = Get-Chemins $d; $v = Open-Verrou $c
  try { Refuse 'occupe' { Open-Verrou $c } } finally { $v.Dispose() }
  (Open-Verrou $c).Dispose()
}
Test 'Téléchargement coupé puis repris où il en était' {
  param($d)
  $o = New-Contenu 900000; $s = Start-Serveur $o 300000
  try {
    $f = Receive-Fichier (Get-Chemins $d) @{ nom = 'x.zip'; url = $s.Url; octets = 900000; sha256 = (Get-Sha $o) } 'x' 6>$null
    Egal (Get-Sha $o) (Get-Empreinte $f); Egal 2 $s.Etat.Demandes; Vrai ($s.Etat.Plages[1] -gt 0) 'reprise demandée'
  } finally { & $s.Arret }
}
Test 'Téléchargement : un serveur sans reprise recommence du début' {
  param($d)
  $o = New-Contenu 700000; $s = Start-Serveur $o 200000 $false
  try { $f = Receive-Fichier (Get-Chemins $d) @{ nom = 'x.zip'; url = $s.Url; octets = 700000; sha256 = (Get-Sha $o) } 'x'; Egal (Get-Sha $o) (Get-Empreinte $f) } finally { & $s.Arret }
}
Test 'Téléchargement : une mauvaise empreinte est refusée et effacée' {
  param($d)
  $o = New-Contenu 5000; $s = Start-Serveur $o
  try { Refuse 'empreinte' { Receive-Fichier (Get-Chemins $d) @{ nom = 'x.zip'; url = $s.Url; octets = 5000; sha256 = ('0' * 64) } 'x' } } finally { & $s.Arret }
  Egal 0 @(Get-ChildItem -LiteralPath (Get-Chemins $d).Telechargements).Count
}
Test 'Téléchargement : un fichier absent du serveur se dit tout de suite' {
  param($d)
  . ([IO.Path]::Combine($PSScriptRoot, 'Aides-Pack.ps1')); $s = Start-ServeurPlages @{}
  try { Refuse 'absent' { Receive-Fichier (Get-Chemins $d) @{ nom = 'x.zip'; url = "$($s.Base)/x"; octets = 5000; sha256 = ('0' * 64) } 'x' }; Egal 1 $s.Etat.Demandes.Count } finally { Stop-ServeurPlages $s }
}
Test 'Téléchargement : chaque renvoi est contrôlé avant d''être suivi' {
  param($d)
  Egal 'https://b.exemple/f' (Get-Renvoi 'https://a.exemple/x' 'https://b.exemple/f').AbsoluteUri; Egal 'https://a.exemple/y' (Get-Renvoi 'https://a.exemple/x' '/y').AbsoluteUri; Egal 'http://127.0.0.1:1/y' (Get-Renvoi 'http://127.0.0.1:1/x' '/y').AbsoluteUri
  foreach ($vers in 'http://a.exemple/x', 'file:///etc/passwd', '//b.exemple/f') { $texte = 'suivi'; try { [void](Get-Renvoi 'https://a.exemple/x' $vers) } catch { $texte = $_.Exception.Message }; if ($vers.StartsWith('//')) { Egal 'suivi' $texte } else { Vrai ($texte -match 'non protégée') "$vers : $texte" } }
  # Pour de vrai : deux renvois, avec reprise au bon endroit. Puis un cercle.
  . ([IO.Path]::Combine($PSScriptRoot, 'Aides-Pack.ps1')); $o = New-Contenu 5000; $s = Start-ServeurPlages @{ '/x' = $o }; $s.Etat.Renvois = @{ '/a' = '/b'; '/b' = "$($s.Base)/x"; '/c' = '/c' }; function Start-Sleep { }
  $c = Get-Chemins $d; New-Dossier $c.Telechargements; [IO.File]::WriteAllBytes([IO.Path]::Combine($c.Telechargements, (Get-Sha $o) + '.partiel'), [byte[]]$o[0..999])
  try {
    Egal (Get-Sha $o) (Get-Empreinte (Receive-Fichier $c @{ nom = 'x.zip'; url = "$($s.Base)/a"; octets = 5000; sha256 = (Get-Sha $o) } 'x')); Egal @('/a 1000--1', '/b 1000--1', '/x 1000--1') @($s.Etat.Demandes)
    Refuse 'telechargement' { Receive-Fichier $c @{ nom = 'y.zip'; url = "$($s.Base)/c"; octets = 5000; sha256 = ('0' * 64) } 'x' }
  } finally { Stop-ServeurPlages $s }
}
Test 'Téléchargement : un disque plein se dit tout de suite, sans parler de connexion' {
  param($d)
  $s = Start-Serveur (New-Contenu 5000); $tours = @{ N = 0 }; function Start-Sleep { throw 'nouvel essai inutile' }
  function Test-Annulation { $tours.N++; if ($tours.N -gt 1) { throw (New-Object IO.IOException('Espace insuffisant sur le disque.', -2147024784)) } }
  $texte = ''; try { [void](Receive-Fichier (Get-Chemins $d) @{ nom = 'x.zip'; url = $s.Url; octets = 5000; sha256 = ('0' * 64) } 'x') } catch { $texte = $_.Exception.Message } finally { & $s.Arret }
  Egal 'Espace insuffisant sur le disque.' $texte; Egal 1 $s.Etat.Demandes
}
Test 'Téléchargement : une reprise mal placée n''est pas écrite' {
  param($d)
  . ([IO.Path]::Combine($PSScriptRoot, 'Aides-Pack.ps1')); $s = Start-ServeurPlages @{ '/x' = (New-Contenu 5000) }; $s.Etat.Decale = 10; function Start-Sleep { }
  $c = Get-Chemins $d; New-Dossier $c.Telechargements; $partiel = [IO.Path]::Combine($c.Telechargements, ('0' * 64) + '.partiel'); [IO.File]::WriteAllText($partiel, 'debut')
  try { Refuse 'telechargement' { Receive-Fichier $c @{ nom = 'x.zip'; url = "$($s.Base)/x"; octets = 5000; sha256 = ('0' * 64) } 'x' }; Egal 'debut' ([IO.File]::ReadAllText($partiel)) } finally { Stop-ServeurPlages $s }
}
Test 'Téléchargement : une page web à la place du fichier finit par une erreur' {
  param($d)
  . ([IO.Path]::Combine($PSScriptRoot, 'Aides-Pack.ps1')); $s = Start-ServeurPlages @{}; $s.Etat.Html = @('/x'); Initialize-Suivi "$d/s.jsonl"
  # Sans limite, la boucle ne finirait jamais : l'annulation l'arrête.
  $s.Etat.Annuler = "$d/s.jsonl.annuler"; $s.Etat.AnnulerA = 40; function Start-Sleep { }
  # Et ce qui était déjà reçu reste.
  $c = Get-Chemins $d; New-Dossier $c.Telechargements; $partiel = [IO.Path]::Combine($c.Telechargements, ('0' * 64) + '.partiel'); [IO.File]::WriteAllText($partiel, 'debut')
  try { Refuse 'telechargement' { Receive-Fichier $c @{ nom = 'x.zip'; url = "$($s.Base)/x"; octets = 5000; sha256 = ('0' * 64) } 'x' }; Egal 6 $s.Etat.Demandes.Count; Egal 'debut' ([IO.File]::ReadAllText($partiel)) } finally { Stop-ServeurPlages $s }
}
Test 'Téléchargement : un fichier toujours trop court finit par une erreur' {
  param($d)
  Initialize-Suivi "$d/s.jsonl"; $tours = @{ N = 0 }; function Start-Sleep { $tours.N++; if ($tours.N -gt 20) { [IO.File]::WriteAllText("$d/s.jsonl.annuler", '') } }
  $s = Start-Serveur (New-Contenu 500) 0 $false
  try { Refuse 'telechargement' { Receive-Fichier (Get-Chemins $d) @{ nom = 'x.zip'; url = $s.Url; octets = 5000; sha256 = ('0' * 64) } 'x' }; Egal 6 $s.Etat.Demandes } finally { & $s.Arret }
}
Test 'Archive : entrées choisies, et refus de sortir du dossier' {
  param($d)
  $a = [IO.Path]::Combine($d, 'a.zip'); $z = [IO.Compression.ZipFile]::Open($a, 'Create')
  foreach ($n in 'LOD/garde.txt', 'LOD/ignore.txt') { $w = New-Object IO.StreamWriter($z.CreateEntry($n).Open()); $w.Write($n); $w.Dispose() }
  $z.Dispose()
  $s = [IO.Path]::Combine($d, 's.jsonl'); Initialize-Suivi $s
  Expand-Archive2 $a ([IO.Path]::Combine($d, 'x')) { param($n) if ($n -like '*garde*') { $n.Substring(4) } } 'a'
  Egal @('garde.txt') @(Get-ChildItem -LiteralPath ([IO.Path]::Combine($d, 'x')) | ForEach-Object Name)
  Refuse 'chemin-refuse' { Expand-Archive2 $a ([IO.Path]::Combine($d, 'y')) { param($n) '../' + $n } 'a' }
}
