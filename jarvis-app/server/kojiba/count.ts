// Kojiba shop: from the orders to counts and totals. Only these columns are ever read:
// created_at, status, payment_method, payment_verified, paid_claimed_at, total, bars.
// deno-lint-ignore-file no-explicit-any
import { ist, num, shift } from "../door.ts";

export const COLUMNS = "created_at,status,payment_method,payment_verified,paid_claimed_at,total,bars";

export function count(orders: any[], stock: { bars: number | null; low_at: number } | null, now: number) {
  const today = ist(now), from = shift(today, -62); const days: Record<string, Record<string, number>> = {};
  const by: Record<string, number> = { new: 0, paid: 0, packed: 0, shipped: 0, delivered: 0, cancelled: 0 };
  let sales = 0, bars = 0, toPack = 0, toPay = 0, toPayTotal = 0, claimed = 0;
  for (const o of orders) {
    by[o.status] = (by[o.status] ?? 0) + 1; const d = ist(Date.parse(o.created_at)); const day = d >= from ? (days[d] ??= {}) : null;
    if (o.status === "cancelled") { if (day) day.cancelled = (day.cancelled ?? 0) + 1; continue; }
    sales += num(o.total); bars += num(o.bars);
    if (day) { day.orders = (day.orders ?? 0) + 1; day.sales = (day.sales ?? 0) + num(o.total); day.bars = (day.bars ?? 0) + num(o.bars); }
    const waits = o.status === "new" && o.payment_method === "upi" && !o.payment_verified;
    if (waits) { toPay++; toPayTotal += num(o.total); if (o.paid_claimed_at) claimed++; }
    if (o.status === "paid" || (o.status === "new" && !waits)) toPack++;
  }
  return { v: 1, who: "kojiba", today, at: now, from, to: today, days, now: { orders: orders.length - by.cancelled, sales, bars, ...by, toPack, toPay, toPayTotal, claimed, toShip: by.packed, stock: stock?.bars ?? null, low: stock?.bars != null && stock.bars <= stock.low_at } };
}
