# Legacy source archive

The active Android application is the minimal local-video player in `app/`.

This directory preserves earlier VideoShare experiments that are not part of the current app build:
- `android/`: old Studio, frontend and unused ContentProvider source.
- `ai-server/` and `ai_server/`: two competing, unintegrated AI backend prototypes. They are not deployed or validated by the current Android build.
- `github-workflows/`: historical AI runtime diagnostics and duplicate build workflows. They are not active GitHub Actions workflows in this branch.
- `scripts/`: earlier Studio patching, build preparation and runtime scripts.
- `archive/`: old build-trigger notes and a historical ZIP artifact.

The legacy AI server prototypes must not be treated as production-ready. The code contains no demonstrated authentication/rate limiting boundary for public deployment, and upload/resource limits, cleanup, model availability and API compatibility have not been validated.

Nothing in this archive is included in the active Android source set or player CI.
