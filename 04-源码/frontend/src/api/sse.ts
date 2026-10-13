/** SSE decoder: tolerate CRLF/chunk boundaries and require a terminal event. */
import { API_BASE } from './config';
import { useAuthStore } from '@/store/auth.store';
import type { AiGenerateReq, AiSseDone, AiSseError, AiSseMeta, AiSseToken } from '@/types/domain';

export interface SseHandlers {
  onMeta?: (data: AiSseMeta) => void;
  onToken?: (data: AiSseToken) => void;
  onDone?: (data: AiSseDone) => void;
  onError?: (err: AiSseError) => void;
}

export async function streamAi(path: string, body: AiGenerateReq, handlers: SseHandlers, signal?: AbortSignal): Promise<void> {
  const token = useAuthStore.getState().token;
  const resp = await fetch(`${API_BASE}/api/v1${path}`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Accept: 'text/event-stream', ...(token ? { Authorization: `Bearer ${token}` } : {}) },
    body: JSON.stringify(body), signal,
  });
  if (!resp.ok || !resp.body || !resp.headers.get('content-type')?.includes('text/event-stream')) {
    let errorMessage = resp.status === 401 ? '登录已过期，请重新登录后生成' : 'AI 服务暂时不可用，请稍后重试';
    try {
      const payload: unknown = await resp.json();
      if (payload && typeof payload === 'object' && 'msg' in payload && typeof payload.msg === 'string') errorMessage = payload.msg;
    } catch { /* Non-JSON gateway responses use the actionable fallback above. */ }
    handlers.onError?.({ code: resp.status, msg: errorMessage });
    return;
  }
  const reader = resp.body.getReader();
  const decoder = new TextDecoder('utf-8');
  let buffer = '';
  let terminal = false;
  const dispatch = (chunk: string) => {
    if (terminal || signal?.aborted) return;
    let event = 'message';
    const data: string[] = [];
    for (const line of chunk.split('\n')) {
      if (line.startsWith('event:')) event = line.slice(6).trim();
      else if (line.startsWith('data:')) data.push(line.slice(5).replace(/^ /, ''));
    }
    if (!data.length) return;
    const payload: unknown = JSON.parse(data.join('\n'));
    if (!payload || typeof payload !== 'object') throw new Error('AI 返回了无效的数据');
    if (event === 'meta') handlers.onMeta?.(payload as AiSseMeta);
    else if (event === 'token') {
      if (!('text' in payload) || typeof payload.text !== 'string') throw new Error('AI 返回了无效的文本');
      handlers.onToken?.({ text: payload.text });
    } else if (event === 'done') { terminal = true; handlers.onDone?.(payload as AiSseDone); }
    else if (event === 'error') { terminal = true; handlers.onError?.(payload as AiSseError); }
  };
  try {
    while (!terminal) {
      const { value, done } = await reader.read();
      buffer = (buffer + decoder.decode(value, { stream: !done })).replace(/\r\n/g, '\n');
      const chunks = buffer.split('\n\n');
      buffer = chunks.pop() || '';
      for (const chunk of chunks) dispatch(chunk);
      if (done) { if (buffer.trim()) dispatch(buffer); break; }
    }
    if (!terminal && !signal?.aborted) handlers.onError?.({ code: 9002, msg: 'AI 连接提前中断，已生成内容仅供参考，请重试生成。' });
    if (terminal) await reader.cancel();
  } finally { reader.releaseLock(); }
}
