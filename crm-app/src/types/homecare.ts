/**
 * Home health care data model — patients, enquiries, caregivers, assignments
 * (placements), visits, care plans, payments, payroll, hiring, referral partners
 * and documents. Shaped after the CarevaPlus_CRM sheet (Leads, Staff,
 * Assignments, Billing, Payments, FollowUps, payroll) so existing records map
 * one-to-one. Every record carries `orgId` for multi-company isolation.
 */

export type Gender = 'female' | 'male' | 'other';

// ── Patients ─────────────────────────────────────────────────────────────

export type PatientStatus = 'active' | 'on_hold' | 'discharged';
export type Mobility = 'independent' | 'assisted' | 'wheelchair' | 'bedridden';

export interface Patient {
  id: string;
  orgId: string;
  /** Human-readable id, e.g. PT-0001. */
  code: string;
  name: string;
  gender?: Gender;
  age?: number;
  dob?: string;
  phone?: string;
  address?: string;
  area?: string;
  city?: string;
  /** The family member who books and pays — the main point of contact. */
  familyName?: string;
  familyRelation?: string;
  familyPhone?: string;
  emergencyPhone?: string;
  bloodGroup?: string;
  conditions?: string;
  allergies?: string;
  mobility?: Mobility;
  services: string[];
  referringDoctor?: string;
  partnerId?: string;
  enquiryId?: string;
  status: PatientStatus;
  notes?: string;
  tags: string[];
  avatarHue: number;
  createdAt: string;
  updatedAt: string;
}

// ── Enquiries (the new-client pipeline) ─────────────────────────────────

export type EnquiryStatus = 'new' | 'contacted' | 'assessment' | 'quoted' | 'won' | 'not_started' | 'lost';

export interface Enquiry {
  id: string;
  orgId: string;
  /** Lead ID, e.g. L-1001 (matches the sheet). */
  code: string;
  enquiryDate: string;
  contactName: string;
  phone?: string;
  patientName?: string;
  relation?: string;
  service?: string;
  shiftType?: ShiftType;
  location?: string;
  source?: string;
  partnerId?: string;
  status: EnquiryStatus;
  followUpAt?: string;
  expectedStart?: string;
  quotedRate?: number;
  ownerId?: string;
  patientId?: string;
  lostReason?: string;
  notes?: string;
  createdAt: string;
  updatedAt: string;
}

// ── Caregivers (nurses, caretakers, therapists) ──────────────────────────

export type CaregiverAvailability = 'available' | 'on_case' | 'on_leave' | 'inactive';
export type ShiftPreference = 'any' | '24h' | 'day' | 'night';

export interface Caregiver {
  id: string;
  orgId: string;
  /** Staff ID, e.g. ST-0001. */
  code: string;
  name: string;
  phone?: string;
  gender?: Gender;
  role: string;
  qualification?: string;
  experienceYears?: number;
  languages: string[];
  area?: string;
  availability: CaregiverAvailability;
  shiftPreference: ShiftPreference;
  /** What the company pays the caregiver per day. */
  dailyPay?: number;
  joiningDate?: string;
  idVerified: boolean;
  policeVerified: boolean;
  certificateVerified: boolean;
  rating?: number;
  notes?: string;
  avatarHue: number;
  createdAt: string;
  updatedAt: string;
}

// ── Assignments (a caregiver placed with a patient) ──────────────────────

export type ShiftType = '24h' | '12h_day' | '12h_night' | '8h' | 'visit';
export type AssignmentStatus = 'active' | 'paused' | 'completed' | 'cancelled';

export interface Assignment {
  id: string;
  orgId: string;
  /** Assignment ID, e.g. AS-0001. */
  code: string;
  patientId: string;
  caregiverIds: string[];
  service?: string;
  shiftType: ShiftType;
  startDate: string;
  endDate?: string;
  /** What the family is charged per day. */
  dailyRate: number;
  status: AssignmentStatus;
  notes?: string;
  createdAt: string;
  updatedAt: string;
}

// ── Visits (scheduled home visits, with check-in/out and vitals) ─────────

export type VisitStatus = 'scheduled' | 'checked_in' | 'completed' | 'missed' | 'cancelled';

export interface Vitals {
  bp?: string;
  pulse?: number;
  temp?: number;
  spo2?: number;
  sugar?: number;
  weight?: number;
}

export interface Visit {
  id: string;
  orgId: string;
  patientId: string;
  caregiverId?: string;
  assignmentId?: string;
  service?: string;
  scheduledAt: string;
  durationMins: number;
  status: VisitStatus;
  checkInAt?: string;
  checkOutAt?: string;
  vitals?: Vitals;
  notes?: string;
  createdAt: string;
  updatedAt: string;
}

// ── Care plans ────────────────────────────────────────────────────────────

export interface Medication {
  id: string;
  name: string;
  dose?: string;
  timing?: string;
}

export interface CareActivity {
  id: string;
  label: string;
  frequency?: string;
}

export interface CarePlan {
  id: string;
  orgId: string;
  patientId: string;
  diagnosis?: string;
  goals?: string;
  medications: Medication[];
  activities: CareActivity[];
  diet?: string;
  precautions?: string;
  startDate: string;
  reviewDate?: string;
  status: 'active' | 'completed';
  createdAt: string;
  updatedAt: string;
}

// ── Money in and out ──────────────────────────────────────────────────────

export type PaymentMode = 'cash' | 'upi' | 'bank' | 'card' | 'cheque';

export interface Payment {
  id: string;
  orgId: string;
  invoiceId: string;
  patientId?: string;
  amount: number;
  mode: PaymentMode;
  date: string;
  reference?: string;
  notes?: string;
  createdAt: string;
  updatedAt: string;
}

export interface PayrollEntry {
  id: string;
  orgId: string;
  caregiverId: string;
  /** YYYY-MM */
  month: string;
  workingDays: number;
  dailyPay: number;
  advance: number;
  deductions: number;
  status: 'pending' | 'paid';
  paidAt?: string;
  notes?: string;
  createdAt: string;
  updatedAt: string;
}

// ── Hiring ────────────────────────────────────────────────────────────────

export type ApplicantStage = 'applied' | 'screening' | 'interview' | 'verification' | 'offer' | 'hired' | 'rejected';

export interface Applicant {
  id: string;
  orgId: string;
  name: string;
  phone?: string;
  gender?: Gender;
  role: string;
  qualification?: string;
  experienceYears?: number;
  area?: string;
  source?: string;
  stage: ApplicantStage;
  interviewAt?: string;
  expectedPay?: number;
  caregiverId?: string;
  notes?: string;
  createdAt: string;
  updatedAt: string;
}

// ── Referral partners & documents ─────────────────────────────────────────

export type PartnerType = 'doctor' | 'hospital' | 'clinic' | 'pharmacy' | 'network' | 'other';

export interface Partner {
  id: string;
  orgId: string;
  name: string;
  type: PartnerType;
  organization?: string;
  phone?: string;
  email?: string;
  city?: string;
  notes?: string;
  createdAt: string;
  updatedAt: string;
}

export interface CareDocument {
  id: string;
  orgId: string;
  ownerType: 'patient' | 'caregiver';
  ownerId: string;
  kind: string;
  number?: string;
  expiresOn?: string;
  verified: boolean;
  /** A link to where the file lives (e.g. Google Drive) — files themselves aren't stored on the phone. */
  link?: string;
  notes?: string;
  createdAt: string;
  updatedAt: string;
}

// ── Patient portal (the daily duty sheet) ─────────────────────────────────

/** How long one duty runs. */
export type DutyHours = '12h' | '24h';
/** Which shift the duty starts on. */
export type DutyShift = 'day' | 'night';

/**
 * One day of service for a patient: the date, who was on duty, the timing
 * (12 or 24 hours, with start and end time) and the shift. Each line also
 * carries what the patient is charged and what the staff member is paid for
 * it, so a month's sheet can compare the two.
 */
export interface PortalEntry {
  id: string;
  orgId: string;
  patientId: string;
  /** YYYY-MM-DD */
  date: string;
  caregiverId?: string;
  hours: DutyHours;
  shift: DutyShift;
  /** HH:mm, 24-hour clock. */
  startTime: string;
  endTime: string;
  /** What the patient is charged for this duty. */
  patientAmount: number;
  /** What the staff member is paid for this duty. */
  staffPay: number;
  notes?: string;
  createdAt: string;
  updatedAt: string;
}
