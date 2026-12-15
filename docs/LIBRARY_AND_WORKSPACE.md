# CH32 Studio — Project Workspace and Library Manager

## Current support boundary

- **Build and Flash target:** CH32V003F4P6 only (RV32EC / ILP32E).
- **Project languages:** C and assembly sources (`.c`, `.s`). C++ project/runtime support is not enabled.
- **Workspace:** app-private and available offline.
- **Libraries:** installed once per app; project version pins select which compatible installed version is used.

A library package or MCU selector entry does not create a compiler or programmer backend for another MCU.

## Project workspace

Projects are stored under `filesDir/projects/<project-name>/`. Each project has:

- `main.c` — required entry source.
- `.ch32project.json` — project target and build settings.
- User-created source, header, assembly, include and resource files.

The Files panel supports nested folder/file creation, opening, save, rename and delete. Paths are canonicalized and checked against the project root. The entry point `main.c` and root project metadata cannot be renamed or deleted.

### Editor limits

- Built-in text editor read/write limit: **2 MiB per file**.
- Project ZIP: up to **512 files**, **16 MiB per file**, **64 MiB aggregate uncompressed data**.
- ZIP import rejects duplicate paths, absolute paths, backslashes, dot/parent segments and entries that escape the staging root.
- An imported project must contain `main.c` at the archive root or inside exactly one top-level project folder.
- Project ZIP export preserves project metadata and nested files. Export is subject to the same file-count and size bounds.

If `main.c` cannot be read by the 2 MiB editor, the editor disables editing/build/autosave for that entry rather than silently treating it as empty source. Use the project ZIP export to preserve it, or import a replacement source file.

## Project build settings

The project metadata stores:

- `libraryVersions`: exact installed library version pins by package ID.
- `staticArchives`: project-local `.a` archives.
- `linkerFlags`: an allowlisted set of LLD symbol options.

Limits enforced by the workspace/build path:

- At most 128 library pins.
- At most 32 static archives; each must be project-local, non-empty and no larger than 16 MiB.
- At most 32 linker flags, restricted to `-Wl,--wrap=<symbol>` and `-Wl,--undefined=<symbol>`.
- Archive paths must use forward slashes and remain inside the selected project.

Unsupported linker options, external archive paths and invalid pins are rejected before compilation.

## Library storage and compatibility

Installed packages are stored globally under:

```text
filesDir/libraries/<library-id>/<version>/
```

The installed library store is app-wide. Build resolution groups installed packages by ID and selects **one version per ID**:

1. An exact project pin is used only when that installed version supports the selected MCU.
2. An incompatible or missing explicit pin fails closed.
3. Without a pin, incompatible versions are filtered out first; the highest compatible semantic version is selected.
4. An unpinned package with no compatible installed version is omitted from the active build.

This prevents duplicate versions of the same package from being compiled into one firmware image.

### Offline package sources

The APK includes `assets/offline-libraries/index.json` and its bundled example package. Offline catalogue installs resolve declared dependencies recursively.

A user-provided offline ZIP must contain a root `library.json` manifest with package ID, name, version, licence, targets and dependencies. Dependencies declared by a user ZIP must already be installed before that ZIP is imported.

Offline ZIP import limits:

- Up to 256 package files plus the root manifest.
- 8 MiB per file.
- 32 MiB aggregate uncompressed data.

The importer rejects duplicate/unsafe paths, the internal package metadata filename, missing dependencies and malformed package metadata. It computes SHA-256 digests for imported files before staged installation.

### Online catalogue and downloads

The active catalogue endpoint is:

`https://raw.githubusercontent.com/mr-yadav07/Ch32_ide/audit/deep-completion/library-registry/index.json`

Online catalogue size is limited to 1 MiB; each downloaded package file is limited to 8 MiB. Every package file must declare a 64-character SHA-256 digest and is checked before install.

Downloads use HTTPS with bounded connect/read timeouts. Redirects are followed manually, allow HTTPS destinations only, and stop after five redirects. The online catalogue cache is replaced atomically. If refresh fails, the cached catalogue remains available and offline packages are unaffected.

Online refresh/install requires internet access. Bundled offline install and ZIP import do not.

## Build integration and firmware freshness

The CH32V003 build compiles all project and selected-library C/assembly source files and adds project/library folders to the include search path. Project-local static archives and the restricted LLD flags are passed to the linker.

A successful build writes `.ch32-build-manifest` format **5**. The manifest binds:

- Project tree and selected installed library contents.
- Project build settings and the selected backend recipe.
- CH32 SDK, compiler runtime and Clang resource headers.
- Bundled Android compiler/linker/objcopy/inspection tools.
- The installed CH32 Studio package identity/revision.
- ELF, Intel HEX and raw BIN output hashes.

The build hashes project, library, SDK, runtime, Clang resources, native tools and app identity both before and after compilation. If any of these inputs changes during the build, CH32 Studio does not issue a flashable manifest. Flash-time verification rechecks all recorded fingerprints and output hashes; stale or modified artifacts are rejected. Older manifest formats require a fresh build.

Build cancellation is checked through the compile/link/export flow and immediately before manifest/finalization. A cancelled or invalidated build is not flashable.

## Target support

The only build-enabled and flash-enabled MCU profile is **CH32V003F4P6**. Other CH32 families remain research candidates. A new target needs its exact ABI/runtime, WCH SDK/startup sources, linker memory map, ELF checks and a separately validated device-ID/flash/protection profile. It must not be enabled by adding a dropdown entry alone.

See [Project control and recovery notes](PROJECT_CONTROL.md) for the evidence rules and next engineering priorities.
