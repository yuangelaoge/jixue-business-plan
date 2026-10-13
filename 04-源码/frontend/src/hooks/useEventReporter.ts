/** Each submission owns a serial, persistent queue. Retried IDs stay idempotent. */
import { useEffect, useMemo } from 'react';
import { nanoid } from 'nanoid';
import { studentApi } from '@/api/student.api';
import type { EditorEvent, EditorEventPayload } from '@/types/domain';

export function useEventReporter(submissionId: string, intervalMs = 4000) {
  const queue = useMemo(() => {
    const key = `jixue:events:${submissionId}`;
    let pending: EditorEvent[] = [];
    let inFlight: Promise<void> | null = null;
    try {
      const saved: unknown = JSON.parse(localStorage.getItem(key) || '[]');
      if (Array.isArray(saved)) pending = saved.filter((item): item is EditorEvent => !!item && typeof item === 'object' && typeof item.clientEventId === 'string' && typeof item.ts === 'string' && typeof item.type === 'string' && typeof item.payload === 'object');
    } catch { /* Malformed or unavailable local storage does not prevent writing. */ }
    const persist = () => {
      try {
        if (pending.length) localStorage.setItem(key, JSON.stringify(pending));
        else localStorage.removeItem(key);
      } catch { /* Keep the in-memory queue if storage is unavailable. */ }
    };
    const flushNow = async (): Promise<void> => {
      if (inFlight) { await inFlight; if (pending.length) await flushNow(); return; }
      if (!pending.length) return;
      inFlight = (async () => {
        while (pending.length) {
          const batch = pending.slice(0, 100);
          const result = await studentApi.reportEvents(submissionId, batch);
          const accepted = new Set(result.acceptedIds);
          pending = pending.filter((item) => !accepted.has(item.clientEventId));
          persist();
          if (result.rejectedIds.length || !accepted.size) throw new Error('部分写作过程记录未被接收，请重试同步后再提交。');
        }
      })();
      try { await inFlight; } finally { inFlight = null; }
    };
    return {
      flushNow,
      push(payload: EditorEventPayload) {
        pending.push({ clientEventId: nanoid(), ts: new Date().toISOString(), type: payload.type, payload });
        persist();
      },
    };
  }, [submissionId]);
  useEffect(() => {
    const timer = setInterval(() => { void queue.flushNow().catch(() => undefined); }, intervalMs);
    return () => { clearInterval(timer); void queue.flushNow().catch(() => undefined); };
  }, [queue, intervalMs]);
  return queue;
}
