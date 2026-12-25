import { beforeEach, describe, expect, it } from "vitest";
import {
  DEFAULT_FALLBACK_MODEL,
  DEFAULT_PRIMARY_MODEL,
  createWorkerHandler,
  parseGoogleQuotaInfo,
  resetInMemoryState,
} from "./worker.js";

function createFakeKv() {
  const store = new Map();
  return {
    store,
    async get(key) {
      return store.has(key) ? store.get(key) : null;
    },
    async put(key, value) {
      store.set(key, String(value));
    },
  };
}

function makeRepairRequest(body, headers = {}) {
  return new Request("https://bunkmath-scanner.example.workers.dev/", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "CF-Connecting-IP": "203.0.113.10",
      "X-BunkMath-Client": "bunkmath-android",
      "X-BunkMath-Install-Id": "inst_abcd1234",
      ...headers,
    },
    body: JSON.stringify(body),
  });
}

function geminiOkResponse(resultsJson, finishReason = "STOP") {
  return new Response(
    JSON.stringify({
      candidates: [
        {
          finishReason,
          content: {
            parts: [{ text: typeof resultsJson === "string" ? resultsJson : JSON.stringify(resultsJson) }],
          },
        },
      ],
    }),
    { status: 200, headers: { "Content-Type": "application/json" } },
  );
}

const validRepairBody = {
  schemaVersion: 2,
  mode: "repair-cells",
  cells: [
    {
      cellRef: "Mon/col2",
      rawText: "CSN13400(L)) CSA CSNB2",
      dayOfWeek: 1,
      startTime: "10:00",
      endTime: "11:00",
    },
  ],
  vocabulary: {
    subjects: ["CSN13400 Data Structures"],
    sections: ["CSA"],
    instructors: ["IND"],
    rooms: ["CSNB2"],
  },
};

const validModelResults = {
  results: [
    {
      cellRef: "Mon/col2",
      rawText: "CSN13400(L)) CSA CSNB2",
      unparseable: false,
      slots: [
        {
          subjectCode: "CSN13400",
          subjectName: "Data Structures",
          componentType: "LECTURE",
          dayOfWeek: 1,
          startTime: "10:00",
          endTime: "11:00",
          room: "CSNB2",
          section: "CSA",
        },
      ],
    },
  ],
};

describe("BunkMath Worker v2", () => {
  beforeEach(() => {
    resetInMemoryState();
  });

  it("rejects legacy detect mode with 400 invalid", async () => {
    const handle = createWorkerHandler({
      fetchImpl: async () => {
        throw new Error("upstream must not be called");
      },
    });
    const res = await handle(makeRepairRequest({ mode: "detect", files: [] }), { GEMINI_API_KEY: "test-key" });
    expect(res.status).toBe(400);
    const json = await res.json();
    expect(json.ok).toBe(false);
    expect(json.error.kind).toBe("invalid");
    expect(json.meta.schemaVersion).toBe(2);
  });

  it("rejects PDF content-type, PDF crop mimeType, and PDF base64 magic bytes", async () => {
    const handle = createWorkerHandler({
      fetchImpl: async () => {
        throw new Error("upstream must not be called");
      },
    });

    const pdfContentType = await handle(
      new Request("https://bunkmath-scanner.example.workers.dev/", {
        method: "POST",
        headers: { "Content-Type": "application/pdf", "CF-Connecting-IP": "203.0.113.10" },
        body: "%PDF-1.7",
      }),
      { GEMINI_API_KEY: "test-key" },
    );
    expect(pdfContentType.status).toBe(400);
    expect((await pdfContentType.json()).error.kind).toBe("invalid");

    const pdfCropMime = await handle(
      makeRepairRequest({
        schemaVersion: 2,
        mode: "transcribe-crops",
        crops: [{ cellRef: "Mon/col1", mimeType: "application/pdf", base64Data: "iVBORw0KGgo=" }],
      }),
      { GEMINI_API_KEY: "test-key" },
    );
    expect(pdfCropMime.status).toBe(400);
    expect((await pdfCropMime.json()).error.kind).toBe("invalid");

    const pdfMagic = await handle(
      makeRepairRequest({
        schemaVersion: 2,
        mode: "transcribe-crops",
        crops: [{ cellRef: "Mon/col1", mimeType: "image/png", base64Data: "JVBERi0xLjcK" }],
      }),
      { GEMINI_API_KEY: "test-key" },
    );
    expect(pdfMagic.status).toBe(400);
    expect((await pdfMagic.json()).error.kind).toBe("invalid");
  });

  it("rejects obfuscated PDFs, data URLs, MIME mismatches, and truncated base64 without calling upstream", async () => {
    let upstreamCalls = 0;
    const handle = createWorkerHandler({
      fetchImpl: async () => {
        upstreamCalls++;
        return geminiOkResponse(validModelResults, "STOP");
      },
    });

    const pngBase64 = "iVBORw0KGgo=";
    const webpBase64 = Buffer.from("RIFF\x00\x00\x00\x00WEBP").toString("base64");
    const pdfBase64 = Buffer.from("%PDF-1.7\n1 0 obj").toString("base64");
    const jpegBase64 = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10, 0x4a, 0x46]).toString("base64");

    const invalidCases = [
      ["newline split PDF", "image/png", "J\nVBERi0xLjQKAAAA"],
      ["CRLF split PDF", "image/png", "JV\r\nBERi0xLjQKAAAA"],
      ["tab split PDF", "image/png", "J\tVBERi0xLjQKAAAA"],
      ["space split PDF", "image/png", "J VBERi0xLjQKAAAA"],
      ["leading whitespace PDF", "image/png", "  \n\tJVBERi0xLjQKAAAA"],
      ["data:application/pdf prefix", "image/png", `data:application/pdf;base64,${pdfBase64}`],
      ["data:image/png prefix", "image/png", `data:image/png;base64,${pngBase64}`],
      ["MIME/bytes mismatch PNG as WebP", "image/webp", pngBase64],
      ["MIME/bytes mismatch WebP as PNG", "image/png", webpBase64],
      ["truncated base64", "image/png", "iVBORw0KGgo"],
      ["PDF declared as image/png", "image/png", pdfBase64],
      ["JPEG bytes declared as image/png", "image/png", jpegBase64],
    ];

    for (const [label, mimeType, base64Data] of invalidCases) {
      resetInMemoryState();
      const res = await handle(
        makeRepairRequest({
          schemaVersion: 2,
          mode: "transcribe-crops",
          crops: [{ cellRef: "Mon/col1", mimeType, base64Data }],
        }),
        { GEMINI_API_KEY: "test-key" },
      );
      expect(res.status, label).toBe(400);
      expect((await res.json()).error.kind, label).toBe("invalid");
    }

    // Second crop item is also validated and blocks the entire request
    const secondCropBad = await handle(
      makeRepairRequest({
        schemaVersion: 2,
        mode: "transcribe-crops",
        crops: [
          { cellRef: "Mon/col1", mimeType: "image/png", base64Data: pngBase64 },
          { cellRef: "Mon/col2", mimeType: "image/png", base64Data: "J\nVBERi0xLjQKAAAA" },
        ],
      }),
      { GEMINI_API_KEY: "test-key" },
    );
    expect(secondCropBad.status).toBe(400);
    expect((await secondCropBad.json()).error.kind).toBe("invalid");
    expect(upstreamCalls).toBe(0);
  });

  it("forwards canonical re-encoded base64 for valid PNG and WebP crops with whitespace", async () => {
    const sentPayloads = [];
    const handle = createWorkerHandler({
      fetchImpl: async (_url, init) => {
        sentPayloads.push(JSON.parse(init.body));
        return geminiOkResponse(validModelResults, "STOP");
      },
    });

    const pngBase64 = "iVBORw0KGgo=";
    const webpBase64 = Buffer.from("RIFF\x00\x00\x00\x00WEBP").toString("base64");

    const res = await handle(
      makeRepairRequest({
        schemaVersion: 2,
        mode: "transcribe-crops",
        crops: [
          { cellRef: "Mon/col1", mimeType: "image/png", base64Data: " iVBO\r\nRw0K\tGgo= " },
          { cellRef: "Mon/col2", mimeType: "image/webp", base64Data: `${webpBase64.slice(0, 6)}\n${webpBase64.slice(6)}` },
        ],
      }),
      { GEMINI_API_KEY: "test-key" },
    );

    expect(res.status).toBe(200);
    expect(sentPayloads.length).toBe(1);
    const parts = sentPayloads[0].contents[0].parts;
    expect(parts[1].inlineData.data).toBe(pngBase64);
    expect(parts[2].inlineData.data).toBe(webpBase64);
    expect(parts[1].inlineData.data).not.toMatch(/\s/);
    expect(parts[2].inlineData.data).not.toMatch(/\s/);
  });

  it("passes API key exclusively in x-goog-api-key header (never in URL)", async () => {
    let seenUrl = "";
    let seenKeyHeader = "";
    const handle = createWorkerHandler({
      fetchImpl: async (url, init) => {
        seenUrl = String(url);
        seenKeyHeader = init.headers["x-goog-api-key"];
        return geminiOkResponse(validModelResults);
      },
    });

    const res = await handle(makeRepairRequest(validRepairBody), { GEMINI_API_KEY: "SECRET_KEY_123" });
    expect(res.status).toBe(200);
    expect(seenUrl).not.toContain("key=");
    expect(seenUrl).not.toContain("SECRET_KEY_123");
    expect(seenKeyHeader).toBe("SECRET_KEY_123");

    const json = await res.json();
    expect(json.ok).toBe(true);
    expect(json.meta.model).toBe(DEFAULT_PRIMARY_MODEL);
    expect(json.meta.degraded).toBe(false);
    expect(json.meta.cached).toBe(false);
    expect(json.meta.schemaVersion).toBe(2);
  });

  it("parses Google 429 daily vs minute quota accurately", async () => {
    const dailyBody = JSON.stringify({
      error: {
        code: 429,
        message: "Quota exceeded for quota metric 'GenerateContent requests per day'.",
        details: [
          {
            "@type": "type.googleapis.com/google.rpc.QuotaFailure",
            violations: [{ quotaId: "GenerateRequestsPerDayPerProjectPerModel-FreeTier" }],
          },
          {
            "@type": "type.googleapis.com/google.rpc.RetryInfo",
            retryDelay: "3600s",
          },
        ],
      },
    });
    const minuteBody = JSON.stringify({
      error: {
        code: 429,
        message: "Resource exhausted. Rate limit per minute exceeded.",
        details: [
          {
            "@type": "type.googleapis.com/google.rpc.QuotaFailure",
            violations: [{ quotaId: "GenerateRequestsPerMinutePerProjectPerModel-FreeTier" }],
          },
        ],
      },
    });

    expect(parseGoogleQuotaInfo(dailyBody, new Headers()).scope).toBe("day");
    expect(parseGoogleQuotaInfo(dailyBody, new Headers()).retryAfterSec).toBe(3600);
    expect(parseGoogleQuotaInfo(minuteBody, new Headers({ "Retry-After": "42" })).scope).toBe("minute");
    expect(parseGoogleQuotaInfo(minuteBody, new Headers({ "Retry-After": "42" })).retryAfterSec).toBe(42);

    const handleDay = createWorkerHandler({
      fetchImpl: async () => new Response(dailyBody, { status: 429 }),
    });
    const dayRes = await handleDay(makeRepairRequest(validRepairBody), { GEMINI_API_KEY: "test-key" });
    expect(dayRes.status).toBe(429);
    const dayJson = await dayRes.json();
    expect(dayJson.ok).toBe(false);
    expect(dayJson.error.kind).toBe("quota");
    expect(dayJson.error.quota.scope).toBe("day");
    expect(dayJson.error.message).toMatch(/tomorrow/i);
    expect(dayJson.error.message).not.toMatch(/wait a minute/i);

    resetInMemoryState();
    const handleMin = createWorkerHandler({
      fetchImpl: async () => new Response(minuteBody, { status: 429, headers: { "Retry-After": "28" } }),
    });
    const minRes = await handleMin(makeRepairRequest(validRepairBody), { GEMINI_API_KEY: "test-key" });
    expect(minRes.status).toBe(429);
    const minJson = await minRes.json();
    expect(minJson.error.kind).toBe("quota");
    expect(minJson.error.quota.scope).toBe("minute");
    expect(minJson.error.retryAfterSec).toBe(28);
  });

  it("returns busy (503) when both primary and fallback are overloaded", async () => {
    const handle = createWorkerHandler({
      fetchImpl: async () =>
        new Response(JSON.stringify({ error: { message: "Overloaded" } }), {
          status: 503,
          headers: { "Retry-After": "12" },
        }),
    });

    const res = await handle(makeRepairRequest(validRepairBody), { GEMINI_API_KEY: "test-key" });
    expect(res.status).toBe(503);
    const json = await res.json();
    expect(json.ok).toBe(false);
    expect(json.error.kind).toBe("busy");
    expect(json.error.retryAfterSec).toBe(12);
    expect(json.meta.degraded).toBe(true);
  });

  it("rejects truncated MAX_TOKENS and non-JSON responses instead of returning 200 raw text", async () => {
    const handleTrunc = createWorkerHandler({
      fetchImpl: async () => geminiOkResponse('{"results":[{"cellRef":"Mon/col2"', "MAX_TOKENS"),
    });
    const truncRes = await handleTrunc(makeRepairRequest(validRepairBody), { GEMINI_API_KEY: "test-key" });
    expect(truncRes.status).toBe(502);
    const truncJson = await truncRes.json();
    expect(truncJson.ok).toBe(false);
    expect(truncJson.error.kind).toBe("upstream");
    expect(truncJson.error.message).toMatch(/MAX_TOKENS/);

    resetInMemoryState();
    const handleRawText = createWorkerHandler({
      fetchImpl: async () => geminiOkResponse("Sorry, I cannot read this table.", "STOP"),
    });
    const rawRes = await handleRawText(makeRepairRequest(validRepairBody), { GEMINI_API_KEY: "test-key" });
    expect(rawRes.status).toBe(502);
    const rawJson = await rawRes.json();
    expect(rawJson.ok).toBe(false);
    expect(rawJson.error.kind).toBe("upstream");
  });

  it("rejects schema-violating model output with invalid componentType", async () => {
    const badResults = {
      results: [
        {
          cellRef: "Mon/col2",
          rawText: "CSN13400(X)",
          slots: [{ subjectName: "Data Structures", componentType: "SEMINAR" }],
        },
      ],
    };
    const handle = createWorkerHandler({
      fetchImpl: async () => geminiOkResponse(badResults, "STOP"),
    });
    const res = await handle(makeRepairRequest(validRepairBody), { GEMINI_API_KEY: "test-key" });
    expect(res.status).toBe(502);
    const json = await res.json();
    expect(json.ok).toBe(false);
    expect(json.error.kind).toBe("upstream");
    expect(json.error.message).toMatch(/Schema validation failed/i);
  });

  it("falls back from flash to flash-lite and explicitly sets meta.degraded = true", async () => {
    const modelsCalled = [];
    const handle = createWorkerHandler({
      fetchImpl: async (url) => {
        const u = String(url);
        modelsCalled.push(u);
        if (u.includes(DEFAULT_PRIMARY_MODEL)) {
          return new Response(JSON.stringify({ error: { message: "Model overloaded" } }), { status: 503 });
        }
        return geminiOkResponse(validModelResults, "STOP");
      },
    });

    const res = await handle(makeRepairRequest(validRepairBody), { GEMINI_API_KEY: "test-key" });
    expect(res.status).toBe(200);
    const json = await res.json();
    expect(json.ok).toBe(true);
    expect(json.meta.model).toBe(DEFAULT_FALLBACK_MODEL);
    expect(json.meta.degraded).toBe(true);
    expect(modelsCalled.length).toBe(2);
    expect(modelsCalled[0]).toContain(DEFAULT_PRIMARY_MODEL);
    expect(modelsCalled[1]).toContain(DEFAULT_FALLBACK_MODEL);
  });

  it("serves identical requests from Workers KV cache with meta.cached = true", async () => {
    let upstreamCalls = 0;
    const kv = createFakeKv();
    const handle = createWorkerHandler({
      fetchImpl: async () => {
        upstreamCalls++;
        return geminiOkResponse(validModelResults, "STOP");
      },
    });

    const env = { GEMINI_API_KEY: "test-key", BUNKMATH_CACHE: kv };
    const first = await handle(makeRepairRequest(validRepairBody), env);
    expect(first.status).toBe(200);
    expect((await first.json()).meta.cached).toBe(false);

    const second = await handle(makeRepairRequest(validRepairBody), env);
    expect(second.status).toBe(200);
    const secondJson = await second.json();
    expect(secondJson.meta.cached).toBe(true);
    expect(secondJson.data.results).toEqual(validModelResults.results.map((r) => ({ ...r })));
    expect(upstreamCalls).toBe(1);
  });

  it("never caches degraded fallback-model or fallback-provider responses in KV", async () => {
    let upstreamCalls = 0;
    const kv = createFakeKv();
    const handle = createWorkerHandler({
      fetchImpl: async (url) => {
        upstreamCalls++;
        const u = String(url);
        if (u.includes(DEFAULT_PRIMARY_MODEL)) {
          return new Response(JSON.stringify({ error: { message: "Overloaded" } }), { status: 503 });
        }
        if (u.includes(DEFAULT_FALLBACK_MODEL)) {
          return geminiOkResponse(validModelResults, "STOP");
        }
        return new Response(
          JSON.stringify({
            choices: [{ finish_reason: "stop", message: { content: JSON.stringify(validModelResults) } }],
          }),
          { status: 200, headers: { "Content-Type": "application/json" } },
        );
      },
    });

    const env = { GEMINI_API_KEY: "test-key", BUNKMATH_CACHE: kv };
    const r1 = await handle(makeRepairRequest(validRepairBody), env);
    expect(r1.status).toBe(200);
    const j1 = await r1.json();
    expect(j1.meta.degraded).toBe(true);
    expect(j1.meta.cached).toBe(false);
    expect(upstreamCalls).toBe(2);

    const r2 = await handle(makeRepairRequest(validRepairBody), env);
    expect(r2.status).toBe(200);
    const j2 = await r2.json();
    expect(j2.meta.degraded).toBe(true);
    expect(j2.meta.cached).toBe(false);
    expect(upstreamCalls).toBe(4);

    // Fallback provider (OpenAI-compatible) is also never cached
    resetInMemoryState();
    upstreamCalls = 0;
    const extEnv = {
      FALLBACK_API_KEY: "ext-key",
      FALLBACK_BASE_URL: "https://fallback.example/v1",
      FALLBACK_MODEL: "fallback-mini",
      BUNKMATH_CACHE: kv,
    };
    const e1 = await handle(makeRepairRequest(validRepairBody), extEnv);
    expect(e1.status).toBe(200);
    expect((await e1.json()).meta.cached).toBe(false);
    const e2 = await handle(makeRepairRequest(validRepairBody), extEnv);
    expect(e2.status).toBe(200);
    expect((await e2.json()).meta.cached).toBe(false);
    expect(upstreamCalls).toBe(2);
  });

  it("rate-limits spoofed-header floods and rotating install IDs per IP", async () => {
    const handle = createWorkerHandler({
      fetchImpl: async () => geminiOkResponse(validModelResults, "STOP"),
    });
    const env = {
      GEMINI_API_KEY: "test-key",
      RATE_LIMIT_IP_PER_MIN: "2",
      RATE_LIMIT_INSTALL_PER_MIN: "10",
    };

    // Malformed install ID returns 400 invalid (429 is reserved for real rate limits)
    const badHeader = await handle(
      makeRepairRequest(validRepairBody, { "X-BunkMath-Install-Id": "spoofed!@#" }),
      env,
    );
    expect(badHeader.status).toBe(400);
    expect((await badHeader.json()).error.kind).toBe("invalid");

    // Multi-IP spoofed header returns 400 invalid
    const multiIp = await handle(
      makeRepairRequest(validRepairBody, { "CF-Connecting-IP": "1.2.3.4, 5.6.7.8" }),
      env,
    );
    expect(multiIp.status).toBe(400);
    expect((await multiIp.json()).error.kind).toBe("invalid");

    // Rotating install IDs from the same IP still hit the per-IP limit (2/min)
    const r1 = await handle(makeRepairRequest(validRepairBody, { "X-BunkMath-Install-Id": "inst_rotate_01" }), env);
    const r2 = await handle(makeRepairRequest(validRepairBody, { "X-BunkMath-Install-Id": "inst_rotate_02" }), env);
    const r3 = await handle(makeRepairRequest(validRepairBody, { "X-BunkMath-Install-Id": "inst_rotate_03" }), env);
    expect(r1.status).toBe(200);
    expect(r2.status).toBe(200);
    expect(r3.status).toBe(429);
    const r3Json = await r3.json();
    expect(r3Json.error.kind).toBe("rate_limited");
    expect(r3Json.error.retryAfterSec).toBeGreaterThan(0);
  });

  it("enforces APP_CLIENT_SECRET with 401 unauthorized before KV counters and body parsing", async () => {
    let upstreamCalls = 0;
    let kvOps = 0;
    const kv = {
      store: new Map(),
      async get(k) {
        kvOps++;
        return this.store.get(k) ?? null;
      },
      async put(k, v) {
        kvOps++;
        this.store.set(k, v);
      },
    };
    const handle = createWorkerHandler({
      fetchImpl: async () => {
        upstreamCalls++;
        return geminiOkResponse(validModelResults, "STOP");
      },
    });
    const envWithSecret = {
      GEMINI_API_KEY: "test-key",
      APP_CLIENT_SECRET: "secret-token-xyz",
      BUNKMATH_CACHE: kv,
    };

    // Missing token -> 401 unauthorized, no KV touch, no upstream call, malformed body not parsed
    const missing = await handle(
      new Request("https://bunkmath-scanner.example.workers.dev/", {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          "CF-Connecting-IP": "203.0.113.10",
          "X-BunkMath-Client": "bunkmath-android",
          "X-BunkMath-Install-Id": "inst_abcd1234",
        },
        body: "{not-json",
      }),
      envWithSecret,
    );
    expect(missing.status).toBe(401);
    expect((await missing.json()).error.kind).toBe("unauthorized");
    expect(kvOps).toBe(0);
    expect(upstreamCalls).toBe(0);

    // Wrong token -> 401 unauthorized, no KV touch
    const wrong = await handle(
      makeRepairRequest(validRepairBody, { "X-BunkMath-App-Token": "wrong-token" }),
      envWithSecret,
    );
    expect(wrong.status).toBe(401);
    expect((await wrong.json()).error.kind).toBe("unauthorized");
    expect(kvOps).toBe(0);
    expect(upstreamCalls).toBe(0);

    // Correct token -> 200
    const ok = await handle(
      makeRepairRequest(validRepairBody, { "X-BunkMath-App-Token": "secret-token-xyz" }),
      envWithSecret,
    );
    expect(ok.status).toBe(200);
    expect(upstreamCalls).toBe(1);

    // Unset secret -> gate disabled (200 without token)
    const noSecret = await handle(makeRepairRequest(validRepairBody), { GEMINI_API_KEY: "test-key" });
    expect(noSecret.status).toBe(200);
  });

  it("enforces global daily circuit breaker", async () => {
    const handle = createWorkerHandler({
      fetchImpl: async () => geminiOkResponse(validModelResults, "STOP"),
    });
    const env = {
      GEMINI_API_KEY: "test-key",
      DAILY_CIRCUIT_BREAKER_LIMIT: "1",
      RATE_LIMIT_IP_PER_MIN: "50",
      RATE_LIMIT_INSTALL_PER_MIN: "50",
    };

    const first = await handle(makeRepairRequest(validRepairBody), env);
    expect(first.status).toBe(200);

    const second = await handle(makeRepairRequest(validRepairBody), env);
    expect(second.status).toBe(429);
    const json = await second.json();
    expect(json.error.kind).toBe("quota");
    expect(json.error.quota.scope).toBe("day");
  });

  it("rejects oversized 3 MB bodies with HTTP 413 before JSON parsing (Content-Length and streaming)", async () => {
    let upstreamCalls = 0;
    const handle = createWorkerHandler({
      fetchImpl: async () => {
        upstreamCalls++;
        return geminiOkResponse(validModelResults, "STOP");
      },
    });
    const env = { GEMINI_API_KEY: "test-key" };

    // 1. Content-Length precheck on 3 MB body
    const threeMbPayload = JSON.stringify({
      ...validRepairBody,
      padding: "x".repeat(3 * 1024 * 1024),
    });
    const declaredRes = await handle(
      new Request("https://bunkmath-scanner.example.workers.dev/", {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          "Content-Length": String(Buffer.byteLength(threeMbPayload, "utf8")),
          "CF-Connecting-IP": "203.0.113.10",
          "X-BunkMath-Client": "bunkmath-android",
          "X-BunkMath-Install-Id": "inst_abcd1234",
        },
        body: threeMbPayload,
      }),
      env,
    );
    expect(declaredRes.status).toBe(413);
    const declaredJson = await declaredRes.json();
    expect(declaredJson.ok).toBe(false);
    expect(declaredJson.error.kind).toBe("invalid");
    expect(declaredJson.meta.schemaVersion).toBe(2);

    // 2. Streaming body without Content-Length header cancels reader once cap is exceeded
    let cancelled = false;
    const chunkSize = 256 * 1024;
    let chunksSent = 0;
    const stream = new ReadableStream({
      pull(controller) {
        if (chunksSent >= 12) {
          controller.close();
          return;
        }
        chunksSent++;
        controller.enqueue(new Uint8Array(chunkSize).fill(0x20));
      },
      cancel() {
        cancelled = true;
      },
    });
    const streamRes = await handle(
      new Request("https://bunkmath-scanner.example.workers.dev/", {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          "CF-Connecting-IP": "203.0.113.10",
          "X-BunkMath-Client": "bunkmath-android",
          "X-BunkMath-Install-Id": "inst_abcd1234",
        },
        body: stream,
        duplex: "half",
      }),
      env,
    );
    expect(streamRes.status).toBe(413);
    expect((await streamRes.json()).ok).toBe(false);
    expect(cancelled).toBe(true);
    expect(upstreamCalls).toBe(0);
  });

  it("parse-timetable-image accepts valid PNG, forwards x-goog-api-key header, and caches non-degraded result", async () => {
    const kv = createFakeKv();
    const seenUrls = [];
    const seenKeys = [];
    const pngBase64 = "iVBORw0KGgo=";
    const validFullData = {
      title: "Section CSA — Weekly Timetable",
      columns: [
        { startMinutes: 480, endMinutes: 540, isLunch: false },
        { startMinutes: 540, endMinutes: 600, isLunch: false },
        { startMinutes: 720, endMinutes: 840, isLunch: true },
        { startMinutes: 840, endMinutes: 900, isLunch: false },
      ],
      subjects: [
        { name: "Automata Theory", shortName: "AT" },
        { name: "Computer Architecture", shortName: "CA" },
      ],
      faculty: [
        { key: "RAN", fullName: "Dr. Ranvijay" },
      ],
      slots: [
        {
          dayOfWeek: 1,
          startMinutes: 540,
          endMinutes: 600,
          subjectName: "Automata Theory",
          componentType: "LECTURE",
          room: "GS6",
          instructor: "Dr. Ranvijay",
          rawText: "Automata Theory\nRoom: GS6\nProf. RAN",
          confidenceHint: "HIGH",
        },
      ],
    };

    let calls = 0;
    const handle = createWorkerHandler({
      fetchImpl: async (url, init) => {
        calls++;
        seenUrls.push(String(url));
        seenKeys.push(init?.headers?.["x-goog-api-key"]);
        return geminiOkResponse(validFullData, "STOP");
      },
    });
    const env = { GEMINI_API_KEY: "secret-vision-key", BUNKMATH_CACHE: kv };
    const reqBody = {
      schemaVersion: 2,
      mode: "parse-timetable-image",
      images: [{ mimeType: "image/png", base64Data: pngBase64 }],
    };

    const res1 = await handle(makeRepairRequest(reqBody), env);
    expect(res1.status).toBe(200);
    const json1 = await res1.json();
    expect(json1.ok).toBe(true);
    expect(json1.meta.degraded).toBe(false);
    expect(json1.meta.cached).toBe(false);
    expect(json1.meta.model).toBe(DEFAULT_PRIMARY_MODEL);
    expect(json1.data.title).toBe("Section CSA — Weekly Timetable");
    expect(json1.data.slots).toHaveLength(1);
    expect(seenUrls[0]).not.toContain("secret-vision-key");
    expect(seenKeys[0]).toBe("secret-vision-key");

    const res2 = await handle(makeRepairRequest(reqBody), env);
    expect(res2.status).toBe(200);
    const json2 = await res2.json();
    expect(json2.ok).toBe(true);
    expect(json2.meta.cached).toBe(true);
    expect(json2.data.slots).toHaveLength(1);
    expect(calls).toBe(1);
  });

  it("parse-timetable-image rejects PDFs, data URLs, JPEG, and >2 images with 400", async () => {
    let calls = 0;
    const handle = createWorkerHandler({
      fetchImpl: async () => {
        calls++;
        return geminiOkResponse({}, "STOP");
      },
    });
    const pngBase64 = "iVBORw0KGgo=";
    const pdfBase64 = Buffer.from("%PDF-1.7\n").toString("base64");
    const jpegBase64 = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10, 0x4a, 0x46]).toString("base64");

    const badPayloads = [
      { schemaVersion: 2, mode: "parse-timetable-image", images: [{ mimeType: "application/pdf", base64Data: pdfBase64 }] },
      { schemaVersion: 2, mode: "parse-timetable-image", images: [{ mimeType: "image/png", base64Data: pdfBase64 }] },
      { schemaVersion: 2, mode: "parse-timetable-image", images: [{ mimeType: "image/png", base64Data: `data:image/png;base64,${pngBase64}` }] },
      { schemaVersion: 2, mode: "parse-timetable-image", images: [{ mimeType: "image/png", base64Data: jpegBase64 }] },
      {
        schemaVersion: 2,
        mode: "parse-timetable-image",
        images: [
          { mimeType: "image/png", base64Data: pngBase64 },
          { mimeType: "image/png", base64Data: pngBase64 },
          { mimeType: "image/png", base64Data: pngBase64 },
        ],
      },
    ];

    for (const body of badPayloads) {
      resetInMemoryState();
      const res = await handle(makeRepairRequest(body), { GEMINI_API_KEY: "test-key" });
      expect(res.status).toBe(400);
      expect((await res.json()).error.kind).toBe("invalid");
    }
    expect(calls).toBe(0);
  });

  it("parse-timetable-image rejects MAX_TOKENS truncated output", async () => {
    const handle = createWorkerHandler({
      fetchImpl: async () => geminiOkResponse('{"title":"CSA","columns":[]', "MAX_TOKENS"),
    });
    const res = await handle(
      makeRepairRequest({
        schemaVersion: 2,
        mode: "parse-timetable-image",
        images: [{ mimeType: "image/png", base64Data: "iVBORw0KGgo=" }],
      }),
      { GEMINI_API_KEY: "test-key" },
    );
    expect(res.status).toBe(502);
    const json = await res.json();
    expect(json.ok).toBe(false);
    expect(json.error.kind).toBe("upstream");
  });

  it("parse-timetable-image never caches degraded flash-lite fallback responses", async () => {
    const kv = createFakeKv();
    let calls = 0;
    const validFullData = {
      title: "CSD",
      columns: [{ startMinutes: 480, endMinutes: 540, isLunch: false }],
      subjects: [{ name: "OOP" }],
      faculty: [],
      slots: [],
    };
    const handle = createWorkerHandler({
      fetchImpl: async (url) => {
        calls++;
        if (String(url).includes(DEFAULT_PRIMARY_MODEL)) {
          return new Response(JSON.stringify({ error: { message: "Overloaded" } }), { status: 503 });
        }
        return geminiOkResponse(validFullData, "STOP");
      },
    });
    const env = { GEMINI_API_KEY: "test-key", BUNKMATH_CACHE: kv };
    const req = makeRepairRequest({
      schemaVersion: 2,
      mode: "parse-timetable-image",
      images: [{ mimeType: "image/png", base64Data: "iVBORw0KGgo=" }],
    });

    const res = await handle(req, env);
    expect(res.status).toBe(200);
    const json = await res.json();
    expect(json.meta.degraded).toBe(true);
    expect(json.meta.model).toBe(DEFAULT_FALLBACK_MODEL);
    expect(json.meta.cached).toBe(false);
    expect(calls).toBe(2);
    // Only rate-limit / daily CB keys should exist — zero cached response entries.
    const cacheKeys = [...kv.store.keys()].filter((k) => k.startsWith("bunkmath:v2:parse-timetable-image:"));
    expect(cacheKeys).toHaveLength(0);
  });

  it("parse-timetable-image rejects invalid dayOfWeek and inverted time ranges from model", async () => {
    const badOutputs = [
      {
        title: "Bad Day",
        columns: [],
        subjects: [],
        faculty: [],
        slots: [{ dayOfWeek: 8, startMinutes: 480, endMinutes: 540, subjectName: "Math", componentType: "LECTURE", rawText: "Math", confidenceHint: "HIGH" }],
      },
      {
        title: "Bad Time",
        columns: [],
        subjects: [],
        faculty: [],
        slots: [{ dayOfWeek: 1, startMinutes: 600, endMinutes: 540, subjectName: "Math", componentType: "LECTURE", rawText: "Math", confidenceHint: "HIGH" }],
      },
    ];
    for (const bad of badOutputs) {
      resetInMemoryState();
      const handle = createWorkerHandler({
        fetchImpl: async () => geminiOkResponse(bad, "STOP"),
      });
      const res = await handle(
        makeRepairRequest({
          schemaVersion: 2,
          mode: "parse-timetable-image",
          images: [{ mimeType: "image/png", base64Data: "iVBORw0KGgo=" }],
        }),
        { GEMINI_API_KEY: "test-key" },
      );
      expect(res.status).toBe(502);
      const json = await res.json();
      expect(json.ok).toBe(false);
      expect(json.error.kind).toBe("upstream");
    }
  });

  it("degrades gracefully when kv.put throws during rate-limit and daily-cap checks", async () => {
    const failingKv = {
      async get() {
        return null;
      },
      async put() {
        throw new Error("KV write quota exceeded");
      },
    };
    const handle = createWorkerHandler({
      fetchImpl: async () => geminiOkResponse(validModelResults, "STOP"),
    });

    const res = await handle(makeRepairRequest(validRepairBody), {
      GEMINI_API_KEY: "test-key",
      BUNKMATH_CACHE: failingKv,
    });
    expect(res.status).toBe(200);
    const json = await res.json();
    expect(json.ok).toBe(true);
  });

  it("enforces in-memory rate limit on later requests when kv.put always throws", async () => {
    const failingKv = {
      async get() {
        return null;
      },
      async put() {
        throw new Error("KV write quota exceeded");
      },
    };
    const handle = createWorkerHandler({
      fetchImpl: async () => geminiOkResponse(validModelResults, "STOP"),
    });
    const env = {
      GEMINI_API_KEY: "test-key",
      BUNKMATH_CACHE: failingKv,
      RATE_LIMIT_IP_PER_MIN: "2",
      RATE_LIMIT_INSTALL_PER_MIN: "2",
    };

    const res1 = await handle(makeRepairRequest(validRepairBody), env);
    expect(res1.status).toBe(200);

    const res2 = await handle(makeRepairRequest(validRepairBody), env);
    expect(res2.status).toBe(200);

    const res3 = await handle(makeRepairRequest(validRepairBody), env);
    expect(res3.status).toBe(429);
    const json3 = await res3.json();
    expect(json3.ok).toBe(false);
    expect(json3.error.kind).toBe("rate_limited");
  });

  it("degrades safely to in-memory limits when KV binding is missing", async () => {
    const handle = createWorkerHandler({
      fetchImpl: async () => geminiOkResponse(validModelResults, "STOP"),
    });

    const res1 = await handle(makeRepairRequest(validRepairBody), {
      GEMINI_API_KEY: "test-key",
      RATE_LIMIT_IP_PER_MIN: "1",
      RATE_LIMIT_INSTALL_PER_MIN: "1",
    });
    expect(res1.status).toBe(200);

    const res2 = await handle(makeRepairRequest(validRepairBody), {
      GEMINI_API_KEY: "test-key",
      RATE_LIMIT_IP_PER_MIN: "1",
      RATE_LIMIT_INSTALL_PER_MIN: "1",
    });
    expect(res2.status).toBe(429);
    const json2 = await res2.json();
    expect(json2.ok).toBe(false);
    expect(json2.error.kind).toBe("rate_limited");
  });
});
