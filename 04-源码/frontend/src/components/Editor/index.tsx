/**
 * Tiptap 编辑器封装（§6.3.1）
 * 提供受控只读状态、来源标记和写作过程记录。
 */
import { useEditor, EditorContent, type Editor as TiptapEditor } from '@tiptap/react';
import Color from '@tiptap/extension-color';
import StarterKit from '@tiptap/starter-kit';
import TextStyle from '@tiptap/extension-text-style';
import Underline from '@tiptap/extension-underline';
import Placeholder from '@tiptap/extension-placeholder';
import { useEffect, useImperativeHandle, forwardRef, useRef } from 'react';
import { SourceMark } from './extensions/SourceMark';
import { KeystrokeTracker } from './extensions/KeystrokeTracker';
import { ClipboardGuard, type ClipboardRegisterPayload, type PasteDecision } from './extensions/ClipboardGuard';
import { FontSize } from './extensions/FontSize';
import type { TiptapDoc } from '@/types/domain';

const SOURCE_EXIT_SENTINEL = '\u200b';
type InsertOptions = { replaceSelection?: boolean };

export interface EditorHandle {
  insertAtCursor(
    text: string,
    source?: { sourceType: string; sourceRefId?: string; sourceDisplay?: string },
    options?: InsertOptions,
  ): { start: number; end: number } | null;
  flushKeystrokeBatch(): void;
  getText(): string;
  getJSON(): TiptapDoc;
  focus(): void;
  editor: TiptapEditor | null;
}

interface Props {
  initialContent?: TiptapDoc;
  onChange?: (json: TiptapDoc, text: string) => void;
  onKeystrokeBatch?: (b: { count: number; durationMs: number; charDelta: number }) => void;
  onKeystrokeProgress?: (b: { count: number; durationMs: number; charDelta: number }) => void;
  onPasteVerify?: (text: string, token: string | null, pos: number) => Promise<PasteDecision>;
  onRegisterCopy?: (payload: ClipboardRegisterPayload) => void | Promise<void>;
  onReady?: (editor: TiptapEditor | null) => void;
  readOnly?: boolean;
  placeholder?: string;
}

export const Editor = forwardRef<EditorHandle, Props>(function EditorImpl({
  initialContent,
  onChange,
  onKeystrokeBatch,
  onKeystrokeProgress,
  onPasteVerify = async () => ({ fallback: 'ALLOW' }),
  onRegisterCopy,
  onReady,
  readOnly = false,
  placeholder = '',
}, ref) {
  const lastSelectionRef = useRef<{ from: number; to: number } | null>(null);
  const lastNonEmptySelectionRef = useRef<{ from: number; to: number } | null>(null);
  const editor = useEditor({
    editable: !readOnly,
    extensions: [
      StarterKit.configure({ heading: { levels: [1, 2, 3] } }),
      TextStyle,
      Color.configure({ types: ['textStyle'] }),
      Underline,
      FontSize,
      SourceMark,
      Placeholder.configure({ placeholder }),
      KeystrokeTracker.configure({
        windowMs: 5000,
        onBatch: (b) => onKeystrokeBatch?.(b),
        onProgress: (b) => onKeystrokeProgress?.(b),
      }),
      ClipboardGuard.configure({ onRegister: onRegisterCopy, onVerify: onPasteVerify }),
    ],
    content: initialContent || { type: 'doc', content: [{ type: 'paragraph' }] },
    onUpdate: ({ editor: e }) => onChange?.(e.getJSON() as TiptapDoc, e.getText()),
  });

  useEffect(() => {
    if (editor && !editor.isDestroyed) editor.setEditable(!readOnly, false);
  }, [editor, readOnly]);

  useImperativeHandle(ref, () => ({
    insertAtCursor(text, source, options) {
      if (!editor || !editor.isEditable) return null;
      const { selection, doc } = editor.state;
      const preferredSelection = options?.replaceSelection
        ? lastNonEmptySelectionRef.current ?? lastSelectionRef.current
        : lastSelectionRef.current;
      const docLimit = Math.max(1, doc.content.size);
      const clampPos = (pos: number) => Math.min(Math.max(pos, 1), docLimit);
      const from = clampPos(preferredSelection?.from ?? selection.from);
      const to = clampPos(preferredSelection?.to ?? selection.to);
      const start = Math.min(from, to);
      const replaceTo = Math.max(from, to);
      const hasSelection = replaceTo > start;
      const end = start + text.length;
      if (source) {
        const chain = editor
          .chain()
          .focus()
          .command(({ tr }) => {
            tr.setMeta('jixueSkipKeystroke', true);
            return true;
          })
          .setTextSelection({ from: start, to: replaceTo });
        if (hasSelection) {
          chain.deleteSelection();
        }
        chain
          .setMark('sourceMark', {
            sourceType: source.sourceType,
            sourceRefId: source.sourceRefId,
            sourceDisplay: source.sourceDisplay,
          })
          .insertContent(text)
          .unsetMark('sourceMark')
          .insertContent(SOURCE_EXIT_SENTINEL)
          .setTextSelection({ from: end, to: end + 1 })
          .run();
      } else {
        const chain = editor.chain().focus().setTextSelection({ from: start, to: replaceTo });
        if (hasSelection) {
          chain.deleteSelection();
        }
        chain.insertContent(text).run();
      }
      return { start, end };
    },
    flushKeystrokeBatch() {
      const commands = editor?.commands as unknown as { flushKeystrokeBatch?: () => boolean } | undefined;
      commands?.flushKeystrokeBatch?.();
    },
    getText: () => editor?.getText() || '',
    getJSON: () => (editor?.getJSON() as TiptapDoc) || { type: 'doc', content: [] },
    focus: () => editor?.commands.focus(),
    editor,
  }), [editor]);

  useEffect(() => {
    if (!editor) {
      lastSelectionRef.current = null;
      lastNonEmptySelectionRef.current = null;
      return;
    }

    const syncSelection = () => {
      const { from, to, empty } = editor.state.selection;
      lastSelectionRef.current = { from, to };
      if (!empty) {
        lastNonEmptySelectionRef.current = { from, to };
      }
    };

    syncSelection();
    editor.on('selectionUpdate', syncSelection);
    editor.on('transaction', syncSelection);
    editor.on('focus', syncSelection);
    editor.on('blur', syncSelection);

    return () => {
      editor.off('selectionUpdate', syncSelection);
      editor.off('transaction', syncSelection);
      editor.off('focus', syncSelection);
      editor.off('blur', syncSelection);
    };
  }, [editor]);

  useEffect(() => () => editor?.destroy(), [editor]);
  useEffect(() => {
    onReady?.(editor);
    return () => onReady?.(null);
  }, [editor, onReady]);

  return <EditorContent editor={editor} className="jx-editor-content" />;
});
