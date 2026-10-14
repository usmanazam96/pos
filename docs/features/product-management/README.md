# Product Management

## Scope
Central catalog for generic retail and wholesale goods in Pakistan: products, variants, categories, manufacturers/companies, brands, units, barcodes, price lists and tax classification. Catalog is shared across outlets; stock balances and purchasing are owned by inventory and purchasing. The core remains generic; regulated-product extensions apply only where explicitly configured and approved.

## Workflows
1. Create category/brand and units with base-unit conversions; create a draft product with SKU, name and required classification. Add variants (e.g., size/color), selling/purchasing units, barcodes, costs and price tiers.
2. Validate uniqueness and conversions, then activate. Search and filter by name, SKU, barcode, category, brand and status; bulk import must preview validation errors and apply valid rows only under an explicit all-or-nothing or partial-import choice.
3. Edit catalog metadata with a versioned audit trail; effective-dated prices allow future changes without rewriting past invoices. Deactivate/discontinue instead of deleting products used in transactions. Reactivation requires valid fields and identifiers.

## Fields and records
- [Counter reads](../../design/contracts/counter-reads.md#product-management) documents product/master/price list/detail/history projections and cost permissions; [operation recovery](../../design/contracts/operation-recovery.md) preserves durable intent and scoped results after reload, without blind new-key retry. These are documented contracts, not implemented endpoints.
- Product: immutable ID, unique merchant SKU, name (English/Urdu text supported), description, category, manufacturerId, brandId, status, image reference, tax code, track-inventory flag, reorder defaults and creation/update metadata. Manufacturer/company is separate from the merchant tenant and supplier; one manufacturer may have several brands.
- Variant: immutable ID, variant attributes, unique SKU if separately stocked, base unit, permitted sale and purchase units, positive conversion factor to base unit, optional weight, barcode assignments and status.
- Price entry: outlet or default scope, retail/wholesale/customer tier, unit, PKR price, start/end effective time, tax-inclusive flag and approval metadata. Cost is access-restricted and distinct from selling price.
- Barcode: symbology, normalized value, owner variant/unit, pack conversion and active dates; see barcode-system requirements.

## Business rules and permissions
- SKU and active barcode identity must resolve unambiguously within the merchant; reject overlapping price periods for the same scope/tier/unit. Outlet-specific price takes precedence over default; record resolved tier, unit and price on sale lines. Specify whether sale price includes tax, and never silently infer from barcode.
- Base units and conversion factors cannot be changed if doing so would reinterpret historical stock or invoice quantities; use a new variant/unit mapping and controlled migration instead. Decimal precision for quantity depends on unit (e.g., fractional weight vs integer pieces); money stored as decimal PKR.
- Catalog clerk may draft/edit descriptions; pricing manager may change price/tax or approve below-cost price; administrator manages units, imports and activation. Every change stores actor, time and before/after state; outlet-level access applies where scoped.

## Edge cases
Distinguish duplicate names from duplicate SKUs; block duplicate active barcode mapping, invalid conversion, negative price, overlapping effective dates and circular category hierarchy. Archived items remain visible on historical documents but cannot be added to new carts or purchase orders unless explicitly reactivated. Import handles Unicode Urdu, whitespace, malformed rows and repeated identifiers without partial hidden overwrites.

## Reports and integrations
Connect [pricing/promotions](../pricing-promotions/README.md) to the authoritative selling-unit price, [warranty/repairs](../warranty-repairs/README.md) to captured policy/serial identity, and [merchant onboarding](../merchant-onboarding/README.md) to reviewed catalog/import readiness. No new feature can reinterpret historical units or expose restricted cost through lookup.

Publish searchable catalog and price resolution to POS, purchasing, barcode labels and inventory. Reports/export: active/inactive items, missing prices or barcodes, margin by price tier (cost-permission gated), catalog changes and products below reorder target using inventory balances. Export includes stable IDs and unit mappings for round-trip imports.

## Units, packs and measured goods
- Unit records define code, dimension (count, mass, volume, length), decimal precision and whether fractional entry is allowed. Default piece/pack/carton quantities are integers; kg supports three decimal places (grams). Litres and metres default to three places. Reject excess precision instead of silently changing stock; use exact decimal conversion and round only financial totals according to POS rules.
- Each stocked variant has one base unit. Permit kg/g, litre/ml and metre/cm conversions within their dimension (1 kg = 1,000 g); never globally equate a piece with a kg. Packaging conversions belong to the variant: one carton may contain 12 packs of six pieces (72 pieces), whereas another contains 24 pieces. Store direct base-unit factors and validate any displayed packaging hierarchy against them.
- Rice can be purchased as a 25 kg sack and sold by kg or g; a biscuit can be purchased by carton and sold by pack or piece. Capture original quantity/unit, factor, base quantity and price unit on every document. A pack barcode chooses its pack price/unit, not the piece price. Explicit pack prices may differ from the sum of piece prices; where missing, derive from the base-unit price and show that basis before checkout.
- Loose-sale permission is explicit. If a variant represents sealed packs only, use pack as its base unit and forbid fractional packs. Fixed packaging is a selling-unit representation of one stock pool, not extra stock. If sealed and loose stock require separate identities, use separate variants and an approved unpack/repack movement that conserves quantity and cost; do not claim loose stock constitutes an intact sealed pack.
- Variable-weight packages use actual net kg per package, not a fixed pieces-to-kg factor. Gross minus tare must equal positive net weight; store capture source (scale/manual/label), timestamp and operator. Encoded-weight labels must use a configured barcode layout and unit; reject unknown layouts. Selling by weight decrements measured kg even when a package count is displayed as supplementary information.

## Tracking and other product options
- Configure product type (stocked good or non-stock service) separately from unit and tracking mode (none, lot, serial, or lot plus serial). A kg product may also require expiry tracking; these flags are not mutually exclusive product categories. Non-stock services do not create stock movements or carry lots/serials.
- Expiry-required implies lot tracking. Catalog fields: shelf-life days (optional advisory default), minimum remaining shelf-life on receipt, near-expiry warning days (default 30), expiry-required flag and loose-sale policy. Actual manufacture/expiry dates belong to received lots, never a single product-wide expiry date. Do not auto-fill a real expiry from shelf life without receiver confirmation.
- Support optional variant attributes size, color, material, model and capacity, plus manufacturer/part number, country of origin, storage notes and warranty duration/unit. Attribute combinations must be unique within the product. Product images and notes do not change stock identity.
- Serialized electronics carry a unique tenant-wide serial (and optional IMEI) with receipt, sale, return and warranty references; quantities are integer pieces and every movement identifies each serial. Warranty starts on the recorded sale date under a captured policy, not the lot expiry date. Serial and lot-plus-serial modes cannot use fractional-weight quantities.
- Changing tracking mode on an item with stock or history requires an approved migration with explicit lot/serial allocation, not simply toggling a flag. Non-stock services cannot be converted into historical stocked goods by editing metadata.

## Presentation and regulated-product controls
Product-level [presentation settings](../product-presentation/README.md) define original/alias/suppressed receipt names, reusable colored markers (including Precious), variant inheritance and independent POS/stock badge visibility. [Regulated-product assignments](../regulated-products/README.md) define area-specific evidence and staff-authorization requirements independently of markers. Catalog edits and imports cannot remove applicable restrictions without compliance approval; mandatory receipt identity overrides any name-suppression preference.

## Supplier coverage, availability and batches
- Use the many-to-many [supplier catalog](../supplier-sourcing/README.md): one variant can be obtained from several suppliers with different item codes, units, prices and lead times. Preferred supplier is a suggestion, not a single supplier field that excludes alternatives. Assign all current manufacturer/company items or selected products/variants with explicit exclusions and reviewed future-item rules.
- Product activation means it may be traded, not that it is in stock. Show [branch availability](../availability-replenishment/README.md) independently from supplier coverage and expected deliveries; never store an editable catalog stock balance.
- Save actual batches in [lot records and receipt allocations](../batch-traceability/README.md), not a single product batch/expiry/supplier field. Separate best-before from expiry and preserve original date precision. Manufacturer changes require sourcing-rule review and never rewrite historical lot manufacturer identity.

## Legacy Excel onboarding
Use [legacy Excel import](../legacy-excel-import/README.md) for templates, header mapping, staged validation, duplicate handling, approval, restart and reconciliation. Import units, variants, pack barcodes and price units before opening stock by branch/lot/serial. Preserve legacy source IDs; stock and balances must use domain opening entries rather than editable catalog fields.

## Acceptance criteria
- Two active variants cannot share an SKU or active barcode in an ambiguous scope; validation identifies conflicting rows before import.
- Resolving an outlet wholesale price on a date returns the correct effective entry; historical invoice prices remain unchanged after an update.
- A unit conversion change that would alter existing stock is refused; a discontinued variant is searchable historically but not sellable.
- Users without pricing permission cannot edit prices or view protected cost fields through API or export.
- Rice at PKR 320/kg sold as 0.750 kg costs PKR 240.00 before discount/tax and consumes exactly 0.750 kg; equivalent 750 g entry has the same result.
- A carton of 12 six-piece packs receives 72 pieces; selling two packs and three pieces leaves 57. Scanning the pack barcode uses the selected pack price and six-piece conversion.
- A sealed-pack-only product rejects half a pack; incompatible kg-to-litre conversion and missing actual weight on a variable-weight package are rejected.
- Two receipts of the same product retain independent lot expiry dates; lot-tracked kg goods and serialized piece goods both retain their required tracking details.
- Two suppliers can source one variant without duplicate stock identities; manufacturer-wide selection and explicit variant exclusions resolve as specified in supplier sourcing. Product deactivation blocks new sourcing without deleting batches or supplier history.