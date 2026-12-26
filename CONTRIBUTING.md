# Contributing to Arvox

Thank you for contributing to Arvox!

## Getting Started

1. Clone the repository and open it in Android Studio (or use Gradle from the command line).
2. Ensure the Android SDK and required JDK are installed.

## Development & Testing

- **Unit tests:** run `./gradlew test`
- **Instrumented / E2E tests:** run `./gradlew connectedAndroidTest` or see `ci/e2e.sh` for the emulator E2E workflow used in CI.
- **Release build:** run `./gradlew assembleRelease`

## Pull Request Guidelines

- Keep commits focused and descriptive.
- Make sure all unit tests and CI checks pass before merging into `main`.
- Note that pushes to `main` automatically trigger the build, emulator test suite, and release workflow.
