import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useCallback, useEffect } from 'react'
import { Navigate, useNavigate } from 'react-router-dom'
import { BrowserContext, getBrowserContext, logoutBrowser } from '../../api/browserSession'
import { CurrentAccessPanel } from '../access/CurrentAccessPanel'
import { InventoryWorkspace } from './InventoryWorkspace'
import { useInventoryCommands, inventoryScope } from './useInventoryCommands'
import { inventoryText as text } from '../../locales/en/inventory'

export function InventoryRoute() {
  const queryClient = useQueryClient()
  const navigate = useNavigate()
  const context = useQuery({ queryKey: ['browser-session', 'context'], queryFn: ({ signal }) => getBrowserContext(signal), retry: false })
  const commands = useInventoryCommands(context.data)
  const clearPrivateQueries = useCallback(async () => {
    const privateQueries = { predicate: (query: { queryKey: readonly unknown[] }) => query.queryKey[0] !== 'browser-session' }
    await queryClient.cancelQueries(privateQueries)
    queryClient.removeQueries(privateQueries)
  }, [queryClient])
  const expireSession = useCallback(() => {
    void clearPrivateQueries()
    queryClient.removeQueries({ queryKey: ['browser-session', 'csrf'] })
    queryClient.setQueryData(['browser-session', 'context'], null)
    navigate('/app/sign-in', { replace: true })
  }, [clearPrivateQueries, navigate, queryClient])
  const requireContext = useCallback(() => {
    const current = queryClient.getQueryData<BrowserContext | null>(['browser-session', 'context'])
    if (current) queryClient.setQueryData(['browser-session', 'context'], {
      ...current, businessId: undefined, activeBranchId: undefined, capabilities: [],
    })
    void clearPrivateQueries()
    navigate('/app/sign-in', { replace: true })
  }, [clearPrivateQueries, navigate, queryClient])
  const signOut = useMutation({
    mutationFn: () => logoutBrowser(context.data!.csrfToken),
    retry: false,
    onSuccess: async () => {
      await clearPrivateQueries()
      queryClient.removeQueries({ queryKey: ['browser-session', 'csrf'] })
      queryClient.setQueryData(['browser-session', 'context'], null)
      navigate('/app/sign-in', { replace: true })
    },
  })

  useEffect(() => {
    if (context.isSuccess && context.data?.businessId == null) navigate('/app/sign-in', { replace: true })
  }, [context.data, context.isSuccess, navigate])

  if (context.isPending) return <main className="catalog-shell"><p role="status">{text.session}</p></main>
  if (context.isError) return <main className="catalog-shell" role="alert">
    <p>{text.sessionFailed}</p>
    <button type="button" onClick={() => void context.refetch()}>{text.retry}</button>
    <a href="/app/sign-in">{text.signIn}</a>
  </main>
  if (!context.data?.businessId) return <Navigate to="/app/sign-in" replace />

  return <main className="catalog-shell">
    <CurrentAccessPanel context={context.data} onSessionExpired={expireSession} onContextRequired={requireContext}>
      {access => !context.data?.activeBranchId ? <p role="alert">{text.branchRequired} <a href="/app/sign-in">{text.signIn}</a></p> : <InventoryWorkspace key={`${inventoryScope(context.data)}:${JSON.stringify(access.permissions)}`} context={context.data!} access={access} commands={commands}
        onSignOut={() => signOut.mutate()} signOutPending={signOut.isPending} signOutFailed={signOut.isError} />}
    </CurrentAccessPanel>
  </main>
}