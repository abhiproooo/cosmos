# Agent notes

## Build and APK handoff

- The user builds/checks artifacts themselves. For APK work, get the GitHub
  Actions run green and stop there; the user will download, extract and test
  the `cosmos-debug-apk` artifact on GitHub.
- Do not download, extract, or inspect the APK artifact from GitHub Actions
  unless the user explicitly asks for it.
- Report the workflow run / commit clearly, and report any failures or
  unverified items instead of claiming the app was tested on device.

## Secrets

- Never print, store in the repo, or commit the GitHub PAT. Read it in memory
  only when pushing or querying GitHub, and redact it from command output.
