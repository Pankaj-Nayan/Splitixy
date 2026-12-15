package com.splitixy.repository;

import com.splitixy.entity.Trip;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface TripRepository extends JpaRepository<Trip, Integer> {

    List<Trip> findByGroup_GroupIdInOrderByStartDateDescTripIdDesc(Collection<Integer> groupIds);

    List<Trip> findByGroup_GroupIdOrderByStartDateDescTripIdDesc(Integer groupId);
}
