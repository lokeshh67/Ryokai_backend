package com.example.ryokai.organization.membership.infrastructure.persistence;

import com.example.ryokai.organization.membership.domain.RequestStatus;

import com.example.ryokai.organization.membership.domain.ExitRequest;
import com.example.ryokai.organization.core.domain.Organization;
import com.example.ryokai.user.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface ExitRequestRepository extends JpaRepository<ExitRequest, Long> {
    List<ExitRequest> findByOrganizationId(Long orgId);
    List<ExitRequest> findByOrganizationIdAndStatusIn(Long orgId, List<RequestStatus> statuses);
    Optional<ExitRequest> findByUserAndOrganizationAndStatus(User user, Organization org, RequestStatus status);
    List<ExitRequest> findByUserAndOrganizationAndStatusIn(User user, Organization org, List<RequestStatus> statuses);
    boolean existsByUserAndOrganizationAndStatus(User user, Organization org, RequestStatus status);
    boolean existsByUserIdAndOrganizationIdAndStatusIn(Long userId, Long orgId, List<RequestStatus> statuses);
}
