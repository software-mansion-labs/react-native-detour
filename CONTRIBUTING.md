# Contributing

Contributions are always welcome, no matter how large or small!

We want this community to be friendly and respectful to each other. Please follow it in all your interactions with the project. Before contributing, please read the [code of conduct](./CODE_OF_CONDUCT.md).

## Development workflow

This project is a monorepo managed using [pnpm workspaces](https://pnpm.io/workspaces). It contains the following packages:

- The library package in `packages/react-native-detour/`.
- Example apps in the `examples/` directory.

To get started with the project, make sure you have the correct version of [Node.js](https://nodejs.org/) installed. See the [`.nvmrc`](./.nvmrc) file for the version used in this project.

Run `pnpm install` in the root directory to install the required dependencies for each package:

```sh
pnpm install
```

The [bare example app](/examples/expo-bare/) demonstrates usage of the library. You need to run it to test any changes you make.

It is configured to use the local version of the library, so any changes you make to the library's source code will be reflected in the example app. Changes to the library's JavaScript code will be reflected in the example app without a rebuild, but native code changes will require a rebuild of the example app.

You can use various commands from the root directory to work with the project.

To start the packager:

```sh
pnpm examples:expo-bare start
```

To run the example app on Android:

```sh
pnpm examples:expo-bare android
```

To run the example app on iOS:

```sh
pnpm examples:expo-bare ios
```

To confirm that the app is running with the new architecture, you can check the Metro logs for a message like this:

```sh
Running "DetourReactNativeExample" with {"fabric":true,"initialProps":{"concurrentRoot":true},"rootTag":1}
```

Note the `"fabric":true` and `"concurrentRoot":true` properties.

To run the example app on Web:

```sh
pnpm examples:expo-bare web
```

Make sure your code passes TypeScript and ESLint. Run the following to verify:

```sh
pnpm typecheck
pnpm lint
```

To fix formatting errors, run the following:

```sh
pnpm lint -- --fix
```

Remember to add tests for your change if possible. Run the unit tests by:

```sh
pnpm test
```

### Commit message convention

We follow the [conventional commits specification](https://www.conventionalcommits.org/en) for our commit messages:

- `fix`: bug fixes, e.g. fix crash due to deprecated method.
- `feat`: new features, e.g. add new method to the module.
- `refactor`: code refactor, e.g. migrate from class components to hooks.
- `docs`: changes into documentation, e.g. add usage example for the module..
- `test`: adding or updating tests, e.g. add integration tests using detox.
- `chore`: tooling changes, e.g. change CI config.

Our pre-commit hooks verify that your commit message matches this format when committing.

### Linting and tests

[ESLint](https://eslint.org/), [Prettier](https://prettier.io/), [TypeScript](https://www.typescriptlang.org/)

We use [TypeScript](https://www.typescriptlang.org/) for type checking, [ESLint](https://eslint.org/) with [Prettier](https://prettier.io/) for linting and formatting the code, and [Jest](https://jestjs.io/) for testing.

Our pre-commit hooks verify that the linter and tests pass when committing.

### Publishing to npm

We use [release-it](https://github.com/release-it/release-it) to make it easier to publish new versions. It handles common tasks like bumping version based on semver, creating tags and releases etc.

To publish new versions, run the following:

```sh
pnpm release
```

#### Publishing `@swmansion/react-native-detour-experiments`

The experiments package is released by merging a version bump into `main`. Nothing is published or tagged from your machine.

1. Open a pull request with the bump:

   ```sh
   git switch -c release/experiments-0.6.2 origin/main
   cd packages/react-native-detour-experiments
   npm pkg set version=0.6.2 && node scripts/write-version.mjs
   git commit -am "chore(experiments): release 0.6.2"
   gh pr create --fill
   ```

2. Merge it. The [Release Experiments](.github/workflows/release-experiments.yml) workflow sees a version that is not on npm yet and waits for approval in the `npm-publish` environment.
3. Once approved, it publishes to npm through trusted publishing, then creates the `experiments-v0.6.2` tag and the GitHub release.

Rules the workflow enforces:

- The new version must be exactly one patch, minor or major step above the `latest` version on npm (from `0.6.1`: `0.6.2`, `0.7.0` or `1.0.0`). Skipping a version fails the publish.
- Only stable `X.Y.Z` versions are supported.
- `src/version.ts` must match `package.json`, which `scripts/write-version.mjs` takes care of.

Don't put `[skip ci]` in the merge commit title, as it stops the workflow from starting. If a run fails after the merge, re-run it or start it manually from `main`: it publishes only what is missing.

### Scripts

The root `package.json` file contains various scripts for common tasks:

- `pnpm install`: setup project by installing dependencies.
- `pnpm typecheck`: type-check files with TypeScript.
- `pnpm lint`: lint files with ESLint.
- `pnpm test`: run unit tests with Jest.
- `pnpm build`: build the library.
- `pnpm prebuild:all`: prebuild all example apps.
- `pnpm examples:expo-bare start`: start the Metro server for the bare example app.
- `pnpm examples:expo-bare android`: run the bare example app on Android.
- `pnpm examples:expo-bare ios`: run the bare example app on iOS.

### Sending a pull request

> **Working on your first pull request?** You can learn how from this _free_ series: [How to Contribute to an Open Source Project on GitHub](https://app.egghead.io/playlists/how-to-contribute-to-an-open-source-project-on-github).

When you're sending a pull request:

- Prefer small pull requests focused on one change.
- Verify that linters and tests are passing.
- Review the documentation to make sure it looks good.
- Follow the pull request template when opening a pull request.
- For pull requests that change the API or implementation, discuss with maintainers first by opening an issue.
