import { STATE_LABEL } from '@/constants/copy';
import { SubmissionState } from '@/types/enums';
import { computeWordCount } from '@/utils/wordCount';

const REPEAT_SUBMIT_BLOCKED_STATES: SubmissionState[] = [
  SubmissionState.SUBMITTED,
  SubmissionState.VALIDATION_REQUIRED,
  SubmissionState.UNDER_REVIEW,
  SubmissionState.PASSED,
];

export interface SubmitAvailabilityInput {
  contentText?: string | null;
  fallbackWordCount?: number | null;
  wordMin?: number | null;
  wordMax?: number | null;
  submissionState?: SubmissionState | null;
}

export interface SubmitAvailability {
  wordCount: number;
  wordCountInvalid: boolean;
  submitDisabled: boolean;
  disabledReason: string | null;
  remainingToTarget: number;
}

export function resolveSubmissionWordCount(contentText?: string | null, fallbackWordCount?: number | null) {
  if (typeof contentText === 'string') {
    return computeWordCount(contentText);
  }
  return Math.max(0, fallbackWordCount ?? 0);
}

export function isRepeatSubmitBlocked(state?: SubmissionState | null) {
  return !!state && REPEAT_SUBMIT_BLOCKED_STATES.includes(state);
}

export function getSubmitAvailability({
  contentText,
  fallbackWordCount,
  wordMin,
  wordMax,
  submissionState,
}: SubmitAvailabilityInput): SubmitAvailability {
  const safeMin = Math.max(0, wordMin ?? 0);
  const safeMax = typeof wordMax === 'number' && Number.isFinite(wordMax) ? wordMax : Number.POSITIVE_INFINITY;
  const wordCount = resolveSubmissionWordCount(contentText, fallbackWordCount);
  const remainingToTarget = Math.max(0, safeMin - wordCount);
  const wordCountInvalid = wordCount < safeMin || wordCount > safeMax;

  if (submissionState && isRepeatSubmitBlocked(submissionState)) {
    return {
      wordCount,
      wordCountInvalid,
      submitDisabled: true,
      disabledReason: `当前稿件已进入“${STATE_LABEL[submissionState]}”状态，暂时不能再次提交。`,
      remainingToTarget,
    };
  }

  if (wordCount < safeMin) {
    return {
      wordCount,
      wordCountInvalid,
      submitDisabled: true,
      disabledReason: `当前字数为 ${wordCount}，至少需要 ${safeMin} 字。`,
      remainingToTarget,
    };
  }

  if (wordCount > safeMax) {
    return {
      wordCount,
      wordCountInvalid,
      submitDisabled: true,
      disabledReason: `当前字数为 ${wordCount}，已超过上限 ${safeMax} 字。`,
      remainingToTarget,
    };
  }

  return {
    wordCount,
    wordCountInvalid: false,
    submitDisabled: false,
    disabledReason: null,
    remainingToTarget,
  };
}
