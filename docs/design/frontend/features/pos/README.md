# POS frontend design

> **Core-first delivery priority (8 December 2026):** C2 cash sale; C3 returns/cash control; C5 credit integration; P1 extra counter convenience. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../../features/pos/README.md) · [Backend](../../../features/pos/README.md)
[Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md)

## Scope and frontend boundary
- Design target: React + strict TypeScript + Vite SPA; React Router routes, TanStack Query server state, React Hook Form + Zod forms, MUI RTL theme and i18next.
- Online-first only: no offline sales, queued payments, cached authorization or client-owned stock ledger.
- All API paths below have `/api/v1`; documented backend designs are contracts, not claims of implemented endpoints.
- Authorized branch comes from `/app/b/:branchId`; tenant comes exclusively from the verified session, never route/body authority.
- Use the documented [browser-session contract](../../../contracts/browser-session.md) for credentialed same-origin HttpOnly Secure cookies, bootstrap and CSRF. No localStorage tokens; documentation does not imply implementation.
- Money, price, quantity, factor, weight and tender inputs remain decimal strings; server previews/posting own arithmetic and rounding, never JavaScript floats.

## Screens, routes and layout
- `/app/b/:branchId/pos` opens the till workspace with branch/register/shift banner and persistent connection status.
- Desktop: search/scan and result panel left, editable cart center, customer/totals/tenders right; safety messages precede decorative markers.
- Mobile: Search, Cart and Payment panels share one cart; sticky total/action bar must not obscure line errors or keyboard focus.
- `/app/b/:branchId/pos/carts/:cartId` is the resumable draft/held view; direct-load uses the scoped cart-detail contract below.
- `/app/b/:branchId/pos/quotes/:quoteId` shows captured offer, validity and Convert action, never a paid receipt.
- `/app/b/:branchId/pos/invoices/:invoiceId` separates customer receipt from authorized internal return/exchange work.
- `/app/b/:branchId/pos/shifts/:shiftId` shows opening float, register/operator and close-count form by tender.
- `/app/b/:branchId/pos/reports` filters business dates, cashier/register/item/category/customer within granted scope.
- Components: `TillContextBanner`, `CatalogPicker`, `ScanInput`, `CartLineEditor`, `CheckoutReview`, `TenderEditor`, `OutcomePanel`, `ReturnAllocationTable`, `ShiftCountForm`.

## Fields and user interactions
- Apply the [shared keyboard preset and configuration](../../keyboard-shortcuts.md): F2 search, F3 customer, F4 quantity, F6 discount review, F7 hold, F8 resume, F9 payment review and F10 receipt panel where tested and conflict-free. Display effective bindings in buttons/help; no shortcut directly captures money or bypasses review.
- Receipt panel shows device, paper size and pinned template/profile from the [printing design](../../../features/hardware-integration/printing.md). Support thermal, sheet and approved custom output without changing posted facts; printer failure offers authorized recovery rather than reposting the invoice.
- Start shift with assigned register and decimal opening float; do not silently create a second active shift.
- Search uses catalog `context=POS`, authorized branch/customer and cursor; keep out-of-stock matches visible with warnings.
- Show name, SKU, matched selling unit, factor, tier, price source, availability timestamp, safety and all marker labels.
- Scan selects the explicit unit/pack; repeated independent scans add units, while retried device events must not duplicate cart additions.
- Line editor captures quantity/unit, permitted discount request, location context and weight source/time/tare when applicable.
- Require actual net weight for variable-weight packages; whole-pack and unit precision validation must not silently round quantities.
- For tracked scans, retain lot/serial qualifiers visibly; no automatic substitution with a different eligible lot.
- Customer picker distinguishes anonymous walk-in, permitted tier and approved on-account portion; credit access is not inferred from customer selection.
- Hold action states “Does not reserve stock or lots”; resume and quote conversion display price/tax/availability changes before acceptance.
- Review shows server extended prices, discounts, line tax, rounding and payable; do not assume a universal GST rate.
- Tender rows include method, amount, electronic reference, cash received and server change; only cash received can produce change.
- Compliance panel must resolve required actions before capture and posting; no supervisor bypass of expiry, recall, quarantine or statutory restrictions.
- Return form selects original lines/units, remaining base entitlement, condition, restock choice, reason and approved refund plan.
- Exchange review shows linked return plus new sale and server net settlement; original invoice is never edited.
- Shift close captures counted totals by method, expected/variance when authorized, variance reason and separate approval where required.

## API mapping
| UI action | Existing backend contract |
| --- | --- |
| Open shift / create cart | `POST /pos/shifts`; `POST /pos/carts` with branch/register/shift/customer context |
| Edit cart / hold / resume | `PATCH /pos/carts/{id}`; `POST /pos/carts/{id}/hold`; `POST /pos/carts/{id}/resume` |
| Quote / convert | `POST /pos/carts/{id}/quote`; `POST /pos/quotes/{id}/convert` returns a cart, not an invoice |
| Review checkout | `POST /pos/carts/{id}/prepare-checkout` returns hash, totals, expiry and required actions |
| Electronic payment | `POST /pos/carts/{id}/payment-attempts`; `GET /pos/payment-attempts/{id}` for reconciliation |
| Finalize | `POST /pos/carts/{id}/post` with checkoutHash, tenders, approved AR/reservation/override references |
| Return / exchange / reversal | `POST /pos/invoices/{id}/returns`; `POST /pos/exchanges`; `POST /pos/invoices/{id}/reverse` |
| Receipt / sharing | `GET /pos/invoices/{id}/receipt`; `POST /pos/invoices/{id}/receipt-deliveries` |
| Close / report | `POST /pos/shifts/{id}/close`; `GET /pos/reports/sales` with restricted CSV option |
| Lookup and enrichment | `GET /catalog/products`; `GET /catalog/prices/resolve`; `POST /barcode/resolve`; `POST /compliance/checkout-requirements` |

## State, concurrency and recovery
- Cart states render OPEN, HELD and POSTED distinctly; quote conversion requires fresh review rather than reusing captured payable.
- Draft writes carry `If-Match` from ETag; commands use stable `Idempotency-Key` per confirmed intent; disable automatic mutation retries.
- On 412 preserve unsaved input and compare with `GET /pos/carts/{id}` and its ETag; never force overwrite.
- A timeout means outcome unknown: lock duplicate Pay/Post, reconcile payment attempt, and explicitly replay identical payload with the same key if appropriate.
- Never create a fresh key or fresh charge until the original outcome is resolved; server invoice confirmation, not a printer response, means sale success.
- `PAYMENT_RECONCILING` stays pending; failed final stock/compliance checks after capture show void/refund reconciliation, not “sale complete”.
- `CHECKOUT_CHANGED` invalidates hash and requires totals review; `STOCK_UNAVAILABLE`, `SERIAL_UNAVAILABLE`, `CREDIT_LIMIT` and `SHIFT_CLOSED` keep cart recoverable.
- `RETURN_LIMIT` refreshes return entitlement; pending/unknown refunds remain visible and cannot be retried as a second refund.
- Query keys include authorized session scope, branch, cart/version and customer pricing context; clear protected cache on logout/scope change.
- Initial catalog loading uses skeleton rows; no matches offers manual search, while failed lookup shows Retry, never an empty success.
- Empty cart disables checkout; stale availability carries its timestamp and cannot authorize posting. Disconnect blocks new payment/post commands.
- Receipt failure offers confirmed-invoice receipt retrieval/reprint; never repost sale to recover printing.

## Permissions, privacy and accessibility
- Cashiers act within their own allowed till/shift; price/discount/shortage overrides, returns/reversals and reports use server-granted permissions and recorded reasons.
- Customer receipt uses captured presentation labels across print/share; internal lookup retains identity only for authorized staff, with mandatory statutory identity taking precedence.
- No PAN/CVV, compliance evidence or payment secrets in notes, logs, browser storage or receipt metadata; providerToken is an approved integration reference only.
- WCAG 2.2 AA target: labelled inputs, keyboard-operable cart/tender rows, visible focus, announced total/scan errors and touch-sized controls.
- Scanner focus is explicit and must not steal typing from tender/evidence fields; no global Enter shortcut may accidentally trigger payment.
- Urdu uses i18next and MUI RTL; isolate SKU, barcode, serial, numeric amounts and references LTR, with unit labels remaining readable.
- Confirmation/error dialogs restore focus to the originating action; live announcements summarize changes without reading protected subject values aloud.

## Documented contracts and remaining release gates
- [Counter reads](../../../contracts/counter-reads.md#pos) supplies cart/held, quote, invoice, shift and return list/detail/history, returnable lines, close preview, register discovery, refund and receipt-delivery polling DTOs. Use its exact GET routes, permissions and ETags; these are documented, not implemented endpoints. Draft abandonment remains a separate owner command gate.
- Scan PATCH uses `inputSource:SCAN,scan:{resolutionId,deviceId,eventId,cartId,cartVersion}` under the [bound handoff](../../../contracts/counter-reads.md#scan-to-cart-handoff). Retry preserves event and payload; intentional second scan has a new event. Manual selection has no fake scan identity. The server, not browser timing, atomically deduplicates the cart mutation.
- Scale input uses [line/revision-bound proof](../../../contracts/counter-reads.md#scale-proof); show net/unit/tare/stability/device time and expiry, submit `scaleReadingId` only for its validated draft line. Changed measured fields require a fresh proof; manual weight is visibly separate and permission checked.
- [Operation recovery](../../../contracts/operation-recovery.md) creates durable intent before commands and discovers scoped list/detail states after reload; retain `Operation-Id` plus `Idempotency-Key`. Local results are atomic; unknown provider outcome stays reconciling, never rotates to a blind new key.
- [Document print lookup](../../../features/hardware-integration/printing.md#asynchronous-document-to-job-discovery) uses `sourceType=POS_INVOICE`, invoice ID, receipt revision and optional copy number. Show `pending/notRequested/jobs`; a committed sale need not yet have a job ID. Never repost to obtain one, and require explicit uncertain-delivery acknowledgment before copy creation.
- Customer/approval pickers and provider SDK tokenization remain owner release gates; no browser payment-terminal assumption. Adjacent workflows use [pricing/promotions](../pricing-promotions/README.md), [warranty/repairs](../warranty-repairs/README.md), [sales-order fulfillment](../sales-order-fulfillment/README.md) and [payment settlement](../payment-settlement/README.md), without changing existing POS routes or financial ownership.

## Acceptance scenarios
- Mixed cash/card sale confirms one invoice and movement; lost response retains the original key and never charges again automatically.
- A held cart loses the last unit to another till; resume/post reports shortage, and a recalled scanned lot cannot switch lots or be overridden.
- Server preview for 0.750 kg at PKR 320/kg is PKR 240.00; a two-piece return from a six-piece PKR 600 pack is PKR 200 before original tax/discount.
- Concurrent returns cannot exceed original base quantity; a regulated exchange performs fresh checks and does not restore allowance implicitly.
- Price/name changes after posting do not alter customer receipt reprints; printer outage leaves confirmed payment and stock unchanged.
- Urdu keyboard/touch checkout, expired session during payment and shift-close/post races retain actionable states without duplicate posting.