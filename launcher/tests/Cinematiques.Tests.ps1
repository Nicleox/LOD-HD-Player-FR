. ([IO.Path]::Combine($PSScriptRoot, 'Aides-Pack.ps1'))
# Le serveur local de Commun.Tests.ps1, sans relancer ses tests quand un filtre ne garde que ce fichier
if (!(Get-Command 'Start-Serveur' -ErrorAction SilentlyContinue)) {
  $arbre = [Management.Automation.Language.Parser]::ParseFile([IO.Path]::Combine($PSScriptRoot, 'Commun.Tests.ps1'), [ref]$null, [ref]$null)
  foreach ($fonction in $arbre.EndBlock.Statements | Where-Object { $_ -is [Management.Automation.Language.FunctionDefinitionAst] }) { . ([scriptblock]::Create($fonction.Extent.Text)) }
}

# Un vrai fichier MP4 en plus petit : les mêmes boîtes que celui de ffmpeg, sans image à regarder.
function New-Mp4([int]$Images, [int]$Donnees = 200) {
  $u32 = { param($n) $o = [BitConverter]::GetBytes([uint32]$n); [Array]::Reverse($o); $o }
  $boite = { param($type, [byte[]]$corps) (& $u32 (8 + $corps.Length)) + [Text.Encoding]::ASCII.GetBytes($type) + $corps }
  $stsz = & $boite 'stsz' ([byte[]](@(0) * 8 + (& $u32 $Images)))
  $hdlr = & $boite 'hdlr' ([byte[]](@(0) * 8 + [Text.Encoding]::ASCII.GetBytes('vide') + @(0) * 13))
  $mdia = & $boite 'mdia' ([byte[]]($hdlr + (& $boite 'minf' ([byte[]](& $boite 'stbl' ([byte[]]$stsz))))))
  $moov = & $boite 'moov' ([byte[]](& $boite 'trak' ([byte[]]$mdia)))
  return , [byte[]]((& $boite 'ftyp' ([Text.Encoding]::ASCII.GetBytes('isom'))) + $moov + (& $boite 'mdat' ([byte[]](@(7) * $Donnees))))
}

# Une installation complète mais fausse : outils, disques, carte, Python et exportateur. À charger avec « . $FausseInstallation » dans un test.
$FausseInstallation = {
  $script:AttenteReprise = 1; $script:SilenceMaximum = 900
  $ch = Get-Chemins $d
  $c = Get-CheminsCinematiques $ch
  New-Dossier $c.Scripts; New-Dossier ([IO.Path]::Combine($ch.Fichiers, 'STR')); New-Dossier $c.modeles
  $vrais = [IO.Path]::Combine([IO.Path]::GetDirectoryName($PSScriptRoot), 'cinematiques')
  Write-Json ([IO.Path]::Combine($c.Scripts, 'liste.json')) @(
    @{ nom = 'UNH'; titre = 'Cinématique 1, CD 1'; cd = 1; images = 60; rendues = 72; groupes = 2 },
    @{ nom = 'DEUXH'; titre = 'Cinématique 2, CD 1'; cd = 1; images = 50; rendues = 50; groupes = 2 })
  Write-Json ([IO.Path]::Combine($c.Scripts, 'outils.json')) @{ modeles = @(@{ nom = 'm.bin'; octets = 4 }); paquets = @(@{ octets = 10 }); uv = @{ octets = 1 }; python = @{ octets = 2; version = '3.12.13' }; seedvr2 = @{ octets = 3 }; installe = @{ paquets = 100; cheminLePlusLong = 20 } }
  [IO.File]::WriteAllText([IO.Path]::Combine($c.modeles, 'm.bin'), '1234')
  $ffmpeg = [IO.Path]::Combine($c.paquets, 'imageio_ffmpeg', 'binaries', 'ffmpeg-win-x86_64-v7.1.exe'); New-Dossier ([IO.Path]::GetDirectoryName($ffmpeg)); [IO.File]::WriteAllText($ffmpeg, 'x')
  Write-Json $c.Marque @{ outils = (Get-Empreinte ([IO.Path]::Combine($c.Scripts, 'outils.json'))) }
  foreach ($n in 'UNH', 'DEUXH') { [IO.File]::WriteAllText([IO.Path]::Combine($ch.Fichiers, 'STR', "$n.IKI"), $n) }
  $s = [IO.Path]::Combine($d, 's.jsonl'); Initialize-Suivi $s

  [IO.File]::WriteAllBytes([IO.Path]::Combine($d, 'UNH.finie'), (New-Mp4 72)); [IO.File]::WriteAllBytes([IO.Path]::Combine($d, 'DEUXH.finie'), (New-Mp4 60))
  # Le faux Python note chaque appel. Dans UNH.mode ou DEUXH.mode : ce qu'il doit rater.
  $faux = [IO.Path]::Combine($d, 'faux.ps1')
  [IO.File]::WriteAllText($faux, @'
$commande, $dossier, $numero, $autres = $args
$racine = [IO.Path]::GetDirectoryName($PSCommandPath)
[IO.File]::AppendAllText([IO.Path]::Combine($racine, 'appels.txt'), "$commande $([IO.Path]::GetFileName($dossier)) $(if ($commande -eq 'plan') { $numero })`n".Replace(" `n", "`n"))
function Ecrire($nom, $texte) { [IO.File]::WriteAllText([IO.Path]::Combine($dossier, $nom), $texte) }
$m = [IO.Path]::Combine($racine, [IO.Path]::GetFileName($dossier) + '.mode')
$mode = if ([IO.File]::Exists($m)) { [IO.File]::ReadAllText($m) } else { '' }
if ($mode -eq "echec-$commande") { [Console]::Error.WriteLine('panne simulee'); exit 1 }
if ($commande -eq 'export') { Ecrire 'images.rgba' ('x' * 240); Ecrire 'images.rgba.json' '{"width":1,"height":1,"frames":60,"rate":"25/2"}' }
if ($commande -eq 'plans') {
  # UNH est rendue sans ses doubles, 6 images pour 5. DEUXH garde les siennes.
  if ([IO.Path]::GetFileName($dossier) -eq 'UNH') { Ecrire 'video.json' '{"largeur":320,"hauteur":224,"cadence":"15/1","disque":60,"images":72,"plans":[{"debut":0,"fin":40},{"debut":40,"fin":72}]}' }
  else { Ecrire 'video.json' '{"largeur":320,"hauteur":224,"cadence":"25/2","disque":60,"images":60,"plans":[{"debut":0,"fin":40},{"debut":40,"fin":60}]}' }
}
if ($commande -eq 'verifier') { foreach ($f in [IO.Directory]::GetFiles($dossier, '*.mkv')) { if ([IO.File]::ReadAllText($f) -ne 'plan') { [IO.File]::Delete($f) } } }
if ($commande -eq 'plan') {
  Ecrire ('{0:000}.source.mkv' -f [int]$numero) 'x'
  Ecrire 'avancement.txt' "0.0000`n0.5000`n"
  if ($mode -eq "attend-$numero") {
    # Un enfant qui survivrait si seul son parent était tué
    $e = Start-Process -FilePath (Get-Process -Id $PID).Path -ArgumentList '-NoProfile', '-Command', 'Start-Sleep 60' -PassThru
    [IO.File]::WriteAllText([IO.Path]::Combine($racine, 'pids.txt'), "$PID $($e.Id)")
    Start-Sleep 60
  }
  Ecrire ('{0:000}.mkv' -f [int]$numero) 'plan'
}
if ($commande -eq 'assembler') { foreach ($f in [IO.Directory]::GetFiles($dossier, '*.mkv')) { if ([IO.File]::ReadAllText($f) -ne 'plan') { exit 1 } }; $nom = [IO.Path]::GetFileName($dossier); [IO.File]::Copy([IO.Path]::Combine($racine, "$nom.finie"), [IO.Path]::Combine($dossier, 'video.mp4'), $true); Ecrire 'video.mp4.json' $(if ($mode -eq 'longueur') { '{"images":59}' } elseif ($nom -eq 'UNH') { '{"images":72}' } else { '{"images":60}' }) }
'@, (New-Object Text.UTF8Encoding($true)))
  $coquille = @((Get-Process -Id $PID).Path, '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', $faux)
  function Get-CommandePython($C) { return , $coquille }
  function Get-CommandeExport($Chemins, $Nom) { return , ($coquille + @('export', [IO.Path]::Combine((Get-CheminsCinematiques $Chemins).travail, $Nom))) }
  function Get-CartesNvidia($Delai) { return , @(@{ numero = 1; nom = 'Fausse RTX'; memoire = 16376; pilote = 595.97 }) }
  function Get-PlaceLibre($Chemin) { return [long]900e9 }
  function Test-VisualC { return $true }
  function Test-SurBatterie { return $false }
  function Appels { $f = [IO.Path]::Combine($d, 'appels.txt'); return , @(if ([IO.File]::Exists($f)) { [IO.File]::ReadAllLines($f) }) }
  function Mode($Nom, $Texte) { [IO.File]::WriteAllText([IO.Path]::Combine($d, "$Nom.mode"), $Texte) }
  function Finie($Nom) { return [IO.File]::Exists([IO.Path]::Combine($c.Videos, "$Nom.mp4")) }
}

Test 'Cinématiques : la liste livrée a les 18 vidéos dans l''ordre du jeu, sans rien dévoiler' {
  param($d)
  $c = Get-CheminsCinematiques (Get-Chemins $d); $c.Scripts = [IO.Path]::Combine([IO.Path]::GetDirectoryName($PSScriptRoot), 'cinematiques')
  $l = Read-ListeCinematiques $c
  Egal 'DEMOH OPENH WAR1H DEMO2 TVRH GOAST ROZEH TREEH WAR2H BLACKH DRAGON1 DENIN DENIN2 DRAGON2 DEIASH MOONH ENDING1H ENDING2H' (@($l | ForEach-Object { $_.nom }) -join ' ')
  for ($i = 0; $i -lt $l.Count; $i++) { Egal "Cinématique $($i + 1), CD $($l[$i].cd)" $l[$i].titre }
  $t = Get-TailleOutils (Read-OutilsCinematiques $c)
  Vrai ($t.Telecharge -gt 11e9 -and $t.Telecharge -lt 13e9 -and $t.Installe -gt 13e9 -and $t.Installe -lt 15e9) "tailles $($t.Telecharge) $($t.Installe)"
}
Test 'Cinématiques : temps compté en groupes de 45 images' {
  param($d)
  foreach ($p in @(1, 1), @(45, 1), @(46, 2), @(86, 2), @(87, 3), @(250, 6), @(251, 7), @(532, 13)) { Egal $p[1] (Get-Groupes $p[0]) "groupes pour $($p[0])" }
}
Test 'Cinématiques : arguments avec espaces, guillemets et barres' {
  param($d)
  Egal 'simple' (Format-Argument 'simple'); Egal '""' (Format-Argument ''); Egal '"a b\\"' (Format-Argument 'a b\'); Egal '"a \"b\" \\\"c"' (Format-Argument 'a "b" \"c')
  $f = [IO.Path]::Combine($d, 'a.ps1'); [IO.File]::WriteAllText($f, '[IO.File]::WriteAllLines($args[0], [string[]]$args)')
  $s = [IO.Path]::Combine($d, 'sortie é.txt'); $j = [IO.Path]::Combine($d, 'j.log')
  $r = Invoke-Outil @((Get-Process -Id $PID).Path, '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', $f, $s, "l'été \ de", 'fin\', 'a "b"') $d $j
  Egal 0 $r.Code; Egal @($s, "l'été \ de", 'fin\', 'a "b"') @([IO.File]::ReadAllLines($s))
}
Test 'Cinématiques : carte lue avec nvidia-smi' {
  param($d)
  $f = [IO.Path]::Combine($d, 'smi.ps1'); [IO.File]::WriteAllText($f, '"0, 8188, 551.23, NVIDIA GeForce RTX 4060"; "1, 16376, 595.97.01, NVIDIA GeForce RTX 4090 Laptop GPU"')
  function Get-CommandeNvidia { return , @((Get-Process -Id $PID).Path, '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', $f) }
  $l = Get-CartesNvidia 30000
  Egal 2 $l.Count; Egal 16376 $l[1].memoire; Egal 1 $l[1].numero; Egal 595.97 $l[1].pilote; Egal 'NVIDIA GeForce RTX 4090 Laptop GPU' $l[1].nom
  function Get-CartesRegistre { return , @(@{ nom = 'registre' }) }
  Egal 'registre' (Get-CartesNvidia 1)[0].nom 'carte trop lente à répondre'
  function Get-CommandeNvidia { return , @() }
  Egal 0 (Get-CartesNvidia 30000).Count
}
Test 'Cinématiques : ce qui empêche, dit clairement' {
  param($d)
  . $FausseInstallation
  $e = Get-EtatCinematiques $ch; Egal $true $e.possible.ok; Egal '' $e.possible.raison; Egal $true $e.outils; Egal 0 $e.aTelecharger; Egal @() $e.videos
  function Raison { return (Get-EtatCinematiques $ch).possible.raison }
  function Get-PlaceLibre($Chemin) { return [long]10e9 }; Vrai ((Raison) -match '^Il faut 11 Go libres') (Raison)
  function Get-PlaceLibre($Chemin) { return [long]10.0244e9 }; Egal '' (Raison)
  [IO.File]::Delete($c.Marque); Vrai ((Raison) -match 'Go libres') 'la place des outils compte'; Egal 20 (Get-EtatCinematiques $ch).aTelecharger
  function Get-PlaceLibre($Chemin) { return [long]900e9 }
  [IO.File]::Delete([IO.Path]::Combine($ch.Fichiers, 'STR', 'DEUXH.IKI')); Vrai ((Raison) -match '4 disques') (Raison)
  function Test-VisualC { return $false }; Vrai ((Raison) -match 'Visual C') (Raison)
  function Get-CartesNvidia($Delai) { return , @(@{ numero = 0; nom = 'RTX'; memoire = 16376; pilote = 566.36 }) }; Vrai ((Raison) -match 'pilote') (Raison)
  function Get-CartesNvidia($Delai) { return , @(@{ numero = 0; nom = 'RTX 4070'; memoire = 12282; pilote = 595.97 }) }; Vrai ((Raison) -match 'RTX 4070 a 12 Go.*pas été essayées') (Raison)
  function Get-CartesNvidia($Delai) { return , @() }; Vrai ((Raison) -match 'carte graphique NVIDIA') (Raison)
  Refuse 'cinematiques-impossible' { Invoke-Cinematiques $ch $null }
  Refuse 'cinematiques-impossible' { Initialize-Cinematiques $ch }
}
Test 'Cinématiques : sans le ffmpeg du paquet, les outils sont à réinstaller' {
  param($d)
  . $FausseInstallation
  Egal $true (Test-OutilsPrets $c); [IO.File]::WriteAllText($ffmpeg, ''); Egal $false (Test-OutilsPrets $c) 'vide'; [IO.File]::Delete($ffmpeg); Egal $false (Test-OutilsPrets $c)
  $e = Get-EtatCinematiques $ch; Egal $false $e.outils; Egal 20 $e.aTelecharger
  Remove-Item -LiteralPath $c.paquets -Recurse; Egal $false (Test-OutilsPrets $c)
  # Un clic sur « Améliorer » passe par la préparation : elle réinstalle au lieu de dire que tout est prêt.
  $o = Read-OutilsCinematiques $c; $o.python | Add-Member -NotePropertyName dossier -NotePropertyValue '2026'; Write-Json ([IO.Path]::Combine($c.Scripts, 'outils.json')) $o
  $script:Recus = 0; function Receive-Outil { $script:Recus++; throw 'réinstallation' }; try { [void](Initialize-Cinematiques $ch) } catch { }; Egal 1 $script:Recus
}
Test 'Cinématiques : un ffmpeg derrière un lien est refusé' {
  param($d)
  . $FausseInstallation
  Egal $true (Test-OutilsPrets $c)
  $b = [IO.Path]::Combine($c.paquets, 'imageio_ffmpeg', 'binaries'); $loin = [IO.Path]::Combine($d, 'loin'); [IO.Directory]::Move($b, $loin)
  [void](New-Item -ItemType $(if ([IO.Path]::DirectorySeparatorChar -eq '/') { 'SymbolicLink' } else { 'Junction' }) -Path $b -Value $loin)
  try { Refuse 'lien-refuse' { Test-OutilsPrets $c } } finally { [IO.Directory]::Delete($b) }
}
Test 'Cinématiques : tout va jusqu''au bout, dans l''ordre' {
  param($d)
  . $FausseInstallation
  # Une mesure d'avant : 1000 secondes par groupe. Les plans font un groupe chacun.
  Write-Json $c.Mesure @{ secondes = 1000000; groupes = 1000 }
  $r = Invoke-Cinematiques $ch (ConvertFrom-Json '{"videos":["DEUXH","UNH"]}')
  Egal @('UNH', 'DEUXH') $r.faites; Egal @() $r.echecs
  Egal @('export UNH', 'plans UNH', 'plan UNH 0', 'plan UNH 1', 'assembler UNH', 'export DEUXH', 'plans DEUXH', 'plan DEUXH 0', 'plan DEUXH 1', 'assembler DEUXH') (Appels)
  Egal 72 (Get-ImagesVideo ([IO.Path]::Combine($c.Videos, 'UNH.mp4')))
  Egal 2 @(Get-ChildItem -LiteralPath $c.Videos -Filter '*.mp4').Count; Egal 0 @(Get-ChildItem -LiteralPath $c.travail).Count
  $l = Lire-Suivi $s; $e = @($l | Where-Object type -eq 'etape'); Egal @('Cinématique 1, CD 1', 'Cinématique 2, CD 1') @($e.titre); Egal 2 $e[1].n
  $p = @($l | Where-Object type -eq 'progres'); Egal 0 $p[0].fait; Egal 122 $p[0].total; Egal 4000 $p[0].reste
  # DEUXH a 60 images et non les 50 prévues
  Egal 132 $p[-1].fait; Egal 132 $p[-1].total; Egal 'elements' $p[-1].unite; Egal 0 $p[-1].reste
  foreach ($cas in @(40, 3), @(72, 2), @(112, 1)) { $x = @($p | Where-Object { $_.fait -eq $cas[0] })[0]; Vrai ([Math]::Abs($x.reste - 1000 * $cas[1]) -lt 30) "reste $($x.reste) à $($cas[0]) images" }
  Egal @('DEUXH', 'UNH') @((Get-EtatCinematiques $ch).videos | Sort-Object)
  # Rien n'est refait
  $avant = (Appels).Count; Egal @('UNH') (Invoke-Cinematiques $ch (ConvertFrom-Json '{"videos":["UNH"]}')).faites; Egal $avant (Appels).Count
  Refuse 'cinematique-inconnue' { Invoke-Cinematiques $ch (ConvertFrom-Json '{"videos":["../UNH"]}') }
}
Test 'Cinématiques : une liste vide ne lance rien' {
  param($d)
  . $FausseInstallation
  $r = Invoke-Cinematiques $ch (ConvertFrom-Json '{"videos":[]}'); Egal @() $r.faites; Egal 0 (Appels).Count
}
Test 'Cinématiques : une vidéo vide, coupée ou trop courte n''est pas « faite », une bonne sans marque l''est' {
  param($d)
  . $FausseInstallation
  New-Dossier $c.Videos; $f = [IO.Path]::Combine($c.Videos, 'UNH.mp4'); $bonne = New-Mp4 60
  $coupee = [byte[]]$bonne[0..($bonne.Length - 50)]; $zeros = New-Object byte[] $bonne.Length; $finVide = [byte[]]$bonne.Clone(); [Array]::Clear($finVide, $finVide.Length - 150, 150)
  foreach ($cas in @('vide', (New-Object byte[] 0)), @('coupée', $coupee), @('zéros', $zeros), @('fin jamais écrite', $finVide), @('texte', [Text.Encoding]::ASCII.GetBytes('pas une vidéo du tout')), @('59 images', (New-Mp4 59))) {
    [IO.File]::WriteAllBytes($f, $cas[1]); Egal @() (Get-EtatCinematiques $ch).videos $cas[0]
  }
  # Posée par une version d'avant : reconnue telle quelle, sans rien refaire ni rien écrire.
  [IO.File]::WriteAllBytes($f, $bonne); $t = [Diagnostics.Stopwatch]::StartNew(); Egal @('UNH') (Get-EtatCinematiques $ch).videos; Vrai ($t.ElapsedMilliseconds -lt 500) "$($t.ElapsedMilliseconds) ms"
  Egal @('UNH') (Invoke-Cinematiques $ch (ConvertFrom-Json '{"videos":["UNH"]}')).faites; Egal 0 (Appels).Count; Egal @('UNH.mp4') @(Get-ChildItem -LiteralPath $c.Videos | ForEach-Object Name)
  # Ces disques donnent 60 images là où la liste en prévoit 55 : le compte du disque fait foi, l'agrandissement n'est pas refait. (60 pour 50 serait une vidéo sans doubles.)
  $liste = [IO.Path]::Combine($c.Scripts, 'liste.json'); [IO.File]::WriteAllText($liste, [IO.File]::ReadAllText($liste).Replace('50', '55'))
  [IO.File]::WriteAllBytes([IO.Path]::Combine($c.Videos, 'DEUXH.mp4'), $bonne); Egal @('UNH') (Get-EtatCinematiques $ch).videos
  Egal @('DEUXH') (Invoke-Cinematiques $ch (ConvertFrom-Json '{"videos":["DEUXH"]}')).faites; Egal @('export DEUXH') (Appels); Egal @('UNH', 'DEUXH') (Get-EtatCinematiques $ch).videos
}
Test 'Cinématiques : une vidéo rendue sans doubles, 6 images pour 5, est faite et n''est pas remplacée' {
  param($d)
  . $FausseInstallation
  New-Dossier $c.Videos; $f = [IO.Path]::Combine($c.Videos, 'UNH.mp4'); $nette = New-Mp4 72
  [IO.File]::WriteAllBytes($f, $nette); Egal @('UNH') (Get-EtatCinematiques $ch).videos
  Egal @('UNH') (Invoke-Cinematiques $ch (ConvertFrom-Json '{"videos":["UNH"]}')).faites; Egal 0 (Appels).Count; Egal 72 (Get-ImagesVideo $f)
  # 1988 images sur le disque en donnent 2385 : la dernière, incomplète, n'est pas faite.
  Vrai (Test-VideoEntiere (& { $g = [IO.Path]::Combine($d, 'v.mp4'); [IO.File]::WriteAllBytes($g, (New-Mp4 2385)); $g }) 1988) '2385 pour 1988'
  foreach ($n in 71, 73) { [IO.File]::WriteAllBytes($f, (New-Mp4 $n)); Egal @() (Get-EtatCinematiques $ch).videos "$n images" }
  # Ces disques donnent 60 images là où la liste en prévoit 50 : le compte du disque fait foi ici aussi.
  $g = [IO.Path]::Combine($c.Videos, 'DEUXH.mp4'); [IO.File]::WriteAllBytes($g, $nette)
  Egal @('DEUXH') (Invoke-Cinematiques $ch (ConvertFrom-Json '{"videos":["DEUXH"]}')).faites; Egal 72 (Get-ImagesVideo $g); Egal 0 @(Get-ChildItem -LiteralPath $c.Videos -Filter 'DEUXH.avant-*').Count
}
Test 'Cinématiques : une mauvaise vidéo est refaite, et celle qui était là n''est pas perdue' {
  param($d)
  . $FausseInstallation
  New-Dossier $c.Videos; $f = [IO.Path]::Combine($c.Videos, 'UNH.mp4')
  [IO.File]::WriteAllText($f, ''); Egal @('UNH') (Invoke-Cinematiques $ch (ConvertFrom-Json '{"videos":["UNH"]}')).faites; Egal 72 (Get-ImagesVideo $f); Egal 1 @(Get-ChildItem -LiteralPath $c.Videos -Filter '*.mp4').Count
  [IO.File]::WriteAllText($f, 'sa propre vidéo'); Egal @('UNH') (Invoke-Cinematiques $ch (ConvertFrom-Json '{"videos":["UNH"]}')).faites; Egal 72 (Get-ImagesVideo $f)
  $autres = @(Get-ChildItem -LiteralPath $c.Videos -Filter 'UNH.avant-*.mp4'); Egal 1 $autres.Count; Egal 'sa propre vidéo' ([IO.File]::ReadAllText($autres[0].FullName))
}
Test 'Cinématiques : un plan ou une découpe abîmés sont refaits, pas réutilisés sans fin' {
  param($d)
  . $FausseInstallation
  Mode 'UNH' 'echec-assembler'; [void](Invoke-Cinematiques $ch (ConvertFrom-Json '{"videos":["UNH"]}')); Mode 'UNH' ''
  $t = [IO.Path]::Combine($c.travail, 'UNH'); [IO.File]::WriteAllText([IO.Path]::Combine($t, '000.mkv'), ''); [IO.File]::Delete([IO.Path]::Combine($d, 'appels.txt'))
  Egal @('UNH') (Invoke-Cinematiques $ch (ConvertFrom-Json '{"videos":["UNH"]}')).faites; Egal @('verifier UNH', 'plan UNH 0', 'assembler UNH') (Appels)
  foreach ($cas in @('video.json', ''), @('video.json', '{"images":60'), @('video.json', '{"disque":12,"images":14,"plans":[]}'), @('video.json', '{"images":60,"plans":[{"debut":0,"fin":60}]}'), @('images.rgba.json', '')) {
    [IO.File]::Delete([IO.Path]::Combine($c.Videos, 'UNH.mp4')); Mode 'UNH' 'echec-assembler'; [void](Invoke-Cinematiques $ch (ConvertFrom-Json '{"videos":["UNH"]}')); Mode 'UNH' ''
    [IO.File]::WriteAllText([IO.Path]::Combine($t, $cas[0]), $cas[1]); Egal @('UNH') (Invoke-Cinematiques $ch (ConvertFrom-Json '{"videos":["UNH"]}')).faites "$cas"
  }
}
Test 'Cinématiques : un plan raté est essayé trois fois, et la suite continue' {
  param($d)
  . $FausseInstallation
  Mode 'UNH' 'echec-plan'
  $r = Invoke-Cinematiques $ch $null
  Egal @('DEUXH') $r.faites; Egal 1 $r.echecs.Count; Egal 'UNH' $r.echecs[0].nom; Vrai ($r.echecs[0].texte -match 'plan 1') $r.echecs[0].texte
  Egal 3 @((Appels) | Where-Object { $_ -eq 'plan UNH 0' }).Count; Vrai (!(Finie 'UNH')) 'pas de vidéo ratée dans le jeu'
  $l = Lire-Suivi $s; Egal 1 @($l | Where-Object type -eq 'attention').Count
  $p = @($l | Where-Object type -eq 'progres'); Egal $null $p[0].reste 'rien n''est mesuré au départ'; Egal $p[-1].total $p[-1].fait
  Vrai ([IO.File]::ReadAllText([IO.Path]::Combine($ch.Journaux, 'cinematiques-UNH.log')) -match 'panne simulee') 'journal'
}
Test 'Cinématiques : une vidéo de mauvaise longueur n''entre pas dans le jeu' {
  param($d)
  . $FausseInstallation
  Mode 'UNH' 'longueur'
  $r = Invoke-Cinematiques $ch (ConvertFrom-Json '{"videos":["UNH"]}')
  Egal @() $r.faites; Vrai ($r.echecs[0].texte -match '59 images au lieu de 72') $r.echecs[0].texte; Vrai (!(Finie 'UNH')) 'absente'
}
Test 'Cinématiques : exportation, découpe et assemblage ratés' {
  param($d)
  . $FausseInstallation
  foreach ($m in 'export', 'plans', 'assembler') {
    Mode 'UNH' "echec-$m"
    $r = Invoke-Cinematiques $ch (ConvertFrom-Json '{"videos":["UNH"]}'); Egal 1 $r.echecs.Count $m; Vrai (!(Finie 'UNH')) $m
  }
}
Test 'Cinématiques : annuler tue tout, puis la reprise garde les plans finis' {
  param($d)
  . $FausseInstallation
  Mode 'UNH' 'attend-1'
  $pids = [IO.Path]::Combine($d, 'pids.txt')
  # L'annulation arrive quand le plan 2 est en cours
  function Test-SurBatterie { if ([IO.File]::Exists($pids) -and ([IO.File]::ReadAllText($pids) -match '^\d+ \d+$')) { [IO.File]::WriteAllText($s + '.annuler', '') }; return $false }
  $annule = $false; try { [void](Invoke-Cinematiques $ch $null) } catch [OperationCanceledException] { $annule = $true }
  Vrai $annule 'annulation'
  Start-Sleep -Milliseconds 300
  foreach ($n in ([IO.File]::ReadAllText($pids) -split ' ')) { Egal 0 @(Get-Process -Id $n -ErrorAction SilentlyContinue | Where-Object { !$_.HasExited }).Count "processus $n encore là" }
  Vrai (![IO.File]::Exists([IO.Path]::Combine($c.travail, 'UNH', '001.source.mkv'))) 'reste du plan coupé'
  [IO.File]::Delete($s + '.annuler'); [IO.File]::Delete([IO.Path]::Combine($d, 'appels.txt')); Mode 'UNH' ''
  function Test-SurBatterie { return $false }
  [void](Invoke-Cinematiques $ch (ConvertFrom-Json '{"videos":["UNH"]}'))
  Egal @('verifier UNH', 'plan UNH 1', 'assembler UNH') (Appels); Vrai (Finie 'UNH') 'finie'
}
Test 'Cinématiques : pause sur batterie, le plan recommence ensuite' {
  param($d)
  . $FausseInstallation
  Mode 'UNH' 'attend-0'
  $pids = [IO.Path]::Combine($d, 'pids.txt'); $tours = @{ N = 0; Encore = $false }
  # Quatre pauses, plus que les trois essais permis : une pause n'est pas un échec.
  function Test-SurBatterie {
    if ($tours.Encore) { $tours.Encore = $false; return $true }
    if (![IO.File]::Exists($pids)) { return $false }
    [IO.File]::Delete($pids); $tours.Encore = $true; $tours.N++; if ($tours.N -eq 4) { Mode 'UNH' '' }; return $true
  }
  $r = Invoke-Cinematiques $ch (ConvertFrom-Json '{"videos":["UNH"]}'); Egal @('UNH') $r.faites
  Egal 5 @((Appels) | Where-Object { $_ -eq 'plan UNH 0' }).Count
  $i = @(Lire-Suivi $s | Where-Object type -eq 'info' | ForEach-Object texte); Egal 8 $i.Count; Vrai ($i[0] -match 'batterie') $i[0]; Vrai ($i[1] -match 'reprend') $i[1]
}
Test 'Cinématiques : un calcul muet est arrêté et recommencé' {
  param($d)
  . $FausseInstallation
  $script:SilenceMaximum = 2; Mode 'UNH' 'attend-0'
  $r = Invoke-Cinematiques $ch (ConvertFrom-Json '{"videos":["UNH"]}'); $script:SilenceMaximum = 900
  Egal 1 $r.echecs.Count; Vrai ($r.echecs[0].texte -match 'plan 1') $r.echecs[0].texte
}
Test 'Cinématiques : seul le Java de cette installation compte comme le jeu' {
  param($d)
  $ch = Get-Chemins $d
  $windows = [Environment]::OSVersion.Platform -eq 'Win32NT'
  $modele = if ($windows) { [IO.Path]::Combine([Environment]::SystemDirectory, 'cmd.exe') } else { '/bin/bash' }
  $arguments = if ($windows) { @('/c', 'ping -n 30 127.0.0.1') } else { @('-c', 'sleep 30; true') }
  foreach ($cas in @('java', $true), @('java2', $false)) {
    $f = [IO.Path]::Combine($d, $cas[0], '25', 'bin', $(if ($windows) { 'java.exe' } else { 'java' })); New-Dossier ([IO.Path]::GetDirectoryName($f)); [IO.File]::Copy($modele, $f)
    if (!$windows) { & chmod +x $f }
    $o = Start-Outil (@($f) + $arguments) $d
    try { Start-Sleep -Milliseconds 300; Egal $cas[1] (Test-JeuOuvert $ch) $cas[0] } finally { Stop-Arbre $o.P }
  }
  Egal $false (Test-JeuOuvert $ch) 'jeu fermé'
}
Test 'Cinématiques : installation dans le dossier isolé, hors ligne une fois tout reçu' {
  param($d)
  . $FausseInstallation
  [IO.File]::Delete($c.Marque); [IO.File]::Delete([IO.Path]::Combine($c.modeles, 'm.bin'))
  function New-Zip($Noms) { $f = [IO.Path]::Combine($d, [Guid]::NewGuid().ToString('N')); $z = [IO.Compression.ZipFile]::Open($f, 'Create'); foreach ($n in $Noms) { $w = New-Object IO.StreamWriter($z.CreateEntry($n).Open()); $w.Write($n); $w.Dispose() }; $z.Dispose(); return , [IO.File]::ReadAllBytes($f) }
  $contenus = @{ uv = New-Zip @('uv.exe', 'uvx.exe'); seedvr2 = New-Zip @('S-1/inference_cli.py', 'S-1/src/a.py', 'S-1/docs/x.png', 'S-1/example_workflows/y.mp4'); python = (New-Contenu 3000); roue = (New-Contenu 2000); modele = (New-Contenu 4000) }
  $serveurs = @{}; $f = @{}
  foreach ($n in $contenus.Keys) { $serveurs[$n] = Start-Serveur $contenus[$n]; $f[$n] = @{ nom = "$n.bin"; url = $serveurs[$n].Url; octets = $contenus[$n].Length; sha256 = (Get-Sha $contenus[$n]) } }
  $f.python.version = '3.12.13'; $f.python.dossier = '2026'; $f.seedvr2.racine = 'S-1'
  Write-Json ([IO.Path]::Combine($c.Scripts, 'outils.json')) @{ uv = $f.uv; python = $f.python; seedvr2 = $f.seedvr2; paquets = @($f.roue); modeles = @($f.modele); installe = @{ paquets = 100; cheminLePlusLong = 20 } }
  # Le faux uv note ses arguments et son environnement
  $fauxUv = [IO.Path]::Combine($d, 'uv.ps1')
  [IO.File]::WriteAllText($fauxUv, '[IO.File]::AppendAllText("$PSScriptRoot/uv.txt", "$args | $env:UV_OFFLINE $env:UV_NO_CONFIG $env:UV_PYTHON_INSTALL_REGISTRY $env:UV_PYTHON_INSTALL_BIN | $env:UV_CACHE_DIR | $env:UV_PYTHON_INSTALL_MIRROR | $env:UV_INDEX_URL`n"); if (Test-Path "$PSScriptRoot/uv.echec") { exit 2 }; if ($args[0] -eq "pip") { $b = [IO.Path]::Combine((Get-Location).ProviderPath, "paquets/imageio_ffmpeg/binaries"); [void][IO.Directory]::CreateDirectory($b); [IO.File]::WriteAllText("$b/ffmpeg-win-x86_64-v7.1.exe", "x") }')
  function Get-CommandeUv($C) { return , @((Get-Process -Id $PID).Path, '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', $fauxUv) }
  $env:UV_INDEX_URL = 'https://ailleurs.example'
  try {
    [IO.File]::WriteAllText([IO.Path]::Combine($d, 'uv.echec'), ''); Refuse 'cinematiques-installation' { Initialize-Cinematiques $ch }; Egal $false (Test-OutilsPrets $c)
    [IO.File]::Delete([IO.Path]::Combine($d, 'uv.echec')); [IO.File]::Delete([IO.Path]::Combine($d, 'uv.txt'))
    Mode 'cinematiques-outils' ''; Egal $true (Initialize-Cinematiques $ch).ok
    Egal 1 $serveurs.roue.Etat.Demandes 'ce qui est déjà reçu n''est pas repris'
    # Prêt : plus rien ne part, ni vers uv ni vers le réseau
    Egal $true (Initialize-Cinematiques $ch).ok; Egal 1 $serveurs.modele.Etat.Demandes
  } finally { $env:UV_INDEX_URL = $null; foreach ($x in $serveurs.Values) { & $x.Arret } }
  $u = @([IO.File]::ReadAllLines([IO.Path]::Combine($d, 'uv.txt'))); Egal 2 $u.Count
  Vrai ($u[0].StartsWith('python install cpython-3.12.13-windows-x86_64-none --install-dir python | 1 1 0 0 | ' + $c.cache + ' | file:///')) $u[0]
  Vrai ($u[1] -match '--target paquets --require-hashes --no-build --no-index --find-links roues \|') $u[1]; Vrai ($u[1].EndsWith('| ')) 'réglage de l''utilisateur écarté'
  Egal @('controle --outils') @((Appels) | Select-Object -Unique)
  Egal @('inference_cli.py', 'src') @(Get-ChildItem -LiteralPath $c.seedvr2 | ForEach-Object Name | Sort-Object); Egal @('uv.exe') @(Get-ChildItem -LiteralPath $c.uv | ForEach-Object Name)
  foreach ($n in 'roues', 'miroir', 'cache') { Vrai (![IO.Directory]::Exists($c[$n])) "$n effacé" }
  Vrai (![IO.Directory]::Exists($ch.Telechargements)) 'rien hors du dossier isolé'
  Egal @(1, 2, 3, 4) @(Lire-Suivi $s | Where-Object type -eq 'etape' | Select-Object -Last 4 | ForEach-Object { [int]$_.n })
}
Test 'Cinématiques : carte refusée par l''outil avant le téléchargement du modèle, et chemin trop long' {
  param($d)
  . $FausseInstallation
  $o = Read-OutilsCinematiques $c; $o.paquets = @(); Write-Json ([IO.Path]::Combine($c.Scripts, 'outils.json')) $o
  function Receive-Outil($Chemins, $Dossier, $Fichier, $Id) { if ($Id -eq 'cinematiques-modele') { throw 'modèle demandé trop tôt' }; return 'x' }
  function Expand-Archive2 { }
  function Get-CommandeUv($C) { return , ($coquille + @('rien')) }
  $o | Add-Member -NotePropertyName x -NotePropertyValue 1
  $o.python | Add-Member -NotePropertyName dossier -NotePropertyValue '2026'; $o.seedvr2 | Add-Member -NotePropertyName racine -NotePropertyValue 'S-1'; Write-Json ([IO.Path]::Combine($c.Scripts, 'outils.json')) $o
  Mode '--outils' 'echec-controle'
  Refuse 'cinematiques-carte' { Initialize-Cinematiques $ch }
  $o.installe.cheminLePlusLong = 240; Write-Json ([IO.Path]::Combine($c.Scripts, 'outils.json')) $o
  Refuse 'chemin-long' { Initialize-Cinematiques $ch }
}

# ---- Le pack des cinématiques déjà faites ----

# Verrouille comme pack_videos.py, écrit à part du noyau pour contrôler sa recette.
function New-Lodv([string]$Nom, [byte[]]$Iki, [byte[]]$Clair) {
  $utf8 = [Text.Encoding]::UTF8
  $cle = (New-Object Security.Cryptography.HMACSHA256(, $utf8.GetBytes("LOD-FR videos 1|$Nom"))).ComputeHash($Iki)
  $depart = [byte[]](New-Object Security.Cryptography.HMACSHA256(, $cle)).ComputeHash($utf8.GetBytes('iv|' + (Get-ShaOctets $Clair)))[0..15]
  $aes = [Security.Cryptography.Aes]::Create(); $aes.Key = $cle; $aes.IV = $depart
  return , [byte[]]($depart + $aes.CreateEncryptor().TransformFinalBlock($Clair, 0, $Clair.Length))
}
# Une installation sans carte graphique ni outils, et le pack de ses deux vidéos sur un serveur local. Le corps reçoit ce qu'il faut pour vérifier.
function Avec-PackVideos([string]$d, [scriptblock]$Corps) {
  . $FausseInstallation
  [IO.File]::Delete($c.Marque)
  function Get-CartesNvidia($Delai) { return , @() }
  function Test-JeuOuvert { return $false }
  $clairs = @{ UNH = (New-Mp4 72 400000); DEUXH = (New-Mp4 50 1000) }; $servis = @{}
  $serveur = Start-ServeurPlages $servis
  $catalogue = @{ schema = 1; version = '1'; publie = $true; page = $serveur.Base; fichiers = @(foreach ($n in 'UNH', 'DEUXH') {
    $lodv = New-Lodv $n ([Text.Encoding]::UTF8.GetBytes($n)) $clairs[$n]; $servis["/$n.lodv"] = $lodv
    @{ nom = $n; url = "$($serveur.Base)/$n.lodv"; octets = $lodv.Length; sha256 = (Get-ShaOctets $lodv); octetsVideo = $clairs[$n].Length; sha256Video = (Get-ShaOctets $clairs[$n]); images = $(if ($n -eq 'UNH') { 72 } else { 50 }) }
  }) }
  $pack = [IO.Path]::Combine($c.Scripts, 'pack.json'); Write-Json $pack $catalogue
  function Video($Nom) { return [IO.Path]::Combine($c.Videos, "$Nom.mp4") }
  function Restes { return @(Get-ChildItem -LiteralPath $ch.Telechargements -ErrorAction SilentlyContinue | ForEach-Object Name) }
  function Pris([string[]]$Noms) { return Receive-Cinematiques $ch @{ videos = $Noms } }
  try { . $Corps } finally { Stop-ServeurPlages $serveur }
}

Test 'Pack de cinématiques : la recette du verrou, avec un exemple fait par openssl' {
  param($d)
  # Le même exemple est dans tools/french/test_pack_videos.py.
  $f = [IO.Path]::Combine($d, 'UNH.lodv'); $iki = [IO.Path]::Combine($d, 'UNH.IKI'); $s = [IO.Path]::Combine($d, 's.mp4')
  [IO.File]::WriteAllBytes($f, [Convert]::FromBase64String('Xm8mtN1+qe5oDhd1sr/677PrI7W3t/MwU7SaU5HU0Nk=')); [IO.File]::WriteAllText($iki, 'UNH')
  Egal (Get-ShaOctets ([Text.Encoding]::ASCII.GetBytes('bonjour'))) (Expand-Video $f (Get-CleVideo 'UNH' $iki) $s); Egal 'bonjour' ([IO.File]::ReadAllText($s))
  # Une mauvaise clé, un fichier coupé ou vide : rien, sans erreur technique.
  Egal $null (Expand-Video $f (Get-CleVideo 'DEUXH' $iki) $s)
  foreach ($n in 0, 9, 16, 30) { [IO.File]::WriteAllBytes($f, (New-Object byte[] $n)); Egal $null (Expand-Video $f (Get-CleVideo 'UNH' $iki) $s) "$n octets" }
}
Test 'Pack de cinématiques : tout arrive dans le jeu, sans carte graphique, et ne laisse rien derrière' {
  param($d)
  Avec-PackVideos $d {
    $e = Get-EtatCinematiques $ch; Egal $false $e.possible.ok; Egal $true $e.pretes.disponible
    $tailles = @($catalogue.fichiers | ForEach-Object { $_.octets }); Egal ($tailles[0] + $tailles[1]) $e.pretes.octets; Egal @('UNH', 'DEUXH') @($e.pretes.videos | ForEach-Object { $_.nom }); Egal $tailles @($e.pretes.videos | ForEach-Object { $_.octets })
    $r = Receive-Cinematiques $ch $null
    Egal @('UNH', 'DEUXH') $r.faites; Egal @() $r.echecs
    foreach ($n in 'UNH', 'DEUXH') { Egal (Get-ShaOctets $clairs[$n]) (Get-Empreinte (Video $n)) $n }
    # Le nombre d'images du disque, comme pour une vidéo faite sur ce PC.
    $i = Read-Json ([IO.Path]::Combine($c.Videos, 'images.json')); Egal 60 $i.UNH; Egal 50 $i.DEUXH
    Egal @() @(Restes); Egal 3 @(Get-ChildItem -LiteralPath $c.Videos).Count
    $e = Get-EtatCinematiques $ch; Egal @('UNH', 'DEUXH') $e.videos; Egal $true $e.pretes.disponible; Egal 0 $e.pretes.octets; Egal @() $e.pretes.videos
    $l = Lire-Suivi $s; Egal @('Cinématique 1, CD 1', 'Cinématique 2, CD 1') @($l | Where-Object type -eq 'etape' | ForEach-Object titre); Egal @(2, 2) @($l | Where-Object type -eq 'etape' | ForEach-Object { [int]$_.sur })
    Egal 0 (Appels).Count; Egal 2 $serveur.Etat.Demandes.Count
    # Déjà faites : plus rien n'est demandé au serveur.
    Egal @('UNH') (Pris 'UNH').faites; Egal 2 $serveur.Etat.Demandes.Count
    Refuse 'cinematique-inconnue' { Pris '../UNH' }; Egal @() (Pris @()).faites
  }
}
Test 'Pack de cinématiques : absent, pas publié ou douteux, il n''est pas proposé' {
  param($d)
  Avec-PackVideos $d {
    $bon = [IO.File]::ReadAllText($pack)
    $changes = [ordered]@{
      'pas publié' = { $x.publie = $false }; 'publié en texte' = { $x.publie = 'oui' }; 'autre format' = { $x.schema = 2 }; 'vide' = { $x.fichiers = @() }
      'nom inconnu' = { $x.fichiers[0].nom = '../UNH' }; 'deux fois' = { $x.fichiers[0].nom = 'DEUXH' }; 'sans taille' = { $x.fichiers[0].octets = 0 }; 'sans taille finale' = { $x.fichiers[0].octetsVideo = 'x' }
      'empreinte' = { $x.fichiers[0].sha256 = 'A' * 64 }; 'empreinte finale' = { $x.fichiers[1].sha256Video = '' }
      'http' = { $x.fichiers[0].url = 'http://exemple.invalid/UNH.lodv' }; 'faux local' = { $x.fichiers[0].url = 'http://127.0.0.1.exemple.invalid/UNH.lodv' }; 'fichier' = { $x.fichiers[0].url = 'file:///UNH.lodv' }; 'sans adresse' = { $x.fichiers[0].url = '' }
    }
    foreach ($nom in $changes.Keys) {
      $x = ConvertFrom-Json $bon; . $changes[$nom]; Write-Json $pack $x
      $p = (Get-EtatCinematiques $ch).pretes; Egal $false $p.disponible $nom; Egal 0 $p.octets; Egal @() $p.videos
      Refuse 'cinematiques-absentes' { Pris 'UNH' }
    }
    $x = ConvertFrom-Json $bon; $x.fichiers[0].url = 'https://exemple.invalid/UNH.lodv'; Write-Json $pack $x; Egal $true (Get-EtatCinematiques $ch).pretes.disponible 'https'
    foreach ($texte in '{', $null) { if ($texte) { [IO.File]::WriteAllText($pack, $texte) } else { [IO.File]::Delete($pack) }; Egal $false (Get-EtatCinematiques $ch).pretes.disponible; Refuse 'cinematiques-absentes' { Pris 'UNH' } }
    Egal 0 $serveur.Etat.Demandes.Count
  }
}
Test 'Pack de cinématiques : coupé puis annulé, il reprend où il en était' {
  param($d)
  Avec-PackVideos $d {
    # Il reste alors plus qu'une lecture (256 Ko) : l'annulation arrive toujours avant la fin.
    $serveur.Etat.Coupes[1] = 100000; $serveur.Etat.Annuler = $s + '.annuler'; $serveur.Etat.AnnulerA = 2
    $annule = $false; try { [void](Receive-Cinematiques $ch $null) } catch [OperationCanceledException] { $annule = $true }; Vrai $annule 'annulation'
    Egal $false ([IO.Directory]::Exists($c.Videos)); $f = $catalogue.fichiers[0]; $partiel = [IO.Path]::Combine($ch.Telechargements, $f.sha256 + '.partiel'); $garde = (New-Object IO.FileInfo($partiel)).Length
    [IO.File]::Delete($s + '.annuler')
    Vrai ($garde -ge 100000 -and $garde -lt $f.octets) "gardé : $garde"; Egal ($f.octets - $garde) (Get-EtatCinematiques $ch).pretes.videos[0].octets
    $serveur.Etat.Demandes.Clear(); $serveur.Etat.Coupes.Clear(); $serveur.Etat.Annuler = $null
    Egal @('UNH', 'DEUXH') (Receive-Cinematiques $ch $null).faites; Egal "/UNH.lodv $garde--1" $serveur.Etat.Demandes[0]; Egal (Get-ShaOctets $clairs.UNH) (Get-Empreinte (Video 'UNH'))
  }
}
Test 'Pack de cinématiques : une annulation pendant le déverrouillage garde le fichier reçu' {
  param($d)
  Avec-PackVideos $d {
    # Demandée une fois la clé connue : la vidéo est en train d'être écrite.
    $vraie = ${function:Get-CleVideo}; function Get-CleVideo($Nom, $Iki) { $x = & $vraie $Nom $Iki; [IO.File]::WriteAllText($s + '.annuler', ''); return , $x }
    $annule = $false; try { [void](Pris 'UNH') } catch [OperationCanceledException] { $annule = $true }; Vrai $annule 'annulation'
    [IO.File]::Delete($s + '.annuler'); Egal @('UNH.lodv') @(Restes); Egal $false ([IO.File]::Exists((Video 'UNH'))); Egal 0 (Get-EtatCinematiques $ch).pretes.videos[0].octets
  }
}
Test 'Pack de cinématiques : la vidéo du joueur n''est jamais remplacée' {
  param($d)
  Avec-PackVideos $d {
    New-Dossier $c.Videos; $sienne = New-Mp4 60 300; [IO.File]::WriteAllBytes((Video 'UNH'), $sienne)
    # Commencée avec le pack, puis faite avec la carte graphique : le morceau reçu ne sert plus.
    New-Dossier $ch.Telechargements; [IO.File]::WriteAllText([IO.Path]::Combine($ch.Telechargements, $catalogue.fichiers[0].sha256 + '.partiel'), 'debut'); [IO.File]::WriteAllText([IO.Path]::Combine($ch.Telechargements, 'autre.zip'), 'x')
    Egal @('DEUXH') @((Get-EtatCinematiques $ch).pretes.videos | ForEach-Object { $_.nom })
    Egal @('UNH', 'DEUXH') (Receive-Cinematiques $ch $null).faites; Egal (Get-ShaOctets $sienne) (Get-Empreinte (Video 'UNH')); Egal 1 $serveur.Etat.Demandes.Count; Egal @('autre.zip') @(Restes)
    # Coupée, ou d'une longueur inconnue : mise de côté, pas effacée.
    [IO.File]::WriteAllText((Video 'UNH'), 'sa propre vidéo'); Egal @('UNH') (Pris 'UNH').faites; Egal (Get-ShaOctets $clairs.UNH) (Get-Empreinte (Video 'UNH'))
    $autres = @(Get-ChildItem -LiteralPath $c.Videos -Filter 'UNH.avant-*.mp4'); Egal 1 $autres.Count; Egal 'sa propre vidéo' ([IO.File]::ReadAllText($autres[0].FullName))
  }
}
Test 'Pack de cinématiques : sans le bon disque, un message clair, et les autres continuent' {
  param($d)
  Avec-PackVideos $d {
    $iki = [IO.Path]::Combine($ch.Fichiers, 'STR', 'UNH.IKI'); [IO.File]::WriteAllText($iki, 'UNI')
    $r = Receive-Cinematiques $ch $null; Egal @('DEUXH') $r.faites; Egal 1 $r.echecs.Count; Egal 'UNH' $r.echecs[0].nom; Vrai ($r.echecs[0].texte -match 'ne s''ouvre pas avec tes disques' -and $r.echecs[0].texte -match 'copie de nouveau le CD 1' -and $r.echecs[0].texte -match 'nouveau dossier') $r.echecs[0].texte
    Egal $false ([IO.File]::Exists((Video 'UNH'))); Egal @() @(Restes) 'un fichier inutile ne reste pas'
    Vrai (@(Lire-Suivi $s | Where-Object type -eq 'attention')[0].texte -match '^Cinématique 1, CD 1 : .* Le jeu garde l''originale\.$') 'attention'
    # Absent : inutile de télécharger.
    [IO.File]::Delete($iki); $n = $serveur.Etat.Demandes.Count; $r = Pris 'UNH'; Vrai ($r.echecs[0].texte -match 'manque' -and $r.echecs[0].texte -match 'Vérifier et réparer') $r.echecs[0].texte; Egal $n $serveur.Etat.Demandes.Count
  }
}
Test 'Pack de cinématiques : une vidéo qui n''est pas celle annoncée n''entre pas dans le jeu' {
  param($d)
  Avec-PackVideos $d {
    $catalogue.fichiers[0].sha256Video = '0' * 64; $courte = New-Mp4 49; $lodv = New-Lodv 'DEUXH' ([Text.Encoding]::UTF8.GetBytes('DEUXH')) $courte; $servis['/DEUXH.lodv'] = $lodv
    $f = $catalogue.fichiers[1]; $f.octets = $lodv.Length; $f.sha256 = Get-ShaOctets $lodv; $f.octetsVideo = $courte.Length; $f.sha256Video = Get-ShaOctets $courte; Write-Json $pack $catalogue
    $r = Receive-Cinematiques $ch $null; Egal @() $r.faites; Egal @('UNH', 'DEUXH') @($r.echecs | ForEach-Object { $_.nom }); Vrai ($r.echecs[1].texte -match 'toutes ses images') $r.echecs[1].texte
    Egal 0 @(Get-ChildItem -LiteralPath $c.Videos -ErrorAction SilentlyContinue).Count; Egal @() @(Restes)
    # Abîmée en route : même refus, et la suivante passe.
    $x = [byte[]]$servis['/UNH.lodv'].Clone(); $x[5000] = $x[5000] -bxor 1; $servis['/UNH.lodv'] = $x; $r = Pris 'UNH'; Vrai ($r.echecs[0].texte -match 'abîmé') $r.echecs[0].texte; Egal @() @(Restes)
  }
}
Test 'Pack de cinématiques : chaque vidéo posée est annoncée, et un nettoyage raté n''est pas un échec' {
  param($d)
  Avec-PackVideos $d {
    # Une coupure de courant pendant le déverrouillage a laissé ceci : enlevé avant de mesurer la place.
    New-Dossier $ch.Telechargements; $reste = [IO.Path]::Combine($ch.Telechargements, $catalogue.fichiers[0].sha256Video + '.mp4'); [IO.File]::WriteAllText($reste, 'coupée')
    $vus = New-Object System.Collections.ArrayList; function Assert-Espace([string]$Chemin, [long]$Octets) { [void]$vus.Add([IO.File]::Exists($reste)) }
    # Un antivirus tient les fichiers à effacer.
    $script:Retenu = $true; $vraie = ${function:Invoke-Patient}; function Invoke-Patient([scriptblock]$Geste) { if ($script:Retenu -and "$Geste" -match 'Delete') { throw (New-Object UnauthorizedAccessException('retenu')) }; & $vraie $Geste }
    [void](Pris 'DEUXH'); Egal @('DEUXH') @(Lire-Suivi $s | Where-Object type -eq 'video' | ForEach-Object nom); Egal @() @(Lire-Suivi $s | Where-Object type -eq 'attention'); Egal 2 @(Restes).Count
    $script:Retenu = $false; $vus.Clear()
    $r = Receive-Cinematiques $ch $null; Egal @('DEUXH', 'UNH') $r.faites; Egal $false $vus[0] 'reste enlevé avant la mesure'; Egal @() @(Restes)
  }
}
Test 'Pack de cinématiques : pas encore en ligne, ou une seule vidéo absente du serveur' {
  param($d)
  Avec-PackVideos $d {
    $servis.Remove('/UNH.lodv')
    $r = Receive-Cinematiques $ch $null; Egal @('DEUXH') $r.faites; Egal 'UNH' $r.echecs[0].nom; Egal @('/UNH.lodv 0--1', '/DEUXH.lodv 0--1') @($serveur.Etat.Demandes) 'une seule demande chacune'
    [IO.File]::Delete((Video 'DEUXH')); $servis.Clear()
    $texte = ''; try { [void](Receive-Cinematiques $ch $null) } catch { Egal 'cinematiques-absentes' $_.Exception.Data['code']; $texte = $_.Exception.Message }; Egal 'Les cinématiques prêtes ne sont pas encore disponibles.' $texte
  }
}
Test 'Pack de cinématiques : sans connexion, il s''arrête au lieu d''essayer les 18' {
  param($d)
  Avec-PackVideos $d {
    function Start-Sleep { }
    $trois = Read-Json ([IO.Path]::Combine($c.Scripts, 'liste.json')); $trois += @{ nom = 'TROISH'; titre = 'Cinématique 3, CD 1'; cd = 1; images = 50; rendues = 50; groupes = 2 }; Write-Json ([IO.Path]::Combine($c.Scripts, 'liste.json')) $trois
    $f = $catalogue.fichiers[1].Clone(); $f.nom = 'TROISH'; $catalogue.fichiers += $f; Write-Json $pack $catalogue; [IO.File]::WriteAllText([IO.Path]::Combine($ch.Fichiers, 'STR', 'TROISH.IKI'), 'x')
    # Une page web à la place de la première et de la troisième : la deuxième arrive, ce n'est donc pas la connexion.
    $f.url = "$($serveur.Base)/TROISH.lodv"; Write-Json $pack $catalogue; $serveur.Etat.Html = @('/UNH.lodv', '/TROISH.lodv')
    $r = Receive-Cinematiques $ch $null; Egal @('DEUXH') $r.faites; Egal @('UNH', 'TROISH') @($r.echecs | ForEach-Object { $_.nom }); Vrai ($r.echecs[0].texte -match 'page web') $r.echecs[0].texte
    [IO.File]::Delete((Video 'DEUXH')); [IO.File]::Delete($s)
    Stop-ServeurPlages $serveur; Refuse 'telechargement' { Receive-Cinematiques $ch $null }
    Egal @('Cinématique 1, CD 1', 'Cinématique 2, CD 1') @(Lire-Suivi $s | Where-Object type -eq 'etape' | ForEach-Object titre)
  }
}
Test 'Pack de cinématiques : la place est contrôlée avant, pour une vidéo à la fois' {
  param($d)
  Avec-PackVideos $d {
    $demandes = New-Object System.Collections.ArrayList
    function Assert-Espace([string]$Chemin, [long]$Octets) { [void]$demandes.Add("$($serveur.Etat.Demandes.Count) $Octets") }
    $f = $catalogue.fichiers; New-Dossier $ch.Telechargements; [IO.File]::WriteAllBytes([IO.Path]::Combine($ch.Telechargements, $f[0].sha256 + '.partiel'), [byte[]]$servis['/UNH.lodv'][0..999])
    [void](Receive-Cinematiques $ch $null); Egal "0 $($f[0].octets - 1000 + $f[0].octetsVideo)" $demandes[0]; Vrai ($demandes -ccontains "1 $($f[1].octets + $f[1].octetsVideo)") ($demandes -join '|')
    # Trop juste pour la première : elle est dite, l'autre passe.
    [IO.File]::Delete((Video 'UNH')); [IO.File]::Delete((Video 'DEUXH')); function Assert-Espace([string]$Chemin, [long]$Octets) { if ($Octets -gt 100000) { Stop-Tache 'espace' 'Il manque de la place.' 'Libère de la place.' } }
    $r = Receive-Cinematiques $ch $null; Egal @('DEUXH') $r.faites; Egal 'Il manque de la place. Libère de la place.' $r.echecs[0].texte
  }
}
Test 'Pack de cinématiques : une panne de Windows se dit sans jargon de PowerShell' {
  param($d)
  Avec-PackVideos $d {
    function Install-Video { [IO.File]::Move("$d/absent", "$d/ailleurs") }
    $r = Pris 'DEUXH'; Egal 'DEUXH' $r.echecs[0].nom; Vrai ($r.echecs[0].texte -and $r.echecs[0].texte -notmatch 'argument\(s\)') $r.echecs[0].texte
  }
}
Test 'Pack de cinématiques : refusé pendant que le jeu est ouvert' {
  param($d)
  Avec-PackVideos $d {
    function Test-JeuOuvert { return $true }
    Refuse 'jeu-ouvert' { Receive-Cinematiques $ch $null }; Egal 0 $serveur.Etat.Demandes.Count
  }
}
Test 'Pack de cinématiques : la vraie tâche, avec sa demande, et le verrou des autres tâches' {
  param($d)
  . ([IO.Path]::Combine($PSScriptRoot, 'Faux.ps1'))
  Avec-PackVideos $d {
    New-Dossier "$d/t"; $x = Invoke-Tache "$d/t" $ch.Racine 'cinematiques-telecharger' @{ videos = @('DEUXH') }
    Egal 0 $x.code ($x.derniere | ConvertTo-Json -Depth 9); Egal @('DEUXH') $x.derniere.resultat.faites; Egal @() $x.derniere.resultat.echecs; Egal $false ([IO.File]::Exists((Video 'UNH')))
    $p = (Invoke-Tache "$d/t" $ch.Racine 'etat').derniere.resultat.videosPretes; Egal $true $p.disponible; Egal @('UNH') @($p.videos | ForEach-Object { $_.nom }); Egal $catalogue.fichiers[0].octets $p.octets
    $v = Open-Verrou $ch; try { Egal 'occupe' (Invoke-Tache "$d/t" $ch.Racine 'cinematiques-telecharger').derniere.code } finally { $v.Dispose() }
  }
}
Test 'Pack de cinématiques : le catalogue livré va avec la liste livrée' {
  param($d)
  $c = Get-CheminsCinematiques (Get-Chemins $d); $c.Scripts = [IO.Path]::Combine([IO.Path]::GetDirectoryName($PSScriptRoot), 'cinematiques')
  $brut = Read-Json ([IO.Path]::Combine($c.Scripts, 'pack.json')); $brut.publie = $true; $c.Scripts = $d; Write-Json ([IO.Path]::Combine($d, 'pack.json')) $brut
  [IO.File]::Copy([IO.Path]::Combine([IO.Path]::GetDirectoryName($PSScriptRoot), 'cinematiques', 'liste.json'), [IO.Path]::Combine($d, 'liste.json'))
  Egal 18 @((Read-PackCinematiques $c).fichiers).Count
}
