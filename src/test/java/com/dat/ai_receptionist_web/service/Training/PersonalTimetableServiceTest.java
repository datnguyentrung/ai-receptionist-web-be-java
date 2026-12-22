package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.domain.Training.*;
import com.dat.ai_receptionist_web.dto.Training.ClassSessionDTO;
import com.dat.ai_receptionist_web.enums.Training.*;
import com.dat.ai_receptionist_web.mapper.Training.ClassSessionMapper;
import com.dat.ai_receptionist_web.repository.Training.*;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class PersonalTimetableServiceTest {
    @Test void includesMakeupAndMarksApprovedSourceExcused() {
        var context = mock(CurrentAccessContextResolver.class, RETURNS_DEEP_STUBS);
        var sessions = mock(ClassSessionRepository.class);
        var bookings = mock(StudentSessionBookingRepository.class);
        var leaves = mock(LeaveRequestRepository.class);
        var mapper = mock(ClassSessionMapper.class);
        var person = UUID.randomUUID();
        when(context.current().activePersonId()).thenReturn(person);
        var from = LocalDate.of(2026,12,1);
        var to = from.withDayOfMonth(31);
        var original = mock(ClassSession.class);
        var makeup = mock(ClassSession.class);
        var originalId = UUID.randomUUID();
        var makeupId = UUID.randomUUID();
        when(original.getClassSessionId()).thenReturn(originalId);
        when(original.getSessionDate()).thenReturn(from.withDayOfMonth(10));
        when(makeup.getClassSessionId()).thenReturn(makeupId);
        when(mapper.toCalendarResponse(original,null)).thenReturn(new ClassSessionDTO.CalendarResponse(originalId,null,null,"Class",from.withDayOfMonth(10),LocalTime.of(18,0),LocalTime.of(19,30),SessionStatus.SCHEDULED,false,null));
        when(mapper.toCalendarResponse(makeup,null)).thenReturn(new ClassSessionDTO.CalendarResponse(makeupId,null,null,"Class",from.withDayOfMonth(8),LocalTime.of(18,0),LocalTime.of(19,30),SessionStatus.SCHEDULED,false,null));
        when(sessions.findPersonalTimetableSessions(from,to,person)).thenReturn(List.of(original));
        var leave = mock(LeaveRequest.class, RETURNS_DEEP_STUBS);
        when(leave.getPerson().getPersonId()).thenReturn(person);
        when(leave.getStatus()).thenReturn(LeaveRequestStatus.APPROVED);
        when(leave.getClassSession()).thenReturn(original);
        when(leave.getMakeupClassSession()).thenReturn(makeup);
        var booking = mock(StudentSessionBooking.class);
        when(booking.getClassSession()).thenReturn(makeup);
        when(booking.getSource()).thenReturn(BookingSource.MAKEUP);
        when(booking.getStatus()).thenReturn(BookingStatus.RESERVED);
        when(booking.getLeaveRequest()).thenReturn(leave);
        when(bookings.findTimetable(person,from,to)).thenReturn(List.of(booking));
        when(leaves.findApprovedTimetable(person,from,to)).thenReturn(List.of(leave));
        var result = new PersonalTimetableService(context,sessions,bookings,leaves,mapper).get(from,to);
        assertEquals(2,result.size());
        assertEquals("MAKEUP",result.get(0).participationSource());
        assertEquals("EXCUSED",result.get(1).participationStatus());
        assertEquals(makeupId,result.get(1).relatedSessionId());
        verify(bookings).findTimetable(person,from,to);
    }
}
