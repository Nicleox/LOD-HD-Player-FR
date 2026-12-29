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
Test 'Disques : un fichier resté dans le cloud est refusé sans être ouvert' {
  param($d)
  $f = New-Image "$d/cd1.bin" 'SCES03044'
  function Read-EnteteDisque { throw 'ouvert' }
  foreach ($a in 0x1000, 0x40000, 0x400000) {
    function Get-AttributsFichier { return $a -bor 0x20 }
    $x = Get-Disque $f; Egal 0 $x.numero; Vrai ($x.texte -cmatch 'cloud') $x.texte
  }
}
Test 'Disques : un dossier OneDrive ou un lien est refusé, le moteur ne le lirait pas' {
  param($d)
  $f = New-Image "$d/od/cd1.bin" 'SCES03044'
  function Get-AttributsFichier([string]$Chemin) { if ($Chemin.EndsWith('od')) { return 0x410 } return 0x20 }
  $x = Get-Disque $f; Egal 0 $x.numero; Vrai ($x.texte -cmatch 'OneDrive') $x.texte
}
Test 'Chercher : les 4 disques, un par sous-dossier, sans parler des pistes audio' {
  param($d)
  $n = 0; foreach ($v in 'SCES33044', 'SCES23044', 'SCES13044', 'SCES03044') { $n++; [void](New-Image "$d/CD$n/jeu.bin" $v) }
  [IO.File]::WriteAllText("$d/CD1/piste 02.bin", 'audio'); [IO.File]::WriteAllText("$d/CD1/jeu.cue", 'x')
  $r = Find-Disques $d
  Egal @(1, 2, 3, 4) @($r.disques | ForEach-Object { $_.numero }); Egal 'SCES03044' $r.disques[0].volume; Vrai ($r.disques[0].chemin -cmatch 'CD4') 'chemin'
  Egal @() $r.manquants; Egal @() $r.problemes
}
Test 'Chercher : doublon, autre région, cloud et disques manquants' {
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
  Egal $i @(Assert-Disques @($i[2], $i[0], $i[3], $i[1]))
  Refuse 'disques' { Assert-Disques @() }
  $texte = ''; try { Assert-Disques @($i[0], $i[0], (New-Image "$d/us.bin" 'SCUS94491'), $null) } catch { $texte = $_.Exception.Message }
  foreach ($m in 'disque 1 est choisi deux fois', 'américaine', 'Il manque les disques 2, 3, 4') { Vrai ($texte -cmatch $m) "$m dans : $texte" }
  try { Assert-Disques $i[0..2] } catch { Egal 'Il manque le disque 4.' $_.Exception.Message }
}
