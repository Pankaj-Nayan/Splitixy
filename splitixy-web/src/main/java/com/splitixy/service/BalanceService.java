package com.splitixy.service;

import com.splitixy.entity.Expense;
import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.ExpenseSplit;
import com.splitixy.entity.GroupMember;
import com.splitixy.entity.User;
import com.splitixy.repository.ExpenseGroupRepository;
import com.splitixy.repository.ExpenseSplitRepository;
import com.splitixy.repository.GroupMemberRepository;
import com.splitixy.repository.UserRepository;
import com.splitixy.repository.PaymentSettlementRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class BalanceService {

    private static final BigDecimal ZERO = new BigDecimal("0.00");

    private final ExpenseService expenseService;
    private final ExpenseSplitRepository expenseSplitRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final UserRepository userRepository;
    private final ExpenseGroupRepository expenseGroupRepository;
    private final PaymentSettlementRepository paymentSettlementRepository;

    public BalanceService(
            ExpenseService expenseService,
            ExpenseSplitRepository expenseSplitRepository,
            GroupMemberRepository groupMemberRepository,
            UserRepository userRepository,
            ExpenseGroupRepository expenseGroupRepository) {
        this(expenseService, expenseSplitRepository, groupMemberRepository,
                userRepository, expenseGroupRepository, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public BalanceService(
            ExpenseService expenseService,
            ExpenseSplitRepository expenseSplitRepository,
            GroupMemberRepository groupMemberRepository,
            UserRepository userRepository,
            ExpenseGroupRepository expenseGroupRepository,
            PaymentSettlementRepository paymentSettlementRepository) {
        this.expenseService = expenseService;
        this.expenseSplitRepository = expenseSplitRepository;
        this.groupMemberRepository = groupMemberRepository;
        this.userRepository = userRepository;
        this.expenseGroupRepository = expenseGroupRepository;
        this.paymentSettlementRepository = paymentSettlementRepository;
    }

    private com.splitixy.repository.GroupDepartureRepository groupDepartureRepository;

    /** Optional so existing constructors and tests keep working; when absent nobody counts as a former member. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setGroupDepartureRepository(
            com.splitixy.repository.GroupDepartureRepository groupDepartureRepository) {
        this.groupDepartureRepository = groupDepartureRepository;
    }

    public Map<Integer, BigDecimal> calculateBalances(Integer groupId) {
        Set<Integer> memberIds = memberIds(groupId);
        Set<Integer> formerIds = formerMemberIds(groupId, memberIds);
        Map<Integer, BigDecimal> balances = applyExpenses(
                union(memberIds, formerIds), expenseService.getExpensesByGroup(groupId));

        if (paymentSettlementRepository != null) {
            for (com.splitixy.entity.PaymentSettlement settlement :
                    paymentSettlementRepository.findByGroupIdAndStatusOrderBySettledAtDesc(groupId, "SUCCESS")) {
                BigDecimal amount = settlement.getAmount() == null
                        ? ZERO
                        : settlement.getAmount().setScale(2, RoundingMode.HALF_UP);
                if (amount.signum() <= 0) {
                    continue;
                }
                Integer payerId = settlement.getPayerId();
                Integer receiverId = settlement.getReceiverId();
                if (balances.containsKey(payerId)) {
                    balances.compute(payerId,
                            (id, balance) -> balance.add(amount));
                }
                if (balances.containsKey(receiverId)) {
                    balances.compute(receiverId,
                            (id, balance) -> balance.subtract(amount));
                }
            }
        }

        balances.replaceAll((id, amount) -> amount.setScale(2, RoundingMode.HALF_UP));
        dropSettledFormerMembers(balances, formerIds);
        return balances;
    }

    /**
     * Balances from a subset of a group's expenses (e.g. one trip), using the same
     * validation and arithmetic as {@link #calculateBalances(Integer)} but without
     * group-level payment settlements, which are not tied to individual expenses.
     */
    public Map<Integer, BigDecimal> calculateBalancesForExpenses(
            Integer groupId, List<Expense> expenses) {
        Set<Integer> memberIds = memberIds(groupId);
        Set<Integer> formerIds = formerMemberIds(groupId, memberIds);
        Map<Integer, BigDecimal> balances = applyExpenses(union(memberIds, formerIds), expenses);
        balances.replaceAll((id, amount) -> amount.setScale(2, RoundingMode.HALF_UP));
        dropSettledFormerMembers(balances, formerIds);
        return balances;
    }

    /** Who-owes-whom for a subset of a group's expenses; see {@link #calculateBalancesForExpenses}. */
    public List<Debt> calculateDebtsForExpenses(Integer groupId, List<Expense> expenses) {
        return debtsFrom(groupId, calculateBalancesForExpenses(groupId, expenses));
    }

    /** People who left the group through the leave action and are not members again. */
    private Set<Integer> formerMemberIds(Integer groupId, Set<Integer> memberIds) {
        if (groupDepartureRepository == null) {
            return Set.of();
        }
        return groupDepartureRepository.findByGroupId(groupId).stream()
                .map(com.splitixy.entity.GroupDeparture::getUserId)
                .filter(id -> !memberIds.contains(id))
                .collect(Collectors.toSet());
    }

    private static Set<Integer> union(Set<Integer> first, Set<Integer> second) {
        if (second.isEmpty()) {
            return first;
        }
        Set<Integer> all = new HashSet<>(first);
        all.addAll(second);
        return all;
    }

    /** Former members are settled when they leave, so they only appear if something changed since. */
    private static void dropSettledFormerMembers(Map<Integer, BigDecimal> balances, Set<Integer> formerIds) {
        formerIds.forEach(id -> balances.computeIfPresent(id,
                (key, amount) -> amount.signum() == 0 ? null : amount));
    }

    private Set<Integer> memberIds(Integer groupId) {
        return groupMemberRepository.findByIdGroupId(groupId).stream()
                .map(member -> member.getId().getUserId())
                .collect(Collectors.toSet());
    }

    private Map<Integer, BigDecimal> applyExpenses(Set<Integer> memberIds, List<Expense> expenses) {
        Map<Integer, BigDecimal> balances = new LinkedHashMap<>();
        memberIds.stream().sorted().forEach(id -> balances.put(id, ZERO));

        for (Expense expense : expenses) {
            if (expense.getAmount() == null
                    || expense.getAmount().setScale(2, RoundingMode.HALF_UP).signum() <= 0
                    || expense.getPaidBy() == null
                    || !memberIds.contains(expense.getPaidBy())) {
                throw incompleteExpense("the payer or total is invalid");
            }

            List<ExpenseSplit> splits =
                    expenseSplitRepository.findByExpenseId(expense.getExpenseId());
            if (splits == null || splits.isEmpty()) {
                throw incompleteExpense("member shares have not been recorded");
            }

            BigDecimal shareTotal = ZERO;
            Set<Integer> splitUserIds = new HashSet<>();
            for (ExpenseSplit split : splits) {
                if (split.getAmountOwed() == null
                        || split.getAmountOwed().signum() < 0
                        || !memberIds.contains(split.getUserId())
                        || !splitUserIds.add(split.getUserId())) {
                    throw incompleteExpense("a member share is invalid");
                }
                BigDecimal shareAmount =
                        split.getAmountOwed().setScale(2, RoundingMode.HALF_UP);
                shareTotal = shareTotal.add(shareAmount);
                balances.compute(
                        split.getUserId(),
                        (id, balance) -> balance.subtract(shareAmount));
            }
            BigDecimal amount = expense.getAmount().setScale(2, RoundingMode.HALF_UP);
            if (shareTotal.compareTo(amount) != 0) {
                throw incompleteExpense("member shares do not equal the total");
            }
            balances.compute(
                    expense.getPaidBy(),
                    (id, balance) -> balance.add(amount));
        }
        return balances;
    }

    public List<Debt> calculateDebts(Integer groupId) {
        return debtsFrom(groupId, calculateBalances(groupId));
    }

    private List<Debt> debtsFrom(Integer groupId, Map<Integer, BigDecimal> balances) {
        if (balances.values().stream().reduce(ZERO, BigDecimal::add).signum() != 0) {
            throw new IncompleteExpenseDataException(
                    "Group balances do not reconcile; review the stored expense shares.");
        }

        List<PartyBalance> debtors = new ArrayList<>();
        List<PartyBalance> creditors = new ArrayList<>();
        for (Map.Entry<Integer, BigDecimal> entry : balances.entrySet()) {
            if (entry.getValue().signum() < 0) {
                debtors.add(new PartyBalance(
                        entry.getKey(), entry.getValue().negate(), displayName(entry.getKey())));
            } else if (entry.getValue().signum() > 0) {
                creditors.add(new PartyBalance(
                        entry.getKey(), entry.getValue(), displayName(entry.getKey())));
            }
        }
        Comparator<PartyBalance> largestFirst =
                Comparator.comparing(PartyBalance::amount).reversed()
                        .thenComparing(PartyBalance::userId);
        debtors.sort(largestFirst);
        creditors.sort(largestFirst);

        ExpenseGroup group = expenseGroupRepository.findById(groupId).orElse(null);
        String groupName = group == null ? "Unavailable group" : group.getGroupName();
        List<Debt> debts = new ArrayList<>();
        int debtorIndex = 0;
        int creditorIndex = 0;
        while (debtorIndex < debtors.size() && creditorIndex < creditors.size()) {
            PartyBalance debtor = debtors.get(debtorIndex);
            PartyBalance creditor = creditors.get(creditorIndex);
            BigDecimal amount = debtor.amount().min(creditor.amount())
                    .setScale(2, RoundingMode.HALF_UP);
            if (amount.signum() > 0) {
                debts.add(new Debt(
                        groupId,
                        debtor.userId(),
                        creditor.userId(),
                        debtor.name(),
                        creditor.name(),
                        groupName,
                        amount));
            }
            debtors.set(debtorIndex, debtor.withAmount(debtor.amount().subtract(amount)));
            creditors.set(creditorIndex, creditor.withAmount(creditor.amount().subtract(amount)));
            if (debtors.get(debtorIndex).amount().signum() == 0) {
                debtorIndex++;
            }
            if (creditors.get(creditorIndex).amount().signum() == 0) {
                creditorIndex++;
            }
        }
        if (debtorIndex != debtors.size() || creditorIndex != creditors.size()) {
            throw new IncompleteExpenseDataException(
                    "Settlement amounts could not be reconciled to the cent.");
        }
        return debts;
    }

    public PersonalSummary calculatePersonalSummary(Integer userId) {
        List<Integer> groupIds = groupMemberRepository.findByIdUserId(userId)
                .stream()
                .map(membership -> membership.getId().getGroupId())
                .distinct()
                .toList();

        BigDecimal totalPaid = ZERO;
        BigDecimal personalShares = ZERO;
        boolean complete = true;
        BigDecimal totalOwed = ZERO;
        BigDecimal totalReceivable = ZERO;
        List<Integer> validGroupIds = new ArrayList<>();
        BigDecimal netBalance = ZERO;
        for (Integer groupId : groupIds) {
            try {
                BigDecimal balance = calculateBalances(groupId).getOrDefault(userId, ZERO);
                validGroupIds.add(groupId);
                netBalance = netBalance.add(balance);
                if (balance.signum() < 0) {
                    totalOwed = totalOwed.add(balance.negate());
                } else {
                    totalReceivable = totalReceivable.add(balance);
                }
            } catch (IncompleteExpenseDataException exception) {
                complete = false;
            }
        }
        for (Expense expense : expenseService.getExpensesForGroups(validGroupIds)) {
            if (userId.equals(expense.getPaidBy())) {
                totalPaid = totalPaid.add(
                        expense.getAmount().setScale(2, RoundingMode.HALF_UP));
            }
            for (ExpenseSplit share :
                    expenseSplitRepository.findByExpenseId(expense.getExpenseId())) {
                if (userId.equals(share.getUserId())) {
                    personalShares = personalShares.add(
                            share.getAmountOwed().setScale(2, RoundingMode.HALF_UP));
                }
            }
        }
        return new PersonalSummary(
                totalPaid.setScale(2, RoundingMode.HALF_UP),
                personalShares.setScale(2, RoundingMode.HALF_UP),
                totalOwed.setScale(2, RoundingMode.HALF_UP),
                totalReceivable.setScale(2, RoundingMode.HALF_UP),
                netBalance.setScale(2, RoundingMode.HALF_UP),
                complete);
    }

    private IncompleteExpenseDataException incompleteExpense(String reason) {
        return new IncompleteExpenseDataException(
                "A stored expense is incomplete: " + reason + ".");
    }

    private String displayName(Integer userId) {
        return userRepository.findById(userId)
                .map(user -> user.getFullName() != null && !user.getFullName().isBlank()
                        ? user.getFullName()
                        : user.getEmail())
                .filter(name -> name != null && !name.isBlank())
                .orElse("Former member");
    }

    private record PartyBalance(Integer userId, BigDecimal amount, String name) {
        PartyBalance withAmount(BigDecimal nextAmount) {
            return new PartyBalance(userId, nextAmount, name);
        }
    }

    public static class IncompleteExpenseDataException extends RuntimeException {
        public IncompleteExpenseDataException(String message) {
            super(message);
        }
    }

    public static class PersonalSummary {
        private final BigDecimal totalPaid;
        private final BigDecimal personalShares;
        private final BigDecimal totalOwed;
        private final BigDecimal totalReceivable;
        private final BigDecimal netBalance;
        private final boolean complete;

        public PersonalSummary(
                BigDecimal totalPaid,
                BigDecimal personalShares,
                BigDecimal totalOwed,
                BigDecimal totalReceivable,
                BigDecimal netBalance,
                boolean complete) {
            this.totalPaid = totalPaid;
            this.personalShares = personalShares;
            this.totalOwed = totalOwed;
            this.totalReceivable = totalReceivable;
            this.netBalance = netBalance;
            this.complete = complete;
        }

        public BigDecimal getTotalPaid() {
            return totalPaid;
        }

        public BigDecimal getPersonalShares() {
            return personalShares;
        }

        public BigDecimal getTotalOwed() {
            return totalOwed;
        }

        public BigDecimal getTotalReceivable() {
            return totalReceivable;
        }

        public BigDecimal getNetBalance() {
            return netBalance;
        }

        public boolean isComplete() {
            return complete;
        }
    }

    public static class Debt {
        private final Integer groupId;
        private final Integer debtorId;
        private final Integer creditorId;
        private final String debtor;
        private final String creditor;
        private final String groupName;
        private final BigDecimal amount;

        public Debt(
                Integer groupId,
                Integer debtorId,
                Integer creditorId,
                String debtor,
                String creditor,
                String groupName,
                BigDecimal amount) {
            this.groupId = groupId;
            this.debtorId = debtorId;
            this.creditorId = creditorId;
            this.debtor = debtor;
            this.creditor = creditor;
            this.groupName = groupName;
            this.amount = amount;
        }

        public Integer getDebtorId() {
            return debtorId;
        }

        public Integer getGroupId() {
            return groupId;
        }

        public Integer getCreditorId() {
            return creditorId;
        }

        public String getDebtor() {
            return debtor;
        }

        public String getCreditor() {
            return creditor;
        }

        public String getGroupName() {
            return groupName;
        }

        public BigDecimal getAmount() {
            return amount;
        }
    }
}
