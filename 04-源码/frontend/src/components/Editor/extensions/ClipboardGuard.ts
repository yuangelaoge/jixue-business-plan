/**
 * 剪贴板拦截（§5.3.2 / §7.4.2）
 * - copy：在输出文本中嵌入零宽字符编码的 token
 * - paste：读取 token，POST /clipboard/verify，按三档（ALLOW/QUOTE/BLOCKED）处理
 *
 * 注：为了保持组件可复用，具体的 register/verify 调用通过 options 注入。
 */
import { Extension } from '@tiptap/core';
import { Plugin, PluginKey } from '@tiptap/pm/state';
import type { EditorView } from '@tiptap/pm/view';
import { nanoid } from 'nanoid';
import { decodeClipboardPayload, encodeClipboardPayload } from '@/utils/clipboardPayload';

export type PasteDecision =
  | { fallback: 'ALLOW'; sourceRefId?: string; sourceType?: string; sourceDisplay?: string }
  | { fallback: 'QUOTE'; reason: string; sourceRefId?: string; sourceType?: string; sourceDisplay?: string }
  | { fallback: 'BLOCKED'; reason: string };

export interface ClipboardRegisterPayload {
  token: string;
  text: string;
  sourceType?: string;
  sourceRefId?: string;
  sourceDisplay?: string;
}

export interface ClipboardGuardOptions {
  /** copy 时登记 token 与来源元数据 */
  onRegister?: (payload: ClipboardRegisterPayload) => void | Promise<void>;
  /** paste 时校验（服务端返回 fallback） */
  onVerify: (text: string, token: string | null, pos: number) => Promise<PasteDecision>;
}

function normalizeSourceAttr(value: unknown): string | undefined {
  if (typeof value !== 'string') {
    return undefined;
  }
  const normalized = value.trim();
  return normalized ? normalized : undefined;
}

function resolveSelectionSourceMeta(view: EditorView) {
  const markType = view.state.schema.marks.sourceMark;
  const { from, to, empty } = view.state.selection;
  if (!markType || empty || to <= from) {
    return null;
  }

  let meta: Omit<ClipboardRegisterPayload, 'token' | 'text'> | null = null;
  let hasText = false;
  let mixed = false;

  view.state.doc.nodesBetween(from, to, (node, pos) => {
    if (mixed || !node.isText) {
      return;
    }

    const nodeStart = Math.max(from, pos);
    const nodeEnd = Math.min(to, pos + node.nodeSize);
    if (nodeEnd <= nodeStart) {
      return;
    }

    hasText = true;
    const mark = markType.isInSet(node.marks);
    if (!mark) {
      mixed = true;
      return;
    }

    const nextMeta = {
      sourceType: normalizeSourceAttr(mark.attrs.sourceType),
      sourceRefId: normalizeSourceAttr(mark.attrs.sourceRefId),
      sourceDisplay: normalizeSourceAttr(mark.attrs.sourceDisplay),
    };

    if (!nextMeta.sourceType) {
      mixed = true;
      return;
    }

    if (!meta) {
      meta = nextMeta;
      return;
    }

    if (meta.sourceType !== nextMeta.sourceType
      || meta.sourceRefId !== nextMeta.sourceRefId
      || meta.sourceDisplay !== nextMeta.sourceDisplay) {
      mixed = true;
    }
  });

  return hasText && !mixed ? meta : null;
}

export const ClipboardGuard = Extension.create<ClipboardGuardOptions>({
  name: 'clipboardGuard',

  addOptions() {
    return { onVerify: async () => ({ fallback: 'ALLOW' }) };
  },

  addProseMirrorPlugins() {
    const opts = this.options;
    return [
      new Plugin({
        key: new PluginKey('clipboardGuard'),
        props: {
          handleDOMEvents: {
            copy: (view, event) => {
              const selection = window.getSelection()?.toString() || '';
              if (!selection || !opts.onRegister || !view.editable) return false;
              const token = nanoid(12);
              const sourceMeta = resolveSelectionSourceMeta(view);
              event.preventDefault();
              const reportFailure = (error: unknown) => window.dispatchEvent(new CustomEvent('jixue:request-error', { detail: error instanceof Error ? error.message : '复制或来源登记失败，请重试' }));
              if (!navigator.clipboard) { reportFailure(new Error('当前浏览器无法访问剪贴板')); return true; }
              Promise.resolve(opts.onRegister?.({ token, text: selection, ...(sourceMeta ?? {}) }))
                .then(() => navigator.clipboard.writeText(encodeClipboardPayload(token, selection)))
                .catch(reportFailure);
              return true;
            },
          },
          transformPastedText(text) {
            // 同步阶段只做 token 剥离；真正的合规判定放到下面 transformPasted 里。
            return text.replace(/\u200B|\u200C|\u200D|\uFEFF/g, '');
          },
          handlePaste: (view, event) => {
            const text = event.clipboardData?.getData('text/plain') || '';
            if (!text) return false;
            const { token, text: cleanText } = decodeClipboardPayload(text);
            if (!cleanText || !view.editable) return true;
            const originalDoc = view.state.doc;
            const originalSelection = view.state.selection;
            const pos = view.state.selection.from;

            event.preventDefault();
            opts.onVerify(cleanText, token, pos).then((decision) => {
              if (view.isDestroyed || !view.editable) return;
              const { dispatch, state } = view;
              if (!state.doc.eq(originalDoc)) throw new Error('粘贴校验期间正文发生了变化，请在目标位置重新粘贴');
              const tr = state.tr.setSelection(originalSelection);
              const sourceMark = state.schema.marks.sourceMark;
              const mark =
                sourceMark && decision.fallback !== 'BLOCKED' && decision.sourceType
                  ? sourceMark.create({
                      sourceType: decision.sourceType,
                      sourceRefId: decision.sourceRefId ?? null,
                      sourceDisplay:
                        decision.sourceDisplay ??
                        (decision.fallback === 'QUOTE' ? 'paste-quote' : 'paste-compliant'),
                    })
                  : null;
              if (decision.fallback === 'BLOCKED') {
                return; // 外部通过 message 提示
              }
              if (decision.fallback === 'QUOTE') {
                const blockquote = state.schema.nodes.blockquote;
                const paragraph = state.schema.nodes.paragraph;
                if (blockquote && paragraph) {
                  const textNode = mark ? state.schema.text(cleanText, [mark]) : state.schema.text(cleanText);
                  const node = blockquote.create(null, paragraph.create(null, textNode));
                  tr.setMeta('jixueSkipKeystroke', true);
                  tr.replaceSelectionWith(node);
                  dispatch(tr);
                  return;
                }
              }
              // ALLOW
              const from = originalSelection.from;
              const to = originalSelection.to;
              tr.setMeta('jixueSkipKeystroke', true);
              tr.insertText(cleanText, from, to);
              if (mark) {
                tr.addMark(from, from + cleanText.length, mark);
              }
              dispatch(tr);
            }).catch((error: unknown) => {
              window.dispatchEvent(new CustomEvent('jixue:request-error', { detail: error instanceof Error ? error.message : '粘贴校验失败，请重试' }));
            });
            return true;
          },
        },
      }),
    ];
  },
});
