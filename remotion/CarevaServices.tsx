import React from "react";
import { AbsoluteFill, Easing, Html5Audio, Img, OffthreadVideo, Sequence, interpolate, staticFile, useCurrentFrame } from "remotion";
import { HeartPulse, HandHeart, Activity, Stethoscope, TestTube, BedDouble, ShieldCheck, MapPin, Clock, Phone, MessageCircle, Instagram } from "lucide-react";
import "@fontsource/plus-jakarta-sans/500.css";
import "@fontsource/plus-jakarta-sans/600.css";
import "@fontsource/plus-jakarta-sans/800.css";
import "@fontsource/instrument-serif/400-italic.css";

/* Careva+ services film — 1080×1920, 30 fps, 35 s.
   Beat grid: 68.57 BPM → 1 beat = 0.875 s = 26.25 frames; every cut lands on a beat.
   0–5.25 s   HyperFrames opener (rendered separately, played here)
   5.25–26.25 six services × 3.5 s (one bar each)
   26.25–29.75 why Careva+
   29.75–35   end card */

const NAVY = "#071a33", INK = "#f4f7fb", LEAF = "#9bd86b", SKY = "#4fc3f7";
const SANS = "'Plus Jakarta Sans', system-ui, sans-serif", SERIF = "'Instrument Serif', Georgia, serif";
const FPS = 30, BEAT = 26.25;
const f = (beats: number) => Math.round(beats * BEAT);
const OPENER = f(6), SVC = f(4), PROOF_AT = OPENER + 6 * SVC, END_AT = PROOF_AT + f(4);
export const SERVICES_FILM_FRAMES = 1050;

const clamp = { extrapolateLeft: "clamp", extrapolateRight: "clamp" } as const;
const OUT = Easing.bezier(0.16, 1, 0.3, 1), IN = Easing.bezier(0.7, 0, 0.84, 0), MOVE = Easing.bezier(0.65, 0, 0.35, 1);
const rise = (fr: number, at: number, dur = 18) => interpolate(fr, [at, at + dur], [0, 1], { ...clamp, easing: OUT });

const SERVICES = [
  { img: "nursing", name: "Home Nursing Care", line: "Injections, wound care and vitals — by trained nurses.", Icon: HeartPulse },
  { img: "elder", name: "Elderly Care", line: "Daily support with dignity, safety and companionship.", Icon: HandHeart },
  { img: "physio", name: "Physiotherapy at Home", line: "Recovery sessions planned around your home and pace.", Icon: Activity },
  { img: "doctor", name: "Doctor Visits", line: "Experienced doctors who consult at your bedside.", Icon: Stethoscope },
  { img: "lab", name: "Lab Tests at Home", line: "Hygienic sample collection, without the queue.", Icon: TestTube },
  { img: "caretaker", name: "Patient Caretaker", line: "Trained attendants after surgery or a hospital stay.", Icon: BedDouble },
];

/* ---------------- one service scene ---------------- */
function ServiceScene({ i }: { i: number }) {
  const fr = useCurrentFrame();
  const s = SERVICES[i];
  const life = SVC + 22; // stays under the next scene's wipe
  const wipe = interpolate(fr, [0, 20], [100, 0], { ...clamp, easing: OUT });
  const push = interpolate(fr, [0, life], [1.12, 1.0], { ...clamp, easing: Easing.out(Easing.quad) });
  const drift = interpolate(fr, [0, life], [30, -10], clamp);
  const t1 = rise(fr, 10), t2 = rise(fr, 16), t3 = rise(fr, 24, 20), rule = rise(fr, 12, 22);
  const exit = interpolate(fr, [SVC - 8, SVC + 6], [0, 1], { ...clamp, easing: IN });
  const words = s.name.split(" ");
  return (
    <AbsoluteFill style={{ clipPath: `inset(${wipe}% 0 0 0 round ${wipe > 0 ? 48 : 0}px)` }}>
      <Img src={staticFile(`services/${s.img}.jpg`)} style={{ position: "absolute", inset: 0, width: "100%", height: "100%", objectFit: "cover", transform: `scale(${push}) translateY(${drift}px)` }} />
      {/* scrim: deep navy from the lower half so type always reads */}
      <AbsoluteFill style={{ background: "linear-gradient(180deg, rgba(7,26,51,.55) 0%, rgba(7,26,51,0) 16%, rgba(7,26,51,0) 46%, rgba(7,26,51,.78) 66%, rgba(7,26,51,.96) 100%)" }} />
      <div style={{ position: "absolute", left: 72, right: 72, top: 1150, fontFamily: SANS, color: INK, opacity: 1 - exit, transform: `translateY(${-40 * exit}px)` }}>
        <div style={{ display: "flex", alignItems: "center", gap: 18, opacity: t1, transform: `translateY(${(1 - t1) * 24}px)` }}>
          <span style={{ width: 64, height: 64, borderRadius: 20, display: "grid", placeItems: "center", background: "rgba(255,255,255,.14)", border: "1px solid rgba(255,255,255,.28)", backdropFilter: "blur(12px)" }}><s.Icon size={34} color={LEAF} strokeWidth={2.2} /></span>
          <span style={{ fontSize: 30, fontWeight: 600, letterSpacing: "0.2em", color: LEAF }}>{String(i + 1).padStart(2, "0")} <span style={{ color: "rgba(244,247,251,.55)" }}>/ 06</span></span>
        </div>
        <div style={{ marginTop: 26, fontSize: 104, fontWeight: 800, lineHeight: 1.0, letterSpacing: "-0.035em" }}>
          {words.map((w, k) => { const p = rise(fr, 12 + k * 3, 20); return (
            <span key={k} style={{ display: "inline-block", overflow: "hidden", verticalAlign: "top", paddingBottom: 10, marginRight: 26 }}>
              <span style={{ display: "inline-block", transform: `translateY(${(1 - p) * 105}%)` }}>{w}</span>
            </span>); })}
        </div>
        <div style={{ marginTop: 22, width: 140, height: 4, borderRadius: 2, background: `linear-gradient(90deg, ${LEAF}, ${SKY})`, transform: `scaleX(${rule})`, transformOrigin: "left" }} />
        <div style={{ marginTop: 26, fontSize: 40, fontWeight: 500, lineHeight: 1.32, color: "rgba(244,247,251,.88)", maxWidth: 860, opacity: t3, transform: `translateY(${(1 - t3) * 20}px)` }}>{s.line}</div>
      </div>
    </AbsoluteFill>
  );
}

/* ---------------- persistent chrome over the services: story bars + logo bug ---------------- */
function Chrome() {
  const fr = useCurrentFrame(); // local to services block
  const inA = rise(fr, 6, 20);
  const out = interpolate(fr, [6 * SVC - 10, 6 * SVC], [1, 0], clamp);
  return (
    <AbsoluteFill style={{ opacity: inA * out, pointerEvents: "none" }}>
      <div style={{ position: "absolute", top: 70, left: 72, right: 72, display: "flex", gap: 10 }}>
        {SERVICES.map((_, k) => { const p = interpolate(fr, [k * SVC, (k + 1) * SVC], [0, 1], clamp); return (
          <div key={k} style={{ flex: 1, height: 6, borderRadius: 3, background: "rgba(255,255,255,.28)", overflow: "hidden" }}>
            <div style={{ width: `${p * 100}%`, height: "100%", background: INK, borderRadius: 3 }} />
          </div>); })}
      </div>
      <div style={{ position: "absolute", top: 110, left: 72, background: "#fff", borderRadius: 18, padding: "10px 16px", boxShadow: "0 12px 30px -12px rgba(0,0,0,.45)" }}>
        <Img src={staticFile("careva-logo.png")} style={{ height: 54, display: "block" }} />
      </div>
    </AbsoluteFill>
  );
}

/* ---------------- why Careva+ ---------------- */
function Proof() {
  const fr = useCurrentFrame();
  const wipe = interpolate(fr, [0, 20], [100, 0], { ...clamp, easing: OUT });
  const rows = [
    { Icon: ShieldCheck, t: "Verified nurses & therapists", s: "Background-checked, trained care staff" },
    { Icon: MapPin, t: "Live GPS-tracked visits", s: "Follow your caregiver's arrival in the app" },
    { Icon: Clock, t: "24/7 support", s: "Salem & surrounding areas" },
  ];
  const exit = interpolate(fr, [f(4) - 8, f(4) + 6], [0, 1], { ...clamp, easing: IN });
  return (
    <AbsoluteFill style={{ clipPath: `inset(${wipe}% 0 0 0)` }}>
      <Img src={staticFile("services/nursing.jpg")} style={{ position: "absolute", inset: -60, width: "calc(100% + 120px)", height: "calc(100% + 120px)", objectFit: "cover", filter: "blur(28px) saturate(1.1)", transform: `scale(${interpolate(fr, [0, 120], [1.08, 1.0], clamp)})` }} />
      <AbsoluteFill style={{ background: "linear-gradient(180deg, rgba(7,26,51,.86), rgba(7,26,51,.94))" }} />
      <div style={{ position: "absolute", left: 72, right: 72, top: 560, fontFamily: SANS, color: INK, opacity: 1 - exit }}>
        <div style={{ fontSize: 76, fontWeight: 800, letterSpacing: "-0.03em", lineHeight: 1.05, opacity: rise(fr, 6), transform: `translateY(${(1 - rise(fr, 6)) * 30}px)` }}>
          Why families<br />choose <span style={{ fontFamily: SERIF, fontStyle: "italic", fontWeight: 400, color: LEAF, letterSpacing: 0 }}>Careva+</span>
        </div>
        <div style={{ marginTop: 64, display: "grid", gap: 26 }}>
          {rows.map((r, k) => { const p = rise(fr, 16 + k * 6, 22); return (
            <div key={k} style={{ display: "flex", alignItems: "center", gap: 26, padding: "28px 30px", borderRadius: 34, background: "rgba(255,255,255,.08)", border: "1px solid rgba(255,255,255,.16)", boxShadow: "inset 0 1px 0 rgba(255,255,255,.18)", opacity: p, transform: `translateX(${(1 - p) * 80}px)` }}>
              <span style={{ width: 84, height: 84, borderRadius: 26, flex: "none", display: "grid", placeItems: "center", background: `linear-gradient(160deg, ${LEAF}, #3fa34d)` }}><r.Icon size={42} color="#fff" strokeWidth={2.2} /></span>
              <div><div style={{ fontSize: 44, fontWeight: 800, letterSpacing: "-0.02em" }}>{r.t}</div><div style={{ fontSize: 30, color: "rgba(244,247,251,.7)", marginTop: 4 }}>{r.s}</div></div>
            </div>); })}
        </div>
      </div>
    </AbsoluteFill>
  );
}

/* ---------------- end card ---------------- */
function EndCard() {
  const fr = useCurrentFrame();
  const wipe = interpolate(fr, [0, 22], [100, 0], { ...clamp, easing: OUT });
  const logo = rise(fr, 8, 24), sweep = interpolate(fr, [26, 56], [-30, 130], { ...clamp, easing: MOVE });
  const l1 = rise(fr, 18), l2 = rise(fr, 26), ph = rise(fr, 32, 24), row = rise(fr, 42, 22), foot = rise(fr, 50, 22);
  return (
    <AbsoluteFill style={{ clipPath: `inset(${wipe}% 0 0 0)`, background: `radial-gradient(60% 34% at 50% 34%, rgba(46,120,210,.45), rgba(7,26,51,0) 70%), radial-gradient(70% 36% at 50% 100%, rgba(107,179,58,.2), rgba(7,26,51,0) 70%), ${NAVY}`, fontFamily: SANS, color: INK, textAlign: "center" }}>
      <div style={{ position: "absolute", left: 160, right: 160, top: 420, height: 270, background: "#fff", borderRadius: 44, overflow: "hidden", opacity: logo, transform: `scale(${0.9 + logo * 0.1})`, boxShadow: "0 40px 90px -30px rgba(0,0,0,.6)" }}>
        <Img src={staticFile("careva-logo.png")} style={{ position: "absolute", inset: "24px 36px", width: "calc(100% - 72px)", height: "calc(100% - 48px)", objectFit: "contain" }} />
        <div style={{ position: "absolute", top: -40, bottom: -40, left: `${sweep}%`, width: 140, background: "linear-gradient(100deg, rgba(255,255,255,0), rgba(255,255,255,.85), rgba(255,255,255,0))", transform: "skewX(-16deg)" }} />
      </div>
      <div style={{ position: "absolute", left: 0, right: 0, top: 790 }}>
        <div style={{ fontSize: 84, fontWeight: 800, letterSpacing: "-0.03em", opacity: l1, transform: `translateY(${(1 - l1) * 30}px)` }}>Care that comes</div>
        <div style={{ fontFamily: SERIF, fontStyle: "italic", fontSize: 100, color: LEAF, lineHeight: 1.1, opacity: l2, transform: `translateY(${(1 - l2) * 30}px)` }}>home to you.</div>
      </div>
      <div style={{ position: "absolute", left: 120, right: 120, top: 1110, padding: "34px 0", borderRadius: 999, background: `linear-gradient(135deg, ${LEAF}, #3fa34d)`, boxShadow: "0 24px 60px -18px rgba(107,179,58,.8), inset 0 2px 0 rgba(255,255,255,.35)", opacity: ph, transform: `scale(${0.92 + ph * 0.08})`, display: "flex", alignItems: "center", justifyContent: "center", gap: 22, color: NAVY }}>
        <Phone size={56} strokeWidth={2.4} /><span style={{ fontSize: 76, fontWeight: 800, letterSpacing: "-0.01em", fontVariantNumeric: "tabular-nums" }}>96555 08881</span>
      </div>
      <div style={{ position: "absolute", left: 0, right: 0, top: 1290, display: "flex", justifyContent: "center", gap: 46, fontSize: 32, fontWeight: 600, color: "rgba(244,247,251,.85)", opacity: row, transform: `translateY(${(1 - row) * 20}px)` }}>
        <span style={{ display: "inline-flex", alignItems: "center", gap: 12 }}><MessageCircle size={36} color={LEAF} />WhatsApp us</span>
        <span style={{ display: "inline-flex", alignItems: "center", gap: 12 }}><Instagram size={36} color={LEAF} />@carevaplus_homehealthcare</span>
      </div>
      <div style={{ position: "absolute", left: 0, right: 0, top: 1400, fontSize: 28, fontWeight: 600, letterSpacing: "0.22em", textTransform: "uppercase", color: "rgba(244,247,251,.6)", opacity: foot }}>Salem &amp; surrounding areas</div>
    </AbsoluteFill>
  );
}

export const CarevaServices: React.FC = () => (
  <AbsoluteFill style={{ background: NAVY }}>
    <Html5Audio src={staticFile("audio/careva-services-score.wav")} />
    <Sequence durationInFrames={OPENER + 24}><OffthreadVideo src={staticFile("services/opener.mp4")} muted /></Sequence>
    {SERVICES.map((_, i) => (
      <Sequence key={i} from={OPENER + i * SVC} durationInFrames={SVC + 24}><ServiceScene i={i} /></Sequence>
    ))}
    <Sequence from={OPENER} durationInFrames={6 * SVC}><Chrome /></Sequence>
    <Sequence from={PROOF_AT} durationInFrames={f(4) + 24}><Proof /></Sequence>
    <Sequence from={END_AT}><EndCard /></Sequence>
  </AbsoluteFill>
);
