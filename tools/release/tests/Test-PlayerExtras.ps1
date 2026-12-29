#requires -Version 5.1
# 60 FPS (Experimental), 120 FPS (Experimental), HD Effects and the thank-you card: everything that needs no pack and no game.
param([Parameter(Mandatory)][string]$Scratch)
$ErrorActionPreference = 'Stop'
$release = Split-Path $PSScriptRoot
. (Join-Path $release 'Scenery-Configuration.ps1')
. (Join-Path $PSScriptRoot 'Test-Folder.ps1')
Assert-TestFolder $Scratch
if (Test-Path -LiteralPath $Scratch) { throw 'Choose an unused test directory.' }
[void][IO.Directory]::CreateDirectory($Scratch)
function Assert-Case($Value,$Name) { if (!$Value) { throw "Failed: $Name" }; Write-Output "PASS $Name" }

# The launcher's own function, taken from the shipping script.
$tokens = $errors = $null
$tree = [Management.Automation.Language.Parser]::ParseFile((Join-Path $release 'Launch-HDRelease.ps1'),[ref]$tokens,[ref]$errors)
if ($errors.Count) { throw $errors[0] }
foreach ($fn in $tree.FindAll({param($n) $n -is [Management.Automation.Language.FunctionDefinitionAst] -and $n.Name -in 'Get-OrdinaryPath','Assert-Disjoint','Get-ExtrasArguments'},$true)) {
  . ([scriptblock]::Create($fn.Extent.Text.Replace('$PSScriptRoot',("'" + $release.Replace("'","''") + "'"))))
}
$main = $tree.Extent.Text
Assert-Case ($main -match "Get-ExtrasArguments \`$stateRoot \`$Native\.IsPresent") 'the launcher asks for the extras with the Native flag'

function New-State([string]$Name,[string]$Json) {
  $dir = Join-Path $Scratch $Name
  [void][IO.Directory]::CreateDirectory($dir)
  if ($null -ne $Json) { [IO.File]::WriteAllText((Join-Path $dir 'scenery.json'),$Json,[Text.UTF8Encoding]::new($false)) }
  return $dir
}
$fx = '-Dhdbattle.effects=math'
$on = '-Dhdbattle.fps=60 -Dhdbattle.gpuskin=all'
$on120 = '-Dhdbattle.fps=120 -Dhdbattle.gpuskin=all'
$onFx = "$on $fx"
$on120Fx = "$on120 $fx"
function Extras($State,[bool]$Native=$false) { (@(Get-ExtrasArguments $State $Native) -join ' ') }

# Default: FPS off and everything that must keep FPS off; HD Effects on unless schemaVersion is 2 and hdEffects is a real false
Assert-Case ((Extras (New-State 'none' $null)) -ceq $fx) 'no profile: 60/120 FPS off, HD Effects on'
Assert-Case ((Extras (Join-Path $Scratch 'none') $true) -ceq '') 'no profile in Play Native: nothing passed'
Assert-Case ((Extras (New-State 'old' '{"schemaVersion":2,"enabled":true,"packRoot":"X:\\p","preset":"custom","modules":[]}')) -ceq $fx) 'old profile without the fields: FPS off, HD Effects on'
Assert-Case ((Extras (New-State 'false' '{"schemaVersion":2,"enabled":false,"smoothBattles":false}')) -ceq $fx) 'field false: FPS off, HD Effects on'
Assert-Case ((Extras (New-State 'false120' '{"schemaVersion":2,"enabled":false,"smoothBattles120":false}')) -ceq $fx) '120 FPS field false: FPS off, HD Effects on'
foreach ($bad in '"true"','1','0','null','[true]','{"a":true}') {
  Assert-Case ((Extras (New-State ('bad' + [Guid]::NewGuid().ToString('N')) ('{"schemaVersion":2,"enabled":false,"smoothBattles":' + $bad + '}'))) -ceq $fx) "field $bad is not a real true: FPS off, HD Effects on"
  Assert-Case ((Extras (New-State ('bad120' + [Guid]::NewGuid().ToString('N')) ('{"schemaVersion":2,"enabled":false,"smoothBattles120":' + $bad + '}'))) -ceq $fx) "120 FPS field $bad is not a real true: FPS off, HD Effects on"
}
Assert-Case ((Extras (New-State 'v3' '{"schemaVersion":3,"enabled":false,"smoothBattles":true}')) -ceq $fx) 'unknown profile version: FPS off, HD Effects on'
Assert-Case ((Extras (New-State 'v3_120' '{"schemaVersion":3,"enabled":false,"smoothBattles120":true}')) -ceq $fx) 'unknown profile version for 120 FPS: FPS off, HD Effects on'
Assert-Case ((Extras (New-State 'legacy' '{"smoothBattles":true,"disc1":"x"}')) -ceq $fx) 'legacy profile without a version: FPS off, HD Effects on'
Assert-Case ((Extras (New-State 'legacy120' '{"smoothBattles120":true,"disc1":"x"}')) -ceq $fx) 'legacy profile without a version for 120 FPS: FPS off, HD Effects on'
Assert-Case ((Extras (New-State 'broken' '{"schemaVersion":2,')) -ceq $fx) 'unreadable profile: FPS off, HD Effects on, no error'
Assert-Case ((Extras (Join-Path $Scratch 'broken') $true) -ceq '') 'unreadable profile in Play Native: nothing passed'
Assert-Case ((Extras (New-State 'array' '[]')) -ceq $fx) 'profile that is not an object: FPS off, HD Effects on, no error'

# On
Assert-Case ((Extras (New-State 'nopack' '{"schemaVersion":2,"enabled":false,"packRoot":"","preset":"off","smoothBattles":true,"modules":[]}')) -ceq $onFx) 'on without any pack (HD Effects on by default)'
Assert-Case ((Extras (New-State 'withpack' '{"schemaVersion":2,"enabled":true,"packRoot":"X:\\p","preset":"custom","smoothBattles":true,"modules":[{"id":"hd_markers","file":"mods\\x.jar","sha256":"0","enabled":true}]}')) -ceq $onFx) 'on beside a pack profile (the pack part is tested by the launcher cases)'
Assert-Case ((Extras (New-State 'nativeon' '{"schemaVersion":2,"enabled":false,"smoothBattles":true}') $true) -ceq '') 'Play Native never gets it, whatever is saved'
Assert-Case ((Extras (Join-Path $Scratch 'nopack') $false) -ceq $onFx) 'the same saved profile gives it to Play HD'

# 120 FPS on, both on, old settings unchanged
Assert-Case ((Extras (New-State 'nopack120' '{"schemaVersion":2,"enabled":false,"packRoot":"","preset":"off","smoothBattles":false,"smoothBattles120":true,"modules":[]}')) -ceq $on120Fx) '120 FPS on without any pack (HD Effects on by default)'
Assert-Case ((Extras (New-State 'withpack120' '{"schemaVersion":2,"enabled":true,"packRoot":"X:\\p","preset":"custom","smoothBattles120":true,"modules":[{"id":"hd_markers","file":"mods\\x.jar","sha256":"0","enabled":true}]}')) -ceq $on120Fx) '120 FPS on beside a pack profile'
Assert-Case ((Extras (New-State 'nativeon120' '{"schemaVersion":2,"enabled":false,"smoothBattles120":true}') $true) -ceq '') 'Play Native never gets 120 FPS, whatever is saved'
Assert-Case ((Extras (Join-Path $Scratch 'nopack120') $false) -ceq $on120Fx) 'the same saved profile gives 120 FPS to Play HD'
$bothState = New-State 'bothon' '{"schemaVersion":2,"enabled":false,"packRoot":"","preset":"off","smoothBattles":true,"smoothBattles120":true,"modules":[]}'
$bothObj = Read-SceneryJson (Join-Path $bothState 'scenery.json')
Assert-Case ((Extras $bothState) -ceq $onFx) 'both saved on: launcher uses 60 FPS and HD Effects'
Assert-Case ((Extras $bothState $true) -ceq '') 'both saved on: Play Native ignores all'
Assert-Case ((Get-SmoothBattles $bothObj) -and !(Get-SmoothBattles120 $bothObj) -and (Get-HdEffects $bothObj)) 'both saved on: helpers select 60 FPS, clear 120 FPS and keep HD Effects on'
$old60State = New-State 'old60' '{"schemaVersion":2,"enabled":false,"smoothBattles":true}'
$old60Before = [Convert]::ToBase64String([IO.File]::ReadAllBytes((Join-Path $old60State 'scenery.json')))
$old60Obj = Read-SceneryJson (Join-Path $old60State 'scenery.json')
Assert-Case ((Get-SmoothBattles $old60Obj) -and !(Get-SmoothBattles120 $old60Obj) -and (Get-HdEffects $old60Obj) -and (Extras $old60State) -ceq $onFx) 'old 60 FPS profile without new entries keeps 60 FPS on, 120 FPS off and HD Effects on'
Assert-Case (([Convert]::ToBase64String([IO.File]::ReadAllBytes((Join-Path $old60State 'scenery.json')))) -ceq $old60Before) 'reading old settings does not rewrite the file'

# HD Effects: on unless schemaVersion is 2 and hdEffects is a real false
Assert-Case ((Extras (New-State 'fxon' '{"schemaVersion":2,"enabled":false,"packRoot":"","preset":"off","hdEffects":true,"modules":[]}')) -ceq $fx) 'HD Effects true without any pack'
Assert-Case ((Extras (New-State 'fxoff' '{"schemaVersion":2,"enabled":false,"packRoot":"","preset":"off","hdEffects":false,"modules":[]}')) -ceq '') 'HD Effects false alone passes nothing'
Assert-Case ((Extras (New-State 'fxoffv3' '{"schemaVersion":3,"enabled":false,"hdEffects":false}')) -ceq $fx) 'HD Effects false with schemaVersion 3 stays on'
Assert-Case ((Extras (New-State 'fxofflegacy' '{"hdEffects":false,"disc1":"x"}')) -ceq $fx) 'HD Effects false with legacy profile stays on'
foreach ($bad in '"false"','"true"','1','0','null','[false]','{"a":false}') {
  Assert-Case ((Extras (New-State ('badfx' + [Guid]::NewGuid().ToString('N')) ('{"schemaVersion":2,"enabled":false,"hdEffects":' + $bad + '}'))) -ceq $fx) "HD Effects field $bad is not a real false: on"
}
Assert-Case ((Extras (New-State 'fxon60' '{"schemaVersion":2,"enabled":false,"smoothBattles":true,"hdEffects":true}')) -ceq $onFx) 'HD Effects on with 60 FPS'
Assert-Case ((Extras (New-State 'fxoff60' '{"schemaVersion":2,"enabled":false,"smoothBattles":true,"hdEffects":false}')) -ceq $on) 'HD Effects off with 60 FPS'
Assert-Case ((Extras (New-State 'fxon120' '{"schemaVersion":2,"enabled":false,"smoothBattles120":true,"hdEffects":true}')) -ceq $on120Fx) 'HD Effects on with 120 FPS'
Assert-Case ((Extras (New-State 'fxoff120' '{"schemaVersion":2,"enabled":false,"smoothBattles120":true,"hdEffects":false}')) -ceq $on120) 'HD Effects off with 120 FPS'
Assert-Case ((Extras (New-State 'fxoffboth' '{"schemaVersion":2,"enabled":false,"smoothBattles":true,"smoothBattles120":true,"hdEffects":false}')) -ceq $on) 'HD Effects off with both FPS on uses 60 FPS only'
Assert-Case ((Extras (New-State 'fxnativeon' '{"schemaVersion":2,"enabled":false,"hdEffects":true}') $true) -ceq '') 'Play Native never gets HD Effects when saved on'
Assert-Case ((Extras (New-State 'fxnativeoff' '{"schemaVersion":2,"enabled":false,"hdEffects":false}') $true) -ceq '') 'Play Native passes nothing when HD Effects is saved off'
Assert-Case ((Extras (New-State 'fxpack' '{"schemaVersion":2,"enabled":true,"packRoot":"X:\\p","preset":"custom","hdEffects":true,"modules":[{"id":"hd_markers","file":"mods\\x.jar","sha256":"0","enabled":true}]}')) -ceq $fx) 'HD Effects on beside a pack profile'

# Saving and an older Player
$state = New-State 'save' $null
Save-SceneryProfile $state '' @() @() 'off' $true
$saved = Read-SceneryJson (Join-Path $state 'scenery.json')
Assert-Case ($saved.schemaVersion -eq 2 -and !$saved.enabled -and $saved.smoothBattles -eq $true -and !$saved.PSObject.Properties['smoothBattles120'] -and $saved.hdEffects -is [bool] -and $saved.hdEffects -eq $true -and $saved.packRoot -ceq '' -and @($saved.modules).Count -eq 0) 'save with no pack writes the field, hdEffects true, and a pack-free profile'
Assert-Case ((Get-SmoothBattles $saved) -and !(Get-SmoothBattles120 $saved) -and (Get-HdEffects $saved)) 'saved field reads back on with 120 FPS off and HD Effects on'
Assert-Case ((Extras $state) -ceq $onFx) 'saved no-pack profile launches with 60 FPS and HD Effects'
Save-SceneryProfile $state '' @() @() 'off' $false $true $true
$saved120 = Read-SceneryJson (Join-Path $state 'scenery.json')
Assert-Case ($saved120.schemaVersion -eq 2 -and !$saved120.enabled -and $saved120.smoothBattles -eq $false -and $saved120.smoothBattles120 -eq $true -and $saved120.hdEffects -is [bool] -and $saved120.hdEffects -eq $true -and $saved120.packRoot -ceq '' -and @($saved120.modules).Count -eq 0) 'save 120 FPS with no pack writes smoothBattles120, hdEffects true, and a pack-free profile'
Assert-Case (!(Get-SmoothBattles $saved120) -and (Get-SmoothBattles120 $saved120) -and (Get-HdEffects $saved120)) 'saved 120 FPS reads back on with 60 FPS off and HD Effects on'
Assert-Case ((Extras $state) -ceq $on120Fx) 'saved no-pack 120 FPS profile launches with 120 FPS and HD Effects'
Save-SceneryProfile $state '' @() @() 'off' $true $true $true
$savedBoth = Read-SceneryJson (Join-Path $state 'scenery.json')
Assert-Case ($savedBoth.smoothBattles -eq $true -and !$savedBoth.PSObject.Properties['smoothBattles120'] -and $savedBoth.hdEffects -eq $true -and (Extras $state) -ceq $onFx) 'saving both on keeps 60 FPS, drops 120 FPS and defaults HD Effects on'
Save-SceneryProfile $state '' @() @() 'off'
$savedOff = Read-SceneryJson (Join-Path $state 'scenery.json')
Assert-Case (!(Get-SmoothBattles $savedOff) -and !(Get-SmoothBattles120 $savedOff) -and !$savedOff.PSObject.Properties['smoothBattles120'] -and $savedOff.hdEffects -is [bool] -and $savedOff.hdEffects -eq $true -and (Get-HdEffects $savedOff) -and (Extras $state) -ceq $fx) 'saving without choices writes FPS off and HD Effects true'
Save-SceneryProfile $state '' @() @() 'off' $false $true $false $false
$savedFxOff = Read-SceneryJson (Join-Path $state 'scenery.json')
Assert-Case ($savedFxOff.PSObject.Properties['hdEffects'] -and $savedFxOff.hdEffects -is [bool] -and $savedFxOff.hdEffects -eq $false -and !(Get-HdEffects $savedFxOff) -and (Extras $state) -ceq '') 'saving HD Effects false writes false and launches without the argument'
Save-SceneryProfile $state '' @() @() 'off' $false $true $false $true
$savedFxOn = Read-SceneryJson (Join-Path $state 'scenery.json')
Assert-Case ($savedFxOn.PSObject.Properties['hdEffects'] -and $savedFxOn.hdEffects -is [bool] -and $savedFxOn.hdEffects -eq $true -and (Get-HdEffects $savedFxOn) -and (Extras $state) -ceq $fx) 'saving HD Effects true writes true and launches with the argument'
Save-SceneryProfile $state '' @() @() 'off' $true $true $false $false
Assert-Case ((Extras $state) -ceq $on) 'saving 60 FPS on with HD Effects false launches with 60 FPS only'
Save-SceneryProfile $state '' @() @() 'off' $false $true $true $false
Assert-Case ((Extras $state) -ceq $on120) 'saving 120 FPS on with HD Effects false launches with 120 FPS only'
Save-SceneryProfile $state '' @() @() 'off' $false $true $true $true
Assert-Case ((Extras $state) -ceq $on120Fx) 'saving 120 FPS on with HD Effects true launches with both'
Assert-Case (!(Get-SmoothBattles ([pscustomobject]@{a=1})) -and !(Get-SmoothBattles120 ([pscustomobject]@{a=1})) -and (Get-HdEffects ([pscustomobject]@{a=1}))) 'missing fields: FPS off, HD Effects on'
Assert-Case (!(Get-SmoothBattles $null) -and !(Get-SmoothBattles120 $null) -and (Get-HdEffects $null)) 'no profile: FPS off, HD Effects on'
foreach ($badVal in 'true',1,0,$null,[bool[]]@($true),([pscustomobject]@{a=$true})) {
  Assert-Case (!(Get-SmoothBattles120 ([pscustomobject]@{smoothBattles=$false;smoothBattles120=$badVal}))) "Get-SmoothBattles120 treats $badVal as off"
}
foreach ($badVal in 'false','true',1,0,$null,[bool[]]@($false),([pscustomobject]@{a=$false})) {
  Assert-Case ((Get-HdEffects ([pscustomobject]@{hdEffects=$badVal}))) "Get-HdEffects treats $badVal as on"
}
Assert-Case ((Get-HdEffects ([pscustomobject]@{hdEffects=$true})) -and !(Get-HdEffects ([pscustomobject]@{hdEffects=$false}))) 'Get-HdEffects reads real true as on and real false as off'
# An older Player reads only the fields it knows. This profile has enabled=false, so it stops before packRoot or the new field is used.
$older = '{"schemaVersion":2,"enabled":false,"packRoot":"","preset":"off","smoothBattles":true,"modules":[]}' | ConvertFrom-Json
Assert-Case ($older.schemaVersion -eq 2 -and $older.enabled -is [bool] -and !$older.enabled) 'an older launcher sees a normal disabled version 2 profile'
$older120 = '{"schemaVersion":2,"enabled":false,"packRoot":"","preset":"off","smoothBattles":false,"smoothBattles120":true,"modules":[]}' | ConvertFrom-Json
Assert-Case ($older120.schemaVersion -eq 2 -and $older120.enabled -is [bool] -and !$older120.enabled) 'an older launcher sees a normal disabled version 2 profile with 120 FPS'
$olderFx = '{"schemaVersion":2,"enabled":false,"packRoot":"","preset":"off","smoothBattles":false,"hdEffects":false,"modules":[]}' | ConvertFrom-Json
Assert-Case ($olderFx.schemaVersion -eq 2 -and $olderFx.enabled -is [bool] -and !$olderFx.enabled) 'an older launcher sees a normal disabled version 2 profile with hdEffects'

# The thank-you card
Assert-Case ((Get-SaveNotice @()) -ceq 'message' -and (Get-SaveNotice $null) -ceq 'message') 'card is not shown with no pack module'
Assert-Case ((Get-SaveNotice @([pscustomobject]@{id='hd_markers'})) -ceq 'card') 'card is shown when a pack module is on'
$approved = @'
  __ _  _ __ ___    __ _  ____
 / _` || '_ ` _ \  / _` ||_  /
| (_| || | | | | || (_| | / /
 \__, ||_| |_| |_| \__, |/___|
    |_|               |_|

  ~ * ~  T H A N K   Y O U  ~ * ~

The 4K backgrounds, title screen, menus, text and
dialogue boxes, chapter titles, markers, save point
glow, battle HUD and battle text are all the work of
qmqz, who made them and shared them with the community.

Endiness has never looked this good.

[ Visit qmqz on GitHub ]            [ Close ]

Your settings are saved. Open Play HD to start the game.
'@
$approved = ($approved -replace "\r?\n","`r`n").TrimEnd()
$afterSave = Get-ThankYouCardText $true
$fromLink = Get-ThankYouCardText $false
Assert-Case ($afterSave -ceq $approved) 'card text after Save is the approved wording, backticks intact'
Assert-Case ($fromLink -ceq $approved.Substring(0,$approved.IndexOf("`r`n`r`nYour settings")) -and $fromLink -notmatch 'Your settings are saved') 'card text from the link leaves out the last line'
Assert-Case ($afterSave -match [regex]::Escape('/ _` || ''_ ` _ \')) 'card art keeps its backticks'

Add-Type -AssemblyName System.Windows.Forms
$opened = [Collections.Generic.List[string]]::new()
$card = New-ThankYouCard $true { param($address) $opened.Add($address) }
try {
  $art = $card.Controls.Find('cardArt',$true)[0]
  $visit = $card.Controls.Find('cardVisit',$true)[0]
  $close = $card.Controls.Find('cardClose',$true)[0]
  $footer = $card.Controls.Find('cardFooter',$true)[0]
  Assert-Case ($art.Text.StartsWith('  __ _  _ __ ___') -and $art.Text.Contains('T H A N K   Y O U') -and $art.Text.Contains('Endiness has never looked this good.') -and !$art.Text.Contains('Visit qmqz')) 'card shows the art and message above the buttons'
  Assert-Case ($footer.Text -ceq 'Your settings are saved. Open Play HD to start the game.') 'card after Save shows the settings line'
  Assert-Case ($visit.Text -ceq 'Visit qmqz on GitHub' -and $close.Text -ceq 'Close') 'card buttons use the approved labels'
  Assert-Case ($art.Font.Name -ceq 'Consolas' -and $art.ForeColor.R -gt 200 -and $art.ForeColor.B -lt 120 -and $card.BackColor.R -lt 40 -and $card.BackColor.G -lt 40) 'card is dark with gold monospace type'
  Assert-Case ($card.CancelButton -eq $close) 'Escape closes the card'
  Assert-Case ($card.AcceptButton -eq $close -and $card.ActiveControl -eq $close -and $close.TabIndex -lt $visit.TabIndex) 'Close is the default and first-focused button, so Enter never opens the link'
  $panelControl = $art.Parent
  Assert-Case ($card.Padding.Left -ge 20 -and $card.Padding.Left -eq $card.Padding.Right -and $card.Padding.Top -eq $card.Padding.Left -and $card.Padding.Bottom -eq $card.Padding.Left -and $panelControl.Dock -eq 'Fill') 'card has even padding on all four sides'
  Assert-Case ($art.Margin.Left -eq 0 -and $visit.Margin.Left -eq 0 -and $visit.Parent.Margin.Left -eq 0 -and $footer.Margin.Left -eq 0) 'text and buttons share one left edge'
  Assert-Case ($card.AutoSize -and $card.AutoScaleMode -eq 'Dpi' -and $art.AutoSize -and $card.Font.SizeInPoints -ge 11) 'card sizes itself from the text and scales with the display'
  Assert-Case ($opened.Count -eq 0) 'the link is not opened when the card is built'
  $click = { param($b) $b.GetType().GetMethod('OnClick',[Reflection.BindingFlags]'NonPublic,Instance').Invoke($b,@([EventArgs]::Empty)) | Out-Null }
  & $click $visit
  Assert-Case ($opened.Count -eq 1 -and $opened[0] -ceq 'https://github.com/qmqz') 'the link opens only on click, to the qmqz profile'
} finally { $card.Dispose() }
$plain = New-ThankYouCard $false $null
try {
  Assert-Case ($plain.Controls.Find('cardFooter',$true).Count -eq 0) 'card from the link has no settings line'
} finally { $plain.Dispose() }
$failing = New-ThankYouCard $true { throw 'no browser' }
try {
  $failVisit = $failing.Controls.Find('cardVisit',$true)[0]
  $click = { param($b) $b.GetType().GetMethod('OnClick',[Reflection.BindingFlags]'NonPublic,Instance').Invoke($b,@([EventArgs]::Empty)) | Out-Null }
  & $click $failVisit
  Assert-Case ($failing.Controls.Find('cardFooter',$true)[0].Text -match 'Could not open the link') 'a link that cannot open shows a message and does not throw'
} finally { $failing.Dispose() }
Write-Output 'PASS player extras'
