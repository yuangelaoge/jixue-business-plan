import { call } from './request';
import type {
  AnalysisProgress,
  KbDoc,
  PageResp,
  ReviewReq,
  RiskOverview,
  Task,
  TeacherSimilarityCluster,
  TeacherSimilarityPairDetail,
  TeacherSimilarityPairItem,
  TeacherCourseDetail,
  TeacherCourseListItem,
  TeacherReviewInboxItem,
  TeacherRiskBoardItem,
  TeacherSubmissionSimilaritySummary,
  TeacherSubmissionOverview,
  TimelineData,
} from '@/types/domain';
import type { TeacherAnalyticsOverview } from '@/types/teacherAnalytics';
import type { ReviewDecision, RiskStatus, Severity, SimilarityPairStatus, SubmissionState } from '@/types/enums';

export const teacherApi = {
  listTasks: (params?: { page?: number; size?: number }) =>
    call<PageResp<Task & { submissionsTotal: number; submissionsDone: number }>>(
      'GET',
      '/teacher/tasks',
      undefined,
      { params },
    ),

  getTask: (id: string) => call<Task>('GET', `/teacher/tasks/${id}`),

  createTask: (req: Partial<Task>) => call<Task>('POST', '/teacher/tasks', req),

  updateTask: (id: string, req: Partial<Task>) => call<Task>('PUT', `/teacher/tasks/${id}`, req),

  listCourses: () => call<TeacherCourseListItem[]>('GET', '/teacher/courses'),

  getAnalyticsOverview: () => call<TeacherAnalyticsOverview>('GET', '/teacher/analytics/overview'),

  getCourse: (id: string) => call<TeacherCourseDetail>('GET', `/teacher/courses/${id}`),

  listCourseDocs: (courseId: string) => call<KbDoc[]>('GET', `/teacher/courses/${courseId}/docs`),

  uploadCourseDoc: (courseId: string, file: File, title?: string) => {
    const formData = new FormData();
    formData.append('file', file);
    if (title?.trim()) {
      formData.append('title', title.trim());
    }
    return call<KbDoc>('POST', `/teacher/courses/${courseId}/docs`, formData);
  },

  deleteCourseDoc: (courseId: string, docId: string) =>
    call<void>('DELETE', `/teacher/courses/${courseId}/docs/${docId}`),

  listSubmissions: (
    taskId: string,
    params?: { riskLevel?: Severity; state?: SubmissionState; page?: number; size?: number },
  ) =>
    call<PageResp<TeacherReviewInboxItem>>('GET', `/teacher/tasks/${taskId}/submissions`, undefined, { params }),

  listReviewInbox: (params?: { courseId?: string; taskId?: string; state?: SubmissionState; page?: number; size?: number }) =>
    call<PageResp<TeacherReviewInboxItem>>('GET', '/teacher/review-inbox', undefined, { params }),

  listRiskBoard: (params?: { courseId?: string; taskId?: string; severity?: Severity; page?: number; size?: number }) =>
    call<PageResp<TeacherRiskBoardItem>>('GET', '/teacher/risks', undefined, { params }),

  listSimilarityBoard: (
    params?: {
      courseId?: string;
      taskId?: string;
      severity?: Severity;
      status?: SimilarityPairStatus;
      submissionId?: string;
      page?: number;
      size?: number;
    },
  ) => call<PageResp<TeacherSimilarityPairItem>>('GET', '/teacher/similarity-board', undefined, { params }),

  listTaskSimilarityClusters: (taskId: string) =>
    call<TeacherSimilarityCluster[]>('GET', `/teacher/tasks/${taskId}/similarity/clusters`),

  getSimilarityPair: (pairId: string) =>
    call<TeacherSimilarityPairDetail>('GET', `/teacher/similarity-pairs/${pairId}`),

  actionSimilarityPair: (pairId: string, req: { action: 'CONFIRM' | 'DISMISS' | 'RESET'; note?: string }) =>
    call<{ id: string; status: SimilarityPairStatus }>('POST', `/teacher/similarity-pairs/${pairId}/action`, req),

  getAnalysisStatus: (id: string) => call<AnalysisProgress & { submissionId: string; state: SubmissionState }>('GET', `/teacher/submissions/${id}/analysis-status`),

  retryAnalysis: (id: string) => call<void>('POST', `/teacher/submissions/${id}/analyze`),

  getSubmission: (id: string) => call<TeacherSubmissionOverview>('GET', `/teacher/submissions/${id}`),

  getSubmissionSimilarity: (id: string) =>
    call<TeacherSubmissionSimilaritySummary>('GET', `/teacher/submissions/${id}/similarity`),

  getTimeline: (id: string) => call<TimelineData>('GET', `/teacher/submissions/${id}/timeline`),

  listEvents: (id: string, params: { page?: number; size?: number }) =>
    call<PageResp<{ ts: string; type: string; payload: Record<string, unknown> }>>(
      'GET',
      `/teacher/submissions/${id}/events`,
      undefined,
      { params },
    ),

  getRisks: (id: string) => call<RiskOverview>('GET', `/teacher/submissions/${id}/risks`),

  getSources: (id: string) =>
    call<{
      coverage: number;
      sources: Array<{ id: string; type: string; start: number; end: number; text: string; unsourced: 0 | 1 }>;
    }>('GET', `/teacher/submissions/${id}/sources`),

  actionRisk: (id: string, riskId: string, req: { action: 'CONFIRM' | 'DISMISS'; note?: string }) =>
    call<{ id: string; status: RiskStatus }>('POST', `/teacher/submissions/${id}/risks/${riskId}/action`, req),

  review: (id: string, req: ReviewReq) =>
    call<{ id: string; decision: ReviewDecision }>('POST', `/teacher/submissions/${id}/review`, req),

  reopen: (id: string, req: { toState: 'UNDER_REVIEW' | 'DRAFT'; note?: string }) =>
    call<void>('POST', `/teacher/submissions/${id}/reopen`, req),

  listKbDocs: () => call<KbDoc[]>('GET', '/teacher/kb/docs'),

  uploadKbDoc: (file: File, title?: string) => {
    const formData = new FormData();
    formData.append('file', file);
    if (title?.trim()) {
      formData.append('title', title.trim());
    }
    return call<KbDoc>('POST', '/teacher/kb/docs', formData);
  },

  deleteKbDoc: (id: string) => call<void>('DELETE', `/teacher/kb/docs/${id}`),

  tagKbDoc: (id: string, tags: string[]) => call<void>('POST', `/teacher/kb/docs/${id}/tags`, { tags }),
};
