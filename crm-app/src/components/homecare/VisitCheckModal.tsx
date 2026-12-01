import { useEffect, useState } from 'react';
import { useStore } from '@/store';
import type { Visit } from '@/types';
import { nowIso } from '@/lib/id';
import { hapticNotification } from '@/lib/native';
import { Button, Input, Modal, Textarea } from '@/ui';

const n = (v: string) => (v.trim() === '' || Number.isNaN(Number(v)) ? undefined : Number(v));

/** Check out of a visit: record vitals and what was done. */
export function VisitCheckModal({ visit, open, onClose }: { visit: Visit; open: boolean; onClose: () => void }) {
  const upsert = useStore((s) => s.upsert);
  const notify = useStore((s) => s.notify);
  const [bp, setBp] = useState('');
  const [pulse, setPulse] = useState('');
  const [temp, setTemp] = useState('');
  const [spo2, setSpo2] = useState('');
  const [sugar, setSugar] = useState('');
  const [weight, setWeight] = useState('');
  const [notes, setNotes] = useState('');

  useEffect(() => {
    if (!open) return;
    const v = visit.vitals ?? {};
    setBp(v.bp ?? '');
    setPulse(v.pulse?.toString() ?? '');
    setTemp(v.temp?.toString() ?? '');
    setSpo2(v.spo2?.toString() ?? '');
    setSugar(v.sugar?.toString() ?? '');
    setWeight(v.weight?.toString() ?? '');
    setNotes(visit.notes ?? '');
  }, [open, visit]);

  const save = () => {
    upsert('visits', {
      ...visit,
      status: 'completed',
      checkInAt: visit.checkInAt ?? nowIso(),
      checkOutAt: visit.checkOutAt ?? nowIso(),
      vitals: { bp: bp.trim() || undefined, pulse: n(pulse), temp: n(temp), spo2: n(spo2), sugar: n(sugar), weight: n(weight) },
      notes: notes.trim() || undefined,
      updatedAt: nowIso(),
    });
    hapticNotification();
    notify({ kind: 'success', title: 'Visit completed', subtitle: 'Vitals saved to the care record' });
    onClose();
  };

  return (
    <Modal
      open={open}
      onClose={onClose}
      title="Vitals and notes"
      width={480}
      footer={
        <>
          <Button onClick={onClose}>Cancel</Button>
          <Button variant="primary" onClick={save}>Complete visit</Button>
        </>
      }
    >
      <div className="space-y-4">
        <div className="grid grid-cols-3 gap-3">
          <Input label="BP" value={bp} onChange={(e) => setBp(e.target.value)} placeholder="120/80" />
          <Input label="Pulse" inputMode="numeric" value={pulse} onChange={(e) => setPulse(e.target.value)} placeholder="bpm" />
          <Input label="Temp °F" inputMode="decimal" value={temp} onChange={(e) => setTemp(e.target.value)} placeholder="98.6" />
          <Input label="SpO₂ %" inputMode="numeric" value={spo2} onChange={(e) => setSpo2(e.target.value)} placeholder="98" />
          <Input label="Sugar" inputMode="numeric" value={sugar} onChange={(e) => setSugar(e.target.value)} placeholder="mg/dL" />
          <Input label="Weight kg" inputMode="decimal" value={weight} onChange={(e) => setWeight(e.target.value)} />
        </div>
        <Textarea label="What was done" value={notes} onChange={(e) => setNotes(e.target.value)} placeholder="Dressing changed, medicines given, family updated…" />
      </div>
    </Modal>
  );
}
