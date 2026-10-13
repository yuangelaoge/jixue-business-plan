/** Serializes writes so a newer draft never races an older clientVersion. */
import { useEffect, useMemo } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { App as AntdApp } from 'antd';
import type { StudentSubmissionPayload, TiptapDoc } from '@/types/domain';
import { studentApi } from '@/api/student.api';
import { BizError, NetworkError } from '@/api/request';
import { useWritingStore } from '@/store/writing.store';
import { ErrorCode } from '@/types/enums';

interface Options { submissionId: string; intervalMs?: number }
export type LocalDraft = { json: TiptapDoc; text: string; wordCount: number };
type Draft = LocalDraft;
const LS_KEY = (id: string) => `jixue:offline:${id}`;

export function readLocalDraft(id: string): LocalDraft | null {
  try {
    const value: unknown = JSON.parse(localStorage.getItem(LS_KEY(id)) || 'null');
    if (!value || typeof value !== 'object' || !('json' in value) || !('text' in value) || !('wordCount' in value)) return null;
    const json = value.json;
    if (!json || typeof json !== 'object' || !('type' in json) || json.type !== 'doc' || !('content' in json) || !Array.isArray(json.content) || typeof value.text !== 'string' || typeof value.wordCount !== 'number') return null;
    return { json: json as TiptapDoc, text: value.text, wordCount: value.wordCount };
  } catch { return null; }
}

export function discardLocalDraft(id: string) {
  try { localStorage.removeItem(LS_KEY(id)); } catch { /* The server copy remains available. */ }
}

export function useAutoSave({ submissionId, intervalMs = 2000 }: Options) {
  const { message } = AntdApp.useApp();
  const queryClient = useQueryClient();
  const queue = useMemo(() => {
    let pending: Draft | null = null;
    let inFlight: Promise<void> | null = null;
    let timer: ReturnType<typeof setTimeout> | undefined;
    let version: number | null = null;
    const setState = (state: 'saving' | 'saved' | 'error' | 'offline', at?: string) => {
      const store = useWritingStore.getState();
      if (store.submissionId === submissionId) store.setSaveState(state, at);
    };
    const persist = (draft: Draft | null) => {
      try {
        if (draft) localStorage.setItem(LS_KEY(submissionId), JSON.stringify(draft));
        else localStorage.removeItem(LS_KEY(submissionId));
      } catch {
        // Saving to the server still works when browser storage is unavailable.
      }
    };
    const drain = async (): Promise<void> => {
      clearTimeout(timer);
      if (inFlight) {
        await inFlight;
        if (pending) await drain();
        return;
      }
      if (!pending) return;
      inFlight = (async () => {
        while (pending) {
          const draft = pending;
          pending = null;
          const cached = queryClient.getQueryData<StudentSubmissionPayload>(['submission', submissionId]);
          const clientVersion = version ?? cached?.content.version;
          if (clientVersion == null) {
            pending = draft;
            throw new Error('稿件尚未加载完成，暂时无法保存');
          }
          setState('saving');
          try {
            const result = await studentApi.autosave(submissionId, {
              contentJson: draft.json, contentText: draft.text, wordCount: draft.wordCount,
              clientVersion, clientTs: new Date().toISOString(),
            });
            version = result.serverVersion;
            const store = useWritingStore.getState();
            if (store.submissionId === submissionId) store.setServerVersion(result.serverVersion);
            queryClient.setQueryData<StudentSubmissionPayload>(['submission', submissionId], (current) => current ? {
              ...current,
              submission: { ...current.submission, wordCount: draft.wordCount, clientVersion: result.serverVersion },
              content: { ...current.content, contentJson: draft.json, contentText: draft.text, wordCount: draft.wordCount, version: result.serverVersion, savedAt: result.savedAt },
            } : current);
            persist(pending);
            if (!pending) setState('saved', result.savedAt);
          } catch (error) {
            pending ??= draft;
            persist(pending);
            setState(error instanceof NetworkError ? 'offline' : 'error');
            if (error instanceof BizError && error.code === ErrorCode.VERSION_CONFLICT) {
              message.warning('保存冲突：另一页面已更新此稿件。当前文字保留在本机，请复制备份后重新加载，避免覆盖他人的修改。');
            }
            throw error;
          }
        }
      })();
      try { await inFlight; } finally { inFlight = null; }
    };
    return {
      report(json: TiptapDoc, text: string, wordCount: number) {
        pending = { json, text, wordCount };
        persist(pending);
        setState('saving');
        clearTimeout(timer);
        timer = setTimeout(() => { void drain().catch(() => undefined); }, intervalMs);
      },
      flushNow: drain,
      hasPending: () => pending !== null || inFlight !== null,
      dispose() { clearTimeout(timer); void drain().catch(() => undefined); },
    };
  }, [submissionId, intervalMs, queryClient, message]);

  useEffect(() => {
    const onBeforeUnload = (event: BeforeUnloadEvent) => {
      if (!queue.hasPending()) return;
      event.preventDefault();
      event.returnValue = '';
    };
    window.addEventListener('beforeunload', onBeforeUnload);
    return () => { window.removeEventListener('beforeunload', onBeforeUnload); queue.dispose(); };
  }, [queue]);
  return queue;
}
