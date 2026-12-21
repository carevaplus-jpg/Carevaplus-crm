JARVIS PC Link 0.9.0
====================

Lets JARVIS on your phone control this Windows computer over your home Wi-Fi.

Start it
  1. Unzip this folder anywhere (for example Documents\JARVIS PC Link).
  2. Double-click "Start JARVIS PC Link". A window shows the computer's address and a code.
  3. If Windows asks whether PowerShell may use the network, allow it on PRIVATE networks only.
  4. On your phone: JARVIS > Settings > Your devices > Windows computer. Type the address and
     the code, then tap "Test the computer".

Start it with Windows (optional)
  Press Win+R, type shell:startup, press Enter, and put a shortcut to
  "Start JARVIS PC Link.cmd" in that folder.

What JARVIS can do here
  Lock, sleep, shut down or restart (your phone asks you first, and you have 30 seconds to say
  "cancel the shutdown"), volume up or down, mute, play or pause, next or previous track, open a
  web page, open an app from your Start menu, search the web, show the desktop, save a
  screenshot to Pictures, read the battery, and show a short message on the screen.
  New in 0.9.0: find a file in Documents, Desktop, Downloads or Pictures and open it (never
  programs), type words into the window in front, read the clipboard, say which window is in
  front.

JARVIS Desk (Ctrl+/)
  Double-click "Start JARVIS Desk". Press Ctrl+/ anywhere to open a small JARVIS window over
  whatever you're doing; press Esc or Ctrl+/ again to hide it. Type a question and press Enter.
  It knows which window you're in, can use your clipboard if you tick the box, and remembers
  your last 30 questions on this computer only (%APPDATA%\JARVIS-PC-Link\desk-history.json).
  The first time, it asks for your OpenJarvis address and/or a free Groq key. It thinks with
  OpenJarvis first and Groq when OpenJarvis is off.

Safety
  - It only answers devices on your home network (addresses starting 192.168., 10. or
    172.16-31.), and only with the code it shows. Ten wrong codes lock it for 10 minutes.
  - It never runs typed commands. Apps open only from your Start menu.
  - Need a new code? Run it with -NewCode, or delete %APPDATA%\JARVIS-PC-Link\config.json.
  - Close its window to stop it.
