import { useCallback, useEffect } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Navigate, useNavigate } from 'react-router-dom'
import { BrowserContext, getBrowserContext } from '../../api/browserSession'
import { CurrentAccessPanel } from '../access/CurrentAccessPanel'
import { HardwareWorkspace } from './HardwareWorkspace'
import { hardwareScope, useHardwareCommand } from './useHardwareCommand'

export function HardwareRoute() {
  const client = useQueryClient()
  const navigate = useNavigate()
  const context = useQuery({ queryKey: ['browser-session', 'context'], queryFn: ({ signal }) => getBrowserContext(signal), retry: false })
  // Above the access panel: permission refresh must not erase an in-flight command.
  const commands = useHardwareCommand(context.data)
  const expire = useCallback(() => {
    void client.cancelQueries({ queryKey: ['hardware'] })
    client.removeQueries({ queryKey: ['hardware'] })
    client.setQueryData(['browser-session', 'context'], null)
    navigate('/app/sign-in', { replace: true })
  }, [client, navigate])
  const requireContext = useCallback(() => {
    const active = client.getQueryData<BrowserContext>(['browser-session', 'context'])
    if (active) client.setQueryData(['browser-session', 'context'], { ...active, businessId: undefined, activeBranchId: undefined, capabilities: [] })
    void client.cancelQueries({ queryKey: ['hardware'] })
    client.removeQueries({ queryKey: ['hardware'] })
    navigate('/app/sign-in', { replace: true })
  }, [client, navigate])
  useEffect(() => {
    if (commands.errorStatus === 401) expire()
    if (commands.errorStatus === 403) void client.invalidateQueries({ queryKey: ['current-access'] })
  }, [commands.errorStatus, expire, client])
  if (context.isPending) return <main><p role="status">Loading receipt workspace…</p></main>
  if (context.isError) return <main><p role="alert">Session unavailable.</p><button onClick={() => void context.refetch()}>Retry session</button></main>
  if (!context.data?.businessId || !context.data.activeBranchId) return <Navigate to="/app/sign-in" replace />
  return <main className="catalog-shell"><CurrentAccessPanel context={context.data} onSessionExpired={expire} onContextRequired={requireContext}>
    {access => <HardwareWorkspace key={`${hardwareScope(context.data!)}:${context.data!.authorizationEpoch}`} context={context.data!} access={access} commands={commands} />}
  </CurrentAccessPanel></main>
}
