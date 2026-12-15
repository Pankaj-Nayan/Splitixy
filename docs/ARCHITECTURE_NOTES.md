# Splitixy — Architecture Notes

Written before the UI redesign / Trip Planner / Recurring Expenses work. Describes the
code as it stands in the working tree on 2026-12-15 (commit `8e6fb41` plus uncommitted
work-in-progress, see "Repository state" at the end).

## Stack

- Java 21 (runs on JDK 25), Spring Boot 3.5.4, Spring MVC + Thymeleaf, Spring Data JPA /
  Hibernate, Spring Security (session based, GitHub + Google OAuth2 login), Spring AI 1.1.8
  with Google GenAI (Gemini), Spring Mail (Resend SMTP), MySQL, Lombok, Maven wrapper.
- Frontend: server-rendered Thymeleaf, vanilla JS in `static/js/`, hand-written CSS in
  `static/css/`. **No Bootstrap.** Chart.js 4.4.8 is loaded from jsDelivr on the two chart
  pages. Plus Jakarta Sans is self-hosted (`static/css/fonts/`, OFL).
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

### JSON endpoints

| Method | Path | Controller | Used by |
|---|---|---|---|
| POST | `/group/{groupId}/settlements/{receiverId}` | SettlementPaymentController | `static/js/settlements.js` — form-encoded `amount?`, `transactionReference`, `_csrf` → settlement JSON |
| GET | `/group/{groupId}/settlements/{receiverId}/confirmation` | SettlementPaymentController | `settlements.js` — current debt for the confirm dialog |
| POST | `/group/{groupId}/reminders` | EmailReminderController | `static/js/reminders.js` — form-encoded `debtorId?`, `creditorId?`, `_csrf` → `{message}` |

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

## Spending analytics and insights

- `SpendingAnalyticsService.analyze(userId, start, end, period)` → `SpendingInsightsDto`:
  personal share per category, month trend (6 months history), comparison with the previous
  period, totals paid vs. share, unusual expenses; only INR expenses; flags incomplete data.
- `AiSpendingInsightsService.generate(dto)` sends **only the computed metrics** to Gemini
  and rejects AI output containing invented numbers.
- `/spending-insights` shows both the charts (analytics) and the optional AI commentary on
  one page — "Analytics" and "Smart Spending Insights" are the same feature today.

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

- 22 test classes, 84 tests, all green on the working tree (`./mvnw -o clean verify`).
- Mostly plain JUnit + Mockito unit tests of controllers/services, plus template-rendering
  tests using a standalone `SpringTemplateEngine` (`*TemplateTest`).
- `SplitixyWebApplicationTests.contextLoads` is a full `@SpringBootTest` — it needs a
  reachable MySQL at `SPRING_DATASOURCE_URL` (default `localhost:3306/splitixy`) and will
  apply `ddl-auto=update` to it.

## Images

- Pokémon PNGs in `static/images/` (celebi, darkrai, eevee, gardevoir, greninja, lucario,
  lugia, mew, necrozma, oshawott, scizor, snorlax, yveltal) are **not referenced** by any
  template or stylesheet at `HEAD` or in the working tree. `energy-cracks.svg` is referenced
  only by the committed `style.css`; `splitixy-mark.svg` by committed templates. The working
  tree replaces both with `images/brand/splitixy-*.svg`.

## Sidebar feature mapping

| Sidebar item | Status | Route(s) today |
|---|---|---|
| Dashboard | exists | `/dashboard` |
| Groups | exists | `/my-groups`, `/create-group`, `/group/{id}` |
| Expenses | partially exists | `/history` (personal history); adding is per group (`/group/{id}/expense/add`) — no group picker entry point |
| Trip Planner | missing | — |
| Recurring Expenses | missing | — |
| Budgets | partially exists | per group `/group/{id}/budgets`; no cross-group overview |
| Analytics | exists (shared) | `/spending-insights` charts section |
| Payment History | exists | `/payment-history` |
| AI Expense Assistant | partially exists | per group `/group/{id}/expense/assistant`; needs a group picker for a global link |
| AI Receipt Scanner | exists | `/receipt-scanner` |
| Smart Spending Insights | exists (shared) | `/spending-insights` AI section (`POST /spending-insights/ai`) |
| Notifications | missing | data exists: active `BudgetAlert`s, debts from `BalanceService` |
| Profile | exists | `/profile` |
| Settings | missing | very few real user-level options exist (no stored preferences; currency fixed to INR; email simulation is a server setting) |

## Repository state at the time of writing

`HEAD` (`8e6fb41`) contains `GroupBudgetController`, `SpendingInsightsController` and the
`/payment-history` controller, but **not** their templates (`group-budgets.html`,
`group-budget-form.html`, `group-budget-dashboard.html`, `spending-insights.html`,
`payment-history.html`). Those, a partial redesign (layout fragments, brand SVGs,
self-hosted font, rewritten `style.css`, deleted `theme.css`/`dashboard.css`/`home.css`/
`register.css`/`splitixy-mark.svg`) and 8 additional test classes exist only as
uncommitted changes in the working tree. The notes above describe the working tree.
