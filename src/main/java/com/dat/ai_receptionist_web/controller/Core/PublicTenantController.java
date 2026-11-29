package com.dat.ai_receptionist_web.controller.Core;

import com.dat.ai_receptionist_web.service.Core.TenantPathCacheService;
import com.dat.ai_receptionist_web.service.Core.TenantPathService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/public/tenants")
@RequiredArgsConstructor
public class PublicTenantController {
    private final TenantPathService tenantPathService;

    @GetMapping("/by-path/{path}")
    public TenantPathCacheService.PublicTenantDto getByPath(@PathVariable String path) {
        return tenantPathService.lookupActiveByPath(path);
    }
}
