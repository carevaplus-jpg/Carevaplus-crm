// Auravelle store project: jarvis-numbers. See ../door.ts for what it lets out.
import { createClient } from "npm:@supabase/supabase-js@2";
import { keyList, open } from "../door.ts";
import { COLUMNS, count } from "./count.ts";

const url = Deno.env.get("SUPABASE_URL")!, anon = Deno.env.get("SUPABASE_ANON_KEY")!, quiet = { auth: { persistSession: false, autoRefreshToken: false } };
const db = createClient(url, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!, quiet);

Deno.serve((req) => open(req, {
  anon,
  // The shop's own rule: only the owner's sign-in can see the stock row.
  async allowed(jwt) {
    const me = createClient(url, anon, { ...quiet, global: { headers: { Authorization: `Bearer ${jwt}` } } });
    const { data: u } = await me.auth.getUser(jwt); if (!u?.user?.email_confirmed_at) return null;
    const { data } = await me.from("inventory").select("id").eq("id", 1); return data?.length === 1 ? u.user.id : null;
  },
  keys: keyList(db),
  async numbers() {
    const orders: unknown[] = [];
    for (let i = 0; i < 20; i++) { const { data, error } = await db.from("orders").select(COLUMNS).order("created_at").range(i * 1000, i * 1000 + 999); if (error) throw error; orders.push(...data); if (data.length < 1000) break; }
    const { data: stock } = await db.from("inventory").select("bars,low_at").eq("id", 1).maybeSingle();
    return count(orders as never[], stock, Date.now());
  },
}));
