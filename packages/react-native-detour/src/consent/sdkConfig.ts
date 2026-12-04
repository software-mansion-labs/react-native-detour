import type { DetourStorage } from "../links/types";
import { StorageKeys } from "../links/utils/storage";
import { fetchWithETag } from "../net/fetchWithETag";
import type { DetourRequestConfig } from "../net/types";
import { DetourPurpose } from "./purposes";
import type { ConsentGateDefault, SdkConfig } from "./types";

// The only gate values written in the SDK, used when the first fetch failed and nothing is cached.
// Until that fetch ends every gate is closed; every other value comes from the server.
export const FALLBACK_SDK_CONFIG: SdkConfig = {
  schemaVersion: 1,
  consentGateDefaults: { [DetourPurpose.analytics]: "open" },
};

export const isFeatureOn = (config: SdkConfig, flag: string) =>
  config.featureFlags?.[flag] === true;

/** A purpose the config does not list waits for consent. */
export const gateDefault = (config: SdkConfig, purpose: string): ConsentGateDefault =>
  config.consentGateDefaults[purpose] ?? "closed";

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === "object" && value !== null && !Array.isArray(value);

/** null for a body in another shape, so an unexpected response never replaces a good config. */
export const parseSdkConfig = (body: unknown): SdkConfig | null => {
  if (
    !isRecord(body) ||
    typeof body.schema_version !== "number" ||
    !isRecord(body.consent_gate_default)
  ) {
    return null;
  }
  const consentGateDefaults = Object.fromEntries(
    Object.entries(body.consent_gate_default).filter(
      (entry): entry is [string, ConsentGateDefault] =>
        entry[1] === "open" || entry[1] === "closed",
    ),
  );
  const featureFlags = isRecord(body.feature_flags)
    ? Object.fromEntries(
        Object.entries(body.feature_flags).filter(
          (entry): entry is [string, boolean] => typeof entry[1] === "boolean",
        ),
      )
    : {};
  return { schemaVersion: body.schema_version, consentGateDefaults, featureFlags };
};

type Cached = { appID: string; etag: string | null; body: unknown };

let storage: DetourStorage | null = null;
let appID: string | null = null;
let cached: Cached | null = null;
let current: SdkConfig = FALLBACK_SDK_CONFIG;
let loading: Promise<void> | null = null;
let hasFetchEnded = false;
let markConfigKnown = () => {};
const configKnown = new Promise<void>((resolve) => {
  markConfigKnown = resolve;
});

const readCache = async () => {
  if (!storage) return;
  try {
    const raw = await storage.getItem(StorageKeys.SDK_CONFIG_KEY);
    const saved = raw ? (JSON.parse(raw) as Cached) : null;
    // A cache from another app ID is ignored.
    const config = saved?.appID === appID ? parseSdkConfig(saved.body) : null;
    if (saved && config) {
      cached = saved;
      current = config;
    }
  } catch (error) {
    console.warn(
      "🔗[Detour:CONFIG] Failed to read the cached sdk config; using the fallback:",
      error,
    );
  }
};

export const configureSdkConfig = (userStorage: DetourStorage, userAppID: string) => {
  if (storage === userStorage && appID === userAppID) return;
  storage = userStorage;
  appID = userAppID;
  cached = null;
  current = FALLBACK_SDK_CONFIG;
  loading = readCache();
};

/** False on a first launch until the first `sdk/config` fetch ends. */
export const isSdkConfigKnown = () => cached !== null || hasFetchEnded;

/**
 * Resolves once the config is known: at once with a cached one, else when the first fetch ends.
 * With the SDK off the first launch does not fetch, so it does not resolve: wait on it only with
 * a time limit.
 */
export const whenSdkConfigKnown = async () => {
  await loading;
  if (!isSdkConfigKnown()) await configKnown;
};

// On a first launch nothing is cached, and the fallback opens analytics. Until the first fetch
// ends, every gate is closed instead, so an app the server keeps closed sends nothing before consent.
const UNTIL_FIRST_FETCH: SdkConfig = { ...FALLBACK_SDK_CONFIG, consentGateDefaults: {} };

/** The config a request is decided by now. Read it only after `getSdkConfig` loaded the cache. */
export const currentSdkConfig = (): SdkConfig => (isSdkConfigKnown() ? current : UNTIL_FIRST_FETCH);

/** Waits for the cached config on first use, so no request is decided by the fallback by mistake. */
export const getSdkConfig = async (): Promise<SdkConfig> => {
  await loading;
  return currentSdkConfig();
};

/** The config as loaded so far: the fallback until the cache is read. */
export const latestSdkConfig = () => current;

/** Applies a fetched body; returns true when the config changed. */
export const applySdkConfig = async (body: unknown, etag: string | null): Promise<boolean> => {
  await loading;
  const config = parseSdkConfig(body);
  if (!config || appID === null) return false;

  // In place before the save, so no request is decided by the fallback while it runs.
  const changed = JSON.stringify(config) !== JSON.stringify(current);
  current = config;
  cached = { appID, etag, body };
  markConfigKnown();
  try {
    await storage?.setItem(StorageKeys.SDK_CONFIG_KEY, JSON.stringify(cached));
  } catch (error) {
    console.warn("🔗[Detour:CONFIG] Failed to save the sdk config:", error);
  }
  return changed;
};

/** Fetches the config; `useConsentSetup` calls it once per launch. */
export const refreshSdkConfig = async (config: DetourRequestConfig): Promise<boolean> => {
  await loading;
  try {
    return await fetchSdkConfig(config);
  } finally {
    hasFetchEnded = true;
    markConfigKnown();
  }
};

const fetchSdkConfig = async (config: DetourRequestConfig): Promise<boolean> => {
  // A failed fetch keeps the last config.
  const result = await fetchWithETag("sdkConfig", config, cached?.etag ?? null, "CONFIG");
  return result.kind === "updated" && applySdkConfig(result.body, result.etag);
};
