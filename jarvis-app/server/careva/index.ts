// Careva+ project: jarvis-numbers. See ../door.ts for what it lets out.
import { createClient } from "npm:@supabase/supabase-js@2";
import { keyList, open } from "../door.ts";
import { count } from "./count.ts";

const url = Deno.env.get("SUPABASE_URL")!, anon = Deno.env.get("SUPABASE_ANON_KEY")!, quiet = { auth: { persistSession: false, autoRefreshToken: false } };
const db = createClient(url, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!, quiet);

Deno.serve((req) => open(req, {
  anon,
  // The CRM's own rule decides who belongs to the office.
  async allowed(jwt) {
    const me = createClient(url, anon, { ...quiet, global: { headers: { Authorization: `Bearer ${jwt}` } } });
    const { data: u } = await me.auth.getUser(jwt); if (!u?.user?.email_confirmed_at) return null;
    const { data } = await me.rpc("crm_is_allowed"); return data === true ? u.user.id : null;
  },
  keys: keyList(db),
  async enquiry(hash, lead) {
    const { data } = await db.from("jarvis_keys").select("can_enquire").eq("key_hash", hash).eq("revoked", false).maybeSingle(); if (!data?.can_enquire) return false;
    const { error } = await db.rpc("jarvis_add_enquiry", { lead }); if (error) throw error; return true;
  },
  async numbers() { const { data, error } = await db.from("crm_store").select("data").eq("id", "crm-v2").single(); if (error) throw error; return count(data.data, Date.now()); },
}));
