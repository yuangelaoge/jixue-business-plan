package com.jixue.backend.admin;

import com.jixue.backend.common.BizException;
import com.jixue.backend.course.CourseService;
import com.jixue.backend.domain.CourseEntity;
import com.jixue.backend.domain.UserEntity;
import com.jixue.backend.repo.Repos.CourseMemberRepo;
import com.jixue.backend.repo.Repos.CourseRepo;
import com.jixue.backend.repo.Repos.UserRepo;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {

    private final UserRepo userRepo;
    private final CourseRepo courseRepo;
    private final CourseMemberRepo courseMemberRepo;
    private final CourseService courseService;
    private final PasswordEncoder passwordEncoder;
    private final AdminUserService adminUserService;

    public AdminController(UserRepo userRepo,
                           CourseRepo courseRepo,
                           CourseMemberRepo courseMemberRepo,
                           CourseService courseService,
                           PasswordEncoder passwordEncoder,
                           AdminUserService adminUserService) {
        this.userRepo = userRepo;
        this.courseRepo = courseRepo;
        this.courseMemberRepo = courseMemberRepo;
        this.courseService = courseService;
        this.passwordEncoder = passwordEncoder;
        this.adminUserService = adminUserService;
    }

    @GetMapping("/users")
    public Map<String, Object> listUsers(@RequestParam(required = false) String role,
                                         @RequestParam(required = false) String keyword,
                                         @RequestParam(defaultValue = "1") int page,
                                         @RequestParam(defaultValue = "200") int size) {
        String keywordText = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        List<Map<String, Object>> records = userRepo.findAll().stream()
                .filter(user -> role == null || role.isBlank() || role.equalsIgnoreCase(user.getRole()))
                .filter(user -> keywordText.isEmpty()
                        || (user.getName() != null && user.getName().toLowerCase(Locale.ROOT).contains(keywordText))
                        || (user.getAccount() != null && user.getAccount().toLowerCase(Locale.ROOT).contains(keywordText)))
                .sorted(Comparator.comparing(UserEntity::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(UserEntity::getId, Comparator.reverseOrder()))
                .map(this::toUserRow)
                .toList();
        return pageResp(records, page, size);
    }

    @PostMapping("/users")
    public Map<String, Object> createUser(@RequestBody Map<String, Object> body) {
        String account = stringVal(body.get("account"));
        String name = stringVal(body.get("name"));
        String role = stringVal(body.get("role")).toUpperCase(Locale.ROOT);
        String password = stringVal(body.get("password"));

        if (account.isBlank() || name.isBlank() || password.isBlank()) {
            throw BizException.invalidParam("account, name and password are required");
        }
        if (!List.of("TEACHER", "STUDENT").contains(role)) {
            throw BizException.invalidParam("Only teacher and student accounts can be created here");
        }
        if (userRepo.findByAccount(account).isPresent()) {
            throw BizException.invalidParam("Account already exists");
        }

        UserEntity user = new UserEntity();
        user.setAccount(account);
        user.setName(name);
        user.setRole(role);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setStatus((short) 0);
        user = userRepo.save(user);
        return toUserRow(user);
    }

    @DeleteMapping("/users/{id}")
    public void deleteUser(@PathVariable Long id) {
        adminUserService.deleteUser(id);
    }

    @GetMapping("/courses")
    public Map<String, Object> listCourses(@RequestParam(defaultValue = "1") int page,
                                           @RequestParam(defaultValue = "200") int size) {
        List<Map<String, Object>> records = courseRepo.findAll().stream()
                .sorted(Comparator.comparing(CourseEntity::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(CourseEntity::getId, Comparator.reverseOrder()))
                .map(this::toCourseRow)
                .toList();
        return pageResp(records, page, size);
    }

    @GetMapping("/courses/{id}")
    public Map<String, Object> getCourse(@PathVariable Long id) {
        CourseEntity course = courseService.requireCourse(id);
        return toCourseDetail(course);
    }

    @PostMapping("/courses")
    public Map<String, Object> createCourse(@RequestBody Map<String, Object> body) {
        CourseEntity course = new CourseEntity();
        applyCoursePatch(course, body);
        course = courseRepo.save(course);
        courseService.replaceStudents(course.getId(), readIds(body.get("studentIds")));
        return toCourseDetail(course);
    }

    @PutMapping("/courses/{id}")
    public Map<String, Object> updateCourse(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        CourseEntity course = courseService.requireCourse(id);
        applyCoursePatch(course, body);
        course = courseRepo.save(course);
        courseService.replaceStudents(course.getId(), readIds(body.get("studentIds")));
        return toCourseDetail(course);
    }

    private void applyCoursePatch(CourseEntity course, Map<String, Object> body) {
        String name = stringVal(body.get("name"));
        String term = stringVal(body.get("term"));
        Long teacherId = longVal(body.get("teacherId"));
        if (name.isBlank()) {
            throw BizException.invalidParam("Course name is required");
        }
        if (teacherId == null) {
            throw BizException.invalidParam("teacherId is required");
        }
        courseService.requireTeacher(teacherId);
        courseService.requireStudents(readIds(body.get("studentIds")));
        course.setName(name);
        course.setTerm(term.isBlank() ? null : term);
        course.setTeacherId(teacherId);
    }

    private Map<String, Object> toUserRow(UserEntity user) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", String.valueOf(user.getId()));
        row.put("account", user.getAccount());
        row.put("name", user.getName());
        row.put("role", user.getRole());
        row.put("status", user.getStatus());
        row.put("createdAt", user.getCreatedAt() == null ? null : user.getCreatedAt().toString());
        return row;
    }

    private Map<String, Object> toCourseRow(CourseEntity course) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", String.valueOf(course.getId()));
        row.put("name", course.getName());
        row.put("term", course.getTerm());
        row.put("teacherId", course.getTeacherId() == null ? null : String.valueOf(course.getTeacherId()));
        row.put("teacherName", course.getTeacherId() == null ? "" : userRepo.findById(course.getTeacherId()).map(UserEntity::getName).orElse(""));
        row.put("studentCount", courseMemberRepo.countByCourseId(course.getId()));
        row.put("createdAt", course.getCreatedAt() == null ? null : course.getCreatedAt().toString());
        return row;
    }

    private Map<String, Object> toCourseDetail(CourseEntity course) {
        Map<String, Object> detail = new LinkedHashMap<>(toCourseRow(course));
        List<Map<String, Object>> students = courseService.listStudents(course.getId()).stream()
                .map(this::toUserRow)
                .toList();
        detail.put("studentIds", students.stream().map(student -> student.get("id")).toList());
        detail.put("students", students);
        return detail;
    }

    private Map<String, Object> pageResp(List<Map<String, Object>> records, int page, int size) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("records", records);
        resp.put("total", records.size());
        resp.put("page", page);
        resp.put("size", size);
        return resp;
    }

    private String stringVal(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private Long longVal(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null) {
            return null;
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (Exception ignored) {
            return null;
        }
    }

    private List<Long> readIds(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<Long> ids = new ArrayList<>();
        for (Object item : list) {
            Long id = longVal(item);
            if (id != null) {
                ids.add(id);
            }
        }
        return ids;
    }
}
