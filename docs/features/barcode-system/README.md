# Barcode System

## Scope
Encode, assign, scan and print barcode labels for catalog variants and selling packs in a generic Pakistani retail/wholesale setting. Support manufacturer barcodes and internal labels; do not assume regulated pharmaceutical codes. Catalog owns barcode assignments and unit mappings; inventory owns stock and POS owns transactions.

## Workflows
1. Register an external barcode or generate an internal code for a variant and unit/pack. Validate supported symbology, character set, length/check digit as applicable, and unambiguous active mapping before activation.
2. Scan at POS, receipt or count: normalize scanner input, resolve to exactly one active variant and unit, display product/pack quantity and price or receipt/count unit as appropriate. Explicitly confirm unknown or ambiguous scans; never create a sale line from an unresolved code.
3. Create label job from product/variant/unit, optional price and outlet, select layout/printer/quantity, preview then print. Track job status, retry failed printing without creating new assignments, and reflect effective price at print time; labels may become stale after a price change.

## Fields and records
- [Counter reads](../../design/contracts/counter-reads.md#barcode-system) documents assignment/profile/layout/template/printer/job list/detail/history DTOs; [operation recovery](../../design/contracts/operation-recovery.md) supplies durable intent and scoped outcomes. These are documented contracts, not implemented APIs; mutations preserve operation/idempotency identity after timeout.
- POS scan handoff binds resolution/device/event/cart/version and exact payload server-side; the event claim commits atomically with cart mutation. Retry the same event, use a new event for an intentional repeat, and never invent a scan for manual input. Logical label printers resolve to one hardware device/profile and one physical dispatcher; uncertain delivery is reconciled, not blindly reprinted with a new key.
- Barcode assignment: immutable ID, raw and normalized value, symbology (e.g., EAN-13, UPC-A, Code 128), variant, unit, base-unit quantity per scan, manufacturer/internal origin, active status, start/end date and creator.
- Label template/job: template ID, dimensions, printer format, product name/SKU, barcode and human-readable text, optional PKR price and tax-inclusive indicator, outlet, requested/printed quantity, job status/error, requester/time.
- Scan event (where audit needed): workflow, code, device/register, resolution or error, actor and time; avoid unnecessary retention of customer data.

## Business rules and permissions
- Normalize scanner prefixes/suffixes (including Enter) without stripping meaningful leading zeroes; check digits must be validated for symbologies that require them. Internal number allocation is collision-safe across outlets and never reuses an active external code. Identical active code cannot map to two distinct variant/unit combinations.
- One scan adds one defined unit/pack, not one arbitrary base unit; POS price resolution uses the resolved unit and current tier. Variable-weight/price-embedded codes are optional and require an explicit configured format, bounded digits and checksum; reject unconfigured embedded data.
- Catalog manager assigns/retires codes; authorized clerk prints labels; cashier/receiver/count clerk scans only in their permitted workflow. Audit mapping changes and printer jobs; deactivate rather than erase historically used assignments.

## Edge cases
Damaged/unreadable scans permit manual SKU lookup subject to workflow permissions; handle leading zeros, scanner double-trigger, duplicate code, stale price label, offline cache with conflicting assignments, invalid check digit, wrong pack mapping, inactive product, and printer timeout after job submission. A repeated scan is a legitimate second unit unless device-level duplicate-event ID is retried; do not globally deduplicate rapid scans.

## Reports and integrations
[Pricing/promotions](../pricing-promotions/README.md) owns effective offers; encoded prices are not checkout authorization. [Merchant onboarding](../merchant-onboarding/README.md) requires scanner/label commissioning against real capabilities before declaring readiness.

Provide lookup to POS, receiving and counts; use catalog variants/units and effective price for labels; integrate with configured printer driver and export label data for compatible printers. Reports: missing/duplicate barcode candidates, assignment changes, label job failures and scan exception counts. Restrict price/cost exposure in label exports by role.

## GS1 identifiers and batch-aware scans
- When supplier labels require it, support explicitly tested GS1-128/GS1 DataMatrix parsing and compatible scanners. Resolve AI (01) GTIN to the variant/pack, AI (10) batch/lot and AI (21) serial as qualifiers; AI (17) is expiry and AI (15) best-before, not interchangeable. Validate lengths, separators, check digits and dates using the applicable GS1 specifications. Preserve raw scan and parsed values where audit is required; do not treat the whole changing batch payload as a new catalog barcode.
- Printed parentheses are human-readable notation, not encoded separators. Variable-length fields require correct FNC1/group-separator handling; reject malformed/unsupported structures with a controlled manual-entry fallback. Untrusted QR content must not execute or open URLs automatically. GS1 Digital Link support is optional, separately tested, not implied by basic QR capability.
- Batch-aware receiving proposes a [lot match](../batch-traceability/README.md); conflicting stored dates require review, never overwrite. A batch-aware sale identifies the scanned physical lot; FEFO cannot silently substitute a different lot. Internal labels use collision-safe internal IDs and must not claim licensed GS1 identifiers without proper allocation. Basic EAN/UPC labels remain sufficient for untracked products.
- Acceptance: one GTIN scanned with two valid lot values resolves to one catalog variant and two lot identities; malformed separators and conflicting expiry prevent posting. A recalled scanned lot remains blocked even if a different lot is sellable. Best-before does not silently become an expiry date.

## Acceptance criteria
- Scanning an EAN-13 with valid checksum and a pack mapping adds the correct variant and base-unit equivalent; invalid checksum or ambiguous mapping does not add a line.
- Leading-zero UPC and scanner terminator are handled without changing barcode identity.
- Concurrent internal-code generation produces distinct codes; an external collision is rejected with the conflicting assignment identified.
- A failed label print can be retried without changing the barcode, and a price changed since printing is resolved afresh at POS rather than trusted from the label.