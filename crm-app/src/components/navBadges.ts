import { useMemo } from 'react';
import { useTasks } from '@/store/selectors';
import { useEnquiries } from '@/store/homecare';
import { ENQUIRY_OPEN } from '@/lib/status';
import { localDate } from '@/lib/format';

/** Counts shown on nav items: overdue tasks and enquiry follow-ups due. */
export function useNavBadges(): Record<string, number> {
  const tasks = useTasks();
  const enquiries = useEnquiries();
  return useMemo(() => {
    const now = new Date();
    const today = localDate(now);
    return {
      '/tasks': tasks.filter((t) => !t.done && new Date(t.dueAt) <= now).length,
      '/enquiries': enquiries.filter((e) => ENQUIRY_OPEN.includes(e.status) && e.followUpAt && e.followUpAt.slice(0, 10) <= today).length,
    };
  }, [tasks, enquiries]);
}
