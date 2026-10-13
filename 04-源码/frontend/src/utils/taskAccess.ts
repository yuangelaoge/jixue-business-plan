import dayjs from 'dayjs';
import { SubmissionState } from '@/types/enums';

export function isTaskClosed(deadline?: string | null) {
  if (!deadline) return false;
  const dueAt = dayjs(deadline);
  return dueAt.isValid() && !dueAt.isAfter(dayjs());
}

export function formatTaskDeadline(deadline?: string | null) {
  if (!deadline) return '';
  const dueAt = dayjs(deadline);
  return dueAt.isValid() ? dueAt.format('YYYY-MM-DD HH:mm') : '';
}

export function buildClosedTaskMessage(title?: string | null, deadline?: string | null) {
  const taskTitle = title?.trim() || '当前任务';
  const deadlineText = formatTaskDeadline(deadline);
  if (!deadlineText) {
    return `${taskTitle} 已关闭，当前不可继续写作。`;
  }
  return `${taskTitle} 已于 ${deadlineText} 截止，当前不可继续写作。`;
}

export function isRevisionRequested(state?: SubmissionState | null) {
  return state === SubmissionState.NEED_REVISION || state === SubmissionState.REJECTED;
}

export function isWritingClosed(deadline?: string | null, state?: SubmissionState | null) {
  return isTaskClosed(deadline) && !isRevisionRequested(state);
}
