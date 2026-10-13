/**
 * 写作页状态（§6.4）· 仅放"本地、短生命周期"的 UI 状态
 * 服务端状态走 TanStack Query，不进此 store。
 */
import { create } from 'zustand';
import type { EditorEvent } from '@/types/domain';

type SaveState = 'idle' | 'saving' | 'saved' | 'error' | 'offline';

interface WritingState {
  submissionId: string | null;
  saveState: SaveState;
  lastSavedAt: string | null;
  wordCount: number;
  serverVersion: number;

  /** 事件缓冲区：失败可重试、离线持久 */
  eventBuffer: EditorEvent[];
  /** AI 面板 */
  aiStreaming: boolean;
  aiBuffer: string;
  aiCallId: string | null;
  /** 搜索面板 */
  searchKeyword: string;

  setSaveState: (s: SaveState, savedAt?: string) => void;
  setWordCount: (n: number) => void;
  setServerVersion: (v: number) => void;
  enqueueEvent: (ev: EditorEvent) => void;
  flushEvents: () => EditorEvent[];
  resetAi: () => void;
  appendAi: (t: string) => void;
  setAiStreaming: (b: boolean, callId?: string | null) => void;
  setSearchKeyword: (k: string) => void;
  bind: (submissionId: string, serverVersion: number) => void;
}

export const useWritingStore = create<WritingState>((set, get) => ({
  submissionId: null,
  saveState: 'idle',
  lastSavedAt: null,
  wordCount: 0,
  serverVersion: 0,
  eventBuffer: [],
  aiStreaming: false,
  aiBuffer: '',
  aiCallId: null,
  searchKeyword: '',

  setSaveState: (s, savedAt) => set((prev) => ({ saveState: s, lastSavedAt: savedAt ?? prev.lastSavedAt })),
  setWordCount: (n) => set({ wordCount: n }),
  setServerVersion: (v) => set({ serverVersion: v }),
  enqueueEvent: (ev) => set((prev) => ({ eventBuffer: [...prev.eventBuffer, ev] })),
  flushEvents: () => {
    const buf = get().eventBuffer;
    set({ eventBuffer: [] });
    return buf;
  },
  resetAi: () => set({ aiBuffer: '', aiStreaming: false, aiCallId: null }),
  appendAi: (t) => set((prev) => ({ aiBuffer: prev.aiBuffer + t })),
  setAiStreaming: (b, callId) => set((prev) => ({ aiStreaming: b, aiCallId: callId ?? prev.aiCallId })),
  setSearchKeyword: (k) => set({ searchKeyword: k }),
  bind: (submissionId, serverVersion) => set((current) => current.submissionId === submissionId
    ? { serverVersion: Math.max(current.serverVersion, serverVersion) }
    : { submissionId, serverVersion, saveState: 'idle', lastSavedAt: null, wordCount: 0, eventBuffer: [], aiStreaming: false, aiBuffer: '', aiCallId: null, searchKeyword: '' }),
}));
