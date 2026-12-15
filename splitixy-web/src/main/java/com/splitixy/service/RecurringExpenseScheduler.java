package com.splitixy.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/**
 * Runs the recurring-expense generator shortly after startup (catching up anything missed while
 * the app was down) and then every {@code splitixy.recurring.scheduler-interval} milliseconds.
 * Set {@code splitixy.recurring.enabled=false} to turn it off.
 */
@Component
@ConditionalOnProperty(name = "splitixy.recurring.enabled", havingValue = "true", matchIfMissing = true)
public class RecurringExpenseScheduler {

    private static final Logger log = LoggerFactory.getLogger(RecurringExpenseScheduler.class);

    private final RecurringExpenseGenerator generator;

    public RecurringExpenseScheduler(RecurringExpenseGenerator generator) {
        this.generator = generator;
    }

    @Scheduled(initialDelayString = "${splitixy.recurring.initial-delay:10000}",
            fixedDelayString = "${splitixy.recurring.scheduler-interval:900000}")
    public void run() {
        try {
            generator.runDue(LocalDate.now());
        } catch (RuntimeException exception) {
            // Never let one bad run stop future runs.
            log.error("Recurring expense run failed", exception);
        }
    }
}
