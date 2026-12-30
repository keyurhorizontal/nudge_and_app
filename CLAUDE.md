# Nudge working rules

## Versions (Mac and Windows)
- Before starting work: `git fetch`, then check the top row of VERSIONS.md matches `versionName` in app/build.gradle.kts and that no newer work is on GitHub. If they differ, tell the user before changing anything.
- Every APK given to the user gets a new version: raise `versionCode` by 1 and `versionName` (2.6.1 for fixes, 2.7.0 for features) in app/build.gradle.kts, and add a row at the top of VERSIONS.md with date, computer and changes. Never reuse a version.
- Name the file `release/nudge-<version>.apk` and tell the user the version number.
- After a release, ask to commit and push, so the other computer has it.

## Building
- Give the user release APKs (small), not debug ones: `./gradlew assembleRelease` with JDK 17.
- The app on the user's phone is signed with the key whose SHA-256 starts 68:2A:83:75. It is `nudge.keystore` plus `keystore.properties` in this folder, not in git. Check the APK's certificate before handing it over; with any other key it will not update. Never tell the user to uninstall, as that deletes reminders.
- On the Mac the same key is ~/.android/debug.keystore.
