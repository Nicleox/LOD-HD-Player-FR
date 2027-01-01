. ([IO.Path]::Combine($PSScriptRoot, 'Faux.ps1'))

Test 'État : rien d''installé, rien d''écrit, réponse en moins d''une seconde' {
  param($d)
  . $script:SansAutres
  $c = Get-Chemins "$d/vide"; New-Dossier $c.Racine
  $t = [Diagnostics.Stopwatch]::StartNew(); $e = Get-EtatInstallation $c; Vrai ($t.ElapsedMilliseconds -lt 1000) "temps : $($t.ElapsedMilliseconds)"
  Egal $false $e.installe; Egal $null $e.versions.hd; Egal $null $e.precedent; Egal $false $e.disques; Egal $false $e.pack4k.present
  Egal @() $e.videos; Egal $false $e.videosPossibles.ok; Egal 'hd' $e.reglages.mode
  Egal 0 @(Get-ChildItem -LiteralPath $c.Racine -Force).Count
}
Test 'État : fichiers JSON abîmés signalés, sans plantage' {
  param($d)
  . $script:SansAutres
  $c = Get-Chemins $d; [IO.File]::WriteAllText($c.Installation, '{'); [IO.File]::WriteAllText($c.Reglages, 'x')
  $e = Get-EtatInstallation $c
  Egal $false $e.installe; Egal 'hd' $e.reglages.mode; $t = $e.avertissements -join '|'
  Vrai ($t -cmatch 'installation\.json') $t; Vrai ($t -cmatch 'reglages\.json') $t
}
Test 'État : une fonction d''un autre lot en échec donne un avertissement' {
  param($d)
  . $script:SansAutres
  function Get-EtatPack4K($Chemins) { throw 'pack illisible' }
  function Get-EtatCinematiques($Chemins) { return @{ videos = @('OPENH'); possible = @{ ok = $true; raison = '' } } }
  $e = Get-EtatInstallation (Get-Chemins $d)
  Egal $false $e.pack4k.present; Vrai ($e.avertissements -ccontains 'pack illisible') 'avertissement'; Egal @('OPENH') $e.videos; Egal $true $e.videosPossibles.ok
}
Test 'Avertissements : OneDrive, Téléchargements, temporaire, chemin trop long' {
  param($d)
  . $script:SansAutres
  $s = [IO.Path]::DirectorySeparatorChar; $base = if ($s -eq '/') { '/x' } else { 'C:\x' }
  $env:OneDriveConsumer = "$base${s}Nuage"
  try {
    foreach ($r in "OneDrive${s}LOD", "OneDrive - Bureau${s}LOD", "Nuage${s}LOD") { Vrai (@(Get-AvertissementsRacine "$base$s$r")[0] -cmatch 'OneDrive') $r }
    Egal @() @(Get-AvertissementsRacine "$base${s}Nuages${s}LOD"); Egal @() @(Get-AvertissementsRacine "$base${s}Jeux${s}LOD-FR")
  } finally { $env:OneDriveConsumer = $null }
  foreach ($r in 'Downloads', 'Téléchargements') { Vrai (@(Get-AvertissementsRacine "$base$s$r${s}LOD")[0] -cmatch 'Téléchargements') $r }
  Vrai ((@(Get-AvertissementsRacine "$([IO.Path]::GetTempPath())${s}LOD") -join '') -cmatch 'temporaire') 'temporaire'
  Egal @() @(Get-AvertissementsRacine ($base + $s + 'a' * (148 - $base.Length - 1)))
  Vrai (@(Get-AvertissementsRacine ($base + $s + 'a' * (149 - $base.Length - 1)))[0] -cmatch 'trop long') '149 caractères'
}
Test 'Réglages : valeurs de départ, changement partiel, groupes en ordre' {
  param($d)
  . $script:SansAutres
  $c = Get-Chemins $d
  $r = Get-Reglages $c; Egal 12 @($r.pack4k.groupes).Count; Egal $true $r.chercherMaj; Egal $true $r.formesRondes
  # Le fichier d'une version d'avant ne connaît pas ce réglage.
  [IO.File]::WriteAllText($c.Reglages, '{"schema":1,"mode":"hd","effetsHD":false}'); Egal $true (Get-Reglages $c).formesRondes; [IO.File]::Delete($c.Reglages)
  $r = Set-Reglages $c (ConvertFrom-Json '{"reglages":{"formesRondes":false}}'); Egal $false (Get-Reglages $c).formesRondes; Egal $true $r.effetsHD; [IO.File]::Delete($c.Reglages)
  $r = Set-Reglages $c (ConvertFrom-Json '{"reglages":{"mode":"origine","videosHD":false,"pack4k":{"groupes":["titre","decors"]}}}')
  Egal @('decors', 'titre') $r.pack4k.groupes; Egal $true $r.effetsHD; Egal $r (Get-Reglages $c)
  $r = Set-Reglages $c (ConvertFrom-Json '{"reglages":{"pack4k":{"actif":false,"groupes":[]}}}'); Egal @() $r.pack4k.groupes; Egal 'origine' $r.mode; $r = Get-Reglages $c; Egal $false $r.pack4k.actif; Egal @() $r.pack4k.groupes 'tout décoché, relu'
}
Test 'Réglages : une valeur refusée n''écrit rien' {
  param($d)
  . $script:SansAutres
  $c = Get-Chemins $d
  foreach ($j in '{"reglages":{"mode":"HD"}}', '{"reglages":{"effetsHD":"oui"}}', '{"reglages":{"formesRondes":1}}', '{"reglages":{"pack4k":{"actif":1}}}', '{"reglages":{"pack4k":{"groupes":["cinema"]}}}', '{}') { Refuse 'reglages' { Set-Reglages $c (ConvertFrom-Json $j) } }
  Egal $false ([IO.File]::Exists($c.Reglages))
  [IO.File]::WriteAllText($c.Reglages, '{"mode":"x","effetsHD":"non","pack4k":{"groupes":["cinema","boss"]}}')
  $r = Get-Reglages $c; Egal 'hd' $r.mode; Egal $true $r.effetsHD; Egal @('boss') $r.pack4k.groupes
}
