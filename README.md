# Nudge (app.nudge.reminders)
Kotlin + Compose + Room. minSdk 29 / target 36. Build: JDK ~/.signalspot-tools/jdk/Contents/Home, `./gradlew --offline assembleDebug`.

- app/            source (current version: see VERSIONS.md)
- release/        APKs, not in git (signing and version rules: see CLAUDE.md)
- design/nudge-v8.html      v8 prototype: full CRUD + fuzzy search spec (reference only)
- design/v2/                current UI mockups (expressive = source of truth), notifications, fixes, bell-clean.png (launcher icon art), icon-source.webp
- design/v3/                icon sources: child art (splash/Play), adaptive fg 432
Rules: show screenshots + get OK before building an APK; 12-hour time only; no emulator over-testing.
Removed 2026-12-16: app/build, release 1.0.0/2.0.0, design v7 + old-icon + icon previews.
