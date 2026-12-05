# BBT Tirupati — Claude Code boundaries

## Repo access
- Work **only** in this repository: `/home/radha/BBT-Application`
- Branch: **`main`** only
- Do **not** open, read, edit, or push other projects (Sarveda, backups, Desktop copies, etc.)
- Do **not** use `/add-dir`, `--add-dir`, or `additionalDirectories` for anything outside this repo
- Do **not** change global git config; remotes stay `iskcon-tirupati-contest/BBT-App`
- Prefer commit on `main`; push only when the user asks
- Status handoff: `docs/BBT_COMPLETE_STATUS.md`

## Division of work (mandatory)

### Claude Code (you) — write code only
- Implement features, refactors, UI, backend API changes in this repo
- Keep changes focused; follow existing patterns
- Commit to `main` when the user asks (or when a logical chunk is done and they want it saved)
- When a coding chunk is finished, **stop and hand off** for verify/build/deploy

### Cursor / Auto (the other agent) — build, test, deploy
Cursor Auto owns **all** of the following. **Do not do these yourself:**

- `./gradlew` builds / assembleRelease / install APK
- `adb` device install, launch, UI automation on the physical phone
- Temp-DB or production API scenario testing beyond light local compile checks
- Deploy / rsync / `pm2 restart` on the Lightsail server (`13.205.45.65`)
- Changing production passwords or mutating production sales data for tests

### Handoff rule
When implementation is ready to verify, end your turn with a short handoff like:

```text
HANDOFF TO CURSOR (Auto)
- What changed: <files / feature>
- Branch: main @ <commit if committed>
- Please: build APK, install on phone, run tests, deploy backend if needed
```

Do **not** start a long build/install/deploy loop. Give control back so Cursor can test and deploy to the phone.
