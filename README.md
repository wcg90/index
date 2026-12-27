# Index

Offline-first Android personal media library for books, movies, and TV with Radar release tracking, built with Kotlin, Jetpack Compose, and Material 3.

## Features
- Track books, movies, and TV shows with statuses, ratings, notes, streaming availability, and Libby/OverDrive library lookups.
- Follow authors and track upcoming releases with **Radar** sync alerts.
- Optional **Google Drive** app-data sync plus rolling SAF JSON backups and import/export.
- Responsive layouts for phones, tablets, and desktop windowing.
- Built-in **Feedback & Support** in Settings with sanitized local crash logs (stack traces only—never exception messages or personal data).

## Privacy
- Local-first storage with no ad SDKs or analytics trackers. Optional network features (metadata/Radar sync and Google Drive sync) are user-configured.
- Privacy Policy: https://wcg90.github.io/privacy/index.html

## Downloads & Releases
Signed APK and AAB builds are published via GitHub Actions on the [Releases](https://github.com/wcg90/index/releases) page.

## Feedback & Support
- Bug reports & feature requests: [GitHub Issues](https://github.com/wcg90/index/issues/new/choose)
- Email: `gentry.will+apps@gmail.com`

## Building & Testing
```bash
./gradlew testDebugUnitTest
```

## License
Licensed under the [GNU General Public License v3.0](LICENSE).
