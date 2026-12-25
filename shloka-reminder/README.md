# Shloka Reminder

An Android app that keeps your shlokas and opens one on the screen, like an alarm, at the times you set.

- **Add by pasting.** Paste one shloka or many. Each starts with its reference (`BG 2.12`, `### SB 1.2.17`). Sanskrit, transliteration, translation and the Vedabase link are recognised. A translation can have any number of paragraphs. Text after `Note:` is kept as your note.
- **Books.** Shlokas are grouped into Bhagavad Gita, Srimad Bhagavatam, Chaitanya Charitamrita and Other from their reference. Sort by chapter and verse, newest or oldest. "Next in order" reminders follow the same order.
- **Search.** Looks through references, verses, translations and notes. Diacritics are optional ("krishna" finds "kṛṣṇa").
- **Reminders.** Any number of times, on chosen days, with or without alarm sound. Shlokas come in order, at random, or always the same one.
- **Pop-up.** Wakes the screen and shows over the lock screen. *Done* closes it, *Again in 10 min* brings the same shloka back.
- **Backup.** Connect a GitHub repository with an access token, or by signing in through your own OAuth app or GitHub App (device flow), and every change is saved there: `shlokas.md` to read, `backup.json` with everything. It works both ways, so shlokas added to either file on GitHub appear in the app. Removing one from `shlokas.md` does not delete it; removing it from `backup.json` does. You can also save to and restore from a file.
- Data stays on the phone and in your own repository. The internet is used only for that backup.

## Build

Needs JDK 17+, the Android SDK (platform 35) and Gradle 8.14.

    gradle :app:testDebugUnitTest :app:assembleRelease

The APK is `app/build/outputs/apk/release/app-release.apk`. Test screenshots go to `app/build/screenshots`.

Builds are signed with `app/personal.keystore` so an update installs over the old version and keeps your data. That key is in the repository, so it is not suitable for publishing on the Play Store.

The shlokas loaded on first launch are in `app/src/main/assets/starter_shlokas.md`.
