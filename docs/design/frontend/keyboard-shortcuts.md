# Desktop-style keyboard shortcuts

[Frontend index](README.md) · [Architecture](architecture.md) · [Interaction patterns](interaction-patterns.md) · [POS](features/pos/README.md)

## Decision and scope

Provide keyboard-first counter operation comparable in convenience to desktop POS applications, including configurable function keys, visible shortcut hints and a printable shortcut reference. This remains the shared React browser application, not a second native desktop checkout. Abuzar is a usability reference only: its exact key mappings have not been verified and these defaults must not be labelled an Abuzar-compatible preset.

The same actions remain available through labelled buttons and keyboard focus navigation. Shortcuts never grant permissions, bypass required fields, approve a transaction or override expiry, recall or regulatory restrictions. Browser fullscreen/install mode does not guarantee native keyboard interception or offline operation.

## Proposed counter preset

These are candidate bindings for a tested Windows till/browser profile, not universally available keys. Browser, OS, assistive technology and laptop Fn-key behavior must be checked before enabling each binding; conflicts require remapping or leaving the action unbound.

| Candidate key | Action ID | Behavior and guard |
| --- | --- | --- |
| F2 | `pos.focusSearch` | Focus the explicit scan/search control; do not switch scan mode or add an item. |
| F3 | `pos.selectCustomer` | Open the authorized customer picker; preserve the current cart. |
| F4 | `pos.editQuantity` | Open the selected draft line's quantity/unit editor; no action without a selected line. |
| F6 | `pos.requestDiscount` | Open line/order discount review; approval and limit checks still apply. |
| F7 | `pos.holdCart` | Open hold confirmation; explain that stock is not reserved. |
| F8 | `pos.resumeCart` | Open held-cart selection; never overwrite an unsaved cart or assume old prices remain valid. |
| F9 | `pos.reviewPayment` | Open checkout review only; never capture a payment or post directly. |
| F10 | `pos.openReceipt` | Open the selected confirmed invoice's preview/delivery panel; never silently print the last customer's receipt. |
| Enter | Focused control behavior | Select the highlighted search result or activate the focused explicit button. Not a global Pay shortcut. |
| Escape | Topmost dismissible layer | Close search/popover/dialog where safe; never cancel an unknown payment or discard a dirty cart without review. |
| Tab / Shift+Tab | Native focus traversal | Traverse semantic controls in logical order; modal trapping applies only while the modal is open. |
| Up / Down | Focused list navigation | Navigate search/cart rows when that component has focus; preserve native caret behavior in inputs. |

Leave New sale, Remove line, Return/exchange, Price override, Save draft, Purchase entry, Stock lookup and Shortcut help unbound initially but available as configurable action IDs with their own permissions/state predicates. New sale must resolve the current draft and any unknown transaction first. No shortcut for direct refund, reversal, cash drawer opening, approval or final financial posting in the default preset.

Keep browser/OS keys such as F1, F5, F11, F12, Ctrl+L/T/W/R/P, Alt+F4 and OS-reserved combinations untouched. In particular, Ctrl+P remains browser print, not the audited receipt reprint command. Show the application's Print action explicitly. Maintain a platform-specific conflict list, not a claim that all other combinations are safe.

## Dispatcher, focus and input rules

- One shell-owned `ShortcutRegistry` maps stable action IDs to chords, scope, localized label, permission, availability predicate and a handler. Buttons and shortcuts invoke the same action handler and command lifecycle.
- Resolve scope in order: active modal, focused feature component, feature workspace, shell. A blocking modal suspends underlying workspace accelerators; Escape affects only its topmost dismissible layer.
- Do not intercept editable controls (`input`, `textarea`, `select`, contenteditable), password/compliance/tender fields or IME composition by default. Explicit component-local opt-in may allow a tested search shortcut while preserving typed data. Ignore composition events, AltGraph and already-handled events; do not steal Urdu input chords.
- Match a documented semantic `KeyboardEvent.key` plus modifiers policy, not both key and physical code interchangeably. Avoid single printable-character global bindings; allow disabling/remapping accelerators for accessibility. Urdu/English layouts get reviewed display labels and conflict checks.
- Ignore `event.repeat` for actions, and require key release/new deliberate activation before another action. A held Enter, scanner terminator or repeated key must not carry across a newly opened payment/confirmation dialog. No default autofocus on the final Pay/Post button.
- Only prevent the browser default after a registered, available, nonreserved action is actually handled. OS-intercepted keys may never reach the page; the app cannot fix that with `preventDefault`.
- Keyboard-wedge input is accepted only in the explicit scan context under the existing scanner policy. Do not classify input by speed alone, run global shortcuts from scan payloads or let scans confirm a dialog. Separate transport replay from intentional repeated product scans.
- Restore focus to the initiating control after closing dialogs; keep row selection stable across refresh. Pending/unknown commands disable conflicting actions through every input path. Network reconnect does not replay keystrokes.
- Financial commands retain the shared idempotency/version policy regardless of activation method. No macro, script, arbitrary URL or multi-command shortcut execution.

## Configuration and help

Proposed route `/app/preferences/shortcuts` shows action, scope, effective binding, preset source, conflicts, permission/readiness state and Reset. A keyboard-accessible header Help button and POS footer display current shortcuts; the help dialog supports search, category filtering and a printable non-sensitive reference.

Effective configuration is system preset → administrator-approved branch/till preset → permitted user override. User overrides cannot change locked actions or reserved-key rules. Record preset version, action ID, chord, scope, enabled state and override owner; never store customer/cart payloads in preferences. Validate overlapping scopes as well as identical key strings, including modal interactions. Reject ambiguous bindings; do not silently choose the last registered action.

Changes offer conflict preview and keyboard test before Save. Apply a new version only at an idle interaction boundary, not while a key is held, scanning is in progress or payment outcome is unresolved. A shared till loads the signed-in user's preferences and clears them on sign-out; another cashier must not inherit overrides. Unsupported actions from a newer preset are disabled with an explanation, not mapped to a different command.

The [user-access backend](../features/user-access/README.md) and [business contract catalog](../contracts/business-reads.md) define effective preferences, administrator preset list/detail/create/versioned update, user override save/reset and administrator-change audit. API ownership is user-access/settings: `GET /api/v1/preferences/shortcuts?branchId&tillId`, `/api/v1/shortcut-presets` and versioned `/api/v1/preferences/shortcuts` override commands. Enforce identity/branch scope, `If-Match`, action/chord allowlists and conflict validation on the server. These are documented, not implemented endpoints; until implemented and contract-tested, use a versioned bundled preset with the same safety checks and help, not browser-stored overrides.

## Acceptance gates

1. A keyboard-only cashier searches/scans, changes kg/pack quantities, selects a customer, requests discount approval, holds/resumes, reviews split tender and opens the confirmed receipt without needing a mouse.
2. F9 opens review but makes no payment/post call. Holding F9/Enter, a scanner CR/LF suffix and key repetition cannot finalize it; a deliberate focused confirmation still posts only once.
3. Quantity/customer/compliance typing and Urdu IME input remain intact. A modal captures only its own actions and Escape cannot resolve an uncertain payment or bypass required review.
4. An unauthorized cashier cannot invoke price override through a custom key. Unknown outcome, expired session and branch switch block shortcuts exactly as they block buttons.
5. Conflicting user/till bindings are rejected; reset restores defaults; signing out removes the previous cashier's mapping. Help and button hints display the effective map in both locales.
6. Test every enabled default on each supported OS/browser, external/laptop keyboard, scanner and screen-reader combination. Record conflicts and approved alternatives; actual desktop parity is a pilot acceptance gate, not a documentation claim.

Use component tests for dispatch/scopes/composition/repeat and end-to-end keyboard tests for workflows. Real-device tests remain necessary because synthetic browser events cannot prove OS or scanner behavior.