# Lance les tests du launcher, sans rien à installer : powershell -File launcher\tests\Lancer-Tests.ps1 [-Filtre Disques]
param([string]$Filtre = '*')
$ErrorActionPreference = 'Stop'
$script:Reussis = 0
$script:Echecs = New-Object System.Collections.Generic.List[string]
$script:Ignores = 0

function Test([string]$Nom, [scriptblock]$Corps) {
  $dossier = [IO.Path]::Combine([IO.Path]::GetTempPath(), 'lodfr-' + [Guid]::NewGuid().ToString('N'), "l'essai é")
  [void][IO.Directory]::CreateDirectory($dossier)
  try { & $Corps $dossier; $script:Reussis++ }
  catch { $script:Echecs.Add("$Nom : $($_.Exception.Message) (ligne $($_.InvocationInfo.ScriptLineNumber) de $([IO.Path]::GetFileName($_.InvocationInfo.ScriptName)))") }
  finally { Initialize-Suivi $null; Remove-Item -LiteralPath ([IO.Path]::GetDirectoryName($dossier)) -Recurse -Force -ErrorAction SilentlyContinue }
}
function Ignorer([string]$Nom, [string]$Raison) { $script:Ignores++; Write-Host "IGNORE $Nom : $Raison" }
function Egal($Attendu, $Obtenu, [string]$Quoi = '') {
  $a = ConvertTo-Json -InputObject $Attendu -Compress -Depth 12; $b = ConvertTo-Json -InputObject $Obtenu -Compress -Depth 12
  if ($a -cne $b) { throw "$Quoi attendu $a, obtenu $b" }
}
function Vrai($Condition, [string]$Quoi) { if (!$Condition) { throw "faux : $Quoi" } }
# Vérifie qu'un bloc s'arrête avec ce code d'erreur, et rend l'exception.
function Refuse([string]$Code, [scriptblock]$Corps) {
  try { & $Corps | Out-Null } catch { if ($_.Exception.Data['code'] -cne $Code) { throw "code attendu $Code, obtenu $($_.Exception.Data['code']) : $($_.Exception.Message)" }; return }
  throw "aucune erreur, $Code attendu"
}
function Lire-Suivi([string]$Chemin) { return @([IO.File]::ReadAllLines($Chemin) | Where-Object { $_ } | ForEach-Object { ConvertFrom-Json $_ }) }

$noyau = [IO.Path]::Combine([IO.Path]::GetDirectoryName($PSScriptRoot), 'noyau')
. ([IO.Path]::Combine($noyau, 'Commun.ps1'))
foreach ($f in Get-ChildItem -LiteralPath $noyau -Filter '*.ps1' | Where-Object Name -ne 'Commun.ps1' | Sort-Object Name) { . $f.FullName }
$fichiers = @(Get-ChildItem -LiteralPath $PSScriptRoot -Filter '*.Tests.ps1' | Where-Object { $_.Name -like "$Filtre.Tests.ps1" } | Sort-Object Name)
foreach ($f in $fichiers) { . $f.FullName }
foreach ($e in $script:Echecs) { Write-Host "ECHEC $e" }
Write-Host "PowerShell $($PSVersionTable.PSVersion) : fichiers $($fichiers.Count), réussis $script:Reussis, échecs $($script:Echecs.Count), ignorés $script:Ignores"
if ($script:Echecs.Count -or !$script:Reussis) { exit 1 }
exit 0
