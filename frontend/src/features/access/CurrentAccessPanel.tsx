import { inventoryText } from '../../locales/en/inventory'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { ReactNode, useEffect, useState } from 'react'
import { BrowserContext } from '../../api/browserSession'
import { CurrentAccessError, getCurrentAccess } from '../../api/currentAccess'
import { accessMessages as messages } from '../../locales/en/access'

interface CurrentAccessPanelProps {
  context: BrowserContext
  onSessionExpired: () => void
  onContextRequired: () => void
  children?: (access: import('../../api/currentAccess').CurrentAccess) => ReactNode
}

export function CurrentAccessPanel({ context, onSessionExpired, onContextRequired, children }: CurrentAccessPanelProps) {
  const queryClient = useQueryClient()
  const [online, setOnline] = useState(navigator.onLine)
  useEffect(() => {
    const connected = () => setOnline(true)
    const disconnected = () => setOnline(false)
    window.addEventListener('online', connected)
    window.addEventListener('offline', disconnected)
    return () => {
      window.removeEventListener('online', connected)
      window.removeEventListener('offline', disconnected)
    }
  }, [])
  const access = useQuery({
    queryKey: ['current-access', context.userId, context.businessId, context.activeBranchId ?? null,
      context.authorizationEpoch],
    queryFn: async ({ signal }) => {
      const current = await getCurrentAccess(signal)
      if (current.userId !== context.userId || current.authorizationEpoch !== context.authorizationEpoch) {
        throw new CurrentAccessError(401)
      }
      return current
    },
    enabled: online,
    retry: false,
    staleTime: 0,
    gcTime: 0,
  })
  const errorStatus = access.error instanceof CurrentAccessError ? access.error.status : undefined
  useEffect(() => {
    if (!access.isError && online) return
    const privateQueries = { predicate: (query: { queryKey: readonly unknown[] }) =>
      query.queryKey[0] !== 'browser-session' && query.queryKey[0] !== 'current-access' }
    void queryClient.cancelQueries(privateQueries)
    queryClient.removeQueries(privateQueries)
    if (errorStatus === 401) onSessionExpired()
    if (errorStatus === 409) onContextRequired()
  }, [access.isError, errorStatus, online, queryClient, onSessionExpired, onContextRequired])

  return (
    <section aria-labelledby="current-access-title">
      <h2 id="current-access-title">{messages.title}</h2>
      {!online ? <p role="alert">{messages.offline}</p>
        : access.isFetching || access.isPending ? <p role="status">{messages.loading}</p>
          : access.isError ? <p role="alert">{errorStatus === 403 ? messages.forbidden : messages.unavailable}</p>
            : access.data && (
              <>
                <h3>{messages.permissions}</h3>
                {access.data.permissions.length === 0 ? <p>{messages.empty}</p> : (
                  <ul>{access.data.permissions.map(permission => <li key={permission}><code>{permission}</code></li>)}</ul>
                )}
                <p>{messages.advisory}</p>
                {access.data.permissions.some(permission => permission.startsWith('catalog.')) && (
                  <p><a href="/app/catalog">Open catalog workspace</a></p>
                )}
                {access.data.permissions.some(permission => permission.startsWith('inventory.') || permission === 'settings.regional.manage') && (
                  <p><a href="/app/inventory">{inventoryText.navigation}</a></p>
                )}
                {access.data.permissions.some(permission => permission.startsWith('pos.cash.')) && <p><a href="/app/pos">Open cash-sale workspace</a></p>}
                {access.data.permissions.some(permission => permission.startsWith('hardware.')) && <p><a href="/app/hardware">Open receipt-device workspace</a></p>}
                {children?.(access.data)}
              </>
            )}
      <button type="button" disabled={!online || access.isFetching} onClick={() => void access.refetch()}>
        {messages.refresh}
      </button>
    </section>
  )
}