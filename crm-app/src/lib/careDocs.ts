/** Suggested document types for each kind of record. */
export const DOC_KINDS = {
  patient: ['Doctor prescription', 'Discharge summary', 'Lab report', 'ID proof', 'Consent form', 'Service agreement', 'Insurance card'],
  caregiver: ['Aadhaar', 'Police verification', 'Nursing certificate', 'Nursing council registration', 'Experience letter', 'Bank details form', 'Medical fitness'],
};

/** Days until a document expires; negative once it has. */
export function daysToExpiry(expiresOn: string, today: string): number {
  return Math.round((new Date(expiresOn + 'T00:00:00').getTime() - new Date(today + 'T00:00:00').getTime()) / 86_400_000);
}
