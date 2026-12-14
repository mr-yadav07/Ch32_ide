# CH32 Studio — Project workspace and library manager

## Project workspace

Projects live under the app-private `filesDir/projects/<project-id>/` directory. A new project contains:

- `main.c`: project entry point for the current CH32V003 target.
- `src/`: additional C source files.
- `include/`: project headers.
- `README.md`: project notes.

The Files tab provides nested-folder navigation, file/folder creation, text-file opening, editing through the Editor tab, save and recursive delete. Paths are canonicalized and constrained to the selected project directory. The text editor has a 2 MB per-file limit. Binary files are not opened as text.

The compiler builds every `.c` source file found inside the project workspace. Project root, nested header folders and installed library include/src folders are added to the include search path. C++ compilation is not enabled by this first implementation.

## Offline library installation

Bundled packages are described by:

`app/src/main/assets/library-catalog/registry.json`

Package files are bundled under:

`app/src/main/assets/offline-libraries/<package-id>/`

The Library Manager verifies the SHA-256 hash of every package file before installing it into:

`filesDir/libraries/<package-id>/`

The starter offline package is `ch32studio-utils`, a small header-only C helper library.

## Online library installation

The online catalogue URL is:

`https://raw.githubusercontent.com/mr-yadav07/Ch32_ide/main/packages/registry.json`

Each package entry specifies an ID, name, version, description and a list of files. Each file declares a repository-relative destination path, an approved HTTPS raw-content URL and a SHA-256 digest.

The installer:
1. Refreshes the registry and caches the last valid response.
2. Allows HTTPS downloads only from `raw.githubusercontent.com`.
3. Enforces registry, file, package and file-count limits.
4. Rejects absolute paths, path traversal and duplicate package IDs.
5. Downloads into a temporary staging directory.
6. Verifies every file hash before activation.
7. Replaces the installed package only after the staged package is complete.

Online registry updates are available after the corresponding package index is merged into the repository's `main` branch. The bundled offline package remains available without a network connection.

## Build integration and firmware freshness

Installed package `include/` and `src/` directories are automatically included in the current CH32V003 C build. Installed package `.c` files are compiled and linked with the project.

Build manifests now bind:
- Main source file.
- All project C/header/assembly include files used by the workspace digest.
- All installed library package contents.
- ELF, HEX and BIN output hashes.
- Target identity and flash base.

Any project source/header edit or library install/update/removal invalidates the prior firmware manifest. Flashing requires a new successful build and matching readback-ready firmware.

## Current limits

- The active compiler target is CH32V003F4P6 (RV32EC / ILP32E).
- The active WCH-LinkE programmer still supports only the verified CH32V003F4P6 ID.
- Other MCU families, C++ projects, arbitrary package archive imports, package signatures and external library registries are not claimed by this feature.
- Android CI build and physical device tests are separate validation stages.
