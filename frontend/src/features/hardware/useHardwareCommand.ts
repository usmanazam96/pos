import { useEffect, useRef, useState } from 'react'
import { z } from 'zod'
import { BrowserContext } from '../../api/browserSession'
import { HardwareApiError, HardwareIntent, hardwareApi, hardwareIntentSchema, hardwareResultSchema } from '../../api/hardware'

export const hardwareJournalKey = 'pos.hardware.command.v1'
export const hardwareScope = (context: BrowserContext) => JSON.stringify([context.userId, context.businessId, context.activeBranchId])
const journalSchema = z.object({ scope: z.string(), key: z.uuid(), intent: hardwareIntentSchema, result: hardwareResultSchema.nullable() }).strict().refine(value => {
  if (!value.result) return true
  const { intent, result } = value
  return result.status === ({ register: 'REGISTERED', withdraw: 'WITHDRAWN', request: 'QUEUED', copy: 'QUEUED', handoff: 'DELIVERY_UNCERTAIN' } as const)[intent.operation]
    && result.version === (intent.operation === 'withdraw' || intent.operation === 'handoff' ? 1 : 0)
    && ((intent.operation === 'register' || intent.operation === 'withdraw') ? result.copyNumber === null : result.copyNumber !== null)
    && (!(intent.operation === 'withdraw' || intent.operation === 'handoff') || result.id === intent.source)
    && (intent.operation !== 'request' || result.copyNumber === 0) && (intent.operation !== 'copy' || !!result.copyNumber)
})
export type HardwareJournal = z.infer<typeof journalSchema>
function load(): { journal: HardwareJournal | null; blocked: boolean } {
  try { const raw = sessionStorage.getItem(hardwareJournalKey); return { journal: raw ? journalSchema.parse(JSON.parse(raw)) : null, blocked: false } }
  catch { return { journal: null, blocked: true } }
}
/** Persist before sending; a reload or changed access cannot manufacture a replacement command. */
export function useHardwareCommand(context: BrowserContext | null | undefined) {
  const [initial] = useState(load)
  const [journal, setJournal] = useState(initial.journal)
  const held = useRef(initial.journal)
  const [blocked, setBlocked] = useState(initial.blocked)
  const [busy, setBusy] = useState(false)
  const running = useRef(false)
  const [error, setError] = useState('')
  const [errorStatus, setErrorStatus] = useState<number>()
  useEffect(() => {
    const warn = (event: BeforeUnloadEvent) => { if (held.current) { event.preventDefault(); event.returnValue = 'Recover the saved hardware command before closing this tab.' } }
    window.addEventListener('beforeunload', warn)
    return () => window.removeEventListener('beforeunload', warn)
  }, [])
  const current = useRef(context); current.current = context
  const scope = context ? hardwareScope(context) : ''
  function save(value: HardwareJournal | null) {
    try {
      if (value) sessionStorage.setItem(hardwareJournalKey, JSON.stringify(value)); else sessionStorage.removeItem(hardwareJournalKey)
      held.current = value; setJournal(value); return true
    } catch { setBlocked(true); setError('COMMAND_STORAGE_UNAVAILABLE'); return false }
  }
  async function run(value: HardwareJournal, recovery: boolean) {
    const active = current.current
    if (!active || value.scope !== hardwareScope(active) || running.current || blocked || !navigator.onLine) return
    running.current = true; setBusy(true); setError(''); setErrorStatus(undefined)
    try {
      const result = await hardwareApi.execute(active, value.intent, value.key)
      // Save even if access changed during the request; only the matching owner can display it.
      save({ ...value, result })
    } catch (failure) {
      if (!recovery && failure instanceof HardwareApiError && !failure.uncertain) save(null)
      setError(failure instanceof HardwareApiError ? failure.code : 'HARDWARE_OUTCOME_UNKNOWN')
      setErrorStatus(failure instanceof HardwareApiError ? failure.status : undefined)
    } finally { running.current = false; setBusy(false) }
  }
  return { journal, busy, blocked, error, errorStatus, matches: journal?.scope === scope,
    submit(intent: HardwareIntent) {
      const previous = held.current
      if (!context?.activeBranchId || previous || blocked || running.current || !navigator.onLine) return
      const parsed = hardwareIntentSchema.safeParse(intent)
      if (!parsed.success) { setError('CHECK_EXACT_INPUTS_AND_REASON'); return }
      if (!globalThis.crypto?.randomUUID) { setError('SECURE_COMMAND_ID_REQUIRED'); return }
      const next: HardwareJournal = { scope, key: crypto.randomUUID(), intent: parsed.data, result: null }
      if (save(next)) void run(next, false)
    },
    replay() { if (held.current && !held.current.result) void run(held.current, true) },
    acknowledge() { if (held.current?.result && held.current.scope === scope && !running.current) save(null) },
  }
}
export type HardwareCommand = ReturnType<typeof useHardwareCommand>
