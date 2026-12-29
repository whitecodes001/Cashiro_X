<a name="top"></a>
[![Cashiro X Banner](banner.png)](https://github.com/whitecodes001/Cashiro_X)

[![License](https://img.shields.io/badge/License-AGPL%20v3-blue.svg)](LICENSE)
[![Android](https://img.shields.io/badge/Android-8.0+-3DDC84)](https://developer.android.com/about/versions/oreo)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF)](https://kotlinlang.org/)
[![Privacy](https://img.shields.io/badge/AI-100%25_On--Device-FF6B6B)](https://developers.google.com/mediapipe)
[![GitHub release](https://img.shields.io/github/v/release/whitecodes001/Cashiro_X)](https://github.com/whitecodes001/Cashiro_X/releases)
[![GitHub last commit](https://img.shields.io/github/last-commit/whitecodes001/Cashiro_X)](https://github.com/whitecodes001/Cashiro_X/commits/main)

## Cashiro X — Enhanced Open-Source SMS Expense Tracker

**Cashiro X** (`com.management.cash`) is an independent, community-focused **AGPL-3.0 fork** of [Cashiro](https://github.com/ritesh-kanwar/Cashiro) (originally inspired by [PennyWise AI](https://github.com/sarim2000/pennywiseai-tracker)). It turns bank SMS and PDF statements into a clean, searchable money timeline with optional on-device AI assistance — **100% private, no cloud processing required**.

Because Cashiro X uses its own package ID (`com.management.cash`), it can be installed **side-by-side** with the original Cashiro app.

> **Branding note:** Cashiro X currently retains the upstream app icon and banner assets; custom Cashiro X icon and banner artwork are scheduled to replace them in an upcoming update.

> **Community note:** Discord is currently not available. Please use [GitHub Issues](https://github.com/whitecodes001/Cashiro_X/issues) or email `cashiro_devdesk.magazine811@slmails.com`.

## What Cashiro X Changes Over Upstream Cashiro

- **Non-Debit UPI AutoPay & Mandate Filtering:** Prevents mandate creation, modification, approval, revocation, and pre-debit reminder SMS from being counted as completed expenses across bank parsers and workers (`SmsFilter.isNonDebitMandateNotification`).
- **Phantom Account Prevention:** Removed greedy fallback account extraction (`GENERIC_ACCOUNT`), hardened `AirtelPaymentsBankParser` so Txn IDs/helpline numbers never become accounts, and skipped promotional `-P` DLT senders across workers even for known banks.
- **Beneficiary & Counterparty Account Rejection:** Filters `Benf`, `Benef`, `Sender`, `Remitter`, `fvg Benf`, recipient `to`/`into` accounts (while keeping standalone credits like `deposited into` / `credited to`), and reference numbers across `BankParser`, `CanaraBankParser`, `HDFCBankParser`, `SBIBankParser`, `ICICIBankParser`, and `AxisBankParser`.
- **Automatic 3-Digit → 4-Digit Account Suffix Unification:** Safely promotes unique 3-digit suffix accounts (e.g. `XXX269` → `XXXXXX6269`) across `account_balances` and `transactions` regardless of `DATE ASC` scan order.
- **Global Digital Rupee (eINR / CBDC) Support:** Handles Digital Rupee wallet credit/debit and load/unload messages across banks, mapping load/unload to `TRANSFER` between `eINR` and the linked bank account so income is not double-counted.
- **Null-Account Isolation:** Fixed `TransactionDao.getTransactionsByAccount()` so transactions with `account_number IS NULL` no longer appear inside every account of the same bank.
- **Canara Bank NEFT Improvements:** Extracts `XXX269` / `Bank Ac XXXXXX6269`, `fvg Benf` / `by Sender` merchant names, `UTR` / `eINR:` references, and `Total Avail. Bal` spacing.
- **CI Debug APK Workflow:** Added `.github/workflows/debug-apk.yml` to build and upload `standard` debug APKs on push to `main` and manual `workflow_dispatch`.
- **Full Rebranding:** App name set to `Cashiro X`, package ID set to `com.management.cash`, and repository/issue/contact links updated to `whitecodes001/Cashiro_X`.

## Key Features

- **Smart SMS Parsing:** Extracts transaction details automatically from **80+ banks** across **14 countries**
- **Smart PDF Parsing:** Supports GPay and PhonePe UPI PDF statements
- **Smart Budgeting:** Set and track monthly budgets with visual progress indicators
- **Cash Wallet & Custom Accounts:** Default cash wallet plus manual accounts
- **Advanced Categories & Rules:** Custom categories, subcategories, and rule automation
- **Visualizations:** Interactive Line, Bar, and Heatmap charts
- **Multi-Currency Support:** Native localization for INR, USD, AED, NPR, THB, ETB, TZS, PKR, IRR, SAR, EGP, KES, COP, BYN
- **Subscription & Mandate Tracking:** Tracks recurring payments without double-counting mandate alerts as spend
- **Optional On-Device AI Assistant:** Query your spending locally using MediaPipe LLM (Qwen 2.5)
- **Data Export & Backup:** CSV export and local backup/restore

## Supported Banks & Countries

Supporting **80+ banks** across **14 countries** with **multi-currency** capabilities:

- **India (40+ banks, INR ₹):** HDFC Bank, SBI, ICICI Bank, Axis Bank, PNB, IDBI Bank, Indian Bank, Federal Bank, Karnataka Bank, Kerala Gramin Bank, Canara Bank, Bank of Baroda, Bank of India, Union Bank, Jupiter (CSB Bank), Amazon Pay (Juspay), Kotak Bank, IDFC First Bank, HSBC Bank, Central Bank of India, South Indian Bank, JK Bank, Indian Overseas Bank, Airtel Payments Bank, AMEX, IPPB, DOP (Post Office), OneCard, UCO Bank, AU Bank, Yes Bank, Bandhan Bank, IndusInd Bank, City Union Bank, Dhanlaxmi Bank, Standard Chartered, Equitas Small Finance Bank, Saraswat Bank, DBS Bank, Utkarsh Bank, Slice, LazyPay, Jio Pay, Juspay
- **USA (7 banks, USD $):** Citi Bank, Discover Card, Old Hickory Credit Union, Charles Schwab, Navy Federal Credit Union, AdelFi Credit Union, Huntington Bank
- **UAE (5 banks, AED د.إ):** FAB, ADCB, Emirates NBD, Liv Bank, Mashreq Bank
- **Nepal (7 banks, NPR ₨):** Laxmi Sunrise Bank, Everest Bank, NMB Bank, Nabil Bank, Manjushree Finance, Siddhartha Bank, Prime Commercial Bank
- **Thailand (11 banks/cards, THB ฿):** Bangkok Bank, Kasikorn Bank, SCB, Krungthai Bank, Krungsri, TTB, GSB, BAAC, UOB Thailand, CIMB Thai, KTC Credit Card
- **Ethiopia (4, ETB ብር):** CBE, Telebirr, Zemen Bank, Dashen Bank
- **Tanzania (3, TZS TSh):** M-Pesa Tanzania, Selcom Pesa, Tigo Pesa (Mixx by Yas)
- **Pakistan (2, PKR ₨):** Faysal Bank, Standard Chartered Bank
- **Iran (2, IRR ﷼):** Melli Bank, Parsian Bank
- **Saudi Arabia (1, SAR ﷼):** Alinma Bank
- **Egypt (1, EGP E£):** CIB
- **Kenya (1, KES Ksh):** M-PESA
- **Colombia (1, COP $):** Bancolombia
- **Belarus (1, BYN Br):** Priorbank

Request a bank or report a parsing bug via [GitHub Issues](https://github.com/whitecodes001/Cashiro_X/issues/new/choose).

## Screenshots

*(Existing screenshots from upstream Cashiro — scheduled to be refreshed alongside custom Cashiro X branding assets.)*

<table>
<tr>
<td><img src="screenshots/home.png" width="160"/></td>
<td><img src="screenshots/analytics.png" width="160"/></td>
<td><img src="screenshots/chat.png" width="160"/></td>
<td><img src="screenshots/settings.png" width="160"/></td>
</tr>
<tr>
<td align="center">Home</td>
<td align="center">Analytics</td>
<td align="center">AI Chat</td>
<td align="center">Settings</td>
</tr>
<tr>
<td><img src="screenshots/subscriptions.png" width="160"/></td>
<td><img src="screenshots/transactions.png" width="160"/></td>
<td><img src="screenshots/account_detail.png" width="160"/></td>
<td><img src="screenshots/categories.png" width="160"></td>
</tr>
<tr>
<td align="center">Subscriptions</td>
<td align="center">Transactions</td>
<td align="center">Account Details</td>
<td align="center">Categories</td>
</tr>
<tr>
<td><img src="screenshots/budgets.png" width="160"/></td>
<td><img src="screenshots/budget_details.png" width="160"/></td>
<td><img src="screenshots/budget_history.png" width="160"/></td>
<td><img src="screenshots/profile.png" width="160"></td>
</tr>
<tr>
<td align="center">Budgets</td>
<td align="center">Budget Details</td>
<td align="center">Budget History</td>
<td align="center">Profile</td>
</tr>
</table>

## Quick Start

```bash
# Clone repository
git clone https://github.com/whitecodes001/Cashiro_X.git
cd Cashiro_X

# Run parser tests
./gradlew :parser-core:test

# Build standard debug APK
./gradlew assembleStandardDebug

# Install (universal APK)
adb install app/build/outputs/apk/standard/debug/app-standard-universal-debug.apk
```

### Requirements

- Android 8.0+ (API 26)
- Android Studio Ladybug or newer
- JDK 17 (required for Gradle/AGP builds)

### Upgrading From an Earlier Build

If you previously scanned SMS with an older build that created phantom accounts or misclassified AutoPay mandates, run **Force Resync** once inside the app to rebuild your local database cleanly.

## Tech Stack

**Architecture:** MVVM • Jetpack Compose • Room • Coroutines • Hilt • MediaPipe AI • Material Design 3

```text
Cashiro_X/
├── app/                # Android app (applicationId: com.management.cash)
│   └── src/main/java/com/ritesh/cashiro/  # Retained upstream namespace for clean rebase/compatibility
└── parser-core/        # Modular bank SMS parser library & unit tests
```

## Contributing & Support

- **Issues & Feature Requests:** [whitecodes001/Cashiro_X Issues](https://github.com/whitecodes001/Cashiro_X/issues)
- **Email:** `cashiro_devdesk.magazine811@slmails.com`
- **Discord:** Currently not available
- **Guidelines:** See [CONTRIBUTING.md](CONTRIBUTING.md), [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md), and [docs/CONTRIBUTING_BANK_PARSERS.md](docs/CONTRIBUTING_BANK_PARSERS.md).
- **Security:** See [SECURITY.md](SECURITY.md).
- **Privacy:** See [PRIVACY.md](PRIVACY.md).

## Credits & Upstream Attribution

**Cashiro X** is a modified version of open-source software licensed under **GNU AGPL v3.0**:

- **[Cashiro](https://github.com/ritesh-kanwar/Cashiro)** by Ritesh Kanwar — Upstream base application.
- **[PennyWise AI](https://github.com/sarim2000/pennywiseai-tracker)** — Original project and inspiration.
- Open-source libraries & resources: Microsoft Fluent Emojis, Haze, Compose Charts, Reorderable, Peeps Ui8, Iconax.

## License

Licensed under the **GNU Affero General Public License v3.0 (AGPL-3.0)**. See [LICENSE](LICENSE) for full terms.
All original copyright and license notices from upstream projects are preserved. Source code for all distributed Cashiro X builds is publicly available in this repository.

---

<p align="center">
<a href="https://github.com/whitecodes001/Cashiro_X/releases">Download</a> •
<a href="https://github.com/whitecodes001/Cashiro_X/issues">Report Bug</a> •
<a href="https://github.com/whitecodes001/Cashiro_X/issues">Request Feature</a>
</p>
