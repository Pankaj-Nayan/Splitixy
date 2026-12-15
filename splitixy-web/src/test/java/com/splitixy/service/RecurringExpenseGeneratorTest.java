package com.splitixy.service;

import com.splitixy.entity.Expense;
import com.splitixy.entity.ExpenseSplit;
import com.splitixy.entity.GroupMember;
import com.splitixy.entity.GroupMemberId;
import com.splitixy.entity.RecurringExpense;
import com.splitixy.entity.RecurringExpenseOccurrence;
import com.splitixy.entity.RecurringExpenseShare;
import com.splitixy.entity.User;
import com.splitixy.repository.ExpenseGroupRepository;
import com.splitixy.repository.ExpenseRepository;
import com.splitixy.repository.ExpenseSplitRepository;
import com.splitixy.repository.GroupMemberRepository;
import com.splitixy.repository.RecurringExpenseOccurrenceRepository;
import com.splitixy.repository.RecurringExpenseRepository;
import com.splitixy.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Runs the real generator, ExpenseService and BalanceService against in-memory repositories.
 */
class RecurringExpenseGeneratorTest {

    private static final int GROUP = 5;
    private static final int ASHA = 1;
    private static final int RAVI = 2;
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 15);

    private final Map<Integer, RecurringExpense> schedules = new HashMap<>();
    private final List<RecurringExpenseOccurrence> occurrences = new ArrayList<>();
    private final List<Expense> expenses = new ArrayList<>();
    private final List<ExpenseSplit> splits = new ArrayList<>();
    private final List<GroupMember> members = new ArrayList<>();
    private final AtomicInteger ids = new AtomicInteger(100);

    private RecurringExpenseGenerator generator;
    private BalanceService balanceService;

    @BeforeEach
    void setUp() {
        members.add(member(ASHA));
        members.add(member(RAVI));

        RecurringExpenseRepository scheduleRepository = mock(RecurringExpenseRepository.class);
        when(scheduleRepository.findDueIds(any(), any())).thenAnswer(call -> schedules.values().stream()
                .filter(s -> s.getStatus() == call.getArgument(0))
                .filter(s -> s.getNextOccurrenceDate() != null
                        && !s.getNextOccurrenceDate().isAfter(call.getArgument(1)))
                .map(RecurringExpense::getRecurringExpenseId)
                .sorted()
                .toList());
        when(scheduleRepository.findById(anyInt())).thenAnswer(call ->
                Optional.ofNullable(schedules.get(call.<Integer>getArgument(0))));
        when(scheduleRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(scheduleRepository.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));

        RecurringExpenseOccurrenceRepository occurrenceRepository = mock(RecurringExpenseOccurrenceRepository.class);
        when(occurrenceRepository.existsByRecurringExpenseIdAndOccurrenceDate(anyInt(), any())).thenAnswer(call ->
                occurrences.stream().anyMatch(o -> o.getRecurringExpenseId().equals(call.getArgument(0))
                        && o.getOccurrenceDate().equals(call.getArgument(1))));
        when(occurrenceRepository.saveAndFlush(any())).thenAnswer(call -> {
            RecurringExpenseOccurrence occurrence = call.getArgument(0);
            boolean duplicate = occurrences.stream().anyMatch(o ->
                    o.getRecurringExpenseId().equals(occurrence.getRecurringExpenseId())
                            && o.getOccurrenceDate().equals(occurrence.getOccurrenceDate()));
            if (duplicate) {
                throw new DataIntegrityViolationException("uk_recurring_occurrence");
            }
            occurrences.add(occurrence);
            return occurrence;
        });

        ExpenseRepository expenseRepository = mock(ExpenseRepository.class);
        when(expenseRepository.save(any(Expense.class))).thenAnswer(call -> {
            Expense expense = call.getArgument(0);
            expense.setExpenseId(ids.incrementAndGet());
            expenses.add(expense);
            return expense;
        });
        when(expenseRepository.findByGroupIdOrderByExpenseDateDescExpenseIdDesc(GROUP)).thenAnswer(call ->
                expenses.stream().sorted(Comparator.comparing(Expense::getExpenseDate).reversed()).toList());

        ExpenseSplitRepository splitRepository = mock(ExpenseSplitRepository.class);
        when(splitRepository.save(any(ExpenseSplit.class))).thenAnswer(call -> {
            splits.add(call.getArgument(0));
            return call.getArgument(0);
        });
        when(splitRepository.findByExpenseId(anyInt())).thenAnswer(call -> splits.stream()
                .filter(split -> split.getExpenseId().equals(call.getArgument(0))).toList());

        GroupMemberRepository memberRepository = mock(GroupMemberRepository.class);
        when(memberRepository.findByIdGroupId(GROUP)).thenAnswer(call -> List.copyOf(members));
        when(memberRepository.existsById(any(GroupMemberId.class))).thenAnswer(call ->
                members.stream().anyMatch(m -> m.getId().equals(call.getArgument(0))));

        UserRepository userRepository = mock(UserRepository.class);
        when(userRepository.findAllById(any())).thenAnswer(call -> {
            List<User> users = new ArrayList<>();
            for (Integer id : call.<Iterable<Integer>>getArgument(0)) {
                users.add(user(id));
            }
            return users;
        });

        ExpenseGroupRepository groupRepository = mock(ExpenseGroupRepository.class);
        ExpenseService expenseService = new ExpenseService(expenseRepository, splitRepository, memberRepository,
                groupRepository, mock(UserService.class));
        RecurringExpenseService recurringService = new RecurringExpenseService(scheduleRepository,
                occurrenceRepository, expenseRepository, memberRepository, groupRepository, userRepository);
        generator = new RecurringExpenseGenerator(scheduleRepository, occurrenceRepository, recurringService,
                expenseService, mock(PlatformTransactionManager.class));
        balanceService = new BalanceService(expenseService, splitRepository, memberRepository, userRepository,
                groupRepository);
    }

    @Test
    void catchesUpMissedOccurrencesInDateOrder() {
        RecurringExpense rent = schedule(1, RecurringExpense.Frequency.MONTHLY, LocalDate.of(2026, 9, 30), "3000.00");

        RecurringExpenseGenerator.RunResult result = generator.runDue(TODAY);

        assertEquals(3, result.generated());
        assertEquals(List.of(LocalDate.of(2026, 9, 30), LocalDate.of(2026, 10, 30), LocalDate.of(2026, 11, 30)),
                occurrences.stream().map(RecurringExpenseOccurrence::getOccurrenceDate).toList());
        assertEquals(LocalDate.of(2026, 12, 30), rent.getNextOccurrenceDate());
        assertEquals(LocalDate.of(2026, 11, 30), rent.getLastGeneratedDate());
        assertEquals(3, rent.getNextIndex());
        Expense first = expenses.getFirst();
        assertEquals(1, first.getRecurringExpenseId());
        assertEquals(LocalDate.of(2026, 9, 30).atStartOfDay(), first.getExpenseDate());
        assertEquals("Flat rent", first.getDescription());
        assertEquals(ASHA, first.getCreatedBy());
    }

    @Test
    void runningTwiceCreatesNoDuplicates() {
        schedule(1, RecurringExpense.Frequency.MONTHLY, LocalDate.of(2026, 11, 15), "3000.00");

        assertEquals(2, generator.runDue(TODAY).generated());
        assertEquals(0, generator.runDue(TODAY).generated());

        assertEquals(2, expenses.size());
        assertEquals(2, occurrences.size());
    }

    @Test
    void anOccurrenceAlreadyRecordedIsSkippedNotRepeated() {
        RecurringExpense rent = schedule(1, RecurringExpense.Frequency.MONTHLY, LocalDate.of(2026, 12, 1), "3000.00");
        occurrences.add(new RecurringExpenseOccurrence(1, LocalDate.of(2026, 12, 1), 55));

        RecurringExpenseGenerator.RunResult result = generator.runDue(TODAY);

        assertEquals(0, result.generated());
        assertTrue(expenses.isEmpty());
        assertEquals(LocalDate.of(2027, 1, 1), rent.getNextOccurrenceDate());
    }

    @Test
    void pausedAndCancelledSchedulesAreSkipped() {
        RecurringExpense paused = schedule(1, RecurringExpense.Frequency.DAILY, LocalDate.of(2026, 12, 10), "100.00");
        paused.setStatus(RecurringExpense.Status.PAUSED);
        RecurringExpense cancelled = schedule(2, RecurringExpense.Frequency.DAILY, LocalDate.of(2026, 12, 10), "100.00");
        cancelled.setStatus(RecurringExpense.Status.CANCELLED);

        assertEquals(0, generator.runDue(TODAY).generated());
        assertTrue(expenses.isEmpty());
    }

    @Test
    void schedulesEndAfterTheirEndDate() {
        RecurringExpense gym = schedule(1, RecurringExpense.Frequency.MONTHLY, LocalDate.of(2026, 9, 30), "900.00");
        gym.setEndDate(LocalDate.of(2026, 11, 1));

        RecurringExpenseGenerator.RunResult result = generator.runDue(TODAY);

        assertEquals(2, result.generated());
        assertEquals(RecurringExpense.Status.ENDED, gym.getStatus());
        assertNull(gym.getNextOccurrenceDate());
        assertEquals(0, generator.runDue(TODAY).generated());
    }

    @Test
    void pausesAndExplainsWhenAParticipantLeftTheGroup() {
        RecurringExpense rent = schedule(1, RecurringExpense.Frequency.MONTHLY, LocalDate.of(2026, 12, 1), "3000.00");
        members.removeIf(member -> member.getId().getUserId() == RAVI);

        RecurringExpenseGenerator.RunResult result = generator.runDue(TODAY);

        assertEquals(0, result.generated());
        assertEquals(1, result.paused());
        assertEquals(RecurringExpense.Status.PAUSED, rent.getStatus());
        assertTrue(rent.isPausedBySystem());
        assertEquals("User 2 has left the group", rent.getStatusReason());
        assertTrue(expenses.isEmpty());
    }

    @Test
    void generatedExpensesUpdateGroupBalances() {
        schedule(1, RecurringExpense.Frequency.MONTHLY, LocalDate.of(2026, 11, 15), "3000.00");
        RecurringExpense wifi = schedule(2, RecurringExpense.Frequency.MONTHLY, LocalDate.of(2026, 12, 5), "999.00");
        wifi.setPaidBy(RAVI);
        wifi.setSplitType("CUSTOM");
        wifi.getShares().clear();
        wifi.getShares().add(new RecurringExpenseShare(ASHA, new BigDecimal("600.00")));
        wifi.getShares().add(new RecurringExpenseShare(RAVI, new BigDecimal("399.00")));

        generator.runDue(TODAY);
        Map<Integer, BigDecimal> balances = balanceService.calculateBalances(GROUP);

        // Rent: Asha paid 2 x 3000, each owes 1500 per month -> Asha +3000, Ravi -3000.
        // Wi-Fi: Ravi paid 999, Asha owes 600 -> Asha -600, Ravi +600.
        assertEquals(new BigDecimal("2400.00"), balances.get(ASHA));
        assertEquals(new BigDecimal("-2400.00"), balances.get(RAVI));
    }

    private RecurringExpense schedule(int id, RecurringExpense.Frequency frequency, LocalDate start, String amount) {
        RecurringExpense schedule = new RecurringExpense();
        schedule.setRecurringExpenseId(id);
        schedule.setGroupId(GROUP);
        schedule.setDescription(id == 1 ? "Flat rent" : "Wi-Fi");
        schedule.setAmount(new BigDecimal(amount));
        schedule.setCategory("Utilities");
        schedule.setPaidBy(ASHA);
        schedule.setSplitType("EQUAL");
        schedule.getShares().add(new RecurringExpenseShare(ASHA, null));
        schedule.getShares().add(new RecurringExpenseShare(RAVI, null));
        schedule.setFrequency(frequency);
        schedule.setIntervalCount(1);
        schedule.setStartDate(start);
        schedule.setAnchorDate(start);
        schedule.setNextIndex(0);
        schedule.setNextOccurrenceDate(start);
        schedule.setStatus(RecurringExpense.Status.ACTIVE);
        schedule.setCreatedBy(ASHA);
        schedules.put(id, schedule);
        return schedule;
    }

    private static GroupMember member(int userId) {
        GroupMember member = new GroupMember();
        member.setId(new GroupMemberId(GROUP, userId));
        return member;
    }

    private static User user(int id) {
        User user = new User();
        user.setId(id);
        user.setFullName("User " + id);
        return user;
    }
}
