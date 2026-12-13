import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { BrowserContext } from '../../api/browserSession'
import { PackHierarchyPanel } from './PackHierarchyPanel'
import { useCatalogCommands } from './useCatalogCommands'

const id='137ba3d4-a9e2-4dab-8814-fbdd575e137d', productId='137ba3d4-a9e2-4dab-8814-fbdd575e137e'
const base='137ba3d4-a9e2-4dab-8814-fbdd575e137a', pack='137ba3d4-a9e2-4dab-8814-fbdd575e137b', carton='137ba3d4-a9e2-4dab-8814-fbdd575e137c'
const context={userId:'operator',businessId:'business',authorizationEpoch:1,csrfToken:'csrf'} as BrowserContext
const edges=[{parentUnitId:pack,childUnitId:base,childCount:'6'}]
const snapshot={variantId:id,productId,version:0,edges,units:[
  {unitId:base,code:'EA',baseFactor:'1',active:true,historicalUsed:false},
  {unitId:pack,code:'PACK',baseFactor:'6',active:true,historicalUsed:false},
  {unitId:carton,code:'CARTON',baseFactor:'72',active:true,historicalUsed:false}]}
const response=(body:unknown,etag='"0"',status=200)=>new Response(JSON.stringify(body),{status,headers:{'Content-Type':'application/json',ETag:etag}})
function Harness({canManage=true}:{canManage?:boolean}) {
  const commands=useCatalogCommands(context)
  return <><PackHierarchyPanel variantId={id} productId={productId} context={context} verified canManage={canManage} commands={commands} onDirtyChange={vi.fn()}/>
    {commands.pending&&<button onClick={commands.replay}>Retry original hierarchy</button>}
    {commands.stale&&<p>Stale hierarchy</p>}{commands.followUpFailed&&<p>Follow-up read failed</p>}</>
}
function mount(canManage=true) {
  const client=new QueryClient()
  return {...render(<QueryClientProvider client={client}><Harness canManage={canManage}/></QueryClientProvider>),client}
}
async function open() {fireEvent.click(screen.getByRole('button',{name:'Open pack hierarchy'}));await screen.findByLabelText('Containing unit 1')}
function submit(reason='Reviewed packaging') {
  fireEvent.change(screen.getByLabelText('Hierarchy change reason'),{target:{value:reason}})
  fireEvent.submit(screen.getByRole('button',{name:'Save pack hierarchy'}).closest('form')!)
}
afterEach(()=>{cleanup();vi.restoreAllMocks()})

it('loads on demand and saves explicit configured unit relationships with the reviewed parent ETag',async()=>{
  const saved=[...edges,{parentUnitId:carton,childUnitId:pack,childCount:'12'}]
  const fetch=vi.spyOn(globalThis,'fetch').mockResolvedValueOnce(response(snapshot))
    .mockResolvedValueOnce(response({id:productId,version:1,status:'DRAFT'},'"1"'))
    .mockResolvedValueOnce(response({...snapshot,version:1,edges:saved},'"1"'))
  mount();expect(fetch).not.toHaveBeenCalled();await open()
  fireEvent.click(screen.getByRole('button',{name:'Add pack relationship'}))
  fireEvent.change(screen.getByLabelText('Containing unit 2'),{target:{value:carton}})
  fireEvent.change(screen.getByLabelText('Contained unit 2'),{target:{value:pack}})
  fireEvent.change(screen.getByLabelText('Contained quantity 2'),{target:{value:'12'}})
  submit();await screen.findByText('Pack hierarchy change accepted.');await waitFor(()=>expect(fetch).toHaveBeenCalledTimes(3))
  const [url,init]=fetch.mock.calls[1]
  expect(String(url)).toContain(`/variants/${id}/pack-hierarchy`);expect(init?.method).toBe('PUT')
  expect(JSON.parse(String(init?.body))).toEqual({edges:saved,reason:'Reviewed packaging'})
  expect(new Headers(init?.headers).get('If-Match')).toBe('"0"');expect(new Headers(init?.headers).get('X-CSRF-Token')).toBe('csrf')
})

it('keeps the original graph and command key through uncertainty and a background refetch',async()=>{
  const fetch=vi.spyOn(globalThis,'fetch').mockResolvedValueOnce(response(snapshot)).mockRejectedValueOnce(new TypeError('Lost response'))
    .mockResolvedValueOnce(response({...snapshot,version:7,edges:[]},'"7"'))
    .mockResolvedValueOnce(response({id:productId,version:1,status:'DRAFT'},'"1"'))
    .mockResolvedValueOnce(response({...snapshot,version:8},'"8"'))
  const {client}=mount();await open();submit();await screen.findByRole('button',{name:'Retry original hierarchy'})
  await act(async()=>{await client.invalidateQueries({queryKey:['catalog']})})
  expect(screen.getByLabelText('Contained quantity 1')).toHaveValue('6')
  fireEvent.click(screen.getByRole('button',{name:'Retry original hierarchy'}));await screen.findByText('Pack hierarchy change accepted.')
  const first=fetch.mock.calls[1][1]!,retry=fetch.mock.calls[3][1]!
  expect(retry.body).toBe(first.body);expect(new Headers(retry.headers).get('If-Match')).toBe('"0"')
  expect(new Headers(retry.headers).get('Idempotency-Key')).toBe(new Headers(first.headers).get('Idempotency-Key'))
})

it('preserves stale rows until a confirmed reload reviews the current hierarchy',async()=>{
  vi.spyOn(window,'confirm').mockReturnValueOnce(false).mockReturnValueOnce(true)
  const fetch=vi.spyOn(globalThis,'fetch').mockResolvedValueOnce(response(snapshot))
    .mockResolvedValueOnce(response({code:'VERSION_CONFLICT'},'"2"',412)).mockResolvedValueOnce(response({...snapshot,version:2,edges:[]},'"2"'))
  mount();await open();submit();await screen.findByText('Stale hierarchy')
  fireEvent.click(screen.getByRole('button',{name:'Reload hierarchy for review'}));expect(fetch).toHaveBeenCalledTimes(2)
  expect(screen.getByLabelText('Contained quantity 1')).toHaveValue('6')
  fireEvent.click(screen.getByRole('button',{name:'Reload hierarchy for review'}))
  await waitFor(()=>expect(screen.queryByLabelText('Contained quantity 1')).not.toBeInTheDocument());expect(screen.getByText('"2"')).toBeInTheDocument()
})

it('does not replay an accepted graph when its follow-up read fails',async()=>{
  vi.spyOn(globalThis,'fetch').mockResolvedValueOnce(response(snapshot))
    .mockResolvedValueOnce(response({id:productId,version:1,status:'DRAFT'},'"1"')).mockRejectedValueOnce(new TypeError('Read unavailable'))
  mount();await open();submit();await screen.findByText('Follow-up read failed')
  expect(screen.queryByRole('button',{name:'Retry original hierarchy'})).not.toBeInTheDocument()
})

it('requires positive integer text but allows an explicitly reasoned empty replacement',async()=>{
  const fetch=vi.spyOn(globalThis,'fetch').mockResolvedValueOnce(response(snapshot))
    .mockResolvedValueOnce(response({id:productId,version:1,status:'DRAFT'},'"1"')).mockResolvedValueOnce(response({...snapshot,edges:[],version:1},'"1"'))
  mount();await open();fireEvent.change(screen.getByLabelText('Contained quantity 1'),{target:{value:'1.5'}});submit()
  await screen.findByRole('alert');expect(fetch).toHaveBeenCalledTimes(1)
  fireEvent.click(screen.getByRole('button',{name:'Remove relationship 1'}));submit('Clear unused diagram')
  await screen.findByText('Pack hierarchy change accepted.');expect(JSON.parse(String(fetch.mock.calls[1][1]?.body)).edges).toEqual([])
})

it('shows the graph read-only when manage or unit-manage capability is absent',async()=>{
  vi.spyOn(globalThis,'fetch').mockResolvedValue(response(snapshot));mount(false)
  fireEvent.click(screen.getByRole('button',{name:'Open pack hierarchy'}));expect((await screen.findAllByText('PACK')).length).toBeGreaterThan(0)
  expect(screen.queryByRole('button',{name:'Save pack hierarchy'})).not.toBeInTheDocument()
})

it('rejects a snapshot for another parent without exposing editing controls',async()=>{
  vi.spyOn(globalThis,'fetch').mockResolvedValue(response({...snapshot,productId:id}));mount()
  fireEvent.click(screen.getByRole('button',{name:'Open pack hierarchy'}));await screen.findByRole('alert')
  expect(screen.queryByRole('button',{name:'Save pack hierarchy'})).not.toBeInTheDocument()
})

it('does not issue follow-up reads after unmount during a pending graph write',async()=>{
  let finish!:(value:Response)=>void
  const fetch=vi.spyOn(globalThis,'fetch').mockResolvedValueOnce(response(snapshot)).mockImplementationOnce(()=>new Promise(resolve=>{finish=resolve}))
  const view=mount();await open();submit();await waitFor(()=>expect(finish).toBeDefined());view.unmount()
  await act(async()=>{finish(response({id:productId,version:1,status:'DRAFT'},'"1"'))});expect(fetch).toHaveBeenCalledTimes(2)
})
