// node test.ts : the door and both counts, with made-up records.
import assert from "node:assert/strict";
import { open, hex } from "./door.ts";
import { count as careva } from "./careva/count.ts";
import { count as kojiba, COLUMNS } from "./kojiba/count.ts";

const now = Date.parse("2026-12-24T05:00:00Z"); const secret = ["Meena Raman", "9876500000", "diabetes", "12 Lake Road", "priya@example.com"];
const c = careva({
  patients: [{ st: "active", name: secret[0], phone: secret[1], dx: secret[2] }, { st: "active" }, { st: "done" }],
  staff: [{ st: "duty", name: secret[0] }, { st: "free" }],
  visits: [{ date: "2026-12-24", st: "sched", note: secret[2] }, { date: "2026-12-24", st: "live" }, { date: "2026-12-24", st: "done" }, { date: "2026-12-24", st: "cancelled" }, { date: "2026-12-20", st: "live" }, { date: "2026-12-25", st: "sched" }],
  leads: [{ t: Date.parse("2026-12-23T20:00:00Z"), stage: "new", name: secret[0], phone: secret[1], fu: "2026-12-24" }, { t: Date.parse("2026-12-01T06:00:00Z"), stage: "won" }],
  inv: [{ st: "due", due: "2026-12-20", items: [{ q: 10, r: 1000 }], adv: 500 }, { st: "due", due: "2026-12-30", items: [{ q: 1, r: "1,000" }] }, { st: "paid", paidOn: "2026-12-03", items: [{ q: 28, r: 1307.5714285714 }] }],
}, now);
assert.deepEqual(c.days["2026-12-24"], { duties: 3, planned: 1, live: 1, done: 1, enquiries: 1 }); // 8 pm UTC is already the 24th in India
assert.equal(c.now.stillLive, 1); assert.equal(c.now.patients, 2); assert.equal(c.now.dueTotal, 10500); assert.equal(c.now.lateTotal, 9500); assert.equal(c.now.billsDue, 2); assert.equal(c.now.callBacks, 1);
assert.equal(c.days["2026-12-03"].paid, 36612);
for (const s of secret) assert.ok(!JSON.stringify(c).includes(s), "nothing personal gets out: " + s);
assert.equal(careva({}, now).now.patients, 0); // an empty CRM is no crash

const o = (created_at: string, status: string, m = "cod", total = 129, bars = 1, x = {}) => ({ created_at, status, payment_method: m, payment_verified: false, total, bars, ...x });
const k = kojiba([o("2026-12-24T01:00:00Z", "new"), o("2026-12-24T02:00:00Z", "new", "upi", 349, 3, { paid_claimed_at: "x" }), o("2026-12-23T02:00:00Z", "paid", "upi", 349, 3), o("2026-12-22T02:00:00Z", "cancelled"), o("2026-12-21T02:00:00Z", "packed")], { bars: 20, low_at: 30 }, now);
assert.deepEqual(k.days["2026-12-24"], { orders: 2, sales: 478, bars: 4 }); assert.equal(k.now.orders, 4); assert.equal(k.now.sales, 956); assert.equal(k.now.toPack, 2); assert.equal(k.now.toPay, 1); assert.equal(k.now.claimed, 1); assert.equal(k.now.toShip, 1); assert.equal(k.now.low, true);
assert.ok(!/name|phone|address|email|pin|note|city/.test(COLUMNS));

const kept = new Map<string, boolean>();
const door = { anon: "public", allowed: async (j: string) => (j === "good" ? "u1" : null), keys: { add: async (h: string) => { kept.set(h, true); }, seen: async (h: string) => kept.get(h) === true, end: async (h: string) => { kept.set(h, false); } }, numbers: async () => ({ v: 1 }) };
const call = async (op: string, h: Record<string, string> = {}) => { const r = await open(new Request("https://x/", { method: "POST", headers: h, body: JSON.stringify({ op }) }), door); return [r.status, await r.json()] as const; };
assert.equal((await call("numbers"))[0], 401); assert.equal((await call("connect", { authorization: "Bearer bad" }))[0], 403); assert.equal((await call("connect"))[0], 403);
const [, { key }] = await call("connect", { authorization: "Bearer good" }); assert.match(key, /^jn_/); assert.ok(kept.has(await hex(key)) && !kept.has(key));
assert.equal((await call("numbers", { "x-jarvis-key": key }))[0], 200); assert.equal((await call("numbers", { "x-jarvis-key": key.slice(0, -1) + "_" }))[0], 401); assert.equal((await call("write", { "x-jarvis-key": key }))[0], 400);
await call("bye", { "x-jarvis-key": key }); assert.equal((await call("numbers", { "x-jarvis-key": key }))[0], 401);
// 3.7: a new caller goes in only through a key that the office has allowed.
const leads: unknown[] = []; let may = false; const desk = { ...door, enquiry: async (_h: string, l: Record<string, unknown>) => { if (may) leads.push(l); return may; } };
const send = async (lead: unknown, key: string, d = desk) => (await open(new Request("https://x/", { method: "POST", headers: { "x-jarvis-key": key }, body: JSON.stringify({ op: "enquiry", lead }) }), d as never)).status;
const [, { key: k2 }] = await call("connect", { authorization: "Bearer good" }); const caller = { id: "jv1798000000000", phone: "9000000001", name: "Test Caller" };
assert.equal(await send(caller, "jn_" + "x".repeat(43)), 401); assert.equal(await send(caller, k2), 403); assert.equal(leads.length, 0); may = true;
assert.equal(await send(caller, k2), 200); assert.equal(leads.length, 1); assert.equal(await send({ ...caller, id: "crm-v2" }, k2), 400); assert.equal(await send({ ...caller, phone: "12" }, k2), 400); assert.equal(await send(null, k2), 400);
assert.equal(await send(caller, k2, door as never), 400); // the shop has no such list
console.log("server: all good");
