package com.jixue.backend.course;

import com.jixue.backend.common.BizException;
import com.jixue.backend.domain.CourseEntity;
import com.jixue.backend.domain.CourseMemberEntity;
import com.jixue.backend.domain.UserEntity;
import com.jixue.backend.repo.Repos.CourseMemberRepo;
import com.jixue.backend.repo.Repos.CourseRepo;
import com.jixue.backend.repo.Repos.UserRepo;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class CourseService {

    private final CourseRepo courseRepo;
    private final CourseMemberRepo courseMemberRepo;
    private final UserRepo userRepo;

    public CourseService(CourseRepo courseRepo, CourseMemberRepo courseMemberRepo, UserRepo userRepo) {
        this.courseRepo = courseRepo;
        this.courseMemberRepo = courseMemberRepo;
        this.userRepo = userRepo;
    }

    public CourseEntity requireCourse(Long courseId) {
        return courseRepo.findById(courseId).orElseThrow(() -> BizException.notFound("Course not found"));
    }

    public CourseEntity requireTeacherCourse(Long courseId, Long teacherId) {
        CourseEntity course = requireCourse(courseId);
        if (!Objects.equals(course.getTeacherId(), teacherId)) {
            throw BizException.forbidden("You are not assigned to this course");
        }
        return course;
    }

    public void requireStudentMember(Long courseId, Long studentId) {
        if (!isStudentMember(courseId, studentId)) {
            throw BizException.forbidden("You are not enrolled in this course");
        }
    }

    public boolean isStudentMember(Long courseId, Long studentId) {
        return courseMemberRepo.findByCourseIdAndUserId(courseId, studentId).isPresent();
    }

    public UserEntity requireTeacher(Long teacherId) {
        UserEntity teacher = userRepo.findById(teacherId).orElseThrow(() -> BizException.notFound("Teacher not found"));
        if (!"TEACHER".equals(teacher.getRole())) {
            throw BizException.invalidParam("teacherId must point to a teacher account");
        }
        return teacher;
    }

    public List<UserEntity> requireStudents(List<Long> studentIds) {
        if (studentIds == null || studentIds.isEmpty()) {
            return List.of();
        }
        List<UserEntity> students = userRepo.findAllById(studentIds);
        if (students.size() != new LinkedHashSet<>(studentIds).size()) {
            throw BizException.invalidParam("Some student accounts do not exist");
        }
        boolean invalidRole = students.stream().anyMatch(user -> !"STUDENT".equals(user.getRole()));
        if (invalidRole) {
            throw BizException.invalidParam("studentIds contains non-student accounts");
        }
        return students;
    }

    public List<CourseEntity> listTeacherCourses(Long teacherId) {
        return courseRepo.findByTeacherId(teacherId);
    }

    public List<Long> listStudentCourseIds(Long studentId) {
        return courseMemberRepo.findByUserId(studentId).stream()
                .map(CourseMemberEntity::getCourseId)
                .distinct()
                .toList();
    }

    public List<CourseEntity> listStudentCourses(Long studentId) {
        List<Long> courseIds = listStudentCourseIds(studentId);
        if (courseIds.isEmpty()) {
            return List.of();
        }
        Map<Long, CourseEntity> courses = courseRepo.findAllById(courseIds).stream()
                .collect(Collectors.toMap(CourseEntity::getId, course -> course));
        return courseIds.stream()
                .map(courses::get)
                .filter(Objects::nonNull)
                .toList();
    }

    public List<UserEntity> listStudents(Long courseId) {
        List<Long> studentIds = courseMemberRepo.findByCourseId(courseId).stream()
                .map(CourseMemberEntity::getUserId)
                .toList();
        if (studentIds.isEmpty()) {
            return List.of();
        }
        Map<Long, UserEntity> users = userRepo.findAllById(studentIds).stream()
                .collect(Collectors.toMap(UserEntity::getId, user -> user));
        return studentIds.stream()
                .map(users::get)
                .filter(Objects::nonNull)
                .toList();
    }

    public Map<Long, String> courseNameMap(Collection<Long> courseIds) {
        if (courseIds == null || courseIds.isEmpty()) {
            return Map.of();
        }
        return courseRepo.findAllById(courseIds).stream()
                .collect(Collectors.toMap(CourseEntity::getId, CourseEntity::getName));
    }

    public void replaceStudents(Long courseId, List<Long> studentIds) {
        Set<Long> nextStudentIds = studentIds == null ? Set.of() : new LinkedHashSet<>(studentIds);
        List<CourseMemberEntity> existing = courseMemberRepo.findByCourseId(courseId);
        Map<Long, CourseMemberEntity> byUser = existing.stream()
                .collect(Collectors.toMap(CourseMemberEntity::getUserId, member -> member));

        for (CourseMemberEntity member : existing) {
            if (!nextStudentIds.contains(member.getUserId())) {
                courseMemberRepo.delete(member);
            }
        }

        for (Long studentId : nextStudentIds) {
            if (byUser.containsKey(studentId)) {
                continue;
            }
            CourseMemberEntity member = new CourseMemberEntity();
            member.setCourseId(courseId);
            member.setUserId(studentId);
            member.setRole("STUDENT");
            courseMemberRepo.save(member);
        }
    }
}
