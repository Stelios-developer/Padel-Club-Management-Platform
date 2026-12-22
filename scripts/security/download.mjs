import { setTimeout as delay } from "node:timers/promises";

// Shared CI addresses are briefly rate-limited; every other failure stays immediate.
const transientStatuses = new Set([429, 502, 503, 504]);
const pausesSeconds = [10, 20, 40, 60];

export async function download(url, { request = fetch, pause = delay } = {}) {
  for (let attempt = 0; ; attempt++) {
    const response = await request(url, {
      signal: AbortSignal.timeout(180_000),
    });
    if (response.ok) return Buffer.from(await response.arrayBuffer());
    await response.body?.cancel();
    if (
      !transientStatuses.has(response.status) ||
      attempt === pausesSeconds.length
    )
      throw new Error(`Download failed: HTTP ${response.status}`);
    const requested = Number(response.headers.get("retry-after"));
    const seconds = Math.min(
      60,
      Math.max(pausesSeconds[attempt], requested || 0),
    );
    console.log(
      `Download returned HTTP ${response.status}; retrying in ${seconds} seconds`,
    );
    await pause(seconds * 1000);
  }
}
