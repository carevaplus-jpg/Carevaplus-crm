<#
  JARVIS PC Link 0.9.0
  Lets JARVIS on your phone control this Windows computer over your home Wi-Fi.

  - It only answers phones on your home network, and only with the code shown when it starts.
  - It only does a fixed list of things: lock, sleep, shut down or restart (your phone asks you
    first), volume and music keys, open a web page, open an app from your Start menu, search,
    show the desktop, take a screenshot, read the battery and show a message.
    0.9.0: find files in your Documents, Desktop, Downloads and Pictures and open one, type
    words into the window in front, read the clipboard, and say which window is in front.
  - It never runs commands you type, and it keeps no history.
  Close this window to stop it.
#>
param([int]$Port = 0, [switch]$TestMode, [switch]$NewCode)

$ErrorActionPreference = 'Stop'
$Version = '0.9.0'
$dir = Join-Path ([Environment]::GetFolderPath('ApplicationData')) 'JARVIS-PC-Link'
if (-not $dir -or $dir -eq 'JARVIS-PC-Link') { $dir = Join-Path $HOME '.jarvis-pc-link' }
New-Item -ItemType Directory -Force -Path $dir | Out-Null
$cfgFile = Join-Path $dir 'config.json'

function New-Code {
  # Works on Windows PowerShell 5.1 (.NET Framework) and PowerShell 7.
  $rng = New-Object System.Security.Cryptography.RNGCryptoServiceProvider
  $bytes = New-Object byte[] 6; $digits = ''
  while ($digits.Length -lt 6) { $rng.GetBytes($bytes); foreach ($b in $bytes) { if ($b -lt 250 -and $digits.Length -lt 6) { $digits += [string]($b % 10) } } }
  $rng.Dispose(); return $digits
}

$cfg = $null
if ((Test-Path $cfgFile) -and -not $NewCode) { try { $cfg = Get-Content $cfgFile -Raw | ConvertFrom-Json } catch { $cfg = $null } }
if (-not $cfg -or -not $cfg.code) { $cfg = [pscustomobject]@{ code = (New-Code); port = 8765 } }
if ($Port -gt 0) { $cfg.port = $Port }
$cfg | ConvertTo-Json | Set-Content -Path $cfgFile -Encoding UTF8

function Test-HomeAddress([System.Net.IPAddress]$ip) {
  if ($ip.IsIPv4MappedToIPv6) { $ip = $ip.MapToIPv4() }
  if ([System.Net.IPAddress]::IsLoopback($ip)) { return $true }
  if ($ip.AddressFamily -ne 'InterNetwork') { return $false }
  $b = $ip.GetAddressBytes()
  return ($b[0] -eq 10) -or ($b[0] -eq 172 -and $b[1] -ge 16 -and $b[1] -le 31) -or ($b[0] -eq 192 -and $b[1] -eq 168)
}

function Get-HomeAddresses {
  [System.Net.NetworkInformation.NetworkInterface]::GetAllNetworkInterfaces() |
    Where-Object { $_.OperationalStatus -eq 'Up' } |
    ForEach-Object { $_.GetIPProperties().UnicastAddresses } |
    ForEach-Object { $_.Address } |
    Where-Object { $_.AddressFamily -eq 'InterNetwork' -and -not [System.Net.IPAddress]::IsLoopback($_) -and (Test-HomeAddress $_) } |
    ForEach-Object { $_.ToString() } | Select-Object -Unique
}

# ---------- What JARVIS can do ----------

$onWindows = $PSVersionTable.PSEdition -eq 'Desktop' -or $IsWindows
if ($onWindows -and -not $TestMode) {
  Add-Type -Namespace Jarvis -Name Keys -MemberDefinition '[DllImport("user32.dll")] public static extern void keybd_event(byte vk, byte scan, uint flags, System.UIntPtr extra);'
  Add-Type -Namespace Jarvis -Name Win -MemberDefinition '[DllImport("user32.dll")] public static extern System.IntPtr GetForegroundWindow(); [DllImport("user32.dll", CharSet = CharSet.Unicode)] public static extern int GetWindowText(System.IntPtr h, System.Text.StringBuilder s, int n);'
}

function Send-Key([byte]$vk) {
  if ($TestMode) { return }
  [Jarvis.Keys]::keybd_event($vk, 0, 0, [UIntPtr]::Zero)
  [Jarvis.Keys]::keybd_event($vk, 0, 2, [UIntPtr]::Zero)
}

function Find-StartApp([string]$name) {
  $n = $name.Trim().ToLowerInvariant()
  if (-not $n) { return $null }
  $roots = @([Environment]::GetFolderPath('CommonStartMenu'), [Environment]::GetFolderPath('StartMenu')) | Where-Object { $_ }
  $links = foreach ($r in $roots) { if (Test-Path $r) { Get-ChildItem -Path $r -Recurse -Include *.lnk, *.url -ErrorAction SilentlyContinue } }
  $links = @($links | Where-Object { $_.BaseName -notmatch 'uninstall|readme|help' })
  $pick = $links | Where-Object { $_.BaseName.ToLowerInvariant() -eq $n } | Select-Object -First 1
  if (-not $pick) { $pick = $links | Where-Object { $_.BaseName.ToLowerInvariant().StartsWith($n) } | Select-Object -First 1 }
  if (-not $pick) { $pick = $links | Where-Object { $_.BaseName.ToLowerInvariant().Contains($n) } | Select-Object -First 1 }
  return $pick
}

function Invoke-JarvisAction([string]$action, [string]$value) {
  switch ($action) {
    'ping' { return "Connected to $env:COMPUTERNAME." }
    'lock' { if (-not $TestMode) { rundll32.exe user32.dll,LockWorkStation }; return 'Locked your computer.' }
    'sleep' {
      if (-not $TestMode) { Add-Type -AssemblyName System.Windows.Forms; [void][System.Windows.Forms.Application]::SetSuspendState('Suspend', $false, $false) }
      return 'Putting your computer to sleep.'
    }
    'shutdown' { if (-not $TestMode) { shutdown.exe /s /t 30 /c "JARVIS: shutting down in 30 seconds. Say 'cancel the shutdown' to stop it." }; return 'Shutting down in 30 seconds. Say "cancel the shutdown" to stop it.' }
    'restart' { if (-not $TestMode) { shutdown.exe /r /t 30 /c "JARVIS: restarting in 30 seconds." }; return 'Restarting in 30 seconds.' }
    'cancel_shutdown' { if (-not $TestMode) { shutdown.exe /a 2>$null }; return 'Cancelled the shutdown.' }
    'volume_up' { 1..5 | ForEach-Object { Send-Key 0xAF }; return 'Computer volume up.' }
    'volume_down' { 1..5 | ForEach-Object { Send-Key 0xAE }; return 'Computer volume down.' }
    'mute' { Send-Key 0xAD; return 'Toggled mute on your computer.' }
    'play_pause' { Send-Key 0xB3; return 'Play or pause on your computer.' }
    'next' { Send-Key 0xB0; return 'Next track on your computer.' }
    'previous' { Send-Key 0xB1; return 'Previous track on your computer.' }
    'open_url' {
      $u = $null
      if (-not [Uri]::TryCreate($value.Trim(), 'Absolute', [ref]$u) -or ($u.Scheme -ne 'https' -and $u.Scheme -ne 'http')) { return 'I can only open web addresses that start with http or https.' }
      if (-not $TestMode) { Start-Process $u.AbsoluteUri }
      return "Opened $($u.Host) on your computer."
    }
    'search' {
      if (-not $value.Trim()) { return 'What should I search for?' }
      $q = [Uri]::EscapeDataString($value.Trim())
      if (-not $TestMode) { Start-Process "https://www.google.com/search?q=$q" }
      return "Searching for $($value.Trim()) on your computer."
    }
    'open_app' {
      $link = Find-StartApp $value
      if (-not $link) { return "I couldn't find $value in your Start menu." }
      if (-not $TestMode) { Start-Process -FilePath $link.FullName }
      return "Opening $($link.BaseName) on your computer."
    }
    'show_desktop' { if (-not $TestMode) { (New-Object -ComObject Shell.Application).ToggleDesktop() }; return 'Showing the desktop.' }
    'screenshot' {
      $pics = [Environment]::GetFolderPath('MyPictures'); if (-not $pics) { $pics = $dir }
      $file = Join-Path $pics ("JARVIS screenshot " + (Get-Date -Format 'yyyy-MM-dd HH.mm.ss') + '.png')
      if (-not $TestMode) {
        Add-Type -AssemblyName System.Windows.Forms, System.Drawing
        $b = [System.Windows.Forms.SystemInformation]::VirtualScreen
        $bmp = New-Object System.Drawing.Bitmap $b.Width, $b.Height
        $g = [System.Drawing.Graphics]::FromImage($bmp); $g.CopyFromScreen($b.Left, $b.Top, 0, 0, $bmp.Size)
        $bmp.Save($file, [System.Drawing.Imaging.ImageFormat]::Png); $g.Dispose(); $bmp.Dispose()
      }
      return 'Saved a screenshot in your Pictures folder.'
    }
    'battery' {
      if ($TestMode) { return 'Battery check (test mode).' }
      $bat = Get-CimInstance Win32_Battery -ErrorAction SilentlyContinue | Select-Object -First 1
      if (-not $bat) { return "This computer has no battery; it's on mains power." }
      $plug = if ($bat.BatteryStatus -eq 2) { ', charging' } else { '' }
      return "Your computer's battery is at $($bat.EstimatedChargeRemaining) percent$plug."
    }
    'say' {
      $text = $value.Trim(); if ($text.Length -gt 300) { $text = $text.Substring(0, 300) }
      if (-not $text) { return 'What should I show on the screen?' }
      if (-not $TestMode) {
        Add-Type -AssemblyName System.Windows.Forms, System.Drawing
        $n = New-Object System.Windows.Forms.NotifyIcon
        $n.Icon = [System.Drawing.SystemIcons]::Information; $n.Visible = $true
        $n.ShowBalloonTip(8000, 'JARVIS', $text, 'Info'); Start-Sleep -Milliseconds 300
      }
      return 'Shown on your computer.'
    }
    # ---------- 0.9.0 ----------
    'find_files' {
      $words = @($value.ToLowerInvariant() -split '[^\p{L}\p{N}]+' | Where-Object { $_.Length -ge 2 -and $_ -notin @('file', 'files', 'my', 'the', 'find', 'open') })
      if ($words.Count -eq 0) { return 'Which file should I look for?' }
      $roots = @('MyDocuments', 'Desktop', 'MyPictures') | ForEach-Object { [Environment]::GetFolderPath($_) }
      $roots += Join-Path $HOME 'Downloads'
      $hits = foreach ($r in ($roots | Where-Object { $_ -and (Test-Path $_) })) {
        Get-ChildItem -Path $r -Recurse -File -Depth 4 -ErrorAction SilentlyContinue | Where-Object {
          $n = $_.Name.ToLowerInvariant(); @($words | Where-Object { $n.Contains($_) }).Count -eq $words.Count
        }
      }
      $script:found = @($hits | Sort-Object LastWriteTime -Descending | Select-Object -First 5)
      if ($script:found.Count -eq 0) { return "I couldn't find a file called $value in Documents, Desktop, Downloads or Pictures." }
      $i = 0
      $list = ($script:found | ForEach-Object { $i++; "$i. $($_.Name) ($($_.LastWriteTime.ToString('d MMM')))" }) -join '; '
      return "Found on your computer: $list. Say open and the number."
    }
    'open_file' {
      if (-not $script:found -or $script:found.Count -eq 0) { return 'Find the file first, so I know which one you mean.' }
      $n = 0; $pick = $null
      if ([int]::TryParse($value.Trim(), [ref]$n) -and $n -ge 1 -and $n -le $script:found.Count) { $pick = $script:found[$n - 1] }
      if (-not $pick) { $pick = $script:found | Where-Object { $_.Name.ToLowerInvariant().Contains($value.Trim().ToLowerInvariant()) } | Select-Object -First 1 }
      if (-not $pick) { $pick = $script:found[0] }
      if ($pick.Extension -in @('.exe', '.bat', '.cmd', '.ps1', '.vbs', '.js', '.msi', '.lnk', '.scr')) { return "$($pick.Name) is a program, so I won't open it from your phone." }
      if (-not $TestMode) { Start-Process -FilePath $pick.FullName }
      return "Opening $($pick.Name) on your computer."
    }
    'type_text' {
      $text = $value; if ($text.Length -gt 500) { $text = $text.Substring(0, 500) }
      if (-not $text.Trim()) { return 'What should I type?' }
      if (-not $TestMode) {
        Add-Type -AssemblyName System.Windows.Forms
        $safe = [regex]::Replace($text, '[+^%~(){}\[\]]', '{$0}')
        [System.Windows.Forms.SendKeys]::SendWait($safe)
      }
      return 'Typed it into the window in front.'
    }
    'clipboard' {
      if ($TestMode) { return 'The clipboard has: test text' }
      Add-Type -AssemblyName System.Windows.Forms
      $c = [System.Windows.Forms.Clipboard]::GetText()
      if (-not $c) { return 'The clipboard has no text.' }
      if ($c.Length -gt 1500) { $c = $c.Substring(0, 1500) + ' ...' }
      return "The clipboard has: $c"
    }
    'active_window' {
      if ($TestMode) { return 'In front: Test window' }
      $sb = New-Object System.Text.StringBuilder 512
      [void][Jarvis.Win]::GetWindowText([Jarvis.Win]::GetForegroundWindow(), $sb, 512)
      if (-not $sb.ToString()) { return 'No window is in front.' }
      return "In front: $($sb.ToString())"
    }
    default { return $null }
  }
}

# ---------- A tiny web server, for the home network only ----------

function Send-Reply($stream, [int]$code, [string]$say) {
  $json = @{ say = $say } | ConvertTo-Json -Compress
  $body = [System.Text.Encoding]::UTF8.GetBytes($json)
  $status = @{ 200 = 'OK'; 400 = 'Bad Request'; 401 = 'Unauthorized'; 403 = 'Forbidden'; 404 = 'Not Found'; 413 = 'Too Large'; 429 = 'Too Many Requests' }[$code]
  $head = "HTTP/1.1 $code $status`r`nContent-Type: application/json; charset=utf-8`r`nContent-Length: $($body.Length)`r`nConnection: close`r`n`r`n"
  $h = [System.Text.Encoding]::ASCII.GetBytes($head)
  $stream.Write($h, 0, $h.Length); $stream.Write($body, 0, $body.Length); $stream.Flush()
}

function Test-Code([string]$given, [string]$real) {
  if (-not $given -or $given.Length -ne $real.Length) { return $false }
  $diff = 0; for ($i = 0; $i -lt $real.Length; $i++) { $diff = $diff -bor ([int][char]$given[$i] -bxor [int][char]$real[$i]) }
  return $diff -eq 0
}

$listener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Any, [int]$cfg.port)
$listener.Start()
$wrong = 0; $lockedUntil = [DateTime]::MinValue

Write-Host ""
Write-Host "  JARVIS PC Link $Version is running." -ForegroundColor Cyan
Write-Host ""
$addrs = @(Get-HomeAddresses)
if ($addrs.Count -eq 0) { Write-Host "  This computer doesn't seem to be on a home network right now." -ForegroundColor Yellow }
foreach ($a in $addrs) { Write-Host ("  Computer address:  {0}:{1}" -f $a, $cfg.port) -ForegroundColor White }
Write-Host ("  Computer code:     {0}" -f $cfg.code) -ForegroundColor White
Write-Host ""
Write-Host "  In JARVIS on your phone: Settings > Your devices > Windows computer. Type the address and code, then tap Test."
Write-Host "  If Windows asks whether to allow PowerShell on private networks, choose Allow (private networks only)."
Write-Host "  Keep this window open. Close it to stop JARVIS PC Link."
Write-Host ""

try {
  while ($true) {
    $client = $listener.AcceptTcpClient()
    try {
      $client.ReceiveTimeout = 4000; $client.SendTimeout = 4000
      $stream = $client.GetStream()
      $remote = ([System.Net.IPEndPoint]$client.Client.RemoteEndPoint).Address
      if (-not (Test-HomeAddress $remote)) { Send-Reply $stream 403 'Only phones on your home network can use JARVIS PC Link.'; continue }
      $reader = New-Object System.IO.StreamReader($stream, [System.Text.Encoding]::ASCII, $false, 1024, $true)
      $first = $reader.ReadLine()
      if (-not $first) { continue }
      $headers = @{}
      while ($true) { $l = $reader.ReadLine(); if ($null -eq $l -or $l -eq '') { break }; $k, $v = $l -split ':', 2; if ($v) { $headers[$k.Trim().ToLowerInvariant()] = $v.Trim() } }
      $parts = $first -split ' '
      if ($parts.Count -lt 2 -or $parts[0] -ne 'POST' -or $parts[1] -ne '/jarvis') { Send-Reply $stream 404 'Not here.'; continue }
      if ((Get-Date) -lt $lockedUntil) { Send-Reply $stream 429 'Too many wrong codes. Try again in a few minutes.'; continue }
      if (-not (Test-Code $headers['x-jarvis-code'] ([string]$cfg.code))) {
        $wrong++; if ($wrong -ge 10) { $lockedUntil = (Get-Date).AddMinutes(10); $wrong = 0 }
        Write-Host ("  {0}  A wrong code was tried from {1}." -f (Get-Date -Format 'HH:mm'), $remote) -ForegroundColor Yellow
        Send-Reply $stream 401 'Wrong code.'; continue
      }
      $wrong = 0
      $len = 0; [void][int]::TryParse($headers['content-length'], [ref]$len)
      if ($len -le 0 -or $len -gt 4096) { Send-Reply $stream 413 'That request is too large.'; continue }
      $buf = New-Object char[] $len; $got = 0
      while ($got -lt $len) { $n = $reader.Read($buf, $got, $len - $got); if ($n -le 0) { break }; $got += $n }
      $req = (-join $buf[0..($got - 1)]) | ConvertFrom-Json
      $action = [string]$req.action; $value = [string]$req.value
      $say = Invoke-JarvisAction $action $value
      if ($null -eq $say) { Send-Reply $stream 400 "JARVIS PC Link can't do '$action'."; continue }
      Write-Host ("  {0}  {1}" -f (Get-Date -Format 'HH:mm'), $say)
      Send-Reply $stream 200 $say
    } catch {
      try { Send-Reply $stream 400 ("Something went wrong: " + $_.Exception.Message) } catch { }
    } finally { $client.Close() }
  }
} finally { $listener.Stop() }
