# Changelog

## 0.9.5, repository update

Repository only, APK unchanged (the release APK of 0.9.5 stays as published).

- Added `THIRD_PARTY_LICENSES.md`: licence texts and copyright lines of the bundled third-party parts, including the native libraries (Vosk with Kaldi, OpenFst, OpenBLAS and CLAPACK; Conscrypt with BoringSSL; libvterm; libffi; libyuv), and `NOTICE` completed.
- README and CONTRIBUTING corrected: app test result (2026 tests, 1946 pass, 1 fails, 79 skipped), name of the unsigned release file, SDK platform 37.1, SDK licences and memory, debug key.
- A comment in one test file no longer names a device model.

## 0.9.5

First public source release (Apache-2.0).

- App: version 0.9.5 (versionCode 25), Android 8.0 (API 26) and newer, English and German interface.
- Channel service (`server/`): the end of a session is recognised by the Claude Code process itself (read-only check of the process); a session can hold several process claims (up to 16), kept under one lock so that two hooks arriving at once do not lose a claim.
- Chat: picture and media viewer, media grid, choose the target chats when sharing into the app.
- Changes: after a confirmation dialog the branch can be pushed and a pull request opened with `gh` (never forced).
- Release APK is shrunk and obfuscated with R8; a CycloneDX list of the libraries in the APK is made by `./gradlew sbom`.
- Documentation: English first, German second; third-party licences in `NOTICE`.
- Known limit: sharing a chat with a second phone by one-time code has app screens but no counterpart in the service of this release.

Earlier versions (0.9.1 and before) were internal and are not part of this history.
