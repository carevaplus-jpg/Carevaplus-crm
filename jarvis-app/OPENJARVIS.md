# Running JARVIS's brain on your own computer with OpenJarvis

OpenJarvis (https://openjarvis.stanford.edu/, Apache-2.0) runs open models on your own
computer and serves them with an OpenAI-style API. JARVIS 0.8 can think with it first and
fall back to the free cloud services when the computer is off.

## 1. Install and start OpenJarvis (on the computer)

From the OpenJarvis site:

```
curl -fsSL open-jarvis.github.io/OpenJarvis/install.sh | bash
jarvis init
jarvis model            # browse and pull a model, e.g. a Qwen model that fits your GPU or RAM
jarvis serve --host 0.0.0.0 --port 8000
```

`--host 0.0.0.0` lets the phone on the same Wi-Fi reach it. OpenJarvis's `jarvis serve` has
no password option, so only do this on your own home network, or use Tailscale (below).

## 2. Connect the phone

1. Find the computer's Wi-Fi address (Windows: `ipconfig`, look for IPv4, e.g. 192.168.1.20).
2. JARVIS › Settings › Brain · your OpenJarvis server › type `192.168.1.20` › Test and connect.
3. It lists the server's models and uses the first one. Tap another to switch.

## 3. From anywhere (optional)

Install Tailscale on the computer and the phone and sign in to the same account. Type the
computer's Tailscale address (100.x.y.z or `name.tailXXXX.ts.net`) instead. Plain http is
allowed only for home and Tailscale addresses; anything else must be https.

## 4. A voice on the same computer (optional)

Any speech server with the OpenAI-style `/v1/audio/speech` works, for example Kokoro-FastAPI
(`docker run -p 8880:8880 ghcr.io/remsky/kokoro-fastapi-cpu`). In JARVIS › Settings › The voice ›
My voice server, type `192.168.1.20:8880` and a voice name such as `bm_george`.

Use only voices you have the right to use: an original voice you designed, an open voice, or
your own. Don't clone a real person's voice without their permission.
