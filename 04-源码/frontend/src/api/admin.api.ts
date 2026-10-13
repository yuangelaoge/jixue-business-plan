import { call } from './request';
import type {
  AdminCreateUserReq,
  AdminUser,
  CourseDetail,
  CourseSummary,
  PageResp,
} from '@/types/domain';
import type { Role } from '@/types/enums';

export const adminApi = {
  listUsers: (params?: { role?: Role; keyword?: string; page?: number; size?: number }) =>
    call<PageResp<AdminUser>>('GET', '/admin/users', undefined, { params }),

  createUser: (req: AdminCreateUserReq) => call<AdminUser>('POST', '/admin/users', req),

  deleteUser: (id: string) => call<void>('DELETE', `/admin/users/${id}`),

  listCourses: (params?: { page?: number; size?: number }) =>
    call<PageResp<CourseSummary>>('GET', '/admin/courses', undefined, { params }),

  getCourse: (id: string) => call<CourseDetail>('GET', `/admin/courses/${id}`),

  createCourse: (req: { name: string; term?: string; teacherId: string; studentIds: string[] }) =>
    call<CourseDetail>('POST', '/admin/courses', req),

  updateCourse: (id: string, req: { name: string; term?: string; teacherId: string; studentIds: string[] }) =>
    call<CourseDetail>('PUT', `/admin/courses/${id}`, req),
};
