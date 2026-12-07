package com.dat.ai_receptionist_web.controller.Training;

import com.dat.ai_receptionist_web.service.Training.LeaveRequestReconciliationService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.*;

@RestController
@RequestMapping("/api/v1/leave-requests/reconciliation")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority(T(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition).LEAVE_REQUEST_REVIEW.getCode())")
public class LeaveRequestReconciliationController {
    private final LeaveRequestReconciliationService service;
    @GetMapping
    public List<LeaveRequestReconciliationService.Result> scan(@RequestParam LocalDate fromDate,
            @RequestParam LocalDate toDate, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return service.scan(fromDate, toDate, page, size);
    }
    @PostMapping("/{id}")
    public LeaveRequestReconciliationService.Result repair(@PathVariable UUID id,
            @RequestParam(defaultValue = "true") boolean dryRun) {
        return service.reconcile(id, dryRun);
    }
}
