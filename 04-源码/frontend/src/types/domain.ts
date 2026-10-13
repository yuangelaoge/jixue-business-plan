import type {
  AiScene,
  PasteFallback,
  ReviewDecision,
  RiskRule,
  RiskStatus,
  Role,
  Severity,
  SimilarityPairStatus,
  SourceType,
  StudentTaskCategory,
  SubmissionState,
  ValidationType,
} from './enums';

export interface ApiResponse<T> {
  code: number;
  data: T;
  msg?: string;
  traceId?: string;
}

export interface PageResp<T> {
  records: T[];
  total: number;
  page: number;
  size: number;
}

export interface User {
  id: string;
  name: string;
  role: Role;
  avatar?: string;
  account?: string;
}

export interface LoginReq {
  account: string;
  password: string;
  role: Role;
}

export interface LoginResp {
  token: string;
  refreshToken: string;
  user: User;
}

export interface Task {
  id: string;
  title: string;
  courseName: string;
  courseId?: string | null;
  description: string;
  wordMin: number;
  wordMax: number;
  deadline: string;
  allowedAiScenes: AiScene[];
  allowNoDeclaration: boolean;
  rulesLocked?: boolean;
  clipboardRuleJson?: Record<string, unknown>;
  kbDocIds?: string[];
  ownerId?: string;
  createdAt?: string;
}

export interface StudentTaskListItem {
  taskId: string;
  title: string;
  courseName: string;
  deadline: string;
  state: SubmissionState;
  category: StudentTaskCategory;
  submissionId?: string;
  wordCount?: number;
  wordTarget?: number;
  lastEditAt?: string;
  score?: number | null;
  reviewDecision?: ReviewDecision | null;
  reviewFeedback?: ReviewFeedbackSummary | null;
  pendingValidationCount?: number;
}

export interface StudentCourseTaskSummary {
  taskId: string;
  title: string;
  description?: string | null;
  deadline?: string | null;
  state: SubmissionState;
  category: StudentTaskCategory;
  submissionId?: string | null;
  wordCount?: number;
  wordTarget?: number;
  lastEditAt?: string | null;
  score?: number | null;
  reviewDecision?: ReviewDecision | null;
  reviewFeedback?: ReviewFeedbackSummary | null;
  pendingValidationCount?: number;
}

export interface StudentCourseResourceSummary {
  id: string;
  title: string;
  charCount: number;
  uploadedAt?: string | null;
  tags: string[];
}

export interface StudentCourseOverview {
  id: string;
  name: string;
  term?: string | null;
  teacherId?: string | null;
  teacherName?: string;
  taskCount: number;
  docCount: number;
  totalWordCount: number;
  totalWordTarget: number;
  averageScore?: number | null;
  scoredTaskCount?: number;
  nextDeadline?: string | null;
  lastActivityAt?: string | null;
  tasks: StudentCourseTaskSummary[];
  resources: StudentCourseResourceSummary[];
}

export interface StudentDashboardStats {
  totalWordCount: number;
  submittedCount: number;
  onTimeSubmissionCount: number;
  onTimeSubmissionRate: number;
  overallAverageScore?: number | null;
  scoredSubmissionCount?: number;
}

export interface ReviewFeedbackSummary {
  decision?: ReviewDecision | null;
  score?: number | null;
  comments?: string | null;
  createdAt?: string | null;
}

export interface AnalysisProgress {
  analyzeStatus?: 'PENDING' | 'RUNNING' | 'DONE' | 'FAILED';
  analyzeStage?: string | null;
  analyzeAttempt?: number;
  analyzeLastError?: string | null;
  analyzeRunId?: string | null;
  analyzeStartedAt?: string | null;
  analyzeHeartbeatAt?: string | null;
}

export interface Submission extends AnalysisProgress {
  id: string;
  taskId: string;
  studentId: string;
  studentName?: string;
  state: SubmissionState;
  wordCount: number;
  revisionRound: number;
  analyzeStatus?: 'PENDING' | 'RUNNING' | 'DONE' | 'FAILED';
  createdAt: string;
  submittedAt?: string;
  clientVersion: number;
  effectiveWritingMs?: number;
  score?: number;
  reviewDecision?: ReviewDecision;
}

export interface StudentSubmissionPayload {
  submission: Submission;
  content: DocumentContent;
  task: Task;
  reviewFeedback?: ReviewFeedbackSummary | null;
  declaration?: Declaration | null;
  reflection?: Reflection | null;
}

export interface DocumentContent {
  submissionId: string;
  contentJson: TiptapDoc;
  contentText: string;
  wordCount: number;
  version: number;
  savedAt: string;
}

export interface TiptapDoc {
  type: 'doc';
  content: TiptapNode[];
}

export interface TiptapNode {
  type: string;
  attrs?: Record<string, unknown>;
  content?: TiptapNode[];
  text?: string;
  marks?: { type: string; attrs?: Record<string, unknown> }[];
}

export interface DocumentVersion {
  versionId: string;
  ts: string;
  wordCount: number;
  diffChars: number;
  label?: string;
}

export type EditorEventPayload =
  | { type: 'KEYSTROKE_BATCH'; count: number; durationMs: number; charDelta: number }
  | { type: 'FOCUS' }
  | { type: 'BLUR' }
  | { type: 'COPY'; text: string; range: [number, number] }
  | { type: 'PASTE'; size: number; tokenOk: boolean; fallback: PasteFallback }
  | { type: 'INSERT_FROM_AI'; aiCallId: string; text: string; pos: number }
  | { type: 'INSERT_FROM_SEARCH'; docId: string; text: string; pos: number }
  | { type: 'SELECTION'; range: [number, number]; duration: number };

export interface EditorEvent {
  clientEventId: string;
  ts: string;
  type: EditorEventPayload['type'];
  payload: EditorEventPayload;
}

export interface AiGenerateReq {
  submissionId: string;
  scene: AiScene;
  prompt: string;
  selection?: string;
  contextExcerpt?: string;
}

export interface AiSseMeta {
  aiCallId: string;
  model?: string;
  provider?: string;
  fallbackUsed?: boolean;
}
export interface AiSseToken { text: string }
export interface AiSseDone { usage?: Record<string, number> }
export interface AiSseError { code: number; msg: string }

export interface AiQuota {
  used: number;
  limit: number;
  remaining: number;
  remainingPercent: number;
  callCount: number;
}

export interface SearchReq {
  submissionId: string;
  keyword: string;
  page?: number;
  size?: number;
}

export interface SearchHit {
  docId: string;
  title: string;
  snippet: string;
  score: number;
  tags?: string[];
}

export interface ClipboardRegisterReq {
  submissionId: string;
  token: string;
  sourceType: SourceType;
  sourceRefId?: string;
  sourceDisplay?: string;
  text: string;
}

export interface ClipboardVerifyReq {
  submissionId: string;
  token: string;
  pastedText: string;
  pos: number;
}

export interface ClipboardVerifyResp {
  allow: boolean;
  sourceType: SourceType;
  sourceRefId?: string;
  sourceDisplay?: string;
  reason?: string;
  fallback: PasteFallback;
  tokenOk: boolean;
}

export interface SourceLink {
  id: string;
  submissionId: string;
  sourceType: SourceType;
  sourceRefId?: string;
  start: number;
  end: number;
  unsourced: 0 | 1;
}

export type SourceLinkPatch =
  | { id: string; action: 'UPDATE'; start: number; end: number }
  | { id: string; action: 'SPLIT'; parts: Array<{ start: number; end: number }> }
  | { id: string; action: 'DELETE' };

export interface AutosaveReq {
  contentJson: TiptapDoc;
  contentText: string;
  clientVersion: number;
  wordCount: number;
  clientTs: string;
  additional?: { sourceLinkPatches?: SourceLinkPatch[] };
}

export interface AutosaveResp {
  serverVersion: number;
  savedAt: string;
}

export interface Declaration {
  usedAi: boolean | null;
  scenes: AiScene[];
  estimateRatioPercent: number;
  notes?: string;
  submittedAt?: string;
}

export interface Reflection {
  answers: Array<{ q: string; a: string }>;
  submittedAt?: string;
}

export interface ValidationTask {
  id: string;
  submissionId: string;
  segmentId: string | null;
  origin: 'AUTO' | 'MANUAL';
  type: ValidationType;
  description: string;
  originalText: string;
  status: 'PENDING' | 'ANSWERED';
  deadline?: string | null;
  answerContent?: string;
  answerType?: ValidationType;
  answeredAt?: string;
  similarity?: number;
  keywordHit?: number;
  passed?: boolean | null;
  flagged?: boolean;
  reason?: string;
  evaluatedAt?: string;
}

export interface TeacherSubmissionOverview {
  submission: Submission;
  content: DocumentContent;
  declaration?: Declaration;
  reflection?: Reflection;
  validationResults?: ValidationTask[];
  task: Task;
}

export interface TimelineData {
  tracks: {
    search: Array<{ ts: string; keyword: string; docId?: string }>;
    ai: Array<{ ts: string; aiCallId: string; scene: AiScene; charCount: number }>;
    copy: Array<{ ts: string; chars: number }>;
    paste: Array<{ ts: string; chars: number; fallback: PasteFallback }>;
    version: Array<{ ts: string; versionId: string; wordCount: number; diffChars: number }>;
  };
  density: Array<{ bucketStart: string; charDelta: number }>;
}

export interface RiskSegment {
  id: string;
  rule: RiskRule;
  severity: Severity;
  status: RiskStatus;
  quote: string;
  range: [number, number];
  scope: 'SENTENCE' | 'GLOBAL';
  displayMode: 'INLINE' | 'CARD_ONLY';
  evidence: Record<string, unknown>;
  compensations?: Array<{ key: string; delta: number }>;
  score: number;
  note?: string;
}

export interface RiskOverview {
  overallScore: number;
  ruleScores: Record<RiskRule, number>;
  segments: RiskSegment[];
  compensationTotal: number;
}

export interface ReviewReq {
  decision: ReviewDecision;
  score?: number;
  comments?: string;
}

export interface KbDoc {
  id: string;
  title: string;
  charCount: number;
  uploadedAt: string;
  tags: string[];
  ownerId?: string | null;
  courseId?: string | null;
}

export interface AdminUser extends User {
  account: string;
  status?: number;
  createdAt?: string;
}

export interface AdminCreateUserReq {
  account: string;
  name: string;
  role: 'TEACHER' | 'STUDENT';
  password: string;
}

export interface CourseUser {
  id: string;
  name: string;
  account: string;
}

export interface CourseTaskSummary {
  id: string;
  title: string;
  deadline?: string | null;
  status?: string;
  submissionsTotal?: number;
  submissionsDone?: number;
}

export interface CourseSummary {
  id: string;
  name: string;
  term?: string | null;
  teacherId?: string | null;
  teacherName?: string;
  studentCount?: number;
  taskCount?: number;
  docCount?: number;
  submissionCount?: number;
  createdAt?: string | null;
}

export interface CourseDetail extends CourseSummary {
  studentIds: string[];
  students: AdminUser[];
}

export type TeacherCourseListItem = CourseSummary;

export interface TeacherCourseDetail extends CourseSummary {
  students: CourseUser[];
  tasks: CourseTaskSummary[];
}

export interface TeacherReviewInboxItem extends AnalysisProgress {
  submissionId: string;
  taskId: string;
  taskTitle: string;
  courseId?: string | null;
  courseName: string;
  studentId: string;
  studentName: string;
  state: SubmissionState;
  analyzeStatus?: 'PENDING' | 'RUNNING' | 'DONE' | 'FAILED';
  wordCount: number;
  submittedAt?: string | null;
  riskScore: number | null;
  riskSeverity: Severity | null;
  pendingRiskCount: number;
  maxPeerSimilarityScore: number;
  similarPeerCount: number;
}

export interface TeacherRiskBoardItem extends TeacherReviewInboxItem {
  riskCount: number;
  topRules: RiskRule[];
}

export interface TeacherSimilarityPairItem {
  pairId: string;
  taskId: string;
  taskTitle: string;
  courseId?: string | null;
  courseName: string;
  leftSubmissionId: string;
  rightSubmissionId: string;
  leftStudentId: string;
  leftStudentName: string;
  rightStudentId: string;
  rightStudentName: string;
  pairScore: number;
  severity: Severity;
  status: SimilarityPairStatus;
  sharedChars: number;
  sharedRatioLeft: number;
  sharedRatioRight: number;
  topLeftExcerpt: string;
  topRightExcerpt: string;
  sourceBias: string;
  updatedAt?: string | null;
}

export interface TeacherSimilaritySpan {
  id: string;
  rankNo: number;
  leftStart: number;
  leftEnd: number;
  rightStart: number;
  rightEnd: number;
  leftExcerpt: string;
  rightExcerpt: string;
  spanScore: number;
  sourceBias: string;
}

export interface TeacherSimilarityPairDetail extends TeacherSimilarityPairItem {
  fingerprintScore: number;
  coverageScore: number;
  lexicalScore: number;
  teacherNote?: string | null;
  evidence: Record<string, unknown>;
  spans: TeacherSimilaritySpan[];
}

export interface TeacherSimilarityClusterMember {
  submissionId: string;
  studentId: string;
  studentName: string;
}

export interface TeacherSimilarityCluster {
  clusterId: string;
  taskId: string;
  taskTitle: string;
  courseId?: string | null;
  courseName: string;
  memberCount: number;
  pairCount: number;
  maxPairScore: number;
  members: TeacherSimilarityClusterMember[];
}

export interface TeacherSubmissionSimilarityPeer {
  pairId: string;
  peerSubmissionId: string;
  peerStudentId: string;
  peerStudentName: string;
  pairScore: number;
  severity: Severity;
  status: SimilarityPairStatus;
  sharedChars: number;
  topExcerpt: string;
  sourceBias: string;
}

export interface TeacherSubmissionSimilaritySummary {
  maxPeerSimilarityScore: number;
  similarPeerCount: number;
  peers: TeacherSubmissionSimilarityPeer[];
}
