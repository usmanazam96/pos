import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useCallback, useEffect } from 'react'
import { Navigate, useNavigate } from 'react-router-dom'
import { BrowserContext, getBrowserContext, logoutBrowser } from '../../api/browserSession'
import { CurrentAccessPanel } from '../access/CurrentAccessPanel'
import { CatalogWorkspace } from './CatalogWorkspace'

export function CatalogRoute() {
  const queryClient = useQueryClient()
  const navigate = useNavigate()
  const context = useQuery({
    queryKey: ['browser-session', 'context'],
    queryFn: ({ signal }) => getBrowserContext(signal),
    retry: false,
  })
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
    if (current) {
      queryClient.setQueryData(['browser-session', 'context'], {
        ...current, businessId: undefined, activeBranchId: undefined, capabilities: [],
      })
    }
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

  if (context.isPending) return <main className="catalog-shell"><p role="status">Checking your secure session…</p></main>
  if (context.isError) return (
    <main className="catalog-shell" role="alert">
      <p>The secure session could not be verified. Catalog content remains unavailable.</p>
      <button type="button" onClick={() => void context.refetch()}>Try again</button>
      <a href="/app/sign-in">Return to sign in</a>
    </main>
  )
  if (!context.data?.businessId) return <Navigate to="/app/sign-in" replace />

  return (
    <main className="catalog-shell">
      <CurrentAccessPanel context={context.data} onSessionExpired={expireSession} onContextRequired={requireContext}>
        {access => (
          <CatalogWorkspace
            context={context.data!}
            access={access}
            onSignOut={() => signOut.mutate()}
            signOutPending={signOut.isPending}
            signOutFailed={signOut.isError}
          />
        )}
      </CurrentAccessPanel>
    </main>
  )
}
