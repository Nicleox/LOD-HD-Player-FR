# Exécute une action du launcher et écrit son suivi. Voir CONTRAT.md.
param([string]$Racine, [string]$Action, [string]$Demande, [string]$Suivi)
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$chemins = $null
$verrou = $null
$reprise = $false
$sortie = 1
try {
  . ([IO.Path]::Combine($PSScriptRoot, 'noyau', 'Commun.ps1'))
  Initialize-Suivi $Suivi
  [Threading.Thread]::CurrentThread.CurrentCulture = [Globalization.CultureInfo]::GetCultureInfo('fr-FR')
  foreach ($f in @(Get-ChildItem -LiteralPath ([IO.Path]::Combine($PSScriptRoot, 'noyau')) -Filter '*.ps1' | Where-Object { $_.Name -ne 'Commun.ps1' } | Sort-Object Name)) { . $f.FullName }
  if (!$Racine) { Stop-Tache 'racine' 'Le dossier du jeu n''est pas indiqué.' }
  $chemins = Get-Chemins $Racine

  # Arguments : c = chemins, d = demande, dossier = le champ dossier de la demande, puis les chemins.
  $actions = @{
    'etat' = 'Get-EtatInstallation', 'c'; 'chercher-disques' = 'Find-Disques', 'dossier'; 'chercher-reprise' = 'Test-Reprise', 'cd'; 'installer' = 'Install-Tout', 'cd'
    'regler' = 'Set-Reglages', 'cd'; 'jouer' = 'Start-Jeu', 'cd'; 'verifier' = 'Test-Installation', 'cd'
    'chercher-maj' = 'Find-MisesAJour', 'c'; 'mettre-a-jour' = 'Update-Composants', 'cd'; 'revenir' = 'Restore-Precedent', 'c'
    'pack4k' = 'Install-Pack4K', 'cd'; 'pack4k-retirer' = 'Remove-Pack4K', 'c'
    'cinematiques-preparer' = 'Initialize-Cinematiques', 'c'; 'cinematiques' = 'Invoke-Cinematiques', 'cd'; 'cinematiques-telecharger' = 'Receive-Cinematiques', 'cd'
  }
  if (!$actions.ContainsKey($Action)) { Stop-Tache 'action' "Action inconnue : $Action" }
  $fonction, $forme = $actions[$Action]
  if (!(Get-Command $fonction -CommandType Function -ErrorAction SilentlyContinue)) { Stop-Tache 'indisponible' "Cette fonction n'est pas disponible dans cette version." }
  $contenu = $null
  if ($Demande) {
    $contenu = Read-Json $Demande
    if ($null -eq $contenu) { Stop-Tache 'demande' "La demande est introuvable : $Demande" }
  }
  if ('etat', 'chercher-disques', 'chercher-reprise', 'chercher-maj' -cnotcontains $Action) {
    $verrou = Open-Verrou $chemins
    # Une mise à jour coupée laisse des versions mélangées : le jeu refuserait de démarrer.
    if (Get-Command 'Resume-MiseAJour' -CommandType Function -ErrorAction SilentlyContinue) {
      $reprise = $true
      [void](Resume-MiseAJour $chemins)
      $reprise = $false
    }
  }
  Test-Annulation
  # @(...)[-1] : une valeur échappée d'une fonction ne doit pas remplacer le résultat.
  $resultat = switch ($forme) {
    'c' { @(& $fonction $chemins)[-1] }
    'cd' { @(& $fonction $chemins $contenu)[-1] }
    'dossier' { @(& $fonction (Get-Champ $contenu 'dossier') $chemins)[-1] }
  }
  # Le verrou d'abord : la fenêtre peut lancer la tâche suivante dès qu'elle lit la dernière ligne.
  if ($verrou) { $verrou.Dispose(); $verrou = $null }
  Write-Suivi 'fin' ([ordered]@{ ok = $true; resultat = $resultat })
  $sortie = 0
} catch {
  $erreur = $_
  if ($verrou) { $verrou.Dispose(); $verrou = $null }
  try {
    # Une erreur levée dans une méthode .NET arrive emballée.
    $e = $erreur.Exception
    while ($e.InnerException -and !$e.Data['code'] -and $e -isnot [OperationCanceledException]) { $e = $e.InnerException }
    if ($e -is [OperationCanceledException] -and $Suivi -and [IO.File]::Exists($Suivi + '.annuler')) {
      $sortie = 2
      Write-Suivi 'annule'
    } elseif ($e.Data['code']) {
      Write-Suivi 'erreur' ([ordered]@{ code = $e.Data['code']; texte = $e.Message; aide = [string]$e.Data['aide'] })
    } else {
      $code = 'imprevu'; $texte = "Une erreur inattendue a arrêté l'opération."; $aide = 'Recommence. Si cela se répète, signale le problème en joignant le journal.'
      if ($reprise) { $code = 'reprise-maj'; $texte = "Une mise à jour coupée n'a pas pu être remise en ordre. Rien d'autre n'a été fait." }
      if ($e -is [UnauthorizedAccessException]) { $code = 'acces'; $texte = 'Windows refuse l''accès à un fichier ou à un dossier.'; $aide = 'Ferme le jeu et déplace le dossier LOD-FR dans un endroit à toi, par exemple C:\Jeux.' }
      elseif (($e.HResult -band 0xFFFF) -in 39, 112 -and $e -is [IO.IOException]) { $code = 'espace'; $texte = 'Il n''y a plus de place sur ce disque.'; $aide = 'Libère de la place, puis recommence. Ce qui est déjà fait est gardé.' }
      elseif (($e.HResult -band 0xFFFF) -in 32, 33 -and $e -is [IO.IOException]) { $code = 'fichier-occupe'; $texte = 'Un fichier est utilisé par un autre programme.'; $aide = 'Ferme le jeu et les autres fenêtres ouvertes sur ce dossier, puis recommence.' }
      if ($chemins) {
        try {
          $journal = [IO.Path]::Combine($chemins.Journaux, "erreur-$([DateTime]::Now.ToString('yyyyMMdd-HHmmss-fff', [Globalization.CultureInfo]::InvariantCulture)).log")
          New-Dossier $chemins.Journaux
          [IO.File]::WriteAllText($journal, "Action : $Action`r`nPowerShell $($PSVersionTable.PSVersion), $([Environment]::OSVersion.VersionString)`r`n`r`n$($erreur.Exception.ToString())`r`n`r`n$($erreur.InvocationInfo.PositionMessage)`r`n$($erreur.ScriptStackTrace)`r`n", $script:Utf8)
          $aide += "`nJournal : $journal"
        } catch { $aide += "`nDétail : $($e.Message)" }
      }
      Write-Suivi 'erreur' ([ordered]@{ code = $code; texte = $texte; aide = $aide })
    }
  } catch { [Console]::Error.WriteLine($erreur.Exception.ToString()) }
}
exit $sortie
