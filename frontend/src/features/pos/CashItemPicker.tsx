import { useEffect, useRef, useState } from 'react'
import { BrowserContext } from '../../api/browserSession'
import { CashItem, cashItemsApi } from '../../api/cashItems'

export function CashItemPicker({ context, disabled, barcodeAllowed, onSelect }: { context: BrowserContext; disabled: boolean; barcodeAllowed: boolean; onSelect: (item: CashItem | null) => void }) {
  const [mode, setMode] = useState<'SKU' | 'EAN_13' | 'UPC_A'>('SKU')
  const [text, setText] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [item, setItem] = useState<CashItem | null>(null)
  const generation = useRef(0)
  const pending = useRef<AbortController | null>(null)
  const changed = () => { generation.current++; pending.current?.abort(); setBusy(false); setItem(null); setError(''); onSelect(null) }
  useEffect(() => () => { generation.current++; pending.current?.abort() }, [])
  useEffect(() => { if (disabled) { generation.current++; pending.current?.abort(); setBusy(false) } }, [disabled])
  async function resolve() {
    if (disabled || busy || (mode !== 'SKU' && !barcodeAllowed)) return
    changed(); const request = ++generation.current; const controller = new AbortController(); pending.current = controller; setBusy(true)
    try {
      const result = await cashItemsApi.resolve(context, mode === 'SKU' ? { sku: text } : { rawValue: text, symbology: mode }, controller.signal)
      if (request !== generation.current) return
      setItem(result); onSelect(result)
    } catch (failure) {
      if (request !== generation.current) return
      setError(failure instanceof Error && /^[A-Z0-9_]{1,100}$/.test(failure.message) ? failure.message : 'CASH_ITEM_READ_UNAVAILABLE')
    } finally { if (request === generation.current) setBusy(false) }
  }
  return <fieldset disabled={disabled}><legend>Identify active item</legend>
    <p>Resolve an exact SKU or scanned retail barcode. Each lookup replaces the selection; repeated scans never add quantity or post a sale.</p>
    <label>Identifier type<select value={mode} onChange={event => { changed(); setMode(event.target.value as typeof mode) }}>
      <option value="SKU">SKU</option><option value="EAN_13" disabled={!barcodeAllowed}>EAN-13</option><option value="UPC_A" disabled={!barcodeAllowed}>UPC-A</option>
    </select></label>
    <label>SKU or barcode<input value={text} autoComplete="off" onChange={event => { changed(); setText(event.target.value) }} onKeyDown={event => { if (event.key === 'Enter') { event.preventDefault(); if (!event.repeat) void resolve() } }} /></label>
    <button type="button" disabled={busy || !text.trim() || (mode !== 'SKU' && !barcodeAllowed)} onClick={() => void resolve()}>Resolve item</button>
    {busy && <p role="status">Resolving active identity...</p>}
    {error && <p role="alert">{error}. No item selected.</p>}
    {item && <p>Selected SKU {item.sku}; variant {item.variantId}; base unit {item.baseUnitId}; {item.identifierKind} {item.canonicalIdentity}. Identity checked {item.asOf}; valid until {item.validUntil}. Preparation rechecks trading authority.</p>}
  </fieldset>
}
