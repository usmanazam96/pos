# HR and payroll — frontend design

> **Core-first delivery priority (8 December 2026):** E1 attendance/payroll after core owners; staff authorization remains core identity-owned. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md) · [Requirements](../../../../features/hr/README.md) · [Backend contract](../../../features/hr/README.md)

## Boundary and baseline
- These proposed screens follow documented backend contracts, not verified deployed APIs; HR owns employment/attendance/leave/pay snapshots, access owns credentials/grants and accounting owns summarized GL.
- Inherit React/strict TypeScript/Vite SPA, React Router, TanStack Query, React Hook Form/Zod, MUI RTL and i18next; decimal strings represent PKR, hours and leave units, with server calculations authoritative.
- Roll out employees first, attendance/leave next, payroll last; tax/EOBI/holiday/overtime policies are configured and effective-dated, never assumed national defaults or legal compliance claims.
- Online-first only: no queued punches, approvals or financial commands in this SPA and no automatic mutation retries; use the proposed [browser cookie/CSRF contract](../../../contracts/browser-session.md), with no localStorage tokens or deployed-transport claim.

## Routes, screens and components
- `/app/b/:branchId/hr/employees` is a scoped `EmployeeDirectory` for assigned staff, status and code/name search using the salary-free paginated contract below.
- `/app/b/:branchId/hr/employees/:employeeId` shows `EmployeeProfile`, branch/employment history and an independently authorized Terms section, not salary in the directory payload.
- `/app/b/:branchId/hr/shifts` uses `ShiftPlanner` with employee, branch, local start/end, timezone and offset resolution; keyboard list editing is an alternative to a calendar.
- `/app/b/:branchId/hr/timesheets/:timesheetId` uses `AttendanceExceptionWorkbench`: immutable raw punches beside pairing/correction evidence, revision and approval blockers.
- `/app/b/:branchId/hr/leave` uses request queue and staffing context; `LeaveDecisionPanel` shows units/policy/balance/overlap before approval or cancellation.
- `/app/hr/me` is authenticated self-service with own punches, leave balances and request entry; employee identity comes from the session, not a route-provided employee ID.
- `/app/hr/me/payslips/:payslipId` shows only own locked payslip, itemized pay/source period and masked payment data; own list resides at `/app/hr/me/payslips`.
- `/app/b/:branchId/hr/payroll/:runId` serves branch runs; `/app/hr/payroll/:runId` serves explicitly authorized organization runs with included branches shown.
- `PayrollRunWorkbench` separates setup, preview, independent approval, lock and payout; `PayrollSourceDrawer` explains source fingerprints and terms/policy versions.
- `PayoutAttemptPanel` displays confirmed/in-flight/outstanding amounts and immutable references; `TerminationReview` captures effective date and explicit access disposition.

## Fields and validation
- Employee form includes unique code, display name, home/authorized branches, hire date and optional separately authorized user link; private identity/bank/contact extensions need their contracted DTOs.
- Terms editor captures effective interval, monthly/daily/hourly basis, rate PKR and policy references; overlap or policy gaps block review without modifying historical terms.
- Manager attendance views contain staff identity, schedule, raw punches, exceptions and hours only; salary, bank and national-ID data must not be fetched then hidden.
- Shift inputs show branch zone and business date, including overnight shifts; ambiguous local times require offset choice and nonexistent times are rejected.
- Correction form retains original punch/session, proposed times, reason, requester and independent approver; missing punch is not automatically unpaid leave.
- Leave form captures policy/type, branch, start/end, partial units and optional reason; units follow configured schedule/calendar, not browser day-count guesses.
- Payroll setup captures period, explicit branch/company scope, regular/off-cycle kind and approved adjustment IDs; one multi-branch worker has one payable with branch-attributed components.
- Preview shows base earned, allowances, approved overtime, gross, itemized deductions, advances and net; display policy versions and prorated effective-date segments.
- Negative net blocks approval unless an explicit authorized exception defines treatment; never convert negative net into a negative bank payout.
- Payout rows include employee, positive amount, channel/reference and cash drawer when relevant; accepted plus in-flight payouts cannot exceed locked payable.

## Workflows and immutable states
- Employment is `PLANNED → ACTIVE → TERMINATED`; termination retains payroll/audit attribution and initiates access review or configured immediate revocation, not identity deletion.
- Punch ingest preserves duplicate/out-of-order evidence and one active attendance session; unresolved blocking exceptions prevent timesheet approval.
- Timesheet follows `DRAFT → SUBMITTED → APPROVED`; later correction creates superseding revision and invalidates an unlocked payroll preview using the old source.
- Leave follows `PENDING → APPROVED | REJECTED | CANCELLED`; approval debits once and permitted cancellation restores once, subject to overlap/balance policy.
- Cancel after payroll lock shows adjustment required while preserving truthful leave balance and the original immutable payslip; do not silently recalculate wages.
- Payroll follows `DRAFT → PREVIEWED → APPROVED → LOCKED → PARTIALLY_PAID → PAID`; changed source fingerprint before lock invalidates approval.
- Preparer and approver differ; lock freezes versioned components/coverage claims, and off-cycle corrections link original component IDs instead of duplicating regular pay.
- Cash payout requires server-confirmed atomic funding evidence; bank payout may remain `PENDING_VERIFICATION`, and a timeout never justifies a fresh transfer.
- Reversal/reissue requires independent approval and funding reversal/refund evidence for settled money; locked runs have no inline amount edit/delete controls.

## API mapping
All paths below are relative to authoritative `/api/v1`.
- `POST /hr/employees` creates profile; `GET /hr/employees/{id}` returns permitted profile without salary/terms by default; `POST /hr/employees/{id}/terms` creates effective terms.
- `POST /hr/employees/{id}/termination` sends effective date/reason/access disposition/approval → employment event/status/access review.
- `POST /hr/shift-assignments` sends local times/zone/offsets; `POST /hr/attendance/punches` sends device/source identity and punch evidence → session/exception IDs.
- `POST /hr/attendance/corrections` proposes changes; `POST /hr/attendance/corrections/{id}/approve` → approved correction/timesheet revision.
- `POST /hr/timesheets/{id}/submit` and `/approve` require expected revision, plus approval where required → state or `ATTENDANCE_EXCEPTIONS`.
- `POST /hr/leave-requests`, `POST /hr/leave-requests/{id}/approve` and `/cancel` create/decide/cancel; cancellation returns payroll-adjustment requirement.
- `GET /hr/me/leave-balances` with as-of and `GET /hr/me/punches` supply authenticated self-service evidence.
- `POST /hr/payroll-runs` creates draft; `POST /hr/payroll-runs/{id}/preview` returns calculation version, fingerprint, totals and blockers.
- `POST /hr/payroll-runs/{id}/approve` sends calculation version/fingerprint/approval; `/lock` sends approved calculation version → locked state/time.
- `POST /hr/payroll-runs/{id}/payouts` returns payout IDs/status/remainder or `202` pending bank confirmation; `/reversal-requests` starts approved correction.
- `GET /hr/me/payslips` and `GET /hr/me/payslips/{id}` supply own locked list/detail; these are not administrative salary lookup APIs.

## Server state, failures and concurrency
- Use separate query families for manager attendance, HR terms, payroll runs and own payslips, keyed by auth epoch/field mask, employee scope, branches and revision/period.
- Do not persist salary/private identity queries or form drafts to browser storage; revoke object URLs and clear mounted protected content on logout, scope loss or 401/403.
- Use `Idempotency-Key` for commands and `If-Match` where mutable draft APIs are contracted; keep source fingerprints/revisions separate from transport ETags.
- Register critical source/revision or payout intent through [operations](../../../contracts/operation-recovery.md), then send `Operation-Id` and registered `commandKey`. Unknown lock/payout/leave outcome uses scoped operation and run/ledger discovery; never blindly repeat or optimistically change wages/leave balance.
- `412` or stale fingerprint requires renewed preview/approval; concurrent branch payroll must show duplicate-coverage conflict rather than silently dropping an employee.
- `ATTENDANCE_EXCEPTIONS`, overlap, missing policy and negative-net errors focus the relevant worker/period with redacted diagnostics and explicit next review action.
- Distinguish loading staff/schedule, no assigned staff, no punches, unresolved missing punches, no locked payslip and inaccessible payroll; absence never implies zero pay or unpaid leave.
- Preview can show a previous calculation as stale/read-only while requesting a new one; do not label it approved or infer a job-progress endpoint that is not contracted.
- Successful changes invalidate relevant timesheet/leave/run summaries; locked payslips retain source snapshots and accounting shows only summarized payable/payout facts.

## Permissions and inclusive interaction
- Separate profile/terms administration, salary read, payroll preparation, approval, payout and export; branch managers receive no salary/bank read through attendance access.
- Self-service uses authenticated employee binding; security admin, account creation, recovery or employee linkage must not enable impersonation of a salary-authorized subject.
- Audit sensitive reads/exports without recording salaries, bank numbers or national IDs in browser telemetry; general dashboard and navigation caches must contain none of these values.
- WCAG 2.2 AA target: keyboard schedule entry, accessible time/offset controls, text plus color for missing punches and focused error summary for payroll blockers.
- Touch cards keep each employee/period beside correction and payout amounts; no drag-only scheduling, swipe approval or hover-only reason display.
- Urdu RTL preserves names and explanatory text; isolate employee codes, dates/times, SKU references if linked, bank references and decimal units/PKR as LTR.

## Contract completion and remaining boundaries
- [Business reads](../../../contracts/business-reads.md#hr) supplies employee/terms histories, manager attendance/shift/timesheet/leave reads, own profile/requests and run/item/component/payout/adjustment schemas. Use separate permission-scoped query families; salary never enters directory or manager-history payloads.
- [Backend additions](../../../features/hr/README.md#review-contract-completion) define versioned profile/terms/run edits, leave rejection, payout intents and reviewed payroll adjustments. Payroll preview remains synchronous; payout status/recovery is explicit, not an invented preview-progress API.
- Private bank/national-ID editing, policy configuration, payslip download/delivery, exports and device/attachment ingest remain separate owner contracts. Negative-net exception authorization needs a dedicated governed workflow and must stay blocked until available; ordinary adjustment approval is no implicit negative payout permission.
- Run scope is `BRANCH` or explicit `ORGANIZATION` plus enumerated branches. Browser sessions are separately specified, and API/provider/privacy enforcement still require implementation verification.

## Acceptance scenarios
- Reload mid-period terms and locked component pages to reproduce pay without changing old snapshots. A lost bank payout response rediscovers one in-flight attempt, blocks overpayment and hides salary from manager/security-admin operation results.
- Overnight shift and duplicate/off-branch punch retain raw evidence; missing punch blocks approval without silently marking unpaid absence, and own correction cannot be approved.
- Concurrent leave approval/cancellation consumes/restores units once; after payroll lock cancellation opens adjustment work without changing the payslip.
- Mid-period hire/termination/rate change produces versioned prorated components; modified timesheet after preview requires reapproval before lock.
- Two branch runs for the same worker/period cannot duplicate regular salary; source retry creates one locked payable and accounting accrual.
- Bank timeout remains pending verification; same-key cash payout/replayed callback has one funding effect and payout does not post wage expense again.
- Employee sees only own payslip; manager/security admin cannot recover salary from routes, caches or exports, and termination preserves attribution while enforcing access disposition.
- Keyboard/touch/Urdu schedule, leave and payout review preserve labels, offsets and decimal values without relying on color alone.