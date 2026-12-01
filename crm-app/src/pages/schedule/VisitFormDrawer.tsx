import { useEffect, useState } from 'react';
import { useStore } from '@/store';
import { useOrgId } from '@/store/selectors';
import { useAssignments, useCaregivers, usePatients, useSettings } from '@/store/homecare';
import type { Visit, VisitStatus } from '@/types';
import { uid, nowIso } from '@/lib/id';
import { localDate } from '@/lib/format';
import { VISIT_STATUS } from '@/lib/status';
import { Button, Drawer, Input, Select, Textarea, confirm } from '@/ui';
import { SuggestInput } from '../homecare/shared';
import { clean } from '../homecare/util';

const pad = (n: number) => String(n).padStart(2, '0');

/** Schedule a home visit (nursing, physio, doctor, lab). */
export function VisitFormDrawer({ open, onClose, visit, patientId: presetPatient, date: presetDate }: { open: boolean; onClose: () => void; visit?: Visit; patientId?: string; date?: string }) {
  const upsert = useStore((s) => s.upsert);
  const remove = useStore((s) => s.remove);
  const notify = useStore((s) => s.notify);
  const orgId = useOrgId();
  const settings = useSettings();
  const patients = usePatients();
  const caregivers = useCaregivers();
  const assignments = useAssignments();
  const t = settings.terms;

  const [patientId, setPatientId] = useState('');
  const [caregiverId, setCaregiverId] = useState('');
  const [service, setService] = useState('');
  const [date, setDate] = useState('');
  const [time, setTime] = useState('10:00');
  const [duration, setDuration] = useState('60');
  const [status, setStatus] = useState<VisitStatus>('scheduled');
  const [notes, setNotes] = useState('');

  useEffect(() => {
    if (!open) return;
    const v = visit;
    const at = v ? new Date(v.scheduledAt) : undefined;
    setPatientId(v?.patientId ?? presetPatient ?? '');
    setCaregiverId(v?.caregiverId ?? '');
    setService(v?.service ?? '');
    setDate(at ? localDate(at) : (presetDate ?? localDate()));
    setTime(at ? `${pad(at.getHours())}:${pad(at.getMinutes())}` : '10:00');
    setDuration(String(v?.durationMins ?? 60));
    setStatus(v?.status ?? 'scheduled');
    setNotes(v?.notes ?? '');
  }, [open, visit, presetPatient, presetDate]);

  // Suggest the caregiver already placed with this patient.
  const onPatient = (id: string) => {
    setPatientId(id);
    if (!caregiverId) {
      const a = assignments.find((x) => x.patientId === id && x.status === 'active');
      if (a?.caregiverIds[0]) setCaregiverId(a.caregiverIds[0]);
      if (a?.service && !service) setService(a.service);
    }
  };

  const ok = !!patientId && !!date && !!time;
  const save = () => {
    if (!ok) return;
    const scheduledAt = new Date(`${date}T${time}:00`).toISOString();
    const active = assignments.find((x) => x.patientId === patientId && x.status === 'active');
    upsert('visits', {
      id: visit?.id ?? uid('vis_'),
      orgId,
      patientId,
      caregiverId: caregiverId || undefined,
      assignmentId: visit?.assignmentId ?? active?.id,
      service: clean(service),
      scheduledAt,
      durationMins: Number(duration) || 60,
      status,
      checkInAt: visit?.checkInAt,
      checkOutAt: visit?.checkOutAt,
      vitals: visit?.vitals,
      notes: clean(notes),
      createdAt: visit?.createdAt ?? nowIso(),
      updatedAt: nowIso(),
    });
    notify({ kind: 'success', title: visit ? `${t.visit} updated` : `${t.visit} scheduled` });
    onClose();
  };

  const del = async () => {
    if (!visit) return;
    if (await confirm({ title: `Delete this ${t.visit.toLowerCase()}?`, body: 'Its vitals and notes are deleted too.', danger: true, confirmLabel: 'Delete' })) {
      remove('visits', visit.id);
      onClose();
    }
  };

  return (
    <Drawer
      open={open}
      onClose={onClose}
      title={visit ? `Edit ${t.visit.toLowerCase()}` : `Schedule a ${t.visit.toLowerCase()}`}
      footer={
        <>
          {visit && <Button variant="danger" onClick={del} className="mr-auto">Delete</Button>}
          <Button onClick={onClose}>Cancel</Button>
          <Button variant="primary" onClick={save} disabled={!ok}>{visit ? 'Save' : 'Schedule'}</Button>
        </>
      }
    >
      <div className="space-y-4">
        <Select label={t.client} required value={patientId} onChange={(e) => onPatient(e.target.value)}>
          <option value="">Choose…</option>
          {patients.filter((p) => p.status !== 'discharged' || p.id === patientId).map((p) => (
            <option key={p.id} value={p.id}>{p.name} · {p.code}</option>
          ))}
        </Select>
        <Select label={t.staff} value={caregiverId} onChange={(e) => setCaregiverId(e.target.value)}>
          <option value="">Not assigned yet</option>
          {caregivers.filter((c) => c.availability !== 'inactive' || c.id === caregiverId).map((c) => (
            <option key={c.id} value={c.id}>{c.name} · {c.role}</option>
          ))}
        </Select>
        <SuggestInput id="vis-service" label="Service" value={service} onChange={setService} options={settings.services} />
        <div className="grid grid-cols-3 gap-3">
          <Input label="Date" type="date" required value={date} onChange={(e) => setDate(e.target.value)} />
          <Input label="Time" type="time" required value={time} onChange={(e) => setTime(e.target.value)} />
          <Select label="Length" value={duration} onChange={(e) => setDuration(e.target.value)}>
            {[30, 45, 60, 90, 120, 180, 240, 480, 720].map((m) => (
              <option key={m} value={m}>{m < 60 ? `${m} min` : `${m / 60} h`}</option>
            ))}
          </Select>
        </div>
        {visit && (
          <Select label="Status" value={status} onChange={(e) => setStatus(e.target.value as VisitStatus)}>
            {Object.entries(VISIT_STATUS).map(([k, v]) => (
              <option key={k} value={k}>{v.label}</option>
            ))}
          </Select>
        )}
        <Textarea label="Notes" value={notes} onChange={(e) => setNotes(e.target.value)} placeholder="What to do on this visit" />
      </div>
    </Drawer>
  );
}
