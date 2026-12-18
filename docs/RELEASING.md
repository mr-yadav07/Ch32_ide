# CH32 Studio — Release signing

Release builds are unsigned by default. Signing is enabled only when all four environment variables are present:

- CH32_RELEASE_STORE_FILE — absolute path to the private keystore file.
- CH32_RELEASE_STORE_PASSWORD — keystore password.
- CH32_RELEASE_KEY_ALIAS — signing key alias.
- CH32_RELEASE_KEY_PASSWORD — key password.

If only some variables are set, Gradle stops with a configuration error. No key material or password is stored in the repository.

## Create and protect a release key

Generate a dedicated release key on a trusted machine. Keep the keystore and passwords backed up separately and never commit them.

~~~bash
keytool -genkeypair -v -keystore ch32-studio-release.jks -keyalg RSA -keysize 3072 -validity 10000 -alias ch32-studio
~~~

Set the four CH32_RELEASE_* variables in the build environment, then run:

~~~bash
gradle --no-daemon :app:assembleRelease
~~~

Verify the result and publish its checksum:

~~~bash
$ANDROID_HOME/build-tools/<version>/apksigner verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk
sha256sum app/build/outputs/apk/release/app-release.apk
~~~

CI pins Gradle 8.9. The repository does not currently include a Gradle wrapper; use Gradle 8.9 for reproducible local builds. A signed release cannot be produced until the owner supplies and securely configures their own keystore.
