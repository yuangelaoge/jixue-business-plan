import { useEffect, useMemo, useState } from 'react';
import { Button, Segmented, Select, Space, Tooltip } from 'antd';
import {
  BoldOutlined,
  ClearOutlined,
  FontColorsOutlined,
  ItalicOutlined,
  RedoOutlined,
  UnderlineOutlined,
  UndoOutlined,
} from '@ant-design/icons';
import type { Editor as TiptapEditor } from '@tiptap/react';

interface Props {
  editor: TiptapEditor | null;
}

type BlockMode = 'paragraph' | 'h1' | 'h2';

const DEFAULT_COLOR = '#1f2937';
const DEFAULT_FONT_SIZE = '16px';

const FONT_SIZE_OPTIONS = [
  { label: '紧凑', value: '14px' },
  { label: '标准', value: '16px' },
  { label: '舒展', value: '18px' },
  { label: '强调', value: '22px' },
];

const COLOR_OPTIONS = [
  { label: '墨黑', value: '#1f2937' },
  { label: '靛蓝', value: '#4f46e5' },
  { label: '青绿', value: '#0f766e' },
  { label: '珊瑚', value: '#dc2626' },
  { label: '琥珀', value: '#d97706' },
  { label: '石墨', value: '#64748b' },
];

interface ToolbarState {
  block: BlockMode;
  bold: boolean;
  italic: boolean;
  underline: boolean;
  fontSize: string;
  color: string;
  canUndo: boolean;
  canRedo: boolean;
}

function normalizeColor(color?: string) {
  return (color || DEFAULT_COLOR).toLowerCase().replace(/\s+/g, '');
}

export function EditorToolbar({ editor }: Props) {
  const [toolbarState, setToolbarState] = useState<ToolbarState>({
    block: 'paragraph',
    bold: false,
    italic: false,
    underline: false,
    fontSize: DEFAULT_FONT_SIZE,
    color: DEFAULT_COLOR,
    canUndo: false,
    canRedo: false,
  });

  useEffect(() => {
    if (!editor) return;

    const syncToolbar = () => {
      const textStyleAttrs = editor.getAttributes('textStyle');
      setToolbarState({
        block: editor.isActive('heading', { level: 1 })
          ? 'h1'
          : editor.isActive('heading', { level: 2 })
            ? 'h2'
            : 'paragraph',
        bold: editor.isActive('bold'),
        italic: editor.isActive('italic'),
        underline: editor.isActive('underline'),
        fontSize: textStyleAttrs.fontSize || DEFAULT_FONT_SIZE,
        color: normalizeColor(textStyleAttrs.color),
        canUndo: editor.can().chain().focus().undo().run(),
        canRedo: editor.can().chain().focus().redo().run(),
      });
    };

    syncToolbar();
    editor.on('selectionUpdate', syncToolbar);
    editor.on('transaction', syncToolbar);
    editor.on('update', syncToolbar);

    return () => {
      editor.off('selectionUpdate', syncToolbar);
      editor.off('transaction', syncToolbar);
      editor.off('update', syncToolbar);
    };
  }, [editor]);

  const fontSizeOptions = useMemo(
    () => FONT_SIZE_OPTIONS.map((item) => ({ label: item.label, value: item.value })),
    [],
  );

  if (!editor) {
    return (
      <div className="jx-rich-toolbar">
        <div className="jx-rich-toolbar-group">
          <span className="jx-rich-toolbar-label">格式工具</span>
          <span className="jx-rich-toolbar-hint">正在连接编辑器…</span>
        </div>
      </div>
    );
  }

  const setBlock = (mode: BlockMode) => {
    const chain = editor.chain().focus();
    if (mode === 'paragraph') {
      chain.setParagraph().run();
      return;
    }
    chain.toggleHeading({ level: mode === 'h1' ? 1 : 2 }).run();
  };

  const clearFormatting = () => {
    editor.chain().focus().clearNodes().unsetAllMarks().unsetFontSize().setColor(DEFAULT_COLOR).run();
  };

  return (
    <div className="jx-rich-toolbar">
      <div className="jx-rich-toolbar-group">
        <span className="jx-rich-toolbar-label">结构</span>
        <Segmented
          size="middle"
          value={toolbarState.block}
          onChange={(value) => setBlock(value as BlockMode)}
          options={[
            { label: '正文', value: 'paragraph' },
            { label: 'H1', value: 'h1' },
            { label: 'H2', value: 'h2' },
          ]}
        />
      </div>

      <div className="jx-rich-toolbar-group">
        <span className="jx-rich-toolbar-label">字形</span>
        <Space.Compact>
          <Tooltip title="加粗">
            <Button
              type={toolbarState.bold ? 'primary' : 'default'}
              icon={<BoldOutlined />}
              onClick={() => editor.chain().focus().toggleBold().run()}
            />
          </Tooltip>
          <Tooltip title="斜体">
            <Button
              type={toolbarState.italic ? 'primary' : 'default'}
              icon={<ItalicOutlined />}
              onClick={() => editor.chain().focus().toggleItalic().run()}
            />
          </Tooltip>
          <Tooltip title="下划线">
            <Button
              type={toolbarState.underline ? 'primary' : 'default'}
              icon={<UnderlineOutlined />}
              onClick={() => editor.chain().focus().toggleUnderline().run()}
            />
          </Tooltip>
        </Space.Compact>
      </div>

      <div className="jx-rich-toolbar-group">
        <span className="jx-rich-toolbar-label">字号</span>
        <Select
          value={toolbarState.fontSize}
          onChange={(value) => editor.chain().focus().setFontSize(value).run()}
          options={fontSizeOptions}
          size="middle"
          variant="borderless"
          popupMatchSelectWidth={false}
          className="jx-rich-toolbar-select"
        />
      </div>

      <div className="jx-rich-toolbar-group">
        <span className="jx-rich-toolbar-label">
          <FontColorsOutlined /> 颜色
        </span>
        <div className="jx-rich-toolbar-swatches">
          {COLOR_OPTIONS.map((option) => (
            <button
              key={option.value}
              type="button"
              aria-label={option.label}
              title={option.label}
              className={toolbarState.color === normalizeColor(option.value) ? 'jx-color-swatch active' : 'jx-color-swatch'}
              style={{ background: option.value }}
              onClick={() => editor.chain().focus().setColor(option.value).run()}
            />
          ))}
        </div>
      </div>

      <div className="jx-rich-toolbar-group jx-rich-toolbar-actions">
        <Button icon={<ClearOutlined />} onClick={clearFormatting}>
          清除格式
        </Button>
        <Space.Compact>
          <Tooltip title="撤销">
            <Button icon={<UndoOutlined />} disabled={!toolbarState.canUndo} onClick={() => editor.chain().focus().undo().run()} />
          </Tooltip>
          <Tooltip title="重做">
            <Button icon={<RedoOutlined />} disabled={!toolbarState.canRedo} onClick={() => editor.chain().focus().redo().run()} />
          </Tooltip>
        </Space.Compact>
      </div>
    </div>
  );
}
