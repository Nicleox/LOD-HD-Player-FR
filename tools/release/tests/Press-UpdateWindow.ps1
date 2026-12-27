# For test_update_window.py: waits for a page of the updater's window, optionally saves a picture of it, and presses a button or key.
# Sends test input only to the updater under -Under. A focus read restores the previous foreground window.
param([int]$Under, [string]$Has, [string]$Press = '', [string]$Key = '', [string]$Picture = '', [int]$Seconds = 40, [switch]$Kill, [switch]$ReadFocus)
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)
Add-Type -AssemblyName UIAutomationClient,UIAutomationTypes,System.Drawing
Add-Type -Namespace Test -Name Native -MemberDefinition @'
[DllImport("user32.dll")] public static extern bool PostMessage(IntPtr w, uint m, IntPtr a, IntPtr b);
[DllImport("user32.dll")] public static extern bool PrintWindow(IntPtr w, IntPtr dc, uint flags);
[DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
[DllImport("user32.dll")] public static extern IntPtr GetForegroundWindow();
[DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr w);
[DllImport("user32.dll")] public static extern IntPtr GetWindow(IntPtr w, uint how);
'@
[void][Test.Native]::SetProcessDPIAware()
function Wait-Foreground([IntPtr]$Target, [string]$Failure) {
  $wait = [Diagnostics.Stopwatch]::StartNew()
  while ([Test.Native]::GetForegroundWindow() -ne $Target) {
    if ($wait.ElapsedMilliseconds -ge 2000) { throw $Failure }
    Start-Sleep -Milliseconds 20
  }
}
$clock = [Diagnostics.Stopwatch]::StartNew()
$seen = ''
while ($clock.Elapsed.TotalSeconds -lt $Seconds) {
  $all = @(Get-CimInstance Win32_Process -Property ProcessId,ParentProcessId,CommandLine)
  $ids = @($Under)
  do { $count = $ids.Count; $ids = @($ids + @($all | Where-Object { $_.ParentProcessId -in $ids } | ForEach-Object { [int]$_.ProcessId }) | Select-Object -Unique) } while ($ids.Count -gt $count)
  $child = $all | Where-Object { $_.ProcessId -in $ids -and $_.CommandLine -match 'Player-Window\.ps1' } | Select-Object -First 1
  if ($child) {
    $condition = [Windows.Automation.PropertyCondition]::new([Windows.Automation.AutomationElement]::ProcessIdProperty,[int]$child.ProcessId)
    $window = [Windows.Automation.AutomationElement]::RootElement.FindFirst('Children',$condition)
    if ($window) {
      try {
        $parts = @($window.FindAll('Descendants',[Windows.Automation.Condition]::TrueCondition))
        $seen = (@($parts | Where-Object { $_.Current.ControlType.ProgrammaticName -in 'ControlType.Text','ControlType.Button','ControlType.Hyperlink' } | ForEach-Object { $_.Current.Name }) | Select-Object -Unique) -join "`n"
      } catch { continue }
      if ($seen.Contains($Has)) {
        $handle = [IntPtr]$window.Current.NativeWindowHandle
        # Longer than the moment in which a new page doesn't take answers yet
        Start-Sleep -Milliseconds 600
        # The page may have been changing while it was read.
        $parts = @($window.FindAll('Descendants',[Windows.Automation.Condition]::TrueCondition))
        # Whether it lies over the window the player is working in: that one is found below it.
        $front = [Test.Native]::GetForegroundWindow()
        $below = $handle
        while ($front -ne [IntPtr]::Zero -and $below -ne [IntPtr]::Zero -and $below -ne $front) { $below = [Test.Native]::GetWindow($below,2) }
        $over = $front -ne [IntPtr]::Zero -and $front -ne $handle -and $below -eq $front
        if ($Picture) {
          $box = $window.Current.BoundingRectangle
          $bitmap = [Drawing.Bitmap]::new([int]$box.Width,[int]$box.Height)
          $graphics = [Drawing.Graphics]::FromImage($bitmap)
          $dc = $graphics.GetHdc()
          [void][Test.Native]::PrintWindow($handle,$dc,2)
          $graphics.ReleaseHdc($dc)
          $bitmap.Save($Picture)
        }
        $buttons = @($parts | Where-Object { $_.Current.ControlType.ProgrammaticName -eq 'ControlType.Button' -and $_.Current.AutomationId -cmatch '^[a-z]+$' })
        # Preserve the unsolicited z-order observation above. Keyboard focus is
        # meaningful only while this window is active. Activate the top-level
        # window, never the button whose focus the caller is testing.
        $restore = $ReadFocus -and $front -ne $handle
        if ($restore -and $front -eq [IntPtr]::Zero) { throw "No foreground window to restore on page: $Has" }
        try {
          if ($restore) {
            try { $window.SetFocus() }
            catch { throw "Windows refused to activate the updater on page '$Has': $_" }
            Wait-Foreground $handle "Windows did not activate the updater on page '$Has'."
          }
          $focus = @($buttons | Where-Object { $_.Current.HasKeyboardFocus } | ForEach-Object { $_.Current.AutomationId })
          if ($ReadFocus -and [Test.Native]::GetForegroundWindow() -ne $handle) {
            throw "The updater lost foreground activation while reading focus on page '$Has'."
          }
          $answer = @{ text=$seen; buttons=@($buttons | ForEach-Object { $_.Current.AutomationId }); focus=$focus; background=($front -ne [IntPtr]::Zero -and $front -ne $handle); front=($front -eq $handle); over=$over; width=$window.Current.BoundingRectangle.Width; ms=$clock.ElapsedMilliseconds }
          if ($Kill) { Stop-Process -Id $child.ProcessId -Force }
          elseif ($Press) {
            $button = @($buttons | Where-Object { $_.Current.AutomationId -ceq $Press })
            if ($button.Count -ne 1) { throw "No such button: $Press" }
            $button[0].GetCurrentPattern([Windows.Automation.InvokePattern]::Pattern).Invoke()
          } elseif ($Key -eq 'Close') { [void][Test.Native]::PostMessage($handle,0x10,[IntPtr]::Zero,[IntPtr]::Zero) }
          elseif ($Key) {
            $code = @{ Enter=13; Esc=27; Tab=9; Y=89; N=78; Space=32 }[$Key]
            [void][Test.Native]::PostMessage($handle,0x100,[IntPtr]$code,[IntPtr]1)
            [void][Test.Native]::PostMessage($handle,0x101,[IntPtr]$code,[IntPtr]::new(3221225473))
            if ($restore -and $Key -eq 'Tab') {
              # Tab has no page reply. Let WPF handle the posted key before deactivation.
              while (@($buttons | Where-Object { $_.Current.HasKeyboardFocus -and $_.Current.AutomationId -notin $focus }).Count -eq 0) {
                if ($clock.Elapsed.TotalSeconds -ge $Seconds) { throw "Tab did not move focus on page '$Has'." }
                Start-Sleep -Milliseconds 20
              }
            }
          }
        } finally {
          if ($restore) {
            if ([Test.Native]::GetForegroundWindow() -ne $front) {
              [void][Test.Native]::SetForegroundWindow($front)
            }
            Wait-Foreground $front "Windows did not restore the previous foreground window after page '$Has'."
          }
        }
        $answer | ConvertTo-Json -Compress
        exit 0
      }
    }
  }
  Start-Sleep -Milliseconds 150
}
Write-Output (@{ missing=$Has; text=$seen } | ConvertTo-Json -Compress)
exit 1
