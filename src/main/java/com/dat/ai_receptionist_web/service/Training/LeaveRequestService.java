package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.domain.Training.LeaveRequest;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.dto.Training.LeaveRequestDTO;
import com.dat.ai_receptionist_web.enums.Training.LeaveRequestStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CoreErrorCode;
import com.dat.ai_receptionist_web.error.code.SecurityErrorCode;
import com.dat.ai_receptionist_web.error.code.TrainingErrorCode;
import com.dat.ai_receptionist_web.mapper.Training.LeaveRequestMapper;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.repository.Training.ClassSessionRepository;
import com.dat.ai_receptionist_web.repository.Training.LeaveRequestRepository;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.UUID;

@Service @RequiredArgsConstructor
public class LeaveRequestService {
    private final LeaveRequestRepository repository;
    private final LeaveRequestMapper mapper;
    private final PersonRepository personRepository;
    private final ClassSessionRepository classSessionRepository;
    private final UserRepository userRepository;
    private final CurrentAccessContextResolver accessContextResolver;

    @Transactional(readOnly = true) public PageResponse<LeaveRequestDTO.SimpleResponse> list(Pageable pageable) { return PageResponse.of(repository.findAllDetailed(pageable), mapper::toSimpleResponse); }
    @Transactional(readOnly = true) public LeaveRequestDTO.Response get(UUID id) { return mapper.toResponse(detailed(id)); }
    @Transactional public LeaveRequestDTO.Response create(LeaveRequestDTO.CreateRequest input) {
        requireOwnerOrAdmin(input.personId());
        if (repository.existsByPerson_PersonIdAndClassSession_ClassSessionIdAndPurposeAndStatus(input.personId(), input.classSessionId(), input.purpose(), LeaveRequestStatus.PENDING))
            throw new ApiException(TrainingErrorCode.LEAVE_REQUEST_ALREADY_EXISTS);
        LeaveRequest request = new LeaveRequest();
        request.setPerson(personRepository.findById(input.personId()).orElseThrow(() -> new ApiException(CoreErrorCode.PERSON_NOT_FOUND)));
        request.setClassSession(classSessionRepository.findById(input.classSessionId()).orElseThrow(() -> new ApiException(TrainingErrorCode.CLASS_SESSION_NOT_FOUND)));
        request.setPurpose(input.purpose()); request.setReason(input.reason().trim()); request.setStatus(LeaveRequestStatus.PENDING); request.setCreatedByUser(currentUser());
        return mapper.toResponse(repository.save(request));
    }
    @Transactional public LeaveRequestDTO.Response approve(UUID id, String note) { return review(id, LeaveRequestStatus.APPROVED, note); }
    @Transactional public LeaveRequestDTO.Response reject(UUID id, String note) { return review(id, LeaveRequestStatus.REJECTED, note); }
    @Transactional public LeaveRequestDTO.Response cancel(UUID id) { LeaveRequest request=pending(id); requireOwnerOrAdmin(request.getPerson().getPersonId()); request.setStatus(LeaveRequestStatus.CANCELLED); return mapper.toResponse(request); }
    private LeaveRequestDTO.Response review(UUID id, LeaveRequestStatus status, String note) { requireAdminReviewer(); LeaveRequest request=pending(id); request.setStatus(status); request.setReviewedByUser(currentUser()); request.setReviewedAt(LocalDateTime.now()); request.setReviewNote(note); return mapper.toResponse(request); }
    private LeaveRequest pending(UUID id) { LeaveRequest request=repository.findByIdForUpdate(id).orElseThrow(() -> new ApiException(TrainingErrorCode.LEAVE_REQUEST_NOT_FOUND)); if(request.getStatus()!=LeaveRequestStatus.PENDING) throw new ApiException(TrainingErrorCode.LEAVE_REQUEST_ALREADY_PROCESSED); return request; }
    private LeaveRequest detailed(UUID id) { return repository.findDetailedById(id).orElseThrow(() -> new ApiException(TrainingErrorCode.LEAVE_REQUEST_NOT_FOUND)); }
    private void requireAdminReviewer() { if(!accessContextResolver.current().hasUnrestrictedRole()) throw new ApiException(TrainingErrorCode.LEAVE_REQUEST_REVIEW_ADMIN_REQUIRED); }
    private void requireOwnerOrAdmin(UUID personId) { var c=accessContextResolver.current(); if(!c.hasUnrestrictedRole() && !personId.equals(c.activePersonId())) throw new ApiException(SecurityErrorCode.ACCESS_DENIED); }
    private User currentUser() { UUID id=SecurityUtil.getCurrentUserId().orElseThrow(() -> new ApiException(SecurityErrorCode.MISSING_AUTHENTICATED_USER)); return userRepository.findById(id).orElseThrow(() -> new ApiException(SecurityErrorCode.USER_NOT_FOUND)); }
}
