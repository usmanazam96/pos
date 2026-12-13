import { FormEvent, useEffect, useRef, useState } from 'react'
import { z } from 'zod'
import { Link } from 'react-router-dom'
import { BrowserContext } from '../../api/browserSession'
import { CurrentAccess } from '../../api/currentAccess'
import { PricingApiError, PriceSchedule, PriceScheduleInput, RuleInput, RuleRevision, SavedEvaluation, pricingApi } from '../../api/pricing'
import { SavedSimulationLookup } from './SavedSimulationLookup'
import { PriceScheduleBrowser, ScheduleRefreshRequest } from './PriceScheduleBrowser'
import { scheduleBrowserText } from '../../locales/en/scheduleBrowser'
import { PricingPreviewBreakdown } from './PricingPreviewBreakdown'
import { previewBreakdownText } from '../../locales/en/previewBreakdown'
import { RuleRevisionHistory } from './RuleRevisionHistory'
import { PricingRuleBrowser } from './PricingRuleBrowser'
import { ruleEditorText } from '../../locales/en/ruleEditor'
import { simulationEditorText } from '../../locales/en/simulationEditor'
import { schedulePeriod, ScheduleTimeMode } from './schedulePeriod'
import { validSimulationId, validSimulationQuantity } from './simulationValidation'
import { validRuleValue, validRuleMinimum, validRulePriority, ruleReferenceValidation } from './ruleValidation'
import { validSchedulePrice, validScheduleReference } from './scheduleValidation'

interface Props {
  context: BrowserContext
  access: CurrentAccess
  onSignOut: () => void
  signOutPending: boolean
  signOutFailed: boolean
}

type PendingCommand =
  | { kind: 'rule'; key: string; body: RuleInput }
  | { kind: 'revision'; key: string; id: string; revision: number; body: RuleInput }
  | { kind: 'schedule'; key: string; body: PriceScheduleInput; editorFingerprint: string }
  | { kind: 'evaluation'; key: string; body: Parameters<typeof pricingApi.evaluate>[1]; editorFingerprint: string }

const newKey = () => globalThis.crypto?.randomUUID?.() ?? `${Date.now()}-${Math.random()}`

export function PricingWorkspace({ context, access, onSignOut, signOutPending, signOutFailed }: Props) {
  const canRead = access.permissions.includes('pricing.read')
  const canManage = access.permissions.includes('pricing.manage')
  const canSimulate = access.permissions.includes('pricing.simulate') && canRead
  const canReadCatalog = access.permissions.includes('catalog.read')
  const canManageCatalog = access.permissions.includes('catalog.manage')
  const [ruleRefresh, setRuleRefresh] = useState({ scope: '', version: 0 })
  const [ruleHistoryRequest, setRuleHistoryRequest] = useState<{ id: string; sequence: number; scope: string } | null>(null)
  const [editingRule, setEditingRule] = useState<RuleRevision | null>(null)
  const [copiedRule, setCopiedRule] = useState(false)
  const [pending, setPending] = useState<PendingCommand | null>(null)
  const [busy, setBusy] = useState(false)
  const [commandError, setCommandError] = useState('')
  const scheduleScope = JSON.stringify([context.userId, context.businessId, context.activeBranchId, context.authorizationEpoch])
  const [scheduleRefreshRequest, setScheduleRefreshRequest] = useState<(ScheduleRefreshRequest & { scope: string }) | null>(null)
  const [savedSchedule, setSavedSchedule] = useState<{ id: string; scope: string } | null>(null)
  const [preview, setPreview] = useState<SavedEvaluation | null>(null)
  const [previewScope, setPreviewScope] = useState('')
  const [previewReadState, setPreviewReadState] = useState<'idle' | 'loading' | 'failed'>('idle')
  const [online, setOnline] = useState(() => navigator.onLine)
  const currentScope = useRef(scheduleScope); currentScope.current = scheduleScope
  const previewController = useRef<AbortController | null>(null)
  useEffect(() => {
    currentScope.current = scheduleScope
    setPreview(null); setPreviewScope(''); setPreviewReadState('idle')
    return () => { previewController.current?.abort(); if (currentScope.current === scheduleScope) currentScope.current = '' }
  }, [scheduleScope])
  useEffect(() => {
    const update = () => { setOnline(navigator.onLine); if (!navigator.onLine) { previewController.current?.abort(); setPreviewReadState('failed') } }
    window.addEventListener('online', update); window.addEventListener('offline', update)
    return () => { window.removeEventListener('online', update); window.removeEventListener('offline', update) }
  }, [])
  const [ruleName, setRuleName] = useState('')
  const [ruleType, setRuleType] = useState<RuleInput['type']>('PERCENTAGE')
  const [ruleValue, setRuleValue] = useState('10')
  const [ruleEnabled, setRuleEnabled] = useState(true)
  const [priority, setPriority] = useState('100')
  const [stackingGroup, setStackingGroup] = useState('')
  const [minimumQuantity, setMinimumQuantity] = useState('0')
  const [includedVariants, setIncludedVariants] = useState('')
  const [excludedVariants, setExcludedVariants] = useState('')
  const [ruleValidationAttempted, setRuleValidationAttempted] = useState(false)
  const ruleReferences = ruleReferenceValidation(includedVariants, excludedVariants)
  const ruleErrors = { value: !validRuleValue(ruleValue, ruleType), minimum: !validRuleMinimum(minimumQuantity),
    priority: !validRulePriority(priority), included: !ruleReferences.included, excluded: !ruleReferences.excluded }
  const ruleInputValid = !Object.values(ruleErrors).some(Boolean)
  const ruleForm = useRef<HTMLFormElement>(null)
  useEffect(() => {
    if (ruleValidationAttempted && !ruleInputValid) ruleForm.current?.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus()
  }, [ruleValidationAttempted, ruleInputValid])
  const ruleFingerprint = JSON.stringify([ruleName, ruleType, ruleValue, ruleEnabled, priority, stackingGroup,
    minimumQuantity, includedVariants, excludedVariants])
  const [ruleBaseline, setRuleBaseline] = useState(() => JSON.stringify(['', 'PERCENTAGE', '10', true, '100', '', '0', '', '']))
  const ruleDirty = ruleFingerprint !== ruleBaseline
  const ruleNameInput = useRef<HTMLInputElement>(null)
  const resetRuleEditor = () => {
    setRuleValidationAttempted(false)
    setCopiedRule(false)
    setEditingRule(null); setRuleName(''); setRuleType('PERCENTAGE'); setRuleValue('10'); setRuleEnabled(true)
    setPriority('100'); setStackingGroup(''); setMinimumQuantity('0'); setIncludedVariants(''); setExcludedVariants('')
    setRuleBaseline(JSON.stringify(['', 'PERCENTAGE', '10', true, '100', '', '0', '', '']))
  }
  const mayReplaceRule = () => !busy && pending == null && (!ruleDirty || window.confirm(ruleEditorText.discard))
  const loadRuleFields = (rule: RuleRevision, copy: boolean) => {
    if (!canManage || !navigator.onLine || !mayReplaceRule()) { ruleNameInput.current?.focus(); return }
    setEditingRule(copy ? null : rule); setCopiedRule(copy)
    setRuleValidationAttempted(false)
    setRuleName(rule.name); setRuleType(rule.type); setRuleValue(rule.value); setRuleEnabled(copy ? false : rule.enabled)
    setPriority(String(rule.priority)); setStackingGroup(rule.stackingGroup ?? ''); setMinimumQuantity(rule.minimumQuantity)
    setIncludedVariants(rule.includedVariantIds.join(', ')); setExcludedVariants(rule.excludedVariantIds.join(', '))
    setRuleBaseline(copy ? JSON.stringify(['', 'PERCENTAGE', '10', true, '100', '', '0', '', ''])
      : JSON.stringify([rule.name, rule.type, rule.value, rule.enabled, String(rule.priority), rule.stackingGroup ?? '',
        rule.minimumQuantity, rule.includedVariantIds.join(', '), rule.excludedVariantIds.join(', ')]))
    ruleNameInput.current?.focus()
  }
  useEffect(() => {
    if (!canManage || !ruleDirty) return
    const preventUnload = (event: BeforeUnloadEvent) => { event.preventDefault(); event.returnValue = '' }
    window.addEventListener('beforeunload', preventUnload)
    return () => window.removeEventListener('beforeunload', preventUnload)
  }, [canManage, ruleDirty])
  const [priceVariantId, setPriceVariantId] = useState('')
  const [priceUnitId, setPriceUnitId] = useState('')
  const [priceValue, setPriceValue] = useState('')
  const [priceFrom, setPriceFrom] = useState('')
  const [priceUntil, setPriceUntil] = useState('')
  const [priceTimeMode, setPriceTimeMode] = useState<ScheduleTimeMode>('LOCAL')
  const [pricePeriodAttempted, setPricePeriodAttempted] = useState(false)
  const [priceValidationAttempted, setPriceValidationAttempted] = useState(false)
  const priceInputErrors = { variant: !validScheduleReference(priceVariantId), unit: !validScheduleReference(priceUnitId),
    price: !validSchedulePrice(priceValue) }
  const priceInputsValid = !Object.values(priceInputErrors).some(Boolean)
  const priceForm = useRef<HTMLFormElement>(null)
  useEffect(() => {
    if (priceValidationAttempted && !priceInputsValid) priceForm.current?.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus()
  }, [priceValidationAttempted, priceInputsValid])
  const pricePeriod = schedulePeriod(priceFrom, priceUntil, priceTimeMode)
  const pricePeriodError = pricePeriodAttempted && !pricePeriod.valid
  const [priceTaxInclusive, setPriceTaxInclusive] = useState(false)
  const [defaultPriceSchedule, setDefaultPriceSchedule] = useState(false)
  const priceFingerprint = JSON.stringify([priceVariantId, priceUnitId, priceValue, priceFrom, priceUntil, priceTaxInclusive, defaultPriceSchedule, priceTimeMode])
  const [priceBaseline, setPriceBaseline] = useState(priceFingerprint)
  const priceDirty = priceFingerprint !== priceBaseline
  const priceVariantInput = useRef<HTMLInputElement>(null)
  const useScheduleForNew = (schedule: PriceSchedule) => {
    if (!canManageCatalog || busy || pending != null || !navigator.onLine) return
    if (schedule.branchId !== null && schedule.branchId.toLowerCase() !== context.activeBranchId?.toLowerCase()) return
    if (priceDirty && !window.confirm(scheduleBrowserText.confirmCopy)) { priceVariantInput.current?.focus(); return }
    setPriceVariantId(schedule.variantId); setPriceUnitId(schedule.unitId); setPriceValue(schedule.unitPrice)
    setPriceTaxInclusive(schedule.taxInclusive); setDefaultPriceSchedule(schedule.branchId === null)
    setPriceFrom(''); setPriceUntil(''); setPriceTimeMode('LOCAL'); setPricePeriodAttempted(false); setPriceValidationAttempted(false); priceVariantInput.current?.focus()
  }
  const clearScheduleForm = () => {
    if (busy || pending != null || !canManageCatalog) return
    if (priceDirty && !window.confirm(scheduleBrowserText.confirmClear)) { priceVariantInput.current?.focus(); return }
    setPriceVariantId(''); setPriceUnitId(''); setPriceValue(''); setPriceFrom(''); setPriceUntil('')
    setPriceTaxInclusive(false); setDefaultPriceSchedule(false)
    setPriceTimeMode('LOCAL')
    setPricePeriodAttempted(false)
    setPriceValidationAttempted(false)
    setPriceBaseline(JSON.stringify(['', '', '', '', '', false, false, 'LOCAL']))
    priceVariantInput.current?.focus()
  }
  useEffect(() => {
    if (!canManageCatalog || (!priceDirty && pending?.kind !== 'schedule')) return
    const preventUnload = (event: BeforeUnloadEvent) => { event.preventDefault(); event.returnValue = '' }
    window.addEventListener('beforeunload', preventUnload)
    return () => window.removeEventListener('beforeunload', preventUnload)
  }, [canManageCatalog, priceDirty, pending])
  const [simulationLines, setSimulationLines] = useState(() => [
    { lineId: newKey(), variantId: '', unitId: '', quantity: '1' },
  ])
  const [sourceId, setSourceId] = useState<string>(newKey)
  const [removedSimulationLines, setRemovedSimulationLines] = useState<{ line: (typeof simulationLines)[number]; index: number }[]>([])
  useEffect(() => { setRemovedSimulationLines([]) }, [scheduleScope])
  const emptySimulationLines = simulationLines.filter(line => line.variantId === '' && line.unitId === '' && line.quantity === '1').length
  const [simulationTimeMode, setSimulationTimeMode] = useState('NOW')
  const [simulationTimestamp, setSimulationTimestamp] = useState('')
  const [invalidSimulationTime, setInvalidSimulationTime] = useState(false)
  const [simulationValidationAttempted, setSimulationValidationAttempted] = useState(false)
  const simulationInputValid = validSimulationId(sourceId) && simulationLines.every(line =>
    validSimulationId(line.variantId) && validSimulationId(line.unitId) && validSimulationQuantity(line.quantity))
  const simulationFingerprint = JSON.stringify([sourceId, simulationLines, simulationTimeMode, simulationTimestamp])
  const [simulationBaseline, setSimulationBaseline] = useState(simulationFingerprint)
  const simulationDirty = simulationFingerprint !== simulationBaseline
  useEffect(() => {
    if (!canSimulate || (!simulationDirty && pending?.kind !== 'evaluation')) return
    const preventUnload = (event: BeforeUnloadEvent) => { event.preventDefault(); event.returnValue = '' }
    window.addEventListener('beforeunload', preventUnload)
    return () => window.removeEventListener('beforeunload', preventUnload)
  }, [canSimulate, simulationDirty, pending])
  const mayLeaveWorkspace = () => {
    if (busy || pending != null) return false
    return !(canManage && ruleDirty || canSimulate && simulationDirty || canManageCatalog && priceDirty) || window.confirm(simulationEditorText.leave)
  }
  const simulationForm = useRef<HTMLFormElement>(null)
  useEffect(() => {
    if (simulationValidationAttempted && !simulationInputValid)
      simulationForm.current?.querySelector<HTMLInputElement>('[aria-invalid="true"]')?.focus()
  }, [simulationValidationAttempted, simulationInputValid])
  const [focusSimulationLine, setFocusSimulationLine] = useState<string | null>(null)
  const addScheduleToBasket = (schedule: PriceSchedule) => {
    if (!canSimulate || !canReadCatalog || busy || pending != null || !navigator.onLine || !context.activeBranchId || simulationLines.length >= 100) return
    if (schedule.branchId !== null && schedule.branchId.toLowerCase() !== context.activeBranchId.toLowerCase()) return
    const lineId = newKey()
    setSimulationLines(lines => lines.length >= 100 ? lines : [...lines,
      { lineId, variantId: schedule.variantId, unitId: schedule.unitId, quantity: '1' }])
    setFocusSimulationLine(lineId)
  }
  useEffect(() => {
    if (!focusSimulationLine) return
    const field = simulationForm.current?.querySelector<HTMLInputElement>(`[data-simulation-line="${focusSimulationLine}"]`)
    field?.focus(); setFocusSimulationLine(null)
  }, [focusSimulationLine, simulationLines])
  const duplicateSimulationLine = (lineId: string) => {
    if (busy || pending != null || !canSimulate) return
    const copiedId = newKey()
    setSimulationLines(lines => {
      if (lines.length >= 100) return lines
      const index = lines.findIndex(line => line.lineId === lineId)
      if (index < 0) return lines
      return [...lines.slice(0, index + 1), { ...lines[index], lineId: copiedId }, ...lines.slice(index + 1)]
    })
    setFocusSimulationLine(copiedId)
  }
  const moveSimulationLine = (lineId: string, direction: -1 | 1) => {
    if (busy || pending != null || !canSimulate) return
    setSimulationLines(lines => {
      const index = lines.findIndex(line => line.lineId === lineId)
      const destination = index + direction
      if (index < 0 || destination < 0 || destination >= lines.length) return lines
      const reordered = [...lines]
      const moved = reordered.splice(index, 1)[0]
      reordered.splice(destination, 0, moved)
      return reordered
    })
    setFocusSimulationLine(lineId)
  }
  const startNewBasket = () => {
    if (busy || pending != null || !canSimulate || !window.confirm(simulationEditorText.confirmNew)) return
    previewController.current?.abort()
    const lineId = newKey()
    const freshLines = [{ lineId, variantId: '', unitId: '', quantity: '1' }]
    const freshSource = newKey()
    setSimulationLines(freshLines)
    setSourceId(freshSource); setSimulationTimeMode('NOW'); setSimulationTimestamp(''); setInvalidSimulationTime(false)
    setSimulationValidationAttempted(false)
    setRemovedSimulationLines([])
    setSimulationBaseline(JSON.stringify([freshSource, freshLines, 'NOW', '']))
    setPreview(null); setPreviewScope(''); setPreviewReadState('idle'); setFocusSimulationLine(lineId)
  }
  const removeSimulationLines = (ids: string[]) => {
    if (busy || pending != null || !canSimulate) return
    const removed = simulationLines.map((line, index) => ({ line, index })).filter(item => ids.includes(item.line.lineId))
    if (!removed.length || removed.length >= simulationLines.length) return
    const remaining = simulationLines.filter(line => !ids.includes(line.lineId))
    setRemovedSimulationLines(removed); setSimulationLines(remaining)
    setFocusSimulationLine(remaining[Math.min(removed[0].index, remaining.length - 1)].lineId)
  }
  const undoSimulationRemoval = () => {
    if (busy || pending != null || !canSimulate || simulationLines.length + removedSimulationLines.length > 100 || !removedSimulationLines.length) return
    const restored = [...simulationLines]
    for (const item of removedSimulationLines) restored.splice(Math.min(item.index, restored.length), 0, item.line)
    setSimulationLines(restored); setFocusSimulationLine(removedSimulationLines[0].line.lineId); setRemovedSimulationLines([])
  }

  const execute = async (command: PendingCommand) => {
    if (command.kind === 'schedule') setSavedSchedule(null)
    if (command.kind === 'evaluation') { previewController.current?.abort(); setPreview(null); setPreviewReadState('idle') }
    setPending(command)
    setBusy(true)
    setCommandError('')
    try {
      if (command.kind === 'rule') {
        await pricingApi.createRule(context, command.body, command.key)
        setRuleRefresh(previous => ({ scope: scheduleScope, version: previous.version + 1 }))
        if (currentScope.current === scheduleScope) resetRuleEditor()
      } else if (command.kind === 'revision') {
        await pricingApi.reviseRule(context, command.id, command.body, command.revision, command.key)
        setRuleRefresh(previous => ({ scope: scheduleScope, version: previous.version + 1 }))
        if (currentScope.current === scheduleScope) resetRuleEditor()
      } else if (command.kind === 'schedule') {
        const saved = await pricingApi.createSchedule(context, command.body, command.key)
        setSavedSchedule({ id: saved.id, scope: scheduleScope })
        setScheduleRefreshRequest(previous => ({ variantId: command.body.variantId, token: (previous?.token ?? 0) + 1, scope: scheduleScope }))
        if (currentScope.current === scheduleScope) setPriceBaseline(command.editorFingerprint)
      } else {
        const saved = await pricingApi.evaluate(context, command.body, command.key)
        if (saved.branchId !== context.activeBranchId) throw new PricingApiError('INVALID_PRICING_RESPONSE', true)
        if (currentScope.current === scheduleScope) {
          setPreview(saved); setPreviewScope(scheduleScope); setPreviewReadState('idle'); setSimulationBaseline(command.editorFingerprint)
        }
      }
      setPending(null)
    } catch (error) {
      const apiError = error instanceof PricingApiError ? error : new PricingApiError('PRICING_UNAVAILABLE', true)
      setCommandError(apiError.code)
      if (!apiError.retryable) setPending(null)
    } finally { setBusy(false) }
  }

  const recoverPreview = async () => {
    if (!preview || previewScope !== scheduleScope || !online || !navigator.onLine) return
    previewController.current?.abort()
    const controller = new AbortController(); previewController.current = controller
    setPreviewReadState('loading')
    try {
      const saved = await pricingApi.evaluation(preview.id, controller.signal)
      if (controller.signal.aborted || currentScope.current !== scheduleScope) return
      if (saved.branchId !== context.activeBranchId) throw new PricingApiError('INVALID_PRICING_RESPONSE', false)
      setPreview(saved); setPreviewReadState('idle')
    } catch {
      if (!controller.signal.aborted && currentScope.current === scheduleScope) setPreviewReadState('failed')
    } finally { if (previewController.current === controller) previewController.current = null }
  }
  const visiblePreview = online && previewScope === scheduleScope && preview?.branchId === context.activeBranchId ? preview : null

  const submitRule = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (busy || pending != null || !canManage || !navigator.onLine) return
    setRuleValidationAttempted(true)
    if (!ruleInputValid) { ruleForm.current?.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus(); return }
    const body: RuleInput = {
      name: ruleName,
      type: ruleType,
      value: ruleValue,
      priority: Number(priority),
      stackingGroup: stackingGroup.trim() || null,
      minimumQuantity,
      includedVariantIds: splitIds(includedVariants),
      excludedVariantIds: splitIds(excludedVariants),
      enabled: ruleEnabled,
    }
    if (editingRule) {
      void execute({ kind: 'revision', key: newKey(), id: editingRule.id, revision: editingRule.revision, body })
    } else {
      void execute({ kind: 'rule', key: newKey(), body })
    }
  }

  const submitSchedule = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (busy || pending != null || !canManageCatalog || !navigator.onLine) return
    if (!defaultPriceSchedule && !context.activeBranchId) {
      setCommandError('ACTIVE_BRANCH_REQUIRED')
      return
    }
    setPricePeriodAttempted(true)
    if (!pricePeriod.valid || !pricePeriod.validFrom) return
    setPriceValidationAttempted(true)
    if (!priceInputsValid) { priceForm.current?.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus(); return }
    const body: PriceScheduleInput = {
      variantId: priceVariantId.trim(),
      unitId: priceUnitId.trim(),
      branchId: defaultPriceSchedule ? null : context.activeBranchId!,
      unitPrice: priceValue,
      taxInclusive: priceTaxInclusive,
      validFrom: pricePeriod.validFrom,
      validUntil: pricePeriod.validUntil,
    }
    void execute({ kind: 'schedule', key: newKey(), body, editorFingerprint: priceFingerprint })
  }

  const submitSimulation = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (busy || pending != null || !canSimulate || !navigator.onLine) return
    const parsedTime = z.iso.datetime({ offset: true }).safeParse(simulationTimestamp.trim())
    if (simulationTimeMode === 'SPECIFIED' && !parsedTime.success) { setInvalidSimulationTime(true); return }
    setInvalidSimulationTime(false)
    setSimulationValidationAttempted(true)
    if (!simulationInputValid) {
      simulationForm.current?.querySelector<HTMLInputElement>('[aria-invalid="true"]')?.focus()
      return
    }
    const businessTime = simulationTimeMode === 'SPECIFIED' && parsedTime.success
      ? new Date(parsedTime.data).toISOString() : new Date().toISOString()
    const body: Parameters<typeof pricingApi.evaluate>[1] = {
      sourceType: 'RETAIL_SIMULATION',
      sourceId: sourceId.trim(),
      sourceVersion: 0,
      basis: 'RETAIL_SIMULATION',
      businessTime,
      lines: simulationLines.map(line => ({ ...line, variantId: line.variantId.trim(), unitId: line.unitId.trim() })),
    }
    void execute({ kind: 'evaluation', key: newKey(), body, editorFingerprint: simulationFingerprint })
  }

  const updateSimulationLine = (index: number, field: 'variantId' | 'unitId' | 'quantity', value: string) => {
    setSimulationLines(lines => lines.map((line, lineIndex) =>
      lineIndex === index ? { ...line, [field]: value } : line))
  }

  return (
    <section className="catalog-workspace" aria-labelledby="pricing-title">
      <header className="catalog-header">
        <div>
          <p className="eyebrow">POS · ADMINISTRATION</p>
          <h1 id="pricing-title">Pricing and promotion drafts</h1>
          <p>Business <code>{context.businessId}</code> · Branch <code>{context.activeBranchId ?? 'not selected'}</code></p>
        </div>
        <div className="catalog-header-actions">
          <Link to="/app/catalog" onClick={event => { if (!mayLeaveWorkspace()) event.preventDefault() }}>Catalog workspace</Link>
          <Link to="/app/sign-in" onClick={event => { if (!mayLeaveWorkspace()) event.preventDefault() }}>Access and session</Link>
          <button type="button" onClick={() => { if (mayLeaveWorkspace()) onSignOut() }} disabled={signOutPending || busy || pending != null}>
            {signOutPending ? 'Signing out…' : 'Sign out'}
          </button>
        </div>
      </header>
      <p className="catalog-notice">
        Previews are advisory only. They do not reserve promotions, calculate tax, authorize sale, or post checkout.
      </p>
      {signOutFailed && <p role="alert">Sign-out could not be completed. The session remains protected.</p>}
      {commandError && <p role="alert">The command reported <code>{commandError}</code>.</p>}
      {pending && <section className="catalog-command-banner" role="alert">
        <h2>Command outcome unknown</h2>
        <p>Retry with the same command identity to recover the original result.</p>
        <button type="button" disabled={busy} onClick={() => void execute(pending)}>
          {busy ? 'Retrying…' : 'Retry same command'}
        </button>
      </section>}

      {!canRead && !canManage && !canSimulate && !canReadCatalog && !canManageCatalog ? <p role="status">Your current access does not include a pricing capability.</p> : <>
        {canRead && <>
          <PricingRuleBrowser context={context} canManage={canManage} commandBusy={busy || pending != null}
            refreshVersion={ruleRefresh.scope === scheduleScope ? ruleRefresh.version : 0} key={`rules:${scheduleScope}`}
            onRevise={rule => loadRuleFields(rule, false)} onCopy={rule => loadRuleFields(rule, true)}
            onHistory={id => setRuleHistoryRequest(previous => ({ id, sequence: (previous?.sequence ?? 0) + 1, scope: scheduleScope }))} />
          {ruleHistoryRequest?.scope === scheduleScope && <RuleRevisionHistory context={context} ruleId={ruleHistoryRequest.id}
            key={`${scheduleScope}:${ruleHistoryRequest.id}:${ruleHistoryRequest.sequence}`} />}
        </>}

        {canManage && <section aria-labelledby="pricing-rule-create-title">
          <h2 id="pricing-rule-create-title">{editingRule ? `Revise ${editingRule.name}` : 'Create a draft rule'}</h2>
          {ruleDirty && <p role="status">{ruleEditorText.dirty}</p>}
          {copiedRule && <p>{ruleEditorText.copyNotice}</p>}
          {(busy || pending != null) && <p>{ruleEditorText.locked}</p>}
          <form ref={ruleForm} onSubmit={submitRule}>
            <fieldset disabled={busy || pending != null}>
            {ruleValidationAttempted && !ruleInputValid && <p role="alert">{ruleEditorText.invalid}</p>}
            <label>Rule name<input ref={ruleNameInput} required maxLength={120} value={ruleName} onChange={event => setRuleName(event.target.value)} /></label>
            <label>Discount type<select value={ruleType} onChange={event => setRuleType(event.target.value as RuleInput['type'])}>
              <option value="PERCENTAGE">Percentage</option><option value="FIXED_PER_UNIT">Fixed per unit</option>
            </select></label>
            <label>Value<input required inputMode="decimal" value={ruleValue} aria-invalid={ruleValidationAttempted && ruleErrors.value}
              aria-describedby={ruleValidationAttempted && ruleErrors.value ? 'rule-value-error' : undefined} onChange={event => setRuleValue(event.target.value)} /></label>
            {ruleValidationAttempted && ruleErrors.value && <p id="rule-value-error">{ruleEditorText.valueError}</p>}
            <label>Priority<input required type="number" min="0" max="1000" value={priority} aria-invalid={ruleValidationAttempted && ruleErrors.priority}
              aria-describedby={ruleValidationAttempted && ruleErrors.priority ? 'rule-priority-error' : undefined} onChange={event => setPriority(event.target.value)} /></label>
            {ruleValidationAttempted && ruleErrors.priority && <p id="rule-priority-error">{ruleEditorText.priorityError}</p>}
            <label>Stacking group (optional)<input value={stackingGroup} onChange={event => setStackingGroup(event.target.value)} /></label>
            <label>Minimum quantity<input required inputMode="decimal" value={minimumQuantity} aria-invalid={ruleValidationAttempted && ruleErrors.minimum}
              aria-describedby={ruleValidationAttempted && ruleErrors.minimum ? 'rule-minimum-error' : undefined} onChange={event => setMinimumQuantity(event.target.value)} /></label>
            {ruleValidationAttempted && ruleErrors.minimum && <p id="rule-minimum-error">{ruleEditorText.minimumError}</p>}
            <label>Included variant IDs (comma separated; empty means all)<textarea value={includedVariants} aria-invalid={ruleValidationAttempted && ruleErrors.included}
              aria-describedby={ruleValidationAttempted && ruleErrors.included ? 'rule-included-error' : undefined} onChange={event => setIncludedVariants(event.target.value)} /></label>
            {ruleValidationAttempted && ruleErrors.included && <p id="rule-included-error">{ruleEditorText.referencesError}</p>}
            <label>Excluded variant IDs (comma separated)<textarea value={excludedVariants} aria-invalid={ruleValidationAttempted && ruleErrors.excluded}
              aria-describedby={ruleValidationAttempted && ruleErrors.excluded ? 'rule-excluded-error' : undefined} onChange={event => setExcludedVariants(event.target.value)} /></label>
            {ruleValidationAttempted && ruleErrors.excluded && <p id="rule-excluded-error">{ruleEditorText.referencesError}</p>}
            <label><input type="checkbox" checked={ruleEnabled} onChange={event => setRuleEnabled(event.target.checked)} /> Enabled for simulation</label>
            <button type="submit" disabled={busy || pending != null}>{editingRule ? 'Save new revision' : 'Save draft rule'}</button>
            {!editingRule && <button type="button" onClick={() => {
              if (mayReplaceRule()) resetRuleEditor()
              ruleNameInput.current?.focus()
            }}>{ruleEditorText.clear}</button>}
            {editingRule && <button type="button" disabled={busy || pending != null} onClick={() => {
              if (mayReplaceRule()) resetRuleEditor()
              ruleNameInput.current?.focus()
            }}>Cancel revision</button>}
            </fieldset>
          </form>
        </section>}

        {canManageCatalog && <section aria-labelledby="catalog-price-title">
          <h2 id="catalog-price-title">Add catalog price schedule</h2>
          <p>Prices are attached to a catalog variant and unit; this screen does not make a draft product sale-eligible.</p>
          <p>{scheduleBrowserText.clearNotice}</p>
          {priceDirty && <p role="status">{scheduleBrowserText.dirty}</p>}
          {(busy || pending != null) && <p>{scheduleBrowserText.locked}</p>}
          {savedSchedule?.scope === scheduleScope && <p role="status">{scheduleBrowserText.saved} {scheduleBrowserText.savedId}: <bdi dir="ltr">{savedSchedule.id}</bdi>. {scheduleBrowserText.separateRead}</p>}
          <form ref={priceForm} onSubmit={submitSchedule}>
            <fieldset disabled={busy || pending != null}>
            <legend>{scheduleBrowserText.inputs}</legend>
            {priceValidationAttempted && !priceInputsValid && <p role="alert">{scheduleBrowserText.inputError}</p>}
            <label>Variant ID<input ref={priceVariantInput} required value={priceVariantId} aria-invalid={priceValidationAttempted && priceInputErrors.variant}
              aria-describedby={priceValidationAttempted && priceInputErrors.variant ? 'schedule-variant-input-error' : undefined} onChange={event => setPriceVariantId(event.target.value)} /></label>
            {priceValidationAttempted && priceInputErrors.variant && <p id="schedule-variant-input-error">{scheduleBrowserText.referenceError}</p>}
            <label>Unit ID<input required value={priceUnitId} aria-invalid={priceValidationAttempted && priceInputErrors.unit}
              aria-describedby={priceValidationAttempted && priceInputErrors.unit ? 'schedule-unit-input-error' : undefined} onChange={event => setPriceUnitId(event.target.value)} /></label>
            {priceValidationAttempted && priceInputErrors.unit && <p id="schedule-unit-input-error">{scheduleBrowserText.referenceError}</p>}
            <label>Unit price<input required inputMode="decimal" value={priceValue} aria-invalid={priceValidationAttempted && priceInputErrors.price}
              aria-describedby={priceValidationAttempted && priceInputErrors.price ? 'schedule-price-input-error' : undefined} onChange={event => setPriceValue(event.target.value)} /></label>
            {priceValidationAttempted && priceInputErrors.price && <p id="schedule-price-input-error">{scheduleBrowserText.priceError}</p>}
            <label>{scheduleBrowserText.timeMode}<select value={priceTimeMode} onChange={event => setPriceTimeMode(event.target.value as ScheduleTimeMode)}>
              <option value="LOCAL">{scheduleBrowserText.localTime}</option><option value="UTC">UTC</option>
            </select></label>
            <p id="schedule-period-help">{scheduleBrowserText.timezone}: <bdi dir="ltr">{priceTimeMode === 'UTC' ? 'UTC' : Intl.DateTimeFormat().resolvedOptions().timeZone}</bdi>. {scheduleBrowserText.periodNotice}</p>
            <label>Valid from<input required type="datetime-local" value={priceFrom} aria-invalid={pricePeriodError}
              aria-describedby={pricePeriodError ? 'schedule-period-help schedule-period-error' : 'schedule-period-help'}
              onChange={event => setPriceFrom(event.target.value)} /></label>
            <label>Valid until (optional)<input type="datetime-local" value={priceUntil} aria-invalid={pricePeriodError}
              aria-describedby={pricePeriodError ? 'schedule-period-help schedule-period-error' : 'schedule-period-help'}
              onChange={event => setPriceUntil(event.target.value)} /></label>
            {pricePeriodError && <p id="schedule-period-error" role="alert">{scheduleBrowserText.periodError}</p>}
            {pricePeriod.valid && <dl>
              <dt>{scheduleBrowserText.utcFrom}</dt><dd><time dateTime={pricePeriod.validFrom!}>{pricePeriod.validFrom}</time></dd>
              <dt>{scheduleBrowserText.utcUntil}</dt><dd>{pricePeriod.validUntil ? <time dateTime={pricePeriod.validUntil}>{pricePeriod.validUntil}</time> : scheduleBrowserText.openEnded}</dd>
            </dl>}
            <label><input type="checkbox" checked={priceTaxInclusive} onChange={event => setPriceTaxInclusive(event.target.checked)} /> Price is tax inclusive</label>
            <label><input type="checkbox" checked={defaultPriceSchedule} onChange={event => setDefaultPriceSchedule(event.target.checked)} /> Default schedule for all authorized branches</label>
            <button type="submit" disabled={busy || pending != null}>Save schedule</button>
            <button type="button" onClick={clearScheduleForm}>{scheduleBrowserText.clearForm}</button>
            </fieldset>
          </form>
        </section>}

        {canReadCatalog && <PriceScheduleBrowser context={context} refreshRequest={scheduleRefreshRequest?.scope === scheduleScope ? scheduleRefreshRequest : null}
          onUseForNew={canManageCatalog ? useScheduleForNew : undefined} commandBusy={busy || pending != null}
          onAddToBasket={canSimulate ? addScheduleToBasket : undefined} basketDisabled={simulationLines.length >= 100}
          key={scheduleScope} />}

        {canRead && context.activeBranchId && <SavedSimulationLookup
          key={[context.userId, context.businessId, context.activeBranchId, context.authorizationEpoch].join(':')}
          context={context} canInspectPrices={canReadCatalog} />}

        {canSimulate && <section aria-labelledby="pricing-simulation-title">
          <h2 id="pricing-simulation-title">Simulate a retail basket</h2>
          {simulationDirty && <p role="status">{simulationEditorText.dirty}</p>}
          <p>{simulationEditorText.duplicateNotice}</p>
          <p>{simulationEditorText.newNotice}</p>
          <form ref={simulationForm} onSubmit={submitSimulation}>
            <fieldset disabled={busy || pending != null}>
            <legend>Simulation inputs</legend>
            <button type="button" onClick={startNewBasket}>{simulationEditorText.newBasket}</button>
            <label>{simulationEditorText.timeMode}<select value={simulationTimeMode} onChange={event => {
              setSimulationTimeMode(event.target.value); setInvalidSimulationTime(false)
            }}><option value="NOW">{simulationEditorText.now}</option><option value="SPECIFIED">{simulationEditorText.specified}</option></select></label>
            {simulationTimeMode === 'SPECIFIED' && <>
              <label>{simulationEditorText.timestamp}<input required value={simulationTimestamp} dir="ltr"
                aria-invalid={invalidSimulationTime} aria-describedby={invalidSimulationTime ? 'simulation-time-help simulation-time-error' : 'simulation-time-help'}
                onChange={event => { setSimulationTimestamp(event.target.value); setInvalidSimulationTime(false) }} /></label>
              <p id="simulation-time-help">{simulationEditorText.timeHelp}</p>
              {invalidSimulationTime && <p id="simulation-time-error" role="alert">{simulationEditorText.invalidTime}</p>}
            </>}
            {simulationValidationAttempted && !simulationInputValid && <p role="alert">{simulationEditorText.invalidBasket}</p>}
            <label>Simulation source ID<input required value={sourceId}
              aria-invalid={simulationValidationAttempted && !validSimulationId(sourceId)}
              aria-describedby={simulationValidationAttempted && !validSimulationId(sourceId) ? 'simulation-source-error' : undefined}
              onChange={event => setSourceId(event.target.value)} /></label>
            {simulationValidationAttempted && !validSimulationId(sourceId) && <p id="simulation-source-error">{simulationEditorText.invalidId}</p>}
            {simulationLines.map((line, index) => <fieldset key={line.lineId}>
              <legend>Basket line {index + 1}</legend>
              <label>Variant ID<input data-simulation-line={line.lineId} required value={line.variantId}
                aria-invalid={simulationValidationAttempted && !validSimulationId(line.variantId)}
                aria-describedby={simulationValidationAttempted && !validSimulationId(line.variantId) ? `simulation-variant-${line.lineId}` : undefined}
                onChange={event => updateSimulationLine(index, 'variantId', event.target.value)} /></label>
              {simulationValidationAttempted && !validSimulationId(line.variantId) && <p id={`simulation-variant-${line.lineId}`}>{simulationEditorText.invalidId}</p>}
              <label>Unit ID<input required value={line.unitId}
                aria-invalid={simulationValidationAttempted && !validSimulationId(line.unitId)}
                aria-describedby={simulationValidationAttempted && !validSimulationId(line.unitId) ? `simulation-unit-${line.lineId}` : undefined}
                onChange={event => updateSimulationLine(index, 'unitId', event.target.value)} /></label>
              {simulationValidationAttempted && !validSimulationId(line.unitId) && <p id={`simulation-unit-${line.lineId}`}>{simulationEditorText.invalidId}</p>}
              <label>Quantity<input required inputMode="decimal" value={line.quantity}
                aria-invalid={simulationValidationAttempted && !validSimulationQuantity(line.quantity)}
                aria-describedby={simulationValidationAttempted && !validSimulationQuantity(line.quantity) ? `simulation-quantity-${line.lineId}` : undefined}
                onChange={event => updateSimulationLine(index, 'quantity', event.target.value)} /></label>
              {simulationValidationAttempted && !validSimulationQuantity(line.quantity) && <p id={`simulation-quantity-${line.lineId}`}>{simulationEditorText.invalidQuantity}</p>}
              <button type="button" disabled={simulationLines.length >= 100} onClick={() => duplicateSimulationLine(line.lineId)}>{simulationEditorText.duplicate}</button>
              <button type="button" disabled={index === 0} onClick={() => moveSimulationLine(line.lineId, -1)}>{simulationEditorText.moveUp}</button>
              <button type="button" disabled={index === simulationLines.length - 1} onClick={() => moveSimulationLine(line.lineId, 1)}>{simulationEditorText.moveDown}</button>
              {simulationLines.length > 1 && <button type="button" onClick={() => removeSimulationLines([line.lineId])}>Remove line</button>}
            </fieldset>)}
            <button type="button" disabled={simulationLines.length >= 100} onClick={() => setSimulationLines(lines => [
              ...lines, { lineId: newKey(), variantId: '', unitId: '', quantity: '1' },
            ])}>Add basket line</button>
            <button type="button" disabled={emptySimulationLines === 0 || simulationLines.length === 1} onClick={() => {
              const empty = simulationLines.filter(line => line.variantId === '' && line.unitId === '' && line.quantity === '1')
              removeSimulationLines(empty.slice(0, Math.min(empty.length, simulationLines.length - 1)).map(line => line.lineId))
            }}>{simulationEditorText.removeEmpty}</button>
            <button type="button" disabled={removedSimulationLines.length === 0 || simulationLines.length + removedSimulationLines.length > 100}
              onClick={undoSimulationRemoval}>{simulationEditorText.undoRemoval}</button>
            <p>{simulationEditorText.removalNotice}</p>
            <button type="submit" disabled={busy || pending != null}>Save advisory preview</button>
            </fieldset>
          </form>
          {visiblePreview && previewReadState === 'loading' && <p role="status">{previewBreakdownText.recovering}</p>}
          {visiblePreview && previewReadState === 'failed' && <div role="alert"><p>{previewBreakdownText.failed}</p>
            <button type="button" onClick={() => { void recoverPreview() }}>{previewBreakdownText.recover}</button></div>}
          {visiblePreview && previewReadState === 'idle' && <article aria-label="Saved pricing preview">
            {simulationDirty && <p role="status">{simulationEditorText.changed}</p>}
            <p>{simulationEditorText.recordedTime}: <time dateTime={visiblePreview.businessTime}>{visiblePreview.businessTime}</time></p>
            <p>Snapshot <code>{visiblePreview.id}</code> · digest <code>{visiblePreview.digest}</code></p>
            <p>Subtotal {visiblePreview.evaluation.subtotal} · discount {visiblePreview.evaluation.discountTotal} · discounted subtotal {visiblePreview.evaluation.discountedSubtotal}</p>
            <p>{visiblePreview.authority}</p>
            <PricingPreviewBreakdown key={visiblePreview.id} preview={visiblePreview} scheduleContext={canReadCatalog ? context : undefined} />
            <button type="button" onClick={() => { void recoverPreview() }}>{previewBreakdownText.recover}</button>
          </article>}
        </section>}
      </>}
    </section>
  )
}

function splitIds(value: string) {
  return value.split(',').map(item => item.trim()).filter(Boolean)
}
