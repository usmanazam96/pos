import { cleanup, fireEvent, render, screen, within } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { CatalogHistoryEntry } from '../../api/catalog'
import { CatalogHistoryList } from './CatalogHistoryList'

const id='137ba3d4-a9e2-4dab-8814-fbdd575e137d',actor='137ba3d4-a9e2-4dab-8814-fbdd575e137e'
const entry:CatalogHistoryEntry={id,at:'2026-12-05T09:00:00Z',actorRef:{sourceType:'USER',sourceId:actor,readable:false},
  action:'UPDATED',safeReason:'Correct supplied text',fromVersion:1,toVersion:2,
  changes:[{field:'details',before:{manufacturerPartNumber:'0001',storageNotes:'Keep dry\nAvoid sunlight'},after:{manufacturerPartNumber:'0002',storageNotes:'ٹھنڈا رکھیں'}}]}
afterEach(()=>{cleanup();vi.restoreAllMocks()})

it('expands recorded before/after values and revision evidence without any reference lookup',()=>{
  const fetch=vi.spyOn(globalThis,'fetch')
  render(<CatalogHistoryList entries={[entry]} idPrefix="review"/>)
  expect(screen.queryByRole('table')).not.toBeInTheDocument()
  const button=screen.getByRole('button',{name:'Review changes for revision 2'})
  expect(button).toHaveAttribute('aria-expanded','false');fireEvent.click(button)
  const table=screen.getByRole('table',{name:'Recorded before and after values · v2'})
  expect(table).toHaveTextContent('0001');expect(table).toHaveTextContent('0002');expect(table).toHaveTextContent('ٹھنڈا رکھیں')
  expect(screen.getByText(`USER: ${actor}`)).toBeInTheDocument()
  expect(screen.getByText('v1 → v2')).toBeInTheDocument()
  expect(screen.getByText(entry.at)).toHaveAttribute('dateTime',entry.at)
  expect(button).toHaveAttribute('aria-expanded','true');expect(fetch).not.toHaveBeenCalled()
  expect(screen.queryByRole('link')).not.toBeInTheDocument();expect(screen.queryByRole('form')).not.toBeInTheDocument()
})

it('distinguishes false, zero, null, empty strings and leading-zero text without coercion',()=>{
  render(<CatalogHistoryList entries={[{...entry,changes:[
    {field:'active',before:false,after:true},{field:'precision',before:0,after:'0000'},
    {field:'description',before:null,after:''},
  ]}]} idPrefix="types"/>)
  fireEvent.click(screen.getByRole('button',{name:'Review changes for revision 2'}))
  const rows=within(screen.getByRole('table')).getAllByRole('row')
  expect(within(rows[1]).getAllByRole('cell').map(cell=>cell.textContent)).toEqual(['false','true'])
  expect(within(rows[2]).getAllByRole('cell').map(cell=>cell.textContent)).toEqual(['0','"0000"'])
  expect(within(rows[3]).getAllByRole('cell').map(cell=>cell.textContent)).toEqual(['Not set (null)','""'])
})

it('opens one event at a time and handles creation and events with no field changes',()=>{
  const created={...entry,id:actor,fromVersion:null,toVersion:0,safeReason:null,changes:[]}
  render(<CatalogHistoryList entries={[entry,created]} idPrefix="events"/>)
  fireEvent.click(screen.getByRole('button',{name:'Review changes for revision 2'}))
  fireEvent.click(screen.getByRole('button',{name:'Review changes for revision 0'}))
  expect(screen.queryByRole('table')).not.toBeInTheDocument()
  expect(screen.getByRole('button',{name:'Review changes for revision 2'})).toHaveAttribute('aria-expanded','false')
  expect(screen.getByText('New record → v0')).toBeInTheDocument();expect(screen.getByText('No reason was recorded.')).toBeInTheDocument()
  expect(screen.getByText('No field changes were returned.')).toBeInTheDocument()
})

it('renders untrusted text as text and preserves the complete supplied structured value',()=>{
  const unsafe='<img src=x onerror=alert(1)>'
  const after=Array.from({length:50},(_,index)=>({unitId:`UNIT-${index}`,childCount:'12',notes:index===49?'END-49':unsafe}))
  const view=render(<CatalogHistoryList entries={[{...entry,changes:[{field:'packHierarchy',before:unsafe,after}]}]} idPrefix="literal"/>)
  fireEvent.click(screen.getByRole('button',{name:'Review changes for revision 2'}))
  expect(screen.getByRole('table')).toHaveTextContent('END-49')
  expect(screen.getByRole('table')).toHaveTextContent(unsafe)
  expect(view.container.querySelector('img')).toBeNull();expect(view.container.querySelector('script')).toBeNull()
  expect(screen.getByRole('region',{name:'Recorded before and after values'})).toHaveAttribute('tabIndex','0')
})

it('reports an empty page without inventing change facts',()=>{
  render(<CatalogHistoryList entries={[]} idPrefix="empty"/>)
  expect(screen.getByText('No history entries were returned.')).toBeInTheDocument()
  expect(screen.queryByRole('button')).not.toBeInTheDocument()
})

it('treats unknown and prototype-like field names as literal labels',()=>{
  render(<CatalogHistoryList entries={[{...entry,changes:[{field:'__proto__',before:null,after:'Literal value'},{field:'constructor',before:0,after:1}]}]} idPrefix="unknown"/>)
  fireEvent.click(screen.getByRole('button',{name:'Review changes for revision 2'}))
  expect(screen.getByRole('rowheader',{name:'__proto__'})).toBeInTheDocument()
  expect(screen.getByRole('rowheader',{name:'constructor'})).toBeInTheDocument()
})
