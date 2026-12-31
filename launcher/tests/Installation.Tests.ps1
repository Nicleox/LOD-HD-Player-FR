. ([IO.Path]::Combine($PSScriptRoot, 'Faux.ps1'))

Test 'Installer : tout, puis de nouveau sans rien refaire' {
  param($d)
  . $script:SansAutres
  $r = New-FausseRacine $d; $c = $r.C; New-FauxJava "$d/faux/java.exe"; Set-Panne $d ''; Initialize-Suivi "$d/s.jsonl"
  function Get-CheminJava { return "$d/faux/java.exe" }
  $script:Lien = 0; function New-Raccourci { $script:Lien++ }
  New-Dossier "$($c.Etat)/saves"; [IO.File]::WriteAllText("$($c.Etat)/saves/a.dsav", 'partie')
  $e = Install-Tout $c @{ disques = @($r.Images); pack4k = $null; raccourci = $true }
  Egal $true $e.installe; Egal @('ReleaseExtraction', 'Controle') @(Get-Appels); Egal 1 $script:Lien
  Egal ([ordered]@{ moteur = '1.0'; hd = '0.3-beta'; java = '25.0+2'; severed = '3.0'; pack4k = $null }) (Read-Json $c.Installation).versions; Egal 'sces-03044-fr-v1' (Read-Json $c.Installation).disques
  # Le paquet : seulement ce qui sert.
  $hd = "$($c.Hd)/0.3-beta"
  Egal @('assets', 'lib', 'notices') @(Get-ChildItem -LiteralPath "$hd/runtime" | Sort-Object Name | ForEach-Object Name)
  Egal @('distribution-index.json', 'pose.json', 'runtime', 'state') @(Get-ChildItem -LiteralPath $hd | Sort-Object Name | ForEach-Object Name)
  Egal 'modele' ([IO.File]::ReadAllText("$hd/runtime/assets/b/mesh.bin")); Egal 'chester' ([IO.File]::ReadAllText("$hd/state/patches/replacements/chester.tim"))
  # L'état : fichiers gérés, textes français, sauvegarde intacte.
  foreach ($f in @('.hd-state-v1', 'sc-hd-m3-2b'), @('lang/core.fr.lang', 'fr'), @('gfx/intro.mp4', 'intro'), @('saves/a.dsav', 'partie')) { Egal $f[1] ([IO.File]::ReadAllText("$($c.Etat)/$($f[0])")) $f[0] }
  # Les disques : la marque des corrections, plus de dossier provisoire, archives effacées.
  Egal '1.0|0.3-beta' ([IO.File]::ReadAllText("$($c.Fichiers)/patches/moteur.txt")); Egal $false ([IO.Directory]::Exists("$($c.Racine)/disques.tmp")); Egal @('files') @(Get-ChildItem -LiteralPath $c.Disques | ForEach-Object Name)
  Egal 0 @(Get-ChildItem -LiteralPath $c.Telechargements).Count
  # Les arguments de l'extraction, disques dans l'ordre.
  $a = Get-Arguments 'ReleaseExtraction'; Vrai ($a -ccontains '-Dlod.discs=french') 'french'; Vrai ($a -ccontains "../moteur/1.0/lod-fr.jar$([IO.Path]::PathSeparator)../hd/0.3-beta/runtime/lib/*") 'classpath'
  Egal @(@("$($c.Racine)$([IO.Path]::DirectorySeparatorChar)disques.tmp") + $r.Images) @($a[-5..-1] | ForEach-Object { [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($_)) })
  # Le suivi.
  $s = Lire-Suivi "$d/s.jsonl"; Egal @('java', 'severed', 'hd', 'disques', 'etat', 'controle', 'raccourci') @($s | Where-Object type -eq 'etape' | ForEach-Object id); Egal @(1, 2, 3, 4, 5, 6, 7) @($s | Where-Object type -eq 'etape' | ForEach-Object n)
  $p = @($s | Where-Object { $_.type -eq 'progres' -and $_.id -eq 'disques' })[-1]; Egal 2 $p.fait 'patches et tmp ne comptent pas'; Egal 114279 $p.total; Egal 'elements' $p.unite
  Vrai (@($s | Where-Object { $_.type -eq 'info' -and $_.texte -cmatch '^Place nécessaire' }).Count -eq 1) 'place dite'
  # De nouveau, sans les disques : rien n'est refait.
  $e = Install-Tout $c @{ disques = @() }; Egal $true $e.installe; Egal 2 @(Get-Appels).Count
}
Test 'Installer : les disques sont contrôlés avant tout travail' {
  param($d)
  . $script:SansAutres
  $r = New-FausseRacine $d
  Refuse 'disques' { Install-Tout $r.C @{ disques = @($r.Images[0..2]) } }
  Egal $false ([IO.Directory]::Exists($r.C.Java))
}
Test 'Installer : lecture des disques en échec, puis reprise à cette étape' {
  param($d)
  . $script:SansAutres
  $r = New-FausseRacine $d; $c = $r.C; New-FauxJava "$d/faux/java.exe"; Initialize-Suivi "$d/s.jsonl"
  function Get-CheminJava { return "$d/faux/java.exe" }
  Set-Panne $d 'erreur'
  $x = $null; try { Install-Tout $c @{ disques = @($r.Images) } } catch { $x = $_.Exception }
  Egal 'extraction' $x.Data['code']; Vrai ($x.Message -cmatch 'édition française') $x.Message; Vrai ($x.Data['aide'] -cmatch 'Journal : .*disques-.*\.log') $x.Data['aide']
  Egal $false ([IO.Directory]::Exists("$($c.Racine)/disques.tmp")); Egal $false ([IO.File]::Exists($c.Installation)); Egal $false (Get-EtatInstallation $c).installe
  Set-Panne $d 'incomplet'; $x = $null; try { Install-Tout $c @{ disques = @($r.Images) } } catch { $x = $_.Exception }; Egal 'extraction' $x.Data['code']; Vrai ($x.Data['aide'].Contains('Reprends l''installation')) $x.Data['aide']; Egal $false ([IO.Directory]::Exists($c.Disques))
  # Les archives sont effacées et l'adresse ne répond pas : seule la reprise peut réussir.
  Set-Panne $d ''; Egal $true (Install-Tout $c @{ disques = @($r.Images) }).installe
}
Test 'Installer : annuler arrête Java et nettoie' {
  param($d)
  . $script:SansAutres
  $r = New-FausseRacine $d; New-FauxJava "$d/faux/java.exe"; Initialize-Suivi "$d/s.jsonl"; Set-Panne $d 'lent'
  function Get-CheminJava { return "$d/faux/java.exe" }
  $vu = $false; $t = [Diagnostics.Stopwatch]::StartNew(); try { Install-Tout $r.C @{ disques = @($r.Images) } } catch [OperationCanceledException] { $vu = $true }
  Vrai $vu 'annulé'; Vrai ($t.Elapsed.TotalSeconds -lt 30) 'sans attendre Java'
  Egal $null (Get-Process -Id ([int][IO.File]::ReadAllText("$env:FAUX_NOTES.pid")) -ErrorAction SilentlyContinue); Egal $false ([IO.Directory]::Exists("$($r.C.Racine)/disques.tmp"))
}
# Les images données au moteur, telles que le faux Java les a reçues.
function Get-ImagesRecues { (Get-Arguments 'ReleaseExtraction')[-4..-1] | ForEach-Object { [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($_)) } }

Test 'OneDrive : 4 images copiées, données au moteur, copie effacée, originaux intacts' {
  param($d)
  . $script:SansAutres
  . $script:DansOneDrive
  $r = New-FausseRacine $d; $c = $r.C; New-FauxJava "$d/faux/java.exe"; Set-Panne $d ''; Initialize-Suivi "$d/s.jsonl"
  $images = @(New-Images ([IO.Path]::Combine($d, 'OneDrive - Test'))); $avant = @($images | ForEach-Object { Get-Empreinte $_ })
  # Reste d'une coupure.
  New-Dossier "$($c.Racine)/disques-copie.tmp"; [IO.File]::WriteAllText("$($c.Racine)/disques-copie.tmp/copie-cd1.bin", 'reste')
  # Relevé juste avant l'appel du moteur, pendant que les copies existent.
  $script:Vues = @(); $script:Copies = "$($c.Racine)/disques-copie.tmp"
  function Get-CheminJava { $script:Vues += @(1..4 | ForEach-Object { $f = "$script:Copies/copie-cd$_.bin"; if ([IO.File]::Exists($f)) { Get-Empreinte $f } }); return "$d/faux/java.exe" }
  Egal $true (Install-Tout $c @{ disques = $images }).installe
  Egal $avant $script:Vues; Egal $avant @($images | ForEach-Object { Get-Empreinte $_ })
  Egal @(1..4 | ForEach-Object { [IO.Path]::Combine($c.Racine, 'disques-copie.tmp', "copie-cd$_.bin") }) @(Get-ImagesRecues)
  Egal $false ([IO.Directory]::Exists("$($c.Racine)/disques-copie.tmp"))
  $p = @(Lire-Suivi "$d/s.jsonl" | Where-Object { $_.type -eq 'progres' -and $_.id -eq 'disques' -and $_.unite -eq 'octets' })[-1]; Egal 188160 $p.fait; Egal 188160 $p.total
}
Test 'OneDrive : mélange, seules les images concernées sont copiées' {
  param($d)
  . $script:SansAutres
  . $script:DansOneDrive
  $r = New-FausseRacine $d; $c = $r.C; New-FauxJava "$d/faux/java.exe"; Set-Panne $d ''; Initialize-Suivi "$d/s.jsonl"
  function Get-CheminJava { return "$d/faux/java.exe" }
  $n = New-Image ([IO.Path]::Combine($d, 'OneDrive', 'x.bin')) 'SCES23044'
  Egal $true (Install-Tout $c @{ disques = @($r.Images[0], $r.Images[1], $n, $r.Images[3]) }).installe
  Egal @($r.Images[0], $r.Images[1], [IO.Path]::Combine($c.Racine, 'disques-copie.tmp', 'copie-cd3.bin'), $r.Images[3]) @(Get-ImagesRecues)
}
Test 'OneDrive : moteur en échec, lecture coupée, copie abîmée, annulation : expliqué et nettoyé' {
  param($d)
  . $script:SansAutres
  . $script:DansOneDrive
  $r = New-FausseRacine $d; $c = $r.C; New-FauxJava "$d/faux/java.exe"; Set-Panne $d 'erreur'; Initialize-Suivi "$d/s.jsonl"
  function Get-CheminJava { return "$d/faux/java.exe" }
  $images = @(New-Images ([IO.Path]::Combine($d, 'OneDrive'))); $vrai = ${function:Read-Bloc}
  $propre = { foreach ($n in 'disques-copie.tmp', 'disques.tmp', 'disques') { Egal $false ([IO.Directory]::Exists("$($c.Racine)/$n")) $n }; Egal 4 @($images | Where-Object { [IO.File]::Exists($_) }).Count }
  Refuse 'extraction' { Install-Tout $c @{ disques = $images } }; & $propre; $appels = @(Get-Appels).Count
  function Read-Bloc { throw (New-Object IO.IOException('réseau')) }
  $x = $null; try { Install-Tout $c @{ disques = $images } } catch { $x = $_.Exception }; Egal 'disque-copie' $x.Data['code']; Vrai ($x.Message -cmatch 'disque 1.*cd1\.bin') $x.Message; Vrai ($x.Data['aide'] -cmatch 'Ouvre OneDrive') $x.Data['aide']; & $propre
  # Un secteur de trop, puis une description effacée.
  function Read-Bloc($Flux, $Tampon) { $n = & $vrai $Flux $Tampon; if ($n) { $n + 2352 } else { 0 } }; Refuse 'disque-copie' { Install-Tout $c @{ disques = $images } }; & $propre
  function Read-Bloc($Flux, $Tampon) { $n = & $vrai $Flux $Tampon; [Array]::Clear($Tampon, 0, $Tampon.Length); $n }; Refuse 'disque-copie' { Install-Tout $c @{ disques = $images } }; & $propre
  $script:Lus = 0; function Read-Bloc($Flux, $Tampon) { $script:Lus++; if ($script:Lus -eq 3) { [IO.File]::WriteAllText($env:FAUX_ANNULER, '') }; & $vrai $Flux $Tampon }
  $vu = $false; try { Install-Tout $c @{ disques = $images } } catch [OperationCanceledException] { $vu = $true }; Vrai $vu 'annulé'; Egal 3 $script:Lus; & $propre
  Egal $appels @(Get-Appels).Count 'moteur jamais appelé après une mauvaise copie'
}
Test 'OneDrive : la place compte les copies, et seulement elles' {
  param($d)
  . $script:SansAutres
  . $script:DansOneDrive
  $r = New-FausseRacine $d; $c = $r.C; $script:Demandes = @()
  function Assert-Espace($Chemin, $Octets) { $script:Demandes += $Octets; Stop-Tache 'espace' 'x' }
  $loin = @(New-Images ([IO.Path]::Combine($d, 'OneDrive')))
  foreach ($i in $r.Images, $loin, @($r.Images[0], $loin[1], $r.Images[2], $r.Images[3])) { Refuse 'espace' { Install-Tout $c @{ disques = $i } } }
  Egal 188160 ($script:Demandes[1] - $script:Demandes[0]); Egal 47040 ($script:Demandes[2] - $script:Demandes[0]); Egal $false ([IO.Directory]::Exists("$($c.Racine)/disques-copie.tmp"))
}
Test 'OneDrive : une attente de lecture voit l''annulation' {
  param($d)
  Initialize-Suivi "$d/s.jsonl"; [IO.File]::WriteAllText("$d/s.jsonl.annuler", '')
  $lu = New-Object IO.MemoryStream(, (New-Object byte[] 4)); $vu = $false; try { [void](Read-Bloc $lu (New-Object byte[] 4)) } catch [OperationCanceledException] { $vu = $true }; Vrai $vu 'avant de lire'; Egal 0 $lu.Position
  $attente = New-Object 'Threading.Tasks.TaskCompletionSource[int]'
  # L'annulation arrive pendant une lecture qui ne finit pas.
  [IO.File]::Delete("$d/s.jsonl.annuler"); $flux = New-Object PSObject; $flux | Add-Member ScriptMethod ReadAsync { [IO.File]::WriteAllText("$d/s.jsonl.annuler", ''); return $attente.Task }
  $vu = $false; try { [void](Read-Bloc $flux (New-Object byte[] 4)) } catch [OperationCanceledException] { $vu = $true }; Vrai $vu 'annulé'
}
Test 'Racine : dans OneDrive, l''installation reste refusée' {
  param($d)
  . $script:DansOneDrive
  $r = New-FausseRacine ([IO.Path]::Combine($d, 'OneDrive')); Refuse 'racine-lien' { Install-Tout $r.C @{ disques = @($r.Images) } }
}
Test 'Installer : le contrôle final refusé n''inscrit rien' {
  param($d)
  . $script:SansAutres
  $r = New-FausseRacine $d; New-FauxJava "$d/faux/java.exe"; Set-Panne $d 'refus'; Initialize-Suivi "$d/s.jsonl"
  function Get-CheminJava { return "$d/faux/java.exe" }
  $x = $null; try { Install-Tout $r.C @{ disques = @($r.Images) } } catch { $x = $_.Exception }; Egal 'controle' $x.Data['code']
  # « Vérifier et réparer » n'est pas accessible tant que rien n'est installé.
  Vrai ($x.Data['aide'].Contains('Reprends l''installation') -and $x.Data['aide'] -cnotmatch 'Vérifier et réparer|Missing') $x.Data['aide']; Egal $false ([IO.File]::Exists($r.C.Installation))
}
Test 'Installer : pas assez de place, chemin trop long, lien' {
  param($d)
  . $script:SansAutres
  $r = New-FausseRacine $d; $script:Demande = 0
  function Assert-Espace($Chemin, $Octets) { $script:Demande = $Octets; Stop-Tache 'espace' 'x' }
  Refuse 'espace' { Install-Tout $r.C @{ disques = @($r.Images) } }; Vrai ($script:Demande -gt 4500000000) "$script:Demande"; Egal $false ([IO.Directory]::Exists($r.C.Java))
  Refuse 'chemin-long' { Install-Tout (Get-Chemins ("$d/" + 'a' * 150)) $null }
  function Get-AttributsFichier { return 0x410 }; Refuse 'racine-lien' { Install-Tout $r.C @{ disques = @($r.Images) } }
}
Test 'Place : moins ce qui est déjà là, plus le pack choisi' {
  param($d)
  . $script:SansAutres
  $r = New-FausseRacine $d; $v = Get-VersionsLivrees $r.C; $tout = Get-EspaceNecessaire $r.C $v @{}
  function Get-EspacePack4K($Chemins, $Demande) { return 1000 * @($Demande.groupes).Count }
  Egal 2000 ((Get-EspaceNecessaire $r.C $v @{ pack4k = @{ choisi = $true; groupes = @('boss', 'titre') } }) - $tout); Egal $tout (Get-EspaceNecessaire $r.C $v @{ pack4k = @{ choisi = $false; groupes = @('boss') } })
  [IO.File]::Delete("$($r.C.Telechargements)/hd.zip"); Egal ([long]$v.hd.octets) ((Get-EspaceNecessaire $r.C $v @{}) - $tout)
  New-Dossier $r.C.Fichiers; [IO.File]::WriteAllText("$($r.C.Fichiers)/version", '5'); [IO.File]::WriteAllText("$($r.C.Fichiers)/disc-region", 'sces-03044-fr-v1')
  Vrai ((Get-EspaceNecessaire $r.C $v @{}) -lt 100000) 'disques déjà lus'
}
Test 'Place annoncée par l''état : la même que celle demandée à l''installation' {
  param($d)
  . $script:SansAutres
  $c = (New-FausseRacine $d).C; $v = Get-VersionsLivrees $c
  Egal (Get-EspaceNecessaire $c $v $null) (Get-EtatInstallation $c).place.base
  New-Dossier $c.Fichiers; [IO.File]::WriteAllText("$($c.Fichiers)/version", '5'); [IO.File]::WriteAllText("$($c.Fichiers)/disc-region", 'sces-03044-fr-v1')
  Egal (Get-EspaceNecessaire $c $v $null) (Get-EtatInstallation $c).place.base; Vrai ((Get-EtatInstallation $c).place.base -lt 4500000000) 'disques déjà lus'
  function Get-EspacePack4K($Chemins, $Demande) { return 1000 * @($Demande.groupes).Count }; Egal 12000 (Get-EtatInstallation $c).place.pack4k 'le pack entier'
  function Get-EspacePack4K { throw 'illisible' }; [IO.File]::Delete($c.Versions); $e = Get-EtatInstallation $c; Egal $null $e.place.base; Egal $null $e.place.pack4k
}
Test 'Installer : le pack 4K reçoit sa demande et règle les groupes' {
  param($d)
  . $script:SansAutres
  $r = New-FausseRacine $d; New-FauxJava "$d/faux/java.exe"; Set-Panne $d ''; Initialize-Suivi "$d/s.jsonl"
  function Get-CheminJava { return "$d/faux/java.exe" }
  function Get-EspacePack4K { return 0 }
  $script:Pack = $null; function Install-Pack4K($Chemins, $Demande) { Vrai (Read-Json $Chemins.Installation).disques 'jeu déjà jouable'; $script:Pack = $Demande }
  $e = Install-Tout $r.C @{ disques = @($r.Images); pack4k = @{ choisi = $true; archive = 'p.zip'; groupes = @('boss') } }
  Egal 'p.zip' $script:Pack.archive; Egal @('boss') $e.reglages.pack4k.groupes
}
Test 'Paquet HD : contenu abîmé, fichier local inconnu ou format inconnu refusés, rien de laissé' {
  param($d)
  . $script:SansAutres
  $r = New-FausseRacine $d; $c = $r.C; $z = "$($c.Telechargements)/p.zip"
  New-PaquetHd $z @{} @{ 'modele' = 'mOdele' }; Refuse 'archive' { Install-Composant $c 'hd' (New-Composant $z '9') }; [IO.File]::Delete($z)
  New-PaquetHd $z @{ 'runtime/../../x' = 'x' }; Install-Composant $c 'hd' (New-Composant $z '8')
  New-PaquetHd $z @{ 'state/../../x' = 'x' }; Refuse 'chemin-refuse' { Install-Composant $c 'hd' (New-Composant $z '9') }; [IO.File]::Delete($z)
  New-Zip $z @{ 'distribution-index.json' = '{"schema":"autre","files":[]}' }; Refuse 'paquet-hd' { Install-Composant $c 'hd' (New-Composant $z '9') }
  Egal @('8') @(Get-ChildItem -LiteralPath $c.Hd | ForEach-Object Name)
  Refuse 'paquet-hd' { Read-IndexHd ('{"schema":"sc-hd-content-addressed-v1","files":[{"path":"state/x","kind":"local","bytes":1,"sha256":"' + 'a' * 64 + '"}]}') }
}
Test 'Composants : moteur depuis l''archive publiée, gardée pour le launcher' {
  param($d)
  . $script:SansAutres
  $c = (New-FausseRacine $d).C; $z = "$($c.Telechargements)/m.zip"
  New-Zip $z ([ordered]@{ 'LOD-FR/launcher/Tache.ps1' = 'non'; 'LOD-FR/moteur/2.0/lod-fr.jar' = 'neuf'; 'LOD-FR/moteur/2.0/lang/core.fr.lang' = 'fr2' })
  Install-Composant $c 'moteur' (New-Composant $z '2.0')
  Egal @('empreintes.json', 'lang', 'lod-fr.jar', 'pose.json') @(Get-ChildItem -LiteralPath "$($c.Moteur)/2.0" | Sort-Object Name | ForEach-Object Name); Egal $true ([IO.File]::Exists($z)); Egal $false ([IO.File]::Exists($c.Installation))
  Refuse 'archive' { Install-Composant $c 'moteur' (New-Composant $z '3.0') }; Egal $false ([IO.Directory]::Exists("$($c.Moteur)/3.0"))
  Refuse 'moteur-absent' { Install-Composant $c 'moteur' @{ version = '4.0'; nom = 'x' } }; Refuse 'version' { Install-Composant $c 'java' @{ version = '../x' } }; Refuse 'composant' { Install-Composant $c 'autre' @{ version = '1' } }
}
Test 'État géré : nouvelle version, anciens correctifs retirés, le reste intact' {
  param($d)
  . $script:SansAutres
  $c = (New-FausseRacine $d).C; $v = Get-VersionsLivrees $c; $z = "$($c.Telechargements)/n.zip"
  New-PaquetHd $z @{ 'state/patches/vieux.diff' = 'vieux'; 'state/patches/change.diff' = 'vieux' }; Install-Composant $c 'hd' (New-Composant $z '0.1'); Update-EtatGere $c '0.1' '1.0'
  Egal 'vieux' ([IO.File]::ReadAllText("$($c.Etat)/patches/vieux.diff"))
  [IO.File]::WriteAllText("$($c.Etat)/patches/change.diff", 'à moi'); [IO.File]::WriteAllText("$($c.Etat)/config.dcnf", 'reglages'); [IO.File]::WriteAllText("$($c.Etat)/lang/fan.fr.lang", 'fan'); [IO.File]::WriteAllText("$($c.Etat)/log4j2.xml", 'abîmé')
  New-Dossier "$($c.Etat)/videos"; [IO.File]::WriteAllText("$($c.Etat)/videos/v.mp4", 'v')
  Install-Composant $c 'hd' $v.hd; Update-EtatGere $c '0.3-beta' '1.0'
  Egal $false ([IO.File]::Exists("$($c.Etat)/patches/vieux.diff"))
  # Un texte français de la version d'avant part, celui du joueur reste, même s'il a le même genre de nom.
  foreach ($n in '0.9', 'Perso') { New-Dossier "$($c.Moteur)/$n/lang"; foreach ($f in 'lod-fr.jar', 'lang/core.fr.lang', 'lang/vieux.fr.lang', 'lang/touche.fr.lang') { [IO.File]::WriteAllText("$($c.Moteur)/$n/$f", 'v') } }
  Write-Empreintes "$($c.Moteur)/0.9"; [IO.File]::WriteAllText("$($c.Moteur)/Perso/lang/fan.fr.lang", 'fan'); Update-EtatGere $c '0.3-beta' '0.9'; Egal 'v' ([IO.File]::ReadAllText("$($c.Etat)/lang/vieux.fr.lang")); [IO.File]::WriteAllText("$($c.Etat)/lang/touche.fr.lang", 'à moi')
  Update-EtatGere $c '0.3-beta' '1.0'; Egal $false ([IO.File]::Exists("$($c.Etat)/lang/vieux.fr.lang"))
  foreach ($f in @('lang/fan.fr.lang', 'fan'), @('lang/touche.fr.lang', 'à moi'), @('lang/core.fr.lang', 'fr'), @('patches/change.diff', 'à moi'), @('config.dcnf', 'reglages'), @('videos/v.mp4', 'v'), @('log4j2.xml', '<x/>')) { Egal $f[1] ([IO.File]::ReadAllText("$($c.Etat)/$($f[0])")) $f[0] }
}
Test 'Vérifier et réparer : modèles, Java, état, moteur, disques' {
  param($d)
  . $script:SansAutres
  $r = New-FausseRacine $d; $c = $r.C; New-FauxJava "$d/faux/java.exe"; Set-Panne $d ''; Initialize-Suivi "$d/s.jsonl"
  function Get-CheminJava { return "$d/faux/java.exe" }
  Refuse 'pas-installe' { Test-Installation $c $null }
  foreach ($n in 'java', 'hd') { [IO.File]::Copy("$($c.Telechargements)/$n.zip", "$d/$n.zip") }
  [void](Install-Tout $c @{ disques = @($r.Images) })
  $x = Test-Installation $c $null; Egal @() $x.problemes; Egal @() $x.repares; Egal 'native' (Get-Arguments 'Controle')[-2]
  $mesh = "$($c.Hd)/0.3-beta/runtime/assets/a/mesh.bin"
  [IO.File]::WriteAllText($mesh, 'mOdele'); [IO.File]::Delete("$($c.Java)/25.0+2/release"); [IO.File]::WriteAllText("$($c.Etat)/gfx/ui/ui.png", 'xx')
  $x = Test-Installation $c @{ reparer = $false }; Egal 2 $x.problemes.Count; Egal @() $x.repares; Egal 'mOdele' ([IO.File]::ReadAllText($mesh)); Vrai (($x.problemes -join '') -cmatch 'runtime/assets/a/mesh\.bin') 'fichier nommé'
  foreach ($n in 'java', 'hd') { [IO.File]::Copy("$d/$n.zip", "$($c.Telechargements)/$n.zip") }
  $x = Test-Installation $c @{ reparer = $true }; Egal 3 $x.problemes.Count; Egal 3 $x.repares.Count; Egal 'modele' ([IO.File]::ReadAllText($mesh)); Egal 'ui' ([IO.File]::ReadAllText("$($c.Etat)/gfx/ui/ui.png"))
  Egal @() (Test-Installation $c $null).problemes; Egal @('0.3-beta') @(Get-ChildItem -LiteralPath $c.Hd | ForEach-Object Name)
  # Le moteur livré n'a pas d'adresse : on dit quoi faire.
  [IO.File]::WriteAllText("$($c.Moteur)/1.0/lod-fr.jar", 'abîmé'); $x = Test-Installation $c @{ reparer = $true }; Vrai (($x.problemes -join '') -cmatch "décompresse de nouveau l'archive") ($x.problemes -join '|'); Egal @() $x.repares
  [IO.File]::WriteAllText("$($c.Moteur)/1.0/lod-fr.jar", 'moteur')
  # Un refus du moteur sans rapport avec les disques ne les efface pas.
  Set-Panne $d 'refus'; $x = Test-Installation $c @{ reparer = $true }; Vrai ($x.problemes[0] -cmatch 'refuse de démarrer') $x.problemes[0]; Egal $true (Test-DonneesDisques $c)
  Set-Panne $d 'disques'; $x = Test-Installation $c @{ reparer = $false }; Egal 1 $x.problemes.Count; Egal $true (Test-DonneesDisques $c)
  $x = Test-Installation $c @{ reparer = $true }; Egal $false ([IO.Directory]::Exists($c.Disques)); Egal $null (Read-Json $c.Installation).disques; Egal $false (Get-EtatInstallation $c).installe
  Set-Panne $d ''; Egal $true (Install-Tout $c @{ disques = @($r.Images) }).installe
}
Test 'Installer : un fichier du joueur dans disques/ arrête tout, sans rien effacer' {
  param($d)
  . $script:SansAutres
  $r = New-FausseRacine $d; $c = $r.C; New-FauxJava "$d/faux/java.exe"; Set-Panne $d ''; Initialize-Suivi "$d/s.jsonl"
  function Get-CheminJava { return "$d/faux/java.exe" }
  foreach ($f in 'disques/CD1.bin', 'disques/files/CD1.bin', 'disques.tmp/CD1.bin', 'disques-copie.tmp/CD1.bin', 'disques/Mes jeux/a.txt', 'disques/files/notes.txt', 'disques/files/Mes jeux/a.txt') {
    $x = "$($c.Racine)/$f"; New-Dossier ([IO.Path]::GetDirectoryName($x)); [IO.File]::WriteAllText($x, 'à moi')
    $e = $null; try { [void](Install-Tout $c @{ disques = @($r.Images) }) } catch { $e = $_.Exception }
    Egal 'fichiers-a-toi' $e.Data['code'] $f; Egal 'à moi' ([IO.File]::ReadAllText($x)) $f; Vrai ($e.Message.Contains($(if ($f -cmatch 'Mes jeux') { 'Mes jeux' } else { $f.Split('/')[-1] }))) $e.Message
    Egal 0 @(Get-Appels).Count 'avant de lire les disques'
    Remove-Item -LiteralPath "$($c.Racine)/$($f.Split('/')[0])" -Recurse
  }
  # Ce que Windows pose tout seul ne bloque pas, ni les restes d'une coupure.
  New-Dossier "$($c.Disques)/files/SECT"; [IO.File]::WriteAllText("$($c.Disques)/desktop.ini", ''); New-Dossier "$($c.Racine)/disques.tmp/isos"; [IO.File]::WriteAllText("$($c.Racine)/disques.tmp/.setup-extraction-v1", ''); [IO.File]::WriteAllText("$($c.Racine)/disques.tmp/debug.log", '')
  Egal $true (Install-Tout $c @{ disques = @($r.Images) }).installe
  foreach ($x in [IO.Directory]::GetDirectories($c.Racine, 'disques.avant-*')) { Egal $true ([IO.File]::Exists("$x/desktop.ini")) 'mis de côté, même presque vide'; [IO.Directory]::Delete($x, $true) }
  # Réparer remplace aussi disques/.
  [IO.File]::WriteAllText("$($c.Disques)/CD1.bin", 'à moi'); Set-Panne $d 'disques'
  Refuse 'fichiers-a-toi' { Test-Installation $c @{ reparer = $true } }; Egal 'à moi' ([IO.File]::ReadAllText("$($c.Disques)/CD1.bin")); Egal $true (Test-DonneesDisques $c)
  [IO.File]::Delete("$($c.Disques)/CD1.bin")
  # Plus bas, on ne peut pas reconnaître ses fichiers : les anciennes données sont mises de côté, entières.
  foreach ($f in 'STR/VERSION', 'SECT/patches/ma video.IKI') { New-Dossier ([IO.Path]::GetDirectoryName("$($c.Fichiers)/$f")); [IO.File]::WriteAllText("$($c.Fichiers)/$f", 'à moi') }
  $x = Test-Installation $c @{ reparer = $true }; Egal $false ([IO.Directory]::Exists($c.Disques))
  $cote = @([IO.Directory]::GetDirectories($c.Racine, 'disques.avant-*')); Egal 1 $cote.Count; Vrai (($x.problemes -join '').Contains([IO.Path]::GetFileName($cote[0]))) 'dossier annoncé'
  foreach ($f in 'STR/VERSION', 'SECT/patches/ma video.IKI') { Egal 'à moi' ([IO.File]::ReadAllText("$($cote[0])/files/$f")) $f }
  # Des données d'une autre version, remplacées par une nouvelle lecture : pareil.
  Set-Panne $d ''; New-Dossier "$($c.Fichiers)/STR"; [IO.File]::WriteAllText("$($c.Fichiers)/STR/a.IKI", 'à moi'); Egal $true (Install-Tout $c @{ disques = @($r.Images) }).installe
  $cote = @([IO.Directory]::GetDirectories($c.Racine, 'disques.avant-*')); Egal 2 $cote.Count; Egal 1 @($cote | Where-Object { [IO.File]::Exists("$_/files/STR/a.IKI") }).Count
}
Test 'Composants : ce que le joueur a mis dans une version à remplacer reste' {
  param($d)
  . $script:SansAutres
  $c = (New-FausseRacine $d).C; $v = Get-VersionsLivrees $c; [IO.File]::Copy("$($c.Telechargements)/java.zip", "$d/java.zip")
  $remettre = { [IO.File]::Copy("$d/java.zip", "$($c.Telechargements)/java.zip", $true) }
  Install-Composant $c 'java' $v.java; Egal '25.0+2' (Read-Json "$($c.Java)/25.0+2/pose.json").version
  [IO.File]::WriteAllText("$($c.Java)/25.0+2/bin/CD1.bin", 'à moi'); & $remettre
  $e = $null; try { Install-Composant $c 'java' $v.java -Remplacer } catch { $e = $_.Exception }
  Egal 'fichiers-a-toi' (Get-Champ $e 'Data')['code']; Vrai ($e.Message.Contains('bin/CD1.bin')) $e.Message; Egal @('25.0+2') @(Get-ChildItem -LiteralPath $c.Java | ForEach-Object Name)
  [IO.File]::Delete("$($c.Java)/25.0+2/bin/CD1.bin"); & $remettre; Install-Composant $c 'java' $v.java -Remplacer
  # Un reste de coupure est à nous et part. Un dossier du même nom, sans notre marque, non.
  New-Dossier "$($c.Java)/25.0+2.tmp"; [IO.File]::WriteAllText("$($c.Java)/25.0+2.tmp/a.txt", 'à moi'); & $remettre
  Refuse 'fichiers-a-toi' { Install-Composant $c 'java' $v.java -Remplacer }; Egal 'à moi' ([IO.File]::ReadAllText("$($c.Java)/25.0+2.tmp/a.txt"))
  Write-Pose "$($c.Java)/25.0+2.tmp" 'java' '25.0+2'; Install-Composant $c 'java' $v.java -Remplacer; Egal @('25.0+2') @(Get-ChildItem -LiteralPath $c.Java | ForEach-Object Name)
}
Test 'Paquet HD : une liste coupée par une panne de courant ne bloque pas la reprise' {
  param($d)
  . $script:SansAutres
  $c = (New-FausseRacine $d).C; $v = Get-VersionsLivrees $c; $x = Join-Sur $c.Racine "hd/$($v.hd.version).tmp"
  Write-Pose $x 'hd' $v.hd.version; New-Dossier (Join-Sur $x 'state/lang'); [IO.File]::WriteAllText((Join-Sur $x 'state/lang/a.lang'), 'x'); [IO.File]::WriteAllText((Join-Sur $x 'distribution-index.json'), '{"schema":"sc-hd-cont')
  Install-Composant $c 'hd' $v.hd; Egal $true (Test-Composant $c 'hd' $v.hd.version); Egal $false ([IO.Directory]::Exists($x))
  # Coupée encore plus tôt, pendant la toute première écriture.
  $provisoire = "pose.json.$([Guid]::NewGuid().ToString('N')).tmp"; New-Dossier $x; [IO.File]::WriteAllText((Join-Sur $x $provisoire), '{'); Remove-Version $c 'hd' "$($v.hd.version).tmp"; Egal $false ([IO.Directory]::Exists($x))
  # Sans notre marque, le même dossier n'est pas à nous. Un dossier qui porte le nom de notre fichier provisoire non plus.
  New-Dossier (Join-Sur $x $provisoire); [IO.File]::WriteAllText((Join-Sur $x "$provisoire/a.txt"), 'à moi'); Refuse 'fichiers-a-toi' { Remove-Version $c 'hd' "$($v.hd.version).tmp" }; [IO.Directory]::Delete($x, $true)
  New-Dossier $x; [IO.File]::WriteAllText((Join-Sur $x 'distribution-index.json'), '{'); [IO.File]::WriteAllText((Join-Sur $x 'a.txt'), 'à moi')
  Refuse 'fichiers-a-toi' { Remove-Version $c 'hd' "$($v.hd.version).tmp" }; Egal 'à moi' ([IO.File]::ReadAllText((Join-Sur $x 'a.txt')))
}
Test 'État géré : un lien n''importe où sur le chemin est refusé avant d''écrire ou d''effacer' {
  param($d)
  . $script:SansAutres
  $c = (New-FausseRacine $d).C; $v = Get-VersionsLivrees $c; Install-Composant $c 'hd' $v.hd; Update-EtatGere $c '0.3-beta' '1.0'
  $sorte = if ([IO.Path]::DirectorySeparatorChar -eq '/') { 'SymbolicLink' } else { 'Junction' }; $loin = [IO.Path]::Combine($d, 'Traductions')
  foreach ($n in 'etat/lang', 'etat', 'etat/patches') {
    New-Dossier "$loin/lang"; foreach ($f in 'fan.fr.lang', 'core.fr.lang', 'lang/fan.fr.lang', 'lang/core.fr.lang') { [IO.File]::WriteAllText("$loin/$f", 'à moi') }
    $lien = [IO.Path]::Combine($c.Racine, $n.Replace('/', [IO.Path]::DirectorySeparatorChar)); Remove-Item -LiteralPath $lien -Recurse -Force; [void](New-Item -ItemType $sorte -Path $lien -Value $loin)
    try { Refuse 'lien-refuse' { Update-EtatGere $c '0.3-beta' '1.0' } } finally { [IO.Directory]::Delete($lien) }
    Egal 4 @(Get-ChildItem -LiteralPath $loin -Recurse -File).Count $n; foreach ($f in 'fan.fr.lang', 'core.fr.lang', 'lang/fan.fr.lang', 'lang/core.fr.lang') { Egal 'à moi' ([IO.File]::ReadAllText("$loin/$f")) "$n $f" }
    Update-EtatGere $c '0.3-beta' '1.0'
  }
}
