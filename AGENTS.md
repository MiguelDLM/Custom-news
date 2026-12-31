# Agent Guidelines — Strogoff (`news-app`)

## Git Policy
- **Do NOT run `git push` unless the user explicitly asks to push.** Local commits are okay only when requested or appropriate, and never push automatically after edits or builds.

## Quality & Testing
- Run `./gradlew testDebugUnitTest` (and `assembleRelease` when preparing an APK) to verify changes.
- Respect mobile data saving (`NetworkUtils.isUnmeteredWifi`) for any new background network requests.
