/** Delimited payloads keep English/numeric document prefixes intact. */
const PREFIX = '\u200B\u200C\u200B\u200C\u200B\u200C\u200B\u200C';
const ZERO_WIDTH = /\u200B|\u200C|\u200D|\uFEFF/g;

export function encodeClipboardPayload(token: string, text: string) {
  return `${PREFIX}jxclip:${token}:${text}`;
}

export function decodeClipboardPayload(raw: string): { token: string | null; text: string } {
  if (/^[\u200B\u200C]{8}/.test(raw)) {
    const payload = raw.slice(8);
    const current = payload.match(/^jxclip:([A-Za-z0-9_-]{10,64}):/);
    if (current) return { token: current[1], text: payload.slice(current[0].length).replace(ZERO_WIDTH, '') };
    // Earlier versions emitted a fixed-size token without a delimiter.
    const legacy = payload.match(/^(jxai-[A-Za-z0-9_-]{12}|[A-Za-z0-9_-]{12})/);
    if (legacy) return { token: legacy[1], text: payload.slice(legacy[0].length).replace(ZERO_WIDTH, '') };
  }
  return { token: null, text: raw.replace(ZERO_WIDTH, '') };
}
