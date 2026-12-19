package com.splitixy.repository;

import com.splitixy.entity.GroupMember;
import com.splitixy.entity.GroupMemberId;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface GroupMemberRepository
        extends JpaRepository<GroupMember, GroupMemberId> {
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query(value = "INSERT INTO group_members (group_id, user_id) VALUES (:groupId, :userId)", nativeQuery = true)
    void insertMember(Integer groupId, Integer userId);

    List<GroupMember> findByIdGroupId(Integer groupId);
    List<GroupMember> findByIdUserId(Integer userId);

}