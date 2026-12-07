import assert from "node:assert/strict";
import { afterEach, describe, test } from "node:test";

import {
  applyRemoteConfigPayload,
  readCachedRemoteConfig,
  resetRemoteConfigCacheForTests,
} from "../src/runtime/remoteConfigCache";
import {
  refreshRemoteConfig,
  resetRemoteConfigFetchForTests,
  withCacheBusting,
} from "../src/runtime/remoteConfigFetch";

const payload = {
  version: 2,
  updatedAt: "2026-11-10T00:00:00.000Z",
  experiments: {
    promo: {
      status: "running",
      enabled: true,
      rolloutPercent: 100,
      variants: ["A", "B"],
      winner: null,
    },
  },
  flags: {},
};

const answer = (status: number) =>
  (async () => new Response(JSON.stringify({}), { status })) as unknown as typeof fetch;

describe("refreshRemoteConfig", () => {
  afterEach(() => {
    resetRemoteConfigCacheForTests();
    resetRemoteConfigFetchForTests();
  });

  for (const status of [401, 403, 404]) {
    test(`a ${status} drops the cached config`, async () => {
      applyRemoteConfigPayload(payload as never);
      const result = await refreshRemoteConfig({ fetchImpl: answer(status) });

      assert.equal(result.changed, true);
      assert.equal(readCachedRemoteConfig(), null);
    });
  }

  test("a 500 keeps the cached config", async () => {
    applyRemoteConfigPayload(payload as never);
    const result = await refreshRemoteConfig({ fetchImpl: answer(500) });

    assert.equal(result.changed, false);
    assert.equal(readCachedRemoteConfig()?.version, 2);
  });
});

describe("the HTTP cache", () => {
  afterEach(() => {
    resetRemoteConfigCacheForTests();
    resetRemoteConfigFetchForTests();
  });

  const recordUrls = (urls: string[]) =>
    (async (input: RequestInfo | URL) => {
      urls.push(String(input));
      return new Response(JSON.stringify(payload), { status: 200 });
    }) as unknown as typeof fetch;

  test('"no-cache" asks for a URL no earlier response was stored under', async () => {
    const urls: string[] = [];
    const url = "https://example.test/api/experiments/remote-config";
    await refreshRemoteConfig({ url, cache: "no-cache", fetchImpl: recordUrls(urls) });
    await new Promise((resolve) => setTimeout(resolve, 2));
    await refreshRemoteConfig({ url, cache: "no-cache", fetchImpl: recordUrls(urls) });

    assert.equal(urls.length, 2);
    for (const requested of urls)
      assert.match(requested, /^https:\/\/example\.test\/api\/experiments\/remote-config\?_=\d+$/);
    assert.notEqual(urls[0], urls[1]);
  });

  test('"default" and no option keep the URL, so the HTTP cache can answer', async () => {
    const urls: string[] = [];
    const url = "https://example.test/api/experiments/remote-config";
    await refreshRemoteConfig({ url, cache: "default", fetchImpl: recordUrls(urls) });
    await refreshRemoteConfig({ url, fetchImpl: recordUrls(urls) });

    assert.deepEqual(urls, [url, url]);
  });

  test("the parameter joins a query and replaces an earlier one", () => {
    assert.equal(withCacheBusting("https://x.test/c", 5), "https://x.test/c?_=5");
    assert.equal(withCacheBusting("https://x.test/c?a=1", 5), "https://x.test/c?a=1&_=5");
    assert.equal(withCacheBusting("https://x.test/c?_=1&a=1", 5), "https://x.test/c?_=5&a=1");
    assert.equal(withCacheBusting("https://x.test/c?a=1&_=1", 5), "https://x.test/c?a=1&_=5");
  });
});
