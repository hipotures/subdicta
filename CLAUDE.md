# Subdicta

- **English only** in everything committed: code, comments, UI strings, docs, commit messages.
  The only Polish is user data: the dictation language (`pl-PL`) and Polish text in tests that check UTF-8.
- Layout and build mirror `../b-ring` (UniFFI + cargo-ndk via Gradle `preBuild`); keep them in sync.
- Test phone: `ADB_PHONE_IP:ADB_PHONE_PORT` from `.env` (gitignored copy of b-ring's).
