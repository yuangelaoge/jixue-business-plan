import { call } from './request';
import type {
  AiQuota,
  AutosaveReq,
  AutosaveResp,
  ClipboardRegisterReq,
  ClipboardVerifyReq,
  ClipboardVerifyResp,
  Declaration,
  DocumentVersion,
  EditorEvent,
  PageResp,
  Reflection,
  SearchHit,
  SearchReq,
  SourceLink,
  StudentDashboardStats,
  StudentCourseOverview,
  StudentSubmissionPayload,
  StudentTaskListItem,
  Submission,
  Task,
  TiptapDoc,
  ValidationTask,
} from '@/types/domain';
import type { SubmissionState, ValidationType } from '@/types/enums';

type StudentRequestOptions = {
  submissionId?: string;
  params?: Record<string, unknown>;
};

function studentCall<T = unknown>(
  method: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE',
  path: string,
  body?: unknown,
  opts?: StudentRequestOptions,
) {
  return call<T>(method, path, body, opts);
}

export const studentApi = {
  listTasks: (params: { status?: SubmissionState; page?: number; size?: number }) =>
    studentCall<PageResp<StudentTaskListItem>>('GET', '/student/tasks', undefined, { params }),

  listAllTasks: async (): Promise<PageResp<StudentTaskListItem>> => {
    const first = await studentCall<PageResp<StudentTaskListItem>>('GET', '/student/tasks', undefined, { params: { page: 1, size: 100 } });
    const records = [...first.records];
    for (let page = 2; records.length < first.total; page += 1) {
      const next = await studentCall<PageResp<StudentTaskListItem>>('GET', '/student/tasks', undefined, { params: { page, size: first.size || 100 } });
      if (!next.records.length) break;
      records.push(...next.records);
    }
    return { ...first, records };
  },

  getDashboardStats: () => studentCall<StudentDashboardStats>('GET', '/student/dashboard'),

  listCourses: () => studentCall<StudentCourseOverview[]>('GET', '/student/courses'),

  getTask: (taskId: string) => studentCall<Task>('GET', `/student/tasks/${taskId}`),

  startTask: (taskId: string) => studentCall<Submission>('POST', `/student/tasks/${taskId}/start`),

  getSubmission: (id: string) =>
    studentCall<StudentSubmissionPayload>(
      'GET',
      `/student/submissions/${id}`,
    ),

  autosave: (id: string, req: AutosaveReq) =>
    studentCall<AutosaveResp>('PUT', `/student/submissions/${id}/autosave`, req, { submissionId: id }),

  snapshot: (id: string) =>
    studentCall<DocumentVersion>('POST', `/student/submissions/${id}/versions/snapshot`, undefined, { submissionId: id }),

  listVersions: (id: string) => studentCall<DocumentVersion[]>('GET', `/student/submissions/${id}/versions`),

  getVersion: (id: string, versionId: string) =>
    studentCall<{ contentJson: TiptapDoc }>('GET', `/student/submissions/${id}/versions/${versionId}`),

  reportEvents: (id: string, events: EditorEvent[]) =>
    studentCall<{ acceptedIds: string[]; rejectedIds: string[] }>(
      'POST',
      `/student/submissions/${id}/events`,
      { events },
      { submissionId: id },
    ),

  search: (req: SearchReq) =>
    studentCall<{ records: SearchHit[]; total: number }>('POST', '/student/search', req),

  searchDoc: (docId: string, submissionId: string) =>
    studentCall<{ docId: string; title: string; body: string }>('GET', `/student/search/doc/${docId}`, undefined, {
      params: { submissionId },
    }),

  searchClick: (req: { submissionId: string; keyword: string; docId: string }) =>
    studentCall<void>('POST', '/student/search/click', req),

  getAiQuota: () => studentCall<AiQuota>('GET', '/student/ai/quota'),

  clipboardRegister: (req: ClipboardRegisterReq) =>
    studentCall<{ expiresAt: string }>('POST', '/student/clipboard/register', req),

  clipboardVerify: (req: ClipboardVerifyReq) =>
    studentCall<ClipboardVerifyResp>('POST', '/student/clipboard/verify', req),

  createSourceLink: (req: { submissionId: string; sourceType: 'AI' | 'SEARCH'; sourceRefId: string; start: number; end: number }) =>
    studentCall<SourceLink>('POST', '/student/source-links', req),

  patchSourceLink: (id: string, req: { unsourced?: 0 | 1 }) =>
    studentCall<void>('PATCH', `/student/source-links/${id}`, req),

  putDeclaration: (id: string, req: Declaration) =>
    studentCall<void>('PUT', `/student/submissions/${id}/declaration`, req),

  putReflection: (id: string, req: Reflection) =>
    studentCall<void>('PUT', `/student/submissions/${id}/reflection`, req),

  submit: (id: string) =>
    studentCall<{ submissionId: string; state: SubmissionState }>('POST', `/student/submissions/${id}/submit`),

  listValidation: (id: string) =>
    studentCall<ValidationTask[]>('GET', `/student/submissions/${id}/validation-tasks`),

  answerValidation: (id: string, req: { answerType: ValidationType; content: string }) =>
    studentCall<void>('POST', `/student/validation-tasks/${id}/answer`, req),
};
