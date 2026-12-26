# Changelog

All notable changes to Arvox are documented in this file.

## [1.0.3] - 2026-12-26

### Added
- Permission guide displayed consistently across all Android versions, with highlighted rows for easier navigation.
- Full-screen remote view with floating glass controls.
- Dashboard, pairing screens, app icon, and end-to-end device tests.
- UDP discovery and backup ports for faster device detection and quicker re-watch.
- Device fleet management, permanent pairing, screen streaming, and touch control.
- Encrypted pairing channel and animated permission guide.
- GitHub Actions CI/CD workflow (`.github/workflows/build.yml` and `ci/e2e.sh`) to build, test on emulators, and publish releases automatically on pushes to `main`.

### Fixed
- Properly re-enable the service during the post-reboot E2E test check.
- Crisp ghost rendering on older Android versions and real server verification after reboot.
