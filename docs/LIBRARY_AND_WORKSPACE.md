# CH32 Studio — Project Workspace and Library Manager

This guide describes the current source implementation. For a feature's verified status, check the exact commit's tests/CI and the device-validation notes in [Project Control](PROJECT_CONTROL.md); documentation alone is not proof.

Registry maintenance: [Maintaining the CH32 Studio library registry](MAINTAINING_LIBRARY_REGISTRY.md).

## Project workspace

Projects are stored privately in `filesDir/projects/<project-name>/`. Each project has a required root `main.c` and `.ch32project.json` metadata (schema 2). The metadata stores the selected target, exact library-version pins, project-local static archives and the restricted linker-flag list.

The Files panel supports nested folders/files, open/edit/save, rename and delete. The root `main.c` and project metadata cannot be renamed or deleted. Paths are normalized and canonical-root checked; CH32 Studio internal metadata/staging names are reserved.

### Current limits

| Item | Limit |
|---|---:|
| Text editor read/write | 2 MiB per file |
| Project ZIP files | 512 files |
| Project ZIP total entries (files + folders) | 1,024 |
| Project ZIP compressed input | 80 MiB |
| Project ZIP individual file | 16 MiB |
| Project ZIP expanded/export total | 64 MiB |
| Project metadata | 64 KiB |
| Project library pins | 128 |
| Project static archives | 32 |
| Static archive size | 16 MiB each |
| Custom linker flags | 32 |

Project ZIP export writes a single top-level project folder and includes project metadata. Import accepts that format or a flat archive with root `main.c`; it rejects duplicate paths, backslashes, absolute/traversal paths, unsafe reserved paths and ambiguous multiple project roots. The imported target must be registered in the MCU catalog. A registered target may still be build/flash gated; importing a project never enables a backend. Existing project names receive a collision-free suffix.

A source file larger than the editor limit cannot be opened in the built-in editor; it is not silently truncated. Use project ZIP export to preserve files that cannot be edited in the text editor.

## Library storage and selection

Installed packages are stored app-wide under:

```text
filesDir/libraries/<library-id>/<version>/
```

They are not tied to one project or MCU. All installed package versions remain available in the Library Manager. At build time, CH32 Studio resolves **one version per package ID**:
- An exact project pin selects that installed version.
- A pinned version that is missing or incompatible with the selected MCU fails closed.
- Without a pin, target-incompatible versions are filtered out first; the highest compatible semantic version is selected.
- An unpinned package with no compatible version is skipped for that target rather than blocking unrelated project builds.

Project pins are stored in `.ch32project.json` and travel with project ZIP import/export. The UI blocks uninstall when any project pins the package or another installed package depends on it.

## Offline library packages

The APK bundles an offline catalogue at `assets/offline-libraries/index.json`. A bundled package declares its ID/version, name, description, licence, target IDs, dependencies and file digests. Portable packages use target `*`.

Users can import a library ZIP from Android storage. It must contain `library.json` at the ZIP root. Example:

```json
{
  "id": "my-driver",
  "name": "My Driver",
  "version": "1.0.0",
  "description": "Driver for an embedded peripheral",
  "license": "MIT",
  "targets": ["*"],
  "dependencies": []
}
```

The importer computes SHA-256 for every payload file and installs only after validation. Dependencies declared by a user-imported ZIP must already be installed.

| Offline ZIP import item | Limit |
|---|---:|
| Payload files plus manifest | 257 files maximum |
| Total ZIP entries, including folders | 1,024 |
| Compressed ZIP input | 40 MiB |
| Individual file | 8 MiB |
| Expanded total | 32 MiB |

The importer rejects duplicate paths, unsafe relative paths, duplicate manifests, internal package metadata and checksum/path validation failures. Raw compressed ZIP input is also capped separately from expanded entry bytes.

## Online library catalogue

The app fetches the HTTPS index from:

`https://raw.githubusercontent.com/mr-yadav07/Ch32_ide/audit/deep-completion/library-registry/index.json`

The index and package files are bounded in size. Every package file must declare an HTTPS URL and a SHA-256 digest. Downloads use explicit HTTPS redirect handling (maximum five redirects); redirects to non-HTTPS URLs are rejected. The app verifies each file digest, stages the package in app-private storage and atomically replaces the installed version, restoring the prior version if the replacement cannot be committed.

- Catalogue maximum: 1 MiB.
- Package file maximum: 8 MiB.
- Online catalogue is cached; if refresh fails, the cached catalogue remains available.
- Online install resolves declared dependencies recursively.
- Offline bundled install and offline ZIP import do not require network access.

## MCU compatibility and build integration

The only production build-enabled and flash-enabled target is **CH32V003F4P6** (RV32EC / ILP32E). The catalog also registers three additional CH32V003 package variants and 28 CH32VM00X ordering codes for resource selection and compile/link diagnostics; their production build and programming gates remain disabled.

Libraries are app-wide and can be installed even when the current project uses another MCU. Target compatibility is enforced during build resolution. For the selected target, the build:
- Compiles project `.c` and `.s` sources.
- Compiles compatible installed-library `.c` and `.s` sources.
- Adds project and library folders to the include search path.
- Links explicitly selected project-local `.a` archives.
- Applies only the restricted linker flags below.
- Fingerprints the project tree, selected libraries, project build configuration, SDK, runtime, Clang resource headers, compiler/native tools, backend recipe and generated firmware before enabling flash.

Project-local static archives must be inside the project root, use a forward-slash relative path, end in `.a`, exist and be no larger than 16 MiB. Custom LLD options are restricted to:
- `-Wl,--wrap=<symbol>`
- `-Wl,--undefined=<symbol>`

Each symbol is limited to a conservative identifier pattern. Arbitrary linker options and external archive paths are rejected.

A package's target list does not add compiler or programmer support for that MCU. Every new target needs its own verified compiler ABI/runtime, SDK/startup/system sources, linker/memory profile, ELF checks and separate device-ID/flash/protection profile. Physical programming must remain disabled until that target passes hardware validation.

## Important verification boundary

Source implementation, JVM tests, CI APK generation, installation on the Realme C55, and physical WCH-LinkE/MCU testing are separate evidence levels. A passing Android build does not prove USB serial loopback or physical flashing. See [Project Control](PROJECT_CONTROL.md) and [Hardware notes](HARDWARE.md) for current evidence and pending device checks.
