package com.example.ryokai.whiteboard.infrastructure;

import org.springframework.data.jpa.repository.JpaRepository;

import com.example.ryokai.whiteboard.domain.Whiteboard;

import java.util.List;

public interface WhiteboardRepository extends JpaRepository<Whiteboard, Long> {
    List<Whiteboard> findByCrewIdOrderByUpdatedAtDesc(Long crewId);
}
