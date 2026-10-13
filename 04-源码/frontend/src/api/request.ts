/**
 * Axios 实例 · §6.5.1
 * - 请求拦截：注入 Authorization / X-Request-Id / X-Submission-Id
 * - 响应拦截：code !== 0 抛 BizError；401 尝试 refresh 一次
 * - 超时 15s；AI SSE 不走 axios
 */
import axios, { AxiosError, type AxiosRequestConfig } from 'axios';
import { nanoid } from 'nanoid';
import { API_BASE } from './config';
import type { ApiResponse } from '@/types/domain';
import { ErrorCode } from '@/types/enums';
import { useAuthStore } from '@/store/auth.store';

export class BizError extends Error {
  code: number;
  constructor(code: number, msg: string) {
    super(msg);
    this.code = code;
  }
}

export class NetworkError extends Error {
  constructor(msg = '网络连接失败，请确认前端已通过本地启动脚本打开，且后端已启动完成') {
    super(msg);
  }
}

const http = axios.create({
  baseURL: `${API_BASE}/api/v1`,
  timeout: 15000,
});

http.interceptors.request.use((cfg) => {
  const token = useAuthStore.getState().token;
  if (token) cfg.headers.Authorization = `Bearer ${token}`;
  cfg.headers['X-Request-Id'] = nanoid();
  const sid = (cfg as AxiosRequestConfig & { submissionId?: string }).submissionId;
  if (sid) cfg.headers['X-Submission-Id'] = sid;
  return cfg;
});

let refreshing: Promise<void> | null = null;
async function refreshToken(): Promise<void> {
  if (refreshing) return refreshing;
  const rt = useAuthStore.getState().refreshToken;
  if (!rt) throw new BizError(ErrorCode.UNAUTHORIZED, '未登录');
  refreshing = axios
    .post<ApiResponse<{ token: string; refreshToken: string }>>(
      `${API_BASE}/api/v1/auth/refresh`,
      { refreshToken: rt },
      { timeout: 15000 },
    )
    .then((resp) => {
      if (useAuthStore.getState().refreshToken !== rt) throw new BizError(ErrorCode.UNAUTHORIZED, '登录状态已变化，请重试');
      if (resp.data.code === 0) {
        useAuthStore.getState().setTokens(resp.data.data.token, resp.data.data.refreshToken);
      } else {
        throw new BizError(resp.data.code, resp.data.msg || 'refresh failed');
      }
    })
    .finally(() => { refreshing = null; });
  return refreshing;
}

http.interceptors.response.use(
  (resp) => {
    const body = resp.data as ApiResponse<unknown>;
    if (body && typeof body === 'object' && 'code' in body) {
      if (body.code === 0) return { ...resp, data: body.data };
      throw new BizError(body.code, body.msg || '业务错误');
    }
    return resp;
  },
  async (err: AxiosError<ApiResponse<unknown>>) => {
    const config = err.config as (AxiosRequestConfig & { _retry?: boolean }) | undefined;
    const isLoginRequest = config?.url?.startsWith('/auth/login') || config?.url?.startsWith('/auth/refresh');
    if (err.response?.status === 401 && !isLoginRequest && config && useAuthStore.getState().token) {
      const previousToken = useAuthStore.getState().token;
      if (!config._retry) {
        try {
          await refreshToken();
          config._retry = true;
          return http.request(config);
        } catch (refreshError) {
          if (axios.isAxiosError(refreshError) && (!refreshError.response || refreshError.response.status >= 500)) {
            return Promise.reject(new NetworkError('登录续期暂时失败，请恢复网络后重试；当前登录信息已保留'));
          }
          if (useAuthStore.getState().token !== previousToken) return Promise.reject(refreshError);
        }
      }
      useAuthStore.getState().logout();
      window.location.assign('/login');
      return Promise.reject(new BizError(ErrorCode.UNAUTHORIZED, '登录已过期，请重新登录'));
    }
    if (err.response?.data?.code != null) {
      const b = err.response.data;
      return Promise.reject(new BizError(b.code, b.msg || '请求失败'));
    }
    return Promise.reject(new NetworkError(
      err.message === 'Network Error'
        ? '网络连接失败，请检查网络与服务状态后重试'
        : err.message,
    ));
  },
);

/**
 * 所有业务调用都走这个包装。
 * 方法签名按 §7.3 的路由与 HTTP 动词。
 */
export async function call<T = unknown>(
  method: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE',
  path: string,
  body?: unknown,
  opts?: { submissionId?: string; params?: Record<string, unknown> },
): Promise<T> {
  const resp = await http.request<T>({
    url: path,
    method,
    data: body,
    params: opts?.params,
    ...(opts?.submissionId ? { submissionId: opts.submissionId } : {}),
  } as AxiosRequestConfig);
  return resp.data;
}

export default http;
