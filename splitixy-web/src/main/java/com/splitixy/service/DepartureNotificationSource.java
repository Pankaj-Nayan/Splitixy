package com.splitixy.service;

import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.GroupDeparture;
import com.splitixy.entity.User;
import com.splitixy.repository.ExpenseGroupRepository;
import com.splitixy.repository.GroupDepartureRepository;
import com.splitixy.repository.GroupMemberRepository;
import com.splitixy.repository.UserRepository;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Tells remaining members when someone left one of their groups in the last 14 days. */
@Component
public class DepartureNotificationSource implements NotificationService.NotificationSource {

    static final int RECENT_DAYS = 14;

    private final GroupDepartureRepository departureRepository;
    private final GroupMemberRepository memberRepository;
    private final ExpenseGroupRepository groupRepository;
    private final UserRepository userRepository;

    public DepartureNotificationSource(
            GroupDepartureRepository departureRepository,
            GroupMemberRepository memberRepository,
            ExpenseGroupRepository groupRepository,
            UserRepository userRepository) {
        this.departureRepository = departureRepository;
        this.memberRepository = memberRepository;
        this.groupRepository = groupRepository;
        this.userRepository = userRepository;
    }

    @Override
    public List<NotificationService.Notification> notificationsFor(Integer userId) {
        List<Integer> groupIds = memberRepository.findByIdUserId(userId).stream()
                .map(member -> member.getId().getGroupId())
                .distinct()
                .toList();
        if (groupIds.isEmpty()) {
            return List.of();
        }
        List<GroupDeparture> departures = departureRepository.findByGroupIdInAndLeftAtAfterOrderByLeftAtDesc(
                        groupIds, LocalDateTime.now().minusDays(RECENT_DAYS)).stream()
                .filter(departure -> !departure.getUserId().equals(userId))
                .filter(departure -> !memberRepository.existsById(
                        new com.splitixy.entity.GroupMemberId(departure.getGroupId(), departure.getUserId())))
                .toList();
        if (departures.isEmpty()) {
            return List.of();
        }
        Map<Integer, String> groups = groupRepository.findAllById(groupIds).stream()
                .collect(Collectors.toMap(ExpenseGroup::getGroupId, ExpenseGroup::getGroupName));
        Map<Integer, User> users = userRepository.findAllById(
                        departures.stream().map(GroupDeparture::getUserId).distinct().toList()).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        return departures.stream()
                .map(departure -> {
                    User user = users.get(departure.getUserId());
                    String name = user == null ? "A member"
                            : user.getFullName() != null && !user.getFullName().isBlank() ? user.getFullName() : user.getEmail();
                    String group = groups.getOrDefault(departure.getGroupId(), "a group");
                    return new NotificationService.Notification(
                            NotificationService.Kind.GROUP,
                            NotificationService.Severity.INFO,
                            name + " left " + group,
                            "They were settled up when they left. Their past expenses stay in the group.",
                            null,
                            "/group/" + departure.getGroupId());
                })
                .toList();
    }
}
