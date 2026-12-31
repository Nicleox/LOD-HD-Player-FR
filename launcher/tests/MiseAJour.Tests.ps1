. ([IO.Path]::Combine($PSScriptRoot, 'Aides-Pack.ps1'))

$script:ListeLauncher = '{"schema":1,"fichiers":["Tache.ps1","Fenetre.ps1","noyau/Commun.ps1","versions.json","fichiers.json"]}'
function New-ZipMoteur([string]$Version, [string]$Hd, [string]$Java = 'j1') {
  $m = New-Object IO.MemoryStream; $z = New-Object IO.Compression.ZipArchive($m, [IO.Compression.ZipArchiveMode]::Create, $true)
  $v = ConvertTo-Json -Depth 5 -Compress -InputObject @{ schema = 1; version = $Version; composants = @{ moteur = @{ version = $Version }; hd = @{ version = $Hd }; java = @{ version = $Java }; severed = @{ version = 's1' } } }
  $contenus = [ordered]@{ 'LOD-FR/launcher/Tache.ps1' = $Version; 'LOD-FR/launcher/Fenetre.ps1' = $Version; 'LOD-FR/launcher/noyau/Commun.ps1' = $Version; 'LOD-FR/launcher/versions.json' = $v; 'LOD-FR/launcher/fichiers.json' = $script:ListeLauncher; "LOD-FR/moteur/$Version/lod-fr.jar" = $Version; 'LOD-FR/LICENSE' = 'x' }
  foreach ($n in $contenus.Keys) { $w = New-Object IO.StreamWriter($z.CreateEntry($n).Open()); $w.Write($contenus[$n]); $w.Dispose() }
  $z.Dispose(); return , $m.ToArray()
}
# Une installation de la version $De, et un serveur qui publie la version $A. Rend tout ce qu'il faut aux tests.
function New-Monde([string]$Dossier, [string]$De = '1.0', [string]$A = '2.0', [string]$HdDe = 'h1', [string]$HdA = 'h2') {
  $c = Get-Chemins $Dossier; Initialize-Suivi ([IO.Path]::Combine($Dossier, 's.jsonl'))
  $zip = New-ZipMoteur $A $HdA; $autres = @{ hd = (New-Octets 3000 41); java = (New-Octets 2000 42); severed = (New-Octets 1000 43) }
  $s = Start-ServeurPlages @{ '/moteur.zip' = $zip; '/hd.zip' = $autres.hd; '/java.zip' = $autres.java; '/severed.zip' = $autres.severed; '/pack' = (New-Octets 500 44) }
  $comp = { param($v, $n, $o) [ordered]@{ version = $v; nom = "$n-$v.zip"; url = "$($s.Base)/$n.zip"; octets = $o.Length; sha256 = (Get-ShaOctets $o); page = "https://exemple.invalid/$n" } }
  $pub = [ordered]@{ schema = 1; version = $A; nouveautes = @('Du neuf'); composants = [ordered]@{ moteur = (& $comp $A 'moteur' $zip); hd = (& $comp $HdA 'hd' $autres.hd); java = (& $comp 'j1' 'java' $autres.java); severed = (& $comp 's1' 'severed' $autres.severed)
      pack4k = [ordered]@{ version = '1816'; nom = 'Pack 1816.zip'; url = "$($s.Base)/pack"; octets = 500; modifie = '2026-12-20T07:46:42Z'; page = 'https://exemple.invalid/p' } }; surveillance = @{ moteur = "$($s.Base)/versions.json"; hd = "$($s.Base)/latest.json" } }
  Set-Publiees $s $pub; Set-Json $s '/latest.json' @{ version = $HdA; bytes = 77 }
  $loc = ConvertFrom-Json (ConvertTo-Json $pub -Depth 9); $loc.version = $De; $loc.composants.moteur = @{ version = $De; nom = 'x' }; $loc.composants.hd.version = $HdDe
  New-Dossier ([IO.Path]::Combine($c.Launcher, 'noyau')); foreach ($f in 'Tache.ps1', 'Fenetre.ps1', 'noyau/Commun.ps1') { [IO.File]::WriteAllText([IO.Path]::Combine($c.Launcher, $f), $De) }
  Write-Json $c.Versions $loc; [IO.File]::WriteAllText([IO.Path]::Combine($c.Launcher, 'fichiers.json'), $script:ListeLauncher)
  foreach ($p in "moteur/$De", "hd/$HdDe", 'java/j1', 'severed/s1') { Poser $c $p }
  New-Dossier $c.Etat; [IO.File]::WriteAllText([IO.Path]::Combine($c.Etat, 'gere.txt'), "$HdDe|$De"); [IO.File]::WriteAllText([IO.Path]::Combine($c.Etat, 'config.dcnf'), 'réglages')
  Ecrire-Partie $c 'Campagne/un.dsav' 'partie 1'; Ecrire-Partie $c 'Campagne/deux.dsav' 'partie 2'
  Write-Json $c.Installation ([ordered]@{ schema = 1; versions = [ordered]@{ moteur = $De; hd = $HdDe; java = 'j1'; severed = 's1'; pack4k = $null }; precedent = $null; disques = 'sces-03044-fr-v1' })
  return @{ C = $c; S = $s; Pub = $pub }
}
function Set-Json($Serveur, [string]$Chemin, $Objet) { $Serveur.Etat.Fichiers[$Chemin] = [Text.Encoding]::UTF8.GetBytes((ConvertTo-Json $Objet -Depth 9)) }
function Set-Publiees($Serveur, $Pub) { Set-Json $Serveur '/versions.json' $Pub }
function Poser($Chemins, [string]$Relatif) {
  $d = Join-Sur $Chemins.Racine $Relatif; New-Dossier $d; [IO.File]::WriteAllText([IO.Path]::Combine($d, 'complet'), 'oui')
  # Comme Install-Composant : le nom de la version et la liste de ses fichiers.
  if ($Relatif -cmatch '^(java|severed|hd|moteur)/(.+)$') { Write-Pose $d $Matches[1] $Matches[2]; Write-Empreintes $d }
}
function Ecrire-Partie($Chemins, [string]$Nom, [string]$Texte) { $f = Join-Sur $Chemins.Etat "saves/$Nom"; New-Dossier ([IO.Path]::GetDirectoryName($f)); [IO.File]::WriteAllText($f, $Texte) }
function Lire-Partie($Chemins, [string]$Nom) { return [IO.File]::ReadAllText((Join-Sur $Chemins.Etat "saves/$Nom")) }
function Get-Noms([string]$Dossier) { return @(Get-ChildItem -LiteralPath $Dossier -ErrorAction SilentlyContinue | ForEach-Object Name | Sort-Object) }
function Get-Dossiers([string]$Dossier) { return @(Get-ChildItem -LiteralPath $Dossier -Directory | ForEach-Object Name | Sort-Object) }
function Avec-Monde([string]$Dossier, [scriptblock]$Corps) {
  # Doublures du lot A, avec les signatures du contrat.
  function Install-Composant($Chemins, $Id, $Composant) { [void](Receive-Fichier $Chemins $Composant $Id); Poser $Chemins "$Id/$($Composant.version)" }
  function Update-EtatGere($Chemins, $VersionHd, $VersionMoteur) {
    Test-Annulation
    foreach ($p in "hd/$VersionHd", "moteur/$VersionMoteur") { if (![IO.File]::Exists((Join-Sur $Chemins.Racine "$p/complet"))) { throw "manque $p" } }
    [IO.File]::WriteAllText([IO.Path]::Combine($Chemins.Etat, 'gere.txt'), "$VersionHd|$VersionMoteur")
  }
  function Get-EtatInstallation($Chemins) { return [ordered]@{ installe = $true; versions = (Read-Json $Chemins.Installation).versions } }
  $m = New-Monde $Dossier
  try { & $Corps $m $m.C } finally { Stop-ServeurPlages $m.S }
}
function Get-Infos([string]$Dossier) { return @(Lire-Suivi ([IO.Path]::Combine($Dossier, 's.jsonl')) | Where-Object type -eq 'info' | ForEach-Object { $_.texte }) }
$tout = [pscustomobject]@{ composants = @('moteur') }
# L'ensemble installé se tient : launcher, moteur, fichiers gérés et dossiers de la même version.
function Controle-Ensemble($Chemins, [string]$Moteur, [string]$Hd) {
  $i = Read-Json $Chemins.Installation; Egal $Moteur $i.versions.moteur 'moteur'; Egal $Hd $i.versions.hd 'hd'; Egal 'sces-03044-fr-v1' $i.disques
  Egal $Moteur (Read-Json $Chemins.Versions).version 'launcher'; Egal $Moteur ([IO.File]::ReadAllText([IO.Path]::Combine($Chemins.Launcher, 'Tache.ps1')))
  Egal "$Hd|$Moteur" ([IO.File]::ReadAllText([IO.Path]::Combine($Chemins.Etat, 'gere.txt'))) 'fichiers gérés'
  foreach ($p in "moteur/$Moteur", "hd/$Hd", 'java/j1', 'severed/s1') { Vrai ([IO.File]::Exists((Join-Sur $Chemins.Racine "$p/complet"))) $p }
  Egal 'réglages' ([IO.File]::ReadAllText([IO.Path]::Combine($Chemins.Etat, 'config.dcnf')))
}

Test 'Versions : ordre des numéros' {
  param($d)
  foreach ($x in @('1.0', '1.0', 0), @('v1.0.0', '1.0', 0), @('0.10.0', '0.9.9', 1), @('0.3.2', '0.3.2-beta', 1), @('0.3.2-beta', '0.3.1', 1), @('1.0-beta.2', '1.0-beta.10', -1), @('1.0-alpha', '1.0-beta', -1), @('1.0-beta', '1.0-beta.1', -1), @('1.0+5', '1.0', 0)) { Egal $x[2] (Compare-Version $x[0] $x[1]) "$x"; Egal (-$x[2]) (Compare-Version $x[1] $x[0]) "$x inversé" }
  Refuse 'versions' { Compare-Version '../1' '1' }
}
Test 'Chercher : à jour, disponible, et les nouveautés' {
  param($d)
  Avec-Monde $d { param($m, $c)
    $l = @((Find-MisesAJour $c).composants); Egal @('moteur', 'hd', 'java', 'severed') @($l | ForEach-Object { $_.id })
    Egal @('disponible', 'disponible', 'a-jour', 'a-jour') @($l | ForEach-Object { $_.etat }); Egal @('Du neuf') $l[0].nouveautes; Egal '1.0' $l[0].installee; Egal '2.0' $l[0].disponible; Egal 3000 $l[1].octets
  }
}
Test 'Chercher : plus récent chez les autres mais pas essayé' {
  param($d)
  Avec-Monde $d { param($m, $c)
    $i = Read-Json $c.Installation; $i.versions.moteur = '2.0'; $i.versions.hd = '0.3.2-beta'; $i.versions.pack4k = '1816'; Write-Json $c.Installation $i
    $m.Pub.composants.hd.version = '0.3.2-beta'; Set-Publiees $m.S $m.Pub; Set-Json $m.S '/latest.json' @{ version = '0.3.2-beta'; bytes = 77 }
    Egal @('a-jour', 'a-jour', 'a-jour', 'a-jour', 'a-jour') @((Find-MisesAJour $c).composants | ForEach-Object { $_.etat })
    Set-Json $m.S '/latest.json' @{ version = '0.3.3-beta'; bytes = 88 }; $m.S.Etat.Date = 'Thu, 31 Dec 2026 10:00:00 GMT'
    $l = @((Find-MisesAJour $c).composants); Egal 'non-testee' $l[1].etat; Egal '0.3.3-beta' $l[1].disponible; Egal 88 $l[1].octets; Egal 'non-testee' $l[4].etat; Egal 'version du 31.12.2026' $l[4].disponible
    Set-Json $m.S '/latest.json' @{ version = '0.3.1-beta'; bytes = 88 }; Egal 'a-jour' @((Find-MisesAJour $c).composants)[1].etat 'plus ancien'
    # Une panne chez un autre projet ne cache pas le reste.
    $m.S.Etat.Fichiers.Remove('/latest.json'); $m.S.Etat.Html = @('/pack'); Egal @('a-jour', 'a-jour', 'a-jour', 'a-jour', 'a-jour') @((Find-MisesAJour $c).composants | ForEach-Object { $_.etat })
    Egal 2 @(Lire-Suivi ([IO.Path]::Combine($d, 's.jsonl')) | Where-Object type -eq 'attention').Count
  }
}
Test 'Chercher : aucune version de LOD-FR publiée, les autres projets sont regardés quand même' {
  param($d)
  Avec-Monde $d { param($m, $c)
    $i = Read-Json $c.Installation; $i.versions.hd = '0.3.2-beta'; $i.versions.pack4k = '1816'; Write-Json $c.Installation $i
    $v = Read-Json $c.Versions; $v.composants.hd.version = '0.3.2-beta'; Write-Json $c.Versions $v
    $m.S.Etat.Fichiers.Remove('/versions.json'); Set-Json $m.S '/latest.json' @{ version = '0.3.2-beta'; bytes = 77 }
    Egal @('a-jour', 'a-jour', 'a-jour', 'a-jour', 'a-jour') @((Find-MisesAJour $c).composants | ForEach-Object { $_.etat })
    $a = @(Lire-Suivi ([IO.Path]::Combine($d, 's.jsonl')) | Where-Object type -eq 'attention'); Egal 1 $a.Count; Vrai ($a[0].texte -notmatch 'connexion') $a[0].texte
    Set-Json $m.S '/latest.json' @{ version = '0.3.3-beta'; bytes = 88 }; $m.S.Etat.Date = 'Thu, 31 Dec 2026 10:00:00 GMT'
    $l = @((Find-MisesAJour $c).composants); Egal @('a-jour', 'non-testee', 'a-jour', 'a-jour', 'non-testee') @($l | ForEach-Object { $_.etat }); Egal '0.3.3-beta' $l[1].disponible
    Refuse 'pas-publie' { Update-Composants $c $tout }; Egal '1.0' (Read-Json $c.Installation).versions.moteur
  }
}
Test 'Chercher : hors connexion ou réponse abîmée, liste vide et une ligne' {
  param($d)
  Avec-Monde $d { param($m, $c)
    $n = 0
    foreach ($cas in { $m.S.Etat.Fichiers['/versions.json'] = [Text.Encoding]::ASCII.GetBytes('<html>') }, { $m.Pub.composants.hd.sha256 = 'x'; Set-Publiees $m.S $m.Pub }, { $m.Pub.composants.hd.sha256 = 'a' * 64; $m.Pub.composants.hd.url = 'http://exemple.invalid/a'; Set-Publiees $m.S $m.Pub }, { Stop-ServeurPlages $m.S }) {
      & $cas; $n++; Egal 0 @((Find-MisesAJour $c).composants).Count; Egal $n @(Lire-Suivi ([IO.Path]::Combine($d, 's.jsonl')) | Where-Object type -eq 'attention').Count
    }
    Refuse 'hors-ligne' { Update-Composants $c $tout }; Controle-Ensemble $c '1.0' 'h1'
    [IO.File]::Delete($c.Installation); Egal 0 @((Find-MisesAJour $c).composants).Count
  }
}
Test 'Mettre à jour : tout l''ensemble passe, l''ancien reste à côté, les parties sont copiées' {
  param($d)
  Avec-Monde $d { param($m, $c)
    $r = Update-Composants $c ([pscustomobject]@{ composants = @('hd') }); Egal $true $r.relancer; Egal '2.0' $r.versions.moteur
    Controle-Ensemble $c '2.0' 'h2'; Egal @('1.0', '2.0') (Get-Noms $c.Moteur); Egal @('h1', 'h2') (Get-Noms $c.Hd)
    Egal (Get-ShaOctets $m.S.Etat.Fichiers['/versions.json']) (Get-Empreinte $c.Versions) 'versions.json publié'
    Egal '1.0' (Read-Json (Join-Sur $c.Racine 'launcher.precedent/versions.json')).version
    $p = (Read-Json $c.Installation).precedent; Egal '1.0' $p.moteur; Egal 'h1' $p.hd; Egal @($p.sauvegarde) @(Get-Dossiers $c.Sauvegardes); Egal 'partie 1' ([IO.File]::ReadAllText((Join-Sur $c.Sauvegardes "$($p.sauvegarde)/Campagne/un.dsav")))
    foreach ($n in 'launcher.nouveau', 'launcher.ancien', 'launcher.tmp') { Vrai (![IO.Directory]::Exists((Join-Sur $c.Racine $n))) $n }
    Vrai (![IO.File]::Exists((Join-Sur $c.Racine 'mise-a-jour.json'))) 'journal effacé'; Vrai (@(Get-Noms $c.Telechargements) -cnotcontains 'moteur-2.0.zip') 'archive effacée'
    $r = Update-Composants $c $tout; Egal $false $r.relancer 'rien de neuf'
  }
}
Test 'Mettre à jour deux fois : seule la version la plus vieille est effacée' {
  param($d)
  Avec-Monde $d { param($m, $c)
    [void](Update-Composants $c $tout)
    $zip = New-ZipMoteur '3.0' 'h2'; $m.S.Etat.Fichiers['/moteur.zip'] = $zip; $m.Pub.version = '3.0'; $k = $m.Pub.composants.moteur; $k.version = '3.0'; $k.nom = 'moteur-3.0.zip'; $k.octets = $zip.Length; $k.sha256 = Get-ShaOctets $zip; Set-Publiees $m.S $m.Pub
    $m.S.Etat.Demandes.Clear(); [void](Update-Composants $c $tout)
    Controle-Ensemble $c '3.0' 'h2'; Egal @('2.0', '3.0') (Get-Noms $c.Moteur); Egal @('h2') @(Get-Noms $c.Hd); Egal '2.0' (Read-Json (Join-Sur $c.Racine 'launcher.precedent/versions.json')).version
    Egal 0 @($m.S.Etat.Demandes | Where-Object { $_ -like '/hd.zip*' }).Count 'HD déjà là'
  }
}
Test 'Mettre à jour : une archive abîmée ou qui ne correspond pas ne change rien' {
  param($d)
  Avec-Monde $d { param($m, $c)
    $bon = $m.S.Etat.Fichiers['/moteur.zip']; $faux = $bon.Clone(); $faux[50] = $faux[50] -bxor 1; $m.S.Etat.Fichiers['/moteur.zip'] = $faux
    Refuse 'empreinte' { Update-Composants $c $tout }; Controle-Ensemble $c '1.0' 'h1'
    $autre = New-ZipMoteur '2.0' 'h9'; $m.S.Etat.Fichiers['/moteur.zip'] = $autre; $m.Pub.composants.moteur.octets = $autre.Length; $m.Pub.composants.moteur.sha256 = Get-ShaOctets $autre; Set-Publiees $m.S $m.Pub
    Refuse 'archive' { Update-Composants $c $tout }; Controle-Ensemble $c '1.0' 'h1'
    Refuse 'demande' { Update-Composants $c ([pscustomobject]@{ composants = @('autre') }) }; Refuse 'demande' { Update-Composants $c $null }
  }
}
Test 'Mettre à jour : version publiée plus ancienne, rien ne bouge' {
  param($d)
  Avec-Monde $d { param($m, $c) $m.Pub.version = '0.9'; Set-Publiees $m.S $m.Pub; $r = Update-Composants $c $tout; Egal $false $r.relancer; Controle-Ensemble $c '1.0' 'h1'; Egal 'a-jour' @((Find-MisesAJour $c).composants)[0].etat }
}
Test 'Mettre à jour : une annulation pendant la bascule est ignorée, avant elle ne change rien' {
  param($d)
  Avec-Monde $d { param($m, $c)
    $a = [IO.Path]::Combine($d, 's.jsonl.annuler')
    function Save-Parties { [IO.File]::WriteAllText($a, ''); return $null }
    $vu = $false; try { [void](Update-Composants $c $tout) } catch [OperationCanceledException] { $vu = $true }; Vrai $vu 'annulé'; [IO.File]::Delete($a); Controle-Ensemble $c '1.0' 'h1'
    function Save-Parties { return $null }; $vrai = ${function:Switch-Launcher}
    function Switch-Launcher($Chemins) { [IO.File]::WriteAllText($a, ''); & $vrai $Chemins }
    [void](Update-Composants $c $tout); [IO.File]::Delete($a); Controle-Ensemble $c '2.0' 'h2'
  }
}
Test 'Mettre à jour : un échec pendant la bascule remet l''ancienne version' {
  param($d)
  Avec-Monde $d { param($m, $c)
    $vrai = ${function:Update-EtatGere}; $f = Join-Sur $c.Racine 'launcher.precedent'; New-Dossier $f; [IO.File]::WriteAllText([IO.Path]::Combine($f, 'encore.txt'), '')
    function Update-EtatGere($Chemins, $VersionHd, $VersionMoteur) { if ($VersionMoteur -ceq '2.0') { throw 'disque plein' }; & $vrai $Chemins $VersionHd $VersionMoteur }
    $saves = [IO.Path]::Combine($c.Etat, 'saves'); $parties = Get-Contenu $saves
    $texte = ''; try { [void](Update-Composants $c $tout) } catch { $texte = $_.Exception.Message }; Egal 'disque plein' $texte; Egal $parties (Get-Contenu $saves) 'parties'
    Controle-Ensemble $c '1.0' 'h1'; Vrai (![IO.File]::Exists((Join-Sur $c.Racine 'mise-a-jour.json'))) 'journal'; Vrai (![IO.Directory]::Exists((Join-Sur $c.Racine 'launcher.nouveau'))) 'restes'
    Vrai ([IO.File]::Exists([IO.Path]::Combine($f, 'encore.txt'))) 'le launcher d''avant encore est toujours là'
  }
}
Test 'Revenir : un échec pendant la bascule garde la version actuelle et les parties' {
  param($d)
  Avec-Monde $d { param($m, $c)
    [void](Update-Composants $c $tout); Ecrire-Partie $c 'Campagne/un.dsav' 'plus loin'; $saves = [IO.Path]::Combine($c.Etat, 'saves'); $parties = Get-Contenu $saves; $vrai = ${function:Update-EtatGere}
    & {
      function Update-EtatGere($Chemins, $VersionHd, $VersionMoteur) { if ($VersionMoteur -ceq '1.0') { throw 'disque plein' }; & $vrai $Chemins $VersionHd $VersionMoteur }
      $texte = ''; try { [void](Restore-Precedent $c) } catch { $texte = $_.Exception.Message }; Egal 'disque plein' $texte
    }
    Controle-Ensemble $c '2.0' 'h2'; Egal $parties (Get-Contenu $saves) 'parties'; [void](Restore-Precedent $c); Controle-Ensemble $c '1.0' 'h1'; Egal $parties (Get-Contenu $saves) 'parties'
  }
}
Test 'Mettre à jour et revenir : finissent d''abord ce qui avait été coupé' {
  param($d)
  Avec-Monde $d { param($m, $c)
    $vrai = ${function:Update-EtatGere}
    & { function Update-EtatGere { throw 'coupure' }; try { [void](Update-Composants $c $tout) } catch { } }
    Vrai ([IO.File]::Exists((Join-Sur $c.Racine 'mise-a-jour.json'))) 'journal gardé'; $m.S.Etat.Demandes.Clear()
    $r = Update-Composants $c $tout; Egal $false $r.relancer 'déjà fini'; Controle-Ensemble $c '2.0' 'h2'
    $parties = Get-Contenu ([IO.Path]::Combine($c.Etat, 'saves'))
    & { function Update-EtatGere { throw 'coupure' }; try { [void](Restore-Precedent $c) } catch { } }
    Refuse 'pas-de-precedent' { Restore-Precedent $c }; Controle-Ensemble $c '1.0' 'h1'; Egal $parties (Get-Contenu ([IO.Path]::Combine($c.Etat, 'saves')))
  }
}
Test 'Mettre à jour : le pack 4K suit, et un refus de Drive ne fait pas échouer le reste' {
  param($d)
  Avec-Monde $d { param($m, $c)
    $script:Appels = 0
    function Install-Pack4K($Chemins, $Demande) { $script:Appels++; Egal @('decors') $Demande.groupes; Egal '2.0' (Read-Json $Chemins.Versions).version; if ($script:Appels -eq 1) { Stop-Tache 'fichier-requis' 'Drive refuse.' } }
    Save-Etat4K $c @{ Groupes = @('decors'); Verifies = @{} }
    $r = Update-Composants $c ([pscustomobject]@{ composants = @('moteur', 'pack4k') }); Egal $true $r.relancer; Controle-Ensemble $c '2.0' 'h2'
    Egal 1 @(Lire-Suivi ([IO.Path]::Combine($d, 's.jsonl')) | Where-Object type -eq 'attention').Count
    $r = Update-Composants $c ([pscustomobject]@{ composants = @('pack4k') }); Egal $false $r.relancer; Egal 2 $script:Appels
  }
}
Test 'Sauvegardes : les dix dernières, et jamais de copie en double' {
  param($d)
  Avec-Monde $d { param($m, $c)
    foreach ($i in 1..12) { New-Dossier (Join-Sur $c.Sauvegardes ('2026-01-{0:00}_10-00-00' -f $i)) }; New-Dossier (Join-Sur $c.Sauvegardes 'à moi')
    $i = Read-Json $c.Installation; $i.precedent = @{ moteur = '0'; hd = 'h0'; sauvegarde = '2026-01-01_10-00-00' }; Write-Json $c.Installation $i
    $n = Save-Parties $c; $l = @(Get-Dossiers $c.Sauvegardes); Egal 12 $l.Count; Vrai ($l -ccontains $n -and $l -ccontains 'à moi' -and $l -ccontains '2026-01-01_10-00-00' -and $l -cnotcontains '2026-01-03_10-00-00' -and $l -ccontains '2026-01-04_10-00-00') "$l"
    Egal $n (Save-Parties $c); Ecrire-Partie $c 'Campagne/un.dsav' 'plus loin'; $n2 = Save-Parties $c; Vrai ($n2 -cne $n) 'nouvelle copie'
    Remove-DossierSur $c.Etat 'saves'; Egal $null (Save-Parties $c)
  }
}
Test 'Revenir : ancienne version, parties inchangées, et la copie d''avant la mise à jour indiquée' {
  param($d)
  Avec-Monde $d { param($m, $c)
    Refuse 'pas-de-precedent' { Restore-Precedent $c }
    [void](Update-Composants $c $tout); $avant = (Read-Json $c.Installation).precedent.sauvegarde
    Ecrire-Partie $c 'Campagne/un.dsav' 'partie 1, bien plus loin'; Ecrire-Partie $c 'Nouvelle/a.dsav' 'nouvelle'; $jouees = Get-Contenu ([IO.Path]::Combine($c.Etat, 'saves'))
    $r = Restore-Precedent $c; Egal $true $r.relancer; Controle-Ensemble $c '1.0' 'h1'; Egal $null (Read-Json $c.Installation).precedent
    Egal $jouees (Get-Contenu ([IO.Path]::Combine($c.Etat, 'saves'))) 'parties inchangées'; Egal 'partie 1' ([IO.File]::ReadAllText((Join-Sur $c.Sauvegardes "$avant/Campagne/un.dsav")))
    $t = @(Get-Infos $d)[-1]; Vrai ($t.StartsWith('Tes parties sont inchangées.') -and $t.EndsWith("sauvegardes\$avant.")) $t
    $l = @(Get-Dossiers $c.Sauvegardes); Egal 2 $l.Count; Egal 'partie 1, bien plus loin' ([IO.File]::ReadAllText((Join-Sur $c.Sauvegardes "$($l[1])/Campagne/un.dsav")))
    Vrai (![IO.Directory]::Exists((Join-Sur $c.Racine 'launcher.precedent'))) 'plus de précédent'
    # Et on peut remettre la nouvelle sans tout reprendre.
    $m.S.Etat.Demandes.Clear(); [void](Update-Composants $c $tout); Controle-Ensemble $c '2.0' 'h2'; Egal 0 @($m.S.Etat.Demandes | Where-Object { $_ -like '/hd.zip*' }).Count
  }
}
Test 'Revenir : sans copie d''avant la mise à jour, aucune n''est annoncée' {
  param($d)
  Avec-Monde $d { param($m, $c)
    [void](Update-Composants $c $tout); $avant = (Read-Json $c.Installation).precedent.sauvegarde; Ecrire-Partie $c 'Campagne/un.dsav' 'plus loin'; Remove-DossierSur $c.Sauvegardes $avant
    [void](Restore-Precedent $c); Egal 'Tes parties sont inchangées.' @(Get-Infos $d)[-1]; Egal 'plus loin' (Lire-Partie $c 'Campagne/un.dsav')
  }
}
Test 'Revenir : dix copies plus récentes ne chassent pas celle d''avant la mise à jour' {
  param($d)
  Avec-Monde $d { param($m, $c)
    [void](Update-Composants $c $tout); $avant = (Read-Json $c.Installation).precedent.sauvegarde
    foreach ($i in 1..12) { New-Dossier (Join-Sur $c.Sauvegardes ('2099-01-{0:00}_10-00-00' -f $i)) }
    [void](Restore-Precedent $c); Vrai (@(Get-Infos $d)[-1].EndsWith("sauvegardes\$avant.")) 'copie annoncée'; Vrai ([IO.Directory]::Exists((Join-Sur $c.Sauvegardes $avant))) 'copie gardée'
  }
}
Test 'Ménages : les dossiers provisoires de la lecture des disques restent' {
  param($d)
  Avec-Monde $d { param($m, $c)
    $noms = 'disques-copie.tmp', 'disques.tmp', 'disques'; foreach ($n in $noms) { Poser $c $n }
    [void](Update-Composants $c $tout); [void](Restore-Precedent $c); [void](Remove-Pack4K $c)
    foreach ($n in $noms) { Vrai ([IO.File]::Exists((Join-Sur $c.Racine "$n/complet"))) $n }
  }
}
Test 'Revenir : refusé si l''ancienne version n''est plus entière' {
  param($d)
  Avec-Monde $d { param($m, $c) [void](Update-Composants $c $tout); Remove-DossierSur $c.Hd 'h1'; Refuse 'precedent-incomplet' { Restore-Precedent $c }; Controle-Ensemble $c '2.0' 'h2' }
}

# ---- Coupures ----
# Chaque écriture sur le disque passe par une de ces fonctions. À la énième, le courant est coupé : elle s'arrête à mi-chemin et plus rien
# ne s'écrit, même dans les blocs catch et finally. Puis on rallume et on regarde.
function Couper-Partout([string]$Dossier, [scriptblock]$Preparer, [scriptblock]$Action, [scriptblock]$Apres) {
  $noms = 'Move-Dossier', 'Write-Atomique', 'Remove-DossierSur', 'Copy-Dossier', 'Install-Composant', 'Update-EtatGere', 'Remove-JournalMaj', 'Expand-Archive2', 'Receive-Fichier'
  for ($n = 1; $true; $n++) {
    if ($n -gt 200) { throw 'trop de coupures' }
    $script:Vues = @()
    $finie = & {
      Avec-Monde ([IO.Path]::Combine($Dossier, "c$n")) { param($m, $c)
        & $Preparer $m $c
        $saves = [IO.Path]::Combine($c.Etat, 'saves'); $parties = Get-Contenu $saves
        $script:Compte = 0; $script:Limite = $n; $script:Vrais = @{}
        foreach ($nom in $noms) { $script:Vrais[$nom] = (Get-Command $nom).ScriptBlock }
        function Couper([string]$Nom, $Arguments) {
          $script:Compte++; $script:Vues += $Nom
          if ($script:Compte -gt $script:Limite) { throw 'coupure' }
          if ($script:Compte -eq $script:Limite) {
            # À mi-chemin : ce qui n'est pas atomique laisse un reste.
            if ('Copy-Dossier', 'Expand-Archive2' -ccontains $Nom) { New-Dossier $Arguments[1]; [IO.File]::WriteAllText([IO.Path]::Combine($Arguments[1], 'morceau.txt'), '') }
            if ($Nom -ceq 'Update-EtatGere') { [IO.File]::WriteAllText([IO.Path]::Combine($Arguments[0].Etat, 'gere.txt'), 'moitié') }
            if ($Nom -ceq 'Remove-DossierSur') { $x = [IO.Path]::Combine($Arguments[0], $Arguments[1]); if ([IO.Directory]::Exists($x)) { foreach ($f in @([IO.Directory]::GetFiles($x))) { [IO.File]::Delete($f) } } }
            throw 'coupure'
          }
          & $script:Vrais[$Nom] @Arguments
        }
        function Move-Dossier { Couper 'Move-Dossier' $args }
        function Write-Atomique { Couper 'Write-Atomique' $args }
        function Remove-DossierSur { Couper 'Remove-DossierSur' $args }
        function Copy-Dossier { Couper 'Copy-Dossier' $args }
        function Install-Composant { Couper 'Install-Composant' $args }
        function Update-EtatGere { Couper 'Update-EtatGere' $args }
        function Remove-JournalMaj { Couper 'Remove-JournalMaj' $args }
        function Expand-Archive2 { Couper 'Expand-Archive2' $args }
        function Receive-Fichier { Couper 'Receive-Fichier' $args }
        try { [void](& $Action $c) } catch { if ("$_" -notlike '*coupure*') { throw } }
        $fini = $script:Compte -lt $script:Limite
        foreach ($nom in $noms) { Set-Item "function:$nom" $script:Vrais[$nom] }

        # Les parties ne bougent à aucun moment : ni à la coupure, ni à la reprise, ni à la fin.
        Egal $parties (Get-Contenu $saves) "coupure $n ($($script:Vues[-1])), parties"
        # L'installation désigne toujours des dossiers entiers, et un launcher entier est là ou à renommer (ce que fait le .cmd).
        $i = Read-Json $c.Installation
        foreach ($p in "moteur/$($i.versions.moteur)", "hd/$($i.versions.hd)") { Vrai ([IO.File]::Exists((Join-Sur $c.Racine "$p/complet"))) "coupure $n ($($script:Vues[-1])) : $p" }
        if (![IO.Directory]::Exists($c.Launcher)) { [IO.Directory]::Move($c.Launcher + '.nouveau', $c.Launcher) }
        foreach ($f in 'Tache.ps1', 'Fenetre.ps1', 'noyau/Commun.ps1', 'versions.json') { Vrai ([IO.File]::Exists((Join-Sur $c.Launcher $f))) "coupure $n : launcher/$f" }
        Resume-MiseAJour $c; Egal $parties (Get-Contenu $saves) "coupure $n, parties après la reprise"
        $i = Read-Json $c.Installation
        try { Controle-Ensemble $c $i.versions.moteur $i.versions.hd; & $Apres $m $c $i; Egal $parties (Get-Contenu $saves) 'parties à la fin' } catch { throw "coupure $n ($($script:Vues[-1])) : $_" }
        return $fini
      }
    }
    if ($finie) { return $n - 1 }
  }
}
Test 'Mise à jour coupée à chaque étape : le jeu démarre, puis la mise à jour se termine' {
  param($d)
  $script:Etats = @{}
  $n = Couper-Partout $d { } { param($c) Update-Composants $c $tout } { param($m, $c, $i)
    $script:Etats[$i.versions.moteur] = 1
    [void](Update-Composants $c $tout); Controle-Ensemble $c '2.0' 'h2'
    [void](Restore-Precedent $c); Controle-Ensemble $c '1.0' 'h1'
  }
  Vrai ($n -ge 15) "seulement $n coupures"; Egal 2 $script:Etats.Count 'les deux issues ont été vues'
}
Test 'Seconde mise à jour coupée à chaque étape : le retour reste possible' {
  param($d)
  $n = Couper-Partout $d { param($m, $c)
    # Une version d'avant existe déjà : son launcher.precedent doit survivre jusqu'à la bascule.
    foreach ($p in 'moteur/0.5', 'hd/h0') { Poser $c $p }
    Copy-Dossier $c.Launcher ($c.Launcher + '.precedent'); $f = $c.Launcher + '.precedent'; [IO.File]::WriteAllText([IO.Path]::Combine($f, 'Tache.ps1'), '0.5')
    $v = Read-Json ([IO.Path]::Combine($f, 'versions.json')); $v.version = '0.5'; $v.composants.moteur.version = '0.5'; $v.composants.hd.version = 'h0'; Write-Json ([IO.Path]::Combine($f, 'versions.json')) $v
    $i = Read-Json $c.Installation; $i.precedent = @{ moteur = '0.5'; hd = 'h0'; java = 'j1'; severed = 's1'; sauvegarde = $null }; Write-Json $c.Installation $i
  } { param($c) Update-Composants $c $tout } { param($m, $c, $i)
    $avant = $i.precedent; [void](Restore-Precedent $c); Controle-Ensemble $c $avant.moteur $avant.hd
  }
  Vrai ($n -ge 15) "seulement $n coupures"
}
Test 'Retour coupé à chaque étape : rien n''est perdu' {
  param($d)
  $n = Couper-Partout $d { param($m, $c) [void](Update-Composants $c $tout); Ecrire-Partie $c 'Campagne/un.dsav' 'récente' } { param($c) Restore-Precedent $c } { param($m, $c, $i)
    $toutes = @(Lire-Partie $c 'Campagne/un.dsav') + @(Get-ChildItem -LiteralPath $c.Sauvegardes -Recurse -File -Filter 'un.dsav' | ForEach-Object { [IO.File]::ReadAllText($_.FullName) })
    Vrai ($toutes -ccontains 'récente' -and $toutes -ccontains 'partie 1') 'les deux parties existent'
    if ($i.versions.moteur -ceq '2.0') { [void](Restore-Precedent $c) }
    Controle-Ensemble $c '1.0' 'h1'
  }
  Vrai ($n -ge 10) "seulement $n coupures"
}
Test 'Ménage des versions : un dossier ou un fichier du joueur reste, une vieille version part' {
  param($d)
  Avec-Monde $d { param($m, $c)
    # Un dossier à lui, une copie d'une de nos versions, et un fichier glissé dans une version qui va partir.
    foreach ($n in 'hd/Perso', 'java/mes trucs') { New-Dossier (Join-Sur $c.Racine $n); [IO.File]::WriteAllText((Join-Sur $c.Racine "$n/a.txt"), 'à moi') }
    Copy-Dossier (Join-Sur $c.Hd 'h1') (Join-Sur $c.Hd 'copie de h1'); [IO.File]::WriteAllText((Join-Sur $c.Moteur '1.0/note.txt'), 'à moi')
    # Une version quittée après un retour, et le reste d'une installation coupée : à nous, donc effacés.
    Poser $c 'moteur/0.7'; New-Dossier (Join-Sur $c.Hd 'h0.tmp'); Write-Pose (Join-Sur $c.Hd 'h0.tmp') 'hd' 'h0'
    # Posée avant que les versions portent leur nom : installation.json la connaît.
    [IO.File]::Delete((Join-Sur $c.Java 'j1/pose.json')); Poser $c 'severed/s0'; [IO.File]::Delete((Join-Sur $c.Racine 'severed/s0/pose.json'))
    $i = Read-Json $c.Installation; $i.precedent = @{ moteur = '0.7'; hd = 'h0'; java = 'j1'; severed = 's0'; sauvegarde = $null }; Write-Json $c.Installation $i
    [void](Update-Composants $c $tout); Controle-Ensemble $c '2.0' 'h2'
    Egal @('copie de h1', 'h1', 'h2', 'Perso') @(Get-Noms $c.Hd); Egal @('1.0', '2.0') @(Get-Noms $c.Moteur); Egal @('j1', 'mes trucs') @(Get-Noms $c.Java); Egal @('s1') @(Get-Noms (Join-Sur $c.Racine 'severed'))
    Egal 'à moi' ([IO.File]::ReadAllText((Join-Sur $c.Hd 'Perso/a.txt')))
    # Plus tard, la version 1.0 sort, mais elle contient sa note.
    $zip = New-ZipMoteur '3.0' 'h2'; $m.S.Etat.Fichiers['/moteur.zip'] = $zip; $m.Pub.version = '3.0'; $k = $m.Pub.composants.moteur; $k.version = '3.0'; $k.nom = 'moteur-3.0.zip'; $k.octets = $zip.Length; $k.sha256 = Get-ShaOctets $zip; Set-Publiees $m.S $m.Pub
    [void](Update-Composants $c $tout); Egal @('1.0', '2.0', '3.0') @(Get-Noms $c.Moteur); Egal @('copie de h1', 'h2', 'Perso') @(Get-Noms $c.Hd)
    Egal 1 @(Lire-Suivi ([IO.Path]::Combine($d, 's.jsonl')) | Where-Object { $_.type -eq 'attention' -and $_.texte.Contains('moteur/1.0') -and $_.texte.Contains('note.txt') }).Count
  }
}
Test 'Mettre à jour, revenir : un fichier du joueur dans un launcher à effacer arrête tout avant de commencer' {
  param($d)
  Avec-Monde $d { param($m, $c)
    foreach ($f in 'launcher.precedent/photo.bmp', 'launcher.nouveau/Mes jeux/a.txt') {
      $x = Join-Sur $c.Racine $f; New-Dossier ([IO.Path]::GetDirectoryName($x)); [IO.File]::WriteAllText($x, 'à moi')
      Refuse 'fichiers-a-toi' { Update-Composants $c $tout }; Controle-Ensemble $c '1.0' 'h1'; Egal 'à moi' ([IO.File]::ReadAllText($x)); Egal @('1.0') @(Get-Noms $c.Moteur)
      Remove-Item -LiteralPath (Join-Sur $c.Racine $f.Split('/')[0]) -Recurse
    }
    [void](Update-Composants $c $tout)
    # Revenir efface le launcher quitté.
    [IO.File]::WriteAllText((Join-Sur $c.Launcher 'photo.bmp'), 'à moi'); Refuse 'fichiers-a-toi' { Restore-Precedent $c }; Controle-Ensemble $c '2.0' 'h2'; [IO.File]::Delete((Join-Sur $c.Launcher 'photo.bmp'))
    [void](Restore-Precedent $c); Controle-Ensemble $c '1.0' 'h1'
  }
}
Test 'Revenir : une note ou une photo rangée dans le launcher reste, le cache de Python ne bloque rien' {
  param($d)
  Avec-Monde $d { param($m, $c)
    [void](Update-Composants $c $tout)
    foreach ($f in 'notes.txt', 'images/photo.jpg', 'noyau/a-moi.ps1', "brouillon.$('a' * 32).tmp") {
      $x = Join-Sur $c.Launcher $f; New-Dossier ([IO.Path]::GetDirectoryName($x)); [IO.File]::WriteAllText($x, 'à moi')
      $e = $null; try { [void](Restore-Precedent $c) } catch { $e = $_.Exception }
      Vrai ($e -and $e.Data['code'] -ceq 'fichiers-a-toi' -and $e.Message.Contains([IO.Path]::GetFileName($f))) "$f : $e"; Egal 'à moi' ([IO.File]::ReadAllText($x)); Controle-Ensemble $c '2.0' 'h2'
      [IO.File]::Delete($x)
    }
    # Laissé dans le launcher par l'amélioration des vidéos.
    $x = Join-Sur $c.Launcher 'cinematiques/__pycache__/nettoyer.cpython-312.pyc'; New-Dossier ([IO.Path]::GetDirectoryName($x)); [IO.File]::WriteAllText($x, 'x')
    [void](Restore-Precedent $c); Controle-Ensemble $c '1.0' 'h1'
  }
}
Test 'Mettre à jour : un fichier à nous, resté d''une écriture coupée, ne bloque pas la suite' {
  param($d)
  Avec-Monde $d { param($m, $c)
    $x = Join-Sur $c.Racine 'launcher.tmp'; Copy-Dossier $c.Launcher $x; [IO.File]::WriteAllText((Join-Sur $x "versions.json.$([Guid]::NewGuid().ToString('N')).tmp"), '{')
    [void](Update-Composants $c $tout); Controle-Ensemble $c '2.0' 'h2'
  }
}
Test 'Sauvegardes : ce que le joueur ajoute dans ce dossier reste' {
  param($d)
  Avec-Monde $d { param($m, $c)
    $s = $c.Sauvegardes; New-Dossier (Join-Sur $s 'en-cours'); [IO.File]::WriteAllText((Join-Sur $s 'en-cours/a.dsav'), 'à moi')
    # Nos copies, les plus vieilles : une intacte, une où il a ajouté une partie, une qu'il a faite lui-même.
    $une = Save-Parties $c; Ecrire-Partie $c 'Campagne/un.dsav' 'plus loin'; $deux = Save-Parties $c; Ecrire-Partie $c 'Campagne/un.dsav' 'encore plus loin'
    [IO.File]::WriteAllText((Join-Sur $s "$deux/ajoutee.dsav"), 'à moi'); New-Dossier (Join-Sur $s '2020-01-01_10-00-00'); [IO.File]::WriteAllText((Join-Sur $s '2020-01-01_10-00-00/a.dsav'), 'à moi')
    New-Dossier (Join-Sur $s '2020-01-01_10-00-00.tmp')
    foreach ($i in 1..10) { New-Dossier (Join-Sur $s ('2099-01-{0:00}_10-00-00' -f $i)) }
    $neuve = Save-Parties $c; $l = @(Get-Noms $s)
    # Une horloge déréglée ne doit pas faire effacer la copie qu'on vient de faire.
    foreach ($n in 'en-cours', $deux, '2020-01-01_10-00-00', $neuve) { Vrai ($l -ccontains $n) "$n gardé : $l" }
    foreach ($n in $une, '2020-01-01_10-00-00.tmp') { Vrai ($l -cnotcontains $n) "$n effacé : $l" }
  }
}
Test 'Mettre à jour, revenir : un lien dans etat/ est refusé avant de commencer' {
  param($d)
  Avec-Monde $d { param($m, $c)
    $sorte = if ([IO.Path]::DirectorySeparatorChar -eq '/') { 'SymbolicLink' } else { 'Junction' }; New-Dossier ([IO.Path]::Combine($d, 'loin')); $lien = [IO.Path]::Combine($c.Etat, 'lang')
    $poser = { [void](New-Item -ItemType $sorte -Path $lien -Value ([IO.Path]::Combine($d, 'loin'))) }
    & $poser; Refuse 'lien-refuse' { Update-Composants $c $tout }; Controle-Ensemble $c '1.0' 'h1'; Egal @('1.0') @(Get-Noms $c.Moteur); [IO.Directory]::Delete($lien)
    [void](Update-Composants $c $tout); & $poser; Refuse 'lien-refuse' { Restore-Precedent $c }; Controle-Ensemble $c '2.0' 'h2'; [IO.Directory]::Delete($lien)
  }
}
Test 'Bascule validée : un journal impossible à effacer ne fait plus revenir en arrière' {
  param($d)
  Avec-Monde $d { param($m, $c)
    $journal = Join-Sur $c.Racine 'mise-a-jour.json'
    & {
      function Remove-JournalMaj { throw (New-Object IO.IOException 'tenu par l''antivirus') }
      $r = Update-Composants $c $tout; Egal $true $r.relancer; Controle-Ensemble $c '2.0' 'h2'; Vrai ([IO.File]::Exists($journal)) 'journal resté'
      # Toujours tenu à la tâche suivante : rien ne bouge, et la tâche continue.
      Resume-MiseAJour $c; Controle-Ensemble $c '2.0' 'h2'
    }
    # Ce qui a changé depuis ne recule pas quand le ménage se fait enfin.
    $i = Read-Json $c.Installation; $i.versions.pack4k = '1816'; $i.precedent = $null; Write-Json $c.Installation $i; $avant = Get-Empreinte $c.Installation
    Resume-MiseAJour $c; Egal $false ([IO.File]::Exists($journal)); Egal $avant (Get-Empreinte $c.Installation) 'installation.json'; Controle-Ensemble $c '2.0' 'h2'
  }
}
Test 'Bascule validée : un vieux journal n''est jamais rejoué sur une version plus récente' {
  param($d)
  Avec-Monde $d { param($m, $c)
    & { function Remove-JournalMaj { throw 'tenu' }; [void](Update-Composants $c $tout) }
    Poser $c 'moteur/3.0'; $i = Read-Json $c.Installation; $i.versions.moteur = '3.0'; Write-Json $c.Installation $i
    Resume-MiseAJour $c; Egal '3.0' (Read-Json $c.Installation).versions.moteur; Egal $false ([IO.File]::Exists((Join-Sur $c.Racine 'mise-a-jour.json')))
  }
}
