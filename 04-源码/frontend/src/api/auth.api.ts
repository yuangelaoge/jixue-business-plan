import { call } from './request';
import type { LoginReq, LoginResp, User } from '@/types/domain';

export const authApi = {
  login: (req: LoginReq) => call<LoginResp>('POST', '/auth/login', req),
  me: () => call<User>('GET', '/auth/me'),
  logout: () => call<void>('POST', '/auth/logout'),
};
