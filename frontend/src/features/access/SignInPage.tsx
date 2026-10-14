import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { FormEvent, useCallback, useEffect, useState } from 'react'
import {
  BrowserContext,
  getBrowserContext,
  getBrowserCsrf,
  getContextOptions,
  loginBrowser,
  logoutBrowser,
  rotateBrowserSession,
  switchBrowserContext,
} from '../../api/browserSession'
import { CurrentAccessPanel } from './CurrentAccessPanel'

export function SignInPage() {
  const queryClient = useQueryClient()
  const [showContextOptions, setShowContextOptions] = useState(false)
  const [selectedWorkspace, setSelectedWorkspace] = useState<string | null>(null)
  const replaceContext = useCallback(async (next: BrowserContext | null) => {
    await queryClient.cancelQueries()
    queryClient.removeQueries({ predicate: query =>
      !(query.queryKey[0] === 'browser-session' && query.queryKey[1] === 'context') })
    queryClient.setQueryData(['browser-session', 'context'], next)
  }, [queryClient])
  const expireSession = useCallback(() => {
    setSelectedWorkspace(null)
    setShowContextOptions(false)
    void replaceContext(null)
  }, [replaceContext])
  const context = useQuery({
    queryKey: ['browser-session', 'context'],
    queryFn: ({ signal }) => getBrowserContext(signal),
    retry: false,
  })
  useEffect(() => {
    if (!context.isError && !(context.isSuccess && context.data === null)) return
    const privateQueries = { predicate: (query: { queryKey: readonly unknown[] }) =>
      query.queryKey[0] !== 'browser-session' }
    void queryClient.cancelQueries(privateQueries)
    queryClient.removeQueries(privateQueries)
    setSelectedWorkspace(null)
    setShowContextOptions(false)
  }, [context.isError, context.isSuccess, context.data, queryClient])
  const csrf = useQuery({
    queryKey: ['browser-session', 'csrf'],
    queryFn: ({ signal }) => getBrowserCsrf(signal),
    retry: false,
    staleTime: 4 * 60 * 1000,
    enabled: context.isSuccess && context.data === null,
  })
  const login = useMutation({
    mutationFn: (credentials: { username: string; password: string }) =>
      loginBrowser(credentials, csrf.data!.csrfToken),
    retry: false,
    onSuccess: result => replaceContext(result.context),
  })
  const authenticatedContext = context.isSuccess ? context.data : null
  const requireContext = useCallback(() => {
    if (!authenticatedContext) return
    setSelectedWorkspace(null)
    setShowContextOptions(true)
    void replaceContext({ ...authenticatedContext, businessId: undefined, activeBranchId: undefined, capabilities: [] })
  }, [authenticatedContext, replaceContext])
  const contextOptions = useQuery({
    queryKey: ['browser-session', 'context-options'],
    queryFn: ({ signal }) => getContextOptions(signal),
    retry: false,
    enabled: showContextOptions && authenticatedContext != null && authenticatedContext.businessId == null,
  })
  const switchContext = useMutation({
    mutationFn: ({ businessId, branchId }: { businessId: string; branchId?: string }) =>
      switchBrowserContext(businessId, branchId, authenticatedContext!.csrfToken),
    retry: false,
    onSuccess: async (switched, selection) => {
      const business = contextOptions.data?.items.find(item => item.businessId === selection.businessId)
      const branch = business?.authorizedBranches.find(item => item.id === selection.branchId)
      setSelectedWorkspace(branch ? `${business!.name} · ${branch.name}` : business?.name ?? null)
      setShowContextOptions(false)
      await replaceContext(switched)
    },
  })
  const rotate = useMutation({
    mutationFn: () => rotateBrowserSession(authenticatedContext!.csrfToken),
    retry: false,
    onSuccess: replaceContext,
  })
  const logout = useMutation({
    mutationFn: () => logoutBrowser(authenticatedContext!.csrfToken),
    retry: false,
    onSuccess: async () => {
      setSelectedWorkspace(null)
      setShowContextOptions(false)
      login.reset()
      rotate.reset()
      switchContext.reset()
      await replaceContext(null)
    },
  })
  const isPreparing = context.isPending || (context.isSuccess && context.data === null && csrf.isPending)
  const isUnavailable = context.isError || csrf.isError

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    login.mutate({
      username: String(form.get('username') ?? ''),
      password: String(form.get('password') ?? ''),
    })
  }

  return (
    <main className="sign-in-shell">
      <section className="sign-in-card" aria-labelledby="sign-in-title">
        <p className="eyebrow">POS</p>
        <h1 id="sign-in-title">Sign in</h1>
        {authenticatedContext && (
          <div role="status">
            <p>Signed in as {authenticatedContext.displayName}.</p>
            {authenticatedContext.businessId ? (
              <>
                <p>{selectedWorkspace ?? 'Workspace selected'}</p>
                {!context.isFetching && !rotate.isPending && !logout.isPending && !switchContext.isPending && (
                  <CurrentAccessPanel context={authenticatedContext}
                    onSessionExpired={expireSession} onContextRequired={requireContext} />
                )}
              </>
            ) : (
              <>
                <p>Choose an authorized workspace to continue.</p>
                {!showContextOptions && (
                  <button type="button" onClick={() => setShowContextOptions(true)}>Choose workspace</button>
                )}
                {showContextOptions && contextOptions.isPending && <p>Loading authorized workspaces…</p>}
                {showContextOptions && contextOptions.isError && (
                  <p role="alert">Authorized workspaces could not be loaded.</p>
                )}
                {showContextOptions && contextOptions.data?.items.map(business => (
                  <div key={business.businessId}>
                    <p>{business.name}</p>
                    {business.authorizedBranches.length === 0 ? (
                      <button
                        type="button"
                        disabled={switchContext.isPending}
                        onClick={() => switchContext.mutate({ businessId: business.businessId })}
                      >Use {business.name}</button>
                    ) : business.authorizedBranches.map(branch => (
                      <button
                        type="button"
                        key={branch.id}
                        disabled={switchContext.isPending}
                        onClick={() => switchContext.mutate({ businessId: business.businessId, branchId: branch.id })}
                      >Use {branch.name}</button>
                    ))}
                  </div>
                ))}
                {switchContext.isError && <p role="alert">The workspace could not be selected.</p>}
              </>
            )}
            {rotate.isSuccess && <p>Session refreshed.</p>}
            {(rotate.isError || logout.isError) && <p role="alert">The session action could not be completed.</p>}
            <button type="button" disabled={rotate.isPending || logout.isPending} onClick={() => rotate.mutate()}>
              {rotate.isPending ? 'Refreshing…' : 'Refresh session'}
            </button>
            <button type="button" disabled={rotate.isPending || logout.isPending} onClick={() => logout.mutate()}>
              {logout.isPending ? 'Signing out…' : 'Sign out'}
            </button>
          </div>
        )}
        {isPreparing && <p role="status">Preparing a secure session…</p>}
        {isUnavailable && (
          <div role="alert">
            <p>The sign-in service is unavailable.</p>
            <button type="button" onClick={() => {
              if (context.isError) {
                void context.refetch()
              } else {
                void csrf.refetch()
              }
            }}>Try again</button>
          </div>
        )}
        {context.isSuccess && context.data === null && csrf.isSuccess && (
          <form onSubmit={submit}>
            <label htmlFor="username">Email or phone</label>
            <input id="username" name="username" autoComplete="username" required maxLength={254} />
            <label htmlFor="password">Password</label>
            <input id="password" name="password" type="password" autoComplete="current-password" required maxLength={4096} />
            {login.isError && (
              <p role="alert">
                {login.error.message === 'INVALID_CREDENTIALS'
                  ? 'The email, phone, or password is incorrect.'
                  : 'Sign-in could not be completed. Try again.'}
              </p>
            )}
            <button type="submit" disabled={login.isPending}>
              {login.isPending ? 'Signing in…' : 'Continue'}
            </button>
          </form>
        )}
      </section>
    </main>
  )
}
