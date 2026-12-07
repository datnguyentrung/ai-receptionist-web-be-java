package com.dat.ai_receptionist_web.controller.Training;

import com.dat.ai_receptionist_web.service.Training.PersonalTimetableService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequiredArgsConstructor
public class PersonalTimetableController {
    private final PersonalTimetableService service;
    @GetMapping("/api/v1/me/timetable")
    public List<PersonalTimetableService.Item> get(@RequestParam LocalDate fromDate, @RequestParam LocalDate toDate) {
        return service.get(fromDate, toDate);
    }
}
