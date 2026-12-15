package com.splitixy.service;

import com.splitixy.entity.Expense;
import com.splitixy.entity.RecurringExpense;
import com.splitixy.entity.RecurringExpenseOccurrence;
import com.splitixy.entity.RecurringExpenseShare;
import com.splitixy.repository.RecurringExpenseOccurrenceRepository;
import com.splitixy.repository.RecurringExpenseRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Creates the expenses that recurring schedules owe, up to and including {@code today}.
 *
 * Each occurrence runs in its own transaction: the expense (through ExpenseService, so the usual
 * validation and split arithmetic apply), its occurrence row and the schedule's advance commit
 * together or not at all. The unique (schedule, date) key on occurrences and the schedule's
 * {@code @Version} mean a second, concurrent or repeated run cannot create a duplicate.
 * Missed occurrences (e.g. while the app was down) are caught up in date order.
 */
@Service
public class RecurringExpenseGenerator {

    /** Safety cap per schedule per run; the next run continues where this one stopped. */
    static final int MAX_CATCH_UP_PER_RUN = 400;

    private static final Logger log = LoggerFactory.getLogger(RecurringExpenseGenerator.class);

    private final RecurringExpenseRepository scheduleRepository;
    private final RecurringExpenseOccurrenceRepository occurrenceRepository;
    private final RecurringExpenseService recurringExpenseService;
    private final ExpenseService expenseService;
    private final TransactionTemplate transactions;

    public RecurringExpenseGenerator(
            RecurringExpenseRepository scheduleRepository,
            RecurringExpenseOccurrenceRepository occurrenceRepository,
            RecurringExpenseService recurringExpenseService,
            ExpenseService expenseService,
            PlatformTransactionManager transactionManager) {
        this.scheduleRepository = scheduleRepository;
        this.occurrenceRepository = occurrenceRepository;
        this.recurringExpenseService = recurringExpenseService;
        this.expenseService = expenseService;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public RunResult runDue(LocalDate today) {
        int generated = 0;
        int paused = 0;
        int ended = 0;
        int failed = 0;
        for (Integer scheduleId : scheduleRepository.findDueIds(RecurringExpense.Status.ACTIVE, today)) {
            for (int i = 0; i < MAX_CATCH_UP_PER_RUN; i++) {
                Outcome outcome;
                try {
                    outcome = transactions.execute(status -> generateNext(scheduleId, today));
                } catch (OptimisticLockingFailureException | DataIntegrityViolationException concurrent) {
                    // Another run got there first; its result stands.
                    log.info("Recurring expense {} was processed concurrently; skipping", scheduleId);
                    break;
                } catch (RuntimeException exception) {
                    failed++;
                    log.warn("Recurring expense {} could not be generated: {}", scheduleId, exception.getMessage());
                    pauseAfterFailure(scheduleId, exception);
                    break;
                }
                if (outcome == Outcome.GENERATED) {
                    generated++;
                    continue;
                }
                if (outcome == Outcome.ALREADY_RECORDED) {
                    continue;
                }
                if (outcome == Outcome.PAUSED) {
                    paused++;
                } else if (outcome == Outcome.ENDED) {
                    ended++;
                }
                break;
            }
        }
        if (generated + paused + ended + failed > 0) {
            log.info("Recurring expenses: {} generated, {} paused, {} ended, {} failed", generated, paused, ended, failed);
        }
        return new RunResult(generated, paused, ended, failed);
    }

    Outcome generateNext(Integer scheduleId, LocalDate today) {
        RecurringExpense schedule = scheduleRepository.findById(scheduleId).orElse(null);
        if (schedule == null || schedule.getStatus() != RecurringExpense.Status.ACTIVE) {
            return Outcome.NOTHING_DUE;
        }
        LocalDate date = schedule.getNextOccurrenceDate();
        if (date == null || date.isAfter(today)) {
            return Outcome.NOTHING_DUE;
        }
        if (schedule.getEndDate() != null && date.isAfter(schedule.getEndDate())) {
            RecurringExpenseService.refreshNext(schedule);
            scheduleRepository.save(schedule);
            return Outcome.ENDED;
        }

        List<String> missing = recurringExpenseService.missingMembers(schedule);
        if (!missing.isEmpty()) {
            schedule.setStatus(RecurringExpense.Status.PAUSED);
            schedule.setPausedBySystem(true);
            schedule.setStatusReason(truncate(String.join(", ", missing)
                    + (missing.size() == 1 ? " has" : " have") + " left the group"));
            scheduleRepository.save(schedule);
            return Outcome.PAUSED;
        }

        if (occurrenceRepository.existsByRecurringExpenseIdAndOccurrenceDate(scheduleId, date)) {
            advance(schedule, date);
            return schedule.getStatus() == RecurringExpense.Status.ENDED ? Outcome.ENDED : Outcome.ALREADY_RECORDED;
        }

        Expense expense = new Expense();
        expense.setGroupId(schedule.getGroupId());
        expense.setPaidBy(schedule.getPaidBy());
        expense.setCreatedBy(schedule.getCreatedBy());
        expense.setAmount(schedule.getAmount());
        expense.setDescription(schedule.getDescription());
        expense.setCategory(schedule.getCategory());
        expense.setCurrency(schedule.getCurrency());
        expense.setExpenseDate(date.atStartOfDay());
        expense.setRecurringExpenseId(scheduleId);

        Set<Integer> participants = new LinkedHashSet<>();
        Map<Integer, BigDecimal> shares = new LinkedHashMap<>();
        for (RecurringExpenseShare share : schedule.getShares()) {
            participants.add(share.getUserId());
            if (share.getAmount() != null) {
                shares.put(share.getUserId(), share.getAmount());
            }
        }
        Expense saved = expenseService.createExpense(expense, schedule.getSplitType(), shares, participants);
        occurrenceRepository.saveAndFlush(new RecurringExpenseOccurrence(scheduleId, date, saved.getExpenseId()));
        advance(schedule, date);
        return Outcome.GENERATED;
    }

    private void advance(RecurringExpense schedule, LocalDate generatedDate) {
        schedule.setLastGeneratedDate(generatedDate);
        schedule.setNextIndex(schedule.getNextIndex() + 1);
        RecurringExpenseService.refreshNext(schedule);
        scheduleRepository.saveAndFlush(schedule);
    }

    private void pauseAfterFailure(Integer scheduleId, RuntimeException exception) {
        try {
            transactions.executeWithoutResult(status -> scheduleRepository.findById(scheduleId).ifPresent(schedule -> {
                if (schedule.getStatus() == RecurringExpense.Status.ACTIVE) {
                    schedule.setStatus(RecurringExpense.Status.PAUSED);
                    schedule.setPausedBySystem(true);
                    schedule.setStatusReason(truncate("Couldn't create the expense: "
                            + (exception.getMessage() == null ? "unexpected error" : exception.getMessage())));
                    scheduleRepository.save(schedule);
                }
            }));
        } catch (RuntimeException ignored) {
            log.warn("Recurring expense {} could not be paused after a failure", scheduleId);
        }
    }

    private static String truncate(String value) {
        return value.length() <= 255 ? value : value.substring(0, 252) + "...";
    }

    enum Outcome { GENERATED, ALREADY_RECORDED, NOTHING_DUE, PAUSED, ENDED }

    public record RunResult(int generated, int paused, int ended, int failed) {
    }
}
