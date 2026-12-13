import { onlineManager, QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { BrowserContext } from '../../api/browserSession'
import { MasterHistory } from './MasterHistory'

const id='137ba3d4-a9e2-4dab-8814-fbdd575e137d',other='137ba3d4-a9e2-4dab-8814-fbdd575e137e'
const context={userId:'operator',businessId:'business',authorizationEpoch:1,csrfToken:'csrf'} as BrowserContext
const entry={id,at:'2026-12-05T09:00:00Z',actorRef:{sourceType:'USER',sourceId:other,readable:false},action:'UPDATED',safeReason:'Recorded correction',fromVersion:1,toVersion:2,
  changes:[{field:'name',before:'Original value',after:'Recorded value'}]}
const page=(nextCursor:string|null=null,items=[entry])=>({items,nextCursor,asOf:'2026-12-05T10:00:00Z',completeness:'COMPLETE'})
const response=(body:unknown,status=200)=>new Response(JSON.stringify(body),{status,headers:{'Content-Type':'application/json'}})
function mount() {
  const client=new QueryClient({defaultOptions:{queries:{retry:false}}})
  const wrap=(canReadHistory=true,current=context)=><QueryClientProvider client={client}><MasterHistory kind="categories" masterId={id} context={current} canReadHistory={canReadHistory}/></QueryClientProvider>
  const view=render(wrap())
  return {...view,client,replace:(allowed:boolean,current=context)=>view.rerender(wrap(allowed,current))}
}
async function open() {
  fireEvent.click(screen.getByRole('button',{name:'Show master history'}))
  fireEvent.click(await screen.findByRole('button',{name:'Review changes for revision 2'}))
  await screen.findByText('"Original value"')
}
afterEach(()=>{cleanup();vi.restoreAllMocks();Object.defineProperty(navigator,'onLine',{configurable:true,value:true});window.dispatchEvent(new Event('online'));onlineManager.setOnline(true)})

it('reads history only on demand and reviews the already returned values without further requests',async()=>{
  const fetch=vi.spyOn(globalThis,'fetch').mockResolvedValue(response(page()))
  mount();expect(fetch).not.toHaveBeenCalled();await open()
  expect(fetch).toHaveBeenCalledTimes(1);expect(fetch.mock.calls[0][1]?.method).toBe('GET')
  expect(screen.getByText('"Recorded value"')).toBeInTheDocument()
  expect(new Headers(fetch.mock.calls[0][1]?.headers).has('Idempotency-Key')).toBe(false)
})

it('hides expanded facts during refresh and after a failed read, then requires a fresh expansion after retry',async()=>{
  const fetch=vi.spyOn(globalThis,'fetch').mockResolvedValueOnce(response(page())).mockRejectedValueOnce(new TypeError('Read unavailable')).mockResolvedValueOnce(response(page()))
  const {client}=mount();await open()
  await act(async()=>{await client.invalidateQueries({queryKey:['catalog']})})
  await screen.findByText('Master history could not be loaded.')
  expect(screen.queryByText('"Original value"')).not.toBeInTheDocument();expect(screen.queryByRole('table')).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button',{name:'Retry history'}))
  await screen.findByRole('button',{name:'Review changes for revision 2'})
  expect(screen.queryByRole('table')).not.toBeInTheDocument()
  expect(fetch).toHaveBeenCalledTimes(3)
})

it('disposes expanded page content during cursor navigation and offers restart for an invalid cursor',async()=>{
  let finish!:(response:Response)=>void
  const fetch=vi.spyOn(globalThis,'fetch').mockResolvedValueOnce(response(page('next-page')))
    .mockImplementationOnce(()=>new Promise(resolve=>{finish=resolve})).mockResolvedValueOnce(response(page()))
  mount();await open();fireEvent.click(screen.getByRole('button',{name:'Next history page'}))
  await waitFor(()=>expect(fetch).toHaveBeenCalledTimes(2))
  expect(screen.queryByText('"Original value"')).not.toBeInTheDocument()
  await act(async()=>{finish(response({code:'INVALID_CURSOR'},400))})
  fireEvent.click(await screen.findByRole('button',{name:'Restart at the first history page'}))
  await screen.findByRole('button',{name:'Review changes for revision 2'})
  expect(new URL(String(fetch.mock.calls[2][0])).searchParams.has('cursor')).toBe(false)
  expect(screen.queryByRole('table')).not.toBeInTheDocument()
})

it('hides protected history offline or after history permission is withdrawn',async()=>{
  vi.spyOn(globalThis,'fetch').mockResolvedValue(response(page()))
  const view=mount();await open()
  Object.defineProperty(navigator,'onLine',{configurable:true,value:false})
  act(()=>window.dispatchEvent(new Event('offline')))
  expect(screen.queryByText('"Original value"')).not.toBeInTheDocument()
  expect(screen.getByText('History is hidden while this device is offline.')).toBeInTheDocument()
  view.replace(false)
  expect(screen.queryByRole('table')).not.toBeInTheDocument();expect(screen.queryByRole('button')).not.toBeInTheDocument()
})

it('cancels the old scope request and ignores its response after an authorization epoch change',async()=>{
  let finish!:(response:Response)=>void;let signal:AbortSignal|undefined
  vi.spyOn(globalThis,'fetch').mockImplementationOnce((_input,init)=>{signal=init?.signal as AbortSignal;return new Promise(resolve=>{finish=resolve})})
    .mockResolvedValueOnce(response(page(null,[{...entry,id:other,safeReason:'New epoch reason'}])))
  const view=mount();fireEvent.click(screen.getByRole('button',{name:'Show master history'}))
  await waitFor(()=>expect(signal).toBeDefined())
  view.replace(true,{...context,authorizationEpoch:2});expect(signal?.aborted).toBe(true)
  await screen.findByText('New epoch reason')
  await act(async()=>{finish(response(page()))})
  expect(screen.queryByText('Recorded correction')).not.toBeInTheDocument()
})
