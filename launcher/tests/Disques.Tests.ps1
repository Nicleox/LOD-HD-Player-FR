. ([IO.Path]::Combine($PSScriptRoot, 'Faux.ps1'))

Test 'Disques : reconnus par leur contenu, .bin ou .img, quel que soit le nom' {
  param($d)
  $n = 0
  foreach ($v in 'SCES03044', 'SCES13044', 'SCES23044', 'SCES33044') {
    $n++; $x = Get-Disque (New-Image "$d/nom trompeur CD$(5 - $n).img" $v)
    Egal $n $x.numero; Egal $v $x.volume; Egal $null $x.texte
  }
}
Test 'Disques : chaque refus dit pourquoi' {
  param($d)
  $cas = @(
    @((New-Image "$d/us.bin" 'SCUS94584'), 'disque 2 de la version américaine.*SCES13044'), @((New-Image "$d/uk.bin" 'SCES33043'), 'disque 4 de la version anglaise'),
    @((New-Image "$d/de.bin" 'SCES03045'), 'allemande'), @((New-Image "$d/it.bin" 'SCES03046'), 'italienne'), @((New-Image "$d/es.bin" 'SCES03047'), 'espagnole'),
    @((New-Image "$d/jp.bin" 'SCPS10121'), 'disque 3 de la version japonaise'), @((New-Image "$d/hk.bin" 'SCPS45461'), 'asiatique'),
    @((New-Image "$d/autre.bin" 'SLES00001'), 'autre jeu PlayStation \(SLES00001\)'), @((New-Image "$d/pc.bin" 'X' -Systeme 'WIN'), "pas d'un jeu PlayStation"),
    @((New-Image "$d/a.iso" 'SCES03044' 2048 0), 'disque 1.*2048 octets.*BIN/CUE'), @((New-Image "$d/b.bin" 'SCES03044' 2336 8), '2336 octets'),
    @((New-Image "$d/m1.bin" 'SCES03044' 2352 16), "pas celui d'un disque PlayStation"), @((New-Image "$d/coupe.bin" 'SCES23044' -Annonces 21), 'disque 3.*incomplet'),
    @("$d/absent.bin", 'introuvable')
  )
  [IO.File]::WriteAllText("$d/x.cue", 'FILE'); $cas += , @("$d/x.cue", 'pistes.*\.bin')
  [IO.File]::WriteAllText("$d/petit.bin", 'rien'); $cas += , @("$d/petit.bin", "n'est pas une image")
  foreach ($c in $cas) { $x = Get-Disque $c[0]; Egal 0 $x.numero $c[0]; Vrai ($x.texte -cmatch $c[1]) "$($c[0]) : $($x.texte)" }
}
Test 'Disques : une image dans OneDrive ou derrière un lien est acceptée, à copier' {
  param($d)
  . $script:DansOneDrive
  Initialize-Suivi "$d/s.jsonl"
  $x = Get-Disque (New-Image "$d/OneDrive/cd1.bin" 'SCES03044'); Egal 1 $x.numero; Egal $true $x.copie; Egal $null $x.texte; Egal 47040 $x.octets
  [void](Get-Disque (New-Image "$d/OneDrive/cd2.bin" 'SCES13044'))
  $l = @(Lire-Suivi "$d/s.jsonl"); Egal 1 $l.Count 'annoncé une seule fois'; Vrai ($l[0].texte -cmatch 'OneDrive.*un moment') $l[0].texte
  Egal $false (Get-Disque (New-Image "$d/cd1.bin" 'SCES03044')).copie
  # Déjà téléchargée, elle reste derrière un lien : à copier, sans annonce.
  $script:CloudAnnonce = $false
  function Get-AttributsFichier([string]$Chemin) { if ($Chemin.EndsWith('OneDrive')) { return 0x100410 }; return 0x20 }
  $x = Get-Disque "$d/OneDrive/cd1.bin"; Egal 1 $x.numero; Egal $true $x.copie; Egal 1 @(Lire-Suivi "$d/s.jsonl").Count
  # Hors ligne sans lien : copiée aussi, la copie sait dire une coupure.
  function Get-AttributsFichier([string]$Chemin) { if ([IO.Directory]::Exists($Chemin)) { return 0x10 }; return 0x1020 }
  Egal $true (Get-Disque "$d/OneDrive/cd1.bin").copie
  # Les autres refus valent aussi dans OneDrive.
  . $script:DansOneDrive
  $x = Get-Disque (New-Image "$d/OneDrive/us.bin" 'SCUS94491'); Egal 0 $x.numero; Vrai ($x.texte -cmatch 'américaine') $x.texte
}
Test 'Disques : OneDrive arrêté ou hors connexion, on dit quoi faire' {
  param($d)
  . $script:DansOneDrive
  [void](New-Image "$d/OneDrive/cd1.bin" 'SCES03044'); [void](New-Image "$d/cd2.bin" 'SCES13044')
  function Read-EnteteDisque { throw (New-Object IO.IOException('The cloud file provider is not running.')) }
  $x = Get-Disque "$d/OneDrive/cd1.bin"; Egal 0 $x.numero
  foreach ($m in 'Ouvre OneDrive', 'connexion', 'copier tes 4 images') { Vrai ($x.texte -cmatch $m) "$m dans : $($x.texte)" }
  $x = Get-Disque "$d/cd2.bin"; Vrai ($x.texte -cnotmatch 'OneDrive') $x.texte
  Vrai (@((Find-Disques "$d/OneDrive").problemes)[0].texte -cmatch 'Ouvre OneDrive') 'dit aussi par la recherche'
}
Test 'Chercher : le champ copie dit quelles images seront copiées' {
  param($d)
  . $script:DansOneDrive
  $n = 0; foreach ($v in 'SCES03044', 'SCES13044', 'SCES23044', 'SCES33044') { $n++; [void](New-Image "$d/$(if ($n -gt 2) { 'OneDrive' } else { 'ici' })/cd$n.bin" $v) }
  $r = Find-Disques $d; Egal @($false, $false, $true, $true) @($r.disques | ForEach-Object { $_.copie }); Egal @() $r.manquants; Egal @() $r.problemes
}
Test 'Chercher : les 4 disques, un par sous-dossier, sans parler des pistes audio' {
  param($d)
  $n = 0; foreach ($v in 'SCES33044', 'SCES23044', 'SCES13044', 'SCES03044') { $n++; [void](New-Image "$d/CD$n/jeu.bin" $v) }
  [IO.File]::WriteAllText("$d/CD1/piste 02.bin", 'audio'); [IO.File]::WriteAllText("$d/CD1/jeu.cue", 'x')
  $r = Find-Disques $d
  Egal @(1, 2, 3, 4) @($r.disques | ForEach-Object { $_.numero }); Egal 'SCES03044' $r.disques[0].volume; Vrai ($r.disques[0].chemin -cmatch 'CD4') 'chemin'
  Egal @() $r.manquants; Egal @() $r.problemes
}
Test 'Chercher : doublon, autre région et disques manquants' {
  param($d)
  [void](New-Image "$d/a.bin" 'SCES03044'); [void](New-Image "$d/b.bin" 'SCES03044'); [void](New-Image "$d/c.bin" 'SCUS94585'); [IO.File]::WriteAllText("$d/z.bin", 'x')
  $r = Find-Disques $d
  Egal 1 @($r.disques).Count; Vrai ($r.disques[0].chemin -cmatch 'a\.bin$') 'premier gardé'; Egal @(2, 3, 4) $r.manquants; Egal 3 @($r.problemes).Count
  Vrai ($r.problemes[0].texte -cmatch 'aussi le disque 1.*a\.bin') $r.problemes[0].texte; Vrai ($r.problemes[1].texte -cmatch 'américaine') 'région'
  Refuse 'dossier' { Find-Disques "$d/absent" }; Refuse 'dossier' { Find-Disques '' }
}
Test 'Choix des 4 disques : remis en ordre, ou toutes les raisons à la fois' {
  param($d)
  $i = @(New-Images $d)
  Egal $i @(Assert-Disques @($i[2], $i[0], $i[3], $i[1]) | ForEach-Object { $_.chemin })
  Refuse 'disques' { Assert-Disques @() }
  $texte = ''; try { Assert-Disques @($i[0], $i[0], (New-Image "$d/us.bin" 'SCUS94491'), $null) } catch { $texte = $_.Exception.Message }
  foreach ($m in 'disque 1 est choisi deux fois', 'américaine', 'Il manque les disques 2, 3, 4') { Vrai ($texte -cmatch $m) "$m dans : $texte" }
  try { Assert-Disques $i[0..2] } catch { Egal 'Il manque le disque 4.' $_.Exception.Message }
}
Test 'Disques : des images rangées dans un dossier que le launcher gère sont refusées, avec le remède' {
  param($d)
  $c = Get-Chemins "$d/LOD"
  foreach ($n in 'disques', 'Disques', 'DISQUES.tmp', 'disques-copie.tmp', 'hd', 'java', 'Moteur', 'severed', 'launcher', 'launcher.precedent', 'telechargements', 'pack4k', 'etat', 'cinematiques-outils', 'sauvegardes', 'journaux') {
    $i = New-Image "$($c.Racine)/$n/a moi/CD1.bin" 'SCES03044'; $x = Get-Disque $i $c; Egal 0 $x.numero $n; Egal $true $x.image
    Vrai ($x.texte.Contains("disque 1") -and $x.texte.Contains("« $n »") -and $x.texte.Contains('Déplace') -and $x.texte.Contains('C:\Jeux\Disques')) $x.texte
  }
  # Ailleurs dans le dossier du jeu, ou dans un dossier au nom voisin, rien n'est effacé.
  foreach ($n in 'LOD/Mes disques/x.bin', 'LOD/x.bin', 'LOD/launcher.bin', 'LOD/disques2/x.bin', 'LOD2/disques/x.bin') { Egal 1 (Get-Disque (New-Image "$d/$n" 'SCES03044') $c).numero $n }
  # Un chemin tordu, et un lien qui mène au dossier.
  Egal 0 (Get-Disque "$d/LOD/../LOD/Mes disques/../Disques/a moi/CD1.bin" $c).numero
  $lien = [IO.Path]::Combine($d, 'raccourci'); $sorte = if ([IO.Path]::DirectorySeparatorChar -eq '/') { 'SymbolicLink' } else { 'Junction' }
  [void](New-Item -ItemType $sorte -Path $lien -Value ([IO.Path]::Combine($c.Racine, 'Disques')))
  try { Egal 0 (Get-Disque "$lien/a moi/CD1.bin" $c).numero 'lien' } finally { [IO.Directory]::Delete($lien) }
}
Test 'Chercher : des images dans le dossier « Disques » du jeu bloquent dès la recherche' {
  param($d)
  $c = Get-Chemins "$d/LOD"; $i = @(New-Images "$d/LOD/Disques")
  $r = Find-Disques "$d/LOD/Disques" $c; Egal @() $r.disques; Egal @(1, 2, 3, 4) $r.manquants; Egal 4 @($r.problemes).Count; Vrai ($r.problemes[3].texte -cmatch 'disque 4.*Déplace') $r.problemes[3].texte
  $r = Find-Disques "$d/LOD" $c; Egal @(1, 2, 3, 4) $r.manquants
  Refuse 'disques' { Assert-Disques $i $c }
  # Le conseil ne doit pas renvoyer au même endroit.
  Vrai ((Get-AilleursDisques @{ Racine = 'C:\Jeux' }) -cne 'C:\Jeux\Disques') 'racine C:\Jeux'
}
