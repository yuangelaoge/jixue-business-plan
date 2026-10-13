export function computeWordCount(text: string) {
  if (!text) {
    return 0;
  }

  let count = 0;
  let inWord = false;

  for (const char of text) {
    if (/[\u4e00-\u9fa5]/.test(char)) {
      count += 1;
      inWord = false;
      continue;
    }

    if (/[a-zA-Z0-9]/.test(char)) {
      if (!inWord) {
        count += 1;
        inWord = true;
      }
      continue;
    }

    inWord = false;
  }

  return count;
}

export function formatWritingDuration(ms: number) {
  const safeMs = Math.max(0, ms || 0);
  if (safeMs === 0) {
    return `0 \u79d2`;
  }

  const totalSeconds = Math.max(1, Math.round(safeMs / 1000));
  if (totalSeconds < 60) {
    return `${totalSeconds} \u79d2`;
  }

  const hours = Math.floor(totalSeconds / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  const seconds = totalSeconds % 60;

  if (hours > 0) {
    return seconds > 0
      ? `${hours} \u5c0f\u65f6 ${minutes} \u5206 ${seconds} \u79d2`
      : `${hours} \u5c0f\u65f6 ${minutes} \u5206\u949f`;
  }

  return seconds > 0 ? `${minutes} \u5206 ${seconds} \u79d2` : `${minutes} \u5206\u949f`;
}
