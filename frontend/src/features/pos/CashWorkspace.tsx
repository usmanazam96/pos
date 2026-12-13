import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { BrowserContext } from '../../api/browserSession'
import { CurrentAccess } from '../../api/currentAccess'
import { z } from 'zod'
import { inventoryApi } from '../../api/inventory'
import { CashItem, cashItemsApi } from '../../api/cashItems'
import { CashItemPicker } from './CashItemPicker'
import { CashApiError, cashApi } from '../../api/cash'
import { CashCommand, cashScope } from './useCashCommand'

export function CashWorkspace({ context, access, commands }: { context: BrowserContext; access: CurrentAccess; commands: CashCommand }) {
  const can = (permission: string) => access.permissions.includes(permission)
  const [registerId, setRegisterId] = useState('')
  const [sessionId, setSessionId] = useState('')
  const [float, setFloat] = useState('0.00')
  const [reason, setReason] = useState('')
  const [location, setLocation] = useState('')
  const [variant, setVariant] = useState('')
  const [quantity, setQuantity] = useState('1')
  const [cash, setCash] = useState('')
  const [selectedItem, setSelectedItem] = useState<CashItem | null>(null)
  const [pickerRevision, setPickerRevision] = useState(0)
  const [confirmed, setConfirmed] = useState(false)
  const scope = JSON.stringify([cashScope(context), context.authorizationEpoch, access.permissions])
  const journal = commands.matches ? commands.journal : null
  const result = journal?.result
  const registers = useQuery({ queryKey: ['cash', scope, 'registers'], queryFn: () => cashApi.registers(context), enabled: can('pos.cash.registers.read'), retry: false })
  const current = useQuery({ queryKey: ['cash', scope, 'current', registerId], queryFn: () => cashApi.current(context, registerId), enabled: !!registerId && can('pos.cash.sessions.read'), retry: false })
  const activeSessionId = result?.status === 'OPEN' ? result.id : sessionId
  const session = useQuery({ queryKey: ['cash', scope, 'session', activeSessionId], queryFn: () => cashApi.session(context, activeSessionId), enabled: !!activeSessionId && can('pos.cash.sessions.read'), retry: false })
  const preparationId = result?.status === 'PREPARED' ? result.id : ''
  const preparation = useQuery({ queryKey: ['cash', scope, 'preparation', preparationId], queryFn: () => cashApi.preparation(context, preparationId), enabled: !!preparationId && can('pos.cash.sales.read'), retry: false })
  const invoiceId = result?.status === 'POSTED' ? result.id : ''
  const receipt = useQuery({ queryKey: ['cash', scope, 'receipt', invoiceId], queryFn: () => cashApi.receipt(context, invoiceId), enabled: !!invoiceId && can('pos.cash.sales.read'), retry: false })
  const locations = useQuery({ queryKey: ['cash', scope, 'locations'], queryFn: ({ signal }) => inventoryApi.locations(context, signal), enabled: can('inventory.read'), retry: false })
  const availability = useQuery({ queryKey: ['cash', scope, 'availability', location, variant], queryFn: ({ signal }) => cashItemsApi.availability(context, location, variant, signal), enabled: can('inventory.availability.read') && z.uuid().safeParse(location).success && z.uuid().safeParse(variant).success, retry: false })
  const identityMismatch = !!(selectedItem && preparation.data && (selectedItem.variantId !== preparation.data.facts.variantId || selectedItem.baseUnitId !== preparation.data.facts.catalog.baseUnitId || selectedItem.productId !== preparation.data.facts.catalog.productId))
  const locked = commands.busy || commands.blocked || !!commands.journal
  const permission = journal?.intent.operation === 'open' ? 'pos.cash.sessions.open' : journal?.intent.operation === 'prepare' ? 'pos.cash.sales.prepare' : 'pos.cash.sales.post'
  const absent = current.error instanceof CashApiError && current.error.code === 'CASH_SESSION_NOT_FOUND' && current.error.status === 404
  const readySession = session.data?.status === 'OPEN' && session.data.ownerId === context.userId
  const failure = (error: unknown) => error instanceof CashApiError ? error.code : 'CASH_READ_UNAVAILABLE'
  return <section aria-labelledby="cash-title">
    <h1 id="cash-title">Cash sale</h1>
    <p>Branch: {context.activeBranchId}. Online, single item, base unit, PKR cash only.</p>
    <p>Preparation does not reserve stock. Server checks tax, compliance, catalog, session and reviewed stock again when posting.</p>
    <a href="/app/inventory">Inventory workspace</a>
    {can('hardware.print.read') && <p><a href="/app/hardware" target="_blank" rel="noopener noreferrer">Open receipt-device workspace in a separate tab</a>. Keep this sale tab for original-command recovery.</p>}
    {commands.blocked && <p role="alert">Command storage is unavailable or invalid. Writes are blocked. Preserve this tab and resolve the saved operation before clearing browser data.</p>}
    {commands.journal && !commands.matches && <p role="alert">A saved cash command belongs to another user, business or branch. Return to its original context to recover it before starting another sale in this tab.</p>}
    {commands.error && <p role="alert">{commands.error}</p>}
    {journal && !result && <section aria-label="Unknown outcome">
      <p role="alert">Outcome unknown. Do not collect cash again or create another sale. Recover the original command.</p>
      <p>Original command: {journal.key}; source: {journal.intent.source}</p>
      <button disabled={commands.busy || commands.blocked || !can(permission)} onClick={() => commands.replay()}>Recover original command</button>
    </section>}
    <fieldset disabled={locked}><legend>Cash register and session</legend>
      {!can('pos.cash.registers.read') && <p>Register read permission required.</p>}
      {registers.isError && <p role="alert">{failure(registers.error)} <button type="button" onClick={() => void registers.refetch()}>Retry register read</button></p>}
      <label>Register<select value={registerId} onChange={event => { setRegisterId(event.target.value); setSessionId('') }}><option value="">Select register</option>{registers.data?.map(value => <option key={value.id} value={value.id}>{value.code} — {value.name}</option>)}</select></label>
      {current.isFetching && <p role="status">Reading session…</p>}
      {current.isError && !absent && <p role="alert">{failure(current.error)} <button type="button" onClick={() => void current.refetch()}>Retry current session</button></p>}
      {current.data && <><p>{current.data.status} · operator {current.data.ownerId}</p><button type="button" disabled={current.data.ownerId !== context.userId || current.data.status !== 'OPEN'} onClick={() => setSessionId(current.data.id)}>Use owned session</button></>}
      {absent && <><label>Opening float<input inputMode="decimal" value={float} onChange={event => setFloat(event.target.value)} /></label><button type="button" disabled={!can('pos.cash.sessions.open')} onClick={() => commands.submit({ operation: 'open', source: registerId, body: { openingFloat: float, reason } })}>Open cash session</button></>}
      <label>Reason<input value={reason} maxLength={500} onChange={event => setReason(event.target.value)} /></label>
    </fieldset>
    {session.isError && <p role="alert">{failure(session.error)} <button onClick={() => void session.refetch()}>Retry session read</button></p>}
    {session.data && <p>Session {session.data.id}: {session.data.status}; opening float {session.data.openingFloat} {session.data.currencyCode}; {session.data.businessDate} ({session.data.timezone}). STOPPED is unsettled and cannot be reused.</p>}
    {result?.status === 'OPEN' && session.data && <button disabled={commands.busy} onClick={() => { setSessionId(result.id); commands.acknowledge(); void current.refetch() }}>Continue with opened session</button>}
    {can('catalog.read') && <CashItemPicker key={`${scope}:${pickerRevision}`} context={context} disabled={locked} barcodeAllowed={can('barcode.read')} onSelect={item => { setSelectedItem(item); setVariant(item?.variantId ?? ''); setConfirmed(false) }} />}
    <fieldset disabled={locked || !readySession || !can('pos.cash.sales.prepare')}><legend>Prepare one base-unit item</legend>
      <p>Use a resolved base-unit identity or an explicit variant ID. Server preparation remains authoritative; alternate units are unsupported.</p>
      {can('inventory.read') && <label>Sellable location<select value={locations.data?.some(value => value.id === location && value.type === 'SELLABLE') ? location : ''} onChange={event => setLocation(event.target.value)}><option value="">Select location</option>{locations.data?.filter(value => value.type === 'SELLABLE').map(value => <option key={value.id} value={value.id}>{value.code} - {value.name}</option>)}</select></label>}
      {locations.isError && <p role="alert">Location read unavailable. <button type="button" onClick={() => void locations.refetch()}>Retry locations</button></p>}
      <label>Location ID<input value={location} onChange={event => setLocation(event.target.value)} /></label>
      <label>Variant ID<input disabled={!!selectedItem} value={variant} onChange={event => { setVariant(event.target.value); setPickerRevision(value => value + 1); setConfirmed(false) }} /></label>
      {selectedItem && <button type="button" onClick={() => { setSelectedItem(null); setVariant(''); setPickerRevision(value => value + 1) }}>Clear resolved item</button>}
      <label>Base quantity<input inputMode="decimal" value={quantity} onChange={event => setQuantity(event.target.value)} /></label>
      <label>Received cash<input inputMode="decimal" value={cash} onChange={event => setCash(event.target.value)} /></label>
      <button type="button" onClick={() => { setConfirmed(false); commands.submit({ operation: 'prepare', source: activeSessionId, body: { locationId: location, variantId: variant, baseQuantity: quantity, receivedCash: cash, reason } }) }}>Prepare cash sale</button>
    </fieldset>
    {can('inventory.availability.read') && location && variant && <section aria-label="Reviewed availability">
      <h2>Reviewed availability</h2>
      {availability.isFetching ? <p role="status">Checking reviewed stock...</p> : availability.isError || !availability.data ? <p role="alert">Availability unknown. No zero stock or sale authority is inferred.</p> : <>
        <p>Status {availability.data.status}; physical {availability.data.physicalOnHand ?? 'unknown'}; eligible {availability.data.eligibleOnHand ?? 'unknown'}; available to sell {availability.data.availableToSell ?? 'unknown'} base units.</p>
        <p>Checked {availability.data.asOf}; valid until {availability.data.validUntil ?? 'unresolved'}. {availability.data.reasonCodes.join(', ')}</p>
        <p>This read does not reserve stock. Preparation and posting recheck current owners.</p>
      </>}
      <button type="button" disabled={availability.isFetching || locked || !z.uuid().safeParse(location).success || !z.uuid().safeParse(variant).success} onClick={() => void availability.refetch()}>Refresh reviewed availability</button>
    </section>}
    {preparation.isError && <p role="alert">Preparation is saved; no sale posted. {failure(preparation.error)} <button onClick={() => void preparation.refetch()}>Retry preparation read</button></p>}
    {preparation.data && <section aria-label="Prepared sale review">
      <h2>Prepared sale — not posted</h2>
      <p>Variant {preparation.data.facts.variantId}; location {preparation.data.facts.locationId}; base unit {preparation.data.facts.catalog.baseUnitId}; quantity {preparation.data.facts.baseQuantity}</p>
      <p>Unit price {preparation.data.facts.catalog.unitPrice}; net {preparation.data.facts.tax.net}; tax {preparation.data.facts.tax.tax}; total {preparation.data.facts.tax.gross} PKR</p>
      <p>Tax mode {preparation.data.facts.tax.mode}; {preparation.data.facts.tax.basis}; rate {preparation.data.facts.tax.ratePercent}%; rounding {preparation.data.facts.tax.rounding}</p>
      <p>Received {preparation.data.facts.receivedCash}; change {preparation.data.facts.change}. Expires {preparation.data.expiresAt}.</p>
      <label><input type="checkbox" checked={confirmed} onChange={event => setConfirmed(event.target.checked)} />I checked the item, quantity, received cash and server totals.</label>
      {identityMismatch && <p role="alert">Prepared item/base unit differs from the resolved selection. Discard this preparation and resolve again.</p>}
      <button disabled={identityMismatch || !confirmed || commands.busy || commands.blocked || !can('pos.cash.sales.post')} onClick={() => commands.submit({ operation: 'post', source: preparation.data.id, body: { preparationDigest: preparation.data.digest, reason: preparation.data.reason } })}>Post cash sale</button>
      <button disabled={commands.busy} onClick={() => { commands.acknowledge(); setConfirmed(false) }}>Discard preparation and edit</button>
    </section>}
    {invoiceId && <section aria-label="Posted sale">
      <h2>Sale posted</h2><p>Invoice {invoiceId}. Do not collect payment or post again.</p>
      {receipt.isFetching && <p role="status">Reading immutable receipt…</p>}
      {receipt.isError && <p role="alert">Receipt read failed; sale remains posted. {failure(receipt.error)} <button onClick={() => void receipt.refetch()}>Retry receipt read</button></p>}
      {receipt.data && <><article aria-label="Immutable receipt"><h3>{receipt.data.receipt.number}</h3>
        <p>{receipt.data.receipt.issuer.businessName} · {receipt.data.receipt.issuer.branchName} · {receipt.data.receipt.issuer.registerName}</p>
        <p>{receipt.data.receipt.item.productName} · {receipt.data.receipt.item.variantSku} · {receipt.data.receipt.quantity} {receipt.data.receipt.item.unitCode} @ {receipt.data.receipt.unitPrice}</p>
        <p>Net {receipt.data.receipt.net}; tax {receipt.data.receipt.tax}; total {receipt.data.receipt.gross} {receipt.data.receipt.currencyCode}</p>
        <p>Received {receipt.data.receipt.receivedCash}; change {receipt.data.receipt.change}</p>
        <p>{receipt.data.receipt.businessDate} · {receipt.data.receipt.postedAt} · {receipt.data.receipt.timezone}</p><p>Receipt digest: {receipt.data.digest}</p>
      </article><button onClick={() => { commands.acknowledge(); setCash(''); setConfirmed(false); setSelectedItem(null); setVariant(''); setPickerRevision(value => value + 1); void session.refetch() }}>Start next sale</button></>}
    </section>}
  </section>
}
