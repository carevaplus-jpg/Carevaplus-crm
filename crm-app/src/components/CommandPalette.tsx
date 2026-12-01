import { useEffect, useMemo, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { useNavigate } from 'react-router-dom';
import { Search, Building2, KanbanSquare, ArrowRight, Inbox, CornerDownLeft } from 'lucide-react';
import { useCompanies, useContacts, useDeals } from '@/store/selectors';
import { useCaregivers, useEnquiries, useModules, usePatients, useTerms } from '@/store/homecare';
import { fullName, money } from '@/lib/format';
import { Avatar } from '@/ui';
import { buildNav, type NavItem } from './nav';

interface Hit {
  id: string;
  kind: 'page' | 'person' | 'company' | 'deal' | 'enquiry';
  title: string;
  subtitle: string;
  to: string;
  avatarHue?: number;
  icon?: NavItem['icon'];
}

/** Spotlight-style search across every record type the active company uses. */
export function CommandPalette({ open, onClose }: { open: boolean; onClose: () => void }) {
  const [q, setQ] = useState('');
  const [active, setActive] = useState(0);
  const inputRef = useRef<HTMLInputElement>(null);
  const navigate = useNavigate();
  const modules = useModules();
  const t = useTerms();
  const contacts = useContacts();
  const companies = useCompanies();
  const deals = useDeals();
  const patients = usePatients();
  const caregivers = useCaregivers();
  const enquiries = useEnquiries();
  const pages = useMemo(() => buildNav(modules, t).flatMap((g) => g.items), [modules, t]);

  useEffect(() => {
    if (open) {
      setQ('');
      setActive(0);
      requestAnimationFrame(() => inputRef.current?.focus());
      document.body.style.overflow = 'hidden';
    } else {
      document.body.style.overflow = '';
    }
    return () => {
      document.body.style.overflow = '';
    };
  }, [open]);

  const hits = useMemo<Hit[]>(() => {
    const needle = q.trim().toLowerCase();
    const has = (s: string) => s.toLowerCase().includes(needle);
    const out: Hit[] = [];
    const pagesHits = pages.filter((p) => !needle || has(p.label)).map((p) => ({ id: p.to, kind: 'page' as const, title: p.label, subtitle: 'Open', to: p.to, icon: p.icon }));
    if (!needle) {
      if (modules.patients) out.push(...patients.slice(0, 4).map((p) => ({ id: p.id, kind: 'person' as const, title: p.name, subtitle: [p.code, p.area].filter(Boolean).join(' · '), to: `/patients/${p.id}`, avatarHue: p.avatarHue })));
      if (modules.contacts) out.push(...contacts.slice(0, 3).map((c) => ({ id: c.id, kind: 'person' as const, title: fullName(c), subtitle: c.title ?? c.email ?? '', to: `/contacts/${c.id}`, avatarHue: c.avatarHue })));
      return [...out, ...pagesHits.slice(0, 6)];
    }
    if (modules.patients)
      for (const p of patients)
        if (has(`${p.name} ${p.code} ${p.phone ?? ''} ${p.familyName ?? ''} ${p.familyPhone ?? ''} ${p.area ?? ''}`))
          out.push({ id: p.id, kind: 'person', title: p.name, subtitle: `${t.client} · ${[p.code, p.area].filter(Boolean).join(' · ')}`, to: `/patients/${p.id}`, avatarHue: p.avatarHue });
    if (modules.caregivers)
      for (const c of caregivers)
        if (has(`${c.name} ${c.code} ${c.phone ?? ''} ${c.role} ${c.area ?? ''}`))
          out.push({ id: c.id, kind: 'person', title: c.name, subtitle: `${c.role} · ${c.code}`, to: `/caregivers/${c.id}`, avatarHue: c.avatarHue });
    if (modules.enquiries)
      for (const e of enquiries)
        if (has(`${e.contactName} ${e.patientName ?? ''} ${e.code} ${e.phone ?? ''} ${e.service ?? ''}`))
          out.push({ id: e.id, kind: 'enquiry', title: e.patientName ? `${e.contactName} (for ${e.patientName})` : e.contactName, subtitle: `${t.enquiry} · ${[e.code, e.service].filter(Boolean).join(' · ')}`, to: `/enquiries?open=${e.id}` });
    if (modules.contacts)
      for (const c of contacts)
        if (has(`${fullName(c)} ${c.email ?? ''} ${c.title ?? ''} ${c.phone ?? ''}`))
          out.push({ id: c.id, kind: 'person', title: fullName(c), subtitle: c.title ?? c.email ?? '', to: `/contacts/${c.id}`, avatarHue: c.avatarHue });
    if (modules.companies)
      for (const co of companies)
        if (has(`${co.name} ${co.industry ?? ''}`)) out.push({ id: co.id, kind: 'company', title: co.name, subtitle: [co.industry, co.city].filter(Boolean).join(' · '), to: `/companies/${co.id}` });
    if (modules.deals)
      for (const d of deals) if (has(d.name)) out.push({ id: d.id, kind: 'deal', title: d.name, subtitle: money(d.amount, d.currency), to: `/deals/${d.id}` });
    return [...out.slice(0, 20), ...pagesHits.slice(0, 4)];
  }, [q, pages, modules, t, patients, caregivers, enquiries, contacts, companies, deals]);

  useEffect(() => setActive(0), [hits.length]);

  const go = (hit?: Hit) => {
    const h = hit ?? hits[active];
    if (!h) return;
    navigate(h.to);
    onClose();
  };

  if (!open) return null;

  const placeholder = modules.patients ? `Search ${t.clients.toLowerCase()}, ${t.staffPlural.toLowerCase()}, ${t.enquiries.toLowerCase()}…` : 'Search contacts, companies, deals…';

  return createPortal(
    <div className="fixed inset-0 z-[70] flex items-start justify-center pt-[10vh] px-4">
      <div className="absolute inset-0 bg-navy-950/30 backdrop-blur-[6px] animate-[fadeIn_.15s_ease-out]" onClick={onClose} />
      <div
        className="glass-chrome relative w-full max-w-xl rounded-[var(--radius-2xl)] overflow-hidden animate-[pop_.22s_var(--ease-spring)]"
        onKeyDown={(e) => {
          if (e.key === 'ArrowDown') {
            e.preventDefault();
            setActive((a) => Math.min(hits.length - 1, a + 1));
          } else if (e.key === 'ArrowUp') {
            e.preventDefault();
            setActive((a) => Math.max(0, a - 1));
          } else if (e.key === 'Enter') {
            e.preventDefault();
            go();
          } else if (e.key === 'Escape') {
            onClose();
          }
        }}
      >
        <div className="flex items-center gap-3 px-5" style={{ height: 60 }}>
          <Search className="size-5 text-ink-400" />
          <input
            ref={inputRef}
            value={q}
            onChange={(e) => setQ(e.target.value)}
            placeholder={placeholder}
            aria-label="Search"
            className="flex-1 outline-none text-[17px] placeholder:text-ink-400 bg-transparent"
          />
          <kbd className="hidden sm:inline text-[10px] text-ink-400 bg-white/70 rounded-md px-1.5 py-0.5">Esc</kbd>
        </div>
        <div className="max-h-[56vh] overflow-y-auto px-2 pb-2 border-t border-black/5 pt-2">
          {hits.length === 0 && <p className="text-sm text-ink-400 text-center py-8">No matches.</p>}
          {hits.map((h, i) => {
            const Icon = h.icon;
            return (
              <button
                key={`${h.kind}-${h.id}`}
                onMouseEnter={() => setActive(i)}
                onClick={() => go(h)}
                className={`w-full flex items-center gap-3 px-3 py-2.5 rounded-xl text-left transition-colors ${i === active ? 'bg-brand-600 text-white' : ''}`}
              >
                {h.kind === 'person' ? (
                  <Avatar name={h.title} hue={h.avatarHue} size={30} />
                ) : (
                  <div className={`h-[30px] w-[30px] rounded-lg flex items-center justify-center ${i === active ? 'bg-white/20 text-white' : 'bg-white/80 text-brand-600 ring-1 ring-black/5'}`}>
                    {Icon ? <Icon className="size-4" /> : h.kind === 'company' ? <Building2 className="size-4" /> : h.kind === 'enquiry' ? <Inbox className="size-4" /> : <KanbanSquare className="size-4" />}
                  </div>
                )}
                <div className="flex-1 min-w-0">
                  <p className={`text-sm font-medium truncate ${i === active ? 'text-white' : 'text-ink-900'}`}>{h.title}</p>
                  {h.subtitle && <p className={`text-xs truncate ${i === active ? 'text-white/75' : 'text-ink-500'}`}>{h.subtitle}</p>}
                </div>
                {i === active && (h.kind === 'page' ? <CornerDownLeft className="size-3.5 text-white/80" /> : <ArrowRight className="size-3.5 text-white/80" />)}
              </button>
            );
          })}
        </div>
      </div>
    </div>,
    document.body,
  );
}
