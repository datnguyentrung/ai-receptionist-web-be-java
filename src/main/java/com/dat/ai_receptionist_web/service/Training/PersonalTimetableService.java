package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.dto.Training.ClassSessionDTO;
import com.dat.ai_receptionist_web.enums.Training.BookingStatus;
import com.dat.ai_receptionist_web.enums.Training.LeaveRequestStatus;
import com.dat.ai_receptionist_web.mapper.Training.ClassSessionMapper;
import com.dat.ai_receptionist_web.repository.Training.ClassSessionRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentSessionBookingRepository;
import com.dat.ai_receptionist_web.repository.Training.LeaveRequestRepository;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.LocalDate;
import java.util.*;

@org.springframework.stereotype.Service
@RequiredArgsConstructor
public class PersonalTimetableService {
    private final CurrentAccessContextResolver contextResolver;
    private final ClassSessionRepository sessions;
    private final StudentSessionBookingRepository bookings;
    private final LeaveRequestRepository leaves;
    private final ClassSessionMapper mapper;

    public record Item(@JsonUnwrapped ClassSessionDTO.CalendarResponse session,
                       String participationStatus, String participationSource,
                       UUID leaveRequestId, UUID relatedSessionId) {}


    @PreAuthorize("hasAuthority(T(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition).CLASS_SESSION_READ.getCode())")
    @Transactional(readOnly = true)
    public List<Item> get(LocalDate fromDate, LocalDate toDate) {
        if (fromDate == null || toDate == null || toDate.isBefore(fromDate)
                || java.time.temporal.ChronoUnit.DAYS.between(fromDate, toDate) > 62)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid timetable range");
        UUID personId = contextResolver.current().activePersonId();
        if (personId == null) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        Map<UUID, Item> result = new LinkedHashMap<>();
        for (ClassSession session : sessions.findPersonalTimetableSessions(fromDate, toDate, personId))
            result.put(session.getClassSessionId(), new Item(mapper.toCalendarResponse(session, null), "EXPECTED", "RECURRING", null, null));
        for (var booking : bookings.findTimetable(personId, fromDate, toDate)) {
            var session = booking.getClassSession();
            var leave = booking.getLeaveRequest();
            result.put(session.getClassSessionId(), new Item(mapper.toCalendarResponse(session, null),
                    booking.getStatus() == BookingStatus.CANCELLED ? "CANCELLED" : "EXPECTED",
                    booking.getSource().name(), leave == null ? null : leave.getLeaveRequestId(),
                    leave == null ? null : leave.getClassSession().getClassSessionId()));
        }
        {
            for (var leave : leaves.findApprovedTimetable(personId, fromDate, toDate)) {
                if (!leave.getPerson().getPersonId().equals(personId) || leave.getStatus() != LeaveRequestStatus.APPROVED) continue;
                var session = leave.getClassSession();
                if (session.getSessionDate().isBefore(fromDate) || session.getSessionDate().isAfter(toDate)) continue;
                result.put(session.getClassSessionId(), new Item(mapper.toCalendarResponse(session, null), "EXCUSED", "RECURRING",
                        leave.getLeaveRequestId(), leave.getMakeupClassSession() == null ? null : leave.getMakeupClassSession().getClassSessionId()));
            }
        }
        return result.values().stream().sorted(Comparator.comparing((Item i) -> i.session().sessionDate())
                .thenComparing(i -> i.session().startTime())).toList();
    }
}
