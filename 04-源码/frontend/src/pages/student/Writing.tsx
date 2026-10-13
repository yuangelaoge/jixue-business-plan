import { useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { Alert, App as AntdApp, Button, Space, Tabs, Tag, Tooltip, Typography } from 'antd';
import {
  ArrowLeftOutlined,
  CameraOutlined,
  CheckCircleFilled,
  ClockCircleOutlined,
  FileTextOutlined,
  HistoryOutlined,
  ProfileOutlined,
  SearchOutlined,
  SendOutlined,
  ThunderboltOutlined,
} from '@ant-design/icons';
import dayjs from 'dayjs';
import type { Editor as TiptapEditor } from '@tiptap/react';
import { studentApi } from '@/api/student.api';
import { Editor, type EditorHandle } from '@/components/Editor';
import { EditorToolbar } from '@/components/Editor/EditorToolbar';
import { AiPanel } from '@/components/AiPanel';
import { SearchPanel } from '@/components/SearchPanel';
import { VersionHistoryModal } from '@/components/VersionDrawer';
import { useAutoSave, readLocalDraft, discardLocalDraft, type LocalDraft } from '@/hooks/useAutoSave';
import { useEventReporter } from '@/hooks/useEventReporter';
import { WritingPageSkeleton } from '@/components/skeletons/PageSkeletons';
import { SAVE_STATE, STATE_LABEL } from '@/constants/copy';
import { useWritingStore } from '@/store/writing.store';
import { EditorEventType, PasteFallback, SubmissionState } from '@/types/enums';
import type { SearchHit, TiptapDoc } from '@/types/domain';
import type { ClipboardRegisterPayload, PasteDecision } from '@/components/Editor/extensions/ClipboardGuard';
import { isWritingClosed } from '@/utils/taskAccess';
import { buildPasteBlockedHint, buildPasteQuoteHint, resolveClipboardRules } from '@/utils/clipboardRules';
import { computeWordCount, formatWritingDuration } from '@/utils/wordCount';
import { getSubmitAvailability } from '@/utils/submitAvailability';
import './writing.css';

const { Text } = Typography;
const EDITABLE_STATES: SubmissionState[] = [
  SubmissionState.DRAFT,
  SubmissionState.DECLARED,
  SubmissionState.REFLECTED,
  SubmissionState.NEED_REVISION,
  SubmissionState.REJECTED,
];

function extractHeadings(doc: TiptapDoc) {
  const headings: Array<{ level: number; text: string }> = [];
  for (const node of doc.content || []) {
    if (node.type !== 'heading') continue;
    const level = Number((node.attrs as { level?: number })?.level) || 1;
    const text = (node.content || []).map((child) => child.text || '').join('').trim() || '未命名标题';
    headings.push({ level, text });
  }
  return headings;
}

export default function Writing() {
  const { submissionId = '' } = useParams();
  const nav = useNavigate();
  const { message } = AntdApp.useApp();
  const editorRef = useRef<EditorHandle>(null);
  const syncedSubmissionIdRef = useRef<string | null>(null);
  const lastServerWritingMsRef = useRef(0);
  const [editor, setEditor] = useState<TiptapEditor | null>(null);
  const [editorText, setEditorText] = useState<string | null>(null);
  const [selection, setSelection] = useState('');
  const [activeHeadingIdx, setActiveHeadingIdx] = useState(0);
  const [headings, setHeadings] = useState<Array<{ level: number; text: string }>>([]);
  const [wordCount, setWordCount] = useState(0);
  const [activeWritingMs, setActiveWritingMs] = useState(0);
  const [persistedWritingMs, setPersistedWritingMs] = useState(0);
  const [pendingWritingMs, setPendingWritingMs] = useState(0);
  const [versionModalOpen, setVersionModalOpen] = useState(false);
  const [isLeaving, setIsLeaving] = useState(false);
  const [snapshotPending, setSnapshotPending] = useState(false);
  const [recoveryDraft, setRecoveryDraft] = useState<LocalDraft | null>(null);
  const [activePanel, setActivePanel] = useState<'document' | 'outline' | 'tools'>('document');

  const { data, isLoading, error, refetch } = useQuery({
    refetchInterval: (query) => {
      const current = query.state.data?.submission;
      return current && [SubmissionState.SUBMITTED, SubmissionState.UNDER_REVIEW, SubmissionState.VALIDATION_REQUIRED].some((state) => state === current.state) ? 5000 : false;
    },
    queryKey: ['submission', submissionId],
    queryFn: () => studentApi.getSubmission(submissionId),
    enabled: !!submissionId,
  });
  const { data: aiQuota } = useQuery({
    queryKey: ['student-ai-quota'],
    queryFn: () => studentApi.getAiQuota(),
  });

  const saveState = useWritingStore((state) => state.saveState);
  const lastSavedAt = useWritingStore((state) => state.lastSavedAt);
  const bind = useWritingStore((state) => state.bind);

  const { report: reportSave, flushNow: flushPendingSave } = useAutoSave({ submissionId });
  const { push: pushEvent, flushNow: flushPendingEvents } = useEventReporter(submissionId);

  useEffect(() => {
    if (!data) return;
    bind(data.submission.id, data.content.version);
    const nextServerWritingMs = data.submission.effectiveWritingMs || 0;

    if (syncedSubmissionIdRef.current !== data.submission.id) {
      const localDraft = readLocalDraft(data.submission.id);
      if (localDraft && JSON.stringify(localDraft.json) !== JSON.stringify(data.content.contentJson)) setRecoveryDraft(localDraft);
      else { setRecoveryDraft(null); discardLocalDraft(data.submission.id); }
      setWordCount(computeWordCount(data.content.contentText || ''));
      setEditorText(data.content.contentText || '');
      setHeadings(extractHeadings(data.content.contentJson));
      syncedSubmissionIdRef.current = data.submission.id;
      lastServerWritingMsRef.current = nextServerWritingMs;
      setPersistedWritingMs(nextServerWritingMs);
      setPendingWritingMs(0);
      setActiveWritingMs(0);
      return;
    }

    const syncedDelta = Math.max(0, nextServerWritingMs - lastServerWritingMsRef.current);
    if (syncedDelta > 0) {
      lastServerWritingMsRef.current = nextServerWritingMs;
      setPersistedWritingMs(nextServerWritingMs);
      setPendingWritingMs((current) => Math.max(0, current - syncedDelta));
    }
  }, [bind, data]);

  useEffect(() => {
    const onSelectionChange = () => {
      setSelection(window.getSelection()?.toString().trim() || '');
    };
    document.addEventListener('selectionchange', onSelectionChange);
    return () => document.removeEventListener('selectionchange', onSelectionChange);
  }, []);

  const onEditorChange = (json: TiptapDoc, text: string) => {
    const nextWordCount = computeWordCount(text);
    setWordCount(nextWordCount);
    setEditorText(text);
    setHeadings(extractHeadings(json));
    reportSave(json, text, nextWordCount);
  };

  const onPasteVerify = async (
    text: string,
    token: string | null,
    pos: number,
  ): Promise<PasteDecision> => {
    const clipboardRules = resolveClipboardRules(data?.task);
    const quoteHint = buildPasteQuoteHint(clipboardRules);
    const blockedHint = buildPasteBlockedHint(clipboardRules);
    const result = await studentApi.clipboardVerify({
      submissionId,
      token: token || '',
      pastedText: text,
      pos,
    });

    if (result.fallback === PasteFallback.BLOCKED) {
      message.error(blockedHint);
    } else if (result.fallback === PasteFallback.QUOTE) {
      message.warning(quoteHint);
    }

    pushEvent({
      type: EditorEventType.PASTE,
      size: text.length,
      tokenOk: result.tokenOk,
      fallback: result.fallback,
    });

    if (result.fallback === PasteFallback.BLOCKED) {
      return { fallback: 'BLOCKED', reason: result.reason || blockedHint };
    }

    if (result.fallback === PasteFallback.QUOTE) {
      return {
        fallback: 'QUOTE',
        reason: result.reason || quoteHint,
        sourceType: result.sourceType,
        sourceRefId: result.sourceRefId,
        sourceDisplay: result.sourceDisplay,
      };
    }

    return {
      fallback: 'ALLOW',
      sourceType: result.sourceType,
      sourceRefId: result.sourceRefId,
      sourceDisplay: result.sourceDisplay,
    };
  };

  const onRegisterCopy = ({ token, text, sourceType, sourceRefId, sourceDisplay }: ClipboardRegisterPayload) => {
    pushEvent({ type: EditorEventType.COPY, text, range: [0, text.length] });
    return studentApi.clipboardRegister({
      submissionId,
      token,
      sourceType: (sourceType || 'SELF') as 'AI' | 'SEARCH' | 'SELF' | 'EXTERNAL',
      sourceRefId,
      sourceDisplay,
      text,
    }).then(() => undefined);
  };

  const onAiInsert = (text: string, aiCallId: string, options?: { replaceSelection?: boolean }) => {
    const range = editorRef.current?.insertAtCursor(
      text,
      { sourceType: 'AI', sourceRefId: aiCallId },
      options,
    );
    if (!range) { message.warning('当前稿件不可编辑'); return; }
    setActivePanel('document');
    pushEvent({ type: EditorEventType.INSERT_FROM_AI, aiCallId, text, pos: range?.start || 0 });
    message.success(options?.replaceSelection ? '已替换选中文本，并记录 AI 来源。' : '已插入到光标位置，并记录 AI 来源。');
  };

  const handleSearchCite = (hit: SearchHit) => {
    const insertedText = `"${hit.snippet}"`;
    const range = editorRef.current?.insertAtCursor(insertedText, {
      sourceType: 'SEARCH',
      sourceRefId: hit.docId,
    });
    if (!range) { message.warning('当前稿件不可编辑'); return; }
    setActivePanel('document');
    pushEvent({
      type: EditorEventType.INSERT_FROM_SEARCH,
      docId: hit.docId,
      text: hit.snippet,
      pos: range?.start || 0,
    });
    message.success('已将检索片段插入正文，并登记来源。');
  };

  const goSubmit = async () => {
    if (submitDisabled) {
      if (submitDisabledReason) {
        message.warning(submitDisabledReason);
      }
      return;
    }

    await leaveWriting(`/s/submit/${submissionId}`);
  };

  const leaveWriting = async (destination: string) => {
    if (isLeaving) return;
    setIsLeaving(true);
    editor?.setEditable(false, false);
    try {
      editorRef.current?.flushKeystrokeBatch();
      await flushPendingSave();
      await flushPendingEvents();
      nav(destination);
    } catch (error) {
      message.error(error instanceof Error ? error.message : '同步失败，尚未离开写作页，请重试');
    } finally {
      setIsLeaving(false);
      if (submission && EDITABLE_STATES.includes(submission.state) && !taskClosed) editor?.setEditable(true, false);
    }
  };

  const createSnapshot = async () => {
    setSnapshotPending(true);
    try {
      await flushPendingSave();
      await studentApi.snapshot(submissionId);
      message.success('已创建手动快照');
    } catch (error) {
      message.error(error instanceof Error ? error.message : '快照保存失败');
    } finally { setSnapshotPending(false); }
  };

  const task = data?.task;
  const submission = data?.submission;
  const reviewFeedback = data?.reviewFeedback;
  const taskClosed = isWritingClosed(task?.deadline, submission?.state);
  const currentContentText = editorText ?? data?.content.contentText ?? '';
  const submitAvailability = getSubmitAvailability({
    contentText: currentContentText,
    fallbackWordCount: wordCount,
    wordMin: task?.wordMin,
    wordMax: task?.wordMax,
    submissionState: submission?.state,
  });
  const currentWordCount = submitAvailability.wordCount;
  const targetMin = task?.wordMin || 0;
  const editorReadOnly = !!recoveryDraft || isLeaving || taskClosed || (submission ? !EDITABLE_STATES.includes(submission.state) : true);
  const submitDisabled = isLeaving || taskClosed || editorReadOnly || submitAvailability.submitDisabled;
  const submitDisabledReason = submitAvailability.disabledReason;
  const remainingToTarget = submitAvailability.remainingToTarget;


  const writingMinutes = useMemo(
    () => formatWritingDuration(persistedWritingMs + pendingWritingMs + activeWritingMs),
    [activeWritingMs, pendingWritingMs, persistedWritingMs],
  );

  const saveChip = useMemo(() => {
    const map: Record<string, { bg: string; fg: string; text: string; icon?: ReactNode }> = {
      idle: { bg: 'var(--border-soft)', fg: 'var(--text-muted)', text: SAVE_STATE.idle },
      saving: {
        bg: 'var(--warn-soft)',
        fg: 'var(--warn)',
        text: SAVE_STATE.saving,
        icon: <ClockCircleOutlined />,
      },
      saved: {
        bg: 'var(--success-soft)',
        fg: 'var(--success)',
        text: `${SAVE_STATE.saved} · ${lastSavedAt ? dayjs(lastSavedAt).format('HH:mm:ss') : ''}`,
        icon: <CheckCircleFilled />,
      },
      error: { bg: 'var(--danger-soft)', fg: 'var(--danger)', text: SAVE_STATE.error },
      offline: { bg: 'var(--warn-soft)', fg: 'var(--warn)', text: SAVE_STATE.offline },
    };
    const current = map[saveState] || map.idle;

    return (
      <span
        className="jx-w-save-chip"
        style={{
          display: 'inline-flex',
          alignItems: 'center',
          gap: 6,
          background: current.bg,
          color: current.fg,
          padding: '6px 12px',
          borderRadius: 20,
          fontSize: 12.5,
          fontWeight: 500,
        }}
      >
        {current.icon}
        {current.text}
      </span>
    );
  }, [lastSavedAt, saveState]);

  if (error) return <Alert type="error" showIcon message="稿件加载失败" description={error.message} action={<Button onClick={() => void refetch()}>重试</Button>} />;

  if (isLoading || !data || !submission || !task) {
    return <WritingPageSkeleton />;
  }



  return (
    <div className="jx-writing" data-active-panel={activePanel}>
      <header className="jx-w-top">
        <Button className="jx-w-back" type="text" icon={<ArrowLeftOutlined />} onClick={() => void leaveWriting('/s')} disabled={isLeaving}>
          返回任务
        </Button>

        <div className="jx-w-task">
          <div className="jx-w-task-meta">
            {task.courseName ? <span className="jx-tag jx-tag-primary jx-w-course" title={task.courseName}>{task.courseName}</span> : null}
            <span className="jx-tag jx-tag-warn">
              {STATE_LABEL[submission.state]} · 第 {submission.revisionRound + 1} 稿
            </span>
            <span>截止 {dayjs(task.deadline).format('MM-DD HH:mm')}</span>
          </div>

          <div
            title={task.title}
            style={{
              fontSize: 15,
              fontWeight: 600,
              whiteSpace: 'nowrap',
              overflow: 'hidden',
              textOverflow: 'ellipsis',
            }}
          >
            {task.title}
          </div>
        </div>

        <div className="jx-w-actions">
          {saveChip}
          <Button
            icon={<CameraOutlined />}
            onClick={() => void createSnapshot()} disabled={editorReadOnly} loading={snapshotPending}
          >
            手动快照
          </Button>
          <Button icon={<HistoryOutlined />} onClick={() => setVersionModalOpen(true)}>
            版本
          </Button>
          <Tooltip title={submitDisabled ? submitDisabledReason : ''}>
            <Button
              type="primary"
              icon={<SendOutlined />}
              onClick={() => void goSubmit()}
              loading={isLeaving}
              disabled={submitDisabled}
            >
              去提交
            </Button>
          </Tooltip>
        </div>
      </header>

      {recoveryDraft && <Alert type="warning" showIcon message="发现本机尚未同步的草稿" description="请先选择恢复或下载备份；选择保留服务器版本会清除这份本机草稿。" action={<Space wrap>
        <Button disabled={!editor || taskClosed || !EDITABLE_STATES.includes(submission.state)} onClick={() => { editor?.setEditable(true, false); editor?.commands.setContent(recoveryDraft.json, true); setRecoveryDraft(null); }}>恢复本机草稿</Button>
        <Button onClick={() => { const url = URL.createObjectURL(new Blob([recoveryDraft.text], { type: 'text/plain;charset=utf-8' })); const link = document.createElement('a'); link.href = url; link.download = `迹学-本机草稿-${submissionId}.txt`; link.click(); URL.revokeObjectURL(url); }}>下载备份</Button>
        <Button onClick={() => { discardLocalDraft(submissionId); setRecoveryDraft(null); }}>保留服务器版本</Button>
      </Space>} />}
      {taskClosed && <Alert type="info" showIcon message="任务已截止，当前稿件仅供查看，不能继续编辑或提交。" />}
      {submission.analyzeStatus === 'FAILED' && <Alert type="error" showIcon message="稿件分析失败" description={submission.analyzeLastError || "你的稿件已保存。请联系教师在待复核列表重试分析，无需重新提交。"} />}
      <nav className="jx-w-panel-switcher" aria-label="写作区域">
        <Button type={activePanel === 'document' ? 'primary' : 'text'} icon={<FileTextOutlined />} aria-pressed={activePanel === 'document'} aria-controls="writing-document" onClick={() => setActivePanel('document')}>正文</Button>
        <Button type={activePanel === 'outline' ? 'primary' : 'text'} icon={<ProfileOutlined />} aria-pressed={activePanel === 'outline'} aria-controls="writing-outline" onClick={() => setActivePanel('outline')}>大纲</Button>
        <Button type={activePanel === 'tools' ? 'primary' : 'text'} icon={<ThunderboltOutlined />} aria-pressed={activePanel === 'tools'} aria-controls="writing-tools" onClick={() => setActivePanel('tools')}>AI 与检索</Button>
      </nav>
      <div className="jx-w-body">
        <aside className="jx-w-left" id="writing-outline" aria-label="文档大纲与写作信息">
          <div
            style={{
              fontSize: 12,
              textTransform: 'uppercase',
              letterSpacing: 0.5,
              fontWeight: 600,
              color: 'var(--text-muted)',
              marginBottom: 14,
              display: 'flex',
              justifyContent: 'space-between',
            }}
          >
            文档大纲
            <Text
              style={{
                color: 'var(--primary)',
                fontSize: 11,
                fontWeight: 500,
                textTransform: 'none',
                letterSpacing: 0,
              }}
            >
              自动生成
            </Text>
          </div>

          {headings.length === 0 ? (
            <Text type="secondary" style={{ fontSize: 12 }}>
              使用 H1 / H2 / H3 创建小节后，这里会自动显示大纲。
            </Text>
          ) : (
            <ul style={{ listStyle: 'none', padding: 0, margin: 0 }}>
              {headings.map((heading, index) => (
                <li
                  key={`${heading.level}-${heading.text}-${index}`}
                  onClick={() => setActiveHeadingIdx(index)}
                  className={activeHeadingIdx === index ? 'jx-outline-item active' : 'jx-outline-item'}
                  style={{
                    paddingLeft: 10 + (heading.level - 1) * 12,
                    fontSize: heading.level === 1 ? 13 : heading.level === 2 ? 12.5 : 12,
                    color: heading.level === 1 ? 'var(--text)' : 'var(--text-muted)',
                  }}
                >
                  {heading.text}
                </li>
              ))}
            </ul>
          )}

          <div style={{ marginTop: 20, background: 'var(--bg)', borderRadius: 10, padding: 14 }}>
            <MetaRow l="达标目标" v={`${task.wordMin} 字`} />
            <MetaRow l="要求范围" v={`${task.wordMin} - ${task.wordMax} 字`} />
            <MetaRow l="当前字数" v={`${currentWordCount} 字`} color="var(--primary)" />
            <MetaRow l="写作时长" v={writingMinutes} />
            <MetaRow
              l="AI 配额"
              v={aiQuota ? `${aiQuota.remaining.toLocaleString()} / ${aiQuota.limit.toLocaleString()} 词元` : '同步中...'}
            />
            <MetaRow l="引用片段" v="自动记录" />
          </div>

          {reviewFeedback ? (
            <div className="jx-review-feedback-card">
              <div className="jx-review-feedback-card__title">
                {(reviewFeedback.decision === 'NEED_REVISION' || reviewFeedback.decision === 'REJECT') ? '教师修改意见' : '教师反馈'}
              </div>
              {reviewFeedback.score != null ? (
                <MetaRow l="当前得分" v={`${formatScore(reviewFeedback.score)} 分`} color="var(--primary)" />
              ) : null}
              {reviewFeedback.createdAt ? (
                <MetaRow l="反馈时间" v={dayjs(reviewFeedback.createdAt).format('MM-DD HH:mm')} />
              ) : null}
              <div className="jx-review-feedback-card__body">{reviewFeedback.comments || ''}</div>
            </div>
          ) : null}
        </aside>

        <section className="jx-w-mid" id="writing-document" aria-label="正文编辑区">
          <div className="jx-w-toolbar">
            <span style={{ flex: 1 }} />
            <Text type="secondary" style={{ fontSize: 12.5 }}>
              <b style={{ color: 'var(--text)' }}>{currentWordCount}</b> / {targetMin} 字 · 距离达标{' '}
              <b style={{ color: 'var(--text)' }}>{remainingToTarget}</b>
            </Text>
          </div>

          {editorReadOnly ? (
            <div className="jx-rich-toolbar jx-rich-toolbar--readonly">
              <div className="jx-rich-toolbar-group">
                <span className="jx-rich-toolbar-label">当前状态</span>
                <span className="jx-rich-toolbar-hint">
                  {getReadOnlyNotice(submission.state, reviewFeedback?.comments)}
                </span>
              </div>
            </div>
          ) : (
            <EditorToolbar editor={editor} />
          )}

          <div className="jx-w-editor">
            <Editor
              key={submissionId}
              ref={editorRef}
              initialContent={data.content.contentJson}
              onChange={onEditorChange}
              onKeystrokeBatch={(batch) => {
                setActiveWritingMs(0);
                setPendingWritingMs((current) => current + batch.durationMs);
                pushEvent({ type: EditorEventType.KEYSTROKE_BATCH, ...batch });
              }}
              onKeystrokeProgress={(batch) => setActiveWritingMs(batch.durationMs)}
              onPasteVerify={onPasteVerify}
              onRegisterCopy={onRegisterCopy}
              onReady={setEditor}
              readOnly={editorReadOnly}
              placeholder="在此开始撰写你的正文..."
            />
          </div>

          <div className="jx-w-footer">
            <Space size={6} wrap>
              <Tag bordered={false}>自动记录键入</Tag>
              <Tag bordered={false} color="purple">
                AI 改写
              </Tag>
              <Tag bordered={false} color="cyan">
                检索引用
              </Tag>
              <Tag bordered={false} color="green">
                粘贴合规
              </Tag>
            </Space>
            <Text type="secondary" style={{ fontSize: 12 }}>
              过程数据定期同步 · 版本 v{data.content.version}
            </Text>
          </div>
        </section>

        <aside className="jx-w-right" id="writing-tools" aria-label="AI 辅助与检索">
          <Tabs
            defaultActiveKey="ai"
            items={[
              {
                key: 'ai',
                label: (
                  <span>
                    <ThunderboltOutlined /> AI 辅助
                  </span>
                ),
                children: (
                  <AiPanel
                    submissionId={submissionId}
                    readOnly={editorReadOnly}
                    allowedScenes={task.allowedAiScenes || []}
                    selection={selection}
                    taskTitle={task.title}
                    taskDescription={task.description}
                    documentText={currentContentText}
                    quota={aiQuota}
                    onInsert={onAiInsert}
                  />
                ),
              },
              {
                key: 'search',
                label: (
                  <span>
                    <SearchOutlined /> 检索
                  </span>
                ),
                children: <SearchPanel readOnly={editorReadOnly} submissionId={submissionId} onCite={handleSearchCite} />,
              },
            ]}
          />
        </aside>
      </div>
      <VersionHistoryModal
        open={versionModalOpen}
        submissionId={submissionId}
        onClose={() => setVersionModalOpen(false)}
      />
    </div>
  );
}

function MetaRow({ l, v, color }: { l: string; v: string; color?: string }) {
  return (
    <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: 12, padding: '4px 0' }}>
      <span style={{ color: 'var(--text-muted)' }}>{l}</span>
      <span style={{ fontWeight: 500, color: color || 'inherit' }}>{v}</span>
    </div>
  );
}

function getReadOnlyNotice(state: SubmissionState, comments?: string | null) {
  switch (state) {
    case SubmissionState.SUBMITTED:
      return '稿件已提交，正文已锁定。分析完成后将进入教师复核。';
    case SubmissionState.VALIDATION_REQUIRED:
      return '系统为这篇提交生成了 R6 补充说明。补充说明不会阻塞复核，但会影响是否保留风格突变风险。';
    case SubmissionState.UNDER_REVIEW:
      return '教师正在复核当前稿件，暂不可继续编辑。';
    case SubmissionState.PASSED:
      return '该稿件已通过复核，已锁定为终稿。';
    default:
      return comments?.trim() || '当前稿件处于只读状态。';
  }
}

function formatScore(value: number) {
  return Number.isInteger(value) ? String(value) : value.toFixed(1);
}
