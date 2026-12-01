import type { Collections, IndustryId, Profile, WorkspaceSettings } from '@/types';
import { COLLECTIONS } from '@/types';
import { PACKS, settingsFromPack } from '@/industry/packs';
import { nowIso, uid } from './id';

export const emptyCollections = (): Collections =>
  Object.fromEntries(COLLECTIONS.map((c) => [c, {}])) as unknown as Collections;

export interface WorkspaceInput {
  ownerName: string;
  ownerEmail: string;
  ownerTitle: string;
  companyName: string;
  industry?: IndustryId;
  accent?: string;
}

/** One company's complete, self-contained workspace. */
export interface WorkspaceSnapshot {
  orgId: string;
  orgName: string;
  currentProfileId: string | null;
  settings: WorkspaceSettings;
  data: Collections;
}

/**
 * A brand-new, empty workspace shaped by its industry pack: the owner (admin),
 * the pack's pipeline stages and its service catalogue (rates left at ₹0 for
 * the owner to set) — no sample people or records.
 */
export function createWorkspace(input: WorkspaceInput): WorkspaceSnapshot {
  const industry = input.industry ?? 'home_health';
  const pack = PACKS[industry];
  const orgId = uid('org_');
  const createdAt = nowIso();
  const owner: Profile = {
    id: uid('profile_'),
    orgId,
    email: input.ownerEmail.trim(),
    name: input.ownerName.trim(),
    role: 'admin',
    title: input.ownerTitle.trim() || undefined,
    avatarHue: Math.floor(Math.random() * 360),
    createdAt,
  };

  const data = emptyCollections();
  data.profiles[owner.id] = owner;

  const pipelineId = uid('pipe_');
  data.pipelines[pipelineId] = { id: pipelineId, orgId, name: pack.pipelineName, isDefault: true };
  pack.stages.forEach((s, order) => {
    const id = uid('stg_');
    data.stages[id] = { id, orgId, pipelineId, order, ...s };
  });

  for (const item of pack.catalog) {
    const id = uid('prod_');
    data.products[id] = { id, orgId, name: item.name, unit: item.unit, description: item.description, price: 0, active: true, createdAt };
  }

  return {
    orgId,
    orgName: input.companyName.trim(),
    currentProfileId: owner.id,
    settings: settingsFromPack(industry, { accent: input.accent }),
    data,
  };
}

/**
 * Next human-readable id in a series: L-1001, ST-0001, AS-0001, PT-0001, INV-0001…
 * Picks one past the highest number already used, so deleted records never cause a clash.
 */
export function nextCode(existing: Iterable<string | undefined>, prefix: string, start = 1, pad = 4): string {
  let max = start - 1;
  const re = new RegExp(`^${prefix}-(\\d+)$`);
  for (const code of existing) {
    const m = code ? re.exec(code) : null;
    if (m) max = Math.max(max, Number(m[1]));
  }
  return `${prefix}-${String(max + 1).padStart(pad, '0')}`;
}
