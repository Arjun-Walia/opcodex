<!-- Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 -->

# Opcodex

A local desktop workbench for reverse engineering.

Verify this ZIP against its SHA-256 file, extract into a fresh directory and run `opcodexRun.bat` on Windows or `./opcodexRun` on Linux/macOS. Portable packages require a supported 64-bit JDK 21 or newer. The native Windows MSI and Linux Debian installers include their own Java runtimes.

The Windows MSI opens the new desktop. The portable launchers and Linux installer open the Java workbench. Menus and interface options differ between them. Back up projects before changing previews. See RELEASE_NOTES.md for current release status.

The manifest `opcodex-release.json` records version, platform and source/component provenance. Product settings are separate from other applications' settings. The `OPCODEX_MAXMEM` and `OPCODEX_JAVA_OPTIONS` environment variables configure portable launches.

Website: https://opcodex.xyz · Source/issues: https://github.com/Arjun-Walia/opcodex

See RELEASE_NOTES.md for preview scope and validation limits. This is a development preview, not final v1. License terms, required attribution and modifications are included in LICENSE, NOTICE, licenses/, THIRD_PARTY_NOTICES.md and MODIFICATIONS.md.
