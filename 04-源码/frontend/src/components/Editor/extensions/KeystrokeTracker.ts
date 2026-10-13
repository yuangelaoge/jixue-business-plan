/**
 * 键盘批次采集：5 秒窗口聚合为 KEYSTROKE_BATCH 事件。
 * 在 batch flush 之前也会持续上报当前活动窗口的累计时长，便于左侧统计实时显示。
 */
import { Extension } from '@tiptap/core';
import type { Transaction } from '@tiptap/pm/state';

declare module '@tiptap/core' {
  interface Commands<ReturnType> {
    keystrokeTracker: {
      flushKeystrokeBatch: () => ReturnType;
    };
  }
}

export interface KeystrokeTrackerOptions {
  windowMs: number;
  onBatch: (ev: { count: number; durationMs: number; charDelta: number }) => void;
  onProgress?: (ev: { count: number; durationMs: number; charDelta: number }) => void;
}

export const KeystrokeTracker = Extension.create<KeystrokeTrackerOptions>({
  name: 'keystrokeTracker',

  addOptions() {
    return {
      windowMs: 5000,
      onBatch: () => {},
      onProgress: () => {},
    };
  },

  addStorage() {
    return { count: 0, startedAt: 0, charDelta: 0, timer: 0 as unknown as number };
  },

  addCommands() {
    return {
      flushKeystrokeBatch:
        () =>
        () => {
          const self = this as unknown as {
            storage: { count: number; startedAt: number; charDelta: number; timer: number };
            options: KeystrokeTrackerOptions;
          };
          flushBatch(self.storage, self.options);
          return true;
        },
    };
  },

  onTransaction({ transaction }) {
    if (!transaction.docChanged || shouldSkipTrackedTransaction(transaction)) return;

    const self = this as unknown as {
      storage: { count: number; startedAt: number; charDelta: number; timer: number };
      options: KeystrokeTrackerOptions;
    };
    const now = Date.now();
    if (!self.storage.startedAt) self.storage.startedAt = now;
    self.storage.count += 1;
    self.storage.charDelta += Math.abs(transaction.doc.content.size - transaction.before.content.size) || 1;
    self.options.onProgress?.({
      count: self.storage.count,
      durationMs: Math.max(now - self.storage.startedAt, 1),
      charDelta: self.storage.charDelta,
    });

    clearTimeout(self.storage.timer);
    self.storage.timer = window.setTimeout(() => {
      flushBatch(self.storage, self.options);
    }, self.options.windowMs);
  },
});

function flushBatch(
  storage: { count: number; startedAt: number; charDelta: number; timer: number },
  options: KeystrokeTrackerOptions,
) {
  clearTimeout(storage.timer);
  if (!storage.startedAt || storage.count <= 0) {
    options.onProgress?.({ count: 0, durationMs: 0, charDelta: 0 });
    return;
  }
  const durationMs = Math.max(Date.now() - storage.startedAt, 1);
  options.onBatch({
    count: storage.count,
    durationMs,
    charDelta: storage.charDelta,
  });
  storage.count = 0;
  storage.startedAt = 0;
  storage.charDelta = 0;
  options.onProgress?.({ count: 0, durationMs: 0, charDelta: 0 });
}

function shouldSkipTrackedTransaction(transaction: Transaction) {
  if (transaction.getMeta('jixueSkipKeystroke')) {
    return true;
  }
  const uiEvent = String(transaction.getMeta('uiEvent') || '').toLowerCase();
  return ['paste', 'drop', 'cut'].includes(uiEvent);
}
