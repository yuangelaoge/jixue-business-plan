/**
 * 学生端 AI 面板
 * 仅允许固定 5 种模式，不支持自定义提示词。
 */
import { useEffect, useRef, useState, type ClipboardEvent as ReactClipboardEvent, type MouseEvent as ReactMouseEvent } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { App as AntdApp, Button, Segmented, Space, Tag, Tooltip, Typography } from 'antd';
import {
  CaretRightOutlined,
  CopyOutlined,
  ReloadOutlined,
  SendOutlined,
  ThunderboltOutlined,
} from '@ant-design/icons';
import { nanoid } from 'nanoid';
import { encodeClipboardPayload } from '@/utils/clipboardPayload';
import { studentApi } from '@/api/student.api';
import { streamAi } from '@/api/sse';
import { AI_SCENE_LABEL, AI_TIP } from '@/constants/copy';
import { useWritingStore } from '@/store/writing.store';
import { AiScene } from '@/types/enums';
import type { AiScene as AiSceneT } from '@/types/enums';
import type { AiQuota, AiSseMeta } from '@/types/domain';

const { Text } = Typography;

interface Props {
  submissionId: string;
  allowedScenes: AiSceneT[];
  selection?: string;
  taskTitle?: string;
  taskDescription?: string;
  documentText?: string;
  onInsert: (text: string, aiCallId: string, options?: { replaceSelection?: boolean }) => void;
  quota?: AiQuota;
  readOnly?: boolean;
}

const SCENE_META: Record<
  AiSceneT,
  {
    title: string;
    description: string;
    action: string;
    requiresSelection: boolean;
  }
> = {
  [AiScene.OUTLINE]: {
    title: '提纲建议',
    description: '系统会结合任务标题、任务说明和当前草稿，自动生成一份可直接落地的写作提纲。',
    action: '生成提纲',
    requiresSelection: false,
  },
  [AiScene.STRUCT]: {
    title: '结构建议',
    description: '系统会基于当前写作目标和草稿内容，给出段落组织、层次安排和衔接建议。',
    action: '生成结构建议',
    requiresSelection: false,
  },
  [AiScene.POLISH]: {
    title: '润色选中文本',
    description: '适合微调语气、顺滑表达和学术感。为避免误改，必须先选中要处理的原文。',
    action: '润色选中内容',
    requiresSelection: true,
  },
  [AiScene.REWRITE]: {
    title: '改写选中文本',
    description: '适合在不改变原意的前提下换一种写法，提升清晰度和表达节奏。',
    action: '改写选中内容',
    requiresSelection: true,
  },
  [AiScene.SUMMARY]: {
    title: '总结选中文本',
    description: '系统会对你选中的正文做压缩总结，适合快速生成摘要或段落概括。',
    action: '总结选中内容',
    requiresSelection: true,
  },
};

const FIXED_MODE_DISCLAIMER =
  '选择老师允许的写作场景使用 AI，核对生成内容，并在提交时如实说明使用方式。';


function preview(text: string, max = 120) {
  if (!text) return '';
  return text.length > max ? `${text.slice(0, max)}…` : text;
}

function describeModelStatus(meta: AiSseMeta | null) {
  if (!meta?.model) {
    return '等待服务端返回模型信息';
  }
  return meta.fallbackUsed ? `${meta.model} (fallback)` : meta.model;
}

export function AiPanel({
  submissionId,
  allowedScenes,
  selection,
  taskTitle,
  taskDescription,
  documentText,
  onInsert,
  quota,
  readOnly = false,
}: Props) {
  const { message } = AntdApp.useApp();
  const qc = useQueryClient();
  const [scene, setScene] = useState<AiSceneT>(allowedScenes[0] || AiScene.POLISH);
  const [activeModel, setActiveModel] = useState<AiSseMeta | null>(null);
  const [generationComplete, setGenerationComplete] = useState(false);
  const [copyPending, setCopyPending] = useState(false);
  const aiBuffer = useWritingStore((s) => s.aiBuffer);
  const aiStreaming = useWritingStore((s) => s.aiStreaming);
  const aiCallId = useWritingStore((s) => s.aiCallId);
  const resetAi = useWritingStore((s) => s.resetAi);
  const appendAi = useWritingStore((s) => s.appendAi);
  const setAiStreaming = useWritingStore((s) => s.setAiStreaming);
  const abortRef = useRef<AbortController | null>(null);

  const todayUsed = quota?.used ?? 0;
  const todayLimit = quota?.limit ?? 0;
  const todayRemaining = quota?.remaining ?? Math.max(0, todayLimit - todayUsed);
  const selectedText = selection?.trim() || '';
  const currentDraft = documentText?.trim() || '';
  const sceneMeta = SCENE_META[scene];
  const canRun = !readOnly && !!quota && todayRemaining > 0 && !aiStreaming && allowedScenes.length > 0 && (!sceneMeta.requiresSelection || !!selectedText);
  const canInsert = !readOnly && generationComplete && !aiStreaming && !!aiBuffer && !!aiCallId;
  const modelStatus = describeModelStatus(activeModel);
  const unavailableReason = readOnly ? '当前稿件为只读状态' : !quota ? 'AI 额度尚未加载完成' : todayRemaining <= 0 ? '今日 AI 额度已用完' : aiStreaming ? '请等待当前生成结束' : '请先在编辑区选中需要处理的正文内容';
  const preserveEditorSelection = (event: ReactMouseEvent<HTMLElement>) => {
    event.preventDefault();
  };

  useEffect(() => {
    if (!allowedScenes.length) return;
    if (!allowedScenes.includes(scene)) {
      setScene(allowedScenes[0]);
    }
  }, [allowedScenes, scene]);

  useEffect(() => {
    abortRef.current?.abort();
    resetAi();
    setActiveModel(null);
    setGenerationComplete(false);
    return () => { abortRef.current?.abort(); resetAi(); };
  }, [scene, submissionId, resetAi]);

  useEffect(() => {
    if (!readOnly) return;
    abortRef.current?.abort();
    setAiStreaming(false);
  }, [readOnly, setAiStreaming]);

  const buildAiClipboardPayload = async (text: string) => {
    const copiedText = text.trim() ? text : aiBuffer;
    if (!copiedText) {
      return '';
    }

    if (!aiCallId) {
      return copiedText;
    }

    const token = `jxai-${nanoid(12)}`;
    await studentApi
      .clipboardRegister({
        submissionId,
        token,
        sourceType: 'AI',
        sourceRefId: aiCallId,
        text: copiedText,
      });

    return encodeClipboardPayload(token, copiedText);
  };

  const handleAiCopy = async (text: string) => {
    const copiedText = text.trim() ? text : aiBuffer;
    if (!copiedText) {
      return;
    }

    if (!generationComplete || aiStreaming || readOnly) {
      message.warning('请在可编辑稿件中等待 AI 完整生成后，再复制带来源的内容');
      return;
    }
    setCopyPending(true);
    try {
      if (!navigator.clipboard) throw new Error('当前浏览器无法访问剪贴板');
      const payload = await buildAiClipboardPayload(copiedText);
      await navigator.clipboard.writeText(payload);
      message.success(aiCallId ? '已复制，粘贴回正文会自动标记为 AI 来源' : '已复制到剪贴板');
    } catch (error) {
      message.error(error instanceof Error ? error.message : '复制或来源登记失败，请重试');
    } finally { setCopyPending(false); }
  };

  const handleAiBufferCopy = (event: ReactClipboardEvent<HTMLDivElement>) => {
    if (!aiBuffer) return;
    event.preventDefault();
    if (copyPending) return;
    const selectedText = window.getSelection()?.toString() || aiBuffer;
    void handleAiCopy(selectedText);
  };

  const buildContextExcerpt = () => {
    const sections: string[] = [];
    if (taskTitle) {
      sections.push(`任务标题：${taskTitle}`);
    }
    if (taskDescription) {
      sections.push(`任务说明：${taskDescription}`);
    }
    if (currentDraft) {
      sections.push(`当前草稿：\n${currentDraft.slice(0, 1200)}`);
    }
    return sections.join('\n\n');
  };

  const run = () => {
    if (!canRun) {
      message.warning(unavailableReason);
      return;
    }

    abortRef.current?.abort();
    abortRef.current = new AbortController();
    resetAi();
    setActiveModel(null);
    setGenerationComplete(false);
    setAiStreaming(true);

    void streamAi(
      '/student/ai/generate',
      {
        submissionId,
        scene,
        prompt: '',
        selection: sceneMeta.requiresSelection ? selectedText : undefined,
        contextExcerpt: buildContextExcerpt() || undefined,
      },
      {
        onMeta: (meta) => {
          setActiveModel(meta);
          setAiStreaming(true, meta.aiCallId);
        },
        onToken: ({ text }) => appendAi(text),
        onDone: () => {
          setGenerationComplete(true);
          setAiStreaming(false);
          qc.invalidateQueries({ queryKey: ['student-ai-quota'] });
        },
        onError: (err) => {
          setAiStreaming(false);
          message.error(err.msg || 'AI 生成失败');
          qc.invalidateQueries({ queryKey: ['student-ai-quota'] });
        },
      },
      abortRef.current.signal,
    ).catch((error: unknown) => {
      if (error instanceof DOMException && error.name === 'AbortError') {
        return;
      }
      setAiStreaming(false);
      message.error(error instanceof Error ? error.message : 'AI 连接失败，请稍后再试');
    });
  };

  const stop = () => {
    abortRef.current?.abort();
    setAiStreaming(false);
  };

  if (!allowedScenes.length) {
    return <Text type="secondary">当前任务未开放学生 AI 模式。</Text>;
  }

  return (
    <div>
      <div
        style={{
          fontSize: 12,
          textTransform: 'uppercase',
          letterSpacing: 0.5,
          fontWeight: 600,
          color: 'var(--text-muted)',
          marginBottom: 10,
        }}
      >
        写作场景
      </div>
      <Segmented
        block
        value={scene}
        onChange={(value) => setScene(value as AiSceneT)}
        options={allowedScenes.map((item) => ({ value: item, label: AI_SCENE_LABEL[item] }))}
        style={{ marginBottom: 14 }}
      />

      <div
        style={{
          background: 'linear-gradient(180deg, #ffffff 0%, #f8fafc 100%)',
          border: '1px solid var(--border-soft)',
          borderRadius: 14,
          padding: 14,
          marginBottom: 12,
          boxShadow: '0 10px 30px rgba(15, 23, 42, 0.04)',
        }}
      >
        <div style={{ display: 'flex', justifyContent: 'space-between', gap: 12, alignItems: 'flex-start' }}>
          <div>
            <div style={{ fontSize: 12, color: 'var(--text-mute2)', marginBottom: 4 }}>固定模式</div>
            <div style={{ fontSize: 16, fontWeight: 700, color: 'var(--text)' }}>{sceneMeta.title}</div>
          </div>
          <Space size={8} wrap>
            <Tag color={activeModel?.fallbackUsed ? 'volcano' : 'geekblue'}>
              {activeModel?.model || '等待模型信息'}
            </Tag>
            <Tag color={sceneMeta.requiresSelection ? 'gold' : 'blue'}>
              {sceneMeta.requiresSelection ? '需选中文本' : '自动读取任务'}
            </Tag>
          </Space>
        </div>

        <div style={{ marginTop: 10, fontSize: 13, lineHeight: 1.75, color: 'var(--text)' }}>
          {sceneMeta.description}
        </div>

        <div
          style={{
            display: 'grid',
            gap: 10,
            marginTop: 14,
            padding: 12,
            borderRadius: 12,
            background: 'rgba(255, 255, 255, 0.75)',
            border: '1px solid rgba(148, 163, 184, 0.18)',
          }}
        >
          <ContextRow label="任务标题" value={taskTitle || '当前任务信息已就绪'} />
          <ContextRow label="任务说明" value={taskDescription ? preview(taskDescription, 90) : '将自动读取任务说明'} />
          <ContextRow
            label="当前草稿"
            value={currentDraft ? `已读取 ${currentDraft.length.toLocaleString()} 字上下文` : '当前草稿为空，将优先根据任务要求生成'}
          />
          <ContextRow
            label="选中文本"
            value={
              selectedText
                ? `已选中 ${selectedText.length.toLocaleString()} 字`
                : sceneMeta.requiresSelection
                  ? '请先在编辑区选中需要处理的文本'
                  : '本模式不强制要求选中文本'
            }
            highlight={sceneMeta.requiresSelection && !selectedText}
          />
          <ContextRow
            label="AI 模型"
            value={modelStatus}
            highlight={!!activeModel?.fallbackUsed}
          />
        </div>

        {selectedText ? (
          <div
            style={{
              marginTop: 12,
              padding: 12,
              borderRadius: 12,
              background: '#f8fafc',
              border: '1px solid #e2e8f0',
            }}
          >
            <div style={{ fontSize: 12, color: 'var(--text-mute2)', marginBottom: 6 }}>选中文本预览</div>
            <div style={{ fontSize: 13, lineHeight: 1.75, color: 'var(--text)' }}>{preview(selectedText, 180)}</div>
          </div>
        ) : null}

        <div style={{ display: 'flex', justifyContent: 'space-between', marginTop: 12, fontSize: 11.5, color: 'var(--text-mute2)' }}>
          <span>学生端仅支持固定 5 种 AI 模式，不支持自定义提示词</span>
          <span>
            {quota ? `今日词元 · 已用 ${todayUsed.toLocaleString()} / ${todayLimit.toLocaleString()} · 剩余 ${todayRemaining.toLocaleString()}` : 'AI 额度尚未加载'}
          </span>
        </div>
      </div>

      <Space style={{ width: '100%', justifyContent: 'space-between', marginBottom: 12 }}>
        <Tooltip title={canRun ? '' : unavailableReason}>
          <Button
            icon={<SendOutlined />}
            onMouseDown={preserveEditorSelection}
            onClick={run}
            loading={aiStreaming}
            type="primary"
            disabled={!canRun}
          >
            {aiStreaming ? '生成中…' : sceneMeta.action}
          </Button>
        </Tooltip>
        {aiStreaming ? <Button onMouseDown={preserveEditorSelection} onClick={stop}>停止</Button> : null}
      </Space>

      {(aiBuffer || aiStreaming) && (
        <div
          style={{
            background: 'linear-gradient(135deg, #FAF5FF 0%, #EEF2FF 100%)',
            border: '1px solid #E0E7FF',
            borderRadius: 10,
            padding: 14,
            fontSize: 13,
            lineHeight: 1.75,
            color: '#1E1B4B',
          }}
        >
          <div
            style={{
              display: 'flex',
              justifyContent: 'space-between',
              fontSize: 11.5,
              color: '#6D28D9',
              marginBottom: 10,
              fontWeight: 500,
            }}
          >
            <span>
              <ThunderboltOutlined /> {aiStreaming ? '生成中' : '已生成'} · {AI_SCENE_LABEL[scene]}
              {aiStreaming ? <BlinkDot /> : null}
            </span>
            <span>{aiCallId || '—'}</span>
          </div>
          <div style={{ whiteSpace: 'pre-wrap' }} onCopy={handleAiBufferCopy}>
            {aiBuffer}
          </div>
          <Space style={{ marginTop: 12 }} size={6}>
            <Button size="small" icon={<ReloadOutlined />} onMouseDown={preserveEditorSelection} onClick={run} disabled={!canRun}>
              重新生成
            </Button>
            <Button
              size="small"
              icon={<CopyOutlined />}
              onMouseDown={preserveEditorSelection}
              onClick={() => {
                void handleAiCopy(aiBuffer);
              }}
              disabled={!generationComplete || readOnly || aiStreaming}
              loading={copyPending}
            >
              复制
            </Button>
            <Tooltip title={canInsert ? '' : readOnly ? '当前稿件为只读状态' : '仅完整生成成功的内容可插入；中断或失败后请重新生成'}>
              <Button
                type="primary"
                size="small"
                icon={<CaretRightOutlined />}
                disabled={!canInsert}
                onMouseDown={preserveEditorSelection}
                onClick={() => aiCallId && onInsert(aiBuffer, aiCallId, { replaceSelection: sceneMeta.requiresSelection })}
              >
                {sceneMeta.requiresSelection ? '插入为 AI 改写' : '插入到光标'}
              </Button>
            </Tooltip>
          </Space>
        </div>
      )}

      <div
        style={{
          background: 'var(--warn-soft)',
          borderRadius: 8,
          padding: '10px 12px',
          fontSize: 11.5,
          color: '#92400E',
          marginTop: 14,
          lineHeight: 1.6,
        }}
      >
        ⚠ {AI_TIP.sourceRecord} {AI_TIP.rewriteTip}
      </div>
      <Text type="secondary" style={{ display: 'block', marginTop: 8, fontSize: 11, lineHeight: 1.5 }}>
        {FIXED_MODE_DISCLAIMER}
      </Text>
    </div>
  );
}

function ContextRow({ label, value, highlight = false }: { label: string; value: string; highlight?: boolean }) {
  return (
    <div style={{ display: 'grid', gridTemplateColumns: '72px 1fr', gap: 10, alignItems: 'start' }}>
      <span style={{ fontSize: 12, color: 'var(--text-mute2)' }}>{label}</span>
      <span style={{ fontSize: 12.5, color: highlight ? 'var(--danger)' : 'var(--text)' }}>{value}</span>
    </div>
  );
}

function BlinkDot() {
  return (
    <span
      style={{
        display: 'inline-block',
        width: 6,
        height: 6,
        background: '#8B5CF6',
        borderRadius: '50%',
        marginLeft: 6,
        animation: 'jx-pulse 1.2s infinite',
      }}
    />
  );
}
