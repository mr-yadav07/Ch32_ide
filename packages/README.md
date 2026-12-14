# CH32 Studio package registry

The online package index is `registry.json`. Package files are installed only after SHA-256 verification.

- Registry schema: 1
- Package file destinations must be relative paths.
- Online file URLs must use HTTPS on `raw.githubusercontent.com`.
- Package versions should be immutable. Publish new versions with updated file hashes.
- Keep the bundled offline registry and package assets in sync when a package should be available without a network connection.

The app caches the last valid online registry response. The offline catalogue remains available when the network is unavailable.
