import type { BadgeTone } from '@/ui/Badge';
import type {
  ApplicantStage,
  Assignment,
  Caregiver,
  CarePlan,
  ContactStatus,
  EnquiryStatus,
  InvoiceStatus,
  PartnerType,
  Patient,
  PaymentMode,
  PayrollEntry,
  QuoteStatus,
  ShiftType,
  TaskPriority,
  Visit,
} from '@/types';

export const CONTACT_STATUS: Record<ContactStatus, { label: string; tone: BadgeTone }> = {
  lead: { label: 'Lead', tone: 'neutral' },
  prospect: { label: 'Prospect', tone: 'brand' },
  customer: { label: 'Customer', tone: 'success' },
  churned: { label: 'Churned', tone: 'danger' },
};

export const QUOTE_STATUS: Record<QuoteStatus, { label: string; tone: BadgeTone }> = {
  draft: { label: 'Draft', tone: 'neutral' },
  sent: { label: 'Sent', tone: 'brand' },
  accepted: { label: 'Accepted', tone: 'success' },
  declined: { label: 'Declined', tone: 'danger' },
  expired: { label: 'Expired', tone: 'warning' },
};

export const INVOICE_STATUS: Record<InvoiceStatus, { label: string; tone: BadgeTone }> = {
  draft: { label: 'Draft', tone: 'neutral' },
  sent: { label: 'Sent', tone: 'brand' },
  partial: { label: 'Part paid', tone: 'warning' },
  paid: { label: 'Paid', tone: 'success' },
  overdue: { label: 'Overdue', tone: 'danger' },
  void: { label: 'Void', tone: 'neutral' },
};

export const TASK_PRIORITY: Record<TaskPriority, { label: string; tone: BadgeTone }> = {
  low: { label: 'Low', tone: 'neutral' },
  medium: { label: 'Medium', tone: 'warning' },
  high: { label: 'High', tone: 'danger' },
};

type Pill = { label: string; tone: BadgeTone };

export const PATIENT_STATUS: Record<Patient['status'], Pill> = {
  active: { label: 'Active', tone: 'success' },
  on_hold: { label: 'On hold', tone: 'warning' },
  discharged: { label: 'Discharged', tone: 'neutral' },
};

export const ENQUIRY_STATUS: Record<EnquiryStatus, Pill & { hint: string }> = {
  new: { label: 'New', tone: 'brand', hint: 'Just came in' },
  contacted: { label: 'Contacted', tone: 'neutral', hint: 'Spoke to the family' },
  assessment: { label: 'Assessment', tone: 'warning', hint: 'Home visit or call to assess' },
  quoted: { label: 'Quoted', tone: 'warning', hint: 'Rate shared, awaiting decision' },
  won: { label: 'Started', tone: 'success', hint: 'Service started' },
  not_started: { label: 'Not started', tone: 'neutral', hint: 'Decided to wait' },
  lost: { label: 'Lost', tone: 'danger', hint: 'Went elsewhere or cancelled' },
};
export const ENQUIRY_ORDER: EnquiryStatus[] = ['new', 'contacted', 'assessment', 'quoted', 'won', 'not_started', 'lost'];
export const ENQUIRY_OPEN: EnquiryStatus[] = ['new', 'contacted', 'assessment', 'quoted'];

export const CAREGIVER_AVAILABILITY: Record<Caregiver['availability'], Pill> = {
  available: { label: 'Available', tone: 'success' },
  on_case: { label: 'On a case', tone: 'brand' },
  on_leave: { label: 'On leave', tone: 'warning' },
  inactive: { label: 'Inactive', tone: 'neutral' },
};

export const ASSIGNMENT_STATUS: Record<Assignment['status'], Pill> = {
  active: { label: 'Active', tone: 'success' },
  paused: { label: 'Paused', tone: 'warning' },
  completed: { label: 'Completed', tone: 'neutral' },
  cancelled: { label: 'Cancelled', tone: 'danger' },
};

export const SHIFT_TYPE: Record<ShiftType, { label: string; short: string }> = {
  '24h': { label: '24-hour live-in', short: '24h' },
  '12h_day': { label: '12-hour day', short: '12h day' },
  '12h_night': { label: '12-hour night', short: '12h night' },
  '8h': { label: '8-hour shift', short: '8h' },
  visit: { label: 'Per visit', short: 'Visit' },
};

export const VISIT_STATUS: Record<Visit['status'], Pill> = {
  scheduled: { label: 'Scheduled', tone: 'brand' },
  checked_in: { label: 'In progress', tone: 'warning' },
  completed: { label: 'Completed', tone: 'success' },
  missed: { label: 'Missed', tone: 'danger' },
  cancelled: { label: 'Cancelled', tone: 'neutral' },
};

export const CAREPLAN_STATUS: Record<CarePlan['status'], Pill> = {
  active: { label: 'Active', tone: 'success' },
  completed: { label: 'Completed', tone: 'neutral' },
};

export const PAYROLL_STATUS: Record<PayrollEntry['status'], Pill> = {
  pending: { label: 'To pay', tone: 'warning' },
  paid: { label: 'Paid', tone: 'success' },
};

export const PAYMENT_MODE: Record<PaymentMode, string> = { cash: 'Cash', upi: 'UPI', bank: 'Bank transfer', card: 'Card', cheque: 'Cheque' };

export const APPLICANT_STAGE: Record<ApplicantStage, Pill> = {
  applied: { label: 'Applied', tone: 'neutral' },
  screening: { label: 'Screening', tone: 'brand' },
  interview: { label: 'Interview', tone: 'warning' },
  verification: { label: 'Verification', tone: 'warning' },
  offer: { label: 'Offer', tone: 'brand' },
  hired: { label: 'Hired', tone: 'success' },
  rejected: { label: 'Rejected', tone: 'danger' },
};
export const APPLICANT_ORDER: ApplicantStage[] = ['applied', 'screening', 'interview', 'verification', 'offer', 'hired', 'rejected'];

export const PARTNER_TYPE: Record<PartnerType, string> = {
  doctor: 'Doctor',
  hospital: 'Hospital',
  clinic: 'Clinic',
  pharmacy: 'Pharmacy',
  network: 'Business network',
  other: 'Other',
};

export const MOBILITY: Record<NonNullable<Patient['mobility']>, string> = {
  independent: 'Walks independently',
  assisted: 'Needs support to walk',
  wheelchair: 'Wheelchair',
  bedridden: 'Bedridden',
};
