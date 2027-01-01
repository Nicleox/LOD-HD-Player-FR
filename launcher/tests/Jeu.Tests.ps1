. ([IO.Path]::Combine($PSScriptRoot, 'Faux.ps1'))

# Une installation déjà faite, corrections comprises.
function New-FauxJeu([string]$Dossier) {
  $r = New-FausseRacine $Dossier; $c = $r.C; $v = Get-VersionsLivrees $c
  foreach ($id in 'severed', 'hd', 'java') { Install-Composant $c $id $v.$id }
  Update-EtatGere $c '0.3-beta' '1.0'
  New-Dossier $c.Fichiers; [IO.File]::WriteAllText("$($c.Fichiers)/version", '5'); [IO.File]::WriteAllText("$($c.Fichiers)/disc-region", 'sces-03044-fr-v1')
  Write-MarqueScripts $c.Fichiers @{ moteur = '1.0'; hd = '0.3-beta' }
  Write-Json $c.Installation @{ schema = 1; versions = @{ moteur = '1.0'; hd = '0.3-beta'; java = '25.0+2'; severed = '3.0'; pack4k = $null }; precedent = $null; disques = 'sces-03044-fr-v1' }
  New-FauxJava "$($c.Java)/25.0+2/bin/java.exe"
  return $c
}

Test 'Arguments : règles de guillemets de Windows' {
  foreach ($c in @('-Da=b', '-Da=b'), @('', '""'), @('a b', '"a b"'), @('a"b', '"a\"b"'), @('a b\', '"a b\\"'), @('a\"b', '"a\\\"b"'), @('C:\x\y', 'C:\x\y')) { Egal $c[1] (Format-Argument $c[0]) }
}
Test 'Jouer : mode HD, options 4K, dossier courant, chemins en Base64' {
  param($d)
  . $script:SansAutres
  $c = New-FauxJeu $d; Set-Panne $d ''; Initialize-Suivi "$d/s.jsonl"; $env:JAVA_TOOL_OPTIONS = '-Dx=y'
  function Get-Options4K($Chemins, $Reglages) { return @('-Dscenery.a=C:/un dossier/x', '-Dscenery.b=2') }
  try { Egal 0 (Start-Jeu $c (ConvertFrom-Json '{"mode":"hd"}')).code } finally { $env:JAVA_TOOL_OPTIONS = $null }
  $a = Get-Arguments 'ReleaseRuntime'
  foreach ($o in '-Dlod.discs=french', '-Dhdbattle.effects=math', '-Dlod.smooth=true', '-Dscenery.a=C:/un dossier/x', '-Dscenery.b=2', '-Xmx4g', '-Djoml.nounsafe=true', '--enable-native-access=ALL-UNNAMED') { Vrai ($a -ccontains $o) $o }
  Vrai ($a -cnotcontains '-Dlod.videos=false') 'vidéos laissées'
  $s = [IO.Path]::DirectorySeparatorChar; Egal 'hd' $a[-1]
  Egal @("$($c.Hd)$($s)0.3-beta$($s)runtime", $c.Etat, $c.Fichiers) @($a[-4..-2] | ForEach-Object { [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($_)) })
  Egal $c.Etat ([IO.File]::ReadAllText("$env:FAUX_NOTES.dossier").Trim()); Egal '' ([IO.File]::ReadAllText("$env:FAUX_NOTES.options").Trim())
  # Le dossier du test est accentué : Java reçoit un dossier temporaire sans accent, effacé ensuite.
  $tmp = [IO.File]::ReadAllText("$env:FAUX_NOTES.temp").Trim(); Vrai (Test-Ascii $tmp) $tmp; if ($tmp -cmatch 'lod-fr-') { Egal $false ([IO.Directory]::Exists($tmp)) }
  $l = Lire-Suivi "$d/s.jsonl"; Vrai (@($l | Where-Object type -eq 'jeu')[0].pid -gt 0) 'pid'; Egal @('ReleaseRuntime') @(Get-Appels)
  Vrai ([IO.File]::ReadAllText(@([IO.Directory]::GetFiles($c.Journaux, 'jeu-*.log'))[0]) -cmatch 'Starting game') 'journal'
}
Test 'Jouer : mode d''origine sans 4K ni effets, réglages respectés' {
  param($d)
  . $script:SansAutres
  # Sans accent dans le chemin, tout ce que Java dépose reste dans le dossier du jeu.
  $t = Get-TmpJava ([IO.Path]::GetDirectoryName($d)); Egal '.launch/tmp' $t.Option; Egal '.launch/javacpp' $t.Cache
  $c = New-FauxJeu $d; Set-Panne $d ''; Initialize-Suivi "$d/s.jsonl"
  function Get-Options4K { return @('-Dscenery.a=1') }
  [void](Set-Reglages $c @{ reglages = @{ videosHD = $false; effetsHD = $false } })
  # « D'origine » ne change aucune forme, même avec la case cochée.
  Egal $true (Get-Reglages $c).formesRondes
  [void](Start-Jeu $c @{ mode = 'origine' }); $a = Get-Arguments 'ReleaseRuntime'; Egal 'native' $a[-1]
  foreach ($o in '-Dscenery.a=1', '-Dhdbattle.effects=math', '-Dlod.smooth=true') { Vrai ($a -cnotcontains $o) $o }; Vrai ($a -ccontains '-Dlod.videos=false') 'vidéos coupées'
  [void](Start-Jeu $c $null); $a = Get-Arguments 'ReleaseRuntime'; Egal 'hd' $a[-1]; Vrai ($a -cnotcontains '-Dhdbattle.effects=math') 'effets coupés'; Vrai ($a -ccontains '-Dlod.smooth=true') 'formes rondes'
  [void](Set-Reglages $c @{ reglages = @{ formesRondes = $false } })
  [void](Start-Jeu $c $null); $a = Get-Arguments 'ReleaseRuntime'; Vrai ($a -cnotcontains '-Dlod.smooth=true') 'formes d''origine'
  Refuse 'mode' { Start-Jeu $c @{ mode = 'native' } }
}
Test 'Jouer : pas installé, fichiers manquants, refus du moteur, plantage' {
  param($d)
  . $script:SansAutres
  $c = New-FauxJeu $d; Set-Panne $d ''; Initialize-Suivi "$d/s.jsonl"
  Refuse 'pas-installe' { Start-Jeu (Get-Chemins "$d/rien") $null }
  Set-Panne $d 'refus'; $x = $null; try { Start-Jeu $c $null } catch { $x = $_.Exception }; Egal 'jeu-refuse' $x.Data['code']
  Vrai ($x.Data['aide'].Contains('Le fichier « x » manque ou a changé.') -and $x.Data['aide'] -cnotmatch 'Missing|release file') $x.Data['aide']
  Set-Panne $d 'plante'; $x = $null; try { Start-Jeu $c $null } catch { $x = $_.Exception }; Egal 'jeu' $x.Data['code']; Vrai ($x.Data['aide'] -cmatch 'Journal : .*jeu-.*\.log') $x.Data['aide']
  [IO.File]::Delete("$($c.Fichiers)/version"); $n = @(Get-Appels).Count; Refuse 'incomplet' { Start-Jeu $c $null }; Egal $n @(Get-Appels).Count
}
Test 'Jouer : une partie commencée n''est pas coupée par une annulation' {
  param($d)
  . $script:SansAutres
  $c = New-FauxJeu $d; Set-Panne $d 'partie'; Initialize-Suivi "$d/s.jsonl"
  Egal 0 (Start-Jeu $c $null).code; Egal $true ([IO.File]::Exists("$env:FAUX_NOTES.fini"))
}
Test 'Corrections du jeu : marque absente, à jour, nouvelle version, échec' {
  param($d)
  . $script:SansAutres
  $c = New-FauxJeu $d; Set-Panne $d ''; Initialize-Suivi "$d/s.jsonl"; $m = "$($c.Fichiers)/patches/moteur.txt"
  [IO.File]::Delete($m); [void](Start-Jeu $c $null); Egal @('FrenchScripts', 'ReleaseRuntime') @(Get-Appels); Egal '1.0|0.3-beta' ([IO.File]::ReadAllText($m))
  $a = Get-Arguments 'FrenchScripts'; Vrai ($a -ccontains '-Dlod.discs=french') 'french'; Egal 'legend.game.release.FrenchScripts' $a[-2]; Egal $c.Fichiers ([Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($a[-1])))
  Egal 1 @(Lire-Suivi "$d/s.jsonl" | Where-Object { $_.type -eq 'info' -and $_.texte -ceq 'Mise à jour des corrections du jeu...' }).Count
  [void](Start-Jeu $c $null); Egal @('FrenchScripts', 'ReleaseRuntime', 'ReleaseRuntime') @(Get-Appels)
  [IO.File]::WriteAllText($m, '0.9|0.3-beta'); [void](Start-Jeu $c $null); Egal 2 @(Get-Appels | Where-Object { $_ -ceq 'FrenchScripts' }).Count; Egal '1.0|0.3-beta' ([IO.File]::ReadAllText($m))
  [IO.File]::Delete($m); Set-Panne $d 'corrections'; $n = @(Get-Appels).Count; Refuse 'corrections' { Start-Jeu $c $null }
  Egal $false ([IO.File]::Exists($m)); Egal ($n + 1) @(Get-Appels).Count; Egal 'FrenchScripts' @(Get-Appels)[-1]
}
Test 'Journaux : les dix derniers de chaque sorte' {
  param($d)
  . $script:SansAutres
  $c = Get-Chemins $d; New-Dossier $c.Journaux
  foreach ($n in 10..25) { [IO.File]::WriteAllText("$($c.Journaux)/jeu-20260101-0000$n-000.log", '') }; [IO.File]::WriteAllText("$($c.Journaux)/jeu-0 mes notes.log", 'à moi'); [IO.File]::WriteAllText("$($c.Journaux)/disques-1.log", '')
  [IO.File]::WriteAllText((New-Journal $c 'jeu'), ''); $f = @([IO.Directory]::GetFiles($c.Journaux) | ForEach-Object { [IO.Path]::GetFileName($_) } | Sort-Object)
  Egal 12 $f.Count; Vrai ($f -ccontains 'jeu-0 mes notes.log') 'à moi'; Vrai ($f -ccontains 'disques-1.log') 'autre sorte'; Vrai ($f -ccontains 'jeu-20260101-000017-000.log' -and $f -cnotcontains 'jeu-20260101-000016-000.log') ($f -join ' ')
}
Test 'Corrections du jeu : coupées au milieu, elles sont refaites même après un retour à la version d''avant' {
  param($d)
  . $script:SansAutres
  $c = New-FauxJeu $d; Set-Panne $d ''; Initialize-Suivi "$d/s.jsonl"; $m = "$($c.Fichiers)/patches/moteur.txt"; $vrai = ${function:Invoke-Java}
  $ancienne = @{ moteur = '1.0'; hd = '0.3-beta'; java = '25.0+2' }; $nouvelle = @{ moteur = '1.1'; hd = '0.3-beta'; java = '25.0+2' }
  # Le courant est coupé pendant que FrenchScripts remet les originaux.
  & { function Invoke-Java { throw 'coupure' }; $vu = ''; try { Update-Scripts $c $nouvelle } catch { $vu = "$_" }; Egal 'coupure' $vu }
  Update-Scripts $c $ancienne; Egal @('FrenchScripts') @(Get-Appels); Egal '1.0|0.3-beta' ([IO.File]::ReadAllText($m))
  Update-Scripts $c $ancienne; Egal 1 @(Get-Appels).Count
  # Pareil quand FrenchScripts échoue.
  Set-Panne $d 'corrections'; Refuse 'corrections' { Update-Scripts $c $nouvelle }; Egal $false ([IO.File]::Exists($m)); Set-Panne $d ''
  [IO.Directory]::Delete("$($c.Fichiers)/patches"); Update-Scripts $c $ancienne; Egal 3 @(Get-Appels).Count
}
Test 'Jouer : un journal impossible à écrire (disque plein) ne libère pas le verrou et ne coupe pas la partie' {
  param($d)
  . $script:SansAutres
  if (!('LodFr.FluxPlein' -as [type])) {
    Add-Type -TypeDefinition 'namespace LodFr { public class FluxPlein : System.IO.MemoryStream { public override void Write(byte[] b, int o, int n) { throw new System.IO.IOException("Espace insuffisant sur le disque."); } public override void Flush() { throw new System.IO.IOException("Espace insuffisant sur le disque."); } } }'
  }
  function Open-Journal { return New-Object IO.StreamWriter((New-Object LodFr.FluxPlein), $script:Utf8) }
  $c = New-FauxJeu $d; Set-Panne $d 'partie'; Initialize-Suivi "$d/s.jsonl"
  Egal 0 (Start-Jeu $c $null).code; Egal $true ([IO.File]::Exists("$env:FAUX_NOTES.fini")) 'rendu après la fermeture du jeu'
  Egal 1 @(Lire-Suivi "$d/s.jsonl" | Where-Object { $_.type -eq 'attention' -and $_.texte -cmatch 'journal' }).Count
  # Le suivi est sur le même disque : sa panne ne coupe pas la partie non plus.
  [IO.File]::Delete("$env:FAUX_NOTES.fini"); [IO.File]::Delete("$d/s.jsonl.annuler"); $vrai = ${function:Write-Suivi}
  function Write-Suivi($Type, $Donnees) { if ($Type -ceq 'attention') { throw (New-Object IO.IOException 'plein') }; & $vrai $Type $Donnees }
  Egal 0 (Start-Jeu $c $null).code; Egal $true ([IO.File]::Exists("$env:FAUX_NOTES.fini"))
}
Test 'Raison du moteur : en français pour le joueur, jamais en anglais' {
  $suite = ' Use the repair button of the launcher, which keeps your files, then install again with your four French discs (SCES-03044 to SCES-33044).'
  Egal 'Il y a 3 fichiers au lieu de 114279.' (Format-RaisonMoteur "java.io.IOException: Expected 114279 extracted files, found 3.$suite")
  Egal 'Le fichier « OVL/BTTL.OV_ » manque ou a changé.' (Format-RaisonMoteur "OVL/BTTL.OV_ is missing or damaged.$suite")
  Egal 'Le fichier « XA\LODXA00.XA\12.opus » manque ou a changé.' (Format-RaisonMoteur "java.io.IOException: XA\LODXA00.XA\12.opus is damaged (Truncated Ogg page).$suite")
  Egal 'Le fichier « a b.dat » manque ou a changé.' (Format-RaisonMoteur 'Missing or changed release file: D:\Mes jeux\LOD-FR\etat\a b.dat')
  Egal 'Les données des disques viennent d''une autre version.' (Format-RaisonMoteur "The extracted files in C:\x are out of date.$suite")
  Egal 'Le dossier « isos » n''a rien à faire dans le dossier etat : déplace-le ailleurs.' (Format-RaisonMoteur 'Move the isos directory outside release state')
  Egal '« mods », dans le dossier etat, est un lien : enlève-le.' (Format-RaisonMoteur 'Remove the linked or special entry from release state: C:\Users\x\LOD-FR\etat\mods')
  foreach ($r in '', $null, 'java.lang.NullPointerException', 'Release roots overlap: a and b') { Egal 'La raison est dans le journal, en anglais.' (Format-RaisonMoteur $r) }
}
