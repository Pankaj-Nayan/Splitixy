package com.splitixy.repository;

import com.splitixy.entity.GroupDeparture;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface GroupDepartureRepository extends JpaRepository<GroupDeparture, Integer> {

    List<GroupDeparture> findByGroupId(Integer groupId);

    Optional<GroupDeparture> findByGroupIdAndUserId(Integer groupId, Integer userId);

    List<GroupDeparture> findByGroupIdInAndLeftAtAfterOrderByLeftAtDesc(Collection<Integer> groupIds, LocalDateTime after);
}
