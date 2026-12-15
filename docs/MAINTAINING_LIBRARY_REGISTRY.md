# Maintaining the CH32 Studio library registry

CH32 Studio keeps verified libraries in one app-wide store. The online catalogue and package files are maintained in this repository; the Android app only downloads and verifies them.

## Source location

The app fetches the online index from:

`https://raw.githubusercontent.com/mr-yadav07/Ch32_ide/audit/target-toolchain/library-registry/index.json`

Maintain the online registry on the `audit/target-toolchain` branch:

- Catalogue: `library-registry/index.json`
- Package files: `library-registry/packages/<package-id>/...`

The APK also contains a separate offline catalogue at `app/src/main/assets/offline-libraries/index.json` and bundled package files. Update both locations when a package should be available without internet.

## Add an online package

1. Create a unique package folder under `library-registry/packages/<package-id>/`.
2. Put public headers under an `include/` folder and C/assembly implementation files under `src/` (or another clear relative path).
3. Push the files to `audit/target-toolchain`.
4. Calculate SHA-256 for every package file, for example with `sha256sum path/to/file`.
5. Add the package to `library-registry/index.json`.

Example catalogue entry:

```json
{
  "id": "gpio-helper",
  "name": "GPIO Helper",
  "version": "1.0.0",
  "description": "Reusable GPIO helpers.",
  "license": "MIT",
  "targets": ["CH32V003F4P6"],
  "dependencies": [],
  "files": [
    {
      "path": "include/gpio_helper.h",
      "url": "https://raw.githubusercontent.com/mr-yadav07/Ch32_ide/audit/target-toolchain/library-registry/packages/gpio-helper/include/gpio_helper.h",
      "sha256": "<64-character SHA-256>"
    },
    {
      "path": "src/gpio_helper.c",
      "url": "https://raw.githubusercontent.com/mr-yadav07/Ch32_ide/audit/target-toolchain/library-registry/packages/gpio-helper/src/gpio_helper.c",
      "sha256": "<64-character SHA-256>"
    }
  ]
}
```

Use a new version whenever package contents change. Each URL must be HTTPS and each SHA-256 must match the exact downloaded bytes. The app rejects checksum mismatches and unsafe paths.

## MCU compatibility and install scope

- Use `"targets": ["*"]` only for code that is genuinely portable across the declared CH32 target families.
- Otherwise list the exact MCU profile IDs supported by the package, for example `"CH32V003F4P6"`.
- A package for another MCU can still be installed while a CH32V003 project is open. Installation is app-wide and is not gated by the active project.
- At build time, only packages whose target list matches the project's selected MCU (or `*`) are exposed to the compiler. Other packages remain installed and visible to all projects.
- Dependencies are package IDs and must also exist in the online catalogue. The app installs online dependencies recursively.

Adding a target ID to a library does **not** add compiler support for that MCU. A selectable/buildable target requires its own compiler ABI, device headers, startup/system sources, linker script, memory limits, validation and programming profile. In the current app, CH32V003F4P6 is the only complete build backend.


## Project build settings and version pins

Each project may pin an exact installed version using its `.ch32project.json` `libraryVersions` object. At build time the IDE resolves one version per package ID: the exact project pin when present, otherwise the highest installed semantic version compatible with the project's selected MCU. A missing or target-incompatible pin is a build error.

Project-local static archives may be listed in `staticArchives`; only `.a` files contained under the project root are accepted. Custom LLD flags are restricted to symbol wrapping and forcing a symbol undefined. Arbitrary linker command-line options are intentionally rejected.

Uninstall is blocked while another installed package declares the package as a dependency or a project explicitly pins it. Removing an unpinned library may still change a project's next build; the firmware manifest detects changed library inputs and requires a rebuild before flashing.
