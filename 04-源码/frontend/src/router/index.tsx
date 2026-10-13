import type { ComponentType } from 'react';
import { createBrowserRouter, Navigate } from 'react-router-dom';
import { Suspense } from 'react';
import { AuthGuard } from '@/components/layout/AuthGuard';
import { AdminLayout } from '@/components/layout/AdminLayout';
import { RouteFallbackSkeleton } from '@/components/skeletons/PageSkeletons';
import { StudentLayout } from '@/components/layout/StudentLayout';
import { TeacherLayout } from '@/components/layout/TeacherLayout';
import { Role } from '@/types/enums';
import { lazyWithRecovery } from './chunkLoadRecovery';
import { RouteErrorBoundary } from './RouteErrorBoundary';

const Login = lazyWithRecovery('login', () => import('@/pages/auth/Login'));

const StudentHome = lazyWithRecovery('student-home', () => import('@/pages/student/Home'));
const StudentCourses = lazyWithRecovery('student-courses', () => import('@/pages/student/Courses'));
const TaskDetail = lazyWithRecovery('student-task-detail', () => import('@/pages/student/TaskDetail'));
const Writing = lazyWithRecovery('student-writing', () => import('@/pages/student/Writing'));
const Submit = lazyWithRecovery('student-submit', () => import('@/pages/student/Submit'));
const Validation = lazyWithRecovery('student-validation', () => import('@/pages/student/Validation'));

const AdminDashboard = lazyWithRecovery('admin-dashboard', () => import('@/pages/admin/Dashboard'));
const AdminUsers = lazyWithRecovery('admin-users', () => import('@/pages/admin/Users'));
const AdminCourses = lazyWithRecovery('admin-courses', () => import('@/pages/admin/Courses'));

const TeacherHome = lazyWithRecovery('teacher-home', () => import('@/pages/teacher/Home'));
const TeacherAnalytics = lazyWithRecovery('teacher-analytics', () => import('@/pages/teacher/Analytics'));
const TeacherCourses = lazyWithRecovery('teacher-courses', () => import('@/pages/teacher/Courses'));
const TeacherCourseDetail = lazyWithRecovery('teacher-course-detail', () => import('@/pages/teacher/CourseDetail'));
const TeacherReviewInbox = lazyWithRecovery('teacher-review-inbox', () => import('@/pages/teacher/ReviewInbox'));
const TeacherRiskBoard = lazyWithRecovery('teacher-risk-board', () => import('@/pages/teacher/RiskBoard'));
const TaskEdit = lazyWithRecovery('teacher-task-edit', () => import('@/pages/teacher/TaskEdit'));
const SubmissionList = lazyWithRecovery('teacher-submission-list', () => import('@/pages/teacher/SubmissionList'));
const SubmissionReview = lazyWithRecovery('teacher-submission-review', () => import('@/pages/teacher/SubmissionReview'));

const L = (Component: ComponentType) => (
  <Suspense fallback={<RouteFallbackSkeleton />}>
    <Component />
  </Suspense>
);

const routes = [
  { path: '/', element: <Navigate to="/login" replace />, errorElement: <RouteErrorBoundary /> },
  { path: '/login', element: L(Login), errorElement: <RouteErrorBoundary /> },


  {
    path: '/a',
    element: <AuthGuard role={Role.ADMIN}><AdminLayout /></AuthGuard>,
    errorElement: <RouteErrorBoundary />,
    children: [
      { index: true, element: L(AdminDashboard) },
      { path: 'users', element: L(AdminUsers) },
      { path: 'courses', element: L(AdminCourses) },
    ],
  },

  {
    path: '/s',
    element: <AuthGuard role={Role.STUDENT}><StudentLayout /></AuthGuard>,
    errorElement: <RouteErrorBoundary />,
    children: [
      { index: true, element: L(StudentHome) },
      { path: 'courses', element: L(StudentCourses) },
      { path: 'tasks', element: L(StudentHome) },
      { path: 'task/:taskId', element: L(TaskDetail) },
      { path: 'writing/:submissionId', element: L(Writing) },
      { path: 'submit/:submissionId', element: L(Submit) },
      { path: 'validation/:submissionId', element: L(Validation) },
    ],
  },

  {
    path: '/t',
    element: <AuthGuard role={Role.TEACHER}><TeacherLayout /></AuthGuard>,
    errorElement: <RouteErrorBoundary />,
    children: [
      { index: true, element: L(TeacherHome) },
      { path: 'tasks', element: L(TeacherHome) },
      { path: 'courses', element: L(TeacherCourses) },
      { path: 'courses/:courseId', element: L(TeacherCourseDetail) },
      { path: 'task/new', element: L(TaskEdit) },
      { path: 'task/:id/edit', element: L(TaskEdit) },
      { path: 'task/:taskId', element: L(SubmissionList) },
      { path: 'kb', element: <Navigate to="/t/courses" replace /> },
      { path: 'submission/:submissionId', element: L(SubmissionReview) },
      { path: 'review-inbox', element: L(TeacherReviewInbox) },
      { path: 'risks', element: L(TeacherRiskBoard) },
      { path: 'analytics', element: L(TeacherAnalytics) },
    ],
  },

  { path: '*', element: <Navigate to="/login" replace /> },
];

export const router = createBrowserRouter(routes, {
  future: {
    v7_relativeSplatPath: true,
  },
});
