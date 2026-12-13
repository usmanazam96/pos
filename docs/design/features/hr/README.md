# HR and payroll — backend implementation design

> **Core-first delivery priority (8 December 2026):** E1 attendance/payroll after core owners; staff authorization remains core identity-owned. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../features/hr/README.md) · [Shared architecture](../../architecture.md)

## Review contract completion

[Business reads](../../contracts/business-reads.md#hr) specifies proposed employee/terms, attendance/timesheet, leave, payroll run/component, payout and adjustment list/detail/history DTOs. Preserve existing self-service and command routes; this completes design, not deployment. Payroll/terms reads require separate field authority, never manager-directory expansion. Company run scope is explicitly `ORGANIZATION` with enumerated authorized `branchIds` (legacy company wording is a label, not an unrestricted null scope).

| Added/versioned command under `/api/v1` | Request → result |
| --- | --- |
| `PATCH /hr/employees/{id}` | `{displayName?,contact?,emergencyContact?,homeBranchId?,authorizedBranchIds?,effectiveFrom?,reason}` with `If-Match` → `{id,version}`; branch changes append dated employment events; user linkage/private bank/identity are not mass-assignable |
| Existing `POST /hr/employees/{id}/terms` | additive `{supersedesId?,reason,payFrequency?,standardHours?}`, employee terms-timeline `If-Match` → `{termsId,version,timelineVersion}`; changes append effective terms, reject overlaps |
| `PATCH /hr/employees/{id}/terms/{termsId}` | `{validFrom?,validTo?,payBasis?,ratePkr?,policyVersion?,reason}` with `If-Match` → `{termsId,version,supersedesId}`; creates superseding revision when used/published, preserving locked payroll |
| `PATCH /hr/shift-assignments/{id}` | `{localStart?,localEnd?,zoneId?,startOffset?,endOffset?,reason}` with `If-Match` → version/instants/business date; affected approved timesheet becomes a reviewed correction, not silent rewrite |
| `POST /hr/leave-requests/{id}/reject` | `{expectedVersion,reason}` → `{state:REJECTED,version}`; assigned reviewer, no self-approval and no consumed balance |
| `PATCH /hr/payroll-runs/{id}` | draft-only `{periodStart?,periodEnd?,branchIds?,kind?,adjustmentIds?,reason}` with `If-Match` → version; invalidates preview/approval |
| `POST /hr/payroll-runs/{id}/payout-intents` | `{calculationVersion,items:[{employeeId,amountPkr,channel,reference,drawerSessionId?}]}` → `201 {id,version,state:DRAFT,sourceHash}`; no funds dispatched |
| `POST /hr/payroll-adjustments` | `{employeeId,branchId,originalItemId,originalComponentIds,components,reason}` → `201 {id,version,state:DRAFT}` |
| `PATCH /hr/payroll-adjustments/{id}` | draft `{components,reason}` with `If-Match` → version |
| `POST /hr/payroll-adjustments/{id}/submit` | `{expectedVersion}` → `{state:PENDING_APPROVAL,version}` |
| `POST /hr/payroll-adjustments/{id}/approve` | `{expectedVersion,approvalId}` → `{state:APPROVED,version}`; independent approver, consume once in linked off-cycle run |
| `POST /hr/payroll-adjustments/{id}/reject` | `{expectedVersion,reason}` → `{state:REJECTED,version}` |

Payroll preview remains its existing synchronous contract; no invented calculation-progress polling. Read components/fingerprint from the run, with paginated source refs where large. Existing payout command accepts additive `intentId,expectedVersion`; the registered browser flow binds the reviewed immutable intent, preventing repeated partial payouts with fresh keys. Source edits invalidate unused intents; active/uncertain intent cannot be edited.

Register `hr.payroll-lock` against approved run/calculation revision, `hr.payroll-payout` against payout intent, and `hr.adjustment-approve` against submitted adjustment under [operations](../../contracts/operation-recovery.md). Send `Operation-Id` and `Idempotency-Key: commandKey`. Cash funding/result/outbox commit locally together. Bank dispatch persists attempt/outbox, keeps accepted plus in-flight amount reserved against payable, and uses provider status/inbox reconciliation before success. Domain `PENDING_VERIFICATION` maps to operation `RECONCILING`; `/operations` and payout reads recover lost IDs without another transfer. Finance receives only summarized accrual/settlement events.

Requirements alignment: effective employment terms, immutable locked wages and reviewed later adjustments remain distinct; security administration cannot grant itself salary visibility. Acceptance: change a mid-month rate, preview and lock one multi-branch worker once; reload terms and component history to reproduce the prorating. Lose a bank payout response: discovery shows the same attempt pending verification, a second payout cannot exceed net less confirmed/in-flight amounts, and an ordinary manager receives no salary through histories or operation results.

## Ownership and Java components
- This design uses the supplied complete HR requirements; runtime follows the shared architecture baseline for Java and Spring versions; proposed platform is Spring Boot modular monolith, PostgreSQL and Flyway.
- `com.pos.hr` owns employees, employment history/terms, shifts, attendance, leave, payroll snapshots and payslips; user-access owns credentials/grants and accounting owns GL.
- `api.EmployeeController`, `AttendanceController`, `LeaveController`, `PayrollController` call application services, never repositories across module boundaries.
- `application.EmploymentService`, `AttendanceService`, `TimesheetApprovalService`, `LeaveService`, `PayrollCalculationService`, `PayrollApprovalService`, `PayrollPayoutService` define transaction boundaries.
- `domain.EmploymentTerms`, `ShiftAssignment`, `Timesheet`, `LeaveLedger`, `PayrollRun`, `PayrollItem` enforce invariants; infrastructure provides JDBC, encryption and optional biometric/bank/messaging adapters.
- Published interfaces `EmploymentStatus`, `ApprovedAttendanceRead`, `PayrollSummaryRead` expose narrowly scoped facts, not general salary-bearing employee objects.
- Payroll uses configured Pakistan/PKR legal policies with effective dates and reviewed formulas; no invented tax, EOBI, overtime or statutory entitlement rates.

## Persistence and constraints
- Every record has UUID `id` and `tenant_id`, including audit, raw punches, policies, jobs and events; tenant-qualified FKs prevent cross-tenant employee/run links.
- Branch-bound records carry `branch_id`; company-wide payroll runs have explicit company scope and a join of included branches, not implicit unrestricted null-branch access.
- PKR amounts use `NUMERIC(19,2)`, hours/days/leave units `NUMERIC(20,6)`, salary rates and calculation intermediates `NUMERIC(24,8)`; Java uses `BigDecimal` with named rounding rules.
- `employee(id,employee_code,user_id,home_branch_id,display_name,status,hire_date,termination_date,version)` is unique `(tenant_id,employee_code)` and optionally `(tenant_id,user_id)`.
- `employee_private(employee_id,national_id_ciphertext,bank_ciphertext,key_version)` is separately protected; masked views never select raw decrypted fields unnecessarily.
- `employee_branch(employee_id,branch_id,effective_from,effective_to)` has nonoverlapping ranges per employee/branch; home branch changes retain dated history.
- `employment_event(id,employee_id,effective_date,kind,reason,actor_id,recorded_at,supersedes_id)` is append-only for hire, transfer, correction and termination attribution.
- `employment_terms(id,employee_id,valid_from,valid_to,pay_basis,rate_pkr,currency,policy_version,overtime_policy_id,leave_policy_id,tax_policy_id,recorded_at,supersedes_id)` preserves original versions.
- Effective terms timeline has no overlapping active segments for `(tenant_id,employee_id)`; retroactive corrections create superseding versions, retaining the previous recorded-time view.
- `shift_assignment(id,employee_id,branch_id,starts_at,ends_at,zone_id,business_date,policy_version,version)` stores UTC instants plus local zone/offset decisions; ends_at > starts_at.
- `attendance_punch(id,employee_id,branch_id,device_id,source_id,kind,occurred_at,received_at,zone_id,raw_payload_hash)` is immutable and unique `(tenant_id,device_id,source_id)`.
- `attendance_session(id,employee_id,branch_id,clock_in_punch_id,clock_out_punch_id,status)` has partial unique `(tenant_id,employee_id)` where status = OPEN, across branches.
- `attendance_correction(id,punch_id,session_id,proposed_values,reason,requested_by,approved_by,status)` references original evidence rather than updating punch rows.
- `attendance_exception(id,employee_id,timesheet_id,kind,state,resolution_id)` records missing/duplicate/out-of-order punches and overlap; unresolved blocking exceptions prohibit approval.
- `timesheet(id,employee_id,branch_id,period_start,period_end,status,revision,submitted_by,approved_by,approved_at)` stores approved calculated rows and source/correction versions.
- `leave_policy(id,code,valid_from,valid_to,unit,accrual_rule,carry_rule,eligibility_rule,version)` has nonoverlapping effective policy versions; published versions are immutable.
- `leave_request(id,employee_id,branch_id,policy_id,starts_at,ends_at,units,status,requested_by,approved_by,version)` supports partial units and the employee's schedule/calendar basis.
- Reserve leave intervals in `leave_interval(id,request_id,employee_id,time_range,state)` with a tenant/employee range exclusion for pending or approved overlap.
- `leave_balance_transaction(id,employee_id,policy_id,kind,units,effective_date,source_id,reversal_of_id)` is append-only; unique `(tenant_id,kind,source_id)` enforces one approval debit/cancellation credit.
- `leave_balance_guard(tenant_id,employee_id,policy_id)` serializes accrual, debit and reversal; materialized balance is derived, never directly edited.
- `payroll_run(id,scope_kind,branch_id,period_start,period_end,kind,status,calculation_version,prepared_by,approved_by,locked_at,version)` persists scope/filter and source watermarks.
- `payroll_item(id,run_id,employee_id,branch_id,gross_pkr,deductions_pkr,advances_pkr,net_pkr,exception_id)` is a per-worker header with unique `(tenant_id,run_id,employee_id)`.
- `payroll_component(id,item_id,branch_id,earning_kind,units,rate_pkr,amount_pkr,terms_version,policy_version,source_refs,original_component_id)` itemizes salary, overtime, leave, tax and adjustments.
- Item branch identifies the paying/home branch; component branch identifies earning/cost attribution. A multi-branch worker has one payable with itemized branch splits, not separate duplicate salary items.
- `payroll_claim(id,employee_id,coverage_range,kind,run_id,status)` prevents overlapping REGULAR locked/paid claims using tenant/employee date-range exclusion, independent of branch.
- Off-cycle claims reference explicit original component/adjustment IDs with unique `(tenant_id,adjustment_source_id)`; off-cycle is not a second regular salary for the same period.
- `payroll_payout(id,run_id,employee_id,amount_pkr,channel,provider,external_ref,status,funding_source_id,attempt_id)` enforces provider reference uniqueness and positive amount.
- `payroll_adjustment(id,employee_id,original_item_id,reason,components,status,created_by,approved_by)` and authorized reversal/reissue links preserve locked history.
- Index attendance `(tenant_id,employee_id,occurred_at)`, timesheets `(tenant_id,branch_id,status,period_start)`, leave `(tenant_id,employee_id,starts_at)` and runs `(tenant_id,status,period_end)`.
- `command_receipt`, outbox, inbox and redacted sensitive-access audit all include tenant; no payload/audit copy of national ID, bank number or decrypted salary values.

## REST contracts and errors
- Prefix `/api/v1`; tenant is derived from verified authentication. Branch scope, assigned-employee scope and field permissions are checked independently.
- Draft PATCH uses `If-Match` and returned `ETag`; absence/stale version is 428/412. State-changing commands require `Idempotency-Key` unique tenant + operation + key with request hash comparison.
- `POST /hr/employees` takes `{employeeCode,displayName,homeBranchId,authorizedBranchIds,hireDate,userId?}` → 201 `{id,status,version}`; user linkage requires separate identity-link authorization.
- `GET /hr/employees/{id}` → permitted profile fields and masked sensitive fields; salary/terms are not included by default. Employee self-service resolves identity from authentication, never client employeeId alone.
- `POST /hr/employees/{id}/terms` takes `{validFrom,validTo?,payBasis,ratePkr,policyVersion,overtimePolicyId,leavePolicyId,taxPolicyId}` → 201 `{termsId,version}`.
- `POST /hr/employees/{id}/termination` takes `{effectiveDate,reason,accessDisposition,approvalId}` → `{employmentEventId,status,accessReviewId}`; future-effective termination is scheduled.
- `POST /hr/shift-assignments` takes `{employeeId,branchId,localStart,localEnd,zoneId,startOffset?,endOffset?}` → 201 `{id,startsAt,endsAt,businessDate,version}`.
- `POST /hr/attendance/punches` takes `{employeeId?,branchId,deviceId,sourceId,kind,occurredAt,zoneId}` → 201 `{punchId,sessionId?,exceptionIds}`; device/self-service authorization controls allowed employee identity.
- `POST /hr/attendance/corrections` takes `{punchId?,sessionId,proposedValues,reason}` → 201 `{id,status:PENDING}`; `POST .../{id}/approve` takes `{approvalId}` → `{status:APPROVED,timesheetRevision}`.
- `POST /hr/timesheets/{id}/submit` takes `{expectedRevision}` → `{status:SUBMITTED}`; `POST .../{id}/approve` takes `{expectedRevision,approvalId}` → `{status:APPROVED}` or 422 `ATTENDANCE_EXCEPTIONS`.
- `POST /hr/leave-requests` takes `{policyId,employeeId?,branchId,startsAt,endsAt,units,reason?}` → 201 `{id,status:PENDING,version}`; overlap/eligibility/units failures are 422.
- `POST /hr/leave-requests/{id}/approve` takes `{approvalId}` → `{status:APPROVED,balanceUnits}`; `POST .../{id}/cancel` takes `{reason,approvalId?}` → `{status:CANCELLED,payrollAdjustmentRequired}`.
- `GET /hr/me/leave-balances?asOf=` → `{items:[policyId,accruedUnits,usedUnits,availableUnits,unit],asOf}`; `GET /hr/me/punches` returns only the authenticated employee's masked attendance evidence.
- `POST /hr/payroll-runs` takes `{scopeKind,branchIds,periodStart,periodEnd,kind,adjustmentIds?}` → 201 `{id,status:DRAFT,version}`.
- `POST /hr/payroll-runs/{id}/preview` takes `{expectedVersion}` → `{status:PREVIEWED,calculationVersion,sourceFingerprint,totals,blockingIssues}`.
- `POST /hr/payroll-runs/{id}/approve` takes `{calculationVersion,sourceFingerprint,approvalId}` → `{status:APPROVED}`; `POST .../{id}/lock` takes `{calculationVersion}` → `{status:LOCKED,lockedAt}`.
- `POST /hr/payroll-runs/{id}/payouts` takes `{items:[employeeId,amountPkr,channel,reference,drawerSessionId?]}` → 201 `{payoutIds,status,remainingPkr}`; bank dispatch may return 202 pending confirmation.
- `POST /hr/payroll-runs/{id}/reversal-requests` takes `{reason,reissueRequired,approvalId}` → 201 `{reversalRequestId,status}`; settled bank/cash funds require funding reversal/refund evidence first.
- `GET /hr/me/payslips?periodFrom=&periodTo=` → own locked payslip metadata; `GET /hr/me/payslips/{id}` → own masked bank/profile plus itemized pay and source period.
- Errors `{code,message,correlationId,fieldErrors?}`: 401/403 authentication/permission, 404 hidden record, 409 invalid state/duplicate pay/idempotency conflict, 422 negative net/overlap/policy gap, 412 stale revision.

## Attendance, employment and leave transactions
- Employment follows `PLANNED → ACTIVE → TERMINATED`; history is retained. Terms/branch changes are effective-dated and never rewrite finalized payroll snapshots.
- Overnight shift belongs to its starting branch business date, including configured business-day cutoff; duration uses UTC instants, not subtraction of ambiguous local times.
- Ambiguous DST local times require an explicit offset; nonexistent local times are rejected. Store schedule zone/offset snapshots so later timezone changes do not recalculate history.
- Punch ingest first persists raw evidence and dedupes device/source ID; conflicting duplicate payload is an exception, not an overwritten punch.
- Lock employee attendance guard before clock-in/out projection; second clock-in or out-of-order clock-out records raw evidence plus exception rather than violating one-active-session rule.
- Manager corrections retain original punches and requester, require a different approver, and increment timesheet revision; own attendance/leave cannot be self-approved.
- Timesheet `DRAFT → SUBMITTED → APPROVED`; correction after approval creates superseding revision. Payroll holding an older fingerprint becomes stale unless already locked.
- Leave `PENDING → APPROVED | REJECTED | CANCELLED`, with approved cancellation permitted by policy; approval locks balance and overlap intervals and posts one debit atomically.
- Accrual/carryforward uses effective eligibility/terms and unique employee/policy/period sources; repeated jobs cannot grant twice. Units are schedule-aware, not guessed from calendar days.
- Cancellation posts exactly one restoration; after payroll lock it also opens an adjustment task instead of altering the payslip or denying the leave ledger's true state.

## Payroll state, concurrency and payouts
- Payroll lifecycle `DRAFT → PREVIEWED → APPROVED → LOCKED → PARTIALLY_PAID → PAID`; previews may be regenerated, but any changed source invalidates approval before lock.
- Preview snapshots approved timesheets/leave, effective-dated terms, join/exit dates, branch attribution, advances and policy formula versions; split mid-period changes into prorated components.
- Monthly/daily/hourly bases have explicit divisor/calendar/rounding policies; calculations retain high precision and round named monetary components consistently to PKR totals.
- Gross − deductions − advances = net; negative net blocks approval unless an explicit authorized exception records treatment as recoverable/adjustment, never a negative bank payout.
- At lock, serialize employee payroll guards in UUID order, revalidate source fingerprints and authorizations, and acquire regular coverage claims; a multi-branch worker cannot be paid twice.
- Prepared-by and approved-by must differ; lock requires payroll authority and the exact approved calculation version, not a manager's attendance permission.
- Lock freezes run/components/claims and stores summarized accounting outbox in one transaction. Late attendance, leave cancellation, arrears and terms corrections go to off-cycle adjustments.
- Independent approval is required for adjustment/reversal/reissue; keep original locked run, claims and payout evidence, and link replacement claims through an authorized reversal workflow.
- Cash payout posts payout evidence and POS cash movement through its application interface in the same database transaction; never `REQUIRES_NEW` or async cash-balance mutation.
- Bank payout creates a pending attempt/outbox in a short DB transaction; network I/O occurs afterward with stable provider idempotency key. Callback/verification finalizes paid state once.
- An ambiguous bank timeout stays PENDING_VERIFICATION; query provider before retry, never blindly issue a fresh transfer. Sum of accepted/in-flight payouts cannot exceed approved payable.
- Payout callbacks lock payout/run, validate reference/amount/tenant, store inbox and payment fact atomically; partial payments preserve outstanding amount and immutable attempts.

## Events, privacy and recovery
- Outbox envelope: `eventId,tenantId,branchId,aggregateId,aggregateVersion,occurredAt,schemaVersion,correlationId`; company-wide events use explicit scope and per-branch summarized payloads.
- Publish `EmploymentTerminated`, `TimesheetApproved`, `LeaveApproved`, `LeaveCancelled`, `PayrollLocked`, `PayrollPayoutConfirmed`, `PayrollAdjustmentRequired`; consumers dedupe tenant/event via inbox.
- Payroll lock posts summarized wage expense/payable in accounting; payout clears that payable. Do not post wages again on payment or expose employee salary in general reporting events.
- Termination schedules an access review and explicit revoke policy, not identity deletion; when immediate revocation is selected, user-access revocation runs in the same transaction and invalidates sessions.
- Employees access only own masked profile, punches, requests and payslips; managers access assigned employee attendance/leave, never salary by implication.
- HR profile/terms administration, salary read, payroll preparation, approval, payout and export are separate grants; security admin cannot self-grant them through account creation, employee linkage or credential takeover.
- Encrypt national ID/bank fields with managed keys and rotation; restrict adapter credentials. Audit sensitive reads/exports by actor, subject, purpose and outcome without salary/identifier values.
- Biometric integration is optional raw-event ingest; avoid retaining biometric templates unless separately authorized policy requires them. Messaging sends secure payslip links, not salary text.
- Recovery jobs reconcile missing punches, retry accrual/termination/outbox/payout verification and detect stuck runs; no job silently approves exceptions or changes a locked run.

## Concrete implementation tests
- Assert overnight/DST shifts, partial leave, mid-period join/exit and rate changes produce deterministic itemized amounts under versioned policies.
- Replay a device punch, clock in concurrently at two branches and ingest clock-out first; preserve raw evidence, one open session and blocking exceptions.
- Race leave approvals/accrual/cancellation; assert no overlap, no duplicate debit/restore and no self-approved correction or request.
- Preview then change approved timesheet/terms before lock; stale approval fails. Run two branch payroll locks for one worker/period; only one regular coverage claim succeeds.
- Cancel leave after lock and pay off-cycle arrears; original payslip stays unchanged and each adjustment source is paid once.
- Retry cash payout and simulate bank timeout/callback duplication; exactly one funding effect, preserved outstanding amount and one accounting payable settlement.
- Reject unapproved negative net, unauthorized run reissue and security-admin-created alternate salary identity; employee/manager/export paths never expose others' salary.
- Terminate an employee with active sessions and pending payroll; access disposition is enforced while historical attribution and authorized final pay remain available.
