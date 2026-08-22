package com.example.ryokai.organization.rbac.application;

import com.example.ryokai.organization.rbac.dto.ResourceLookupDTO;
import java.util.List;

public interface ResourceLookupService {
    List<ResourceLookupDTO> lookupResources(Long organizationId, String resourceType);
}
