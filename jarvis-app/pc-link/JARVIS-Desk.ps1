<#
  JARVIS Desk 0.9.0
  A small JARVIS window for this Windows computer. Press Ctrl+/ anywhere to open or hide it.

  - It thinks with your OpenJarvis server first, and with Groq's free cloud when that's off.
  - It sees the title of the window you're in. It reads your clipboard only when you tick the box.
  - It remembers your last 30 questions in a file on this computer only, and you can clear it.
  - It never runs commands or changes anything on the computer; it only answers.
  Right-click its icon near the clock and choose Quit to stop it.
#>
param([switch]$Setup)

$ErrorActionPreference = 'Stop'
$Version = '0.9.0'
Add-Type -AssemblyName System.Windows.Forms, System.Drawing, Microsoft.VisualBasic
[System.Net.ServicePointManager]::SecurityProtocol = [System.Net.SecurityProtocolType]::Tls12

$dir = Join-Path ([Environment]::GetFolderPath('ApplicationData')) 'JARVIS-PC-Link'
if (-not $dir -or $dir -eq 'JARVIS-PC-Link') { $dir = Join-Path $HOME '.jarvis-pc-link' }
New-Item -ItemType Directory -Force -Path $dir | Out-Null
$cfgFile = Join-Path $dir 'desk.json'
$histFile = Join-Path $dir 'desk-history.json'

function Read-Json([string]$file) {
  if (Test-Path $file) { try { return Get-Content -Raw -Encoding UTF8 $file | ConvertFrom-Json } catch { } }
  return $null
}

function Save-Config {
  [ordered]@{ openjarvis = $script:cfg.openjarvis; groq = $script:cfg.groq; speak = [bool]$script:cfg.speak; clipboard = [bool]$script:cfg.clipboard } |
    ConvertTo-Json | Set-Content -Encoding UTF8 $cfgFile
}

function Ask-Setup {
  $oj = [Microsoft.VisualBasic.Interaction]::InputBox("Your OpenJarvis server address (the computer running 'jarvis serve'). Leave empty if you don't use it.`n`nExample: 127.0.0.1:8000", 'JARVIS Desk setup', [string]$script:cfg.openjarvis)
  $gk = [Microsoft.VisualBasic.Interaction]::InputBox("A free Groq key, used when OpenJarvis is off (console.groq.com > API Keys). Leave empty to skip.", 'JARVIS Desk setup', [string]$script:cfg.groq)
  $script:cfg.openjarvis = $oj.Trim(); $script:cfg.groq = $gk.Trim()
  Save-Config
}

$cfg = Read-Json $cfgFile
if (-not $cfg) { $cfg = [pscustomobject]@{ openjarvis = ''; groq = ''; speak = $false; clipboard = $false } }
$history = @()
$h = Read-Json $histFile
if ($h) { $history = @($h) }
if ($Setup -or (-not $cfg.openjarvis -and -not $cfg.groq)) { Ask-Setup }

Add-Type -ReferencedAssemblies System.Windows.Forms, System.Drawing -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
using System.Text;
using System.Windows.Forms;
public class JarvisDeskForm : Form {
    public event EventHandler HotKeyPressed;
    [DllImport("user32.dll")] static extern bool RegisterHotKey(IntPtr h, int id, uint mods, uint vk);
    [DllImport("user32.dll")] static extern bool UnregisterHotKey(IntPtr h, int id);
    [DllImport("user32.dll")] static extern IntPtr GetForegroundWindow();
    [DllImport("user32.dll", CharSet = CharSet.Unicode)] static extern int GetWindowText(IntPtr h, StringBuilder s, int n);
    [DllImport("user32.dll")] static extern bool SetForegroundWindow(IntPtr h);
    public bool HotKeyOn;
    protected override void OnHandleCreated(EventArgs e) {
        base.OnHandleCreated(e);
        // Ctrl + / (the slash key, VK_OEM_2), no repeat.
        HotKeyOn = RegisterHotKey(Handle, 1, 0x0002 | 0x4000, 0xBF);
    }
    protected override void OnHandleDestroyed(EventArgs e) { UnregisterHotKey(Handle, 1); base.OnHandleDestroyed(e); }
    protected override void WndProc(ref Message m) {
        if (m.Msg == 0x0312 && HotKeyPressed != null) HotKeyPressed(this, EventArgs.Empty);
        base.WndProc(ref m);
    }
    public static string ForegroundTitle() {
        var sb = new StringBuilder(512);
        GetWindowText(GetForegroundWindow(), sb, 512);
        return sb.ToString();
    }
    public void BringToFront2() { SetForegroundWindow(Handle); }
}
'@

# ---------- Thinking ----------

function Get-OpenJarvisBase([string]$typed) {
  $t = $typed.Trim().TrimEnd('/')
  if (-not $t) { return $null }
  if ($t -notmatch '^https?://') { $t = "http://$t" }
  $u = $null
  if (-not [Uri]::TryCreate($t, 'Absolute', [ref]$u)) { return $null }
  $port = if ($u.IsDefaultPort -and $u.Scheme -eq 'http' -and $typed -notmatch ':\d+') { 8000 } else { $u.Port }
  $path = $u.AbsolutePath.TrimEnd('/')
  if (-not $path.EndsWith('/v1')) { $path = "$path/v1" }
  return "$($u.Scheme)://$($u.Host):$port$path"
}

function Invoke-Chat([string]$base, [string]$key, [string]$model, $messages, [int]$timeout) {
  $body = [ordered]@{ model = $model; messages = $messages; stream = $false; temperature = 0.5 }
  if ($model -like '*gpt-oss*') { $body.reasoning_effort = 'low' }
  $json = $body | ConvertTo-Json -Depth 6 -Compress
  $headers = @{}
  if ($key) { $headers['Authorization'] = "Bearer $key" }
  $r = Invoke-RestMethod -Method Post -Uri "$base/chat/completions" -Headers $headers -ContentType 'application/json; charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes($json)) -TimeoutSec $timeout
  $text = [string]$r.choices[0].message.content
  return ([regex]::Replace($text, '(?s)<think>.*?</think>', '')).Trim()
}

function Ask-Jarvis([string]$question, [string]$window, [string]$clip) {
  $now = Get-Date -Format 'dddd d MMMM yyyy, h:mm tt'
  $system = "You are JARVIS, a calm, precise British butler-style assistant on the owner's Windows computer. Address him as sir now and then. Answer in plain short sentences, like speech: no markdown, no lists unless asked. It is $now. You can't run commands or change the computer; if asked to, say what to click instead."
  $msgs = @(@{ role = 'system'; content = $system })
  foreach ($e in @($script:history | Select-Object -Last 6)) {
    $msgs += @{ role = 'user'; content = [string]$e.q }
    $msgs += @{ role = 'assistant'; content = [string]$e.a }
  }
  $ctx = ''
  if ($window) { $ctx += "`n`n(The owner is in this window: $window)" }
  if ($clip) { $ctx += "`n`n(Text on the clipboard:`n$clip)" }
  $msgs += @{ role = 'user'; content = $question + $ctx }

  $base = Get-OpenJarvisBase ([string]$script:cfg.openjarvis)
  if ($base) {
    try {
      if (-not $script:ojModel) { $script:ojModel = [string](Invoke-RestMethod -Uri "$base/models" -TimeoutSec 3).data[0].id }
      return @{ text = (Invoke-Chat $base '' $script:ojModel $msgs 60); via = 'OpenJarvis' }
    } catch { $script:ojModel = $null }
  }
  if ($script:cfg.groq) {
    try { return @{ text = (Invoke-Chat 'https://api.groq.com/openai/v1' ([string]$script:cfg.groq) 'openai/gpt-oss-120b' $msgs 45); via = 'Groq' } }
    catch { return @{ text = "Groq didn't answer just now: $($_.Exception.Message)"; via = '' } }
  }
  if ($base) { return @{ text = "I couldn't reach OpenJarvis at $base. Is 'jarvis serve' running?"; via = '' } }
  return @{ text = 'I need an OpenJarvis address or a Groq key first. Type /setup and press Enter.'; via = '' }
}

# ---------- The window ----------

$cyan = [System.Drawing.Color]::FromArgb(82, 216, 255)
$bg = [System.Drawing.Color]::FromArgb(10, 14, 24)
$panel = [System.Drawing.Color]::FromArgb(18, 24, 38)
$soft = [System.Drawing.Color]::FromArgb(150, 160, 175)

$form = New-Object JarvisDeskForm
$form.Text = 'JARVIS Desk'
$form.FormBorderStyle = 'None'
$form.StartPosition = 'Manual'
$form.TopMost = $true
$form.ShowInTaskbar = $false
$form.BackColor = $bg
$form.KeyPreview = $true
$form.Size = New-Object System.Drawing.Size(620, 380)
$wa = [System.Windows.Forms.Screen]::PrimaryScreen.WorkingArea
$form.Location = New-Object System.Drawing.Point(($wa.Left + ($wa.Width - 620) / 2), ($wa.Top + 90))
$form.Padding = New-Object System.Windows.Forms.Padding(1)

$title = New-Object System.Windows.Forms.Label
$title.Text = 'J . A . R . V . I . S'
$title.ForeColor = $cyan
$title.Font = New-Object System.Drawing.Font('Segoe UI Semibold', 10)
$title.Location = New-Object System.Drawing.Point(20, 14); $title.AutoSize = $true
$form.Controls.Add($title)

$where = New-Object System.Windows.Forms.Label
$where.ForeColor = $soft
$where.Font = New-Object System.Drawing.Font('Segoe UI', 8.5)
$where.Location = New-Object System.Drawing.Point(180, 16); $where.Size = New-Object System.Drawing.Size(420, 18)
$where.TextAlign = 'TopRight'
$form.Controls.Add($where)

$answer = New-Object System.Windows.Forms.TextBox
$answer.Multiline = $true; $answer.ReadOnly = $true; $answer.ScrollBars = 'Vertical'
$answer.BorderStyle = 'None'; $answer.BackColor = $bg; $answer.ForeColor = [System.Drawing.Color]::White
$answer.Font = New-Object System.Drawing.Font('Segoe UI', 11.5)
$answer.Location = New-Object System.Drawing.Point(20, 46); $answer.Size = New-Object System.Drawing.Size(580, 230)
$answer.Text = 'Good to see you, sir. Ask me anything. Ctrl+/ opens and hides me; Esc hides me.'
$form.Controls.Add($answer)

$box = New-Object System.Windows.Forms.TextBox
$box.BorderStyle = 'FixedSingle'; $box.BackColor = $panel; $box.ForeColor = [System.Drawing.Color]::White
$box.Font = New-Object System.Drawing.Font('Segoe UI', 12)
$box.Location = New-Object System.Drawing.Point(20, 288); $box.Size = New-Object System.Drawing.Size(580, 30)
$form.Controls.Add($box)

$useClip = New-Object System.Windows.Forms.CheckBox
$useClip.Text = 'Use my clipboard'; $useClip.ForeColor = $soft; $useClip.Checked = [bool]$cfg.clipboard
$useClip.Location = New-Object System.Drawing.Point(20, 330); $useClip.AutoSize = $true
$useClip.Add_CheckedChanged({ $script:cfg.clipboard = $useClip.Checked; Save-Config })
$form.Controls.Add($useClip)

$speak = New-Object System.Windows.Forms.CheckBox
$speak.Text = 'Speak answers'; $speak.ForeColor = $soft; $speak.Checked = [bool]$cfg.speak
$speak.Location = New-Object System.Drawing.Point(170, 330); $speak.AutoSize = $true
$speak.Add_CheckedChanged({ $script:cfg.speak = $speak.Checked; Save-Config })
$form.Controls.Add($speak)

$hint = New-Object System.Windows.Forms.Label
$hint.Text = '/setup   /forget'; $hint.ForeColor = [System.Drawing.Color]::FromArgb(90, 100, 115)
$hint.Location = New-Object System.Drawing.Point(480, 333); $hint.AutoSize = $true
$form.Controls.Add($hint)

$form.Add_Paint({ param($s, $e)
  $pen = New-Object System.Drawing.Pen([System.Drawing.Color]::FromArgb(110, 82, 216, 255), 1)
  $e.Graphics.DrawRectangle($pen, 0, 0, $form.Width - 1, $form.Height - 1)
})

$voice = $null
try { Add-Type -AssemblyName System.Speech; $voice = New-Object System.Speech.Synthesis.SpeechSynthesizer
  $gb = $voice.GetInstalledVoices() | Where-Object { $_.VoiceInfo.Culture.Name -eq 'en-GB' } | Select-Object -First 1
  if ($gb) { $voice.SelectVoice($gb.VoiceInfo.Name) } } catch { $voice = $null }

$script:lastWindow = ''
function Show-Desk {
  $script:lastWindow = [JarvisDeskForm]::ForegroundTitle()
  if ($script:lastWindow -eq 'JARVIS Desk') { $script:lastWindow = '' }
  $where.Text = if ($script:lastWindow) { "In: $($script:lastWindow)" } else { '' }
  $form.Show(); $form.Activate(); $form.BringToFront2(); $box.Focus() | Out-Null
}

$form.Add_HotKeyPressed({ if ($form.Visible -and $form.ContainsFocus) { $form.Hide() } else { Show-Desk } })
$form.Add_KeyDown({ param($s, $e) if ($e.KeyCode -eq 'Escape') { $form.Hide(); if ($voice) { $voice.SpeakAsyncCancelAll() } } })

$box.Add_KeyDown({ param($s, $e)
  if ($e.KeyCode -ne 'Enter') { return }
  $e.SuppressKeyPress = $true
  $q = $box.Text.Trim(); if (-not $q) { return }
  $box.Text = ''
  if ($q -eq '/setup') { Ask-Setup; $script:ojModel = $null; $answer.Text = 'Saved, sir.'; return }
  if ($q -eq '/forget') { $script:history = @(); Remove-Item -ErrorAction SilentlyContinue $histFile; $answer.Text = 'Done. I have forgotten our earlier questions on this computer.'; return }
  $clip = ''
  if ($useClip.Checked) { try { $clip = [System.Windows.Forms.Clipboard]::GetText(); if ($clip.Length -gt 3000) { $clip = $clip.Substring(0, 3000) } } catch { } }
  $answer.Text = "You: $q`r`n`r`nThinking..."
  [System.Windows.Forms.Application]::DoEvents()
  $r = Ask-Jarvis $q $script:lastWindow $clip
  $answer.Text = "You: $q`r`n`r`n$($r.text)" + $(if ($r.via) { "`r`n`r`n($($r.via))" } else { '' })
  if ($r.via) {
    $script:history = @($script:history) + [pscustomobject]@{ q = $q; a = $r.text; t = (Get-Date).ToString('s') }
    $script:history = @($script:history | Select-Object -Last 30)
    try { ConvertTo-Json -InputObject @($script:history) -Depth 3 | Set-Content -Encoding UTF8 $histFile } catch { }
  }
  if ($speak.Checked -and $voice -and $r.text) { $voice.SpeakAsyncCancelAll(); [void]$voice.SpeakAsync($r.text) }
})

# An icon near the clock, to open it or quit.
$tray = New-Object System.Windows.Forms.NotifyIcon
$tray.Icon = [System.Drawing.SystemIcons]::Information
$tray.Text = 'JARVIS Desk (Ctrl+/)'
$menu = New-Object System.Windows.Forms.ContextMenuStrip
[void]$menu.Items.Add('Open JARVIS Desk', $null, { Show-Desk })
[void]$menu.Items.Add('Setup', $null, { Ask-Setup; $script:ojModel = $null })
[void]$menu.Items.Add('Quit', $null, { $tray.Visible = $false; $form.Close() })
$tray.ContextMenuStrip = $menu
$tray.Add_DoubleClick({ Show-Desk })
$tray.Visible = $true

$form.Add_Shown({
  if (-not $form.HotKeyOn) { $answer.Text = 'Another app is already using Ctrl+/, so the shortcut is off. Double-click my icon near the clock to open me.' }
  $box.Focus() | Out-Null
})

[System.Windows.Forms.Application]::Run($form)
$tray.Visible = $false
