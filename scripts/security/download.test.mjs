import { test } from "node:test";
import assert from "node:assert/strict";
import { download } from "./download.mjs";

function server(...replies) {
  const pauses = [];
  let requests = 0;
  return {
    pauses,
    requests: () => requests,
    options: {
      request: async () => {
        const [status, headers] =
          replies[Math.min(requests++, replies.length - 1)];
        return new Response(status === 200 ? "archive" : "busy", {
          status,
          headers,
        });
      },
      pause: async (milliseconds) => pauses.push(milliseconds),
    },
  };
}

test("a rate-limited download waits and then returns the archive", async () => {
  const busy = server([429], [503], [200]);
  assert.equal(
    (await download("https://example.test/tool.zip", busy.options)).toString(),
    "archive",
  );
  assert.deepEqual(busy.pauses, [10_000, 20_000]);
});

test("the publisher's requested pause is respected but bounded", async () => {
  const busy = server(
    [429, { "retry-after": "30" }],
    [429, { "retry-after": "3600" }],
    [429, { "retry-after": "Wed, 21 Oct 2026 07:28:00 GMT" }],
    [200],
  );
  await download("https://example.test/tool.zip", busy.options);
  assert.deepEqual(busy.pauses, [30_000, 60_000, 40_000]);
});

test("a persistent limit still fails after a bounded number of attempts", async () => {
  const busy = server([429]);
  await assert.rejects(
    download("https://example.test/tool.zip", busy.options),
    /HTTP 429/,
  );
  assert.equal(busy.requests(), 5);
});

test("missing or forbidden files fail without a retry", async () => {
  for (const status of [403, 404, 500]) {
    const broken = server([status]);
    await assert.rejects(
      download("https://example.test/tool.zip", broken.options),
      new RegExp(`HTTP ${status}`),
    );
    assert.equal(broken.requests(), 1);
  }
});
