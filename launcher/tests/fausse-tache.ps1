# Joue un suivi enregistré à la place de Tache.ps1, avec les mêmes paramètres et les mêmes codes de sortie.
# Le suivi de l'action est lu dans <Racine>\scenario\<action>.jsonl. En plus des lignes du contrat :
#   {"pause":500}            attend, en regardant si l'annulation est demandée
#   {"brusque":"{\"type\""}  écrit ce bout de ligne puis s'arrête sans finir, comme un processus tué
# Pour essayer la fenêtre à la main : copier ce fichier à la place de launcher\Tache.ps1 dans un dossier d'essai.
param([string]$Racine, [string]$Action, [string]$Demande, [string]$Suivi)
$ErrorActionPreference = 'Stop'
. ([IO.Path]::Combine($PSScriptRoot, 'noyau', 'Commun.ps1'))
Initialize-Suivi $Suivi
if ($Demande) { [IO.File]::Copy($Demande, [IO.Path]::Combine($Racine, 'scenario', $Action + '.recu.json'), $true) }
$scenario = [IO.Path]::Combine($Racine, 'scenario', $Action + '.jsonl')
if (![IO.File]::Exists($scenario)) { Write-Suivi 'erreur' ([ordered]@{ code = 'inconnu'; texte = "Pas de suivi enregistré pour $Action."; aide = '' }); exit 1 }
$utf8 = New-Object Text.UTF8Encoding($false)
$code = 0
foreach ($ligne in [IO.File]::ReadAllLines($scenario, $utf8)) {
  if (!$ligne.Trim()) { continue }
  $e = ConvertFrom-Json $ligne
  $fin = [DateTime]::UtcNow.AddMilliseconds([double](Get-Champ $e 'pause' 0))
  do {
    if ([IO.File]::Exists($Suivi + '.annuler')) { Write-Suivi 'annule'; exit 2 }
    if ([DateTime]::UtcNow -lt $fin) { Start-Sleep -Milliseconds 20 }
  } while ([DateTime]::UtcNow -lt $fin)
  if (Get-Champ $e 'pause') { continue }
  $bout = Get-Champ $e 'brusque'
  if ($bout) { [IO.File]::AppendAllText($Suivi, $bout, $utf8); exit 3 }
  [IO.File]::AppendAllText($Suivi, $ligne + "`n", $utf8)
  if ((Get-Champ $e 'type') -eq 'erreur') { $code = 1 }
}
exit $code
