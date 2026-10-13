import { StudentTaskCategory, SubmissionState } from '@/types/enums';

type TaskLike = {
  state: SubmissionState;
  category?: string | null;
};

export function resolveStudentTaskCategory(task: TaskLike) {
  if (task.category && isStudentTaskCategory(task.category)) {
    return task.category;
  }

  switch (task.state) {
    case SubmissionState.SUBMITTED:
    case SubmissionState.VALIDATION_REQUIRED:
    case SubmissionState.UNDER_REVIEW:
      return StudentTaskCategory.PENDING_VALIDATION;
    case SubmissionState.PASSED:
      return StudentTaskCategory.PASSED;
    case SubmissionState.REFLECTED:
      return StudentTaskCategory.READY_TO_SUBMIT;
    case SubmissionState.DRAFT:
    case SubmissionState.DECLARED:
    case SubmissionState.NEED_REVISION:
    case SubmissionState.REJECTED:
      return StudentTaskCategory.IN_PROGRESS;
    default:
      return StudentTaskCategory.UNSTARTED;
  }
}

function isStudentTaskCategory(value: string): value is typeof StudentTaskCategory[keyof typeof StudentTaskCategory] {
  return Object.values(StudentTaskCategory).includes(value as typeof StudentTaskCategory[keyof typeof StudentTaskCategory]);
}
