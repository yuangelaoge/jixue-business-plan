/**
 * 页面可见文案统一收敛在这里。
 * 真正发送给模型的 system prompt 仍由后端管理。
 */
import { AiScene, ReviewDecision, SubmissionState, RiskRule, Severity, SimilarityPairStatus } from '@/types/enums';

export const APP = {
  name: '迹学',
  nameEn: 'Jixue',
  tagline: '过程化合规写作平台',
};

export const LOGIN = {
  welcomeTitle: '欢迎回来',
  welcomeHint: '请选择角色并登录，开始你的过程化写作',
  accountLabel: {
    STUDENT: '学号',
    TEACHER: '工号',
    ADMIN: '管理员账号',
  } as Record<string, string>,
  passwordLabel: '密码',
  remember: '记住此设备 7 天',
  forgot: '忘记密码？',
  login: '登录',
  roleTabs: { ADMIN: '管理员', STUDENT: '学生', TEACHER: '教师' },
  features: [
    { title: '在线写作 · 自动保存', desc: 'Tiptap 编辑器、版本快照、离线缓存、断点续写' },
    { title: 'AI 辅助 · 来源可追溯', desc: '提纲／结构／润色／改写／摘要 5 类场景，逐句溯源' },
    { title: '风险画像 · 可解释证据', desc: '6 类规则独立打分，教师复核全流程可审计' },
  ],
};

export function getTimeGreeting(date: Date = new Date()) {
  const hour = date.getHours();

  if (hour < 6) return '凌晨好';
  if (hour < 12) return '上午好';
  if (hour < 14) return '中午好';
  if (hour < 18) return '下午好';
  return '晚上好';
}

export const STATE_LABEL: Record<SubmissionState, string> = {
  [SubmissionState.INIT]: '未开始',
  [SubmissionState.DRAFT]: '进行中',
  [SubmissionState.DECLARED]: '声明已填',
  [SubmissionState.REFLECTED]: '待提交',
  [SubmissionState.SUBMITTED]: '已提交',
  [SubmissionState.VALIDATION_REQUIRED]: '待补充说明',
  [SubmissionState.UNDER_REVIEW]: '复核中',
  [SubmissionState.PASSED]: '已通过',
  [SubmissionState.REJECTED]: '等待学生修改',
  [SubmissionState.NEED_REVISION]: '等待学生修改',
};

export const AI_SCENE_LABEL: Record<AiScene, string> = {
  [AiScene.OUTLINE]: '提纲',
  [AiScene.STRUCT]: '结构',
  [AiScene.POLISH]: '润色',
  [AiScene.REWRITE]: '改写',
  [AiScene.SUMMARY]: '摘要',
};

export const REVIEW_DECISION_LABEL: Record<ReviewDecision, string> = {
  [ReviewDecision.PASS]: '通过',
  [ReviewDecision.REJECT]: '需修改',
  [ReviewDecision.NEED_REVISION]: '需修改',
};

export const RISK_RULE_LABEL: Record<RiskRule, { short: string; full: string }> = {
  [RiskRule.BURST_INSERT]: { short: '短时激增', full: '短时激增' },
  [RiskRule.DEADLINE_RUSH]: { short: '截止突击', full: '截止前突击完成' },
  [RiskRule.VERSION_JUMP]: { short: '版本跳变', full: '版本大幅跳变' },
  // 规则码保留 UNSOURCED_LARGE，避免和既有报告/文档口径脱节；
  // 前端展示按当前真实语义说明：显式 AI / 外部粘贴内容后续人工改写不足。
  [RiskRule.UNSOURCED_LARGE]: { short: 'AI/粘贴少改', full: '大段 AI / 外部粘贴内容后续人工改写不足' },
  [RiskRule.DECLARATION_MISMATCH]: { short: '声明不符', full: '声明与实际不一致' },
  [RiskRule.STYLE_JUMP]: { short: '风格突变', full: '段间风格异常跳跃' },
};

export const SEVERITY_LABEL: Record<Severity, string> = {
  LOW: '低',
  MID: '中',
  HIGH: '高',
};

export const SIMILARITY_STATUS_LABEL: Record<SimilarityPairStatus, string> = {
  [SimilarityPairStatus.PENDING]: '待审查',
  [SimilarityPairStatus.CONFIRMED]: '已确认',
  [SimilarityPairStatus.DISMISSED]: '已排除',
};

export const AI_PLACEHOLDERS: Record<AiScene, string> = {
  [AiScene.OUTLINE]: '示例：围绕“差序格局”生成三级提纲，包含引言、核心论点和反思。',
  [AiScene.STRUCT]: '示例：我的论点是 X，当前结构太乱，请给出更清晰的段落组织建议。',
  [AiScene.POLISH]: '示例：把选中的这段改得更学术中性，保留原意与术语。',
  [AiScene.REWRITE]: '示例：在不改变原意的前提下重写这段，让表达更清楚。',
  [AiScene.SUMMARY]: '示例：对选中段落生成 50 字以内摘要。',
};

export const AI_TIP = {
  sourceRecord: 'AI 生成和插入来源会被记录。提交时请如实填写 AI 使用声明。',
  rewriteTip: '请核对事实，结合自己的理解完成表达；需要时说明采用或修改这些内容的理由。',
  disclaimer: '输入框中的示例文案只是 UI 占位，真正发给模型的 system prompt 由后端场景模板组装。',
};

export const SAVE_STATE = {
  idle: '就绪',
  saving: '保存中…',
  saved: '已自动保存',
  error: '保存失败，请重试',
  offline: '离线，本地已缓存',
};

export const PASTE_HINT = {
  ALLOW: '粘贴成功',
  QUOTE: '外部粘贴已降级为引用块。',
  BLOCKED: '外部粘贴已被阻止，请改写后再使用。',
};
