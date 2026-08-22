package com.example.ryokai.team.infrastructure.persistence;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.example.ryokai.team.domain.TeamMember;
import com.example.ryokai.team.domain.TeamMemberId;

public interface TeamMemberRepository extends JpaRepository<TeamMember, TeamMemberId> {

    List<TeamMember> findByIdTeamId(Long teamId);

    List<TeamMember> findByIdUserId(Long userId);

    boolean existsByIdTeamIdAndIdUserId(Long teamId, Long userId);
}
