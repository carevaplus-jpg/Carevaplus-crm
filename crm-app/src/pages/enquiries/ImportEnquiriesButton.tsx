import { useRef, type ChangeEvent } from 'react';
import { Upload } from 'lucide-react';
import { useStore } from '@/store';
import { useTerms } from '@/store/homecare';
import { nowIso } from '@/lib/id';
import { parseEnquiryFile, planEnquiryImport } from '@/lib/enquiryImport';
import { Button, confirm } from '@/ui';

/** Adds enquiries from a saved enquiry list (.json). Existing enquiries are never changed. */
export function ImportEnquiriesButton({ variant = 'secondary' }: { variant?: 'secondary' | 'ghost' }) {
  const t = useTerms();
  const inputRef = useRef<HTMLInputElement>(null);
  const upsertMany = useStore((s) => s.upsertMany);
  const notify = useStore((s) => s.notify);
  const noun = t.enquiries.toLowerCase();

  const onFile = async (e: ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    try {
      const s = useStore.getState();
      const plan = planEnquiryImport(parseEnquiryFile(await file.text()), s.data.enquiries, s.orgId, nowIso());
      const skipped = [
        plan.alreadyHere ? `${plan.alreadyHere} already here` : '',
        plan.unusable ? `${plan.unusable} missing a date or name` : '',
      ].filter(Boolean).join(', ');
      if (plan.toAdd.length === 0) {
        notify({ kind: 'info', title: `No new ${noun} to add`, subtitle: skipped || undefined });
        return;
      }
      const ok = await confirm({
        title: `Add ${plan.toAdd.length} ${noun}?`,
        body: [
          plan.title ? `From “${plan.title}”.` : '',
          `They're added as new; nothing already in the app changes.`,
          skipped ? `Skipping ${skipped}.` : '',
          plan.checkPhone ? `${plan.checkPhone} have a phone number that isn't 10 digits, worth checking.` : '',
        ].filter(Boolean).join(' '),
        confirmLabel: `Add ${plan.toAdd.length}`,
      });
      if (!ok) return;
      upsertMany('enquiries', plan.toAdd);
      notify({ kind: 'success', title: `${plan.toAdd.length} ${noun} added`, subtitle: skipped ? `Skipped ${skipped}` : undefined });
    } catch (err) {
      notify({ kind: 'danger', title: 'Could not import', subtitle: err instanceof Error ? err.message : String(err) });
    }
  };

  return (
    <>
      <input ref={inputRef} type="file" accept="application/json,.json,text/plain,application/octet-stream" className="hidden" onChange={onFile} />
      <Button variant={variant} icon={<Upload className="size-4" />} onClick={() => inputRef.current?.click()}>
        Import
      </Button>
    </>
  );
}
