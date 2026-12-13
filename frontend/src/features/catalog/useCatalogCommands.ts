import { useCallback, useRef, useState } from 'react'
import { BrowserContext } from '../../api/browserSession'
import { CatalogApiError, CatalogMutation, Command, catalogApi } from '../../api/catalog'
import { z } from 'zod'

type PendingCommand = {
  command: Command
  schema: z.ZodType
  description: string
  onSuccess?: (result: unknown) => void | Promise<void>
}

export function useCatalogCommands(context: BrowserContext, onCommitted?: () => void) {
  const [pending, setPending] = useState<PendingCommand | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<CatalogApiError | null>(null)
  const [followUpFailed, setFollowUpFailed] = useState(false)
  const [stale, setStale] = useState(false)
  const busyRef = useRef(false)

  const execute = useCallback(async (item: PendingCommand) => {
    if (busyRef.current) return
    busyRef.current = true
    setBusy(true)
    setError(null)
    let result
    try {
      result = await catalogApi.runCommand(item.command, item.schema, context)
    } catch (failure) {
      const safeError = failure instanceof CatalogApiError
        ? failure
        : new CatalogApiError(0, 'CATALOG_NETWORK_ERROR', true)
      setError(safeError)
      if (safeError.outcomeUnknown) setPending(item)
      else {
        setPending(null)
        setStale(safeError.status === 412 || safeError.code === 'VERSION_CONFLICT')
      }
      busyRef.current = false
      setBusy(false)
      return
    }
    setPending(null)
    setStale(false)
    setError(null)
    setFollowUpFailed(false)
    try {
      onCommitted?.()
    } catch {
      // A notification failure cannot change the confirmed server outcome.
    }
    try {
      await item.onSuccess?.(result.data)
    } catch {
      setFollowUpFailed(true)
    } finally {
      busyRef.current = false
      setBusy(false)
    }
  }, [context, onCommitted])

  const submit = useCallback((command: Command, schema: z.ZodType, description: string,
    onSuccess?: (result: CatalogMutation) => void | Promise<void>) => {
    if (busyRef.current || pending) return
    setError(null)
    setStale(false)
    setFollowUpFailed(false)
    const item: PendingCommand = { command, schema, description, onSuccess: onSuccess as PendingCommand['onSuccess'] }
    void execute(item)
  }, [execute, pending])

  const replay = useCallback(() => {
    if (pending) void execute(pending)
  }, [execute, pending])

  return {
    submit,
    replay,
    pending,
    busy,
    error,
    stale,
    followUpFailed,
    clearStale: () => setStale(false),
    clearFollowUpFailed: () => setFollowUpFailed(false),
  }
}
