/**
 * Client-side input sanitization & validation helpers.
 * Control characters and zero-width characters are stripped before display or submission;
 * authoritative validation still lives on the server.
 */

const CONTROL_CHARS = /[\u0000-\u001F\u007F\u200B-\u200D\uFEFF]/g;
const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/;

export function stripControlChars(value: string, maxLength: number): string {
  return value.replace(CONTROL_CHARS, "").slice(0, maxLength);
}

export function normalizeSubmissionText(value: string, maxLength: number): string {
  return stripControlChars(value, maxLength * 2)
    .replace(/\s+/g, " ")
    .trim()
    .slice(0, maxLength);
}

export function isValidGuestName(value: string): boolean {
  if (!value) return true;
  if (CONTROL_CHARS.test(value)) return false;
  return !/[<>]/.test(value);
}

export function isValidEmail(value: string): boolean {
  const cleaned = normalizeSubmissionText(value, 254);
  return EMAIL_PATTERN.test(cleaned);
}

const COMMON_DOMAIN_TYPOS: Record<string, string> = {
  "gmail.con": "gmail.com",
  "gmial.com": "gmail.com",
  "gmal.com": "gmail.com",
  "gamil.com": "gmail.com",
  "gmail.co": "gmail.com",
  "yaho.com": "yahoo.com",
  "yahoo.con": "yahoo.com",
  "hotmial.com": "hotmail.com",
  "hotmail.con": "hotmail.com",
  "outlok.com": "outlook.com",
  "outlook.con": "outlook.com",
  "icloud.con": "icloud.com"
};

/** Detects common email domain typos (e.g. `.con` -> `.com`, `gmial.com` -> `gmail.com`). */
export function suggestEmailCorrection(raw: string): string | null {
  const trimmed = raw.trim();
  const at = trimmed.lastIndexOf("@");
  if (at <= 0 || at === trimmed.length - 1) return null;
  const local = trimmed.slice(0, at);
  const domain = trimmed.slice(at + 1).toLowerCase();
  if (COMMON_DOMAIN_TYPOS[domain]) {
    return `${local}@${COMMON_DOMAIN_TYPOS[domain]}`;
  }
  if (domain.endsWith(".con") && domain.length > 4) {
    return `${local}@${domain.slice(0, -4)}.com`;
  }
  return null;
}
