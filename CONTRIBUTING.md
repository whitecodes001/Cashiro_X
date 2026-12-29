# Contributing to Cashiro X

Thank you for your interest in contributing to **Cashiro X**! Contributions, bug reports, and new bank parsers are welcome.

## Reporting Bugs

1. Check if the bug has already been reported in [Issues](https://github.com/whitecodes001/Cashiro_X/issues).
2. If not, open a new issue with:
   - Device model and Android version
   - Steps to reproduce
   - Expected vs actual behavior
   - Screenshots (with sensitive details redacted)
   - Bank name and sanitized SMS sample (if parser-related)

## Suggesting Features

1. Check [existing issues](https://github.com/whitecodes001/Cashiro_X/issues) for similar suggestions.
2. Open an issue describing the problem it solves and how it should work.

## Adding Bank Support

See [docs/CONTRIBUTING_BANK_PARSERS.md](docs/CONTRIBUTING_BANK_PARSERS.md) for the current modular parser layout:

1. Add a parser class in `parser-core/src/main/kotlin/com/ritesh/parser/core/bank/` extending `BankParser`.
2. Register it in `BankParserFactory.parsers`.
3. Add unit tests in `parser-core/src/test/kotlin/com/ritesh/parser/core/bank/`.
4. Verify with `./gradlew :parser-core:test`.

## Development Setup

### Prerequisites

- Android Studio Ladybug or newer
- JDK 17
- Android SDK (API 36 compile / API 26 min)

### Building & Testing

```bash
# Clone the repo
git clone https://github.com/whitecodes001/Cashiro_X.git
cd Cashiro_X

# Run parser tests
./gradlew :parser-core:test

# Build standard debug APK
./gradlew assembleStandardDebug

# Check code style
./gradlew lint
```

### Pull Request Guidelines

- Follow the workflow in [AGENTS.md](AGENTS.md) when working on changes.
- Keep PRs focused on a single feature or fix.
- Include unit tests for parser changes.
- Never commit secrets, personal SMS dumps, or unredacted PII.

## Contact & Community

- **GitHub Issues:** [whitecodes001/Cashiro_X Issues](https://github.com/whitecodes001/Cashiro_X/issues)
- **Email:** `cashiro_devdesk.magazine811@slmails.com`
- **Discord:** Currently not available
- **Code of Conduct:** See [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).

## License

Contributions to Cashiro X are licensed under the **GNU Affero General Public License v3.0** — see [LICENSE](LICENSE).
Cashiro X is forked from [Cashiro](https://github.com/ritesh-kanwar/Cashiro).
