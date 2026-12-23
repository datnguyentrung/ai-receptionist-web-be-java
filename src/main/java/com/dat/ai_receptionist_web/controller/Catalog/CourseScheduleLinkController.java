package com.dat.ai_receptionist_web.controller.Catalog;

import com.dat.ai_receptionist_web.dto.Catalog.CourseScheduleLinkDTO;
import com.dat.ai_receptionist_web.service.Catalog.CourseScheduleLinkService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/courses/{courseId}/linked-schedules")
@RequiredArgsConstructor
public class CourseScheduleLinkController {
    private final CourseScheduleLinkService service;

    @GetMapping
    @PreAuthorize("hasAuthority(T(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition).COURSE_READ.getCode())")
    public List<CourseScheduleLinkDTO.Response> list(@PathVariable UUID courseId) {
        return service.listByCourse(courseId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority(T(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition).COURSE_UPDATE.getCode())")
    public List<CourseScheduleLinkDTO.Response> create(
            @PathVariable UUID courseId,
            @Valid @RequestBody CourseScheduleLinkDTO.CreateRequest request) {
        return service.create(courseId, request);
    }

    @PutMapping("/{linkId}")
    @PreAuthorize("hasAuthority(T(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition).COURSE_UPDATE.getCode())")
    public CourseScheduleLinkDTO.Response update(
            @PathVariable UUID courseId,
            @PathVariable UUID linkId,
            @Valid @RequestBody CourseScheduleLinkDTO.UpdateRequest request) {
        return service.update(courseId, linkId, request);
    }

    @DeleteMapping("/{linkId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority(T(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition).COURSE_UPDATE.getCode())")
    public void delete(@PathVariable UUID courseId, @PathVariable UUID linkId) {
        service.delete(courseId, linkId);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority(T(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition).COURSE_UPDATE.getCode())")
    public void deleteMany(
            @PathVariable UUID courseId,
            @Valid @RequestBody CourseScheduleLinkDTO.DeleteRequest request) {
        service.deleteMany(courseId, request.linkIds());
    }
}
