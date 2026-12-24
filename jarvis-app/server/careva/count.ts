// CarevaPlus: from the office's own CRM record to counts and totals, and nothing else.
// deno-lint-ignore-file no-explicit-any
import { ist, num, shift } from "../door.ts";

export function count(c: any, now: number) {
  const today = ist(now), from = shift(today, -62), to = shift(today, 31);
  const days: Record<string, Record<string, number>> = {};
  const add = (day: unknown, k: string, n = 1) => { const d = String(day || "").slice(0, 10); if (d >= from && d <= to) { (days[d] ??= {})[k] = ((days[d] ??= {})[k] ?? 0) + n; } };
  const list = (k: string) => (Array.isArray(c?.[k]) ? c[k] : []) as any[];
  const total = (i: any) => Math.round((i.items ?? []).reduce((t: number, x: any) => t + num(x.q) * num(x.r), 0));

  let stillLive = 0;
  for (const v of list("visits")) {
    const st = String(v.st || "sched"); if (/cancel/i.test(st)) continue;
    add(v.date, "duties"); add(v.date, /live/i.test(st) ? "live" : /done/i.test(st) ? "done" : "planned");
    if (/live/i.test(st) && String(v.date) < today) stillLive++;
  }
  const leads = list("leads"); for (const l of leads) if (num(l.t) > 0) add(ist(num(l.t)), "enquiries");
  const due = list("inv").filter((i) => i.st === "due"); const late = due.filter((i) => i.due && String(i.due) < today);
  const left = (l: any[]) => l.reduce((t, i) => t + Math.max(0, total(i) - num(i.adv)), 0);
  for (const i of list("inv")) if (i.st === "paid" && i.paidOn) { add(i.paidOn, "paidBills"); add(i.paidOn, "paid", total(i)); }
  const p = list("patients"), s = list("staff");
  return {
    v: 1, who: "careva", today, at: now, from, to, days,
    now: {
      patients: p.filter((x) => x.st === "active").length, patientsAll: p.length,
      staff: s.length, staffOn: s.filter((x) => x.st === "duty").length, staffFree: s.filter((x) => x.st === "free").length, staffLeave: s.filter((x) => /leave|off/i.test(x.st || "")).length,
      enquiries: leads.length, enquiriesNew: leads.filter((l) => l.stage === "new").length, enquiriesWon: leads.filter((l) => l.stage === "won").length, enquiriesLost: leads.filter((l) => l.stage === "lost").length,
      callBacks: leads.filter((l) => l.fu && String(l.fu).slice(0, 10) <= today && l.stage !== "won" && l.stage !== "lost").length,
      billsDue: due.length, dueTotal: left(due), billsLate: late.length, lateTotal: left(late), stillLive,
    },
  };
}
