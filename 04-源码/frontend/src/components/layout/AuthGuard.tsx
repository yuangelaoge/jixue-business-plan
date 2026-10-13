import type { ReactNode } from 'react';
import { Navigate } from 'react-router-dom';
import { useAuthStore } from '@/store/auth.store';
import { Role, type Role as RoleType } from '@/types/enums';

function homeByRole(role?: RoleType) {
  switch (role) {
    case Role.ADMIN:
      return '/a';
    case Role.TEACHER:
      return '/t';
    case Role.STUDENT:
      return '/s';
    default:
      return '/login';
  }
}

export function AuthGuard({ role, children }: { role?: RoleType; children: ReactNode }) {
  const { token, user } = useAuthStore();
  if (!token || !user) {
    return <Navigate to="/login" replace />;
  }
  if (role && user.role !== role) {
    return <Navigate to={homeByRole(user.role)} replace />;
  }
  return <>{children}</>;
}
