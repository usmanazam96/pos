import { z } from 'zod'

const reason = z.string().max(500).refine(value => !/[\u0000-\u001f\u007f-\u009f]/.test(value)).trim().min(1)
const exact = (integers: number, scale: number) => z.string().regex(new RegExp(`^(?:0|[1-9][0-9]{0,${integers - 1}})(?:\\.[0-9]{1,${scale}})?$`))
export const openingSchemas = {
  region: z.object({ timezone: z.string().min(1).max(80).refine(value => value === value.trim()), reason }).strict(),
  location: z.object({ code: z.string().regex(/^[A-Z0-9][A-Z0-9_-]{0,39}$/), name: z.string().max(200)
    .refine(value => !/[\u0000-\u001f\u007f-\u009f]/.test(value)).trim().min(1),
    type: z.enum(['SELLABLE', 'QUARANTINE', 'TRANSIT']), reason }).strict(),
  policy: z.object({ maximumBranchValuePkr: exact(16, 8), reason }).strict(),
  propose: z.object({ locationId: z.uuid(), variantId: z.uuid(),
    baseQuantity: exact(14, 6).refine(value => /[1-9]/.test(value)), totalCostPkr: exact(14, 8),
    evidenceReference: z.string().max(200).refine(value => !/[\u0000-\u001f\u007f-\u009f]/.test(value)).trim().min(1), reason }).strict(),
  approve: z.object({ reason }).strict(), post: z.object({ reason }).strict(),
}
