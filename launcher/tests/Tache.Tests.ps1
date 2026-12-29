. ([IO.Path]::Combine($PSScriptRoot, 'Faux.ps1'))

Test 'Tâche : état, une ligne fin et rien d''écrit dans la racine' {
  param($d)
  New-Dossier "$d/r"; $x = Invoke-Tache $d "$d/r" 'etat'
  Egal 0 $x.code; Egal 'fin' $x.derniere.type; Egal $true $x.derniere.ok; Egal $false $x.derniere.resultat.installe; Egal 0 @(Get-ChildItem -LiteralPath "$d/r" -Force).Count
}
Test 'Tâche : installer, jouer et régler, comme la fenêtre' {
  param($d)
  $r = New-FausseRacine $d; $c = $r.C; Set-Panne $d ''
  $v = Get-VersionsLivrees $c; Install-Composant $c 'java' $v.java; New-FauxJava "$($c.Java)/25.0+2/bin/java.exe"
  $x = Invoke-Tache $d $c.Racine 'installer' @{ disques = $r.Images; pack4k = @{ choisi = $false; archive = $null; groupes = @() }; raccourci = $false }
  Egal 0 $x.code ($x.derniere | ConvertTo-Json -Depth 9); Egal $true $x.derniere.resultat.installe; Egal '0.3-beta' $x.derniere.resultat.versions.hd
  $x = Invoke-Tache $d $c.Racine 'regler' @{ reglages = @{ mode = 'origine' } }; Egal 'origine' $x.derniere.resultat.mode
  $x = Invoke-Tache $d $c.Racine 'jouer'; Egal 0 $x.code; Egal 0 $x.derniere.resultat.code; Egal 'native' (Get-Arguments 'ReleaseRuntime')[-1]
  $x = Invoke-Tache $d $c.Racine 'chercher-disques' @{ dossier = [IO.Path]::GetDirectoryName($r.Images[0]) }; Egal 4 @($x.derniere.resultat.disques).Count; Egal @() $x.derniere.resultat.manquants
}
Test 'Tâche : images derrière un vrai lien, trouvées puis copiées' {
  param($d)
  $r = New-FausseRacine $d; $c = $r.C; Set-Panne $d ''
  Install-Composant $c 'java' (Get-VersionsLivrees $c).java; New-FauxJava "$($c.Java)/25.0+2/bin/java.exe"
  # Une jonction ne demande aucun droit sous Windows.
  $lien = [IO.Path]::Combine($d, 'lien'); $sorte = if ([IO.Path]::DirectorySeparatorChar -eq '/') { 'SymbolicLink' } else { 'Junction' }
  [void](New-Item -ItemType $sorte -Path $lien -Value ([IO.Path]::GetDirectoryName($r.Images[0])))
  try {
    $x = Invoke-Tache $d $c.Racine 'chercher-disques' @{ dossier = $lien }; $trouves = @($x.derniere.resultat.disques); Egal @($true, $true, $true, $true) @($trouves | ForEach-Object { $_.copie })
    $x = Invoke-Tache $d $c.Racine 'installer' @{ disques = @($trouves | ForEach-Object { $_.chemin }) }; Egal 0 $x.code ($x.derniere | ConvertTo-Json -Depth 9)
    Vrai ([Text.Encoding]::UTF8.GetString([Convert]::FromBase64String((Get-Arguments 'ReleaseExtraction')[-1])).EndsWith('cd4.bin')) 'dernière image'; Vrai ([Text.Encoding]::UTF8.GetString([Convert]::FromBase64String((Get-Arguments 'ReleaseExtraction')[-1])) -cmatch 'disques-copie\.tmp') 'copie donnée au moteur'
    Egal $false ([IO.Directory]::Exists("$($c.Racine)/disques-copie.tmp")); Egal $true ([IO.File]::Exists($r.Images[0]))
  } finally { [IO.Directory]::Delete($lien) }
}
Test 'Tâche : annuler donne le code 2 et la ligne annule' {
  param($d)
  $r = New-FausseRacine $d; $c = $r.C; Set-Panne $d 'lent'
  Install-Composant $c 'java' (Get-VersionsLivrees $c).java; New-FauxJava "$($c.Java)/25.0+2/bin/java.exe"
  $x = Invoke-Tache $d $c.Racine 'installer' @{ disques = $r.Images }; Egal 2 $x.code; Egal 'annule' $x.derniere.type
}
Test 'Tâche : erreurs expliquées, code 1' {
  param($d)
  New-Dossier "$d/r"
  foreach ($cas in @('jouer', 'pas-installe', $null), @('inconnue', 'action', $null), @('regler', 'reglages', @{ reglages = @{ mode = 'x' } })) {
    $x = Invoke-Tache $d "$d/r" $cas[0] $cas[2]; Egal 1 $x.code; Egal 'erreur' $x.derniere.type; Egal $cas[1] $x.derniere.code
  }
  Vrai ((Invoke-Tache $d "$d/r" 'jouer').derniere.aide -cmatch 'installation') 'aide'
}
Test 'Tâche : verrou, sauf pour les actions qui ne font que lire' {
  param($d)
  $v = Open-Verrou (Get-Chemins "$d/r")
  try { $x = Invoke-Tache $d "$d/r" 'regler' @{ reglages = @{} }; Egal 'occupe' $x.derniere.code; Egal 0 (Invoke-Tache $d "$d/r" 'etat').code } finally { $v.Dispose() }
  Egal 0 (Invoke-Tache $d "$d/r" 'regler' @{ reglages = @{} }).code
}
Test 'Tâche : une mise à jour coupée est reprise, sous verrou seulement' {
  param($d)
  # Une copie du launcher avec une doublure, chargée après les vrais fichiers.
  $l = "$d/launcher"; New-Dossier "$l/noyau"; $ici = [IO.Path]::GetDirectoryName($PSScriptRoot)
  [IO.File]::Copy("$ici/Tache.ps1", "$l/Tache.ps1"); foreach ($f in [IO.Directory]::GetFiles("$ici/noyau", '*.ps1')) { [IO.File]::Copy($f, "$l/noyau/$([IO.Path]::GetFileName($f))") }
  $doublure = { param($suite) [IO.File]::WriteAllText("$l/noyau/ZDoublure.ps1", "function Resume-MiseAJour(`$Chemins) { `$libre = `$true; try { (Open-Verrou `$Chemins).Dispose() } catch { `$libre = `$false }; [IO.File]::AppendAllText([IO.Path]::Combine(`$Chemins.Racine, 'reprises.txt'), `"`$libre`n`"); $suite }") }
  New-Dossier "$d/r"; $trace = "$d/r/reprises.txt"; $demande = @{ reglages = @{ mode = 'origine' } }
  & $doublure "'échappé'"
  Egal 0 (Invoke-Tache $d "$d/r" 'etat' $null $l).code; Egal $false ([IO.File]::Exists($trace))
  $x = Invoke-Tache $d "$d/r" 'regler' $demande $l; Egal 'origine' $x.derniere.resultat.mode; Egal @('False') @([IO.File]::ReadAllLines($trace)) 'une fois, verrou pris'
  [IO.File]::Delete("$d/r/reglages.json")
  foreach ($cas in @("throw 'casse'", 'reprise-maj'), @("Stop-Tache 'a-moi' 'x'", 'a-moi')) {
    & $doublure $cas[0]; $x = Invoke-Tache $d "$d/r" 'regler' $demande $l; Egal 1 $x.code; Egal 'erreur' $x.derniere.type; Egal $cas[1] $x.derniere.code; Egal $false ([IO.File]::Exists("$d/r/reglages.json"))
    if ($cas[1] -ceq 'reprise-maj') { Vrai ($x.derniere.texte -cmatch 'mise à jour coupée') $x.derniere.texte; Vrai ($x.derniere.aide -cmatch 'Journal : ') 'journal' }
  }
}
Test 'Tâche : une erreur imprévue devient lisible, le détail va dans journaux' {
  param($d)
  $c = Get-Chemins "$d/r"; New-Dossier $c.Reglages
  $x = Invoke-Tache $d $c.Racine 'regler' @{ reglages = @{} }; Egal 1 $x.code; Egal 'erreur' $x.derniere.type; Vrai ('imprevu', 'acces' -ccontains $x.derniere.code) $x.derniere.code; Vrai ($x.derniere.aide -cmatch 'Journal : ') 'chemin du journal'
  $j = @([IO.Directory]::GetFiles($c.Journaux, 'erreur-*.log')); Egal 1 $j.Count; Vrai ([IO.File]::ReadAllText($j[0]) -cmatch 'Action : regler(.|\n)*Etat\.ps1') 'détail'
}
