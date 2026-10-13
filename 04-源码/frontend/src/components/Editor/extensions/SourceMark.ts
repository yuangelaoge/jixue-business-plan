import { Mark, mergeAttributes } from '@tiptap/core';
import { Plugin, PluginKey } from '@tiptap/pm/state';
import type { MarkType, Node as ProseMirrorNode } from '@tiptap/pm/model';
import type { EditorView } from '@tiptap/pm/view';

export interface SourceMarkAttrs {
  sourceType: string;
  sourceRefId?: string;
  sourceDisplay?: string;
}

function clearSourceMarkFromStoredMarks(view: EditorView) {
  const markType = view.state.schema.marks.sourceMark;
  if (!markType) {
    return;
  }

  const currentMarks = view.state.storedMarks ?? view.state.selection.$from.marks();
  if (!markType.isInSet(currentMarks || [])) {
    return;
  }

  view.dispatch(view.state.tr.setStoredMarks((currentMarks || []).filter((mark) => mark.type !== markType)));
}

function rangeHasSourceMark(doc: ProseMirrorNode, markType: MarkType, from: number, to: number) {
  if (to <= from) {
    return false;
  }

  let found = false;
  doc.nodesBetween(from, to, (node) => {
    if (found || !node.isText) {
      return;
    }
    if (markType.isInSet(node.marks)) {
      found = true;
    }
  });
  return found;
}

export const SourceMark = Mark.create<{ HTMLAttributes: Record<string, string> }>({
  name: 'sourceMark',
  inclusive: false,

  addOptions() {
    return { HTMLAttributes: {} };
  },

  addAttributes() {
    return {
      sourceType: { default: 'AI' },
      sourceRefId: { default: null },
      sourceDisplay: { default: null },
    };
  },

  parseHTML() {
    return [{ tag: 'span[data-source-type]' }];
  },

  renderHTML({ HTMLAttributes }) {
    const displayType = String(HTMLAttributes.sourceDisplay || HTMLAttributes.sourceType || 'ai')
      .trim()
      .toLowerCase();
    return [
      'span',
      mergeAttributes(HTMLAttributes, {
        'data-source-type': HTMLAttributes.sourceType,
        'data-source-id': HTMLAttributes.sourceRefId ?? '',
        'data-source-display': HTMLAttributes.sourceDisplay ?? '',
        class: `jx-source jx-source-${displayType}`,
      }),
      0,
    ];
  },

  addProseMirrorPlugins() {
    return [
      new Plugin({
        key: new PluginKey('sourceMarkSanitizer'),
        appendTransaction: (transactions, _oldState, newState) => {
          const markType = newState.schema.marks.sourceMark;
          if (!markType) {
            return null;
          }

          const relevantTransactions = transactions.filter((transaction) => {
            const uiEvent = String(transaction.getMeta('uiEvent') || '');
            return transaction.docChanged && ['input', 'composition', 'paste'].includes(uiEvent);
          });
          if (relevantTransactions.length === 0) {
            return null;
          }

          const tr = newState.tr;
          let changed = false;
          for (const transaction of relevantTransactions) {
            for (const map of transaction.mapping.maps) {
              map.forEach((_oldStart, _oldEnd, newStart, newEnd) => {
                if (newEnd <= newStart) {
                  return;
                }
                if (!rangeHasSourceMark(newState.doc, markType, newStart, newEnd)) {
                  return;
                }
                tr.removeMark(newStart, newEnd, markType);
                changed = true;
              });
            }
          }

          return changed ? tr : null;
        },
        props: {
          handleTextInput: (view, from, to, text) => {
            const markType = view.state.schema.marks.sourceMark;
            if (!markType) {
              return false;
            }

            const tr = view.state.tr.insertText(text, from, to);
            tr.removeMark(from, from + text.length, markType);
            view.dispatch(tr);
            return true;
          },
          handleDOMEvents: {
            beforeinput: (view, event) => {
              const inputType =
                typeof event === 'object' && event && 'inputType' in event
                  ? String((event as InputEvent).inputType || '')
                  : '';
              if (!inputType.startsWith('insert')) {
                return false;
              }

              clearSourceMarkFromStoredMarks(view);
              return false;
            },
            compositionstart: (view) => {
              clearSourceMarkFromStoredMarks(view);
              return false;
            },
          },
        },
      }),
    ];
  },
});
