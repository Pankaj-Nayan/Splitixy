# Decisions

Choices made during the UI redesign / Trip Planner / Recurring Expenses work where a
requirement conflicted with the existing code, or where the brief left room.

## D1 — Uncommitted work-in-progress committed separately (2026-12-15)

The working tree held an uncommitted partial redesign plus the templates that the committed
budget, insights and payment-history controllers render. With the owner's approval it was
committed as-is (`44d56d6`) before any new work, and `.idea/` was untracked (`71fc907`).

## D2 — Design reference screenshot unavailable

The brief asked for the Cassette Labs Frontdesk screenshot as visual inspiration. The owner
did not have it, so the design system follows the written brief only: warm ivory paper with
a faint 32px CSS grid, charcoal-plum ink, muted plum accent, lavender/blush secondaries,
hairline warm-grey borders, serif display headings, no glow, gradients or glassmorphism.

## D3 — No Bootstrap to override

The templates do not use Bootstrap (verified: no Bootstrap CSS/JS or class usage), so none was
added. All styling is in `tokens.css` → `components.css` → `style.css` → page stylesheet.

## D4 — Fonts loaded from Google Fonts; self-hosted font removed

The brief specifies Google Fonts for Plus Jakarta Sans and Instrument Serif. The previously
self-hosted Plus Jakarta Sans (`static/css/fonts/`) and its `@font-face` rules were removed so
there is one font source. Trade-off: visitors' browsers contact `fonts.googleapis.com` /
`fonts.gstatic.com`. To self-host again, download both families into `static/css/fonts/` and
replace the `<link>` in `fragments/layout.html :: assets` with `@font-face` rules in
`tokens.css`.

## D5 — Existing class names kept as aliases

Templates and JS depend on class names such as `.app-button`, `.pay-button`,
`.reminder-button`, `.status-message`, `.payment-dialog`, `.payment-toast`, `.is-loading`,
`.is-visible`. `components.css` defines the canonical components (`.btn`, `.btn-primary`,
`.alert`, `.modal`, `.toast` …) and styles the old names identically, so no markup or script
contract had to change.

## D6 — Images

Removed as unused copyrighted character art: `celebi.png`, `darkrai.png`, `eevee.png`,
`gardevoir.png`, `greninja.png`, `lucario.png`, `lugia.png`, `mew.png`, `necrozma.png`,
`oshawott.png`, `scizor.png`, `snorlax.png`, `yveltal.png` (none was referenced by any
template or stylesheet). Also removed the unreferenced `energy-cracks.svg`.
`splitixy-mark.svg` had already been replaced by `images/brand/splitixy-*.svg` in `44d56d6`;
those original geometric marks were recoloured to the plum palette.

## D7 — Analytics and Smart Spending Insights share one page

Both sidebar entries point at the existing `/spending-insights` feature rather than duplicating
it. "Analytics" opens the charts/overview view; "Smart Spending Insights" opens
`/spending-insights?view=ai`, the AI commentary view of the same computed metrics. The
controller passes the view to the template (`insightsView`, `navActive`), so the right sidebar
entry is active. The original 5-argument `page(...)` method is kept as a delegating overload so
existing callers and tests are unchanged.

## D8 — Settings shows only real configuration

No user-level preferences are stored anywhere in the app, so `/settings` contains no toggles.
It shows the account's name, email and linked sign-in methods (password, GitHub, Google), the
fixed currency (INR), whether email reminders are simulated on this server
(`splitixy.mail.simulation-mode`), and a log-out action.

## D9 — Per-group features get a group picker

The AI Expense Assistant and "Add an expense" only exist inside a group
(`/group/{id}/expense/assistant`, `/group/{id}/expense/add`). The sidebar links go to
`/expense-assistant` and `/expenses/new`, which jump straight to the group when the user has
exactly one and otherwise show a group picker. The existing per-group routes are unchanged.

## D10 — Budgets overview is read-only

`/budgets` lists every budget of every group the user belongs to, with spend, status and
progress from `GroupBudgetService.getSummary`. Creating and editing budgets stays on the
existing per-group pages and keeps the creator-only rule.

## D11 — Notifications are computed, not stored

`NotificationService` builds the list on request from unsettled debts (`BalanceService`),
groups whose balances can't be reconciled, and the highest active alert of each current budget.
Later features plug in through `NotificationService.NotificationSource`. There is no read/unread
state, because nothing is persisted.

## D12 — Trip status is derived from dates, not stored (2026-12-16)

The spec lists trip statuses; storing one would go stale overnight. `Trip.statusOn(date)` returns
PLANNED before the start date, ONGOING through the end date and COMPLETED afterwards.

## D13 — Trip estimate method (2026-12-16)

`TripEstimateService` uses only the group's recorded INR expenses: average group spend per day over
the span from the first to the last expense date, × trip days × (participants ÷ group members).
Below 5 expenses or 3 distinct expense days it returns "Not enough history" and no figures. The
formula string is built from the same rounded per-day figure the UI shows, so it multiplies out
exactly. Category suggestions use the same scaling. Completed trips of the group with expenses are
listed for reference. No external price data is used.

## D14 — Trip permissions and expense links (2026-12-16)

Group members may view a trip. Its participants or creator may edit it and add expenses to it
(linking changes the trip's figures, so it counts as an edit). Only the creator may delete it.
Trip expenses are ordinary group expenses created through `ExpenseService` with a nullable
`expenses.trip_id`, so group balances, budgets and analytics include them unchanged. Deleting a
trip clears `trip_id` on its expenses and never deletes them. Editing an expense keeps its trip
link unless it moves to another group. Trip settlements are computed with
`BalanceService.calculateDebtsForExpenses`, which reuses the existing validation and arithmetic
without group-level settlement payments; paying still happens on the group page.

## D15 — Recurring occurrences are computed from an anchor, never chained (2026-12-16)

Occurrence *k* is `anchor + k × interval` (days, weeks, months or years), so a schedule anchored on
the 31st gives 28/29 Feb and then 31 Mar again instead of drifting to the 28th. A schedule stores
its anchor and the index of the next occurrence. Editing the repeat rule re-anchors on the new
first date, which must then be today or later. Amount, payer and share edits keep the rule. New
schedules can't start in the past: past expenses are added normally, so creating a schedule never
backfills.

## D16 — Generation, catch-up and duplicates (2026-12-16)

`RecurringExpenseScheduler` runs `RecurringExpenseGenerator` 10 s after startup and then every
`splitixy.recurring.scheduler-interval` ms (default 15 min; `splitixy.recurring.enabled=false`
turns it off). Each occurrence runs in its own `REQUIRES_NEW` transaction: an `ExpenseService`
create, an occurrence row and the schedule's advance. Missed dates are caught up oldest first, at
most 400 per schedule per run. The unique (schedule, date) key plus `@Version` make a repeated or
concurrent run a no-op. If the payer or a participant is no longer a group member, the schedule
is paused with a reason and a notification. Any other failure also pauses it with the error
message. Resuming starts from the first date on or after today and never backfills dates missed
while paused. `contextLoads` disables the scheduler so tests never write recurring expenses to
the local database.

## D17 — Recurring permissions and deletion (2026-12-16)

Group members may view a group's schedules. The schedule's creator or the group's creator may
edit, pause, resume, cancel or delete it. Cancelling keeps the schedule and its history. Deleting
removes the schedule and its occurrence rows, clears `expenses.recurring_expense_id` and never
deletes expenses. The app has no "leave group" action yet, so the member-left pause only applies
when membership changes by other means. It is implemented and tested for when that action exists.

## D18 — `--ink-faint` darkened for AA (2026-12-16)

The final contrast check found `--ink-faint` (#857B88, 3.7:1) on small text: panel meta, captions,
footnotes and "optional" labels. It is now #726875, the lightest shade that reaches 4.5:1 on
`--bg`, `--bg-raised` and `--bg-sunken`, so every text token meets WCAG AA. It stays a little
lighter than `--ink-muted`.

## D19 — Leaving a group (2026-12-16)

- **Who can leave:** any member except the group's creator, because the app can't transfer
  ownership and the group would have no manager.
- **Settled up first:** a member must have a balance of exactly zero, and the group's balances
  must be computable, before they can leave. A pessimistic lock on the group row (the same one
  settlements take) keeps the check and the removal consistent.
- **Departure record:** past expenses keep the former member as payer or participant.
  `BalanceService` previously treated any non-member on an expense as broken data. It now
  accepts users with a `group_departures` record and still reports anyone else as broken, so the
  existing behaviour and tests are unchanged.
- **Locked expenses:** expenses involving a former member can't be edited or deleted, because
  doing so would leave that person owing or owed money in a group they're no longer in. Their
  Edit and Delete links are hidden and replaced by a short "Locked" note; the server still
  refuses direct requests.
- **Knock-on effects:** the member is removed from the group's trips. Recurring schedules they
  pay or share are paused immediately, using the same system pause and notification as
  generation-time detection, instead of waiting for the next due date.
- **Rejoining:** the group creator can add them back as usual.
