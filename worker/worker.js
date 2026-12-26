/**
 * BunkMath Scanner Cloudflare Worker v2
 *
 * Non-negotiable guardrails:
 * 1. PDFs and `detect` mode are NEVER accepted (HTTP 400, error.kind = "invalid").
 *    Supported modes ONLY: `transcribe-crops` (PNG/WebP cell crops), `repair-cells` (text only),
 *    and `parse-timetable-image` (1-2 lossless PNG/WebP full timetable images).
 * 2. Upstream API key is sent strictly via `x-goog-api-key` header — NEVER in URL query strings.
 * 3. NEVER degrade silently: any fallback model/provider sets `meta.degraded = true`.
 * 4. Check `finishReason === "STOP"` and strictly validate output JSON against the v2 schema;
 *    never return raw model text with HTTP 200.
 * 5. Cache canonical SHA-256 requests in Workers KV (`env.BUNKMATH_CACHE`), gracefully no-op if absent.
 * 6. Enforce per-IP, per-install sliding-window rate limits + global daily circuit breaker.
 */

export const SCHEMA_VERSION = 2;
export const DEFAULT_PRIMARY_MODEL = "gemini-3.8-flash";
export const DEFAULT_FALLBACK_MODEL = "gemini-3.5-flash-lite";
export const DEFAULT_GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta";
export const DEFAULT_CACHE_TTL_SECONDS = 86_400;
export const MAX_CROPS = 12;
export const MAX_FULL_IMAGES = 2;
export const MAX_CROP_BASE64_LENGTH = 1_500_000;
// Derived from largest image fixture (page_6_200dpi_jpeg60.png: 626,289 B raw -> 835,052 B base64
// + ~1,000 B JSON envelope = 836,052 B) * 1.5 = 1,254,078 B, rounded up to 1,260,000 B.
export const DEFAULT_MAX_BODY_BYTES = 1_260_000;
export const MAX_CELLS = 40;
export const MAX_SLOTS_PER_CELL = 8;
export const MAX_FULL_COLUMNS = 24;
export const MAX_FULL_SUBJECTS = 60;
export const MAX_FULL_FACULTY = 80;
export const MAX_FULL_SLOTS = 120;

const ALLOWED_MODES = new Set(["transcribe-crops", "repair-cells", "parse-timetable-image"]);
const ALLOWED_CROP_MIMES = new Set(["image/png", "image/webp"]);
const ALLOWED_COMPONENT_TYPES = new Set(["LECTURE", "LAB", "TUTORIAL", "OTHER"]);
const ALLOWED_CONFIDENCE_HINTS = new Set(["HIGH", "MEDIUM", "LOW"]);
const TIME_START_RE = /^([01]\d|2[0-3]):[0-5]\d$/;
const TIME_END_RE = /^(([01]\d|2[0-3]):[0-5]\d|24:00)$/;
const ASCII_WHITESPACE_RE = /[\t\n\v\f\r ]+/g;
const STRICT_BASE64_RE = /^[A-Za-z0-9+/]+={0,2}$/;
const INSTALL_ID_RE = /^[A-Za-z0-9_-]{8,64}$/;
const PDF_BASE64_MAGIC = "JVBERi0"; // "%PDF-" base64 prefix
const PNG_MAGIC_BYTES = [0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a];

// Isolate-local fallback stores used when KV binding is absent (e.g. unit tests / local dev).
const memoryRateWindows = new Map();
const memoryDailyCounters = new Map();

export function resetInMemoryState() {
  memoryRateWindows.clear();
  memoryDailyCounters.clear();
}

function makeRequestId() {
  if (globalThis.crypto && typeof globalThis.crypto.randomUUID === "function") {
    return `req_${globalThis.crypto.randomUUID()}`;
  }
  return `req_${Date.now()}_${Math.random().toString(36).slice(2, 10)}`;
}

function jsonResponse(body, status, extraHeaders = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      ...extraHeaders,
    },
  });
}

function errorEnvelope({
  status,
  kind,
  message,
  requestId,
  provider = "worker",
  model = "none",
  degraded = false,
  latencyMs = 0,
  quota = undefined,
  retryAfterSec = undefined,
}) {
  const error = { kind, message };
  if (quota) error.quota = quota;
  if (retryAfterSec !== undefined) error.retryAfterSec = retryAfterSec;

  const extraHeaders = {};
  if (typeof retryAfterSec === "number" && retryAfterSec > 0) {
    extraHeaders["Retry-After"] = String(retryAfterSec);
  }

  return jsonResponse(
    {
      ok: false,
      error,
      meta: {
        requestId,
        provider,
        model,
        degraded,
        latencyMs: Math.max(0, Math.round(latencyMs)),
        schemaVersion: SCHEMA_VERSION,
      },
    },
    status,
    extraHeaders,
  );
}

function successEnvelope({
  data,
  results,
  requestId,
  provider,
  model,
  degraded,
  latencyMs,
  cached,
}) {
  return jsonResponse(
    {
      ok: true,
      data: data ?? { results },
      meta: {
        requestId,
        provider,
        model,
        degraded: Boolean(degraded),
        latencyMs: Math.max(0, Math.round(latencyMs)),
        cached: Boolean(cached),
        schemaVersion: SCHEMA_VERSION,
      },
    },
    200,
  );
}

function isPlainObject(value) {
  return value !== null && typeof value === "object" && !Array.isArray(value);
}

function stripAsciiWhitespace(value) {
  return value.replace(ASCII_WHITESPACE_RE, "");
}

function bytesToBase64(bytes) {
  let binary = "";
  const chunkSize = 0x8000;
  for (let i = 0; i < bytes.length; i += chunkSize) {
    binary += String.fromCharCode(...bytes.subarray(i, i + chunkSize));
  }
  return btoa(binary);
}

function sniffAllowedImageMime(bytes) {
  if (bytes.length >= PNG_MAGIC_BYTES.length) {
    let isPng = true;
    for (let i = 0; i < PNG_MAGIC_BYTES.length; i++) {
      if (bytes[i] !== PNG_MAGIC_BYTES[i]) {
        isPng = false;
        break;
      }
    }
    if (isPng) return "image/png";
  }
  if (
    bytes.length >= 12 &&
    bytes[0] === 0x52 && // R
    bytes[1] === 0x49 && // I
    bytes[2] === 0x46 && // F
    bytes[3] === 0x46 && // F
    bytes[8] === 0x57 && // W
    bytes[9] === 0x45 && // E
    bytes[10] === 0x42 && // B
    bytes[11] === 0x50 // P
  ) {
    return "image/webp";
  }
  return null;
}

function decodeAndVerifyCropImage(declaredMime, rawBase64, index) {
  if (typeof rawBase64 !== "string") {
    return {
      ok: false,
      message: `crops[${index}].base64Data must be a base64 string.`,
    };
  }
  const leadingTrimmed = rawBase64.replace(/^[\t\n\v\f\r ]+/, "");
  if (/^data:/i.test(leadingTrimmed)) {
    return {
      ok: false,
      message: `crops[${index}].base64Data must not use a data: URL prefix.`,
    };
  }
  if (rawBase64.length > MAX_CROP_BASE64_LENGTH * 2) {
    return {
      ok: false,
      message: `crops[${index}].base64Data exceeds maximum allowed length.`,
    };
  }
  const stripped = stripAsciiWhitespace(rawBase64);
  if (stripped.startsWith(PDF_BASE64_MAGIC)) {
    return { ok: false, message: "PDF payloads are not accepted." };
  }
  if (
    stripped.length < 8 ||
    stripped.length > MAX_CROP_BASE64_LENGTH ||
    stripped.length % 4 !== 0 ||
    !STRICT_BASE64_RE.test(stripped)
  ) {
    return {
      ok: false,
      message: `crops[${index}].base64Data must be valid base64 (8..${MAX_CROP_BASE64_LENGTH} chars).`,
    };
  }

  let binary;
  try {
    binary = atob(stripped);
  } catch {
    return {
      ok: false,
      message: `crops[${index}].base64Data could not be decoded as base64.`,
    };
  }

  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  const canonical = bytesToBase64(bytes);
  if (canonical !== stripped) {
    return {
      ok: false,
      message: `crops[${index}].base64Data is not canonical base64.`,
    };
  }

  const sniffedMime = sniffAllowedImageMime(bytes);
  if (!sniffedMime) {
    return {
      ok: false,
      message: `crops[${index}].base64Data bytes do not match an allowed image format (PNG or WebP).`,
    };
  }
  if (sniffedMime !== declaredMime) {
    return {
      ok: false,
      message: `crops[${index}].mimeType '${declaredMime}' does not match image bytes '${sniffedMime}'.`,
    };
  }

  return { ok: true, base64Data: canonical };
}

function containsPdfSignature(payload) {
  if (!isPlainObject(payload)) return false;
  if (Array.isArray(payload.files)) {
    return true;
  }
  for (const list of [payload.crops, payload.images]) {
    if (!Array.isArray(list)) continue;
    for (const item of list) {
      if (!isPlainObject(item)) continue;
      if (typeof item.mimeType === "string" && item.mimeType.toLowerCase().includes("pdf")) {
        return true;
      }
      if (typeof item.base64Data === "string") {
        const leadingTrimmed = item.base64Data.replace(/^[\t\n\v\f\r ]+/, "");
        if (/^data:application\/pdf/i.test(leadingTrimmed)) return true;
        const stripped = stripAsciiWhitespace(item.base64Data);
        if (stripped.startsWith(PDF_BASE64_MAGIC)) return true;
      }
    }
  }
  return false;
}

/**
 * Validates and normalizes incoming Worker v2 requests against `worker-v2-request.schema.json`.
 */
export function validateRequest(payload) {
  if (!isPlainObject(payload)) {
    return { ok: false, message: "Request body must be a JSON object." };
  }

  if (payload.mode === "detect") {
    return {
      ok: false,
      message: "Mode 'detect' has been removed in Worker v2. Use 'transcribe-crops' or 'repair-cells'.",
    };
  }

  if (containsPdfSignature(payload)) {
    return {
      ok: false,
      message: "PDF payloads are not accepted. Only PNG/WebP crops or text-only cells are supported.",
    };
  }

  if (payload.schemaVersion !== SCHEMA_VERSION) {
    return {
      ok: false,
      message: `Unsupported schemaVersion. Expected ${SCHEMA_VERSION}.`,
    };
  }

  if (typeof payload.mode !== "string" || !ALLOWED_MODES.has(payload.mode)) {
    return {
      ok: false,
      message: "Invalid mode. Allowed modes are 'transcribe-crops', 'repair-cells', and 'parse-timetable-image'.",
    };
  }

  const allowedTopKeys = new Set(["schemaVersion", "mode", "crops", "images", "cells", "hint", "vocabulary"]);
  for (const key of Object.keys(payload)) {
    if (!allowedTopKeys.has(key)) {
      return { ok: false, message: `Unexpected field '${key}'.` };
    }
  }

  const vocabulary = normalizeVocabulary(payload.vocabulary);
  if (vocabulary.error) {
    return { ok: false, message: vocabulary.error };
  }

  if (payload.mode === "parse-timetable-image") {
    if (payload.crops !== undefined || payload.cells !== undefined) {
      return { ok: false, message: "Fields 'crops' and 'cells' are not allowed in 'parse-timetable-image' mode." };
    }
    if (!Array.isArray(payload.images) || payload.images.length < 1 || payload.images.length > MAX_FULL_IMAGES) {
      return { ok: false, message: `'images' must be an array with 1 to ${MAX_FULL_IMAGES} items.` };
    }
    let hint = undefined;
    if (payload.hint !== undefined) {
      if (typeof payload.hint !== "string" || payload.hint.length > 240) {
        return { ok: false, message: "'hint' must be a string (<= 240 chars)." };
      }
      hint = payload.hint.trim();
    }
    const images = [];
    for (let i = 0; i < payload.images.length; i++) {
      const img = payload.images[i];
      if (!isPlainObject(img)) {
        return { ok: false, message: `images[${i}] must be an object.` };
      }
      if (typeof img.mimeType !== "string") {
        return {
          ok: false,
          message: `images[${i}].mimeType must be 'image/png' or 'image/webp'. PDFs and lossy formats are rejected.`,
        };
      }
      const declaredMime = img.mimeType.trim().toLowerCase();
      if (!ALLOWED_CROP_MIMES.has(declaredMime)) {
        return {
          ok: false,
          message: `images[${i}].mimeType must be 'image/png' or 'image/webp'. PDFs and lossy formats are rejected.`,
        };
      }
      const verified = decodeAndVerifyCropImage(declaredMime, img.base64Data, i);
      if (!verified.ok) {
        return { ok: false, message: verified.message.replace(/^crops\[/, "images[") };
      }
      const norm = {
        mimeType: declaredMime,
        base64Data: verified.base64Data,
      };
      if (img.pageHint !== undefined) {
        if (typeof img.pageHint !== "string" || img.pageHint.length > 120) {
          return { ok: false, message: `images[${i}].pageHint must be <= 120 chars.` };
        }
        norm.pageHint = img.pageHint.trim();
      }
      images.push(norm);
    }
    return {
      ok: true,
      normalized: {
        schemaVersion: SCHEMA_VERSION,
        mode: "parse-timetable-image",
        images,
        hint,
        vocabulary: vocabulary.value,
      },
    };
  }

  if (payload.mode === "transcribe-crops") {
    if (payload.cells !== undefined || payload.images !== undefined) {
      return { ok: false, message: "Fields 'cells' and 'images' are not allowed in 'transcribe-crops' mode." };
    }
    if (!Array.isArray(payload.crops) || payload.crops.length < 1 || payload.crops.length > MAX_CROPS) {
      return { ok: false, message: `'crops' must be an array with 1 to ${MAX_CROPS} items.` };
    }

    const crops = [];
    for (let i = 0; i < payload.crops.length; i++) {
      const c = payload.crops[i];
      if (!isPlainObject(c)) {
        return { ok: false, message: `crops[${i}] must be an object.` };
      }
      if (typeof c.cellRef !== "string" || c.cellRef.trim().length === 0 || c.cellRef.length > 64) {
        return { ok: false, message: `crops[${i}].cellRef must be a non-empty string (<= 64 chars).` };
      }
      if (typeof c.mimeType !== "string") {
        return {
          ok: false,
          message: `crops[${i}].mimeType must be 'image/png' or 'image/webp'. PDFs and lossy formats are rejected.`,
        };
      }
      const declaredMime = c.mimeType.trim().toLowerCase();
      if (!ALLOWED_CROP_MIMES.has(declaredMime)) {
        return {
          ok: false,
          message: `crops[${i}].mimeType must be 'image/png' or 'image/webp'. PDFs and lossy formats are rejected.`,
        };
      }
      const verified = decodeAndVerifyCropImage(declaredMime, c.base64Data, i);
      if (!verified.ok) {
        return { ok: false, message: verified.message };
      }
      const norm = {
        cellRef: c.cellRef.trim(),
        mimeType: declaredMime,
        base64Data: verified.base64Data,
      };
      if (c.dayOfWeek !== undefined) {
        if (!Number.isInteger(c.dayOfWeek) || c.dayOfWeek < 1 || c.dayOfWeek > 7) {
          return { ok: false, message: `crops[${i}].dayOfWeek must be 1..7.` };
        }
        norm.dayOfWeek = c.dayOfWeek;
      }
      if (c.startTime !== undefined) {
        if (typeof c.startTime !== "string" || !TIME_START_RE.test(c.startTime)) {
          return { ok: false, message: `crops[${i}].startTime must be HH:mm.` };
        }
        norm.startTime = c.startTime;
      }
      if (c.endTime !== undefined) {
        if (typeof c.endTime !== "string" || !TIME_END_RE.test(c.endTime)) {
          return { ok: false, message: `crops[${i}].endTime must be HH:mm.` };
        }
        norm.endTime = c.endTime;
      }
      if (c.ocrHint !== undefined) {
        if (typeof c.ocrHint !== "string" || c.ocrHint.length > 400) {
          return { ok: false, message: `crops[${i}].ocrHint must be <= 400 chars.` };
        }
        norm.ocrHint = c.ocrHint.trim();
      }
      crops.push(norm);
    }

    return {
      ok: true,
      normalized: {
        schemaVersion: SCHEMA_VERSION,
        mode: "transcribe-crops",
        crops,
        vocabulary: vocabulary.value,
      },
    };
  }

  // repair-cells
  if (payload.crops !== undefined || payload.images !== undefined) {
    return { ok: false, message: "Fields 'crops' and 'images' are not allowed in 'repair-cells' mode." };
  }
  if (!Array.isArray(payload.cells) || payload.cells.length < 1 || payload.cells.length > MAX_CELLS) {
    return { ok: false, message: `'cells' must be an array with 1 to ${MAX_CELLS} items.` };
  }

  const cells = [];
  for (let i = 0; i < payload.cells.length; i++) {
    const cell = payload.cells[i];
    if (!isPlainObject(cell)) {
      return { ok: false, message: `cells[${i}] must be an object.` };
    }
    if (typeof cell.cellRef !== "string" || cell.cellRef.trim().length === 0 || cell.cellRef.length > 64) {
      return { ok: false, message: `cells[${i}].cellRef must be a non-empty string (<= 64 chars).` };
    }
    if (typeof cell.rawText !== "string" || cell.rawText.trim().length === 0 || cell.rawText.length > 600) {
      return { ok: false, message: `cells[${i}].rawText must be a non-empty string (<= 600 chars).` };
    }
    const norm = {
      cellRef: cell.cellRef.trim(),
      rawText: cell.rawText.trim(),
    };
    if (cell.dayOfWeek !== undefined) {
      if (!Number.isInteger(cell.dayOfWeek) || cell.dayOfWeek < 1 || cell.dayOfWeek > 7) {
        return { ok: false, message: `cells[${i}].dayOfWeek must be 1..7.` };
      }
      norm.dayOfWeek = cell.dayOfWeek;
    }
    if (cell.startTime !== undefined) {
      if (typeof cell.startTime !== "string" || !TIME_START_RE.test(cell.startTime)) {
        return { ok: false, message: `cells[${i}].startTime must be HH:mm.` };
      }
      norm.startTime = cell.startTime;
    }
    if (cell.endTime !== undefined) {
      if (typeof cell.endTime !== "string" || !TIME_END_RE.test(cell.endTime)) {
        return { ok: false, message: `cells[${i}].endTime must be HH:mm.` };
      }
      norm.endTime = cell.endTime;
    }
    if (cell.reason !== undefined) {
      if (typeof cell.reason !== "string" || cell.reason.length > 200) {
        return { ok: false, message: `cells[${i}].reason must be <= 200 chars.` };
      }
      norm.reason = cell.reason.trim();
    }
    cells.push(norm);
  }

  return {
    ok: true,
    normalized: {
      schemaVersion: SCHEMA_VERSION,
      mode: "repair-cells",
      cells,
      vocabulary: vocabulary.value,
    },
  };
}

function normalizeVocabulary(vocab) {
  if (vocab === undefined || vocab === null) {
    return { value: { subjects: [], sections: [], instructors: [], rooms: [] } };
  }
  if (!isPlainObject(vocab)) {
    return { error: "'vocabulary' must be an object." };
  }
  const limits = [
    ["subjects", 80, 120],
    ["sections", 40, 40],
    ["instructors", 80, 80],
    ["rooms", 80, 40],
  ];
  const out = {};
  for (const [key, maxItems, maxLen] of limits) {
    const raw = vocab[key];
    if (raw === undefined) {
      out[key] = [];
      continue;
    }
    if (!Array.isArray(raw) || raw.length > maxItems) {
      return { error: `vocabulary.${key} must be an array (<= ${maxItems} items).` };
    }
    const items = [];
    for (const entry of raw) {
      if (typeof entry !== "string" || entry.length > maxLen) {
        return { error: `vocabulary.${key} entries must be strings (<= ${maxLen} chars).` };
      }
      const trimmed = entry.trim();
      if (trimmed.length > 0) items.push(trimmed);
    }
    out[key] = [...new Set(items)].sort();
  }
  return { value: out };
}

/**
 * Computes a deterministic SHA-256 cache key over `(mode, schemaVersion, normalized payload)`.
 */
export async function canonicalCacheKey(normalized) {
  const serialized = JSON.stringify({
    schemaVersion: normalized.schemaVersion,
    mode: normalized.mode,
    crops: normalized.crops,
    images: normalized.images,
    cells: normalized.cells,
    hint: normalized.hint,
    vocabulary: normalized.vocabulary,
  });
  const bytes = new TextEncoder().encode(serialized);
  const digest = await crypto.subtle.digest("SHA-256", bytes);
  const hex = [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
  return `bunkmath:v2:${normalized.mode}:${hex}`;
}

function parseRetryAfterHeader(headers) {
  if (!headers || typeof headers.get !== "function") return null;
  const raw = headers.get("Retry-After") || headers.get("retry-after");
  if (!raw) return null;
  const secs = Number.parseInt(raw.trim(), 10);
  if (Number.isFinite(secs) && secs > 0) return secs;
  const dateMs = Date.parse(raw);
  if (Number.isFinite(dateMs)) {
    const diffSec = Math.ceil((dateMs - Date.now()) / 1000);
    return diffSec > 0 ? diffSec : 1;
  }
  return null;
}

function parseGoogleRetryDelaySec(details) {
  if (!Array.isArray(details)) return null;
  for (const d of details) {
    if (d && typeof d.retryDelay === "string") {
      const m = /^(\d+(?:\.\d+)?)s$/i.exec(d.retryDelay.trim());
      if (m) {
        return Math.max(1, Math.ceil(Number.parseFloat(m[1])));
      }
    }
  }
  return null;
}

/**
 * Distinguishes Google `429` quota exhaustion into `day`, `minute`, or `unknown` scope.
 */
export function parseGoogleQuotaInfo(rawBody, headers) {
  let retryAfterSec = parseRetryAfterHeader(headers);
  let scope = "unknown";
  let parsedMessage = "";

  try {
    const parsed = JSON.parse(rawBody);
    const err = parsed?.error ?? {};
    parsedMessage = typeof err.message === "string" ? err.message : "";
    const details = Array.isArray(err.details) ? err.details : [];

    if (retryAfterSec === null) {
      retryAfterSec = parseGoogleRetryDelaySec(details);
    }

    const haystackParts = [parsedMessage];
    for (const d of details) {
      if (Array.isArray(d?.violations)) {
        for (const v of d.violations) {
          if (typeof v?.quotaId === "string") haystackParts.push(v.quotaId);
          if (typeof v?.quotaMetric === "string") haystackParts.push(v.quotaMetric);
          if (typeof v?.description === "string") haystackParts.push(v.description);
        }
      }
    }
    const haystack = haystackParts.join(" ").toLowerCase();

    if (
      haystack.includes("perday") ||
      haystack.includes("per_day") ||
      haystack.includes("per day") ||
      haystack.includes("daily") ||
      haystack.includes("rpd")
    ) {
      scope = "day";
    } else if (
      haystack.includes("perminute") ||
      haystack.includes("per_minute") ||
      haystack.includes("per minute") ||
      haystack.includes("minute") ||
      haystack.includes("rpm") ||
      haystack.includes("tpm")
    ) {
      scope = "minute";
    }
  } catch {
    const lower = String(rawBody || "").toLowerCase();
    if (lower.includes("per day") || lower.includes("daily")) scope = "day";
    else if (lower.includes("per minute") || lower.includes("minute")) scope = "minute";
  }

  return {
    scope,
    retryAfterSec: retryAfterSec ?? (scope === "day" ? 86_400 : 60),
    message:
      scope === "day"
        ? "Daily cloud repair limit reached — resets tomorrow. You can edit flagged cells manually or add your own API key in Settings."
        : scope === "minute"
          ? "Per-minute cloud repair limit reached. Please retry shortly."
          : parsedMessage || "Cloud repair quota exceeded. Please retry later.",
  };
}

/**
 * Validates model JSON output strictly against the Worker v2 `data.results` schema.
 */
export function validateModelResults(parsed) {
  if (!isPlainObject(parsed) || !Array.isArray(parsed.results)) {
    return { ok: false, message: "Model output missing 'results' array." };
  }
  if (parsed.results.length > MAX_CELLS) {
    return { ok: false, message: "Model output exceeded maximum results count." };
  }

  const results = [];
  for (let i = 0; i < parsed.results.length; i++) {
    const item = parsed.results[i];
    if (!isPlainObject(item)) {
      return { ok: false, message: `results[${i}] must be an object.` };
    }
    if (typeof item.cellRef !== "string" || item.cellRef.trim().length === 0 || item.cellRef.length > 64) {
      return { ok: false, message: `results[${i}].cellRef is invalid.` };
    }
    if (typeof item.rawText !== "string" || item.rawText.length > 600) {
      return { ok: false, message: `results[${i}].rawText is invalid.` };
    }
    if (!Array.isArray(item.slots) || item.slots.length > MAX_SLOTS_PER_CELL) {
      return { ok: false, message: `results[${i}].slots must be an array (<= ${MAX_SLOTS_PER_CELL}).` };
    }

    const slots = [];
    for (let j = 0; j < item.slots.length; j++) {
      const s = item.slots[j];
      if (!isPlainObject(s)) {
        return { ok: false, message: `results[${i}].slots[${j}] must be an object.` };
      }
      if (typeof s.subjectName !== "string" || s.subjectName.trim().length === 0 || s.subjectName.length > 120) {
        return { ok: false, message: `results[${i}].slots[${j}].subjectName is invalid.` };
      }
      const componentType = typeof s.componentType === "string" ? s.componentType.toUpperCase() : "";
      if (!ALLOWED_COMPONENT_TYPES.has(componentType)) {
        return {
          ok: false,
          message: `results[${i}].slots[${j}].componentType must be LECTURE, LAB, TUTORIAL, or OTHER.`,
        };
      }
      const cleanSlot = {
        subjectName: s.subjectName.trim(),
        componentType,
      };
      if (typeof s.subjectCode === "string" && s.subjectCode.trim()) {
        cleanSlot.subjectCode = s.subjectCode.trim().slice(0, 40);
      }
      if (s.dayOfWeek !== undefined && s.dayOfWeek !== null) {
        if (!Number.isInteger(s.dayOfWeek) || s.dayOfWeek < 1 || s.dayOfWeek > 7) {
          return { ok: false, message: `results[${i}].slots[${j}].dayOfWeek must be 1..7.` };
        }
        cleanSlot.dayOfWeek = s.dayOfWeek;
      }
      if (typeof s.startTime === "string" && s.startTime.trim()) {
        if (!TIME_START_RE.test(s.startTime.trim())) {
          return { ok: false, message: `results[${i}].slots[${j}].startTime must be HH:mm.` };
        }
        cleanSlot.startTime = s.startTime.trim();
      }
      if (typeof s.endTime === "string" && s.endTime.trim()) {
        if (!TIME_END_RE.test(s.endTime.trim())) {
          return { ok: false, message: `results[${i}].slots[${j}].endTime must be HH:mm.` };
        }
        cleanSlot.endTime = s.endTime.trim();
      }
      for (const [field, maxLen] of [
        ["room", 60],
        ["section", 40],
        ["batch", 40],
        ["instructor", 80],
      ]) {
        if (typeof s[field] === "string" && s[field].trim()) {
          cleanSlot[field] = s[field].trim().slice(0, maxLen);
        }
      }
      slots.push(cleanSlot);
    }

    const cleanItem = {
      cellRef: item.cellRef.trim(),
      rawText: item.rawText.trim(),
      unparseable: Boolean(item.unparseable),
      slots,
    };
    if (typeof item.note === "string" && item.note.trim()) {
      cleanItem.note = item.note.trim().slice(0, 240);
    }
    results.push(cleanItem);
  }

  return { ok: true, results };
}

/**
 * Validates model JSON output strictly against the Worker v2 `parse-timetable-image` schema.
 */
export function validateParsedTimetable(parsed) {
  if (!isPlainObject(parsed)) {
    return { ok: false, message: "Model output must be a JSON object." };
  }
  if (typeof parsed.title !== "string" || parsed.title.length > 160) {
    return { ok: false, message: "Missing or invalid 'title' string." };
  }
  if (!Array.isArray(parsed.columns) || parsed.columns.length > MAX_FULL_COLUMNS) {
    return { ok: false, message: `'columns' must be an array (<= ${MAX_FULL_COLUMNS}).` };
  }
  if (!Array.isArray(parsed.subjects) || parsed.subjects.length > MAX_FULL_SUBJECTS) {
    return { ok: false, message: `'subjects' must be an array (<= ${MAX_FULL_SUBJECTS}).` };
  }
  if (!Array.isArray(parsed.faculty) || parsed.faculty.length > MAX_FULL_FACULTY) {
    return { ok: false, message: `'faculty' must be an array (<= ${MAX_FULL_FACULTY}).` };
  }
  if (!Array.isArray(parsed.slots) || parsed.slots.length > MAX_FULL_SLOTS) {
    return { ok: false, message: `'slots' must be an array (<= ${MAX_FULL_SLOTS}).` };
  }

  const columns = [];
  for (let i = 0; i < parsed.columns.length; i++) {
    const c = parsed.columns[i];
    if (!isPlainObject(c)) return { ok: false, message: `columns[${i}] must be an object.` };
    if (!Number.isInteger(c.startMinutes) || c.startMinutes < 0 || c.startMinutes >= 1440) {
      return { ok: false, message: `columns[${i}].startMinutes must be 0..1439.` };
    }
    if (!Number.isInteger(c.endMinutes) || c.endMinutes <= c.startMinutes || c.endMinutes > 1440) {
      return { ok: false, message: `columns[${i}].endMinutes must be > startMinutes and <= 1440.` };
    }
    columns.push({
      startMinutes: c.startMinutes,
      endMinutes: c.endMinutes,
      isLunch: Boolean(c.isLunch),
    });
  }

  const subjects = [];
  for (let i = 0; i < parsed.subjects.length; i++) {
    const s = parsed.subjects[i];
    if (!isPlainObject(s) || typeof s.name !== "string" || s.name.trim().length === 0 || s.name.length > 120) {
      return { ok: false, message: `subjects[${i}].name is invalid.` };
    }
    const clean = { name: s.name.trim() };
    if (typeof s.code === "string" && s.code.trim()) clean.code = s.code.trim().slice(0, 40);
    if (typeof s.shortName === "string" && s.shortName.trim()) clean.shortName = s.shortName.trim().slice(0, 40);
    subjects.push(clean);
  }

  const faculty = [];
  for (let i = 0; i < parsed.faculty.length; i++) {
    const f = parsed.faculty[i];
    if (
      !isPlainObject(f) ||
      typeof f.key !== "string" ||
      f.key.trim().length === 0 ||
      f.key.length > 24 ||
      typeof f.fullName !== "string" ||
      f.fullName.trim().length === 0 ||
      f.fullName.length > 120
    ) {
      return { ok: false, message: `faculty[${i}] is invalid.` };
    }
    faculty.push({ key: f.key.trim(), fullName: f.fullName.trim() });
  }

  const slots = [];
  for (let i = 0; i < parsed.slots.length; i++) {
    const s = parsed.slots[i];
    if (!isPlainObject(s)) return { ok: false, message: `slots[${i}] must be an object.` };
    if (!Number.isInteger(s.dayOfWeek) || s.dayOfWeek < 1 || s.dayOfWeek > 7) {
      return { ok: false, message: `slots[${i}].dayOfWeek must be 1..7.` };
    }
    if (!Number.isInteger(s.startMinutes) || s.startMinutes < 0 || s.startMinutes >= 1440) {
      return { ok: false, message: `slots[${i}].startMinutes must be 0..1439.` };
    }
    if (!Number.isInteger(s.endMinutes) || s.endMinutes <= s.startMinutes || s.endMinutes > 1440) {
      return { ok: false, message: `slots[${i}].endMinutes must be > startMinutes and <= 1440.` };
    }
    if (typeof s.subjectName !== "string" || s.subjectName.trim().length === 0 || s.subjectName.length > 120) {
      return { ok: false, message: `slots[${i}].subjectName is invalid.` };
    }
    const componentType = typeof s.componentType === "string" ? s.componentType.toUpperCase() : "";
    if (!ALLOWED_COMPONENT_TYPES.has(componentType)) {
      return {
        ok: false,
        message: `slots[${i}].componentType must be LECTURE, LAB, TUTORIAL, or OTHER.`,
      };
    }
    if (typeof s.rawText !== "string" || s.rawText.length > 600) {
      return { ok: false, message: `slots[${i}].rawText is invalid.` };
    }
    const confidenceHint = typeof s.confidenceHint === "string" ? s.confidenceHint.toUpperCase() : "MEDIUM";
    if (!ALLOWED_CONFIDENCE_HINTS.has(confidenceHint)) {
      return { ok: false, message: `slots[${i}].confidenceHint must be HIGH, MEDIUM, or LOW.` };
    }
    const cleanSlot = {
      dayOfWeek: s.dayOfWeek,
      startMinutes: s.startMinutes,
      endMinutes: s.endMinutes,
      subjectName: s.subjectName.trim(),
      componentType,
      rawText: s.rawText.trim(),
      confidenceHint,
    };
    if (typeof s.subjectCode === "string" && s.subjectCode.trim()) {
      cleanSlot.subjectCode = s.subjectCode.trim().slice(0, 40);
    }
    for (const [field, maxLen] of [
      ["room", 80],
      ["instructor", 120],
      ["batch", 40],
    ]) {
      if (typeof s[field] === "string" && s[field].trim()) {
        cleanSlot[field] = s[field].trim().slice(0, maxLen);
      }
    }
    slots.push(cleanSlot);
  }

  return {
    ok: true,
    data: {
      title: parsed.title.trim(),
      columns,
      subjects,
      faculty,
      slots,
    },
  };
}

function parseJsonFromModelText(rawText) {
  if (typeof rawText !== "string" || !rawText.trim()) {
    return { ok: false, message: "Model returned empty content." };
  }
  const stripped = rawText
    .trim()
    .replace(/^```(?:json)?\s*/i, "")
    .replace(/\s*```$/i, "")
    .trim();
  try {
    return { ok: true, value: JSON.parse(stripped) };
  } catch {
    return { ok: false, message: "Model returned invalid or truncated JSON." };
  }
}

function buildPrompt(normalized) {
  const vocabBlock = JSON.stringify(normalized.vocabulary);
  if (normalized.mode === "parse-timetable-image") {
    const hintLine = normalized.hint ? `User hint: ${normalized.hint}\n` : "";
    return [
      "You are extracting a complete structured weekly class timetable from the attached image(s) for BunkMath.",
      "Support any layout: ruled grids, borderless pastel card tables, transposed days-as-columns tables, 12h AM/PM or 24h times, non-hourly intervals (45/50/90 min), 1h or 2h lunch breaks, code-less subject names, and bottom faculty directories or two-column legends.",
      "Rules:",
      "- dayOfWeek: 1=Monday .. 7=Sunday.",
      "- startMinutes and endMinutes: integer minutes since midnight (e.g. 08:00=480, 14:00=840, 17:00=1020). 0 <= startMinutes < endMinutes <= 1440.",
      "- Mark lunch/break columns with isLunch:true and DO NOT emit lunch/non-academic blocks (like EAA-B) as class slots.",
      "- Keep LECTURE, LAB, and TUTORIAL distinct. Strip 'Room:' and 'Prof.' prefixes cleanly (preserve commas inside room names like 'L3 Lab, CSED').",
      "- Expand faculty initials using the legend/faculty directory when present.",
      "- Never merge two adjacent hours if room, instructor, batch, or componentType differs (e.g. LHC4 vs LH4 MUST stay separate).",
      "- Never invent classes. If unsure, set confidenceHint:'LOW'.",
      hintLine + 'Return ONLY strict JSON matching:',
      '{"title":"","columns":[{"startMinutes":480,"endMinutes":540,"isLunch":false}],"subjects":[{"code":"","name":"","shortName":""}],"faculty":[{"key":"","fullName":""}],"slots":[{"dayOfWeek":1,"startMinutes":480,"endMinutes":540,"subjectName":"","subjectCode":"","componentType":"LECTURE|LAB|TUTORIAL|OTHER","room":"","instructor":"","batch":"","rawText":"","confidenceHint":"HIGH|MEDIUM|LOW"}]}',
    ].join("\n");
  }
  if (normalized.mode === "transcribe-crops") {
    const meta = normalized.crops.map((c) => ({
      cellRef: c.cellRef,
      dayOfWeek: c.dayOfWeek,
      startTime: c.startTime,
      endTime: c.endTime,
      ocrHint: c.ocrHint,
    }));
    return [
      "You are repairing flagged timetable cell crops for BunkMath.",
      "Transcribe each image crop in order and return ONLY strict JSON matching:",
      '{"results":[{"cellRef":"...","rawText":"...","unparseable":false,"note":"optional","slots":[{"subjectCode":"","subjectName":"...","componentType":"LECTURE|LAB|TUTORIAL|OTHER","dayOfWeek":1,"startTime":"09:00","endTime":"10:00","room":"","section":"","batch":"","instructor":""}]}]}',
      "If a crop cannot be read reliably, set unparseable:true and slots:[]. Never invent classes.",
      `Known document vocabulary: ${vocabBlock}`,
      `Cell metadata (matches attached images in order): ${JSON.stringify(meta)}`,
    ].join("\n");
  }
  return [
    "You are repairing flagged OCR/text timetable cells for BunkMath.",
    "Parse each cell into structured class slots and return ONLY strict JSON matching:",
    '{"results":[{"cellRef":"...","rawText":"...","unparseable":false,"note":"optional","slots":[{"subjectCode":"","subjectName":"...","componentType":"LECTURE|LAB|TUTORIAL|OTHER","dayOfWeek":1,"startTime":"09:00","endTime":"10:00","room":"","section":"","batch":"","instructor":""}]}]}',
    "If a cell text is ambiguous or invalid, set unparseable:true and slots:[]. Never invent classes.",
    `Known document vocabulary: ${vocabBlock}`,
    `Flagged cells: ${JSON.stringify(normalized.cells)}`,
  ].join("\n");
}

function buildGeminiParts(normalized) {
  const parts = [{ text: buildPrompt(normalized) }];
  if (normalized.mode === "transcribe-crops") {
    for (const crop of normalized.crops) {
      parts.push({
        inlineData: {
          mimeType: crop.mimeType,
          data: crop.base64Data,
        },
      });
    }
  } else if (normalized.mode === "parse-timetable-image") {
    for (const img of normalized.images) {
      parts.push({
        inlineData: {
          mimeType: img.mimeType,
          data: img.base64Data,
        },
      });
    }
  }
  return parts;
}

async function callGeminiModel({
  fetchImpl,
  apiKey,
  baseUrl,
  model,
  normalized,
  degraded,
}) {
  // Security guardrail: API key MUST go in HTTP header (`x-goog-api-key`), NEVER in URL query string.
  const endpoint = `${baseUrl.replace(/\/+$/, "")}/models/${encodeURIComponent(model)}:generateContent`;
  const response = await fetchImpl(endpoint, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "x-goog-api-key": apiKey,
    },
    body: JSON.stringify({
      contents: [{ role: "user", parts: buildGeminiParts(normalized) }],
      generationConfig: {
        responseMimeType: "application/json",
        temperature: 0,
        maxOutputTokens: normalized.mode === "parse-timetable-image" ? 4096 : 2048,
      },
    }),
  });

  const rawBody = await response.text();
  if (!response.ok) {
    if (response.status === 429) {
      const q = parseGoogleQuotaInfo(rawBody, response.headers);
      return {
        ok: false,
        status: 429,
        kind: "quota",
        provider: "gemini",
        model,
        degraded,
        quota: { scope: q.scope },
        retryAfterSec: q.retryAfterSec,
        message: q.message,
        retryable: true,
      };
    }
    if (response.status === 503 || response.status === 502 || response.status === 504) {
      return {
        ok: false,
        status: 503,
        kind: "busy",
        provider: "gemini",
        model,
        degraded,
        retryAfterSec: parseRetryAfterHeader(response.headers) ?? 15,
        message: "Cloud repair service is temporarily busy.",
        retryable: true,
      };
    }
    return {
      ok: false,
      status: 502,
      kind: "upstream",
      provider: "gemini",
      model,
      degraded,
      message: "Upstream cloud repair provider returned an error.",
      retryable: response.status >= 500,
    };
  }

  let parsedEnvelope;
  try {
    parsedEnvelope = JSON.parse(rawBody);
  } catch {
    return {
      ok: false,
      status: 502,
      kind: "upstream",
      provider: "gemini",
      model,
      degraded,
      message: "Upstream provider returned malformed JSON.",
      retryable: true,
    };
  }

  const candidate = parsedEnvelope?.candidates?.[0];
  const finishReason = candidate?.finishReason;
  if (finishReason !== "STOP") {
    return {
      ok: false,
      status: 502,
      kind: "upstream",
      provider: "gemini",
      model,
      degraded,
      message: `Model response did not finish cleanly (finishReason: ${finishReason || "MISSING"}).`,
      retryable: false,
    };
  }

  const textPart = candidate?.content?.parts?.find((p) => typeof p?.text === "string")?.text;
  const parsedJson = parseJsonFromModelText(textPart);
  if (!parsedJson.ok) {
    return {
      ok: false,
      status: 502,
      kind: "upstream",
      provider: "gemini",
      model,
      degraded,
      message: parsedJson.message,
      retryable: false,
    };
  }

  if (normalized.mode === "parse-timetable-image") {
    const validated = validateParsedTimetable(parsedJson.value);
    if (!validated.ok) {
      return {
        ok: false,
        status: 502,
        kind: "upstream",
        provider: "gemini",
        model,
        degraded,
        message: `Schema validation failed: ${validated.message}`,
        retryable: false,
      };
    }
    return {
      ok: true,
      provider: "gemini",
      model,
      degraded,
      data: validated.data,
    };
  }

  const validated = validateModelResults(parsedJson.value);
  if (!validated.ok) {
    return {
      ok: false,
      status: 502,
      kind: "upstream",
      provider: "gemini",
      model,
      degraded,
      message: `Schema validation failed: ${validated.message}`,
      retryable: false,
    };
  }

  return {
    ok: true,
    provider: "gemini",
    model,
    degraded,
    results: validated.results,
  };
}

async function callOpenAiCompatibleFallback({
  fetchImpl,
  apiKey,
  baseUrl,
  model,
  normalized,
}) {
  const endpoint = `${baseUrl.replace(/\/+$/, "")}/chat/completions`;
  const content = [{ type: "text", text: buildPrompt(normalized) }];
  if (normalized.mode === "transcribe-crops") {
    for (const crop of normalized.crops) {
      content.push({
        type: "image_url",
        image_url: { url: `data:${crop.mimeType};base64,${crop.base64Data}` },
      });
    }
  } else if (normalized.mode === "parse-timetable-image") {
    for (const img of normalized.images) {
      content.push({
        type: "image_url",
        image_url: { url: `data:${img.mimeType};base64,${img.base64Data}` },
      });
    }
  }

  const response = await fetchImpl(endpoint, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Authorization: `Bearer ${apiKey}`,
    },
    body: JSON.stringify({
      model,
      temperature: 0,
      response_format: { type: "json_object" },
      messages: [{ role: "user", content }],
    }),
  });

  const rawBody = await response.text();
  if (!response.ok) {
    if (response.status === 429) {
      return {
        ok: false,
        status: 429,
        kind: "quota",
        provider: "openai-compatible",
        model,
        degraded: true,
        quota: { scope: "unknown" },
        retryAfterSec: parseRetryAfterHeader(response.headers) ?? 60,
        message: "Secondary repair provider quota exceeded.",
      };
    }
    return {
      ok: false,
      status: response.status === 503 ? 503 : 502,
      kind: response.status === 503 ? "busy" : "upstream",
      provider: "openai-compatible",
      model,
      degraded: true,
      retryAfterSec: response.status === 503 ? (parseRetryAfterHeader(response.headers) ?? 15) : undefined,
      message: "Secondary repair provider failed.",
    };
  }

  let parsedEnvelope;
  try {
    parsedEnvelope = JSON.parse(rawBody);
  } catch {
    return {
      ok: false,
      status: 502,
      kind: "upstream",
      provider: "openai-compatible",
      model,
      degraded: true,
      message: "Secondary provider returned malformed JSON.",
    };
  }

  const choice = parsedEnvelope?.choices?.[0];
  if (choice?.finish_reason && choice.finish_reason !== "stop") {
    return {
      ok: false,
      status: 502,
      kind: "upstream",
      provider: "openai-compatible",
      model,
      degraded: true,
      message: `Secondary model truncated output (finish_reason: ${choice.finish_reason}).`,
    };
  }

  const parsedJson = parseJsonFromModelText(choice?.message?.content);
  if (!parsedJson.ok) {
    return {
      ok: false,
      status: 502,
      kind: "upstream",
      provider: "openai-compatible",
      model,
      degraded: true,
      message: parsedJson.message,
    };
  }

  if (normalized.mode === "parse-timetable-image") {
    const validated = validateParsedTimetable(parsedJson.value);
    if (!validated.ok) {
      return {
        ok: false,
        status: 502,
        kind: "upstream",
        provider: "openai-compatible",
        model,
        degraded: true,
        message: `Schema validation failed: ${validated.message}`,
      };
    }
    return {
      ok: true,
      provider: "openai-compatible",
      model,
      degraded: true,
      data: validated.data,
    };
  }

  const validated = validateModelResults(parsedJson.value);
  if (!validated.ok) {
    return {
      ok: false,
      status: 502,
      kind: "upstream",
      provider: "openai-compatible",
      model,
      degraded: true,
      message: `Schema validation failed: ${validated.message}`,
    };
  }

  return {
    ok: true,
    provider: "openai-compatible",
    model,
    degraded: true,
    results: validated.results,
  };
}

async function readJsonWithByteLimit(request, maxBytes) {
  const declaredLenHeader = request.headers.get("Content-Length");
  if (declaredLenHeader !== null) {
    const declaredLen = Number.parseInt(declaredLenHeader.trim(), 10);
    if (Number.isFinite(declaredLen) && declaredLen > maxBytes) {
      return { ok: false, reason: "too_large" };
    }
  }

  let text;
  if (request.body && typeof request.body.getReader === "function") {
    const reader = request.body.getReader();
    const chunks = [];
    let totalBytes = 0;
    try {
      while (true) {
        const { done, value } = await reader.read();
        if (done) break;
        if (value) {
          totalBytes += value.byteLength;
          if (totalBytes > maxBytes) {
            await reader.cancel().catch(() => {});
            return { ok: false, reason: "too_large" };
          }
          chunks.push(value);
        }
      }
    } catch {
      return { ok: false, reason: "invalid_json" };
    }
    const combined = new Uint8Array(totalBytes);
    let offset = 0;
    for (const chunk of chunks) {
      combined.set(chunk, offset);
      offset += chunk.byteLength;
    }
    text = new TextDecoder("utf-8").decode(combined);
  } else {
    text = await request.text();
    if (textEncoder.encode(text).byteLength > maxBytes) {
      return { ok: false, reason: "too_large" };
    }
  }

  try {
    return { ok: true, value: JSON.parse(text) };
  } catch {
    return { ok: false, reason: "invalid_json" };
  }
}

function parseIntEnv(val, fallback) {
  const n = Number.parseInt(String(val ?? ""), 10);
  return Number.isFinite(n) && n > 0 ? n : fallback;
}

const textEncoder = new TextEncoder();

function timingSafeEqualStrings(a, b) {
  const aBytes = textEncoder.encode(String(a));
  const bBytes = textEncoder.encode(String(b));
  const maxLen = Math.max(aBytes.length, bBytes.length);
  let diff = aBytes.length ^ bBytes.length;
  for (let i = 0; i < maxLen; i++) {
    diff |= (aBytes[i] ?? 0) ^ (bBytes[i] ?? 0);
  }
  return diff === 0;
}

function getClientIp(request) {
  const cfIp = request.headers.get("CF-Connecting-IP");
  if (cfIp && cfIp.trim()) {
    // Reject suspicious multi-IP spoofing inside CF-Connecting-IP
    if (cfIp.includes(",")) return null;
    return cfIp.trim().slice(0, 64);
  }
  return "unknown";
}

function getInstallId(request) {
  const raw = request.headers.get("X-BunkMath-Install-Id");
  if (!raw) return null;
  const trimmed = raw.trim();
  if (!INSTALL_ID_RE.test(trimmed)) return "invalid";
  return trimmed;
}

async function checkAndIncrementWindow(kv, key, limit, nowMs, windowMs = 60_000) {
  const cutoff = nowMs - windowMs;
  if (kv && typeof kv.get === "function" && typeof kv.put === "function") {
    let entries = [];
    try {
      const raw = await kv.get(key);
      if (raw) entries = JSON.parse(raw);
    } catch {
      entries = [];
    }
    const kvActive = Array.isArray(entries) ? entries.filter((ts) => typeof ts === "number" && ts > cutoff) : [];
    const memActive = (memoryRateWindows.get(key) || []).filter((ts) => typeof ts === "number" && ts > cutoff);
    const active = memActive.length > kvActive.length ? memActive : kvActive;
    if (active.length >= limit) {
      const oldest = Math.min(...active);
      const retryAfterSec = Math.max(1, Math.ceil((oldest + windowMs - nowMs) / 1000));
      memoryRateWindows.set(key, active);
      return { allowed: false, retryAfterSec };
    }
    active.push(nowMs);
    try {
      await kv.put(key, JSON.stringify(active), { expirationTtl: 120 });
    } catch {
      // Degrade gracefully on KV write bursts or daily quota errors and enforce in-memory.
      memoryRateWindows.set(key, active);
    }
    return { allowed: true };
  }

  const existing = memoryRateWindows.get(key) || [];
  const active = existing.filter((ts) => ts > cutoff);
  if (active.length >= limit) {
    const oldest = Math.min(...active);
    const retryAfterSec = Math.max(1, Math.ceil((oldest + windowMs - nowMs) / 1000));
    memoryRateWindows.set(key, active);
    return { allowed: false, retryAfterSec };
  }
  active.push(nowMs);
  memoryRateWindows.set(key, active);
  return { allowed: true };
}

async function checkAndIncrementDailyCap(kv, limit, nowMs) {
  const dayKey = new Date(nowMs).toISOString().slice(0, 10);
  const key = `bunkmath:cb:day:${dayKey}`;
  if (kv && typeof kv.get === "function" && typeof kv.put === "function") {
    let kvCount = 0;
    try {
      const raw = await kv.get(key);
      if (raw) kvCount = Number.parseInt(raw, 10) || 0;
    } catch {
      kvCount = 0;
    }
    const memCount = memoryDailyCounters.get(key) || 0;
    const count = Math.max(kvCount, memCount);
    if (count >= limit) {
      const nextUtcMidnight = Date.UTC(
        new Date(nowMs).getUTCFullYear(),
        new Date(nowMs).getUTCMonth(),
        new Date(nowMs).getUTCDate() + 1,
      );
      const retryAfterSec = Math.max(60, Math.ceil((nextUtcMidnight - nowMs) / 1000));
      memoryDailyCounters.set(key, count);
      return { allowed: false, retryAfterSec };
    }
    try {
      await kv.put(key, String(count + 1), { expirationTtl: 90_000 });
    } catch {
      // Degrade gracefully on KV write bursts or daily quota errors and enforce in-memory.
      memoryDailyCounters.set(key, count + 1);
    }
    return { allowed: true };
  }

  const count = memoryDailyCounters.get(key) || 0;
  if (count >= limit) {
    const nextUtcMidnight = Date.UTC(
      new Date(nowMs).getUTCFullYear(),
      new Date(nowMs).getUTCMonth(),
      new Date(nowMs).getUTCDate() + 1,
    );
    const retryAfterSec = Math.max(60, Math.ceil((nextUtcMidnight - nowMs) / 1000));
    return { allowed: false, retryAfterSec };
  }
  memoryDailyCounters.set(key, count + 1);
  return { allowed: true };
}

/**
 * Creates a Worker fetch handler with injectable `fetch` and `now` for deterministic unit tests.
 */
export function createWorkerHandler({ fetchImpl = globalThis.fetch, nowImpl = () => Date.now() } = {}) {
  return async function handleRequest(request, env = {}, ctx = undefined) {
    const startedAt = nowImpl();
    const requestId = makeRequestId();

    if (request.method !== "POST") {
      return errorEnvelope({
        status: 405,
        kind: "invalid",
        message: "Only POST requests are supported.",
        requestId,
        latencyMs: nowImpl() - startedAt,
      });
    }

    // Optional app client token check when APP_CLIENT_SECRET is configured.
    // Runs before body parsing and before any KV counter.
    // Note: this token ships in the APK and is an abuse speed bump, not authentication.
    if (env.APP_CLIENT_SECRET) {
      const token = request.headers.get("X-BunkMath-App-Token") || "";
      const clientHeader = request.headers.get("X-BunkMath-Client") || "";
      if (
        !timingSafeEqualStrings(token, env.APP_CLIENT_SECRET) ||
        (clientHeader !== "bunkmath-android" && clientHeader !== "bunkmath-ios")
      ) {
        return errorEnvelope({
          status: 401,
          kind: "unauthorized",
          message: "Unauthorized client.",
          requestId,
          latencyMs: nowImpl() - startedAt,
        });
      }
    }

    const contentType = (request.headers.get("Content-Type") || "").toLowerCase();
    if (contentType.includes("application/pdf")) {
      return errorEnvelope({
        status: 400,
        kind: "invalid",
        message: "PDF payloads are not accepted. Only PNG/WebP crops or text-only cells are supported.",
        requestId,
        latencyMs: nowImpl() - startedAt,
      });
    }

    // Reject structurally malformed install IDs and spoofed multi-IP headers with 400
    // (HTTP 429 is reserved strictly for real rate-limit and quota exhaustion).
    const clientIp = getClientIp(request);
    const installId = getInstallId(request);
    if (clientIp === null || installId === "invalid") {
      return errorEnvelope({
        status: 400,
        kind: "invalid",
        message: "Invalid client identity headers.",
        requestId,
        latencyMs: nowImpl() - startedAt,
      });
    }

    const kv = env.BUNKMATH_CACHE;
    const ipLimit = parseIntEnv(env.RATE_LIMIT_IP_PER_MIN, 20);
    const installLimit = parseIntEnv(env.RATE_LIMIT_INSTALL_PER_MIN, 12);
    const dailyCap = parseIntEnv(env.DAILY_CIRCUIT_BREAKER_LIMIT, 1500);

    const ipCheck = await checkAndIncrementWindow(kv, `bunkmath:rl:ip:${clientIp}`, ipLimit, startedAt);
    if (!ipCheck.allowed) {
      return errorEnvelope({
        status: 429,
        kind: "rate_limited",
        message: "Too many repair requests from this network.",
        requestId,
        retryAfterSec: ipCheck.retryAfterSec,
        latencyMs: nowImpl() - startedAt,
      });
    }

    if (installId) {
      const installCheck = await checkAndIncrementWindow(
        kv,
        `bunkmath:rl:inst:${installId}`,
        installLimit,
        startedAt,
      );
      if (!installCheck.allowed) {
        return errorEnvelope({
          status: 429,
          kind: "rate_limited",
          message: "Too many repair requests from this device.",
          requestId,
          retryAfterSec: installCheck.retryAfterSec,
          latencyMs: nowImpl() - startedAt,
        });
      }
    }

    const maxBodyBytes = parseIntEnv(env.MAX_BODY_BYTES, DEFAULT_MAX_BODY_BYTES);
    const bodyResult = await readJsonWithByteLimit(request, maxBodyBytes);
    if (!bodyResult.ok) {
      if (bodyResult.reason === "too_large") {
        return errorEnvelope({
          status: 413,
          kind: "invalid",
          message: `Request body exceeds maximum size of ${maxBodyBytes} bytes.`,
          requestId,
          latencyMs: nowImpl() - startedAt,
        });
      }
      return errorEnvelope({
        status: 400,
        kind: "invalid",
        message: "Request body must be valid JSON.",
        requestId,
        latencyMs: nowImpl() - startedAt,
      });
    }
    const rawJson = bodyResult.value;

    const validation = validateRequest(rawJson);
    if (!validation.ok) {
      return errorEnvelope({
        status: 400,
        kind: "invalid",
        message: validation.message,
        requestId,
        latencyMs: nowImpl() - startedAt,
      });
    }

    const normalized = validation.normalized;
    const cacheKey = await canonicalCacheKey(normalized);

    // 1. Check Workers KV cache before spending any upstream quota.
    if (kv && typeof kv.get === "function") {
      try {
        const cachedRaw = await kv.get(cacheKey);
        if (cachedRaw) {
          const cached = JSON.parse(cachedRaw);
          if (cached && !cached.degraded && (Array.isArray(cached.results) || isPlainObject(cached.data))) {
            return successEnvelope({
              data: cached.data,
              results: cached.results,
              requestId,
              provider: cached.provider || "gemini",
              model: cached.model || DEFAULT_PRIMARY_MODEL,
              degraded: false,
              latencyMs: nowImpl() - startedAt,
              cached: true,
            });
          }
        }
      } catch {
        // Ignore corrupt cache entries and continue to upstream.
      }
    }

    // 2. Global daily circuit breaker (protects Worker quota from distributed abuse).
    const cb = await checkAndIncrementDailyCap(kv, dailyCap, startedAt);
    if (!cb.allowed) {
      return errorEnvelope({
        status: 429,
        kind: "quota",
        message:
          "Daily cloud repair limit reached — resets tomorrow. You can edit flagged cells manually or add your own API key in Settings.",
        requestId,
        quota: { scope: "day" },
        retryAfterSec: cb.retryAfterSec,
        latencyMs: nowImpl() - startedAt,
      });
    }

    const geminiKey = env.GEMINI_API_KEY;
    const geminiBaseUrl = env.GEMINI_BASE_URL || DEFAULT_GEMINI_BASE_URL;
    const primaryModel = env.GEMINI_PRIMARY_MODEL || DEFAULT_PRIMARY_MODEL;
    const fallbackModel = env.GEMINI_FALLBACK_MODEL || DEFAULT_FALLBACK_MODEL;

    if (!geminiKey && !(env.FALLBACK_API_KEY && env.FALLBACK_BASE_URL)) {
      return errorEnvelope({
        status: 503,
        kind: "busy",
        message: "Cloud repair provider is not configured.",
        requestId,
        retryAfterSec: 60,
        latencyMs: nowImpl() - startedAt,
      });
    }

    let lastFailure = null;
    if (geminiKey) {
      const primary = await callGeminiModel({
        fetchImpl,
        apiKey: geminiKey,
        baseUrl: geminiBaseUrl,
        model: primaryModel,
        normalized,
        degraded: false,
      });
      if (primary.ok) {
        await writeCache(kv, ctx, cacheKey, primary, env.CACHE_TTL_SECONDS);
        return successEnvelope({
          data: primary.data,
          results: primary.results,
          requestId,
          provider: primary.provider,
          model: primary.model,
          degraded: false,
          latencyMs: nowImpl() - startedAt,
          cached: false,
        });
      }
      lastFailure = primary;

      // Retryable failure -> fall back to flash-lite with explicit degraded = true.
      if (primary.retryable && fallbackModel && fallbackModel !== primaryModel) {
        const secondary = await callGeminiModel({
          fetchImpl,
          apiKey: geminiKey,
          baseUrl: geminiBaseUrl,
          model: fallbackModel,
          normalized,
          degraded: true,
        });
        if (secondary.ok) {
          return successEnvelope({
            data: secondary.data,
            results: secondary.results,
            requestId,
            provider: secondary.provider,
            model: secondary.model,
            degraded: true,
            latencyMs: nowImpl() - startedAt,
            cached: false,
          });
        }
        lastFailure = secondary;
      }
    }

    // Optional OpenAI-compatible secondary fallback provider (always degraded = true).
    if (env.FALLBACK_API_KEY && env.FALLBACK_BASE_URL && (!lastFailure || lastFailure.retryable !== false)) {
      const extModel = env.FALLBACK_MODEL || "gpt-4o-mini";
      const ext = await callOpenAiCompatibleFallback({
        fetchImpl,
        apiKey: env.FALLBACK_API_KEY,
        baseUrl: env.FALLBACK_BASE_URL,
        model: extModel,
        normalized,
      });
      if (ext.ok) {
        return successEnvelope({
          data: ext.data,
          results: ext.results,
          requestId,
          provider: ext.provider,
          model: ext.model,
          degraded: true,
          latencyMs: nowImpl() - startedAt,
          cached: false,
        });
      }
      lastFailure = ext;
    }

    const fail = lastFailure || {
      status: 502,
      kind: "upstream",
      provider: "gemini",
      model: primaryModel,
      degraded: false,
      message: "Cloud repair failed.",
    };

    return errorEnvelope({
      status: fail.status,
      kind: fail.kind,
      message: fail.message,
      requestId,
      provider: fail.provider,
      model: fail.model,
      degraded: Boolean(fail.degraded),
      quota: fail.quota,
      retryAfterSec: fail.retryAfterSec,
      latencyMs: nowImpl() - startedAt,
    });
  };
}

async function writeCache(kv, ctx, key, result, ttlEnv) {
  if (!kv || typeof kv.put !== "function") return;
  // Never cache degraded or fallback-provider results.
  if (!result || result.degraded || result.provider === "openai-compatible") return;
  const ttl = parseIntEnv(ttlEnv, DEFAULT_CACHE_TTL_SECONDS);
  const payload = JSON.stringify({
    provider: result.provider,
    model: result.model,
    degraded: false,
    results: result.results,
    data: result.data,
  });
  const op = kv.put(key, payload, { expirationTtl: ttl }).catch(() => {});
  if (ctx && typeof ctx.waitUntil === "function") {
    ctx.waitUntil(op);
  } else {
    await op;
  }
}

const defaultHandler = createWorkerHandler();

export default {
  fetch(request, env, ctx) {
    return defaultHandler(request, env, ctx);
  },
};
