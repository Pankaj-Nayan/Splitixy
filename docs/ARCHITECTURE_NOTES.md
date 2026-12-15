# Splitixy — Architecture Notes

First written before the UI redesign / Trip Planner / Recurring Expenses work (2026-12-15),
updated on 2026-12-16 once that work landed. Sections marked *(new)* describe the additions;
`docs/DECISIONS.md` records the choices behind them.

## Stack

- Java 21 (runs on JDK 25), Spring Boot 3.5.4, Spring MVC + Thymeleaf, Spring Data JPA /
  Hibernate, Spring Security (session based, GitHub + Google OAuth2 login), Spring AI 1.1.8
  with Google GenAI (Gemini), Spring Mail (Resend SMTP), MySQL, Lombok, Maven wrapper.
- Frontend: server-rendered Thymeleaf, vanilla JS in `static/js/`, hand-written CSS in
  `static/css/`. **No Bootstrap.** Chart.js 4.4.8 is loaded from jsDelivr on chart pages and
  themed from CSS tokens by `static/js/chart-theme.js`. Plus Jakarta Sans and Instrument Serif
  come from Google Fonts.
- Design system *(new)*: `tokens.css` (colours, type scale, spacing, radii; contrast ratios
  noted at the top), `components.css` (buttons, forms, cards, badges, alerts, tables, tabs,
  empty/loading/error states), `layout.css` (app shell and sidebar), page-specific sheets.
  `templates/fragments/layout.html` provides `assets`, `appChrome(active)` (sidebar, mobile
  top bar, skip link), `pageHeader(...)`, `icon(name)` and `appFooter`.
- Scheduling *(new)*: `@EnableScheduling` on `SplitixyWebApplication`; the only scheduled job is
  `RecurringExpenseScheduler`.
- Server port `6969`. App lives in `splitixy-web/`; root has `Dockerfile`,
  `docker-compose.yml`, `.env.example`.

## Schema strategy

- `spring.jpa.hibernate.ddl-auto=update`. **No Flyway or Liquibase.** Hibernate creates
  and alters tables from the entity mappings at startup.
- New tables/columns must therefore be added as JPA entities / fields. Columns added to
  existing tables must be **nullable** (Hibernate `update` adds them with `ALTER TABLE ... ADD`
  and existing rows get `NULL`). Unique constraints are declared with `@UniqueConstraint`
  so Hibernate creates them on new tables.
- Entities use plain integer foreign-key columns (`Expense.groupId`, `paidBy`, ...) rather
  than `@ManyToOne`, except the budget entities (`GroupBudget.group`, `BudgetCategory.budget`,
  `BudgetAlert.budget`).
- Money: `BigDecimal`, `precision = 19, scale = 2`, normalised with `HALF_UP`.
- `Expense.currency` defaults to `INR`; there is no currency conversion anywhere.

### Tables (entity → table)

| Entity | Table | Notes |
|---|---|---|
| `User` | `users` | unique `email` |
| `OAuthAccount` | `oauth_accounts` | provider + provider user id → user |
| `ExpenseGroup` | `expense_groups` | `created_by` = group creator (admin) |
| `GroupMember` / `GroupMemberId` | `group_members` | composite PK (group_id, user_id) |
| `Expense` | `expenses` | group_id, paid_by, amount, description, expense_date, created_by, split_type (`EQUAL`/`CUSTOM`), category (free text ≤ 64), currency |
| `ExpenseSplit` | `expense_splits` | one row per participant: expense_id, user_id, amount_owed |
| `GroupBudget` | `group_budgets` | group, name, total, start/end date; unique (group, name, start, end) |
| `BudgetCategory` | `budget_categories` | budget, category_name, allocated_amount |
| `BudgetAlert` | `budget_alerts` | budget, threshold (50/75/90/100), active, last_triggered_at |
| `PaymentSettlement` | `payment_settlements` | payer, receiver, group, amount, unique transaction_reference, status, simulated |
| `Trip` *(new)* | `trips` | group (`@ManyToOne`), name, destination, start/end date, nullable total_budget, notes, created_by; status derived from dates |
| `TripParticipant` *(new)* | `trip_participants` | trip, user_id; unique (trip_id, user_id) |
| `TripBudgetCategory` *(new)* | `trip_budget_categories` | trip, category_name, allocated_amount; unique (trip_id, category_name) |
| `RecurringExpense` *(new)* | `recurring_expenses` | `@Version`; group_id, description, amount, currency, category, paid_by, split_type, frequency, interval_count, start/anchor/end date, next_index, next_occurrence_date, status (ACTIVE/PAUSED/CANCELLED/ENDED), status_reason, paused_by_system, last_generated_date, created_by |
| `RecurringExpenseShare` *(new, embeddable)* | `recurring_expense_shares` | recurring_expense_id, user_id, share_amount (null for EQUAL) |
| `GroupDeparture` *(new)* | `group_departures` | group_id, user_id, left_at; unique (group_id, user_id) |
| `RecurringExpenseOccurrence` *(new)* | `recurring_expense_occurrences` | recurring_expense_id, occurrence_date, expense_id, generated_at; **unique (recurring_expense_id, occurrence_date)** |

New nullable columns on `expenses` *(new)*: `trip_id` and `recurring_expense_id`. Existing
rows get `NULL`; editing an expense keeps both links (the trip link is dropped only if the
expense moves to another group).

## Authentication and session

- `SecConfig` (`com.splitixy.controller.config`):
  - Public: `/`, `/login`, `/register`, `/oauth2/**`, `/login/oauth2/**`, `/oauth-success`,
    `/css/**`, `/js/**`, `/images/**`, `/webjars/**`, `/favicon.ico`, `/error`.
  - Everything else: `authenticated()`. The unauthenticated entry point redirects to `/login`.
  - Form login disabled; CSRF is **enabled** (default) — every POST form carries `_csrf`;
    the JS `fetch` calls post the surrounding form (`new FormData(form)`), hidden `_csrf` included.
  - OAuth2 login page `/login`, success → `/oauth-success`. Logout `POST /logout` → `/`.
  - Security context stored in the HTTP session (`HttpSessionSecurityContextRepository`).
- Password login (`AuthController POST /login`): `UserService.login` (BCrypt) → changes the
  session id → stores a trimmed `User` under the session attribute **`loggedInUser`** →
  saves a `UsernamePasswordAuthenticationToken` with `ROLE_USER` in the session.
- OAuth (`GET /oauth-success`): resolves/links the `OAuthAccount` (GitHub email via API,
  Google verified email), creates the user if needed, then the same session setup.
- **Every controller authorises by reading `session.getAttribute("loggedInUser")`** and
  redirecting to `/login` when absent; group access is checked with
  `GroupMemberService.isMember(groupId, userId)` (non-members are redirected to `/my-groups`
  or get 403 JSON). Group-creator-only actions compare `group.getCreatedBy()`.

## Routes

### Pages (Thymeleaf)

| Method | Path | Controller | Returns | Notes |
|---|---|---|---|---|
| GET | `/` | HomeController | `index` | public landing |
| GET | `/login` | AuthController | `login` | |
| POST | `/login` | AuthController | redirect `/dashboard` or `/login?error` | params `email`, `password` |
| GET | `/register` | AuthController | `register` | |
| POST | `/register` | AuthController | redirect `/login` or `/register?error=...` | `name`, `email`, `password` |
| GET | `/oauth-success` | AuthController | redirect | OAuth landing |
| GET | `/dashboard` | DashboardController | `dashboard` | `groups`, `debts`, `manageableGroupIds`, `summary` (PersonalSummary), `accountingIncomplete` |
| GET | `/create-group` | ExpenseGroupController | `create-group` | |
| POST | `/create-group` | ExpenseGroupController | redirect `/dashboard` | `groupName` |
| GET | `/my-groups` | ExpenseGroupController | `my-groups` | |
| GET | `/group/{groupId}` | ExpenseGroupController | `group-details` | members, addable users, history, balances, debts |
| POST | `/group/{groupId}/add-member` | ExpenseGroupController | redirect | creator only, `userId` |
| POST | `/group/{groupId}/leave` *(new)* | GroupLeaveController | redirect `/my-groups` (flash `leftGroup`) or `/group/{id}` (flash `leaveError`) | any member except the creator, balance must be zero |
| GET | `/group/{groupId}/expense/add` | ExpenseController | `add-expense` | |
| POST | `/group/{groupId}/expense/add` | ExpenseController | redirect `/group/{id}` or form with `error` | `amount`, `description`, `splitType`, `paidBy`, `category`, `expenseDate`, `amount_{userId}` |
| GET | `/group/{groupId}/expenses` | ExpenseController | `expense-history` | group history |
| GET/POST | `/group/{groupId}/expense/{expenseId}/edit` | ExpenseController | `add-expense` / redirect | can move expense to another group (`targetGroupId`) |
| POST | `/group/{groupId}/expense/{expenseId}/delete` | ExpenseController | redirect | expense creator or group creator |
| GET | `/history` | ExpenseController | `expense-history` | personal history across groups (`personalHistory=true`) |
| GET | `/group/{groupId}/budgets` | GroupBudgetController | `group-budgets` | |
| GET | `/group/{groupId}/budgets/new` | GroupBudgetController | `group-budget-form` | creator only |
| POST | `/group/{groupId}/budgets` | GroupBudgetController | redirect / form | |
| GET | `/group/{groupId}/budgets/{budgetId}` | GroupBudgetController | `group-budget-dashboard` | Chart.js |
| GET/POST | `/group/{groupId}/budgets/{budgetId}/edit` | GroupBudgetController | `group-budget-form` / redirect | |
| POST | `/group/{groupId}/budgets/{budgetId}/delete` | GroupBudgetController | redirect | |
| GET | `/spending-insights` | SpendingInsightsController | `spending-insights` | `period` (this-month, last-month, last-3-months, last-6-months, this-year, custom), `startDate`, `endDate`; Chart.js |
| POST | `/spending-insights/ai` | SpendingInsightsController | redirect back with AI text in flash | Gemini commentary |
| GET | `/payment-history` | PaymentHistoryController (in `SettlementPaymentController.java`) | `payment-history` | |
| GET | `/group/{groupId}/expense/assistant` | AiExpenseAssistantController | `ai-expense-assistant` | per group |
| POST | `/group/{groupId}/expense/assistant/extract` | AiExpenseAssistantController | `ai-expense-assistant` (draft) | |
| POST | `/group/{groupId}/expense/assistant/confirm` | AiExpenseAssistantController | redirect `/group/{id}` | creates expense via `ExpenseService` |
| GET | `/receipt-scanner` | AiReceiptScannerController | `ai-receipt-scanner` | group chosen inside the page |
| POST | `/receipt-scanner/extract` | AiReceiptScannerController | `ai-receipt-scanner` (draft) | multipart image |
| POST | `/receipt-scanner/confirm` | AiReceiptScannerController | redirect `/group/{id}` | equal / custom / item-based split |
| GET | `/profile` | ProfileController | `profile` | |
| POST | `/profile/update` | ProfileController | redirect `/profile?updated` | `fullName` |
| GET | `/budgets` *(new)* | BudgetOverviewController | `budgets` | read-only overview of every group's budgets |
| GET | `/expenses/new` *(new)* | GroupPickerController | redirect or `choose-group` | group picker for add-expense |
| GET | `/expense-assistant` *(new)* | GroupPickerController | redirect or `choose-group` | group picker for the AI assistant |
| GET | `/spending-insights?view=ai` *(new)* | SpendingInsightsController | `spending-insights` | AI insights view; without `view` the analytics view |
| GET | `/notifications` *(new)* | AccountPagesController | `notifications` | computed by `NotificationService` |
| GET | `/settings` *(new)* | AccountPagesController | `settings` | read-only account and app settings |
| GET | `/trips` *(new)* | TripController | `trips` | sections: happening now, upcoming, past |
| GET/POST | `/trips/new` *(new)* | TripController | `trip-form` / redirect `/trips/{id}?created` | `groupId`, `name`, `destination`, `startDate`, `endDate`, `totalBudget`, `notes`, `participantIds`, `categoryName[]`, `categoryAmount[]` |
| GET | `/trips/{id}` *(new)* | TripController | `trip-detail` | group members only |
| GET/POST | `/trips/{id}/edit` *(new)* | TripController | `trip-form` / redirect | participants or creator |
| POST | `/trips/{id}/delete` *(new)* | TripController | redirect `/trips?deleted` | creator only; unlinks expenses |
| GET | `/group/{groupId}/expense/add?tripId=` *(new param)* | ExpenseController | `add-expense` | optional; POST carries hidden `tripId` and redirects to the trip |
| GET | `/recurring?tab=` *(new)* | RecurringExpenseController | `recurring` | tabs `active`, `upcoming` (7 days), `overdue`, `paused`, `ended` |
| GET/POST | `/recurring/new` *(new)* | RecurringExpenseController | `recurring-form` / redirect | `groupId`, `description`, `amount`, `category`, `paidBy`, `splitType`, `participantIds`, `share_{userId}`, `frequency`, `intervalCount`, `startDate`, `endDate` |
| GET | `/recurring/{id}` *(new)* | RecurringExpenseController | `recurring-detail` | group members only |
| GET/POST | `/recurring/{id}/edit` *(new)* | RecurringExpenseController | `recurring-form` / redirect | schedule creator or group creator; future occurrences only |
| POST | `/recurring/{id}/pause`, `/resume`, `/cancel`, `/delete` *(new)* | RecurringExpenseController | redirect | schedule creator or group creator |

### JSON endpoints

| Method | Path | Controller | Used by |
|---|---|---|---|
| POST | `/group/{groupId}/settlements/{receiverId}` | SettlementPaymentController | `static/js/settlements.js` — form-encoded `amount?`, `transactionReference`, `_csrf` → settlement JSON |
| GET | `/group/{groupId}/settlements/{receiverId}/confirmation` | SettlementPaymentController | `settlements.js` — current debt for the confirm dialog |
| POST | `/group/{groupId}/reminders` | EmailReminderController | `static/js/reminders.js` — form-encoded `debtorId?`, `creditorId?`, `_csrf` → `{message}` |
| GET | `/trips/estimate` *(new)* | TripController | `static/js/trip-form.js` — `groupId`, `startDate?`, `endDate?`, `participants` → `TripEstimateService.Estimate` JSON (401 signed out, 403 non-member, 400 bad dates) |

`SecConfig` is unchanged: the new routes fall under its existing `anyRequest().authenticated()`
rule, and each controller also checks the session user and group membership.

## How an expense is created and split

1. `ExpenseController.addExpense` parses form params. For `CUSTOM` it reads every
   `amount_{userId}` param into `Map<Integer, BigDecimal> shares`.
2. `ExpenseService.createExpense(expense, splitType, requestedShares[, participants])`
   → `prepareExpense`:
   - amount > 0, scaled to 2dp; description required (≤ 255); category trimmed (≤ 64, blank → null);
   - `splitType` must be `EQUAL` or `CUSTOM`;
   - payer must be a group member; participants (optional set) must all be members;
   - **EQUAL** → `calculateEqualShares`: total in cents divided by participant count; the
     remainder cents go one each to the lowest user ids (shares always sum exactly);
   - **CUSTOM** → `validateCustomShares`: each share ≥ 0, member only, sum must equal total.
3. Saves the `Expense`, then one `ExpenseSplit` per participant (`saveSplits`).
4. **Item-based split** exists only in the receipt scanner: `AiReceiptScannerController`
   computes per-participant amounts from receipt items (+ tax/discount/tip pro-rata) and
   passes them to `createExpense` as `CUSTOM` shares. The AI expense assistant produces an
   EQUAL or CUSTOM draft and also calls `createExpense`.
5. Update (`updateExpense`) replaces the splits; delete removes splits + expense. Only the
   expense creator or group creator may manage an expense.

There is no explicit budget/alert update step on expense creation: budgets are computed
from expenses on read (see below).

## How balances are computed (`BalanceService`)

- `calculateBalances(groupId)` → `Map<userId, net>`: start every current member at 0; for each
  group expense (`ExpenseService.getExpensesByGroup`) add the full amount to the payer and
  subtract each `ExpenseSplit.amountOwed` from that participant. Then apply successful
  `PaymentSettlement`s (payer +amount, receiver −amount). Throws
  `IncompleteExpenseDataException` if an expense has no splits, splits don't sum to the
  total, or the payer/participant **is no longer a group member**.
- `calculateDebts(groupId)` → greedy minimisation: debtors and creditors sorted largest
  first, matched pairwise to produce `Debt(debtorId, creditorId, amount, names, group)`.
  Requires balances to sum to zero.
- `calculatePersonalSummary(userId)` → across all the user's groups: `totalPaid`,
  `personalShares`, `totalOwed` (I owe), `totalReceivable` (owed to me), `netBalance`,
  `complete` flag (false if any group failed to reconcile).

## Budgets and budget alerts (`GroupBudgetService`)

- Per-group budgets with a date range, total, optional category allocations
  (`BudgetCategory`). Only the group creator may create/edit/delete; members may view.
  Budget periods of one group may not overlap.
- `getSummary` computes everything **on read** from the group's expenses whose
  `expense_date` falls in the period: spent, remaining, percent, daily average, status,
  category progress (allocations matched to `Expense.category` case-insensitively,
  remainder "Unallocated / Other"), category chart, spending trend.
- Alerts: thresholds 50/75/90/100 %. `reconcileAlerts` activates/deactivates `BudgetAlert`
  rows as the spent percentage crosses thresholds (also on read; `getSummary` is
  `@Transactional` and takes a pessimistic lock on the budget row).
- Consequence for new features: an expense created by any path (including trips or
  recurring generation) is automatically counted by budgets on the next read.

## Dashboard *(new)*

`DashboardService.build(userId)` gathers, from the existing services: the personal summary,
debts, recent expenses, group activity, current budgets (highest usage first), a 6-month
personal spending trend and the next 7 days of recurring expenses. The page does no arithmetic.

## Notifications *(new)*

`NotificationService.forUser` builds the list on each request (nothing is stored): debts
owed and owing, groups whose balances can't be reconciled, the highest active alert of each
current budget, and any `NotificationSource` beans. `RecurringNotificationSource` adds
schedules the system paused and recurring expenses due today, tomorrow or overdue.

## Trip Planner *(new)*

- `TripService`: create, edit and delete with validation. Participants must be group members,
  allocations can't exceed the total budget, and a trip lasts at most 366 days. Group members
  view; participants or the creator edit and link expenses; only the creator deletes.
- Trip expenses are ordinary group expenses (`expenses.trip_id`) created by
  `ExpenseController` → `ExpenseService`, so balances, budgets and analytics include them.
  `TripService.detail` reports spent, remaining, percent used, planned against actual per
  category, daily spending, paid/share/net per person, and trip-only settlements via
  `BalanceService.calculateDebtsForExpenses` (same validation and arithmetic, no group
  settlement payments).
- `TripEstimateService`: from the group's recorded INR expenses only. Average spend per day over
  the first-to-last expense span × trip days × participants ÷ members, with the formula string
  and per-category figures. Below 5 expenses or 3 distinct days it returns "Not enough history"
  and no numbers.

## Recurring expenses *(new)*

- `RecurrenceRule`: occurrence *k* = anchor + k × interval, so month ends clamp without drifting.
- `RecurringExpenseService`: create (first date today or later), edit (future occurrences only;
  changing the rule re-anchors), pause, resume (from today, no backfill, refused while the payer
  or a participant is missing), cancel, delete (unlinks expenses, never deletes them), plus the
  overview tabs and detail data.
- `RecurringExpenseGenerator.runDue(today)`: for each due ACTIVE schedule, one `REQUIRES_NEW`
  transaction per occurrence. It creates the expense through `ExpenseService.createExpense`
  (with `recurring_expense_id`), records the occurrence (unique key), advances the index and
  marks the schedule ENDED past its end date. It catches up oldest first (at most 400 per
  schedule per run). A missing payer or participant pauses the schedule with a reason; any
  other failure pauses it with the error. Concurrent or repeated runs are rejected by the
  unique key and `@Version`.
- `RecurringExpenseScheduler`: `@Scheduled` with `splitixy.recurring.initial-delay` (10 s) and
  `splitixy.recurring.scheduler-interval` (15 min); `splitixy.recurring.enabled=false` disables it.

## Leaving a group *(new)*

- `GroupLeaveService.check/leave`: the group creator can't leave. Everyone else can leave once
  the group's balances can be worked out and their own balance is exactly zero. `leave` locks
  the group row (like settlements), deletes the membership, records a `GroupDeparture`, removes
  the user from the group's trips and pauses ACTIVE recurring schedules they pay or share.
- `BalanceService` treats recorded former members as valid on past expenses and leaves them out
  of the results while their balance is zero. A member removed *without* a departure record still
  raises `IncompleteExpenseDataException`, as before.
- `ExpenseService.updateExpense/deleteExpense` refuse (`ExpenseLockedException`, a subclass of
  `IllegalArgumentException`) when the expense's payer or a participant has left, because changing it
  would leave the former member owing or owed money outside the group.
- `DepartureNotificationSource` tells remaining members who left in the last 14 days.

## Spending analytics and insights

- `SpendingAnalyticsService.analyze(userId, start, end, period)` → `SpendingInsightsDto`:
  personal share per category, month trend (6 months history), comparison with the previous
  period, totals paid vs. share, unusual expenses; only INR expenses; flags incomplete data.
- `AiSpendingInsightsService.generate(dto)` sends **only the computed metrics** to Gemini
  and rejects AI output containing invented numbers.
- `/spending-insights` is one controller with two views *(updated)*: Analytics (charts and
  category changes) and, with `view=ai`, Smart Spending Insights (unusual spending and Gemini
  commentary). Tabs switch between them and keep the period.

## Settlements and payment history

- Settlements are **simulated** payments (`simulated = true`). `SettlementPaymentService.settle`
  locks the group row, recomputes debts, verifies the payer→receiver debt exists, accepts a
  partial amount ≤ outstanding, and is idempotent on `transactionReference`.
- `/payment-history` lists settlements where the user is payer or receiver.

## Email reminders

- `POST /group/{id}/reminders` → `EmailReminderService.sendReminders`: the group creator can
  remind all debtors; any creditor can remind their own debtor. Uses `calculateDebts`.
- `splitixy.mail.simulation-mode` (default **true**) logs instead of sending. Real sending
  uses Resend SMTP (`RESEND_API_KEY`, `SPLITIXY_MAIL_FROM`).
- No per-user reminder preferences are stored anywhere.

## AI features

- `GeminiExpenseExtractor` / `GeminiReceiptExtractor` wrap Spring AI `ChatClient`
  (`spring.ai.google.genai.*`, `GEMINI_API_KEY`). Services validate/clean the output and
  degrade gracefully when the key is missing.
- Category vocabulary used by AI features: Food & Dining, Travel, Accommodation, Transport,
  Utilities, Shopping, Entertainment, Groceries, Other. The manual add-expense form uses a
  free-text category input (≤ 64 chars).

## Tests

- Before this work: 22 test classes, 84 tests. Now: 35 test classes, 148 tests, all green
  (`./mvnw -o clean verify`).
- Mostly plain JUnit + Mockito unit tests of controllers/services, plus template-rendering
  tests using a standalone `SpringTemplateEngine` (`*TemplateTest`).
- `SplitixyWebApplicationTests.contextLoads` is a full `@SpringBootTest` — it needs a
  reachable MySQL at `SPRING_DATASOURCE_URL` (default `localhost:3306/splitixy`) and will
  apply `ddl-auto=update` to it. It runs with `splitixy.recurring.enabled=false`.

## Images

- The unreferenced Pokémon PNGs and `energy-cracks.svg` were removed; the brand mark lives in
  `images/brand/`. No third-party character art ships with the app.

## Sidebar feature mapping

| Sidebar item | Status | Route(s) |
|---|---|---|
| Dashboard | exists | `/dashboard` |
| Groups | exists | `/my-groups`, `/create-group`, `/group/{id}` |
| Expenses | exists | `/history`; add via `/expenses/new` (group picker) |
| Trip Planner | exists *(new)* | `/trips`, `/trips/new`, `/trips/{id}` |
| Recurring Expenses | exists *(new)* | `/recurring`, `/recurring/new`, `/recurring/{id}` |
| Budgets | exists | `/budgets` overview *(new)*; per group `/group/{id}/budgets` |
| Analytics | exists | `/spending-insights` |
| Payment History | exists | `/payment-history` |
| AI Expense Assistant | exists | `/expense-assistant` (group picker *(new)*) → `/group/{id}/expense/assistant` |
| AI Receipt Scanner | exists | `/receipt-scanner` |
| Smart Spending Insights | exists | `/spending-insights?view=ai` |
| Notifications | exists *(new)* | `/notifications` |
| Profile | exists | `/profile` |
| Settings | exists *(new, read-only)* | `/settings` |

## Repository state when these notes were first written

`HEAD` (`8e6fb41`) contains `GroupBudgetController`, `SpendingInsightsController` and the
`/payment-history` controller, but **not** their templates (`group-budgets.html`,
`group-budget-form.html`, `group-budget-dashboard.html`, `spending-insights.html`,
`payment-history.html`). Those, a partial redesign (layout fragments, brand SVGs,
self-hosted font, rewritten `style.css`, deleted `theme.css`/`dashboard.css`/`home.css`/
`register.css`/`splitixy-mark.svg`) and 8 additional test classes exist only as
uncommitted changes in the working tree. The notes above describe the working tree.
