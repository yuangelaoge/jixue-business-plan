import { useEffect, useMemo, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Alert, App as AntdApp, Button, Empty, Input, InputNumber, Segmented, Space, Tabs, Tag, Typography } from 'antd';
import { ArrowLeftOutlined } from '@ant-design/icons';
import dayjs from 'dayjs';
import { BizError } from '@/api/request';
import { AnalysisRetryButton } from '@/components/AnalysisRetryButton';
import { teacherApi } from '@/api/teacher.api';
import { SubmissionReviewSkeleton } from '@/components/skeletons/PageSkeletons';
import { AI_SCENE_LABEL, REVIEW_DECISION_LABEL, RISK_RULE_LABEL, SEVERITY_LABEL, STATE_LABEL } from '@/constants/copy';
import type { RiskSegment, TimelineData } from '@/types/domain';
import { ErrorCode, ReviewDecision, RiskStatus, Severity, SubmissionState } from '@/types/enums';
import './review.css';

const { Paragraph, Text } = Typography;

type SourceRecord = { id: string; type: string; start: number; end: number; text: string; unsourced: 0 | 1 };
type SourcesPayload = { coverage: number; sources: SourceRecord[] };
type SupportedReviewDecision = typeof ReviewDecision.PASS | typeof ReviewDecision.NEED_REVISION;

const EVIDENCE_LABEL: Record<string, string> = {
  windowStart: '检测开始',
  windowEnd: '检测结束',
  textDelta: '文本净增',
  keystrokeChars: '键入痕迹',
  legitInsertChars: 'AI/检索插入',
  unexplainedChars: '未解释新增',
  baseline: '比对基准',
  firstReach80pct: '达到 80% 时间',
  deadline: '任务截止',
  gapHours: '距截止时间',
  verFrom: '上一版本',
  verTo: '当前版本',
  distance: '版本差异度',
  similarity: '版本相似度',
  wordDelta: '字数变化',
  changeStart: '变动起点',
  changeEnd: '变动终点',
  length: '无来源长度',
  keystrokeCoverage: '键盘覆盖率',
  excerpt: '片段摘要',
  reason: '触发原因',
  actualScenes: '实际 AI 场景',
  missing: '漏报场景',
  declared: '声明场景',
  estimatedRatio: '系统估算占比',
  declaredRatio: '学生声明占比',
  pairIndex: '段落对位置',
  confidence: '判断置信度',
  dominantDiff: '主要差异',
  reasons: '差异依据',
  effectiveScore: '综合风险分',
  compensations: '风险降级依据',
};

const EVIDENCE_DATE_KEYS = new Set(['windowStart', 'windowEnd', 'firstReach80pct', 'deadline']);
const EVIDENCE_PERCENT_KEYS = new Set([
  'distance',
  'similarity',
  'keystrokeCoverage',
  'estimatedRatio',
  'declaredRatio',
  'confidence',
  'effectiveScore',
]);
const EVIDENCE_CHAR_KEYS = new Set(['textDelta', 'keystrokeChars', 'legitInsertChars', 'unexplainedChars', 'length']);
const EVIDENCE_POSITION_KEYS = new Set(['changeStart', 'changeEnd']);
const EVIDENCE_SCENE_KEYS = new Set(['actualScenes', 'missing', 'declared', 'aiScenes']);
const INTERNAL_EVIDENCE_KEYS = new Set(['scope', 'inlinePreferred', 'signalKind', 'aiOnly']);

const EVIDENCE_VALUE_LABEL: Record<string, string> = {
  EMPTY_DRAFT: '空草稿到首版',
  claim_none_but_called: '学生声明未使用 AI，但系统记录到 AI 调用',
  scene_underreport: '实际使用的 AI 场景未完整声明',
  ratio_drift: '声明占比与系统估算差异较大',
};

const COMPENSATION_LABEL: Record<string, string> = {
  POST_EDIT_HEAVY: '后续修改充分',
  AI_SCENE_POLISH_ONLY: '仅使用润色场景',
  VALID_RESPONSE_GOOD: '验证答复有效',
  DECLARED_CONSISTENT: 'AI 声明一致',
};

const STYLE_REASON_LABEL: Record<string, string> = {
  style_discontinuity: '相邻段落写法不连贯',
  sentence_length_delta: '句长变化明显',
  punctuation_ratio_delta: '标点使用差异明显',
};

const EVIDENCE_DURATION_KEYS = new Set(['actionDurationMs', 'keystrokeDurationMs', 'versionGapMs']);
const SOURCE_TYPE_LABEL: Record<string, string> = {
  AI: 'AI',
  SEARCH: '检索引用',
  SELF: '本文内容',
  EXTERNAL: '外部粘贴',
};

Object.assign(EVIDENCE_LABEL, {
  manualTypedChars: '人工输入',
  positiveNetCharDelta: '净增量',
  actionDurationMs: '动作时长',
  charsPerMinute: '插入速率',
  speedSignal: '速率信号',
  charsPerMinuteThreshold: '速率阈值',
  speedSignalThreshold: '速度阈值',
  manualCoverage: '人工覆盖率',
  legitCoverage: '合规来源覆盖',
  manualSpeedCarryFloor: '手动速度保留',
  speedCarry: '速度异常保留值',
  anomalySignal: '异常信号',
  insertRatio: '插入占比',
  insertRatioThreshold: '插入阈值',
  sourceCoverage: '来源覆盖率',
  sourceCoverageExempt: '来源免罚阈值',
  changedLen: '变更长度',
  replaceRatio: '改写占比',
  manualRewriteCoverage: '人工改写覆盖',
  keystrokeDurationMs: '键入时长',
  versionGapMs: '版本间隔',
  durationCoverage: '时长覆盖率',
  durationAssistFactor: '时长辅助因子',
  intervalSignal: '间隔信号',
  intervalAssistFactor: '间隔辅助因子',
  abruptnessSignal: '突变信号',
  magnitudeSignal: '变动幅度',
  rewriteEvidence: '改写证据',
  rewriteEvidenceThreshold: '改写阈值',
  rewritePenaltyFactor: '改写减免因子',
  rewritePenalty: '剩余惩罚',
  scoreMin: '最低记录分',
  nonAiSourceCoverage: '非 AI 来源覆盖',
  aiSourceCoverage: 'AI 来源覆盖',
  qualifiedAiCoverage: '合格 AI 覆盖',
  aiRewriteFreeScenes: '免改写 AI 场景',
  aiRewriteRequiredScenes: '需改写 AI 场景',
  aiRewriteRequiredCoverage: 'AI 改写要求',
  aiObservedModificationCoverage: 'AI 实际改写',
  manualEditCoverage: '人工修改覆盖',
  aiRewriteCoverage: 'AI 内容改写覆盖',
  modificationCoverage: '综合修改覆盖',
  requiredModificationCoverage: '需达到改写覆盖',
  manualEditThreshold: '修改通过阈值',
  modificationThreshold: '综合通过阈值',
  manualEditFocusMin: '局部改写集中度',
  sourceTypes: '来源类型',
  aiScenes: 'AI 来源场景',
  actualInputRatio: '实际输入占比',
  actualInputMinRatio: '最低实际输入占比',
  actualInputDeficit: '实际输入缺口',
  actualInputScoreFactor: '占比风险系数',
  actualInputScore: '占比风险分',
  baseScore: '局部风险分',
  heuristicScore: '启发式分',
  aiScore: '模型支持分',
  aiMode: '判断方式',
  thresholdProfile: '阈值策略',
  scoreThreshold: '综合阈值',
  heuristicThreshold: '启发式阈值',
  aiThreshold: '模型阈值',
  minSignalCount: '最小信号数',
  activeSignalThreshold: '信号激活阈值',
});

for (const key of [
  'manualCoverage',
  'legitCoverage',
  'speedSignal',
  'insertRatio',
  'sourceCoverage',
  'sourceCoverageExempt',
  'replaceRatio',
  'manualRewriteCoverage',
  'durationCoverage',
  'durationAssistFactor',
  'intervalSignal',
  'intervalAssistFactor',
  'abruptnessSignal',
  'magnitudeSignal',
  'rewriteEvidence',
  'rewriteEvidenceThreshold',
  'rewritePenaltyFactor',
  'rewritePenalty',
  'nonAiSourceCoverage',
  'aiSourceCoverage',
  'qualifiedAiCoverage',
  'aiRewriteRequiredCoverage',
  'aiObservedModificationCoverage',
  'manualEditCoverage',
  'aiRewriteCoverage',
  'modificationCoverage',
  'requiredModificationCoverage',
  'manualEditThreshold',
  'modificationThreshold',
  'manualEditFocusMin',
  'actualInputRatio',
  'actualInputMinRatio',
  'actualInputDeficit',
  'actualInputScoreFactor',
  'actualInputScore',
  'baseScore',
  'heuristicScore',
  'aiScore',
  'scoreThreshold',
  'heuristicThreshold',
  'aiThreshold',
  'activeSignalThreshold',
]) {
  EVIDENCE_PERCENT_KEYS.add(key);
}

for (const key of ['manualTypedChars', 'positiveNetCharDelta', 'changedLen']) {
  EVIDENCE_CHAR_KEYS.add(key);
}

for (const key of ['aiRewriteFreeScenes', 'aiRewriteRequiredScenes']) {
  EVIDENCE_SCENE_KEYS.add(key);
}

Object.assign(EVIDENCE_VALUE_LABEL, {
  MODEL: '模型判断',
  STRUCTURED: '结构化判断',
  DEFAULT: '默认阈值',
  CJK_RELAXED: '中文放宽阈值',
});

export default function SubmissionReview() {
  const { submissionId = '' } = useParams();
  const nav = useNavigate();
  const { message } = AntdApp.useApp();
  const qc = useQueryClient();

  const analysisQuery = useQuery({
    queryKey: ['teacher-analysis-status', submissionId],
    queryFn: () => teacherApi.getAnalysisStatus(submissionId),
    enabled: !!submissionId,
    refetchInterval: 5000,
  });
  const overviewQuery = useQuery({
    queryKey: ['teacher-submission', submissionId],
    queryFn: () => teacherApi.getSubmission(submissionId),
    enabled: !!submissionId && analysisQuery.data?.analyzeStatus === 'DONE',
    refetchInterval: 5000,
  });
  const risksQuery = useQuery({
    queryKey: ['teacher-risks', submissionId],
    queryFn: () => teacherApi.getRisks(submissionId),
    enabled: !!submissionId && analysisQuery.data?.analyzeStatus === 'DONE',
    refetchInterval: 5000,
  });
  const timelineQuery = useQuery({
    queryKey: ['teacher-timeline', submissionId],
    queryFn: () => teacherApi.getTimeline(submissionId),
    enabled: !!submissionId && analysisQuery.data?.analyzeStatus === 'DONE',
  });
  const sourcesQuery = useQuery({
    queryKey: ['teacher-sources', submissionId],
    queryFn: () => teacherApi.getSources(submissionId),
    enabled: !!submissionId && analysisQuery.data?.analyzeStatus === 'DONE',
    refetchInterval: 5000,
  });
  const similaritySummaryQuery = useQuery({
    queryKey: ['teacher-submission-similarity', submissionId],
    queryFn: () => teacherApi.getSubmissionSimilarity(submissionId),
    enabled: !!submissionId && analysisQuery.data?.analyzeStatus === 'DONE',
    refetchInterval: 5000,
  });
  const overview = overviewQuery.data;
  const risks = risksQuery.data;
  const timeline = timelineQuery.data;
  const sources = sourcesQuery.data;
  const similaritySummary = similaritySummaryQuery.data;

  const [selectedSeg, setSelectedSeg] = useState<string | null>(null);
  const [score, setScore] = useState<number | null>(null);
  const [comments, setComments] = useState('');
  const [reviewResult, setReviewResult] = useState<SupportedReviewDecision | null>(null);
  const [pendingReviewDecision, setPendingReviewDecision] = useState<SupportedReviewDecision | null>(null);
  const [draftDecision, setDraftDecision] = useState<SupportedReviewDecision>(ReviewDecision.PASS);
  const [pendingRiskAction, setPendingRiskAction] = useState<{
    riskId: string;
    action: 'CONFIRM' | 'DISMISS';
  } | null>(null);

  useEffect(() => {
    if (!overview) return;
    const nextDecision = decisionFromSubmission(overview.submission.reviewDecision, overview.submission.state) ?? ReviewDecision.PASS;
    setScore(overview.submission.score == null ? null : Number(overview.submission.score));
    setComments('');
    setReviewResult(null);
    setPendingReviewDecision(null);
    setSelectedSeg(null);
    setDraftDecision(nextDecision);
  }, [overview?.submission.id, overview?.submission.reviewDecision, overview?.submission.score, overview?.submission.state]);

  useEffect(() => {
    if (draftDecision === ReviewDecision.NEED_REVISION && score != null) {
      setScore(null);
    }
  }, [draftDecision, score]);

  const actionRisk = useMutation({
    mutationFn: (args: { riskId: string; action: 'CONFIRM' | 'DISMISS'; note?: string }) =>
      teacherApi.actionRisk(submissionId, args.riskId, { action: args.action, note: args.note }),
    onMutate: (args) => {
      setPendingRiskAction({ riskId: args.riskId, action: args.action });
    },
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['teacher-risks', submissionId] });
      qc.invalidateQueries({ queryKey: ['teacher-review-inbox'] });
      qc.invalidateQueries({ queryKey: ['teacher-risk-board'] });
      qc.invalidateQueries({ queryKey: ['task-submissions'] });
    },
    onError: (error: Error) => {
      message.error(error.message || '风险处理失败，请稍后重试');
    },
    onSettled: () => {
      setPendingRiskAction(null);
    },
  });

  const review = useMutation({
    mutationFn: (payload: { decision: SupportedReviewDecision; score?: number; comments?: string }) =>
      teacherApi.review(submissionId, payload),
    onMutate: (payload) => {
      setPendingReviewDecision(payload.decision);
    },
    onSuccess: (result) => {
      const decision = result.decision === ReviewDecision.PASS ? ReviewDecision.PASS : ReviewDecision.NEED_REVISION;
      setReviewResult(decision);
      qc.invalidateQueries({ queryKey: ['teacher-review-inbox'] });
      qc.invalidateQueries({ queryKey: ['teacher-risk-board'] });
      qc.invalidateQueries({ queryKey: ['task-submissions'] });
      qc.invalidateQueries({ queryKey: ['teacher-submission', submissionId] });
      message.success(`复核结果已提交：${REVIEW_DECISION_LABEL[decision]}`);
    },
    onError: (error: Error) => {
      message.error(error.message || '复核决策提交失败，请稍后重试');
    },
    onSettled: () => {
      setPendingReviewDecision(null);
    },
  });

  const orderedRiskSegments = useMemo(
    () => sortRiskSegments(risks?.segments || []),
    [risks?.segments],
  );

  const inlineRiskSegments = useMemo(
    () => orderedRiskSegments.filter((segment) => shouldInlineRisk(segment)),
    [orderedRiskSegments],
  );

  const pendingSegs = useMemo(
    () => orderedRiskSegments.filter((segment) => segment.status === RiskStatus.PENDING).length,
    [orderedRiskSegments],
  );

  const loadError = firstLoadError([
    overviewQuery.error,
    risksQuery.error,
    timelineQuery.error,
    sourcesQuery.error,
    similaritySummaryQuery.error,
  ]);
  const waitingForAnalysis = isAnalysisPendingError(loadError);
  const missingInitialData = !overview || !risks || !timeline || !sources || !similaritySummary;

  if (analysisQuery.error || (analysisQuery.data && analysisQuery.data.analyzeStatus !== 'DONE')) {
    const failed = analysisQuery.data?.analyzeStatus === 'FAILED';
    return <div className="jx-rv"><Button type="text" icon={<ArrowLeftOutlined />} onClick={() => nav('/t/review-inbox')}>返回待复核</Button>
      <Alert style={{ marginTop: 20 }} showIcon type={analysisQuery.error || failed ? 'error' : 'info'}
        message={analysisQuery.error ? '分析状态加载失败' : failed ? '稿件分析失败' : analysisQuery.data?.analyzeStatus === 'RUNNING' ? '正在分析稿件' : '稿件已进入分析队列'}
        description={analysisQuery.error?.message || <Space direction="vertical" size={4}><span>{failed ? '稿件已保存，可以重新分析。分析成功前不能提交复核结果。' : '页面会自动更新，分析完成后开放正文和证据。'}</span><span>{analysisStageLabel(analysisQuery.data?.analyzeStage)}{analysisQuery.data?.analyzeAttempt ? ` · 第 ${analysisQuery.data.analyzeAttempt} 次分析` : ''}</span>{failed && analysisQuery.data?.analyzeLastError && <span>{analysisQuery.data.analyzeLastError}</span>}</Space>}
        action={failed ? <AnalysisRetryButton submissionId={submissionId} /> : <Button onClick={() => void analysisQuery.refetch()}>刷新状态</Button>} />
    </div>;
  }

  if (missingInitialData && loadError) {
    return (
      <div className="jx-rv">
        <header className="jx-rv-top">
          <Button type="text" icon={<ArrowLeftOutlined />} onClick={() => nav('/t/review-inbox')}>
            返回待复核
          </Button>
        </header>
        <div className="jx-card" style={{ maxWidth: 720, margin: '24px auto 0' }}>
          <Alert
            showIcon
            type={waitingForAnalysis ? 'info' : 'error'}
            message={waitingForAnalysis ? '分析进行中，暂不可查看提交详情' : '提交详情加载失败'}
            description={waitingForAnalysis
              ? '系统仍在异步生成风险、来源链和时间线。分析完成并进入“复核中”后，教师端才会开放正文详情。'
              : (loadError.message || '请稍后重试。')}
            action={(
              <Space>
                <Button
                  size="small"
                  onClick={() => {
                    void Promise.all([
                      overviewQuery.refetch(),
                      risksQuery.refetch(),
                      timelineQuery.refetch(),
                      sourcesQuery.refetch(),
                      similaritySummaryQuery.refetch(),
                    ]);
                  }}
                >
                  刷新状态
                </Button>
              </Space>
            )}
          />
        </div>
      </div>
    );
  }

  if (
    overviewQuery.isLoading ||
    risksQuery.isLoading ||
    timelineQuery.isLoading ||
    sourcesQuery.isLoading ||
    similaritySummaryQuery.isLoading ||
    missingInitialData
  ) {
    return <SubmissionReviewSkeleton />;
  }

  const { submission, content, task, declaration, reflection } = overview;
  const dangerTone = (risks?.overallScore ?? 0) >= 65 ? '高风险' : (risks?.overallScore ?? 0) >= 40 ? '中风险' : '低风险';
  const settledReviewDecision = reviewResult ?? decisionFromSubmission(submission.reviewDecision, submission.state);
  const reviewControlsDisabled =
    (analysisQuery.data?.analyzeStatus !== 'DONE' || !!loadError) || !isTeacherReviewOpenState(submission.state) || settledReviewDecision != null || review.isPending || actionRisk.isPending;
  const reviewStatus = buildReviewStatus(submission.state, settledReviewDecision, pendingReviewDecision);
  const reviewHint =
    draftDecision === ReviewDecision.PASS
      ? '通过后可保留分数与评语，当前提交将进入终态并锁定。'
      : '选择“需修改”后禁止打分，且必须填写修改原因；学生重提后会自动恢复复核权限。';

  const submitReview = () => {
    if (submission.analyzeStatus !== 'DONE') { message.warning('分析尚未完成，暂时不能复核'); return; }
    if (!isTeacherReviewOpenState(submission.state)) {
      message.warning(getReviewBlockedReason(submission.state));
      return;
    }

    const trimmedComments = comments.trim();
    if (draftDecision === ReviewDecision.NEED_REVISION) {
      if (score != null) {
        message.warning('选择“需修改”时不能填写分数');
        return;
      }
      if (!trimmedComments) {
        message.warning('选择“需修改”时必须填写修改原因');
        return;
      }
    }

    review.mutate({
      decision: draftDecision,
      ...(draftDecision === ReviewDecision.PASS && score != null ? { score } : {}),
      ...(trimmedComments ? { comments: trimmedComments } : {}),
    });
  };

  return (
    <div className="jx-rv">
      <header className="jx-rv-top">
        <Button type="text" icon={<ArrowLeftOutlined />} onClick={() => nav(task.id ? `/t/task/${task.id}` : '/t/review-inbox')}>
          返回任务
        </Button>
        <div style={{ flex: 1, minWidth: 0 }}>
          <Space size={8} style={{ marginBottom: 4, fontSize: 12, color: 'var(--text-muted)' }}>
            <span className="jx-tag jx-tag-primary">{task.courseName || '未绑定课程'}</span>
            <span className="jx-tag jx-tag-warn">● {STATE_LABEL[submission.state]}</span>
            <span>提交 #{submission.id} · {dayjs(submission.submittedAt).format('MM-DD HH:mm')}</span>
          </Space>
          <div style={{ fontSize: 16, fontWeight: 600, display: 'flex', alignItems: 'center', gap: 10 }}>
            {task.title}
            <Text type="secondary" style={{ fontSize: 13, fontWeight: 400 }}>
              学生 {submission.studentName || '未命名'} · {submission.studentId}
            </Text>
          </div>
        </div>
      </header>

      <section className="jx-rv-risk-banner">
        <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
          <div style={{ fontSize: 28, fontWeight: 700, color: 'var(--danger)', letterSpacing: '-1px' }}>
            {risks?.overallScore ?? 0}
          </div>
          <div>
            <div style={{ fontWeight: 600, fontSize: 13, color: 'var(--danger)' }}>{dangerTone}</div>
            <div style={{ fontSize: 11.5, color: '#92400E' }}>
              6 类规则综合打分 · 补偿因子 {risks?.compensationTotal?.toFixed(2) ?? '0.00'}
            </div>
          </div>
        </div>
        <div style={{ display: 'flex', gap: 14, flexWrap: 'wrap', flex: 1 }}>
          {Object.entries(risks?.ruleScores || {}).map(([rule, score]) => {
            const tone = score >= 0.6 ? 'high' : score >= 0.3 ? 'mid' : 'low';
            return (
              <div key={rule} className={`jx-risk-chip ${tone}`}>
                <b>{RISK_RULE_LABEL[rule as keyof typeof RISK_RULE_LABEL]?.short || rule}</b>
                <span className="val">{score.toFixed(2)}</span>
              </div>
            );
          })}
        </div>
        <Text style={{ fontSize: 12, color: '#78350F', whiteSpace: 'nowrap' }}>
          共识别 <b>{risks?.segments.length || 0}</b> 项 · 待复核 <b>{pendingSegs}</b> · 最高同作业相似度 <b>{similaritySummary?.maxPeerSimilarityScore ?? 0}</b>
        </Text>
      </section>

      <Tabs
        defaultActiveKey="timeline"
        className="jx-rv-tabs"
        items={[
          { key: 'timeline', label: '时间线', children: <TimelineView data={timeline} /> },
          { key: 'risks', label: `风险 (${risks?.segments.length || 0})`, children: <RisksDetail segments={orderedRiskSegments} /> },
          { key: 'similarity', label: `同作业相似 (${similaritySummary?.similarPeerCount || 0})`, children: <SubmissionSimilarityView data={similaritySummary} /> },
          { key: 'sources', label: '来源链', children: <SourcesView data={sources} /> },
          { key: 'decl', label: '声明 / 反思', children: <DeclView decl={declaration} refl={reflection} /> },
          { key: 'val', label: '补充说明', children: <ValidationResultsView items={overview.validationResults || []} /> },
        ]}
      />

      <div className="jx-rv-body">
        <div style={{ display: 'none' }} />
        <div className="jx-rv-body-grid">
          <section className="jx-doc-pane">
            <DocView contentText={content.contentText} segments={inlineRiskSegments} sources={sources} selectedId={selectedSeg} onPick={setSelectedSeg} />
          </section>

          <aside className="jx-side-pane">
            <div className="jx-decision-card">
              <div style={{ fontSize: 13, fontWeight: 600, color: 'var(--primary)', marginBottom: 10 }}>复核决策</div>
              <div style={{ display: 'grid', gap: 12 }}>
                <Segmented
                  block
                  value={draftDecision}
                  disabled={reviewControlsDisabled}
                  options={[
                    { label: '通过', value: ReviewDecision.PASS },
                    { label: '需修改', value: ReviewDecision.NEED_REVISION },
                  ]}
                  onChange={(value) => setDraftDecision(value as SupportedReviewDecision)}
                />
                {submission.state === SubmissionState.UNDER_REVIEW && settledReviewDecision == null ? (
                  <Alert
                    showIcon
                    type={draftDecision === ReviewDecision.PASS ? 'info' : 'warning'}
                    message={reviewHint}
                  />
                ) : null}
                <Space style={{ marginBottom: 0 }} align="start" wrap>
                  <InputNumber
                    min={0}
                    max={100}
                    step={0.5}
                    value={score ?? undefined}
                    disabled={reviewControlsDisabled || draftDecision === ReviewDecision.NEED_REVISION}
                    onChange={(value) => setScore(value == null ? null : Number(value))}
                    style={{ width: 88 }}
                  />
                  <Text type="secondary" style={{ fontSize: 12.5 }}>
                    / 100 分 {draftDecision === ReviewDecision.PASS ? '（通过时可选）' : '（需修改时禁用）'}
                  </Text>
                </Space>
              </div>
              <Input.TextArea
                value={comments}
                disabled={reviewControlsDisabled}
                onChange={(event) => setComments(event.target.value)}
                rows={3}
                placeholder={draftDecision === ReviewDecision.PASS ? '填写给学生的整体评语（可选）' : '填写本次需修改的原因（必填）'}
                style={{ marginTop: 12 }}
              />
              <div style={{ display: 'grid', gridTemplateColumns: '1fr', gap: 6, marginTop: 12 }}>
                <Button
                  type="primary"
                  block
                  disabled={reviewControlsDisabled}
                  loading={review.isPending}
                  onClick={submitReview}
                >
                  {draftDecision === ReviewDecision.PASS ? '提交通过' : '提交需修改'}
                </Button>
              </div>
              <div className={`jx-review-result ${reviewStatus.tone}`}>{reviewStatus.text}</div>
            </div>

            <div
              style={{
                fontSize: 12.5,
                color: 'var(--text-muted)',
                textTransform: 'uppercase',
                letterSpacing: '0.5px',
                fontWeight: 600,
                marginTop: 16,
                marginBottom: 8,
              }}
            >
              风险逐条确认
              <Text type="secondary" style={{ marginLeft: 8, fontSize: 11.5, textTransform: 'none', letterSpacing: 0 }}>
                {risks?.segments.length || 0} 项 · 待复核 {pendingSegs}
              </Text>
            </div>

            {orderedRiskSegments.map((segment) => (
              <RiskCard
                key={segment.id}
                seg={segment}
                selected={selectedSeg === segment.id}
                disabled={reviewControlsDisabled}
                pendingAction={pendingRiskAction?.riskId === segment.id ? pendingRiskAction.action : null}
                onSelect={() => setSelectedSeg(segment.id)}
                onAction={(action) => actionRisk.mutate({ riskId: segment.id, action })}
              />
            ))}

            {declaration && (
              <div className="jx-card" style={{ marginTop: 14 }}>
                <div style={{ fontWeight: 600, marginBottom: 8, display: 'flex', justifyContent: 'space-between', fontSize: 13 }}>
                  AI 使用声明 <Text type="secondary" style={{ fontSize: 11 }}>已提交</Text>
                </div>
                <MiniRow l="使用场景" v={formatAiScenes(declaration.scenes)} />
                <MiniRow l="自述占比" v={`${declaration.estimateRatioPercent}%`} />
                <Paragraph style={{ fontSize: 12.5, margin: '6px 0 0', color: '#334155' }}>
                  <Text strong>学生说明：</Text> {declaration.notes || '未填写'}
                </Paragraph>
              </div>
            )}
          </aside>
        </div>
      </div>
    </div>
  );
}

function DocView({
  contentText,
  segments,
  sources,
  selectedId,
  onPick,
}: {
  contentText: string;
  segments: RiskSegment[];
  sources?: SourcesPayload;
  selectedId: string | null;
  onPick: (id: string) => void;
}) {
  const paragraphs = splitParagraphs(contentText || '');

  if (!paragraphs.length) {
    return (
        <article className="jx-rv-doc">
          <div className="jx-rv-legend">
            <span>高亮说明：</span>
            <span><i className="dot h" /> 高风险</span>
            <span><i className="dot m" /> 中风险</span>
            <span><i className="dot a" /> AI 改写</span>
            <span><i className="dot s" /> 检索引用</span>
            <span><i className="dot c" /> 粘贴合规</span>
            <span><i className="dot q" /> 粘贴引用</span>
          </div>
          <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无正文" />
        </article>
    );
  }

  return (
    <article className="jx-rv-doc">
      <div className="jx-rv-legend">
        <span>高亮说明：</span>
        <span><i className="dot h" /> 高风险</span>
        <span><i className="dot m" /> 中风险</span>
        <span><i className="dot a" /> AI 改写</span>
        <span><i className="dot s" /> 检索引用</span>
        <span><i className="dot c" /> 粘贴合规</span>
        <span><i className="dot q" /> 粘贴引用</span>
      </div>

      {paragraphs.map((paragraph, index) => (
        <p key={`${paragraph.start}-${paragraph.end}-${index}`}>
          {buildSlices(paragraph.start, paragraph.end, segments, sources?.sources || []).map((slice, sliceIndex) => {
            const text = contentText.slice(slice.start, slice.end);
            if (!text) {
              return null;
            }

            const classNames = ['jx-inline-chunk'];
            const risk = slice.risk;
            const source = slice.source;
            const sourceTone = sourceClass(source);
            const selected = risk != null && selectedId === risk.id;

            if (risk) {
              classNames.push('jx-risk-mark', severityClass(risk.severity));
              if (selected) classNames.push('selected');
            } else if (sourceTone) {
              classNames.push('jx-risk-mark', sourceTone);
            }

            const pinLabel = buildPinLabel(risk, source);
            const clickable = risk != null;

            return (
              <span
                key={`${slice.start}-${slice.end}-${sliceIndex}`}
                className={classNames.join(' ')}
                onClick={clickable ? () => onPick(risk.id) : undefined}
                style={{ whiteSpace: 'pre-wrap', cursor: clickable ? 'pointer' : 'inherit' }}
              >
                {text}
                {pinLabel ? <span className="pin">{pinLabel}</span> : null}
              </span>
            );
          })}
        </p>
      ))}
    </article>
  );
}

function RiskCard({
  seg,
  selected,
  pendingAction,
  disabled,
  onSelect,
  onAction,
}: {
  seg: RiskSegment;
  selected: boolean;
  pendingAction: 'CONFIRM' | 'DISMISS' | null;
  disabled: boolean;
  onSelect: () => void;
  onAction: (action: 'CONFIRM' | 'DISMISS') => void;
}) {
  const tone = severityClass(seg.severity);
  const disposition = getRiskDisposition(seg.status);
  return (
    <div className={`jx-risk-card ${selected ? 'selected' : ''}`} onClick={onSelect}>
      <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: 6 }}>
        <Space size={6} wrap>
          <Text strong style={{ fontSize: 13.5 }}>{RISK_RULE_LABEL[seg.rule]?.full || seg.rule}</Text>
          <Tag bordered={false}>{RISK_RULE_LABEL[seg.rule]?.short || seg.rule}</Tag>
          <Tag bordered={false} color={seg.scope === 'GLOBAL' ? 'default' : 'processing'}>
            {riskScopeLabel(seg)}
          </Tag>
          {seg.displayMode === 'CARD_ONLY' ? <Tag bordered={false}>仅卡片展示</Tag> : null}
        </Space>
        <Tag bordered={false} color={tone === 'high' ? 'red' : tone === 'mid' ? 'gold' : 'green'}>
          {SEVERITY_LABEL[seg.severity]}
        </Tag>
      </div>
      <div
        style={{
          background: 'var(--bg)',
          borderLeft: '2px solid var(--border)',
          padding: '8px 10px',
          margin: '8px 0',
          fontSize: 12.5,
          color: '#334155',
          borderRadius: '0 6px 6px 0',
          lineHeight: 1.6,
        }}
      >
        {seg.quote}
      </div>
      <div style={{ fontSize: 12, color: 'var(--text-muted)', lineHeight: 1.6 }}>
        <EvidenceList evidence={seg.evidence} />
      </div>
      {disposition ? (
        <div className={`jx-risk-status ${disposition.tone}`}>{disposition.label}</div>
      ) : (
      <div className="jx-risk-card__actions">
        <Button
          size="small"
          className="jx-risk-btn-confirm"
          aria-label="确认风险"
          danger
          onClick={(event) => { event.stopPropagation(); onAction('CONFIRM'); }}
          loading={pendingAction === 'CONFIRM'}
          disabled={disabled || pendingAction != null}
          block
        >
          确认风险
        </Button>
        <Button
          size="small"
          className="jx-risk-btn-dismiss"
          aria-label="忽略风险"
          onClick={(event) => { event.stopPropagation(); onAction('DISMISS'); }}
          loading={pendingAction === 'DISMISS'}
          disabled={disabled || pendingAction != null}
          block
        >
          忽略风险
        </Button>
      </div>
      )}
    </div>
  );
}

function EvidenceList({ evidence }: { evidence: Record<string, unknown> }) {
  const rows = Object.entries(evidence)
    .filter(([key]) => !INTERNAL_EVIDENCE_KEYS.has(key))
    .map(([key, value]) => ({
      key,
      label: EVIDENCE_LABEL[key] || key,
      value: formatEvidenceValue(key, value),
    }))
    .filter((row) => row.value);

  if (!rows.length) {
    return <Text type="secondary">暂无检测细节</Text>;
  }

  return (
    <div className="jx-risk-evidence">
      {rows.map((row) => (
        <div key={row.key} className="jx-risk-evidence__row">
          <b>{row.label}</b>
          <span>{row.value}</span>
        </div>
      ))}
    </div>
  );
}

function formatEvidenceValue(key: string, value: unknown): string {
  if (value == null || value === '') {
    return '-';
  }

  if (key === 'pairIndex') {
    const numeric = Number(value);
    return Number.isFinite(numeric) ? `第 ${numeric + 1} 组相邻段落` : String(value);
  }

  if (key === 'gapHours') {
    return `${formatNumber(value)} 小时`;
  }

  if (key === 'charsPerMinute' || key === 'charsPerMinuteThreshold') {
    return `${formatNumber(value)} 字/分钟`;
  }

  if (key === 'verFrom' || key === 'verTo') {
    return `第 ${formatNumber(value)} 版`;
  }

  if (key === 'wordDelta') {
    return `${formatNumber(value)} 字`;
  }

  if (EVIDENCE_CHAR_KEYS.has(key)) {
    return `${formatNumber(value)} 字符`;
  }

  if (EVIDENCE_POSITION_KEYS.has(key)) {
    return `第 ${formatNumber(value)} 字符`;
  }

  if (EVIDENCE_DATE_KEYS.has(key)) {
    return formatDateTime(value);
  }

  if (EVIDENCE_DURATION_KEYS.has(key)) {
    return `${formatNumber(value)} ms`;
  }

  if (EVIDENCE_PERCENT_KEYS.has(key)) {
    return formatPercent(value);
  }

  if (EVIDENCE_SCENE_KEYS.has(key)) {
    return formatAiSceneList(value);
  }

  if (key === 'sourceTypes') {
    return formatSourceTypeList(value);
  }

  if (key === 'reason' || key === 'baseline') {
    return EVIDENCE_VALUE_LABEL[String(value)] || String(value);
  }

  if (key === 'aiMode' || key === 'thresholdProfile') {
    return EVIDENCE_VALUE_LABEL[String(value)] || String(value);
  }

  if (key === 'dominantDiff') {
    return formatDominantDiff(value);
  }

  if (key === 'reasons') {
    return formatStyleReasons(value);
  }

  if (key === 'compensations') {
    return formatCompensations(value);
  }

  if (Array.isArray(value)) {
    return value.map((item) => formatEvidenceValue(`${key}Item`, item)).join('、');
  }

  if (isRecord(value)) {
    return Object.entries(value)
      .map(([itemKey, itemValue]) => `${EVIDENCE_LABEL[itemKey] || itemKey}：${formatEvidenceValue(itemKey, itemValue)}`)
      .join('；');
  }

  return String(value);
}

function formatNumber(value: unknown, digits = 2) {
  const numeric = Number(value);
  if (!Number.isFinite(numeric)) {
    return String(value);
  }
  return numeric.toFixed(digits).replace(/\.?0+$/, '');
}

function formatPercent(value: unknown) {
  const numeric = Number(value);
  if (!Number.isFinite(numeric)) {
    return String(value);
  }
  const percent = Math.abs(numeric) <= 1 ? numeric * 100 : numeric;
  return `${formatNumber(percent)}%`;
}

function formatDateTime(value: unknown) {
  const date = dayjs(String(value));
  return date.isValid() ? date.format('MM-DD HH:mm') : String(value);
}

function formatAiSceneList(value: unknown) {
  const scenes = Array.isArray(value)
    ? value.map(String)
    : String(value).split(/[,，、|]/).map((scene) => scene.trim());
  const labels = scenes
    .filter(Boolean)
    .map((scene) => AI_SCENE_LABEL[scene as keyof typeof AI_SCENE_LABEL] || scene);
  return labels.length ? labels.join('、') : '无';
}

function formatSourceTypeList(value: unknown) {
  const sourceTypes = Array.isArray(value)
    ? value.map(String)
    : String(value).split(/[,，、|]/).map((item) => item.trim());
  const labels = sourceTypes
    .filter(Boolean)
    .map((item) => SOURCE_TYPE_LABEL[item.toUpperCase()] || item);
  return labels.length ? labels.join('、') : '-';
}

function formatDominantDiff(value: unknown) {
  const raw = String(value);
  if (!raw || raw === '-') {
    return '-';
  }
  if (raw.startsWith('heuristic_pair_')) {
    return '句长与标点差异';
  }
  return EVIDENCE_VALUE_LABEL[raw] || raw;
}

function formatStyleReasons(value: unknown) {
  const reasons = Array.isArray(value)
    ? value.map(String)
    : String(value).split(/\s*\|\s*|[,，、]/);
  const labels = reasons
    .map((reason) => reason.trim())
    .filter(Boolean)
    .map((reason) => STYLE_REASON_LABEL[reason.toLowerCase().replace(/\s+/g, '_')] || reason);
  return labels.length ? labels.join('、') : '-';
}

function formatCompensations(value: unknown) {
  if (!Array.isArray(value) || value.length === 0) {
    return '无';
  }
  const labels = value
    .map((item) => {
      if (isRecord(item)) {
        const key = String(item.key || '');
        return COMPENSATION_LABEL[key] || key;
      }
      return String(item);
    })
    .filter(Boolean);
  return labels.length ? labels.join('、') : '无';
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value != null && !Array.isArray(value);
}

function getRiskDisposition(status: RiskStatus) {
  switch (status) {
    case RiskStatus.CONFIRMED:
      return { label: '已确认风险', tone: 'confirmed' as const };
    case RiskStatus.DISMISSED:
      return { label: '已忽略风险', tone: 'dismissed' as const };
    default:
      return null;
  }
}

function TimelineView({ data }: { data?: TimelineData }) {
  const lanes = data
    ? [
        { label: '检索', items: data.tracks.search.map((item) => `${dayjs(item.ts).format('MM-DD HH:mm')} · ${item.keyword || '未命名检索'}`) },
        { label: 'AI', items: data.tracks.ai.map((item) => `${dayjs(item.ts).format('MM-DD HH:mm')} · ${AI_SCENE_LABEL[item.scene] || item.scene} · ${item.charCount} 字符`) },
        { label: '复制', items: data.tracks.copy.map((item) => `${dayjs(item.ts).format('MM-DD HH:mm')} · ${item.chars} 字符`) },
        { label: '粘贴', items: data.tracks.paste.map((item) => `${dayjs(item.ts).format('MM-DD HH:mm')} · ${item.chars} 字符 · ${formatPasteFallback(item.fallback)}`) },
        { label: '版本', items: data.tracks.version.map((item) => `${dayjs(item.ts).format('MM-DD HH:mm')} · ${item.wordCount} 字 · diff ${item.diffChars}`) },
      ].filter((lane) => lane.items.length > 0)
    : [];

  if (!lanes.length) {
    return (
      <div className="jx-card">
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无过程轨迹数据" />
      </div>
    );
  }

  return (
    <div className="jx-card">
      <div style={{ marginBottom: 8 }}>
        <Text strong style={{ fontSize: 13 }}>时间线速览</Text>
      </div>
      <div style={{ display: 'grid', gap: 10 }}>
        {lanes.map((lane) => (
          <div key={lane.label} style={{ border: '1px solid var(--border-soft)', borderRadius: 10, padding: 12, background: 'var(--bg)' }}>
            <div style={{ fontSize: 12.5, fontWeight: 600, marginBottom: 6 }}>
              {lane.label} · {lane.items.length} 条
            </div>
            <div style={{ display: 'grid', gap: 4 }}>
              {lane.items.slice(0, 5).map((item) => (
                <Text key={item} type="secondary" style={{ fontSize: 12.5 }}>
                  {item}
                </Text>
              ))}
            </div>
          </div>
        ))}
        {data?.density?.length ? (
          <div style={{ border: '1px solid var(--border-soft)', borderRadius: 10, padding: 12, background: 'var(--bg)' }}>
            <div style={{ fontSize: 12.5, fontWeight: 600, marginBottom: 6 }}>键入密度</div>
            <div style={{ display: 'grid', gap: 4 }}>
              {data.density.map((bucket) => (
                <Text key={bucket.bucketStart} type="secondary" style={{ fontSize: 12.5 }}>
                  {dayjs(bucket.bucketStart).format('MM-DD HH:mm')} · {bucket.charDelta} 字符
                </Text>
              ))}
            </div>
          </div>
        ) : null}
      </div>
    </div>
  );
}

function RisksDetail({ segments }: { segments: RiskSegment[] }) {
  if (!segments.length) {
    return <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无风险" />;
  }
  return (
    <div style={{ display: 'grid', gap: 10 }}>
      {segments.map((segment) => (
        <div key={segment.id} className="jx-card">
          <Space size={6} wrap style={{ marginBottom: 6 }}>
            <Text strong>{RISK_RULE_LABEL[segment.rule]?.full || segment.rule}</Text>
            <Tag bordered={false} color={segment.scope === 'GLOBAL' ? 'default' : 'processing'}>
              {riskScopeLabel(segment)}
            </Tag>
            {segment.displayMode === 'CARD_ONLY' ? <Tag bordered={false}>仅卡片展示</Tag> : null}
          </Space>
          <Paragraph type="secondary" style={{ margin: '6px 0' }}>{segment.quote}</Paragraph>
        </div>
      ))}
    </div>
  );
}

function SourcesView({ data }: { data?: SourcesPayload }) {
  if (!data || data.sources.length === 0) {
    return <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无来源链数据" />;
  }

  return (
    <div style={{ display: 'grid', gap: 12 }}>
      <div className="jx-card">
        <MiniRow l="来源覆盖率" v={`${Math.round(data.coverage * 100)}%`} />
        <MiniRow l="来源片段数" v={`${data.sources.length} 条`} />
      </div>
      {data.sources.map((source) => (
        <div key={source.id} className="jx-card">
          <div style={{ display: 'flex', justifyContent: 'space-between', gap: 12, marginBottom: 6 }}>
            <Text strong>{sourceLabel(source)}</Text>
            <Text type="secondary" style={{ fontSize: 12 }}>
              {source.start} - {source.end}
            </Text>
          </div>
          <Paragraph style={{ margin: 0, color: '#334155', whiteSpace: 'pre-wrap' }}>
            {source.text || '该来源片段暂无正文截取。'}
          </Paragraph>
        </div>
      ))}
    </div>
  );
}

function ValidationResultsView({
  items,
}: {
  items: Array<{
    id: string;
    description: string;
    status: string;
    answerContent?: string;
    passed?: boolean | null;
    flagged?: boolean;
    similarity?: number;
    keywordHit?: number;
    reason?: string;
    evaluatedAt?: string;
  }>;
}) {
  if (!items.length) {
    return <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无补充说明" />;
  }

  return (
    <div style={{ display: 'grid', gap: 10 }}>
      {items.map((item) => (
        <div key={item.id} className="jx-card">
          <div style={{ display: 'flex', justifyContent: 'space-between', gap: 12, marginBottom: 6 }}>
            <Text strong>{item.description}</Text>
            <Space size={6} wrap>
              <Tag bordered={false} color={item.status === 'ANSWERED' ? 'blue' : 'gold'}>
                {item.status === 'ANSWERED' ? '已答复' : item.status === 'PENDING' ? '待答复' : '已结束'}
              </Tag>
              {item.status === 'ANSWERED' && item.evaluatedAt && item.passed != null ? (
                <Tag bordered={false} color={item.passed ? 'green' : 'red'}>
                  {item.passed ? '说明有效' : '风险保留'}
                </Tag>
              ) : null}
              {item.flagged ? (
                <Tag bordered={false} color="orange">
                  已标记
                </Tag>
              ) : null}
            </Space>
          </div>
          <Paragraph style={{ margin: 0, color: '#334155' }}>
            {item.answerContent || '学生暂未作答。'}
          </Paragraph>
          {item.similarity != null || item.keywordHit != null || item.reason || item.evaluatedAt ? (
            <div
              style={{
                marginTop: 10,
                paddingTop: 10,
                borderTop: '1px solid var(--border-soft)',
                display: 'grid',
                gap: 4,
                fontSize: 12.5,
              }}
            >
              {item.similarity != null ? <MiniRow l="相似度" v={Number(item.similarity).toFixed(2)} /> : null}
              {item.keywordHit != null ? <MiniRow l="关键词命中" v={Number(item.keywordHit).toFixed(2)} /> : null}
              {item.reason ? <MiniRow l="评估结论" v={item.reason} /> : null}
              {item.evaluatedAt ? <MiniRow l="评估时间" v={dayjs(item.evaluatedAt).format('MM-DD HH:mm:ss')} /> : null}
            </div>
          ) : null}
        </div>
      ))}
    </div>
  );
}

function SubmissionSimilarityView({
  data,
}: {
  data?: {
    maxPeerSimilarityScore: number;
    similarPeerCount: number;
    peers: Array<{
      pairId: string;
      peerSubmissionId: string;
      peerStudentId: string;
      peerStudentName: string;
      pairScore: number;
      severity: Severity;
      status: string;
      sharedChars: number;
      topExcerpt: string;
      sourceBias: string;
    }>;
  };
}) {
  if (!data || data.peers.length === 0) {
    return <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="当前没有同作业相似对象" />;
  }

  return (
    <div style={{ display: 'grid', gap: 10 }}>
      <div className="jx-card">
        <MiniRow l="最高相似度" v={`${data.maxPeerSimilarityScore}`} />
        <MiniRow l="相似对象数" v={`${data.similarPeerCount}`} />
      </div>
      {data.peers.map((peer) => (
        <div key={peer.pairId} className="jx-card">
          <div style={{ display: 'flex', justifyContent: 'space-between', gap: 12, marginBottom: 6 }}>
            <Text strong>{peer.peerStudentName}</Text>
            <Space size={6} wrap>
              <Tag bordered={false} color={peer.severity === Severity.HIGH ? 'red' : peer.severity === Severity.MID ? 'gold' : 'green'}>
                {peer.pairScore}
              </Tag>
              <Tag bordered={false}>{peer.status}</Tag>
            </Space>
          </div>
          <MiniRow l="对方提交" v={`#${peer.peerSubmissionId}`} />
          <MiniRow l="共享字数" v={`${peer.sharedChars}`} />
          <MiniRow l="来源偏置" v={peer.sourceBias || '-'} />
          <Paragraph style={{ margin: '8px 0 0', color: '#334155', whiteSpace: 'pre-wrap' }}>
            {peer.topExcerpt || '暂无片段摘要'}
          </Paragraph>
        </div>
      ))}
    </div>
  );
}

function DeclView({
  decl,
  refl,
}: {
  decl?: { scenes: string[]; estimateRatioPercent: number; notes?: string };
  refl?: { answers: Array<{ q: string; a: string }> };
}) {
  return (
    <div style={{ display: 'grid', gap: 12 }}>
      {decl ? (
        <div className="jx-card">
          <Text strong style={{ fontSize: 14 }}>AI 使用声明</Text>
          <div style={{ marginTop: 8 }}>
            <MiniRow l="使用场景" v={formatAiScenes(decl.scenes)} />
            <MiniRow l="自述占比" v={`${decl.estimateRatioPercent}%`} />
            <Paragraph style={{ marginTop: 6 }}>{decl.notes || '未填写'}</Paragraph>
          </div>
        </div>
      ) : null}
      {refl ? (
        <div className="jx-card">
          <Text strong style={{ fontSize: 14 }}>学习反思</Text>
          <div style={{ marginTop: 8, display: 'grid', gap: 10 }}>
            {refl.answers.map((answer, index) => (
              <div key={`${answer.q}-${index}`}>
                <Text strong style={{ fontSize: 13 }}>{answer.q}</Text>
                <Paragraph style={{ margin: '4px 0 0', color: '#334155' }}>{answer.a}</Paragraph>
              </div>
            ))}
          </div>
        </div>
      ) : null}
    </div>
  );
}

function splitParagraphs(text: string) {
  if (!text.trim()) {
    return [];
  }

  const rows: Array<{ start: number; end: number }> = [];
  let cursor = 0;
  while (cursor < text.length) {
    const next = text.indexOf('\n\n', cursor);
    const end = next === -1 ? text.length : next;
    const segmentText = text.slice(cursor, end);
    if (segmentText.trim()) {
      rows.push({ start: cursor, end });
    }
    if (next === -1) {
      break;
    }
    cursor = next + 2;
    while (cursor < text.length && text[cursor] === '\n') {
      cursor += 1;
    }
  }
  return rows;
}

function buildSlices(start: number, end: number, segments: RiskSegment[], sources: SourceRecord[]) {
  const breakpoints = new Set<number>([start, end]);

  segments.forEach((segment) => {
    const [left, right] = segment.range;
    if (overlaps(start, end, left, right)) {
      breakpoints.add(Math.max(start, left));
      breakpoints.add(Math.min(end, right));
    }
  });
  sources.forEach((source) => {
    if (overlaps(start, end, source.start, source.end)) {
      breakpoints.add(Math.max(start, source.start));
      breakpoints.add(Math.min(end, source.end));
    }
  });

  const ordered = Array.from(breakpoints).sort((left, right) => left - right);
  const slices: Array<{ start: number; end: number; risk?: RiskSegment; source?: SourceRecord }> = [];
  for (let index = 0; index < ordered.length - 1; index += 1) {
    const sliceStart = ordered[index];
    const sliceEnd = ordered[index + 1];
    if (sliceEnd <= sliceStart) {
      continue;
    }
    slices.push({
      start: sliceStart,
      end: sliceEnd,
      risk: pickRisk(segments, sliceStart, sliceEnd),
      source: pickSource(sources, sliceStart, sliceEnd),
    });
  }
  return slices;
}

function pickRisk(segments: RiskSegment[], start: number, end: number) {
  return segments
    .filter((segment) => overlaps(start, end, segment.range[0], segment.range[1]))
    .sort((left, right) => {
      const severityDelta = severityWeight(right.severity) - severityWeight(left.severity);
      if (severityDelta !== 0) return severityDelta;
      return right.score - left.score;
    })[0];
}

function pickSource(sources: SourceRecord[], start: number, end: number) {
  return sources
    .filter((source) => overlaps(start, end, source.start, source.end))
    .sort((left, right) => sourceWeight(right.type) - sourceWeight(left.type))[0];
}

function overlaps(startA: number, endA: number, startB: number, endB: number) {
  return Math.max(startA, startB) < Math.min(endA, endB);
}

function severityWeight(severity: Severity) {
  switch (severity) {
    case Severity.HIGH:
      return 3;
    case Severity.MID:
      return 2;
    default:
      return 1;
  }
}

function sourceWeight(type: string) {
  switch (String(type).toUpperCase()) {
    case 'AI':
      return 3;
    case 'SEARCH':
      return 2;
    default:
      return 1;
  }
}

function severityClass(severity: Severity) {
  switch (severity) {
    case Severity.HIGH:
      return 'high';
    case Severity.MID:
      return 'mid';
    default:
      return 'low';
  }
}

function shouldInlineRisk(segment: RiskSegment) {
  return (
    segment.scope === 'SENTENCE'
    && segment.displayMode === 'INLINE'
    && segment.status !== RiskStatus.DISMISSED
  );
}

function sortRiskSegments(segments: RiskSegment[]) {
  return [...segments].sort((left, right) => {
    const groupDelta = riskGroupWeight(left) - riskGroupWeight(right);
    if (groupDelta !== 0) return groupDelta;

    const severityDelta = severityWeight(right.severity) - severityWeight(left.severity);
    if (severityDelta !== 0) return severityDelta;

    const scoreDelta = right.score - left.score;
    if (scoreDelta !== 0) return scoreDelta;

    return (RISK_RULE_LABEL[left.rule]?.short || left.rule).localeCompare(RISK_RULE_LABEL[right.rule]?.short || right.rule);
  });
}

function riskGroupWeight(segment: RiskSegment) {
  if (segment.scope === 'SENTENCE' && segment.displayMode === 'INLINE') {
    return 0;
  }
  if (segment.scope === 'SENTENCE') {
    return 1;
  }
  return 2;
}

function riskScopeLabel(segment: RiskSegment) {
  return segment.scope === 'GLOBAL' ? '全局规则' : '句子规则';
}

function decisionFromSubmission(reviewDecision: ReviewDecision | null | undefined, state: SubmissionState): SupportedReviewDecision | null {
  if (reviewDecision === ReviewDecision.PASS) {
    return ReviewDecision.PASS;
  }
  if (reviewDecision === ReviewDecision.NEED_REVISION || reviewDecision === ReviewDecision.REJECT) {
    return ReviewDecision.NEED_REVISION;
  }
  switch (state) {
    case SubmissionState.PASSED:
      return ReviewDecision.PASS;
    case SubmissionState.NEED_REVISION:
    case SubmissionState.REJECTED:
      return ReviewDecision.NEED_REVISION;
    default:
      return null;
  }
}

function buildReviewStatus(
  state: SubmissionState,
  settledDecision: SupportedReviewDecision | null,
  pendingDecision: SupportedReviewDecision | null,
) {
  if (pendingDecision) {
    return {
      tone: 'pending' as const,
      text: `正在提交：${REVIEW_DECISION_LABEL[pendingDecision]}，请稍候。`,
    };
  }

  if (settledDecision === ReviewDecision.PASS) {
    return {
      tone: 'passed' as const,
      text: '审核已通过：当前提交已锁定，学生端可直接查看分数和评语。',
    };
  }

  if (settledDecision === ReviewDecision.NEED_REVISION) {
    return {
      tone: 'revision' as const,
      text: '已标记为需修改：当前提交已锁定，等待学生修改并重新提交后自动恢复复核权限。',
    };
  }

  if (isTeacherReviewOpenState(state)) {
    return {
      tone: 'idle' as const,
      text:
        state === SubmissionState.VALIDATION_REQUIRED
          ? '分析已完成后可提交复核结果。学生的补充说明用于辅助判断，说明有效不等同于稿件通过。'
          : '当前可提交一次复核结果。选择“通过”可打分与写评语；选择“需修改”时禁止打分，且必须填写修改原因。',
    };
  }

  return {
    tone: 'idle' as const,
    text: getReviewBlockedReason(state),
  };
}

function firstLoadError(errors: Array<unknown>): Error | null {
  return errors.find((error): error is Error => error instanceof Error) || null;
}

function isAnalysisPendingError(error: Error | null) {
  return error instanceof BizError && error.code === ErrorCode.BIZ_STATE_INVALID;
}

function formatPasteFallback(value: string) {
  switch (value) {
    case 'ALLOW':
      return '允许粘贴';
    case 'QUOTE':
      return '转为引用';
    case 'BLOCKED':
      return '已阻止';
    default:
      return value;
  }
}

function buildPinLabel(risk?: RiskSegment, source?: SourceRecord) {
  const riskLabel = risk ? (RISK_RULE_LABEL[risk.rule]?.short || risk.rule) : '';
  const label = sourceLabel(source);
  if (risk?.rule === 'UNSOURCED_LARGE') {
    return riskLabel || label;
  }
  if (riskLabel && label) {
    return `${label} / ${riskLabel}`;
  }
  return riskLabel || label;
}

function sourceClass(source?: SourceRecord) {
  if (!source) {
    return null;
  }
  if (source.type === 'AI') {
    return 'ai';
  }
  if (source.type === 'SEARCH') {
    return 'search';
  }
  return source.unsourced === 1 ? 'paste-quote' : 'paste-compliant';
}

function sourceLabel(source?: SourceRecord) {
  if (!source) {
    return '';
  }
  if (source.type === 'AI') {
    return 'AI改写';
  }
  if (source.type === 'SEARCH') {
    return '检索引用';
  }
  return source.unsourced === 1 ? '粘贴引用' : '粘贴合规';
}

function getReviewBlockedReason(state: SubmissionState) {
  switch (state) {
    case SubmissionState.SUBMITTED:
      return '学生已提交，系统仍在分析，分析完成并进入“复核中”后才可审核。';
    case SubmissionState.VALIDATION_REQUIRED:
      return '当前提交带有待补充说明问题，但补充说明不会阻塞教师复核。';
    case SubmissionState.NEED_REVISION:
    case SubmissionState.REJECTED:
      return '当前正在等待学生修改，学生重新提交后会自动恢复教师复核权限。';
    case SubmissionState.PASSED:
      return '该提交已通过并锁定，不能再次改动。';
    default:
      return '当前状态暂不可提交复核结果。';
  }
}

function isTeacherReviewOpenState(state: SubmissionState) {
  return state === SubmissionState.UNDER_REVIEW || state === SubmissionState.VALIDATION_REQUIRED;
}

function formatAiScenes(scenes: string[] = []) {
  if (!scenes.length) {
    return '无';
  }
  return scenes.map((scene) => AI_SCENE_LABEL[scene as keyof typeof AI_SCENE_LABEL] || scene).join(' · ');
}

function MiniRow({ l, v }: { l: string; v: string }) {
  return (
    <div style={{ display: 'flex', justifyContent: 'space-between', gap: 12, padding: '3px 0', fontSize: 12.5 }}>
      <Text type="secondary">{l}</Text>
      <Text strong style={{ fontSize: 12.5, textAlign: 'right' }}>{v}</Text>
    </div>
  );
}

function analysisStageLabel(stage?: string | null) {
  const labels: Record<string, string> = { QUEUED: '等待开始', ASSEMBLING: '整理稿件与过程记录', RULES: '检查写作过程', LOCALIZING: '定位需要复核的片段', VALIDATION: '整理补充说明问题', PUBLISHING: '保存分析结果', COMPLETE: '分析完成' };
  return stage ? labels[stage] || '正在更新分析状态' : '等待分析状态';
}
