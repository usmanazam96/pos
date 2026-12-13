import { useRef, useState } from 'react'
import { ReceiptArtifact } from '../../api/hardware'

const escape = (value: string | number) => String(value).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]!)
/** Fixed manual sheet template. Every displayed fact comes from the protected frozen artifact. */
export function receiptHtml(a: ReceiptArtifact): string {
  const r = a.receipt
  const line = (label: string, value: string) => `<p>${escape(label)} <bdi>${escape(value)}</bdi></p>`
  return `<!doctype html><html><head><meta charset="utf-8"><meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'"><title>${escape(r.number)} — ${escape(a.copyLabel)}</title><style>@page{size:A4;margin:15mm}body{font-family:system-ui,sans-serif;color:#000;background:#fff;line-height:1.5;margin:1em;overflow-wrap:anywhere}p{margin:.5em 0}bdi{unicode-bidi:isolate}h1{font-size:1.4em}h2{font-size:1.2em}article{max-width:100%}</style></head><body><article><h1>${escape(a.copyLabel)}</h1><h2 dir="auto">${escape(r.issuer.businessName)}</h2>
${line('Branch', r.issuer.branchName)}${line('Register', r.issuer.registerCode + ' / ' + r.issuer.registerName)}${line('Receipt', r.number)}${line('Invoice', r.invoiceId)}${line('Operator', r.operatorId)}${line('Date', r.businessDate + ' / ' + r.postedAt + ' / ' + r.timezone)}
${line('Item', r.item.productName)}${line('Product SKU', r.item.productSku)}${line('Variant SKU', r.item.variantSku)}${line('Quantity', r.quantity + ' ' + r.item.unitCode + ' / ' + r.item.unitName)}${line('Unit price', r.unitPrice + ' ' + r.currencyCode)}${line('Net', r.net)}${line('Tax', r.tax)}${line('Total', r.gross + ' ' + r.currencyCode)}${line('Cash received', r.receivedCash)}${line('Change', r.change)}${line('Tax treatment', r.taxMode + ' / ' + r.taxBasis + ' / ' + r.ratePercent + '% / ' + r.rounding)}${line('Policy', r.policyId + ' / revision ' + r.policyVersion)}${line('Receipt digest', a.receiptDigest)}${line('Print job', a.jobId)}${line('Original job', a.originalJobId ?? a.jobId)}<p>Manual browser output. Physical delivery remains uncertain.</p></article></body></html>`
}

export function ReceiptPreview({ artifact, scope }: { artifact: ReceiptArtifact; scope: string }) {
  const frame = useRef<HTMLIFrameElement>(null)
  const [ready, setReady] = useState(false)
  const key = `pos.hardware.dialog.v1:${scope}:${artifact.jobId}`
  const [used, setUsed] = useState(() => { try { return sessionStorage.getItem(key) !== null } catch { return true } })
  const [error, setError] = useState('')
  function print() {
    if (!ready || used || !navigator.onLine || !frame.current?.contentWindow) return
    try {
      // Save before invoking the OS dialog. Never retry this job automatically after reload/failure.
      if (sessionStorage.getItem(key) !== null) { setUsed(true); return }
      sessionStorage.setItem(key, 'possibly-opened')
      if (sessionStorage.getItem(key) !== 'possibly-opened') throw new Error('storage')
      setUsed(true)
    } catch { setError('PRINT_ATTEMPT_STORAGE_UNAVAILABLE'); return }
    try { frame.current.contentWindow.focus(); frame.current.contentWindow.print() }
    catch { setError('PRINT_DIALOG_UNAVAILABLE_DELIVERY_UNCERTAIN') }
  }
  return <section aria-label="Manual receipt preview"><h2>{artifact.copyLabel} — manual receipt</h2>
    <p>Use A4, actual size, one copy, and disable browser headers/footers. Review the whole receipt before opening the dialog. This layout is uncommissioned; paper output and Urdu shaping require physical acceptance.</p>
    <iframe ref={frame} title="Frozen print receipt" sandbox="allow-same-origin allow-modals" srcDoc={receiptHtml(artifact)} onLoad={() => setReady(true)} style={{ width: '100%', height: '34rem' }} />
    {error && <p role="alert">{error}</p>}
    {used && <p role="status">This tab has recorded a possible dialog attempt. Delivery remains uncertain. Request an explicit numbered copy if another output is needed.</p>}
    <button disabled={!ready || used} onClick={print}>Open print dialog once</button>
  </section>
}
