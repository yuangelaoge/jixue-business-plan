// 开发态默认走同源 /api，由 Vite proxy 转发到后端，避免浏览器直连 8080 带来的 CORS 问题。
// 生产态仍允许通过环境变量显式指定绝对地址。
export const API_BASE = import.meta.env.DEV ? '' : (import.meta.env.VITE_API_BASE || '');
export const APP_NAME = import.meta.env.VITE_APP_NAME || '迹学';
