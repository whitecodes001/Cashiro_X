# Privacy Policy

**Last Updated: December 2026**

## Our Commitment to Privacy

**Cashiro X** (`com.management.cash`) is an open-source **AGPL-3.0 fork** of [Cashiro](https://github.com/ritesh-kanwar/Cashiro), built with privacy as the core principle. Your financial data stays on your device.

## 100% On-Device Processing

All SMS parsing and transaction analysis happen locally on your phone:

- **No developer cloud servers** — Cashiro X does not collect, store, or transmit your financial data.
- **No analytics or telemetry** — Zero tracking SDKs or user profiling.
- **No ads** — No advertising networks or tracking pixels.
- **Offline core & offline AI** — Regex SMS parsing works fully offline; once the optional AI model is downloaded, AI chat also runs locally on-device.

## Data Storage

- **Stored locally only:** Parsed transaction details, custom categories, notes, budgets, and app preferences.
- **Location:** Local SQLite/Room database protected by Android app sandboxing under package ID `com.management.cash`.
- **Deletion:** Delete individual entries anytime, use **Delete All Data** in Settings, or uninstall the app to remove all local data.

## Permissions

- **SMS Permission (Read-Only):** Used strictly to parse bank transaction SMS messages on-device. Cashiro X never sends or modifies messages.
- **Internet Permission:** Used for the optional one-time on-device AI model download and any user-configured endpoints (such as optional backup/sync features you explicitly enable). Core SMS parsing works without internet.
- **Notifications / Biometrics:** Used only for local transaction alerts and optional app lock.

## Data Export & Optional Backups

- CSV exports and local backups are created on your device under your control.
- Nothing is uploaded unless you explicitly configure and trigger a backup/sync provider yourself.

## Open Source Transparency

Cashiro X is fully open source under **AGPL-3.0**:
- Source code: [whitecodes001/Cashiro_X](https://github.com/whitecodes001/Cashiro_X)
- Upstream base: [ritesh-kanwar/Cashiro](https://github.com/ritesh-kanwar/Cashiro)
- License: [LICENSE](LICENSE)

## Children's Privacy

Cashiro X is not directed at children under 13 and does not knowingly collect personal information from children.

## Contact

For privacy concerns or questions:
- Open an issue on [GitHub](https://github.com/whitecodes001/Cashiro_X/issues)
- Email: `cashiro_devdesk.magazine811@slmails.com`

---

*Cashiro X — Privacy-first expense tracking, forked from Cashiro under AGPL-3.0*