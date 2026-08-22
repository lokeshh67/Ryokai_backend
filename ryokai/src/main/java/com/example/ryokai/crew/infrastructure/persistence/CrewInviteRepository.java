package com.example.ryokai.crew.infrastructure.persistence;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.example.ryokai.crew.domain.CrewInvite;

public interface CrewInviteRepository extends JpaRepository<CrewInvite, UUID> {

    List<CrewInvite> findByCrew_Id(Long crewId);

    List<CrewInvite> findByEmail(String email);
}
