import { useEffect, useRef, useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { BrowserContext } from '../../api/browserSession'
import { InventoryApiError, InventoryIntent, InventoryReceipt, inventoryApi } from '../../api/inventory'
import { inventoryText as text } from '../../locales/en/inventory'

export const inventoryScope = (context: BrowserContext | null | undefined) => JSON.stringify(
  [context?.userId, context?.businessId, context?.activeBranchId, context?.authorizationEpoch])
type Pending = { scope: string; key: string; intent: InventoryIntent; uncertain: boolean }

/** Mounted above access refreshes: an uncertain write never becomes a fresh-key replacement. */
export function useInventoryCommands(context: BrowserContext | null | undefined) {
  const client = useQueryClient()
  const scope = inventoryScope(context)
  const current = useRef({ context, scope }); current.current = { context, scope }
  const pendingRef = useRef<Pending | null>(null)
  const busyRef = useRef(false)
  const [state, setState] = useState<{ scope: string; pending: Pending | null; busy: boolean;
    receipt: InventoryReceipt | null; error: string }>({ scope, pending: null, busy: false, receipt: null, error: '' })
  useEffect(() => {
    pendingRef.current = null; busyRef.current = false
    setState({ scope, pending: null, busy: false, receipt: null, error: '' })
  }, [scope])
  useEffect(() => {
    const warn = (event: BeforeUnloadEvent) => {
      if (!pendingRef.current) return
      event.preventDefault(); event.returnValue = text.leave
    }
    window.addEventListener('beforeunload', warn)
    return () => window.removeEventListener('beforeunload', warn)
  }, [])
  const run = async (item: Pending) => {
    if (busyRef.current || current.current.scope !== item.scope || !current.current.context || !navigator.onLine) return
    busyRef.current = true; pendingRef.current = item
    setState({ scope: item.scope, pending: item, busy: true, receipt: null, error: '' })
    try {
      const receipt = await inventoryApi.execute(current.current.context, item.intent, item.key)
      if (current.current.scope !== item.scope) return
      pendingRef.current = null
      setState({ scope: item.scope, pending: null, busy: false, receipt, error: '' })
      // A follow-up read failure cannot undo or turn an acknowledged command into an unknown outcome.
      void client.invalidateQueries({ queryKey: ['inventory'] }).catch(() => undefined)
    } catch (error) {
      if (current.current.scope !== item.scope) return
      const uncertain = item.uncertain || !(error instanceof InventoryApiError) || error.uncertain
      const retained = uncertain ? { ...item, uncertain: true } : null
      pendingRef.current = retained
      setState({ scope: item.scope, pending: retained, busy: false, receipt: null,
        error: error instanceof InventoryApiError ? error.code : 'INVENTORY_NETWORK_ERROR' })
      if (error instanceof InventoryApiError && (error.status === 401 || error.status === 403))
        void client.invalidateQueries({ queryKey: ['current-access'] }).catch(() => undefined)
    } finally { if (current.current.scope === item.scope) busyRef.current = false }
  }
  return {
    ...(state.scope === scope ? state : { scope, pending: null, busy: false, receipt: null, error: '' }),
    submit(intent: InventoryIntent) {
      if (pendingRef.current || busyRef.current || !navigator.onLine || !context?.activeBranchId) return
      if (!globalThis.crypto?.randomUUID) { setState({ scope, pending: null, busy: false, receipt: null, error: 'SECURE_COMMAND_ID_REQUIRED' }); return }
      const item: Pending = { scope, key: crypto.randomUUID(), intent: { ...intent, body: { ...intent.body } }, uncertain: false }
      pendingRef.current = item
      void run(item)
    },
    replay() { if (pendingRef.current) void run(pendingRef.current) },
    clearError() { if (!pendingRef.current && !busyRef.current) setState(value => ({ ...value, error: '' })) },
  }
}
export type InventoryCommands = ReturnType<typeof useInventoryCommands>
