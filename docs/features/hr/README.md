# HR: employees, attendance, leave and payroll

> **Core-first delivery priority (8 December 2026):** E1 attendance/payroll after core owners; staff authorization remains core identity-owned. See the [approved execution roadmap](../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

## Scope and rollout

Provide a small-business HR workflow for a generic Pakistan POS: employee records and branch assignments first, shift/attendance and leave next, then configurable PKR payroll with approvals and payslips. Do not assume one national schedule for taxes, social security, EOBI, holidays or minimum wage; configure applicable policy and effective dates with accountant/legal review. Defer recruiting, performance reviews, biometric hardware management and automatic statutory filing.

## Workflows

1. HR creates an employee with employment dates, role, home branch, authorized work branches, salary basis and pay schedule. Store sensitive identifiers and bank details separately with restricted access; terminate/deactivate without deleting history.
2. Manager publishes branch shifts; employee clocks in/out or manager imports device punches. System pairs punches, computes scheduled versus worked time in branch timezone and flags missing, duplicate, overnight and off-branch punches. Manager reviews corrections with reason and audit trail before timesheet approval.
3. Employee requests leave with dates, partial-day units, type and reason; manager approves/rejects subject to balance and staffing rules. Approved leave and configured holidays feed timesheets; cancellations restore balances via audited adjustments.
4. HR previews a payroll run for a period and branch/company selection, using approved timesheets and leave plus effective-dated salary components. Reviewer verifies gross, deductions, advances and net; separate approver locks payroll. Payout records reference bank/cash payment and payslip delivery. Corrections after approval use an adjustment in a later run or an authorized reversal/reissue, not silent recalculation.

## Entities and fields

- `Employee`: id, employeeCode (unique), legalName, contact, emergencyContact, nationalId (encrypted/masked), hireDate, terminationDate, status, homeBranchId, allowedBranchIds, jobTitle, managerId, POS userId (optional), bankAccount (encrypted), payrollConsent/access flags.
- `EmploymentTerms`: employeeId, effectiveFrom/To, salaryBasis (monthly/daily/hourly), basePkr, payFrequency, overtimePolicyId, leavePolicyId, taxPolicyId, standardHours; preserve earlier versions. `Shift`: id, branchId, employeeId, plannedStart/End, timezone, status. `AttendancePunch`: employeeId, branchId, device/sourceId, capturedAt, type, recordedBy; `Timesheet`: employeeId, period, regular/overtime/absence hours, correctionReason, approval state.
- `LeavePolicy`: type, accrualRule, carryForwardCap, eligibility and effective dates; `LeaveRequest`: employeeId, type, start/end, units, status, reviewerId, decisionAt, reason; `LeaveBalanceTransaction`: employeeId, type, unitsDelta, sourceId, effectiveDate.
- `PayrollRun`: id, periodStart/End, branchScope, status, createdBy/approvedBy, paidAt; `Payslip`: runId, employeeId, basePkr, allowancesPkr, overtimePkr, grossPkr, deductionsPkr (itemized with policy/version), advancesPkr, netPkr, payoutStatus, paymentReference. Monetary totals use PKR decimal with two places.

## Business rules and permissions

- Effective-dated terms govern each day; shifts crossing midnight belong to their configured starting business day. One active clock-in per employee at a time, but keep raw punches when resolving conflicts. Imported events are deduplicated by source ID. Never infer an absent punch as unpaid leave without review.
- Leave balance = accrual + opening/adjustments - approved consumption; pending requests may reserve availability according to policy. Reject overlapping approved leave or leave outside employment; unpaid leave reduces pay only under configured payroll rules. Overtime and holiday premiums require configured policy and manager approval.
- Payroll gross = base earned + approved allowances/overtime; net = gross - itemized deductions - advances. No negative net without explicit exception workflow. A finalized run is immutable and a worker cannot appear twice for the same pay period and payroll scope; multi-branch shifts must not double-pay the worker. No self-approval of payroll or timesheet corrections.
- Employee sees own profile (masked sensitive fields), punches, requests and payslips. Branch manager manages schedules/attendance/leave for assigned staff only and cannot view salary or bank data by default. HR can edit employee/terms and review leave; payroll operator prepares runs; payroll approver authorizes runs/payouts. Security admin grants roles but cannot read salary merely by granting user accounts. All sensitive reads, exports and changes are audited; enforce server-side row and field scopes.

## Edge cases and integrations

- Handle late/night shifts, daylight/timezone changes, forgotten punches, mid-period hiring/termination, salary change within a period, split branch work, leave cancellation after payroll lock, unpaid leave and off-cycle arrears. Preserve original punches and policies used for payroll reproduction.
- Link employee to user-access identities without making termination erase POS audit records; disabling employment should initiate review/revocation of access. Accounting receives only approved payroll summary and payout with stable run IDs for idempotent posting. Reporting consumes approved aggregates and must not expose individual pay to ordinary managers. Bank export, biometric imports and messaging are optional adapters with explicit error/retry status.

## Review contract alignment

- [Backend completion](../../design/features/hr/README.md#review-contract-completion) and [business reads](../../design/contracts/business-reads.md#hr) specify employee/terms, attendance/leave and payroll run/item/component/payout/adjustment list/detail/history with independent salary permissions. Effective terms corrections preserve prior snapshots; run edits invalidate approval, locked pay changes only through approved source-linked adjustments.
- Company payroll means explicit organization scope plus branch IDs. Payout intent/operation registration precedes dispatch; confirmed plus in-flight amount cannot exceed locked payable. Provider uncertainty remains pending verification and cannot produce a second transfer. Manager/security-admin metadata and recovery results never imply salary read.

## Acceptance criteria

- Reload a mid-period terms change and paginated locked components to reproduce prorated pay. After a lost bank payout response, operation discovery finds one attempt and prevents overpayment; a manager cannot recover salary from run, history, operation or export paths.

- Overnight shifts and duplicate punches produce an auditable timesheet with unresolved exceptions blocking approval; a manager correction preserves raw data.
- Leave approval debits balance once, rejects overlapping/out-of-balance requests, and cancellation restores units once, including retried requests.
- Payroll preview prorates mid-period terms and includes approved overtime/leave; unapproved timesheets block lock, and a second lock/retry cannot duplicate payslips or accounting posting.
- Employees can view only their own payslips; branch managers cannot view salary/bank fields; terminated employees retain historical payroll while losing active access after the review workflow.