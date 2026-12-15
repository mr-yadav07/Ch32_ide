# CH32 Studio — Project Workspace and Library Manager

Registry maintenance instructions: [Maintaining the CH32 Studio library registry](MAINTAINING_LIBRARY_REGISTRY.md).

## Project workspace

Projects live in the app-private `filesDir/projects/<project-name>/` directory. They are available offline and are not tied to an Android public-storage path.

Each project contains:
- `main.c` — required entry-point source.
- `.ch32project.json` — project schema, target ID and project metadata.
- Any user-created source, header, assembly, include or resource folders.

The Project Files panel supports nested folders, new files, open/edit, save, rename and delete. The reserved project metadata and `main.c` entry are protected from deletion/rename so the starter build remains recoverable. Paths are normalized and checked against the canonical project root to prevent parent-directory traversal.

Project ZIP export creates one top-level project folder and preserves nested files and `.ch32project.json`. Import accepts that format, validates paths, limits extraction to 512 files, 8 MiB per file and 64 MiB total, and requires `main.c` at the imported project root. Imported projects receive a collision-free name.

## Library storage and installation

Installed libraries are stored globally under:

```text
filesDir/libraries/<library-id>/<version>/
```

They are therefore reusable by multiple projects and survive app restarts. The current build integration includes compatible installed headers and compiles installed `.c` source files automatically. Static archives and arbitrary linker flags are not automatically linked in this first package-manager iteration.

### Offline package sources

The APK contains an offline catalogue at `assets/offline-libraries/index.json`. Each bundled package declares:
- stable package ID and version
- name, description and licence
- compatible target IDs (or `*` for portable code)
- dependencies
- installed file paths and SHA-256 digests

The bundled `Embedded C Helpers` package is a portable example that can be installed without internet access.

Users can also import an offline ZIP from Android storage. The ZIP must contain `library.json` at its root. Its example manifest is:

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

Put the library's headers and C sources beside the manifest, for example `include/my_driver.h` and `src/my_driver.c`. The installer calculates SHA-256 for each imported file, validates every relative path, checks dependencies and only commits the package after extraction succeeds. Import limits are 256 files, 8 MiB per file and 32 MiB total.

### Online package catalogue

The online index is fetched over HTTPS from:

`https://raw.githubusercontent.com/mr-yadav07/Ch32_ide/audit/target-toolchain/library-registry/index.json`

Each package file must declare an HTTPS URL and a 64-character SHA-256 digest. The installer:
1. Downloads the index over HTTPS.
2. Validates the catalogue schema and package metadata.
3. Downloads package files with per-file size limits.
4. Verifies every SHA-256.
5. Extracts to a private staging directory.
6. Atomically replaces the installed package only after verification.

Package dependencies are installed before the dependent package. Cyclic dependencies, unsupported target IDs, unsafe paths and digest mismatches are rejected.

Online installation requires internet access. Offline bundled install and user ZIP import do not.

## MCU selection and backend availability

Each project stores its own MCU target in `.ch32project.json`. The editor and new-project flow expose the target-profile selector. Target profiles are centralized in `McuTargetProfiles`; a profile is selectable only after its complete compiler/SDK backend is packaged.

**Current selectable/buildable target:** CH32V003F4P6 (RV32EC / ILP32E). Other CH32 devices are not yet enabled. Imported projects that name an unsupported target are not silently built with CH32V003 settings; the build runner rejects them until a matching backend is added.

Adding a new target requires, at minimum, the correct compiler architecture/ABI flags, startup and system sources, device headers, linker script and memory limits, ELF validation rules, and a matching programmer/flash profile. Adding a library catalogue entry alone does not add MCU toolchain support.

## Build integration in this iteration

The existing CH32V003 build path remains the active compiler target. The build now:
- compiles every project `.c` and `.s` source file;
- adds project and installed-library directories to the include search path;
- compiles installed library `.c` files alongside project sources;
- hashes project source/header/linker inputs and installed-library inputs into build manifest format 2;
- refuses flashing if project or installed-library inputs changed after the last build.

The current WCH-LinkE flashing implementation still only accepts CH32V003F4P6. Per-project dependency selection is implemented through exact library-version pins; project-local static archives and restricted linker flags are stored with the project and included in build-manifest verification. Multi-chip target SDK/compiler/programmer profiles remain separate engineering milestones; this workspace/library work does not enable flashing other CH32 chips.

## ZIP formats

A project ZIP exported by CH32 Studio uses a single top-level folder:

```text
MyProject/
├── .ch32project.json
├── main.c
├── include/
└── src/
```

Import also accepts a flat archive containing `main.c` at the ZIP root. Archives with multiple candidate top-level project folders are rejected rather than guessed.

An offline library ZIP uses a root `library.json` manifest:

```text
my-library.zip
├── library.json
├── include/
│   └── my_library.h
└── src/
    └── my_library.c
```

The package importer computes SHA-256 for every extracted library file, so the library manifest does not need to carry precomputed hashes. A library ID/version is installed only after all files and declared compatibility/dependencies have passed validation.
