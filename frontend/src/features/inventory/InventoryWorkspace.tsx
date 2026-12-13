import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { BrowserContext } from '../../api/browserSession'
import { CurrentAccess } from '../../api/currentAccess'
import { OpeningDetail, inventoryApi } from '../../api/inventory'
import { inventoryText as text } from '../../locales/en/inventory'
import { InventoryForm } from './InventoryForm'
import { InventoryFacts, InventoryRead } from './InventoryRead'
import { openingSchemas } from './openingSchemas'
import { InventoryCommands, inventoryScope } from './useInventoryCommands'

export function InventoryWorkspace({ context, access, commands, onSignOut, signOutPending, signOutFailed }: {
  context: BrowserContext; access: CurrentAccess; commands: InventoryCommands; onSignOut: () => void;
  signOutPending: boolean; signOutFailed: boolean
}) {
  const [online, setOnline] = useState(navigator.onLine)
  useEffect(() => {
    const update = () => setOnline(navigator.onLine)
    window.addEventListener('online', update); window.addEventListener('offline', update)
    return () => { window.removeEventListener('online', update); window.removeEventListener('offline', update) }
  }, [])
  const has = (...codes: string[]) => codes.every(code => access.permissions.includes(code))
  const usable = ['inventory.read', 'inventory.locations.manage', 'inventory.adjust.post', 'inventory.adjust.approve',
    'inventory.adjust.policy.manage', 'settings.read', 'settings.regional.manage'].some(code => has(code))
  const locked = commands.busy || !!commands.pending || !online || signOutPending
  const scope = `${inventoryScope(context)}:${JSON.stringify([...access.permissions].sort())}`
  if (!usable) return <section><h1>{text.title}</h1><p role="alert">{text.denied}</p><Link to="/app/sign-in">{text.signIn}</Link></section>
  const readSource = has('inventory.read', 'inventory.cost.read')
  const reviewed = (detail: OpeningDetail, reload: () => void) => <>
    <InventoryFacts rows={[
      [text.lookup, detail.source.id], [text.status, detail.status], [text.revision, detail.version],
      [text.fields.locationId, detail.source.locationId], [text.fields.variantId, detail.source.catalog.variantId],
      [text.fields.baseQuantity, detail.source.baseQuantity], [text.fields.totalCostPkr, detail.source.totalCostPkr],
      [text.unit, detail.source.catalog.baseUnitId], [text.factor, '1'], [text.fields.evidenceReference, detail.source.evidenceReference],
      [text.catalogRevision, detail.source.catalog.productVersion], [text.unitRevision, detail.source.catalog.unitVersion], [text.trackingRevision, detail.source.catalog.trackingVersion],
      [text.fields.reason, detail.source.reason], [text.proposer, detail.source.proposerId],
      [text.timezone, detail.source.timezone], [text.captureDate, detail.source.businessDate],
      ...(detail.approval ? [[text.approver, detail.approval.approverId], [text.fields.reason, detail.approval.reason]] as [string, string][] : []),
      ...(detail.posting ? [[text.posting, detail.posting.id], [text.postedBy, detail.posting.actorId], [text.postedAt, detail.posting.postedAt]] as [string, string][] : []),
    ]} />
    <button type="button" disabled={locked} onClick={() => { commands.clearError(); reload() }}>{text.refresh}</button>
    {detail.status === 'AWAITING_APPROVAL' && (detail.source.proposerId.toLowerCase() === context.userId.toLowerCase()
      ? <p>{text.selfReview}</p> : has('inventory.adjust.approve', 'inventory.cost.read') && <InventoryForm key={`${detail.source.id}:approve:${detail.version}`}
        title={text.approve} fields={['reason']} schema={openingSchemas.approve} disabled={locked || !!commands.error}
        submitLabel={text.approve} onSubmit={body => commands.submit({ operation: 'approve', sourceId: detail.source.id, version: 0, body })} />)}
    {detail.status === 'APPROVED_PENDING_POSTING' && (detail.approval?.approverId.toLowerCase() !== context.userId.toLowerCase()
      ? <p>{text.otherReviewer}</p> : has('inventory.adjust.post', 'inventory.adjust.approve', 'inventory.cost.read') && <InventoryForm key={`${detail.source.id}:post:${detail.version}`}
        title={text.post} fields={['reason']} schema={openingSchemas.post} disabled={locked || !!commands.error}
        submitLabel={text.post} onSubmit={body => commands.submit({ operation: 'post', sourceId: detail.source.id, version: 1, body })} />)}
  </>
  return <div className="inventory-workspace" key={scope}>
    <header><h1>{text.title}</h1><p>{text.branch}: <code>{context.activeBranchId}</code></p><p>{text.boundary}</p>
      <nav aria-label={text.navigation}>
        {!locked && <><Link to="/app/catalog">{text.catalog}</Link> <Link to="/app/sign-in">{text.signIn}</Link></>}
        <button type="button" disabled={locked} onClick={onSignOut}>{text.signOut}</button>
      </nav>
    </header>
    {!online && <p role="alert">{text.offline}</p>}
    {signOutFailed && <p role="alert">{text.signOutFailed}</p>}
    {commands.busy && <p role="status">{text.busy}</p>}
    {commands.pending?.uncertain && <section aria-label={text.unknown} role="alert">
      <p>{text.unknown}</p><p>{text.retained}</p><p>{text.commandKey}: <code>{commands.pending.key}</code></p>
      <button type="button" disabled={!online || commands.busy || !canRetry(access, commands.pending.intent.operation)} onClick={commands.replay}>{text.retryOriginal}</button>
    </section>}
    {commands.error && <p role="alert">{commands.error === 'SECURE_COMMAND_ID_REQUIRED' ? text.noSecureKey : text.failed} <code>{commands.error}</code></p>}
    {commands.receipt && <section aria-label={text.receipt} role="status">
      <h2>{text.receipt}</h2><InventoryFacts rows={[[text.receiptId, commands.receipt.id], [text.status, commands.receipt.status],
        [text.revision, commands.receipt.version], ...(commands.receipt.movementId ? [[text.movement, commands.receipt.movementId]] as [string, string][] : []),
        ...(commands.receipt.costEventId ? [[text.costEvent, commands.receipt.costEventId]] as [string, string][] : [])]} />
      {(commands.receipt.operation === 'propose' || commands.receipt.operation === 'approve' || commands.receipt.operation === 'post') && <p>{text.sourceIdHelp}</p>}
    </section>}
    <section aria-label={text.setup}><h2>{text.setup}</h2><p>{text.immutable}</p>
      {has('settings.regional.manage') && <InventoryForm title={text.region} fields={['timezone', 'reason']} schema={openingSchemas.region} disabled={locked}
        onSubmit={body => commands.submit({ operation: 'region', body })} />}
      {has('inventory.locations.manage') && <InventoryForm title={text.locations} fields={['code', 'name', 'type', 'reason']} schema={openingSchemas.location} disabled={locked}
        onSubmit={body => commands.submit({ operation: 'location', body })} />}
      {has('inventory.adjust.policy.manage') && <><p>{text.ceiling}</p><InventoryForm title={text.policy} fields={['maximumBranchValuePkr', 'reason']}
        schema={openingSchemas.policy} disabled={locked} onSubmit={body => commands.submit({ operation: 'policy', body })} /></>}
      {has('settings.read') && <InventoryRead title={text.regionRead} scope={scope} disabled={locked} online={online} load={(_, signal) => inventoryApi.region(context, signal)}>
        {value => <InventoryFacts rows={[[text.fields.timezone, value.timezone], [text.fields.reason, value.reason]]} />}</InventoryRead>}
      {has('inventory.read') && <InventoryRead title={text.locationRead} scope={scope} disabled={locked} online={online} load={(_, signal) => inventoryApi.locations(context, signal)}>
        {values => values.length === 0 ? <p>{text.empty}</p> : <ul>{values.map(value => <li key={value.id}>
          <strong>{value.code}: {value.name}</strong> — {text.types[value.type]} <code>{value.id}</code></li>)}</ul>}</InventoryRead>}
      {has('inventory.adjust.policy.manage', 'inventory.cost.read') && <InventoryRead title={text.policyRead} scope={scope} disabled={locked} online={online}
        load={(_, signal) => inventoryApi.policy(context, signal)}>{value => <InventoryFacts rows={[[text.fields.maximumBranchValuePkr, value.maximumBranchValuePkr], [text.fields.reason, value.reason]]} />}</InventoryRead>}
    </section>
    {has('inventory.adjust.post') && <section aria-label={text.source}><h2>{text.source}</h2><p>{text.sourceHelp}</p>
      <InventoryForm title={text.source} fields={['locationId', 'variantId', 'baseQuantity', 'totalCostPkr', 'evidenceReference', 'reason']}
        schema={openingSchemas.propose} disabled={locked} onSubmit={body => commands.submit({ operation: 'propose', body })} />
    </section>}
    {readSource && <section aria-label={text.review}><h2>{text.review}</h2><p>{text.reviewHelp}</p>
      <InventoryRead title={text.loadSource} fields={[{ name: 'id', label: text.lookup }]} scope={scope} disabled={locked} online={online}
        load={(values, signal) => inventoryApi.source(context, values.id, signal)}>{reviewed}</InventoryRead>
    </section>}
    {has('inventory.read') && <section aria-label={text.quantities}><h2>{text.quantities}</h2><p>{text.quantitiesHelp}</p>
      <InventoryRead title={text.balanceRead} fields={[{ name: 'locationId', label: text.fields.locationId }, { name: 'variantId', label: text.fields.variantId }]}
        scope={scope} disabled={locked} online={online} load={(values, signal) => inventoryApi.balance(context, values.locationId, values.variantId, signal)}>
        {value => <InventoryFacts rows={[[text.fields.locationId, value.locationId], [text.fields.variantId, value.variantId], [text.unit, value.baseUnitId], [text.quantity, value.onHand], [text.revision, value.version]]} />}</InventoryRead>
      {has('inventory.cost.read') && <InventoryRead title={text.valuationRead} fields={[{ name: 'variantId', label: text.fields.variantId }]}
        scope={scope} disabled={locked} online={online} load={(values, signal) => inventoryApi.valuation(context, values.variantId, signal)}>
        {value => <><InventoryFacts rows={[[text.fields.variantId, value.variantId], [text.owned, value.ownedQuantity], [text.value, value.carryingValuePkr],
          [text.average, value.averageBaseCostPkr], [text.residual, value.averageResidualPkr], [text.revision, value.version]]} /><p>{text.averageHelp}</p></>}</InventoryRead>}
      {has('inventory.history.read') && <InventoryRead title={text.movementRead} fields={[{ name: 'id', label: text.movement }]}
        scope={scope} disabled={locked} online={online} load={(values, signal) => inventoryApi.movement(context, values.id, signal)}>
        {value => <InventoryFacts rows={[[text.movement, value.id], [text.lookup, value.sourceId], [text.fields.locationId, value.locationId], [text.fields.variantId, value.variantId],
          [text.fields.baseQuantity, value.baseQuantity], [text.unit, value.baseUnitId], [text.factor, value.baseFactor], [text.timezone, value.timezone],
          [text.movementDate, value.businessDate], [text.postedBy, value.actorId], [text.postedAt, value.occurredAt], [text.fields.reason, value.reason]]} />}</InventoryRead>}
    </section>}
  </div>
}

function canRetry(access: CurrentAccess, operation: string) {
  const codes: Record<string, string[]> = { region: ['settings.regional.manage'], location: ['inventory.locations.manage'],
    policy: ['inventory.adjust.policy.manage'], propose: ['inventory.adjust.post'],
    approve: ['inventory.adjust.approve', 'inventory.cost.read'], post: ['inventory.adjust.post', 'inventory.adjust.approve', 'inventory.cost.read'] }
  return (codes[operation] ?? []).every(code => access.permissions.includes(code))
}
