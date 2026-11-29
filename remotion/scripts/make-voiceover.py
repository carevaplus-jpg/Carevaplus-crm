"""English + Tamil voice-over for the Careva+ services film, via ElevenLabs.

The API key is injected by the session's network proxy (no key in code). Each line is generated
separately and placed at its scene's start, so the voice lands with the picture.
Usage: python3 remotion/scripts/make-voiceover.py <out_dir>
"""
import json, os, subprocess, sys, urllib.request

VOICE = os.environ.get("VO_VOICE", "EXAVITQu4vr4xnSDxMaL")  # Sarah (premade, works on the free plan). Paid plans: mGboHvCVOXWYeFL8KTR0 = Yazhini, native Tamil
MODEL = "eleven_multilingual_v2"
OUT = sys.argv[1] if len(sys.argv) > 1 else "vo"
os.makedirs(OUT, exist_ok=True)

# (start second, max seconds before the next line) — scene grid: 0 / 5.25 + 3.5n / 26.25 / 29.75
SLOTS = [(0.55, 4.5), (5.55, 3.15), (9.05, 3.15), (12.55, 3.15), (16.05, 3.15), (19.55, 3.15), (23.05, 3.15), (26.35, 3.45), (29.95, 4.85)]
LINES = {
    "en": [
        "Hospital care... in the comfort of your home.",
        "Home nursing, by trained nurses.",
        "Elderly care, with dignity.",
        "Physiotherapy, at your own pace.",
        "Doctors who visit your bedside.",
        "Lab tests at home. No queues.",
        "Caretakers, after a hospital stay.",
        "Verified staff, live tracking, and support around the clock.",
        "Care-va Plus. Call nine six five five five, zero eight eight eight one.",
    ],
    "ta": [
        "மருத்துவமனை தர சிகிச்சை... உங்கள் வீட்டிலேயே.",
        "பயிற்சி பெற்ற செவிலியர்களின் வீட்டு நர்சிங்.",
        "முதியோருக்கு அன்பான பராமரிப்பு.",
        "உங்கள் வீட்டிலேயே பிசியோதெரபி.",
        "மருத்துவர் உங்கள் வீட்டுக்கே வருகிறார்.",
        "வரிசை இல்லாமல், வீட்டிலேயே லேப் டெஸ்ட்.",
        "மருத்துவமனைக்குப் பின், அக்கறையான உதவியாளர்கள்.",
        "நம்பகமான ஊழியர்கள். நேரலை கண்காணிப்பு. எப்போதும் உதவி.",
        "கேர்வா பிளஸ். கால் பண்ணுங்க: nine six five five five, zero eight eight eight one.",
    ],
}

# English: multilingual v2. Tamil: flash v2.5 with language forced to Tamil — checked with Whisper, it
# pronounces Tamil far more accurately with a non-Tamil voice than multilingual v2 does.
MODELS = {"en": (MODEL, None), "ta": ("eleven_flash_v2_5", "ta")}

def tts(text, prev, nxt, path, lang="en"):
    model, code = MODELS[lang]
    body = {"text": text, "model_id": model, "previous_text": prev, "next_text": nxt, **({"language_code": code} if code else {}),
            "voice_settings": {"stability": 0.55, "similarity_boost": 0.8, "style": 0.2, "use_speaker_boost": True, "speed": 0.96}}
    req = urllib.request.Request(f"https://api.elevenlabs.io/v1/text-to-speech/{VOICE}?output_format=mp3_44100_128",
                                 data=json.dumps(body).encode(), headers={"Content-Type": "application/json", "Accept": "audio/mpeg"})
    with urllib.request.urlopen(req, timeout=120) as r, open(path, "wb") as f:
        f.write(r.read())

def dur(path):
    return float(subprocess.check_output(["ffprobe", "-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0", path]).decode())

for lang, lines in LINES.items():
    parts, prev_end = [], 0.0
    for i, text in enumerate(lines):
        raw = f"{OUT}/{lang}_{i}.mp3"
        if not os.path.exists(raw):
            tts(text, lines[i - 1] if i else "", lines[i + 1] if i + 1 < len(lines) else "", raw, lang)
        # trim silence at both ends, then fit the slot (speed up at most 12%)
        clean = f"{OUT}/{lang}_{i}_clean.wav"
        subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", raw, "-af",
                        "silenceremove=start_periods=1:start_threshold=-45dB,areverse,silenceremove=start_periods=1:start_threshold=-45dB,areverse",
                        "-ar", "48000", "-ac", "1", clean], check=True)
        d, start, room = dur(clean), *SLOTS[i]
        tempo = min(1.12, max(1.0, d / room))
        fitted = f"{OUT}/{lang}_{i}_fit.wav"
        subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", clean, "-af", f"atempo={tempo:.3f}", fitted], check=True)
        start = max(start, prev_end + 0.15)  # never overlap the previous line
        prev_end = start + d / tempo
        parts.append((fitted, start, d / tempo, tempo))
        print(f"{lang} {i}: {d:.2f}s -> {d / tempo:.2f}s (tempo {tempo:.2f}) slot {room}s{'  OVER' if d / tempo > room + 0.05 else ''}")
    # assemble the VO track on the film's timeline (35 s)
    inputs, filt = [], []
    for k, (p, start, _, _) in enumerate(parts):
        inputs += ["-i", p]
        ms = int(start * 1000)
        filt.append(f"[{k}:a]adelay={ms}|{ms},apad[a{k}]")
    filt.append("".join(f"[a{k}]" for k in range(len(parts))) + f"amix=inputs={len(parts)}:normalize=0,atrim=0:35,"
                "highpass=f=80,acompressor=threshold=-20dB:ratio=3:attack=5:release=120,loudnorm=I=-16:TP=-2[vo]")
    subprocess.run(["ffmpeg", "-v", "error", "-y", *inputs, "-filter_complex", ";".join(filt), "-map", "[vo]", "-ar", "48000", "-ac", "2", f"{OUT}/vo_{lang}.wav"], check=True)
    print("wrote", f"{OUT}/vo_{lang}.wav")
