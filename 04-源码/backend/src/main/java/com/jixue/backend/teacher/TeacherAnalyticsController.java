package com.jixue.backend.teacher;

import com.jixue.backend.security.CurrentUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/teacher/analytics")
public class TeacherAnalyticsController {

    private final TeacherAnalyticsService teacherAnalyticsService;

    public TeacherAnalyticsController(TeacherAnalyticsService teacherAnalyticsService) {
        this.teacherAnalyticsService = teacherAnalyticsService;
    }

    @GetMapping("/overview")
    public Map<String, Object> overview() {
        return teacherAnalyticsService.buildOverview(CurrentUser.id());
    }
}
