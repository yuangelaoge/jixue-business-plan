package com.jixue.backend.teacher;

import com.jixue.backend.course.CourseService;
import com.jixue.backend.domain.CourseEntity;
import com.jixue.backend.domain.SubmissionEntity;
import com.jixue.backend.domain.TaskEntity;
import com.jixue.backend.domain.UserEntity;
import com.jixue.backend.repo.Repos.KbDocRepo;
import com.jixue.backend.repo.Repos.SubmissionRepo;
import com.jixue.backend.repo.Repos.TaskRepo;
import com.jixue.backend.repo.Repos.UserRepo;
import com.jixue.backend.security.CurrentUser;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.*;

@RestController
@RequestMapping("/api/v1/teacher/courses")
public class TeacherCourseController {

    private final CourseService courseService;
    private final TaskRepo taskRepo;
    private final SubmissionRepo submissionRepo;
    private final KbDocRepo kbDocRepo;
    private final UserRepo userRepo;
    private final KbService kbService;

    public TeacherCourseController(CourseService courseService,
                                   TaskRepo taskRepo,
                                   SubmissionRepo submissionRepo,
                                   KbDocRepo kbDocRepo,
                                   UserRepo userRepo,
                                   KbService kbService) {
        this.courseService = courseService;
        this.taskRepo = taskRepo;
        this.submissionRepo = submissionRepo;
        this.kbDocRepo = kbDocRepo;
        this.userRepo = userRepo;
        this.kbService = kbService;
    }

    @GetMapping
    public List<Map<String, Object>> listCourses() {
        List<CourseEntity> courses = courseService.listTeacherCourses(CurrentUser.id()).stream()
                .sorted(Comparator.comparing(CourseEntity::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
        List<SubmissionEntity> submissions = submissionRepo.findAll();

        return courses.stream().map(course -> {
            List<TaskEntity> tasks = taskRepo.findByCourseId(course.getId());
            Set<Long> taskIds = new HashSet<>(tasks.stream().map(TaskEntity::getId).toList());
            long submissionCount = submissions.stream()
                    .filter(submission -> taskIds.contains(submission.getTaskId()))
                    .count();

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", String.valueOf(course.getId()));
            row.put("name", course.getName());
            row.put("term", course.getTerm());
            row.put("teacherId", course.getTeacherId() == null ? null : String.valueOf(course.getTeacherId()));
            row.put("teacherName", course.getTeacherId() == null ? "" : userRepo.findById(course.getTeacherId()).map(UserEntity::getName).orElse(""));
            row.put("studentCount", courseService.listStudents(course.getId()).size());
            row.put("taskCount", tasks.size());
            row.put("docCount", kbDocRepo.countByCourseId(course.getId()));
            row.put("submissionCount", submissionCount);
            row.put("createdAt", course.getCreatedAt() == null ? null : course.getCreatedAt().toString());
            return row;
        }).toList();
    }

    @GetMapping("/{id}")
    public Map<String, Object> getCourse(@PathVariable Long id) {
        CourseEntity course = courseService.requireTeacherCourse(id, CurrentUser.id());
        return toCourseDetail(course);
    }

    @GetMapping("/{id}/docs")
    public List<Map<String, Object>> listDocs(@PathVariable Long id) {
        courseService.requireTeacherCourse(id, CurrentUser.id());
        return kbService.listByCourse(id);
    }

    @PostMapping(value = "/{id}/docs", consumes = {"multipart/form-data"})
    public Map<String, Object> uploadDoc(@PathVariable Long id,
                                         @RequestParam("file") MultipartFile file,
                                         @RequestParam(value = "title", required = false) String title) {
        courseService.requireTeacherCourse(id, CurrentUser.id());
        return kbService.uploadToCourse(file, title, CurrentUser.id(), id);
    }

    @DeleteMapping("/{id}/docs/{docId}")
    public void deleteDoc(@PathVariable Long id, @PathVariable Long docId) {
        courseService.requireTeacherCourse(id, CurrentUser.id());
        kbService.deleteFromCourse(docId, id, CurrentUser.id());
    }

    private Map<String, Object> toCourseDetail(CourseEntity course) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("id", String.valueOf(course.getId()));
        detail.put("name", course.getName());
        detail.put("term", course.getTerm());
        detail.put("teacherId", course.getTeacherId() == null ? null : String.valueOf(course.getTeacherId()));
        detail.put("teacherName", course.getTeacherId() == null ? "" : userRepo.findById(course.getTeacherId()).map(UserEntity::getName).orElse(""));

        List<Map<String, Object>> students = courseService.listStudents(course.getId()).stream()
                .map(student -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", String.valueOf(student.getId()));
                    row.put("name", student.getName());
                    row.put("account", student.getAccount());
                    return row;
                }).toList();
        detail.put("students", students);

        List<TaskEntity> tasks = taskRepo.findByCourseId(course.getId()).stream()
                .sorted(Comparator.comparing(TaskEntity::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
        List<SubmissionEntity> submissions = submissionRepo.findAll();
        List<Map<String, Object>> taskRows = tasks.stream().map(task -> {
            long submissionsTotal = submissions.stream()
                    .filter(submission -> Objects.equals(submission.getTaskId(), task.getId()))
                    .count();
            long submissionsDone = submissions.stream()
                    .filter(submission -> Objects.equals(submission.getTaskId(), task.getId()))
                    .filter(submission -> TeacherSubmissionStates.countsAsDone(submission.getState()))
                    .count();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", String.valueOf(task.getId()));
            row.put("title", task.getTitle());
            row.put("deadline", task.getDeadlineAt() == null ? null : task.getDeadlineAt().toString());
            row.put("status", task.getStatus());
            row.put("submissionsTotal", submissionsTotal);
            row.put("submissionsDone", submissionsDone);
            return row;
        }).toList();
        detail.put("tasks", taskRows);
        detail.put("taskCount", taskRows.size());
        detail.put("docCount", kbDocRepo.countByCourseId(course.getId()));
        return detail;
    }
}
