# Agent notes

## Default delivery for every change request

- When the user asks for any code, UI, test, documentation, or configuration
  change, implement it completely, verify it as far as the local environment
  allows, then commit and push it to GitHub `main` without waiting for a
  separate "push" instruction.
- After pushing, monitor the GitHub Actions run for that commit. If it fails,
  inspect the failure, fix it, push again, and keep going until the workflow is
  green or an external blocker (credentials, unavailable service, etc.) prevents
  progress.
- Report the commit SHA, Actions run URL/result, tests run, and anything that
  could not be verified locally or on device.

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
