package com.dat.ai_receptionist_web.dto.Security;

import com.dat.ai_receptionist_web.enums.Security.PermissionAction;
import com.dat.ai_receptionist_web.enums.Security.PermissionClassification;
import jakarta.validation.constraints.NotNull;

import java.util.List;

public final class PermissionDTO {
    private PermissionDTO() {
    }

    public record CreateRequest(@NotNull String code, @NotNull String model, @NotNull PermissionAction action, @NotNull String description) {
    }

    public record UpdateRequest(@NotNull String code, @NotNull String model, @NotNull PermissionAction action, @NotNull String description) {
    }

    public record Response(
            Integer permissionId,
            String code,
            String model,
            PermissionAction action,
            String description,
            String label,
            String category,
            String categoryLabel,
            int categoryOrder,
            String modelLabel,
            String modelDescription,
            int modelOrder,
            int displayOrder,
            PermissionClassification classification,
            boolean assignable,
            List<String> requires,
            List<String> recommended
    ) {
        public Response(Integer permissionId, String code, String model, PermissionAction action, String description) {
            this(permissionId, code, model, action, description,
                    null, null, null, 0, null, null, 0, 0,
                    PermissionClassification.BUSINESS, true, List.of(), List.of());
        }
    }

    public record SimpleResponse(
            Integer permissionId,
            String code,
            String model,
            PermissionAction action,
            String label,
            String description,
            String category,
            String categoryLabel,
            int categoryOrder,
            String modelLabel,
            String modelDescription,
            int modelOrder,
            int displayOrder,
            PermissionClassification classification,
            boolean assignable,
            List<String> requires,
            List<String> recommended
    ) {
        public SimpleResponse(Integer permissionId, String code, String model, PermissionAction action) {
            this(permissionId, code, model, action,
                    null, null, null, null, 0, null, null, 0, 0,
                    PermissionClassification.BUSINESS, true, List.of(), List.of());
        }
    }
}
