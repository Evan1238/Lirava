# Contributing to Lirava

Contributions, bug reports, and pull requests are welcome.

## Development Requirements

- Android Studio or Android SDK (`compileSdk = 36` / `37.1`, `minSdk = 26`)
- JDK 17 (`JAVA_HOME` pointing to OpenJDK 17)

## Build & Verify Locally

1. Clone the repository:
   ```bash
   git clone https://github.com/Evan1238/Lirava.git
   cd Lirava
   ```
2. Point `local.properties` to your local Android SDK (`sdk.dir=/path/to/Android/Sdk`).
3. Run unit tests and build the debug APK:
   ```bash
   ./gradlew :app:testDebugUnitTest :app:assembleDebug
   ```
4. Never commit `local.properties`, `keystore.properties`, `*.jks`, or personal credentials/tokens.

## Pull Request Guidelines

- Keep all user-facing strings in English.
- Include unit tests for any new parser, queue logic, security rule, or update logic.
- Run `./gradlew :app:testDebugUnitTest` before submitting your pull request.
