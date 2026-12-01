import { useRef, useState } from 'react';
import { Building2, Check, ImagePlus, Plus, Repeat2, Trash2, X } from 'lucide-react';
import { useStore } from '@/store';
import { ACCENT_SWATCHES, ALL_MODULES, PACKS, PACK_LIST, modulesRecord } from '@/industry/packs';
import { resizeLogo } from '@/lib/theme';
import { buildNav } from '@/components/nav';
import { AccentPicker, CompanyMark } from '@/components/workspace/CompanyMark';
import { AddCompanyModal } from '@/components/workspace/AddCompanyModal';
import type { IndustryId, ModuleKey, Terminology } from '@/types';
import { Badge, Button, Card, CardHeader, Input, Select, Switch, cn, confirm } from '@/ui';

/** Chips with a remove button and an "add" box — for services, areas, sources and roles. */
function ListEditor({ label, values, onChange, placeholder }: { label: string; values: string[]; onChange: (v: string[]) => void; placeholder: string }) {
  const [draft, setDraft] = useState('');
  const add = () => {
    const v = draft.trim();
    if (v && !values.some((x) => x.toLowerCase() === v.toLowerCase())) onChange([...values, v]);
    setDraft('');
  };
  return (
    <div>
      <p className="text-xs font-medium text-ink-600 mb-1.5">{label}</p>
      <div className="flex flex-wrap gap-1.5 mb-2">
        {values.map((v) => (
          <span key={v} className="inline-flex items-center gap-1 pl-3 pr-1.5 h-8 rounded-full bg-white ring-1 ring-inset ring-surface-300 text-[13px] text-ink-800">
            {v}
            <button type="button" aria-label={`Remove ${v}`} onClick={() => onChange(values.filter((x) => x !== v))} className="h-5 w-5 rounded-full hover:bg-surface-100 flex items-center justify-center text-ink-400"><X className="size-3" /></button>
          </span>
        ))}
        {values.length === 0 && <span className="text-xs text-ink-400">None yet</span>}
      </div>
      <div className="flex gap-2">
        <Input value={draft} onChange={(e) => setDraft(e.target.value)} placeholder={placeholder} onKeyDown={(e) => e.key === 'Enter' && (e.preventDefault(), add())} />
        <Button size="sm" icon={<Plus className="size-3.5" />} onClick={add} disabled={!draft.trim()}>Add</Button>
      </div>
    </div>
  );
}

const TERM_FIELDS: { key: keyof Terminology; label: string }[] = [
  { key: 'client', label: 'Client (one)' },
  { key: 'clients', label: 'Clients (many)' },
  { key: 'staff', label: 'Staff (one)' },
  { key: 'staffPlural', label: 'Staff (many)' },
  { key: 'enquiry', label: 'Enquiry (one)' },
  { key: 'enquiries', label: 'Enquiries (many)' },
  { key: 'assignment', label: 'Assignment (one)' },
  { key: 'assignments', label: 'Assignments (many)' },
  { key: 'visit', label: 'Visit (one)' },
  { key: 'visits', label: 'Visits (many)' },
  { key: 'product', label: 'Product (one)' },
  { key: 'products', label: 'Products (many)' },
];

/**
 * Everything that makes the CRM fit one company: name, logo, colour, industry,
 * the words used on screen, which modules are on, pick-lists and business details.
 * Plus the list of companies on this device, to add or switch between them.
 */
export function CompanySettings({ isAdmin }: { isAdmin: boolean }) {
  const orgId = useStore((s) => s.orgId);
  const orgName = useStore((s) => s.orgName);
  const settings = useStore((s) => s.settings);
  const others = useStore((s) => s.otherWorkspaces);
  const renameWorkspace = useStore((s) => s.renameWorkspace);
  const updateSettings = useStore((s) => s.updateSettings);
  const changeIndustry = useStore((s) => s.changeIndustry);
  const switchWorkspace = useStore((s) => s.switchWorkspace);
  const deleteWorkspace = useStore((s) => s.deleteWorkspace);
  const notify = useStore((s) => s.notify);
  const fileRef = useRef<HTMLInputElement>(null);
  const [addOpen, setAddOpen] = useState(false);
  const pack = PACKS[settings.industry];

  const moduleLabels = new Map<ModuleKey, string>();
  for (const g of buildNav(modulesRecord(ALL_MODULES), settings.terms)) for (const i of g.items) if (i.module) moduleLabels.set(i.module, i.label);

  const onLogo = async (file?: File) => {
    if (!file) return;
    try {
      const dataUrl = await resizeLogo(file);
      updateSettings({ brand: { ...settings.brand, logoDataUrl: dataUrl } });
    } catch {
      notify({ kind: 'danger', title: "Couldn't read that picture", subtitle: 'Try a PNG or JPG.' });
    }
  };

  const onIndustry = async (id: IndustryId) => {
    if (id === settings.industry) return;
    const ok = await confirm({
      title: `Switch to ${PACKS[id].label}?`,
      body: 'The words on screen, the modules and the pick-lists change to suit the new industry. Your records, logo, colour and business details stay as they are.',
      confirmLabel: 'Switch',
    });
    if (ok) {
      changeIndustry(id);
      notify({ kind: 'success', title: `Now set up for ${PACKS[id].label.toLowerCase()}` });
    }
  };

  const removeCompany = async (id: string, name: string) => {
    const ok = await confirm({ title: `Delete ${name}?`, body: 'Every record in that company on this device is deleted. Back it up first if you might need it. This cannot be undone.', danger: true, confirmLabel: 'Delete company' });
    if (ok) deleteWorkspace(id);
  };

  const disabled = !isAdmin;

  return (
    <div className="space-y-4 mb-4">
      <Card>
        <CardHeader title="Company and branding" subtitle="The app takes its colour, logo and words from here" />
        <div className="flex items-start gap-4 mb-4">
          <button type="button" disabled={disabled} onClick={() => fileRef.current?.click()} className="relative group shrink-0" aria-label="Change logo">
            <CompanyMark brand={settings.brand} name={orgName} size={72} />
            <span className="absolute inset-0 rounded-[22px] bg-black/40 text-white opacity-0 group-hover:opacity-100 flex items-center justify-center transition-opacity"><ImagePlus className="size-5" /></span>
          </button>
          <input ref={fileRef} type="file" accept="image/*" className="hidden" onChange={(e) => onLogo(e.target.files?.[0])} />
          <div className="flex-1 min-w-0 space-y-3">
            <Input label="Company name" defaultValue={orgName} key={orgId} onBlur={(e) => e.target.value.trim() && renameWorkspace(e.target.value.trim())} disabled={disabled} />
            <Input label="Tagline" defaultValue={settings.brand.tagline ?? ''} key={`${orgId}-tag`} onBlur={(e) => updateSettings({ brand: { ...settings.brand, tagline: e.target.value.trim() || undefined } })} disabled={disabled} placeholder="Care at home, with heart" />
            {settings.brand.logoDataUrl && (
              <button type="button" className="text-xs text-danger-600" onClick={() => updateSettings({ brand: { ...settings.brand, logoDataUrl: undefined } })} disabled={disabled}>Remove logo</button>
            )}
          </div>
        </div>
        <p className="text-xs font-medium text-ink-600 mb-1.5">Accent colour</p>
        <AccentPicker value={settings.brand.accent} onChange={(hex) => !disabled && updateSettings({ brand: { ...settings.brand, accent: hex } })} swatches={ACCENT_SWATCHES} />
      </Card>

      <Card>
        <CardHeader title="Industry" subtitle="Shapes the screens, words and lists to the kind of business" />
        <div className="grid sm:grid-cols-3 gap-2">
          {PACK_LIST.map((p) => {
            const on = p.id === settings.industry;
            return (
              <button
                key={p.id}
                type="button"
                disabled={disabled}
                onClick={() => onIndustry(p.id)}
                className={cn('text-left rounded-2xl p-3 ring-1 transition-all press-scale', on ? 'ring-2 ring-brand-500 bg-brand-50/60' : 'ring-surface-200 bg-white hover:bg-surface-50')}
              >
                <div className="flex items-center justify-between">
                  <span className="h-3 w-3 rounded-full" style={{ background: p.accent }} />
                  {on && <Check className="size-4 text-brand-600" />}
                </div>
                <p className="text-sm font-semibold text-ink-900 mt-2">{p.label}</p>
                <p className="text-xs text-ink-500 mt-0.5">{p.description}</p>
              </button>
            );
          })}
        </div>
      </Card>

      <div className="grid lg:grid-cols-2 gap-4">
        <Card>
          <CardHeader title="Modules" subtitle="Turn off what this company doesn't use" />
          <div className="divide-y divide-surface-100">
            {ALL_MODULES.map((m) => (
              <div key={m} className="flex items-center justify-between py-2.5">
                <div className="flex items-center gap-2">
                  <span className="text-sm text-ink-800">{moduleLabels.get(m) ?? m}</span>
                  {pack.modules.includes(m) && <Badge tone="brand">Suggested</Badge>}
                </div>
                <Switch checked={settings.modules[m]} onChange={(v) => updateSettings({ modules: { ...settings.modules, [m]: v } })} disabled={disabled} label={moduleLabels.get(m) ?? m} />
              </div>
            ))}
          </div>
        </Card>

        <Card>
          <CardHeader title="Words on screen" subtitle="Call things what your team calls them" />
          <div className="grid grid-cols-2 gap-3" key={`${orgId}-${settings.industry}`}>
            {TERM_FIELDS.map(({ key, label }) => (
              <Input key={key} label={label} defaultValue={settings.terms[key]} disabled={disabled} onBlur={(e) => e.target.value.trim() && updateSettings({ terms: { ...settings.terms, [key]: e.target.value.trim() } })} />
            ))}
          </div>
        </Card>
      </div>

      <div className="grid lg:grid-cols-2 gap-4">
        <Card>
          <CardHeader title="Lists" subtitle="The choices offered in forms" />
          <div className="space-y-5">
            <ListEditor label="Services" values={settings.services} onChange={(services) => updateSettings({ services })} placeholder="e.g. Elder care" />
            <ListEditor label="Service areas" values={settings.serviceAreas} onChange={(serviceAreas) => updateSettings({ serviceAreas })} placeholder="e.g. Salem" />
            <ListEditor label="Enquiry sources" values={settings.leadSources} onChange={(leadSources) => updateSettings({ leadSources })} placeholder="e.g. Google" />
            <ListEditor label="Staff roles" values={settings.staffRoles} onChange={(staffRoles) => updateSettings({ staffRoles })} placeholder="e.g. Physiotherapist" />
          </div>
        </Card>

        <Card>
          <CardHeader title="Business details" subtitle="Printed on invoices" />
          <div className="space-y-3" key={`${orgId}-biz`}>
            <Input label="Phone" type="tel" defaultValue={settings.business.phone ?? ''} disabled={disabled} onBlur={(e) => updateSettings({ business: { ...settings.business, phone: e.target.value.trim() || undefined } })} />
            <Input label="Email" type="email" defaultValue={settings.business.email ?? ''} disabled={disabled} onBlur={(e) => updateSettings({ business: { ...settings.business, email: e.target.value.trim() || undefined } })} />
            <Input label="Address" defaultValue={settings.business.address ?? ''} disabled={disabled} onBlur={(e) => updateSettings({ business: { ...settings.business, address: e.target.value.trim() || undefined } })} />
            <div className="grid grid-cols-2 gap-3">
              <Input label="GSTIN" defaultValue={settings.business.gstin ?? ''} disabled={disabled} onBlur={(e) => updateSettings({ business: { ...settings.business, gstin: e.target.value.trim().toUpperCase() || undefined } })} />
              <Select label="Default tax" value={String(settings.defaultTaxPct)} disabled={disabled} onChange={(e) => updateSettings({ defaultTaxPct: Number(e.target.value) })}>
                {[0, 5, 12, 18, 28].map((p) => <option key={p} value={p}>{p}%</option>)}
              </Select>
            </div>
          </div>
        </Card>
      </div>

      <Card>
        <CardHeader title="Companies on this device" subtitle="Each company has its own records, look and words" action={<Button size="sm" icon={<Plus className="size-3.5" />} onClick={() => setAddOpen(true)}>Add company</Button>} />
        <div className="divide-y divide-surface-100">
          <div className="flex items-center gap-3 py-2.5">
            <CompanyMark brand={settings.brand} name={orgName} size={36} />
            <div className="flex-1 min-w-0">
              <p className="text-sm font-medium text-ink-900 truncate">{orgName}</p>
              <p className="text-xs text-ink-500">{pack.label}</p>
            </div>
            <Badge tone="brand">Open now</Badge>
          </div>
          {Object.values(others).map((w) => (
            <div key={w.orgId} className="flex items-center gap-3 py-2.5">
              <CompanyMark brand={w.settings.brand} name={w.orgName} size={36} />
              <div className="flex-1 min-w-0">
                <p className="text-sm font-medium text-ink-900 truncate">{w.orgName}</p>
                <p className="text-xs text-ink-500">{PACKS[w.settings.industry]?.label}</p>
              </div>
              <Button size="sm" icon={<Repeat2 className="size-3.5" />} onClick={() => switchWorkspace(w.orgId)}>Switch</Button>
              {isAdmin && (
                <button aria-label={`Delete ${w.orgName}`} onClick={() => removeCompany(w.orgId, w.orgName)} className="p-1.5 text-ink-300 hover:text-danger-500"><Trash2 className="size-4" /></button>
              )}
            </div>
          ))}
        </div>
        {Object.keys(others).length === 0 && (
          <p className="text-xs text-ink-400 mt-2 flex items-center gap-1.5"><Building2 className="size-3.5" /> Add another company, like Auravelle Cosmetics, and the whole app changes to suit it when you switch.</p>
        )}
      </Card>

      <AddCompanyModal open={addOpen} onClose={() => setAddOpen(false)} />
    </div>
  );
}
