import { onlineManager, QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { BrowserContext } from '../../api/browserSession'
import { CurrentAccess } from '../../api/currentAccess'
import { ProductWorkspace } from './ProductWorkspace'
import { useCatalogCommands } from './useCatalogCommands'

const id='137ba3d4-a9e2-4dab-8814-fbdd575e137d',category='137ba3d4-a9e2-4dab-8814-fbdd575e137e'
const context={userId:'operator',businessId:'business',authorizationEpoch:1,csrfToken:'csrf'} as BrowserContext
const access={userId:'operator',displayName:'Operator',authorizedBranches:[],permissions:['catalog.read','catalog.manage','catalog.history.read'],fieldCapabilities:[],authorizationEpoch:1} as CurrentAccess
const product={id,sku:'P1',names:{en:'Current product'},description:'Current description',categoryId:category,manufacturerId:null,brandId:null,status:'DRAFT',type:'STOCKED_GOOD',version:3,inventoryPolicy:{trackInventory:true},variants:[]}
const entry={id,at:'2026-12-05T09:00:00Z',actorRef:{sourceType:'USER',sourceId:category,readable:false},action:'UPDATED',safeReason:'Recorded correction',fromVersion:1,toVersion:2,
  changes:[{field:'description',before:'Original description',after:'Earlier recorded description'}]}
const page={items:[entry],nextCursor:null,asOf:'2026-12-05T10:00:00Z',completeness:'COMPLETE'}
const empty={...page,items:[]}
const response=(body:unknown,etag='"3"')=>new Response(JSON.stringify(body),{status:200,headers:{'Content-Type':'application/json',ETag:etag}})
function Harness({current=access}:{current?:CurrentAccess}) {
  const commands=useCatalogCommands(context)
  return <ProductWorkspace context={context} access={current} canRead canManage commands={commands} onOpenVariant={vi.fn()} reloadToken={0}/>
}
function mount(history:()=>Promise<Response>) {
  const fetch=vi.spyOn(globalThis,'fetch').mockImplementation(async input=>{
    const path=new URL(String(input)).pathname
    if(path===`/api/v1/catalog/products/${id}/history`)return history()
    if(path===`/api/v1/catalog/products/${id}`)return response(product)
    if(path==='/api/v1/catalog/products')return response(empty)
    throw new Error(`Unexpected request: ${path}`)
  })
  const client=new QueryClient({defaultOptions:{queries:{retry:false}}})
  const wrap=(current=access)=><QueryClientProvider client={client}><Harness current={current}/></QueryClientProvider>
  const view=render(wrap())
  return {...view,client,fetch,replace:(current:CurrentAccess)=>view.rerender(wrap(current))}
}
async function open() {
  fireEvent.change(screen.getByLabelText('Product ID'),{target:{value:id}})
  fireEvent.click(screen.getByRole('button',{name:'Open product'}))
  await screen.findByText('Current description')
  fireEvent.click(screen.getByRole('button',{name:'Show product history'}))
  fireEvent.click(await screen.findByRole('button',{name:'Review changes for revision 2'}))
  await screen.findByText('"Original description"')
}
afterEach(()=>{cleanup();vi.restoreAllMocks();Object.defineProperty(navigator,'onLine',{configurable:true,value:true});window.dispatchEvent(new Event('online'));onlineManager.setOnline(true)})

it('reviews historical facts without replacing dirty product fields or the reviewed write ETag',async()=>{
  const {fetch}=mount(async()=>response(page));await open()
  const field=screen.getByLabelText('Description',{selector:'#edit-product-description'})
  fireEvent.change(field,{target:{value:'Unsaved current edit'}})
  expect(screen.getByText('"Earlier recorded description"')).toBeInTheDocument()
  fireEvent.click(screen.getByRole('button',{name:'Hide changes for revision 2'}))
  fireEvent.click(screen.getByRole('button',{name:'Review changes for revision 2'}))
  expect(field).toHaveValue('Unsaved current edit');expect(screen.getByText('Reviewed product ETag: "3"')).toBeInTheDocument()
  expect(fetch.mock.calls.every(([,init])=>init?.method==='GET')).toBe(true)
})

it('hides cached product change facts after a failed refresh and offers a read-only retry',async()=>{
  const history=vi.fn().mockResolvedValueOnce(response(page)).mockRejectedValueOnce(new TypeError('Read unavailable')).mockResolvedValueOnce(response(page))
  const {client}=mount(history);await open()
  await act(async()=>{await client.invalidateQueries({queryKey:['catalog','operator','business',null,1,'product-history']})})
  await screen.findByText('Product history could not be loaded.')
  expect(screen.queryByText('"Original description"')).not.toBeInTheDocument()
  expect(screen.queryByText('Recorded correction')).not.toBeInTheDocument()
  fireEvent.click(screen.getByRole('button',{name:'Retry product history'}))
  await screen.findByRole('button',{name:'Review changes for revision 2'})
  expect(screen.queryByRole('table')).not.toBeInTheDocument()
})

it('hides expanded product changes offline and when history access is removed',async()=>{
  const view=mount(async()=>response(page));await open()
  Object.defineProperty(navigator,'onLine',{configurable:true,value:false});act(()=>window.dispatchEvent(new Event('offline')))
  expect(screen.queryByText('"Original description"')).not.toBeInTheDocument()
  expect(screen.getByText('History is hidden while this device is offline.')).toBeInTheDocument()
  view.replace({...access,permissions:['catalog.read','catalog.manage']})
  expect(screen.queryByRole('button',{name:'Hide product history'})).not.toBeInTheDocument()
  expect(screen.queryByText('Recorded correction')).not.toBeInTheDocument()
})
