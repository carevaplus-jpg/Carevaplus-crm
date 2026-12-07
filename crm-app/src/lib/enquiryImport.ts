import type { Enquiry, EnquiryStatus, ShiftType } from '@/types';
import { ENQUIRY_STATUS, SHIFT_TYPE } from './status';
import { nextCode } from './workspace';

/** A list of enquiries saved outside the app, e.g. typed up from the enquiry notebook. */
export interface EnquiryFile {
  app: 'careva-crm-enquiries';
  version: 1;
  title?: string;
  exportedAt?: string;
  enquiries: Partial<Enquiry>[];
}

export interface EnquiryImportPlan {
  title?: string;
  toAdd: Enquiry[];
  /** Rows whose id is already in the app, so they are left as they are. */
  alreadyHere: number;
  /** Rows with no date or no name, which can't be added. */
  unusable: number;
  /** Added rows whose phone is not 10 digits, worth a second look. */
  checkPhone: number;
}

const DATE = /^\d{4}-\d{2}-\d{2}$/;
const str = (v: unknown): string | undefined => (typeof v === 'string' && v.trim() ? v.trim() : undefined);

export function parseEnquiryFile(text: string): EnquiryFile {
  let parsed: Partial<EnquiryFile>;
  try {
    parsed = JSON.parse(text) as Partial<EnquiryFile>;
  } catch {
    throw new Error('This file is not an enquiry list.');
  }
  if (parsed.app !== 'careva-crm-enquiries' || !Array.isArray(parsed.enquiries)) {
    throw new Error('This file is not an enquiry list.');
  }
  if (parsed.version !== 1) throw new Error(`This enquiry list is version ${String(parsed.version)}, which this app can't read yet.`);
  return parsed as EnquiryFile;
}

/** Works out what an import would add. Nothing already in the app is changed or removed. */
export function planEnquiryImport(file: EnquiryFile, existing: Record<string, Enquiry>, orgId: string, now: string): EnquiryImportPlan {
  const codes = Object.values(existing).map((e) => e.code);
  const seen = new Set(Object.keys(existing));
  const toAdd: Enquiry[] = [];
  let alreadyHere = 0;
  let unusable = 0;
  let checkPhone = 0;

  for (const raw of file.enquiries) {
    const id = str(raw?.id);
    const enquiryDate = str(raw?.enquiryDate);
    const contactName = str(raw?.contactName) ?? str(raw?.patientName);
    if (!id || !enquiryDate || !DATE.test(enquiryDate) || !contactName) { unusable++; continue; }
    if (seen.has(id)) { alreadyHere++; continue; }
    seen.add(id);

    const status = str(raw.status) as EnquiryStatus | undefined;
    const shiftType = str(raw.shiftType) as ShiftType | undefined;
    const rate = typeof raw.quotedRate === 'number' && Number.isFinite(raw.quotedRate) && raw.quotedRate > 0 ? raw.quotedRate : undefined;
    const phone = str(raw.phone)?.replace(/[^\d+]/g, '') || undefined;
    if (phone && phone.replace(/^\+?91/, '').length !== 10) checkPhone++;

    const code = str(raw.code) ?? nextCode(codes, 'L', 1001, 4);
    codes.push(code);
    toAdd.push({
      id,
      orgId,
      code,
      enquiryDate,
      contactName,
      phone,
      patientName: str(raw.patientName),
      relation: str(raw.relation),
      service: str(raw.service),
      shiftType: shiftType && shiftType in SHIFT_TYPE ? shiftType : undefined,
      location: str(raw.location),
      source: str(raw.source),
      status: status && status in ENQUIRY_STATUS ? status : 'new',
      followUpAt: str(raw.followUpAt),
      expectedStart: str(raw.expectedStart),
      quotedRate: rate,
      lostReason: str(raw.lostReason),
      notes: str(raw.notes),
      createdAt: now,
      updatedAt: now,
    });
  }
  return { title: file.title, toAdd, alreadyHere, unusable, checkPhone };
}
