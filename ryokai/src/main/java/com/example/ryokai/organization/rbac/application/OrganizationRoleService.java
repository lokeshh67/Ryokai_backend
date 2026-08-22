package com.example.ryokai.organization.rbac.application;

import com.example.ryokai.user.domain.User;
import com.example.ryokai.organization.rbac.dto.AssignPermissionsRequestDTO;
import com.example.ryokai.organization.rbac.dto.PermissionResponseDTO;
import com.example.ryokai.organization.rbac.dto.RoleCreateRequestDTO;
import com.example.ryokai.organization.rbac.dto.RoleResponseDTO;
import com.example.ryokai.organization.rbac.dto.RoleUpdateRequestDTO;
import java.util.List;
import java.util.Set;

/**
 * Organization-scoped role and permission management service interface per ADR-009.
 */
public interface OrganizationRoleService {
    List<RoleResponseDTO> getRolesByOrganizationId(Long organizationId);
    RoleResponseDTO createRole(RoleCreateRequestDTO request, User caller);
    RoleResponseDTO updateRole(Long roleId, RoleUpdateRequestDTO request, User caller);
    void deleteRole(Long roleId, User caller);
    Set<com.example.ryokai.organization.rbac.dto.RolePermissionAssignmentDTO> assignRolePermissions(Long roleId, AssignPermissionsRequestDTO request, User caller);
}