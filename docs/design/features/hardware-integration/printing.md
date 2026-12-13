# Printer profiles, paper sizes and document rendering

Installed bounded owner: [device profile and independent commissioning-evidence review](../../contracts/device-profile-reviews.md). This records operator evidence for fixed manual presets; runtime bindings, operator commissioning UI and physical acceptance remain separate. See status for actual verification.

[Hardware backend](README.md) · [Hardware requirements](../../../features/hardware-integration/README.md) · [Hardware frontend](../../frontend/features/hardware-integration/README.md) · [Barcode backend](../barcode-system/README.md)

## Decision and compatibility boundary

Support configurable print sizes across thermal receipt, office laser/inkjet, dot-matrix continuous-form and barcode/label printer families. “All printer types” means an extensible driver/adapter and media-profile design, not a guarantee that every model, command language or connection works. Publish a tested matrix of OS, driver/adapter version, model, transport, media, DPI, language/rendering and supported features. Untested devices remain unverified until commissioning succeeds; unsupported devices offer an authorized PDF/manual-print alternative where appropriate.

The browser SPA remains the cashier UI. Browser printing needs an operator dialog and cannot reliably select a printer, suppress the dialog, control a cutter or prove physical output. Direct/silent printing requires the paired, least-privilege local bridge with explicit administrative configuration. It never requires a second native POS business application.

## Media and output profiles

| Printer/media family | Initial profile options | Rendering and limitations |
| --- | --- | --- |
| Thermal receipt rolls | 58 mm, 80 mm; custom supported roll widths such as 76 mm | Variable receipt length; actual printable width comes from measured driver/device capability, not nominal roll width. ESC/POS only for tested compatible models, otherwise driver/raster output. |
| Laser / inkjet office printer | A4 210 × 297 mm; A5 148 × 210 mm; Letter 215.9 × 279.4 mm; Legal 215.9 × 355.6 mm | Paginated PDF/driver output, portrait or landscape where supported; margins, trays and duplex follow capabilities. |
| Dot-matrix / continuous forms | Custom width and form length, including merchant-supplied preprinted or multipart stationery | Tested OS driver or allowlisted model-specific adapter; pitch, perforation alignment and physical copy handling need sample calibration. No universal ESC/P promise. |
| Direct thermal / thermal transfer labels | Configurable label dimensions, e.g. 40 × 30 mm, 50 × 25 mm, 100 × 150 mm | Gap/black-mark/continuous sensing, orientation, density and calibration; tested ZPL/TSPL/EPL or driver/raster adapter only where supported. |
| Office label sheets | A4/Letter plus label grid | Rows, columns, gaps, margins and unused starting position; retain barcode quiet zones at actual size. |
| PDF / manual fallback | Same approved document and media profile | Preserve dimensions and fonts; download/print authorization applies. Export is not evidence of a physically printed receipt. |

Configuration supports invoices/receipts, returns, purchase orders, goods-receipt documents, customer/supplier statements, reports, payslips and labels where their owning modules permit output. Paper-format choice never expands access to payroll, prices or compliance data.

## Profile model and ownership

- Hardware owns immutable revisions of `hw_print_profile`: tenant, branch scope, name, media kind, width/height in millimetres (height optional only for roll), printable rectangle, margins, orientation, DPI, renderer/adapter compatibility, character/raster mode, font settings, cutter/feed capabilities, enabled status and optimistic version. Custom dimensions must fit adapter limits.
- Label media additionally records rows/columns, label width/height, horizontal/vertical pitch, gap/mark sensor, offsets and starting cell; dot-matrix records form length, pitch, offsets and preprinted-background alignment. Do not pass arbitrary device commands through profile fields.
- Separate `hw_print_binding` maps authorized branch/till, document type and copy role to device/profile/template revision and explicit fallback policy. Prefer exact till/document binding, then configured branch/document default; otherwise prompt for an authorized compatible target. User preferences cannot override binding permissions or quietly reroute sensitive output.
- Source modules own versioned document content and templates: POS owns receipt facts and alias/disclosure policy, barcode owns label data/layout, and report/HR/purchase owners authorize their respective output. Hardware validates the target and delivers bytes; it never recomputes financial data.
- Jobs pin source type/ID/revision, template/profile revision, target device, renderer version, locale/font version, artifact digest, actor, reason, copy number and delivery channel. Secure generated artifacts with scoped authorization and retention; no public URLs or raw receipt text in diagnostics.
- Extend receipt jobs with these rendering references without changing unique `(tenant_id, sale_id, receipt_version, copy_number)`. Non-sale sources use a separate generic document-job identity, unique by tenant/source type/source ID/source revision/copy number; do not weaken sale-job deduplication through nullable sale IDs.
- Barcode `PrinterDispatchService` delegates delivery to hardware through one port and one dispatch identity. Barcode retains the label job; hardware retains the physical attempt. No simultaneous barcode-owned and hardware-owned device send. Logical printer IDs must map to the authorized hardware device and profile before activation.

## Layout and rendering rules

1. Resolve the immutable source and policy-approved fields; never reconstruct a reprint from current catalog names/prices. Fetch applicable fiscal references only through the verified fiscal contract; mandatory invoice identity cannot be hidden by layout or alias settings.
2. Validate media, printable area, margins, font coverage, required columns/fields, minimum readable text and barcode/QR quiet zones against target capability. Use decimal millimetres and a documented renderer-specific conversion to device dots. Reject impossible layouts instead of silently cropping or shrinking them.
3. Reflow receipts for narrow paper: wrap long English/Urdu item names, move metadata below the item, right-align quantities/amounts with bidi isolation and show selling unit/price basis. Preserve discounts, tax, totals, tender/change, required lot/expiry data and disclosures. Never truncate amounts or statutory information.
4. Paginate sheet documents with repeated column headers, page numbers and controlled row splitting; avoid orphaned totals/signatures and repeat only labelled continuation summaries, not another invoice total. Long rolls must respect printer/buffer limits using tested chunking/feed, not truncate the document.
5. Shape Urdu with approved fonts and bidi-aware rendering. Raw printer code pages alone do not guarantee joined Urdu glyphs; use tested raster/driver/PDF output when necessary. Never send raw UTF-8 as though all ESC/POS printers understand it.
6. Generate physical output and preview from the same frozen source/template/profile. Preview shows dimensions, printable boundary, pagination, copy label and clipping errors. Template publishing requires representative preview and test-page approval; templates use safe fields/layouts, not executable JavaScript or arbitrary HTML/commands.
7. Browser/PDF instructions specify actual size/100%, correct paper, margins and disabling browser headers/footers. CSS print rules help but cannot force every driver setting. Label dimensions and scan readability must be measured on paper.
8. A layout migration to another paper size preserves original facts and records the new profile/template revision as an explicit copy; never silently modify an already queued job. Default physical copy count is one. Each additional requested copy is identifiable; do not combine untracked driver copies with server copy jobs. Multipart stationery's physical layers are a configured exception, not additional financial documents.

## Operator workflow and frontend additions

Proposed `/app/b/:branchId/hardware/print-profiles` offers profile list, Clone, Edit, Preview, Test and Activate with version-conflict handling. Editor groups Device/media, Dimensions/margins, Content/template, Language, Label/form calibration and Copy/delivery policy. Hide unavailable cutter/duplex/tray controls with explanations instead of sending unsupported commands.

Commissioning: select device and compatible adapter → choose preset/custom media → enter measured printable area → preview English/Urdu long names, kg/packs, taxes, totals and QR/barcodes → print a clearly nonfinancial calibration page → measure alignment/scan labels → record operator, device/driver/profile revisions and outcome → activate bindings. A failed or stale capability test prevents claiming the combination is verified.

Cashiers see the chosen device, size/profile, copy status and job state in receipt preview; changing the target is permission-checked and explicit. Permit an authorized fallback to another compatible printer or download after failed/uncertain delivery review. Do not broadcast receipts to all available printers, automatically reroute an uncertain job or trigger a drawer pulse on test/reprint/PDF output.

## Backend contract additions and recovery

These are documented contract additions, not implemented endpoints. Concrete schemas below use `/api/v1/hardware` ownership, verified tenant/branch scope, `If-Match` for edits and both `Operation-Id` and `Idempotency-Key` for commands under [operation recovery](../../contracts/operation-recovery.md). Errors include `UNSUPPORTED_MEDIA`, `LAYOUT_OVERFLOW`, `FONT_UNSUPPORTED`, `PROFILE_VERSION_CONFLICT` and `DEVICE_PROFILE_MISMATCH`, with safe field-level corrections.

The extended print-job and source-discovery reads below expose pinned profile/template/device, channel, copy number and delivery evidence. Reprint requests name `acknowledgeUncertainDelivery` explicitly. User/browser code cannot choose arbitrary source snapshots, sign commands or acknowledge bridge execution; acknowledging uncertainty is an operator risk decision, not evidence that the original printed or failed.

Existing direct-print job states remain authoritative. An adapter acknowledgement states its evidence level (bridge accepted, OS spooled or device reported), not guaranteed paper in a customer's hand. Browser/manual exports report generated/downloaded or operator-reported outcome separately; closing a print dialog must never be mapped to device `ACKNOWLEDGED`. Unknown physical output remains uncertain, and an explicit reprint is a copy, not a new sale. An unavailable printer never rolls back a committed payment or stock movement.

Bridge commands bind device, profile revision and artifact digest under the existing signature/expiry rules. Printer ports/paths and adapter languages are allowlisted; artifacts are size-bounded and sensitive spool data is encrypted/restricted with retention cleanup. Revocation is checked before download/dispatch; once a document is physically printed or downloaded it cannot be remotely erased.

## Concrete HTTP contracts

All paths below start `/api/v1`. List reads use the scoped `Page<T>` envelope and permissions in [counter reads](../../contracts/counter-reads.md#hardware-integration). Admin configuration rights do not imply permission to read/print a source document. Cashiers can discover approved profiles/bindings for their till but cannot edit them. Every artifact/source/job read checks the owning document permission and current scope. Editable detail returns ETag; versioned mutations require `If-Match` (428 absent, 412 stale). Every side-effecting POST/PUT carries the durable operation and idempotency headers. The preview endpoint below persists its preview/artifact identity and therefore uses those headers, despite having no financial or device side effect; no GET creates print work.

| Method/path | Request / response |
| --- | --- |
| `GET /hardware/print-capabilities` | branchId, deviceId?, cursor → `Page<PrintCapability>` |
| `GET /hardware/print-profiles`; `GET /hardware/print-profiles/{id}` | branchId, mediaKind?, status?, cursor / revision? → `Page<PrintProfile>` / `PrintProfile` with ETag |
| `POST /hardware/print-profiles` | `ProfileInput` → 201 `{id,revision:1,status:DRAFT,version}` |
| `PUT /hardware/print-profiles/{id}` | `ProfileInput` plus reason; If-Match → 200 `{id,revision,status:DRAFT,version}`; append immutable revision, never change queued jobs |
| `POST /hardware/print-profiles/{id}/previews` | `{profileRevision,deviceId,templateId,templateRevision,source?:{sourceType,sourceId,sourceRevision},sampleSet?:EN_UR_CALIBRATION,locale}` → `{previewId,artifactId,contentHash,profileRevision,templateRevision,capabilityRevision,pages:[{number,widthMm,heightMm}],warnings:[{code,field?}],valid,expiresAt}` |
| `POST /hardware/print-profiles/{id}/tests` | `{profileRevision,deviceId,previewId,previewHash}` → 202 `{testId,commandId,state:QUEUED,version}`; nonfinancial calibration only |
| `GET /hardware/print-tests/{id}` | `{testId,deviceId,profileId,profileRevision,adapterVersion,capabilityRevision,state,commandId,evidenceLevel?,operatorResult?,safeError?,version}` |
| `POST /hardware/print-tests/{id}/observations` | If-Match; `{outcome:PASS\|FAIL\|UNCERTAIN,alignmentVerified,barcodeReadable,reason,acknowledgeUncertainDelivery?}` → `{testId,state,observationId,observedBy,observedAt,version}`; records observation, never bridge ACK |
| `GET /hardware/print-bindings`; `GET /hardware/print-bindings/{id}` | branchId, tillId?, documentType?, copyRole?, cursor → `Page<PrintBinding>` / `PrintBinding` with ETag |
| `POST /hardware/print-bindings`; `PUT /hardware/print-bindings/{id}` | `BindingInput`, reason; PUT requires If-Match → `{id,status:DRAFT,version}` |
| `POST /hardware/print-bindings/{id}/activate` | If-Match; `{profileRevision,templateRevision,testId,observationId,expectedCapabilityRevision,reason}` → `{id,status:ACTIVE,activatedAt,version}` |
| `GET /hardware/print-profiles/{id}/history`; `GET /hardware/print-bindings/{id}/history` | cursor → `Page<HistoryEntry>`; masked configuration audit |
| `GET /hardware/document-print-jobs` | branchId, sourceType, sourceId, sourceRevision, copyNumber? → `DocumentPrintDiscovery` below |
| `GET /hardware/print-jobs`; `GET /hardware/print-jobs/{id}` | scoped filters from counter registry / ID → `Page<PrintJob>` / `PrintJob` with ETag |
| `GET /hardware/print-jobs/{id}/attempts` | cursor → `Page<PrintAttempt>` |
| `POST /hardware/print-jobs/{id}/reprints` | If-Match; `{reason,targetDeviceId,profileId?,profileRevision?,templateId?,templateRevision?,acknowledgeUncertainDelivery:boolean,observedOriginalJobVersion}` → 202 `{jobId,copyNumber,state,sourceType,sourceId,sourceRevision,operationId}` |
| `GET /hardware/print-artifacts/{id}` | Protected streamed content with safe content type, Content-Disposition, content digest and `Cache-Control: no-store`; checks document/preview authorization, purpose and expiry on every fetch |

DTO schemas (dimensions, margins and offsets are decimal strings in millimetres):

- `PrintCapability = {deviceId,model,adapterVersion,capabilityRevision,mediaKinds,minWidthMm,maxWidthMm,minHeightMm?,maxHeightMm?,dpiOptions,renderers,languages,features:{cutter,duplex,trays},verificationState,verifiedAt?}`. No secret transport addresses or arbitrary printer commands.
- `ProfileInput = {branchId,name,mediaKind,widthMm,heightMm?,printableRect:{xMm,yMm,widthMm,heightMm?},margins:{topMm,rightMm,bottomMm,leftMm},orientation,dpi,renderer,adapterFamily,fontSetRevision,characterMode,feedMm,cutterMode,label?:{rows,columns,widthMm,heightMm,pitchXMm,pitchYMm,sensor,offsetXMm,offsetYMm,startCell},form?:{lengthMm,pitch,offsetXMm,offsetYMm},enabled}`. Height may be absent only for roll media. `PrintProfile` is `ProfileInput` plus `{id,revision,status:DRAFT|VERIFIED|RETIRED,version,createdAt,updatedAt}`. Draft edits append revisions; verification is per device/adapter/profile combination, not a universal profile guarantee.
- `BindingInput = {branchId,tillId?,documentType,copyRole,deviceId,profileId,profileRevision,templateId,templateRevision,fallbackPolicy:NONE|PROMPT_AUTHORIZED_DEVICE|AUTHORIZED_PDF}`. `PrintBinding` adds `{id,status:DRAFT|ACTIVE|INACTIVE,version,activatedAt?,testId?,observationId?}`. Unique active exact till/document/copy role wins over authorized branch default; serialize activation to prevent conflicting defaults. Template ID/revision must be approved by its source owner.
- Test state is `QUEUED|RUNNING|DELIVERED|FAILED|DELIVERY_UNCERTAIN|VERIFIED`. A successful adapter ACK only reaches `DELIVERED`; current physical PASS observation can reach `VERIFIED`. An uncertain test requires explicit `acknowledgeUncertainDelivery:true` and actual inspection; unknown output cannot count as PASS. Any repeat is a separately identified test command after reconciliation, never auto-replay. Activation validates successful preview, measured PASS, permissions and exact current device/adapter/profile/template/capability revisions. Stale calibration (`TEST_STALE`), failed/uncertain observation or mismatch blocks activation.
- `PrintJob = {jobId,branchId,sourceType,sourceId,sourceRevision,saleId?,receiptVersion?,copyNumber,originalJobId?,deviceId,profileId,profileRevision,templateId,templateRevision,rendererVersion,locale,fontSetRevision,channel:BRIDGE|BROWSER_PDF,artifactId?,artifactDigest?,state,attemptCount,lastError?,createdAt,updatedAt,version,operationId?,deliveryEvidence?:{level:BRIDGE_ACCEPTED|OS_SPOOLED|DEVICE_REPORTED,at,commandId},exportStatus?:GENERATED|DOWNLOADED|OPERATOR_REPORTED}`. `saleId/receiptVersion` remain the POS compatibility identity; they map to `sourceType=POS_INVOICE/sourceId/sourceRevision`. State is the existing direct-print state machine, not a financial state. PDF/export status cannot be converted to device ACK.
- `PrintAttempt = {id,jobId,commandId,attemptNumber,startedAt,endedAt?,result,evidenceLevel?,safeError?,uncertain}`. Never return signed command payload/nonce or raw receipt content in diagnostic DTOs.

### Asynchronous document-to-job discovery

`DocumentPrintDiscovery = {sourceType,sourceId,sourceRevision,copyNumber?,state:pending|notRequested|jobs,requestRef?,jobs:[PrintJob],nextCursor?,asOf,retryAfterSeconds?,reasonCode?}`. `sourceType` is an allowlisted owner source (`POS_INVOICE`, `BARCODE_LABEL_JOB`, and other document types only after their owner registers an immutable snapshot/authorization port). `copyNumber=0` is original; positive values identify explicit copies. Omitted copyNumber lists all permitted copies. Authorize source type/ID/revision first; cross-tenant/inaccessible sources return 404, not a revealing pending status. Unknown/unpublished source revisions fail validation rather than rendering current data.

POS commits its invoice and receipt-request outbox fact together, but hardware creates the original job later when its inbox consumes that request. The sale transaction and 201 checkout response never require `jobId`, a renderer or a reachable printer. POS returns immutable invoice ID/receipt revision (plus existing receiptUrl); UI looks up that source after confirmation.

- `pending`: an authoritative source print request exists for the requested copy, but no job is visible yet; jobs is empty and retryAfterSeconds bounds polling. Durable request reference permits recovery after worker delay/restart. A lagging projection cannot claim notRequested; if owner request state cannot be determined, return retryable 503 rather than guess.
- `notRequested`: owner confirms no print request for that source revision/copy; no job and no instruction to repost the sale. Use an authorized owner request workflow where available, not a fabricated original or automatic print command.
- `jobs`: one or more jobs exist; each has an actual delivery state. Discovery of some copies does not claim all pending copies are complete; when a particular copy is needed, query that copy. Paginate with source/copy-bound cursor. Job failure/uncertainty does not turn discovery back into notRequested.

The hardware inbox event ID and original source request identity dedupe atomically with job creation. Preserve unique `(tenant_id,sale_id,receipt_version,copy_number)` for sales, and a separate unique generic source identity for non-sale jobs. Barcode submits one frozen `BARCODE_LABEL_JOB` revision through its delivery port; hardware returns/recovers one dispatch identity. No duplicate barcode-owned device send.

Reprint checks original source/job version, explicit uncertainty acknowledgment and authorized compatible target. `observedOriginalJobVersion` must match the reviewed state; false/missing acknowledgment for `DELIVERY_UNCERTAIN` returns `409 UNCERTAIN_DELIVERY_ACK_REQUIRED`. Allocate the new copy number under the source lock and atomically persist copy job, operation result and outbox. Identical key replay returns that same copy; a copy never pulses the cash drawer. Protected artifacts remain permission-checked after job/profile discovery, and filename/metadata honor customer-safe receipt labels. Expired artifacts return 410; regeneration from immutable source is owner-authorized, never reconstruction from today's catalog.

## Acceptance matrix to implement

- Test 58/80 mm receipts, A4/A5/Letter/Legal, custom continuous forms, label rolls and sheet labels on actual selected devices/drivers; unsupported media gives an actionable error, not clipped output.
- Verify long invoices, mixed Urdu/English, kg/pack decimals, split tenders, negative return values, large amounts, required fiscal disclosures, aliases and monochrome output. Totals match the immutable source on every size.
- Measure custom margins, landscape/portrait, paper pagination, dot-matrix perforation alignment, and scanner readability/quiet zones at each supported label DPI. No auto-shrink that breaks codes or text.
- Change catalog/template/profile after original printing: queued jobs stay pinned; explicit copies retain original facts, record their rendering revision and remain visibly copy-marked.
- Simulate paper-out, partial print, cutter failure, lost acknowledgement, driver crash and bridge restart. No duplicate financial posting, automatic uncertain reprint or drawer opening; fallback requires explicit authorization.
- Deny cross-tenant device/profile/artifact access and cashier template edits. Concurrent profile edits require re-review; inactive/incompatible profiles cannot become a binding.
- Browser dialog cancel/close and PDF download never claim physical delivery. Print-job handoff from POS and barcode produces a single physical dispatch identity, including replay after recovery.

These are design acceptance requirements, not completed device certification or test results.