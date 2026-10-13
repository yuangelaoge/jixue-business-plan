/**
 * 枚举字典 · 严格对齐 技术设计文档 附录 B
 * 任何枚举值变更须同步后端与文档。
 */

export const Role = {
  ADMIN: 'ADMIN',
  TEACHER: 'TEACHER',
  STUDENT: 'STUDENT',
} as const;
export type Role = (typeof Role)[keyof typeof Role];

export const SubmissionState = {
  INIT: 'INIT',
  DRAFT: 'DRAFT',
  DECLARED: 'DECLARED',
  REFLECTED: 'REFLECTED',
  SUBMITTED: 'SUBMITTED',
  VALIDATION_REQUIRED: 'VALIDATION_REQUIRED',
  UNDER_REVIEW: 'UNDER_REVIEW',
  PASSED: 'PASSED',
  REJECTED: 'REJECTED',
  NEED_REVISION: 'NEED_REVISION',
} as const;
export type SubmissionState = (typeof SubmissionState)[keyof typeof SubmissionState];

export const StudentTaskCategory = {
  UNSTARTED: 'UNSTARTED',
  IN_PROGRESS: 'IN_PROGRESS',
  READY_TO_SUBMIT: 'READY_TO_SUBMIT',
  PENDING_VALIDATION: 'PENDING_VALIDATION',
  PASSED: 'PASSED',
} as const;
export type StudentTaskCategory = (typeof StudentTaskCategory)[keyof typeof StudentTaskCategory];

/** 学生可选 AI 场景（教师在任务中配置 allowed_ai_scenes） */
export const AiScene = {
  OUTLINE: 'OUTLINE',
  STRUCT: 'STRUCT',
  POLISH: 'POLISH',
  REWRITE: 'REWRITE',
  SUMMARY: 'SUMMARY',
} as const;
export type AiScene = (typeof AiScene)[keyof typeof AiScene];

/** 系统内部 AI 场景 —— 前端永不可见，仅为类型完整性保留 */
export const AiInternalScene = {
  VALIDATION_GEN: 'VALIDATION_GEN',
  STYLE_JUDGE: 'STYLE_JUDGE',
  SOURCE_NORMALIZE: 'SOURCE_NORMALIZE',
} as const;
export type AiInternalScene = (typeof AiInternalScene)[keyof typeof AiInternalScene];

export const SourceType = {
  AI: 'AI',
  SEARCH: 'SEARCH',
  SELF: 'SELF',
  EXTERNAL: 'EXTERNAL',
} as const;
export type SourceType = (typeof SourceType)[keyof typeof SourceType];

export const CopyPasteAction = {
  COPY: 'COPY',
  PASTE: 'PASTE',
} as const;
export type CopyPasteAction = (typeof CopyPasteAction)[keyof typeof CopyPasteAction];

/** §7.4.2 唯一口径：ALLOW / QUOTE / BLOCKED，不存在 INLINE */
export const PasteFallback = {
  ALLOW: 'ALLOW',
  QUOTE: 'QUOTE',
  BLOCKED: 'BLOCKED',
} as const;
export type PasteFallback = (typeof PasteFallback)[keyof typeof PasteFallback];

export const RiskRule = {
  BURST_INSERT: 'BURST_INSERT',
  DEADLINE_RUSH: 'DEADLINE_RUSH',
  VERSION_JUMP: 'VERSION_JUMP',
  UNSOURCED_LARGE: 'UNSOURCED_LARGE',
  DECLARATION_MISMATCH: 'DECLARATION_MISMATCH',
  STYLE_JUMP: 'STYLE_JUMP',
} as const;
export type RiskRule = (typeof RiskRule)[keyof typeof RiskRule];

export const Severity = {
  LOW: 'LOW',
  MID: 'MID',
  HIGH: 'HIGH',
} as const;
export type Severity = (typeof Severity)[keyof typeof Severity];

export const RiskStatus = {
  PENDING: 'PENDING',
  CONFIRMED: 'CONFIRMED',
  DISMISSED: 'DISMISSED',
} as const;
export type RiskStatus = (typeof RiskStatus)[keyof typeof RiskStatus];

export const ValidationType = {
  EXPLAIN: 'EXPLAIN',
  REWRITE: 'REWRITE',
  SUMMARY: 'SUMMARY',
} as const;
export type ValidationType = (typeof ValidationType)[keyof typeof ValidationType];

export const ReviewDecision = {
  PASS: 'PASS',
  REJECT: 'REJECT',
  NEED_REVISION: 'NEED_REVISION',
} as const;
export type ReviewDecision = (typeof ReviewDecision)[keyof typeof ReviewDecision];

export const SimilarityPairStatus = {
  PENDING: 'PENDING',
  CONFIRMED: 'CONFIRMED',
  DISMISSED: 'DISMISSED',
} as const;
export type SimilarityPairStatus = (typeof SimilarityPairStatus)[keyof typeof SimilarityPairStatus];

/** 事件类型（§7.3.3） */
export const EditorEventType = {
  KEYSTROKE_BATCH: 'KEYSTROKE_BATCH',
  FOCUS: 'FOCUS',
  BLUR: 'BLUR',
  COPY: 'COPY',
  PASTE: 'PASTE',
  INSERT_FROM_AI: 'INSERT_FROM_AI',
  INSERT_FROM_SEARCH: 'INSERT_FROM_SEARCH',
  SELECTION: 'SELECTION',
} as const;
export type EditorEventType = (typeof EditorEventType)[keyof typeof EditorEventType];

/** 错误码 · 附录 A */
export const ErrorCode = {
  OK: 0,
  INVALID_PARAM: 1001,
  NOT_FOUND: 1002,
  BIZ_STATE_INVALID: 1003,
  VERSION_CONFLICT: 1101,
  CLIPBOARD_TOKEN_INVALID: 1201,
  PASTE_BLOCKED: 1202,
  AI_QUOTA_EXCEEDED: 1301,
  AI_UPSTREAM_FAIL: 1302,
  DECLARATION_MISSING: 1401,
  REFLECTION_MISSING: 1402,
  WORD_COUNT_FAIL: 1403,
  UNAUTHORIZED: 2001,
  FORBIDDEN: 2002,
  SYSTEM_ERROR: 9001,
  UPSTREAM_UNREACHABLE: 9002,
} as const;
