<img width="1660" height="508" alt="image" src="https://github.com/user-attachments/assets/92cb9d25-7985-446c-b9c8-eb167b658b2b" />

# `@swmansion/react-native-detour-experiments`

Detour Experiments: experiments with two to six variants (A/B/n) and feature flags for Expo and React Native, declared in TypeScript. This package is the SDK. The `detour` CLI and the MCP server for coding agents are in the `@swmansion/detour-cli` package.

## Quick links
- Documentation: [detour.swmansion.com/docs/experiments](https://detour.swmansion.com/docs/experiments)
- NPM: [@swmansion/react-native-detour-experiments](https://www.npmjs.com/package/@swmansion/react-native-detour-experiments)

## Install

```bash
npx @swmansion/detour-cli init
```

`init` installs this package, writes `detour-experiments.config.json` and an empty registry, stores a CLI key for your Detour app, and adds the MCP server to your editors.

Then wrap the root layout in the provider:

```tsx
// app/_layout.tsx
import { Stack } from "expo-router";

import { DetourExperimentsProvider } from "@swmansion/react-native-detour-experiments";

import registry from "../src/experiments";

const detourConfig = {
  apiKey: process.env.EXPO_PUBLIC_DETOUR_API_KEY,
  appID: process.env.EXPO_PUBLIC_DETOUR_APP_ID,
};

export default function RootLayout() {
  return (
    <DetourExperimentsProvider registry={registry} detourConfig={detourConfig}>
      <Stack />
    </DetourExperimentsProvider>
  );
}
```

The SDK needs React 18 or newer and React Native 0.72 or newer. In an app that also uses `@swmansion/react-native-detour`, it needs version 2.6.0 or newer of that package: older versions have no `getDetourDeviceId`, which is how both SDKs get the same device ID from the first launch.

Install `@react-native-async-storage/async-storage` if the app does not have it. Without a persistent storage, a device gets a new device ID, and can get another variant, on every cold start. See [Setup](https://detour.swmansion.com/docs/experiments/getting-started/setup/).

### Consent

Pass `enabled={false}` until the user consents. While it is off, `useExperiment` returns the control variant and `useFeatureFlag` the flag's default, and the SDK stores, fetches and sends nothing. Turning it on starts the SDK. `useExperimentsReady()` is `true` while it is off and does not return to `false` when it is turned on, so an app that waits for it keeps its screens mounted; the hooks switch from the defaults to the variants of the new session once it starts, about 400 ms later on a first launch. When consent is withdrawn, turn it off again and call `clearExperimentsData()` to drop the queued events and the cached remote config:

```tsx
<DetourExperimentsProvider registry={registry} detourConfig={detourConfig} enabled={hasConsent}>
```

```ts
await clearExperimentsData({ storage: detourConfig.storage, appID: detourConfig.appID });
```

In an app with `@swmansion/react-native-detour`, the device ID is not cleared: it belongs to that SDK, which shares it. Without it, this package created the device ID, so `clearExperimentsData()` removes it as well, from storage and from memory. If the user consents again in the same process, the SDK starts over with a new device ID, so events from before and after the withdrawal are not linked. Until the new session starts, the hooks return the defaults.

## Usage

Commands are written as `detour <command>`. Run them as `npx @swmansion/detour-cli <command>`, for example `npx @swmansion/detour-cli doctor`. Without `@swmansion/detour-cli` in the app, `npx detour` downloads another npm package.

```bash
detour new experiment PromoBanner --component src/components/Header.tsx --metric cta_click
detour doctor PromoBanner                   # also the check to run in CI
detour update PromoBanner --target-mde 0.05 # set the test plan before the rollout
detour update PromoBanner --rollout 50      # after a build with the experiment ships
detour stats PromoBanner
detour conclude PromoBanner --winner B
```

```tsx
const { variant, logOutcome } = useExperiment(PromoBanner);
const { enabled } = useFeatureFlag(DarkMode);
```

`init` and `login` need a terminal. Before the first experiment or flag, an owner or admin of your Organization accepts the Experiments terms in the dashboard's Experiments tab. A coding agent runs the other steps through the MCP server. See [MCP Quickstart](https://detour.swmansion.com/docs/experiments/getting-started/mcp-quickstart/).

### Outcomes while an experiment is paused

`logOutcome` sends the outcome whatever decided the variant: also while the experiment is paused, with `source: "paused"` and the control variant. Pausing stops new exposures, not outcomes. An outcome is an App Event, and Detour counts it only for a device that has an exposure, under the variant of that device's first counted exposure. So an outcome logged during a pause counts for a device exposed before the pause, under the variant it was exposed to.

### Forcing a variant from a deep link

In a development build, a deep link with `detour_experiments_force=<Key>:<Variant>` sets the variant for that launch. `detour capture` uses it. The link is still a deep link: Expo Router, and an app that routes the `link` of `@swmansion/react-native-detour`, open the route it names. A link with no path, such as `myapp://?detour_experiments_force=PromoBanner%3AB`, names `/` and opens the home screen. To force a variant on the screen the app shows, name that screen's route:

```txt
myapp://checkout?detour_experiments_force=PromoBanner%3AB
```

## Guides

- [Add a Feature Flag](https://detour.swmansion.com/docs/experiments/getting-started/add-a-flag/)
- [Add an Experiment](https://detour.swmansion.com/docs/experiments/getting-started/add-an-experiment/)
- [Plan the Test](https://detour.swmansion.com/docs/experiments/getting-started/plan-the-test/)
- [Ship and Roll Out](https://detour.swmansion.com/docs/experiments/getting-started/ship-and-roll-out/)
- [Read and Conclude](https://detour.swmansion.com/docs/experiments/getting-started/read-and-conclude/)
- [CLI Reference](https://detour.swmansion.com/docs/experiments/sdk-cli/cli/)
