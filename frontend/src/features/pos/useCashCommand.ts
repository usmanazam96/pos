import { useEffect, useRef, useState } from 'react'
import { z } from 'zod'
import { BrowserContext } from '../../api/browserSession'
import { CashApiError, CashIntent, cashApi, intentSchema, resultSchema } from '../../api/cash'

export const cashJournalKey = 'pos.cash.command.v1'
export const cashScope = (context: BrowserContext) => JSON.stringify([context.userId, context.businessId, context.activeBranchId])
const journalSchema = z.object({ scope: z.string(), key: z.uuid(), intent: intentSchema, result: resultSchema.nullable() }).strict().refine(value => !value.result || value.result.status === ({ open: 'OPEN', prepare: 'PREPARED', post: 'POSTED' } as const)[value.intent.operation])
export type CashJournal = z.infer<typeof journalSchema>
function load(): { journal: CashJournal | null; blocked: boolean } {
  try { const raw = sessionStorage.getItem(cashJournalKey); return { journal: raw ? journalSchema.parse(JSON.parse(raw)) : null, blocked: false } }
  catch { return { journal: null, blocked: true } }
}
/** Persist before sending; a reload or changed access cannot manufacture a replacement command. */
export function useCashCommand(context: BrowserContext | null | undefined) {
  const [initial] = useState(load)
  const [journal, setJournal] = useState(initial.journal)
  const held = useRef(initial.journal)
  const [blocked, setBlocked] = useState(initial.blocked)
  const [busy, setBusy] = useState(false)
  const running = useRef(false)
  const [error, setError] = useState('')
  const [errorStatus, setErrorStatus] = useState<number>()
  useEffect(() => {
    const warn = (event: BeforeUnloadEvent) => { if (held.current) { event.preventDefault(); event.returnValue = 'Recover the saved cash command before closing this tab.' } }
    window.addEventListener('beforeunload', warn)
    return () => window.removeEventListener('beforeunload', warn)
  }, [])
  const current = useRef(context); current.current = context
  const scope = context ? cashScope(context) : ''
  function save(value: CashJournal | null) {
    try {
      if (value) sessionStorage.setItem(cashJournalKey, JSON.stringify(value)); else sessionStorage.removeItem(cashJournalKey)
      held.current = value; setJournal(value); return true
    } catch { setBlocked(true); setError('COMMAND_STORAGE_UNAVAILABLE'); return false }
  }
  async function run(value: CashJournal, recovery: boolean) {
    const active = current.current
    if (!active || value.scope !== cashScope(active) || running.current || blocked || !navigator.onLine) return
    running.current = true; setBusy(true); setError(''); setErrorStatus(undefined)
    try {
      const result = await cashApi.execute(active, value.intent, value.key)
      // Save even if access changed during the request; only the matching owner can display it.
      save({ ...value, result })
    } catch (failure) {
      if (!recovery && failure instanceof CashApiError && !failure.uncertain) save(null)
      setError(failure instanceof CashApiError ? failure.code : 'CASH_OUTCOME_UNKNOWN')
      setErrorStatus(failure instanceof CashApiError ? failure.status : undefined)
    } finally { running.current = false; setBusy(false) }
  }
  return { journal, busy, blocked, error, errorStatus, matches: journal?.scope === scope,
    submit(intent: CashIntent) {
      const previous = held.current
      const advancing = previous?.scope === scope && previous.result?.status === 'PREPARED' && intent.operation === 'post' && intent.source === previous.result.id
      if (!context?.activeBranchId || (previous && !advancing) || blocked || running.current || !navigator.onLine) return
      const parsed = intentSchema.safeParse(intent)
      if (!parsed.success) { setError('CHECK_EXACT_INPUTS_AND_REASON'); return }
      if (!globalThis.crypto?.randomUUID) { setError('SECURE_COMMAND_ID_REQUIRED'); return }
      const next: CashJournal = { scope, key: crypto.randomUUID(), intent: parsed.data, result: null }
      if (save(next)) void run(next, false)
    },
    replay() { if (held.current && !held.current.result) void run(held.current, true) },
    acknowledge() { if (held.current?.result && held.current.scope === scope && !running.current) save(null) },
  }
}
export type CashCommand = ReturnType<typeof useCashCommand>
