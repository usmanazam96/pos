import { useCallback, useEffect } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Navigate, useNavigate } from 'react-router-dom'
import { BrowserContext, getBrowserContext } from '../../api/browserSession'
import { CurrentAccessPanel } from '../access/CurrentAccessPanel'
import { CashWorkspace } from './CashWorkspace'
import { cashScope, useCashCommand } from './useCashCommand'

export function CashRoute() {
  const client = useQueryClient()
  const navigate = useNavigate()
  const context = useQuery({ queryKey: ['browser-session', 'context'], queryFn: ({ signal }) => getBrowserContext(signal), retry: false })
  // Above the access panel: permission refresh must not erase an in-flight command.
  const commands = useCashCommand(context.data)
  const expire = useCallback(() => {
    void client.cancelQueries({ queryKey: ['cash'] })
    client.removeQueries({ queryKey: ['cash'] })
    client.setQueryData(['browser-session', 'context'], null)
    navigate('/app/sign-in', { replace: true })
  }, [client, navigate])
  const requireContext = useCallback(() => {
    const active = client.getQueryData<BrowserContext>(['browser-session', 'context'])
    if (active) client.setQueryData(['browser-session', 'context'], { ...active, businessId: undefined, activeBranchId: undefined, capabilities: [] })
    void client.cancelQueries({ queryKey: ['cash'] })
    client.removeQueries({ queryKey: ['cash'] })
    navigate('/app/sign-in', { replace: true })
  }, [client, navigate])
  useEffect(() => {
    if (commands.errorStatus === 401) expire()
    if (commands.errorStatus === 403) void client.invalidateQueries({ queryKey: ['current-access'] })
  }, [commands.errorStatus, expire, client])
  if (context.isPending) return <main><p role="status">Loading cash workspace…</p></main>
  if (context.isError) return <main><p role="alert">Session unavailable.</p><button onClick={() => void context.refetch()}>Retry session</button></main>
  if (!context.data?.businessId || !context.data.activeBranchId) return <Navigate to="/app/sign-in" replace />
  return <main className="catalog-shell"><CurrentAccessPanel context={context.data} onSessionExpired={expire} onContextRequired={requireContext}>
    {access => <CashWorkspace key={`${cashScope(context.data!)}:${context.data!.authorizationEpoch}`} context={context.data!} access={access} commands={commands} />}
  </CurrentAccessPanel></main>
}
