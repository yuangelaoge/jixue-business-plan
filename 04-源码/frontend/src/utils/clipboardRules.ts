import type { Task } from '@/types/domain';

export interface ClipboardRules extends Record<string, unknown> {
  smallMax: number;
  quoteMax: number;
}

export const DEFAULT_CLIPBOARD_RULES: ClipboardRules = {
  smallMax: 20,
  quoteMax: 100,
};

function toNonNegativeInt(value: unknown): number | null {
  if (typeof value === 'number' && Number.isFinite(value)) {
    return Math.max(0, Math.round(value));
  }
  if (typeof value === 'string' && value.trim()) {
    const parsed = Number(value);
    if (Number.isFinite(parsed)) {
      return Math.max(0, Math.round(parsed));
    }
  }
  return null;
}

export function resolveClipboardRules(task?: Pick<Task, 'clipboardRuleJson'> | null): ClipboardRules {
  const raw = task?.clipboardRuleJson || {};
  const smallMax = toNonNegativeInt(raw.smallMax) ?? DEFAULT_CLIPBOARD_RULES.smallMax;
  const quoteMax = Math.max(
    smallMax,
    toNonNegativeInt(raw.quoteMax) ?? DEFAULT_CLIPBOARD_RULES.quoteMax,
  );
  return { smallMax, quoteMax };
}

export function buildPasteQuoteHint(rules: ClipboardRules) {
  return `外部粘贴超过 ${rules.smallMax} 字，已降级为引用块。`;
}

export function buildPasteBlockedHint(rules: ClipboardRules) {
  return `外部粘贴超过 ${rules.quoteMax} 字，依据任务规则已被阻止，请改写后再使用。`;
}

export function buildPasteRuleDescription(rules: ClipboardRules) {
  return `外部粘贴超过 ${rules.quoteMax} 字会被拦截，超过 ${rules.smallMax} 字会被降级为引用，相关过程行为会被记录，请规范作答。`;
}
