package com.splitixy.service;

import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.GroupDeparture;
import com.splitixy.entity.GroupMemberId;
import com.splitixy.entity.RecurringExpense;
import com.splitixy.entity.Trip;
import com.splitixy.entity.User;
import com.splitixy.repository.ExpenseGroupRepository;
import com.splitixy.repository.GroupDepartureRepository;
import com.splitixy.repository.GroupMemberRepository;
import com.splitixy.repository.RecurringExpenseRepository;
import com.splitixy.repository.TripRepository;
import com.splitixy.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Leaving a group. A member may leave once their balance in the group is exactly zero; the
 * group's creator can't leave because nobody else could manage the group. Past expenses stay;
 * a {@link GroupDeparture} lets balance calculations accept the former member on them.
 */
@Service
public class GroupLeaveService {

    private final ExpenseGroupRepository groupRepository;
    private final GroupMemberRepository memberRepository;
    private final GroupDepartureRepository departureRepository;
    private final BalanceService balanceService;
    private final TripRepository tripRepository;
    private final RecurringExpenseRepository recurringRepository;
    private final UserRepository userRepository;

    public GroupLeaveService(
            ExpenseGroupRepository groupRepository,
            GroupMemberRepository memberRepository,
            GroupDepartureRepository departureRepository,
            BalanceService balanceService,
            TripRepository tripRepository,
            RecurringExpenseRepository recurringRepository,
            UserRepository userRepository) {
        this.groupRepository = groupRepository;
        this.memberRepository = memberRepository;
        this.departureRepository = departureRepository;
        this.balanceService = balanceService;
        this.tripRepository = tripRepository;
        this.recurringRepository = recurringRepository;
        this.userRepository = userRepository;
    }

    /** Whether the user could leave right now, and if not, why. */
    @Transactional(readOnly = true)
    public LeaveCheck check(Integer groupId, Integer userId) {
        ExpenseGroup group = groupRepository.findById(groupId).orElse(null);
        return check(group, userId);
    }

    /**
     * Leaves the group. Locks the group row first, like settlements do, so a payment or
     * another change can't slip in between the balance check and the removal.
     */
    @Transactional
    public Result leave(Integer groupId, Integer userId) {
        ExpenseGroup group = groupRepository.findByIdForUpdate(groupId).orElse(null);
        LeaveCheck check = check(group, userId);
        if (!check.allowed()) {
            throw new IllegalArgumentException(check.reason());
        }

        memberRepository.deleteById(new GroupMemberId(groupId, userId));
        GroupDeparture departure = departureRepository.findByGroupIdAndUserId(groupId, userId)
                .orElseGet(() -> new GroupDeparture(groupId, userId, null));
        departure.setLeftAt(LocalDateTime.now());
        departureRepository.save(departure);

        int tripsLeft = 0;
        for (Trip trip : tripRepository.findByGroup_GroupIdOrderByStartDateDescTripIdDesc(groupId)) {
            if (trip.getParticipants().removeIf(participant -> userId.equals(participant.getUserId()))) {
                tripsLeft++;
            }
        }

        String name = nameOf(userId);
        int paused = 0;
        for (RecurringExpense schedule : recurringRepository
                .findByGroupIdInOrderByNextOccurrenceDateAscRecurringExpenseIdAsc(List.of(groupId))) {
            boolean involved = userId.equals(schedule.getPaidBy())
                    || schedule.getShares().stream().anyMatch(share -> userId.equals(share.getUserId()));
            if (involved && schedule.getStatus() == RecurringExpense.Status.ACTIVE) {
                schedule.setStatus(RecurringExpense.Status.PAUSED);
                schedule.setPausedBySystem(true);
                schedule.setStatusReason(name + " has left the group");
                paused++;
            }
        }
        return new Result(group.getGroupName(), tripsLeft, paused);
    }

    private LeaveCheck check(ExpenseGroup group, Integer userId) {
        if (group == null || userId == null
                || !memberRepository.existsById(new GroupMemberId(group.getGroupId(), userId))) {
            return LeaveCheck.no("You are not a member of this group.");
        }
        if (Objects.equals(group.getCreatedBy(), userId)) {
            return LeaveCheck.no("You created this group, so you can't leave it: nobody else could manage it.");
        }
        Map<Integer, BigDecimal> balances;
        try {
            balances = balanceService.calculateBalances(group.getGroupId());
        } catch (BalanceService.IncompleteExpenseDataException exception) {
            return LeaveCheck.no("The group's balances can't be worked out right now, so it isn't safe to leave. "
                    + exception.getMessage());
        }
        BigDecimal balance = balances.getOrDefault(userId, BigDecimal.ZERO);
        if (balance.signum() < 0) {
            return LeaveCheck.no("You still owe ₹" + money(balance.negate()) + " in this group. Settle up before leaving.");
        }
        if (balance.signum() > 0) {
            return LeaveCheck.no("You're still owed ₹" + money(balance) + " in this group. Get settled up before leaving.");
        }
        return new LeaveCheck(true, null);
    }

    private String nameOf(Integer userId) {
        return userRepository.findById(userId)
                .map(User::getFullName)
                .filter(name -> name != null && !name.isBlank())
                .orElseGet(() -> userRepository.findById(userId).map(User::getEmail).orElse("A member"));
    }

    private static String money(BigDecimal amount) {
        java.text.DecimalFormat format = new java.text.DecimalFormat("#,##0.00",
                java.text.DecimalFormatSymbols.getInstance(java.util.Locale.ROOT));
        return format.format(amount);
    }

    public record LeaveCheck(boolean allowed, String reason) {
        static LeaveCheck no(String reason) {
            return new LeaveCheck(false, reason);
        }
    }

    public record Result(String groupName, int tripsLeft, int schedulesPaused) {
    }
}
