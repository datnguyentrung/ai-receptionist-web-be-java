package com.dat.ai_receptionist_web.service.Training.command;

import com.dat.ai_receptionist_web.dto.Training.command.SessionAttendanceCommandMessage;

public interface AttendanceCommandGateway {
    void enqueueSessionAttendance(SessionAttendanceCommandMessage message);
}
