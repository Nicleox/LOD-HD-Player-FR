. ([IO.Path]::Combine($PSScriptRoot, 'Aides-Pack.ps1'))
$tous = @('decors', 'arenes', 'monde')
function Get-DemandePack([string[]]$Groupes = $tous, $Archive = $null) { return [pscustomobject]@{ archive = $Archive; groupes = $Groupes } }
function Get-ReglagesPack([string[]]$Groupes = $tous) { return [pscustomobject]@{ pack4k = [pscustomobject]@{ actif = $true; groupes = $Groupes } } }
# Lance un corps avec une racine, un faux pack et un serveur. $script:S est le serveur, $script:P le pack.
function Avec-Pack([string]$Dossier, [scriptblock]$Corps, [switch]$Zip64, [string[]]$Deflate = @()) {
  $c = Get-Chemins $Dossier; Initialize-Suivi ([IO.Path]::Combine($Dossier, 's.jsonl'))
  $script:P = New-FauxPack $c -Zip64:$Zip64 -Deflate $Deflate
  $script:S = Start-ServeurPlages @{ '/pack' = $script:P.Zip }
  try { Set-VersionsPack $c ($script:S.Base + '/pack'); & $Corps $c } finally { Stop-ServeurPlages $script:S }
}
function Controle-Contenus($Chemins, [string[]]$Noms) { foreach ($n in $Noms) { Egal (Get-ShaOctets $script:P.Contenus[$n]) (Get-Empreinte (Join-Sur $Chemins.Pack4k $n)) $n } }
function Get-Attentions($Dossier) { return @(Lire-Suivi ([IO.Path]::Combine($Dossier, 's.jsonl')) | Where-Object type -eq 'attention') }
$decors = 'Disc1-4K/005.zip', 'Disc1-4K/006.zip', 'Discs2-4-4K/aa.zip', 'mods/Decor1.jar', 'mods/Decor2.jar'

Test 'Pack : installe les groupes choisis d''un seul trait, sans les menus' {
  param($d)
  Avec-Pack $d { param($c)
    Write-Json $c.Installation @{ schema = 1; versions = @{ moteur = '1' } }
    [void](Install-Pack4K $c (Get-DemandePack))
    Controle-Contenus $c ($decors + 'ArenaHD/Sky/000.png' + 'mods/Warp.jar')
    Egal (Get-ShaOctets $script:P.Francais) (Get-Empreinte (Join-Sur $c.Pack4k 'mods/Warp-FR.jar'))
    Vrai (!([IO.File]::Exists((Join-Sur $c.Pack4k 'mods/Menus.jar')) -or [IO.File]::Exists((Join-Sur $c.Pack4k 'Lisez.txt')))) 'rien d''autre'
    # Taille, fin du zip, sommaire, puis un seul flux pour tous les fichiers.
    Egal 4 $script:S.Etat.Demandes.Count
    $e = Get-EtatPack4K $c; Egal $true $e.complet; Egal $tous $e.groupes
    $i = Read-Json $c.Installation; Egal '1816' $i.versions.pack4k; Egal '1' $i.versions.moteur
    Egal 0 @(Get-ChildItem -LiteralPath $c.Telechargements).Count
    [void](Install-Pack4K $c (Get-DemandePack)); Egal 4 $script:S.Etat.Demandes.Count 'rien à reprendre'
  }
}
Test 'Pack : un groupe loin des autres ne télécharge que lui' {
  param($d)
  Avec-Pack $d { param($c)
    $script:Saut4K = 100
    try { [void](Install-Pack4K $c (Get-DemandePack @('arenes'))) } finally { $script:Saut4K = [long]4MB }
    Egal @('ArenaHD/Sky/000.png', 'ArenaHD/Surface/000.png', 'etat.json', 'mods/Arene.jar') (Get-Relatifs $c.Pack4k)
    Egal 5 $script:S.Etat.Demandes.Count
    $e = Get-EtatPack4K $c; Egal @('arenes') $e.groupes; Egal $false $e.complet; Egal @('decors', 'monde') $e.nouveaux
    # Comme un joueur dont le launcher connaît maintenant d'autres parties du pack.
    [void](Install-Pack4K $c (Get-DemandePack)); $e = Get-EtatPack4K $c; Egal $true $e.complet; Egal @() $e.nouveaux
  }
}
Test 'Pack : le suivi effacé se refait sans rien télécharger' {
  param($d)
  Avec-Pack $d { param($c)
    [void](Install-Pack4K $c (Get-DemandePack)); $n = $script:S.Etat.Demandes.Count
    [IO.File]::Delete([IO.Path]::Combine($c.Pack4k, 'etat.json'))
    $e = Get-EtatPack4K $c; Egal $true $e.present; Egal $false $e.complet 'le jeu ne se sert plus du pack'; Egal @() $e.nouveaux
    [void](Install-Pack4K $c (Get-DemandePack)); $e = Get-EtatPack4K $c; Egal $true $e.complet; Egal $n $script:S.Etat.Demandes.Count 'rien à reprendre'
  }
}
Test 'Pack : coupé puis repris au même octet' {
  param($d)
  Avec-Pack $d { param($c)
    $script:S.Etat.Coupes[4] = 300000
    [void](Install-Pack4K $c (Get-DemandePack)); Controle-Contenus $c $decors
    Egal 5 $script:S.Etat.Demandes.Count
    $avant = [long]($script:S.Etat.Demandes[3] -replace '^\S+ (\d+)-.*', '$1'); $apres = [long]($script:S.Etat.Demandes[4] -replace '^\S+ (\d+)-.*', '$1')
    Egal 300000 ($apres - $avant)
  }
}
Test 'Pack : arrêté au milieu d''un gros fichier, il reprend la fois suivante sans rien perdre' {
  param($d)
  Avec-Pack $d { param($c)
    $script:S.Etat.Annuler = [IO.Path]::Combine($d, 's.jsonl.annuler'); $script:S.Etat.AnnulerA = 5; $script:S.Etat.Coupes[4] = 300000; $vu = $false
    try { [void](Install-Pack4K $c (Get-DemandePack)) } catch [OperationCanceledException] { $vu = $true }
    Vrai $vu 'annulé'
    $e = Get-EtatPack4K $c; Egal $true $e.present; Egal $false $e.complet
    Egal @() $e.nouveaux 'des fichiers manquent, rien de nouveau'; $p = Get-Longueur (Get-Partiel4K $c (@((Read-Catalogue4K $c).fichiers | Where-Object chemin -eq 'Disc1-4K/005.zip')[0])); Vrai ($p -gt 280000) 'morceau gardé'
    [IO.File]::Delete([IO.Path]::Combine($d, 's.jsonl.annuler')); $script:S.Etat.Demandes.Clear(); $script:S.Etat.Coupes.Clear()
    [void](Install-Pack4K $c (Get-DemandePack)); Controle-Contenus $c $decors
    # Le saut par-dessus les octets déjà là est petit : même flux. La progression, elle, part de ce qui est gardé.
    $l = @(Lire-Suivi ([IO.Path]::Combine($d, 's.jsonl')) | Where-Object { $_.type -eq 'progres' -and $_.id -eq 'pack4k' }); Egal $l[-1].total $l[-1].fait
  }
}
Test 'Pack : un morceau gardé mais faux est repris du début' {
  param($d)
  Avec-Pack $d { param($c)
    New-Dossier $c.Telechargements
    [IO.File]::WriteAllBytes((Get-Partiel4K $c (@((Read-Catalogue4K $c).fichiers | Where-Object chemin -eq 'Disc1-4K/005.zip')[0])), (New-Octets 1000 99))
    [void](Install-Pack4K $c (Get-DemandePack)); Controle-Contenus $c $decors
  }
}
Test 'Pack : seul le fichier modifié est repris, même à taille égale' {
  param($d)
  Avec-Pack $d { param($c)
    [void](Install-Pack4K $c (Get-DemandePack)); $script:S.Etat.Demandes.Clear()
    $f = Join-Sur $c.Pack4k 'Disc1-4K/006.zip'; [IO.File]::WriteAllBytes($f, (New-Octets 7000 98)); [IO.File]::SetLastWriteTimeUtc($f, [DateTime]::UtcNow.AddMinutes(5))
    [void](Install-Pack4K $c (Get-DemandePack)); Controle-Contenus $c $decors
    Egal 4 $script:S.Etat.Demandes.Count
    $m = [regex]::Match($script:S.Etat.Demandes[3], ' (\d+)-(\d+)'); Egal (7000 + 34 + 'Disc1-4K/006.zip'.Length) ([int]$m.Groups[2].Value - [int]$m.Groups[1].Value + 1) 'la plage de ce fichier'
  }
}
Test 'Pack : la page web de Drive demande le fichier, et l''archive choisie termine l''installation' {
  param($d)
  Avec-Pack $d { param($c)
    $script:S.Etat.Html = @('/pack'); Refuse 'fichier-requis' { Install-Pack4K $c (Get-DemandePack) }
    $l = @(Lire-Suivi ([IO.Path]::Combine($d, 's.jsonl')))[-1]; Egal 'fichier-requis' $l.type; Egal 'pack4k' $l.id; Egal 'Pack 1816.zip' $l.nom; Egal 'https://exemple.invalid/dossier' $l.url
    $a = [IO.Path]::Combine($d, "le pack d'été.zip"); [IO.File]::WriteAllBytes($a, $script:P.Zip)
    $n = $script:S.Etat.Demandes.Count
    [void](Install-Pack4K $c (Get-DemandePack $tous $a)); Controle-Contenus $c $decors; Egal $n $script:S.Etat.Demandes.Count 'aucune demande'
    Vrai ([IO.File]::Exists($a)) 'le fichier de l''utilisateur reste'
  }
}
Test 'Pack : un serveur qui donne une autre plage est refusé' {
  param($d)
  Avec-Pack $d { param($c) $script:S.Etat.Decale = 1; Refuse 'fichier-requis' { Install-Pack4K $c (Get-DemandePack) } }
}
Test 'Pack : le choix est noté avant de commencer' {
  param($d)
  Avec-Pack $d { param($c)
    function Complete-Pack4K { throw 'coupure' }
    try { [void](Install-Pack4K $c (Get-DemandePack @('arenes'))) } catch { }
    $e = Get-EtatPack4K $c; Egal $true $e.present; Egal $false $e.complet; Egal @('arenes') @((Read-Etat4K $c).Groupes); Egal 9900 (Get-EspacePack4K $c (Get-DemandePack @('arenes')))
  }
}
Test 'Pack : refus au milieu du téléchargement, le début est gardé' {
  param($d)
  Avec-Pack $d { param($c)
    $script:S.Etat.HtmlApres = @('/pack')
    $script:S.Etat.Coupes[4] = 610000; Refuse 'fichier-requis' { Install-Pack4K $c (Get-DemandePack @('decors')) }
    Controle-Contenus $c @('Disc1-4K/005.zip', 'Disc1-4K/006.zip'); Egal 2 (Read-Etat4K $c).Verifies.Count
  }
}
Test 'Pack : serveur en panne, message clair après plusieurs essais' {
  param($d)
  Avec-Pack $d { param($c)
    function Start-Sleep { }
    Stop-ServeurPlages $script:S; Refuse 'telechargement' { Install-Pack4K $c (Get-DemandePack) }
  }
}
Test 'Pack : zip64 et fichiers compressés' {
  param($d)
  Avec-Pack $d -Zip64 -Deflate 'Disc1-4K/005.zip', 'mods/Decor2.jar' { param($c)
    $script:S.Etat.Coupes[5] = 300000
    [void](Install-Pack4K $c (Get-DemandePack)); Controle-Contenus $c ($decors + 'mods/Arene.jar'); Egal 0 @(Get-ChildItem -LiteralPath $c.Telechargements).Count
  }
}
Test 'Pack : un fichier changé chez l''auteur est laissé, le reste est installé' {
  param($d)
  Avec-Pack $d { param($c)
    $f = [IO.Path]::Combine($c.Launcher, 'pack4k.json'); $k = Read-Json $f; @($k.fichiers | Where-Object chemin -eq 'Disc1-4K/006.zip')[0].crc32 = '00000000'; Write-Json $f $k
    Write-Json $c.Installation @{ schema = 1; versions = @{ moteur = '1' } }
    [void](Install-Pack4K $c (Get-DemandePack)); Controle-Contenus $c @('Disc1-4K/005.zip', 'mods/Decor1.jar')
    Egal 1 @(Get-Attentions $d).Count; Egal $false (Get-EtatPack4K $c).complet; Egal $null (Get-Champ (Read-Json $c.Installation).versions 'pack4k')
    foreach ($x in $k.fichiers) { $x.crc32 = '00000000' }; Write-Json $f $k; Remove-DossierSur $c.Racine 'pack4k'
    Refuse 'pack-change' { Install-Pack4K $c (Get-DemandePack) }
  }
}
Test 'Pack : un contenu qui n''a pas la bonne empreinte n''est jamais posé' {
  param($d)
  Avec-Pack $d { param($c)
    $f = [IO.Path]::Combine($c.Launcher, 'pack4k.json'); $k = Read-Json $f; @($k.fichiers | Where-Object chemin -eq 'mods/Decor1.jar')[0].sha256 = 'a' * 64; Write-Json $f $k
    Refuse 'empreinte' { Install-Pack4K $c (Get-DemandePack @('decors')) }
    Vrai (![IO.File]::Exists((Join-Sur $c.Pack4k 'mods/Decor1.jar'))) 'pas posé'; Egal 0 @(Get-ChildItem -LiteralPath $c.Telechargements).Count
  }
}
Test 'Pack : groupe inconnu ou aucun groupe' {
  param($d)
  Avec-Pack $d { param($c) Refuse 'demande' { Install-Pack4K $c (Get-DemandePack @('menus')) }; Refuse 'demande' { Install-Pack4K $c $null }; Vrai (![IO.Directory]::Exists($c.Pack4k)) 'rien créé' }
}

function Lire-Zip([string]$Dossier, [byte[]]$Zip) {
  $f = [IO.Path]::Combine($Dossier, 'z.zip'); [IO.File]::WriteAllBytes($f, $Zip); $s = Open-SourceFichier $f
  try { return Read-Centrale (New-Lecteur $s) $Dossier } finally { Close-Source $s }
}
Test 'Zip : ce qui est accepté' {
  param($d)
  $a = @{ Nom = 'été/a.txt'; Octets = (New-Octets 40 1) }; $b = @{ Nom = 'b'; Octets = (New-Octets 30 2); Deflate = $true; Avant = 50 }
  foreach ($zip in (New-ZipBrut @($a, $b)), (New-ZipBrut @($a, $b) -Zip64), (New-ZipBrut @($a, $b) -Commentaire ('PK' + [char]5 + [char]6 + ' commentaire'))) {
    $l = @(Lire-Zip $d $zip); Egal 2 $l.Count; Egal 'été/a.txt' $l[0].Nom; Egal 40 $l[0].Octets; Egal 0 $l[0].Debut; Egal 8 $l[1].Methode
  }
  Egal 0 @(Lire-Zip $d (New-ZipBrut @())).Count
}
Test 'Zip : ce qui est refusé' {
  param($d)
  $a = @{ Nom = 'a'; Octets = (New-Octets 40 1) }; $bon = New-ZipBrut @($a)
  foreach ($nom in '../a', '/a', 'C:/a', 'x/../a', 'nul', 'a:b') { Refuse 'chemin-refuse' { Lire-Zip $d (New-ZipBrut @(@{ Nom = $nom; Octets = (New-Octets 9 1) })) } }
  Refuse 'archive' { Lire-Zip $d (New-ZipBrut @(@{ Nom = 'a'; Octets = (New-Octets 9 1); Drapeaux = 1 })) }
  Refuse 'archive' { Lire-Zip $d (New-ZipBrut @(@{ Nom = 'a'; Octets = (New-Octets 9 1); Methode = 12 })) }
  Refuse 'archive' { Lire-Zip $d (New-ZipBrut @($a, @{ Nom = 'A'; Octets = (New-Octets 9 1) })) }
  foreach ($n in 0, 10, 60, ($bon.Length - 1)) { $o = New-Object byte[] $n; [Array]::Copy($bon, $o, $n); Refuse 'archive' { Lire-Zip $d $o } }
  Refuse 'archive' { Lire-Zip $d (New-Octets 5000 3) }
  foreach ($n in 0, 2, 60000) { Refuse 'archive' { Lire-Zip $d (New-ZipBrut @($a) -NombreAnnonce $n) } }
  # Taille comprimée trop grande dans le sommaire : le contenu mordrait sur la suite.
  $o = $bon.Clone(); $p = $o.Length - 22 - 47; foreach ($x in 20, 24) { $o[$p + $x] = 60 }; Refuse 'archive' { Lire-Zip $d $o }
  $o = $bon.Clone(); $o[$o.Length - 18] = 1; Refuse 'archive' { Lire-Zip $d $o }
}
Test 'Zip : un en-tête qui ne va pas avec le sommaire est refusé' {
  param($d)
  $zip = New-ZipBrut @(@{ Nom = 'a'; Octets = (New-Octets 40 1) }); $zip[26] = 200
  $f = [IO.Path]::Combine($d, 'z.zip'); [IO.File]::WriteAllBytes($f, $zip); $s = Open-SourceFichier $f
  try { $l = New-Lecteur $s; $e = @(Read-Centrale $l $d)[0]; Set-Lecteur $l $e.Debut $e.Limite; Refuse 'archive' { Read-EnTete $l $e } } finally { Close-Source $s }
}

Test 'Options : la forme attendue par le jeu, avec des barres obliques' {
  param($d)
  $c = Get-Chemins ([IO.Path]::Combine([IO.Path]::GetDirectoryName($d), 'sans accent')); [void](New-FauxPack $c); $script:P = New-FauxPack $c
  $a = [IO.Path]::Combine($d, 'z.zip'); [IO.File]::WriteAllBytes($a, $script:P.Zip); Set-VersionsPack $c 'http://127.0.0.1:1/'
  Initialize-Suivi ([IO.Path]::Combine($d, 's.jsonl')); [void](Install-Pack4K $c (Get-DemandePack $tous $a))
  $r = $c.Pack4k.Replace('\', '/')
  $attendu = @("-Ddisc1.textures=$r/Disc1-4K", "-Dlater.textures=$r/Discs2-4-4K", "-Darena.textures=$r/ArenaHD", "-Dscenery.module.disc1_scenery=$r/mods/Decor1.jar", "-Dscenery.module.later_scenery=$r/mods/Decor2.jar", "-Dscenery.module.seraphim_arenas=$r/mods/Arene.jar", "-Dscenery.module.warp_fx=$r/mods/Warp-FR.jar", '-Dscenery.managed=disc1_scenery,later_scenery,seraphim_arenas,warp_fx')
  Egal $attendu @(Get-Options4K $c (Get-ReglagesPack)); Egal 0 @(Get-Attentions $d).Count
  Egal @($attendu[2], $attendu[5], '-Dscenery.managed=seraphim_arenas') @(Get-Options4K $c (Get-ReglagesPack @('arenes', 'inconnu')))
}
Test 'Options : un chemin avec un accent passe en Base64' {
  param($d)
  Avec-Pack $d { param($c)
    [void](Install-Pack4K $c (Get-DemandePack @('arenes'))); $o = @(Get-Options4K $c (Get-ReglagesPack)); Egal 3 $o.Count
    $m = [regex]::Match($o[0], '^-Dscenery\.utf8\.arena\.textures=(.+)$'); Vrai $m.Success $o[0]
    Egal ($c.Pack4k.Replace('\', '/') + '/ArenaHD') ([Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($m.Groups[1].Value)))
    Vrai ($o[1] -clike '-Dscenery.utf8.scenery.module.seraphim_arenas=*') $o[1]; Egal '-Dscenery.managed=seraphim_arenas' $o[2]
  }
}
Test 'Options : inactif ou pas installé, rien et aucun message' {
  param($d)
  Avec-Pack $d { param($c)
    Egal 0 @(Get-Options4K $c (Get-ReglagesPack)).Count; Egal 0 @(Get-Options4K $c $null).Count
    [void](Install-Pack4K $c (Get-DemandePack @('arenes')))
    Egal 0 @(Get-Options4K $c ([pscustomobject]@{ pack4k = [pscustomobject]@{ actif = $false; groupes = $tous } })).Count; Egal 0 @(Get-Attentions $d).Count
  }
}
Test 'Options : un module absent, raccourci ou modifié est laissé de côté, avec une ligne' {
  param($d)
  Avec-Pack $d { param($c)
    [void](Install-Pack4K $c (Get-DemandePack))
    [IO.File]::Delete((Join-Sur $c.Pack4k 'mods/Decor1.jar')); [IO.File]::WriteAllBytes((Join-Sur $c.Pack4k 'mods/Decor2.jar'), (New-Octets 699 9)); [IO.File]::WriteAllBytes((Join-Sur $c.Pack4k 'mods/Arene.jar'), (New-Octets 900 70))
    Egal '-Dscenery.managed=warp_fx' @(Get-Options4K $c (Get-ReglagesPack))[-1]; Egal 3 @(Get-Attentions $d).Count
  }
}
Test 'Options : images manquantes, les décors restent et les arènes sont laissées' {
  param($d)
  Avec-Pack $d { param($c)
    [void](Install-Pack4K $c (Get-DemandePack)); foreach ($f in 'Disc1-4K/006.zip', 'ArenaHD/Sky/000.png') { [IO.File]::Delete((Join-Sur $c.Pack4k $f)) }
    Remove-DossierSur $c.Pack4k 'Discs2-4-4K'
    Egal '-Dscenery.managed=disc1_scenery,warp_fx' @(Get-Options4K $c (Get-ReglagesPack))[-1]; Egal 3 @(Get-Attentions $d).Count
  }
}
Test 'Vérifier : signale par partie, puis répare' {
  param($d)
  Avec-Pack $d { param($c)
    Egal 0 @((Test-Pack4K $c $true).problemes).Count
    [void](Install-Pack4K $c (Get-DemandePack)); Egal 0 @((Test-Pack4K $c $false).problemes).Count
    # Même taille et même date : seule l'empreinte le voit.
    $f = Join-Sur $c.Pack4k 'Disc1-4K/006.zip'; $t = [IO.File]::GetLastWriteTimeUtc($f); [IO.File]::WriteAllBytes($f, (New-Octets 7000 98)); [IO.File]::SetLastWriteTimeUtc($f, $t); [IO.File]::Delete((Join-Sur $c.Pack4k 'mods/Arene.jar'))
    $r = Test-Pack4K $c $false; Egal 2 @($r.problemes).Count; Egal 0 @($r.repares).Count
    $script:S.Etat.Html = @('/pack'); $r = Test-Pack4K $c $true; Egal 2 @($r.problemes).Count; Egal 1 @(Get-Attentions $d).Count
    $script:S.Etat.Html = @(); $r = Test-Pack4K $c $true; Egal 0 @($r.problemes).Count; Egal 2 @($r.repares).Count; Controle-Contenus $c ($decors + 'mods/Arene.jar')
  }
}
Test 'Retirer : le pack disparaît, le reste non' {
  param($d)
  Avec-Pack $d { param($c)
    Write-Json $c.Installation @{ schema = 1; versions = @{ moteur = '1' } }; [void](Install-Pack4K $c (Get-DemandePack @('arenes')))
    New-Dossier $c.Telechargements; foreach ($n in 'pack4k-x.partiel', 'autre.zip') { [IO.File]::WriteAllText([IO.Path]::Combine($c.Telechargements, $n), '') }
    [void](Remove-Pack4K $c); Vrai (![IO.Directory]::Exists($c.Pack4k)) 'effacé'; Egal @('autre.zip') @(Get-Relatifs $c.Telechargements); Egal $null (Read-Json $c.Installation).versions.pack4k
    $e = Get-EtatPack4K $c; Egal $false $e.present; Egal $false $e.complet; [void](Remove-Pack4K $c)
  }
}
Test 'Retirer : les fichiers du joueur rangés dans pack4k/ restent' {
  param($d)
  Avec-Pack $d { param($c)
    Write-Json $c.Installation @{ schema = 1; versions = @{ moteur = '1' } }; [void](Install-Pack4K $c (Get-DemandePack @('arenes', 'decors', 'monde')))
    $miens = 'Mon pack.zip', 'mods/MonMod.jar', 'mods/Decor1.jar'; foreach ($n in $miens) { [IO.File]::WriteAllText((Join-Sur $c.Pack4k $n), 'à moi') }
    # Un fichier d'un catalogue précédent : posé et noté par nous.
    $vieux = Join-Sur $c.Pack4k 'Disc1-4K/vieux.zip'; [IO.File]::WriteAllText($vieux, 'v'); $e = Read-Etat4K $c; $e.Verifies['Disc1-4K/vieux.zip'] = Get-Marque (New-Object IO.FileInfo($vieux)) ('a' * 64); Save-Etat4K $c $e
    [void](Remove-Pack4K $c); Egal @($miens | Sort-Object) @(Get-Relatifs $c.Pack4k | Sort-Object); Egal @('mods') @(Get-ChildItem -LiteralPath $c.Pack4k -Directory | ForEach-Object Name)
    $e = Get-EtatPack4K $c; Egal $false $e.present; Egal 1 @(Lire-Suivi ([IO.Path]::Combine($d, 's.jsonl')) | Where-Object { $_.type -eq 'attention' -and $_.texte -cmatch '3 fichiers' }).Count
  }
}
Test 'pack4k.json livré : les groupes du contrat, sans les parties exclues' {
  param($d)
  $c = Get-Chemins ([IO.Path]::GetDirectoryName([IO.Path]::GetDirectoryName($PSScriptRoot))); $k = Read-Catalogue4K $c
  Egal @('decors', 'arenes', 'monde', 'terrain', 'reperes', 'personnages', 'menus', 'combats', 'sorts', 'boss', 'ecran', 'titre') @($k.groupes | ForEach-Object { $_.id })
  Egal (Read-Json $c.Versions).composants.pack4k.version $k.version
  $ids = @($k.groupes | ForEach-Object { $_.modules }); Egal 49 $ids.Count
  foreach ($x in 'legacy_ui', 'iki_cinema') { Vrai ($ids -cnotcontains $x -and !$k.modules.PSObject.Properties[$x]) $x }
  $chemins = @{}; foreach ($f in $k.fichiers) { Vrai ($f.sha256 -cmatch '^[0-9a-f]{64}$' -and $f.crc32 -cmatch '^[0-9a-f]{8}$' -and $f.octets -gt 0) $f.chemin; [void](Join-Sur $d $f.chemin); $chemins[$f.chemin] = 1 }
  foreach ($id in $ids) { Vrai $chemins.ContainsKey($k.modules.$id) $id }
}
