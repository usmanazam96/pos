import { QueryClient } from '@tanstack/react-query'
import { useCallback, useEffect, useRef, useState } from 'react'

const channelName = 'pos-catalog-invalidation-v1'
const invalidationMessage = Object.freeze({ type: 'catalog-invalidated', version: 1 })

function isInvalidationMessage(value: unknown): boolean {
  if (typeof value !== 'object' || value === null || Array.isArray(value)) return false
  const message = value as Record<string, unknown>
  return Object.keys(message).length === 2 && message.type === invalidationMessage.type && message.version === invalidationMessage.version
}

export function useCatalogInvalidation(queryClient: QueryClient, scope: readonly (string | number | null)[]) {
  const channel = useRef<BroadcastChannel | null>(null)
  const revision = useRef(0)
  const [generation, setGeneration] = useState(0)
  const [hasRemoteChanges, setHasRemoteChanges] = useState(false)

  useEffect(() => {
    revision.current = 0
    setGeneration(0)
    setHasRemoteChanges(false)
    if (typeof BroadcastChannel === 'undefined') return
    let current: BroadcastChannel
    try {
      current = new BroadcastChannel(channelName)
    } catch {
      return
    }
    channel.current = current
    const onMessage = (event: MessageEvent<unknown>) => {
      if (!isInvalidationMessage(event.data)) return
      revision.current += 1
      setGeneration(revision.current)
      setHasRemoteChanges(true)
      void queryClient.invalidateQueries({ queryKey: ['catalog', ...scope], refetchType: 'none' })
    }
    current.addEventListener('message', onMessage)
    return () => {
      current.removeEventListener('message', onMessage)
      if (channel.current === current) channel.current = null
      current.close()
    }
  }, [queryClient, scope])

  const publish = useCallback(() => {
    try {
      channel.current?.postMessage(invalidationMessage)
    } catch {
      // Local refresh and command handling remain available when channel delivery fails.
    }
  }, [])

  const acknowledge = useCallback((observedGeneration: number) => {
    if (revision.current === observedGeneration) setHasRemoteChanges(false)
  }, [])

  return { generation, hasRemoteChanges, publish, acknowledge }
}
