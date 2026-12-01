import { useEffect, useState } from 'react';
import { CheckCircle2, Info, AlertTriangle, XCircle, X } from 'lucide-react';
import { useStore, type Toast } from '@/store';
import { haptic, hapticNotification, ImpactStyle, NotificationType } from '@/lib/native';
import { cn } from './cn';

const TOAST_HAPTIC: Record<Toast['kind'], () => void> = {
  success: () => hapticNotification(NotificationType.Success),
  danger: () => hapticNotification(NotificationType.Error),
  warning: () => hapticNotification(NotificationType.Warning),
  info: () => haptic(ImpactStyle.Light),
};

const ICONS = { success: CheckCircle2, info: Info, warning: AlertTriangle, danger: XCircle };
const TONE: Record<Toast['kind'], string> = {
  success: 'text-success-500',
  info: 'text-brand-500',
  warning: 'text-warning-500',
  danger: 'text-danger-500',
};

/** A tick that draws itself and gives a small pop: the "done" moment. */
function DrawnCheck({ className }: { className?: string }) {
  return (
    <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth={2.2} strokeLinecap="round" strokeLinejoin="round" className={cn('check-draw', className)} aria-hidden>
      <circle cx="12" cy="12" r="9.5" pathLength={1} />
      <path d="m7.8 12.3 2.9 2.9 5.6-6" pathLength={1} />
    </svg>
  );
}

function ToastItem({ toast }: { toast: Toast }) {
  const dismiss = useStore((s) => s.dismissToast);
  const [leaving, setLeaving] = useState(false);
  const Icon = ICONS[toast.kind];
  useEffect(() => {
    TOAST_HAPTIC[toast.kind]();
    const t = setTimeout(() => setLeaving(true), 4000);
    return () => clearTimeout(t);
  }, [toast]);
  useEffect(() => {
    if (!leaving) return;
    const t = setTimeout(() => dismiss(toast.id), 240);
    return () => clearTimeout(t);
  }, [leaving, dismiss, toast.id]);
  return (
    <div className={cn('glass-navy flex items-start gap-3 text-white rounded-xl px-4 py-3 min-w-[280px] max-w-sm', leaving ? 'toast-out' : 'animate-[toastIn_.25s_var(--ease-spring)]')}>
      {toast.kind === 'success' ? <DrawnCheck className={cn('size-5 shrink-0 mt-0.5', TONE.success)} /> : <Icon className={cn('size-5 shrink-0 mt-0.5', TONE[toast.kind])} />}
      <div className="flex-1 min-w-0">
        <p className="text-sm font-medium">{toast.title}</p>
        {toast.subtitle && <p className="text-xs text-white/60 mt-0.5">{toast.subtitle}</p>}
      </div>
      <button onClick={() => setLeaving(true)} aria-label="Dismiss" className="text-white/40 hover:text-white/80">
        <X className="size-4" />
      </button>
    </div>
  );
}

export function Toasts() {
  const toasts = useStore((s) => s.toasts);
  return (
    <div className="fixed bottom-5 right-5 z-[60] flex flex-col gap-2 items-end safe-bottom safe-x">
      {toasts.map((t) => (
        <ToastItem key={t.id} toast={t} />
      ))}
      <style>{`@keyframes toastIn { from { transform: translateY(8px); opacity: 0 } to { transform: translateY(0); opacity: 1 } }`}</style>
    </div>
  );
}
