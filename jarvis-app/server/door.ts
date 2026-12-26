// JARVIS 3.1: the one small door between the owner's phone and the business numbers.
// It can only read (but see enquiry), and it only ever answers with counts and totals: no names, phone numbers,
// addresses, notes or medical details leave the server.
//
//   hello            -> the public sign-in key of this project (the same one the website uses)
//   connect  + JWT   -> a new numbers-only key, if the signed-in person may see the business
//   numbers  + key   -> counts and totals
//   enquiry  + key   -> 3.7: one new caller for the office's list, if the office has allowed this phone
//   bye      + key   -> that key stops working
//
// Only a fingerprint of each key is kept here, so the list of keys is of no use to anyone who sees it.
// deno-lint-ignore-file no-explicit-any
const cors = { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "authorization, content-type, x-jarvis-key", "Access-Control-Allow-Methods": "POST, OPTIONS" };
const out = (b: unknown, s = 200) => new Response(JSON.stringify(b), { status: s, headers: { ...cors, "Content-Type": "application/json", "Cache-Control": "no-store" } });
export const hex = async (t: string) => Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(t)))).map((b) => b.toString(16).padStart(2, "0")).join("");
const newKey = () => { const a = new Uint8Array(32); crypto.getRandomValues(a); return "jn_" + btoa(String.fromCharCode(...a)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, ""); };

export type Door = {
  anon: string;
  /** The signed-in person's id, when they may see this business; null otherwise. */
  allowed(jwt: string): Promise<string | null>;
  keys: { add(hash: string, who: string): Promise<void>; seen(hash: string): Promise<boolean>; end(hash: string): Promise<void> };
  numbers(): Promise<unknown>;
  /** 3.7: adds one enquiry; false when this key hasn't been allowed to. Absent where there's no such list. */
  enquiry?(hash: string, lead: Record<string, unknown>): Promise<boolean>;
};

export async function open(req: Request, d: Door): Promise<Response> {
  if (req.method === "OPTIONS") return new Response(null, { headers: cors });
  if (req.method !== "POST") return out({ error: "POST only" }, 405);
  const raw = await req.text();
  if (raw.length > 6000) return out({ error: "Too large" }, 413);
  let op = "", lead: any = null; try { const b = JSON.parse(raw || "{}"); op = String(b.op || ""); lead = b.lead; } catch { return out({ error: "Bad request" }, 400); }
  try {
    if (op === "hello") return out({ ok: true, anon: d.anon });
    if (op === "connect") {
      const jwt = (req.headers.get("authorization") || "").replace(/^Bearer\s+/i, "");
      const who = jwt ? await d.allowed(jwt) : null;
      if (!who) return out({ error: "not-allowed" }, 403);
      const key = newKey(); await d.keys.add(await hex(key), who);
      return out({ key });
    }
    const key = req.headers.get("x-jarvis-key") || "";
    if (!/^jn_[\w-]{40,50}$/.test(key)) return out({ error: "not-allowed" }, 401);
    const h = await hex(key);
    if (!(await d.keys.seen(h))) return out({ error: "not-allowed" }, 401);
    if (op === "numbers") return out(await d.numbers());
    if (op === "enquiry" && d.enquiry) {
      if (!lead || typeof lead !== "object" || !/^jv\d{10,16}$/.test(String(lead.id)) || String(lead.phone || "").replace(/\D/g, "").length < 7) return out({ error: "Bad request" }, 400);
      return (await d.enquiry(h, lead)) ? out({ ok: true }) : out({ error: "closed" }, 403);
    }
    if (op === "bye") { await d.keys.end(h); return out({ ok: true }); }
    return out({ error: "Unknown op" }, 400);
  } catch (e) { console.error("jarvis-numbers", op, (e as Error)?.message); return out({ error: "server" }, 500); }
}

/** The key list, in the table jarvis_keys. Each person keeps their three newest phones. */
export function keyList(db: any): Door["keys"] {
  return {
    async add(hash, who) {
      const { error } = await db.from("jarvis_keys").insert({ key_hash: hash, who }); if (error) throw error;
      const { data } = await db.from("jarvis_keys").select("key_hash").eq("who", who).eq("revoked", false).order("created_at", { ascending: false }).range(3, 50);
      if (data?.length) await db.from("jarvis_keys").update({ revoked: true }).in("key_hash", data.map((r: any) => r.key_hash));
    },
    async seen(hash) {
      const { data } = await db.from("jarvis_keys").update({ last_seen: new Date().toISOString() }).eq("key_hash", hash).eq("revoked", false).select("key_hash");
      return !!data?.length;
    },
    async end(hash) { await db.from("jarvis_keys").update({ revoked: true }).eq("key_hash", hash); },
  };
}

/** The day in India, from a time. */
export const ist = (t: number) => new Date(t + 5.5 * 3600e3).toISOString().slice(0, 10);
export const shift = (day: string, n: number) => new Date(Date.parse(day + "T00:00:00Z") + n * 864e5).toISOString().slice(0, 10);
export const num = (v: unknown) => { const n = typeof v === "number" ? v : parseFloat(String(v ?? "").replace(/[^\d.-]/g, "")); return Number.isFinite(n) ? n : 0; };
