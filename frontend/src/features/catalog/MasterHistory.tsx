import { useEffect, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { BrowserContext } from '../../api/browserSession'
import { CatalogApiError, MasterKind, catalogApi } from '../../api/catalog'
import { catalogMessages as messages } from '../../locales/en/catalog'
import { CatalogHistoryList } from './CatalogHistoryList'
import { historyText } from '../../locales/en/catalogHistory'

export function MasterHistory({ kind, masterId, context, canReadHistory }:
  { kind: MasterKind; masterId: string; context: BrowserContext; canReadHistory: boolean }) {
  const [open, setOpen] = useState(false)
  const [cursors, setCursors] = useState<string[]>([])
  const [online, setOnline] = useState(() => typeof navigator === 'undefined' || navigator.onLine)
  const cursor = cursors.at(-1)
  const scope = [context.userId, context.businessId ?? null, context.activeBranchId ?? null, context.authorizationEpoch]
  const history = useQuery({
    queryKey: ['catalog', ...scope, 'master-history', kind, masterId, cursor ?? null],
    queryFn: ({ signal }) => catalogApi.masterHistory(kind, masterId, context, { limit: 50, cursor }, signal),
    enabled: canReadHistory && open && online && masterId.length > 0,
    retry: false,
    gcTime: 0,
  })

  useEffect(() => {
    const becameOnline = () => setOnline(true)
    const becameOffline = () => setOnline(false)
    window.addEventListener('online', becameOnline)
    window.addEventListener('offline', becameOffline)
    return () => {
      window.removeEventListener('online', becameOnline)
      window.removeEventListener('offline', becameOffline)
    }
  }, [])

  if (!canReadHistory) return null

  return (
    <section className="master-history" aria-label={messages.masters.history.title}>
      <button type="button" onClick={() => {
        setOpen(value => !value)
        setCursors([])
      }}>{open ? messages.masters.history.hide : messages.masters.history.show}</button>
      {open && <>
        {!online && <p role="status">{messages.masters.history.offline}</p>}
        {history.isPending && online && <p role="status">{messages.masters.history.loading}</p>}
        {history.isFetching && !history.isPending && <p role="status">{messages.masters.history.refreshing}</p>}
        {history.isError && <div role="alert">
          <p>{messages.masters.history.failed}</p>
          {history.error instanceof CatalogApiError && history.error.code === 'INVALID_CURSOR'
            && <button type="button" onClick={() => setCursors([])}>{historyText.restart}</button>}
          <button type="button" disabled={history.isFetching} onClick={() => void history.refetch()}>
            {messages.masters.history.retry}
          </button>
        </div>}
        {!history.isFetching && !history.isError && online && history.data && (
          <>
            <CatalogHistoryList key={JSON.stringify([...scope, kind, masterId, cursor ?? null])}
              entries={history.data.items} idPrefix={`master-history-${kind}-${masterId}`} />
            <div className="catalog-pagination">
              <button type="button" disabled={cursors.length === 0 || history.isFetching}
                onClick={() => setCursors(value => value.slice(0, -1))}>{messages.masters.history.previous}</button>
              <span>{messages.masters.history.page} {cursors.length + 1}</span>
              <button type="button" disabled={!history.data.nextCursor || history.isFetching}
                onClick={() => history.data?.nextCursor && setCursors(value => [...value, history.data.nextCursor!])}>
                {messages.masters.history.next}
              </button>
            </div>
          </>
        )}
      </>}
    </section>
  )
}
