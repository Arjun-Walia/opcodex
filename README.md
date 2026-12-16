<!-- OPCODEX: product presentation. Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 -->

<p align="center"><picture><source media="(prefers-color-scheme: dark)" srcset="opcodex/branding/mark-dark-surface.svg"><img src="opcodex/branding/mark-light-surface.svg" width="104" alt="Opcodex"></picture></p>
<h1 align="center">Opcodex</h1>
<p align="center">A focused desktop workbench for reverse engineering.</p>
<p align="center"><a href="https://opcodex.xyz">Website</a> · <a href="https://github.com/Arjun-Walia/opcodex/releases">Releases</a> · <a href="https://github.com/Arjun-Walia/opcodex/issues">Issues</a> · <a href="CONTRIBUTING.md">Contribute</a></p>

Work with binaries, disassembly, decompiled code, symbols and graphs in one local workspace. Keep projects on your machine, extend the workbench with scripts, and choose a matched light or dark interface.

## Try Community on Windows

[Download instructions](https://opcodex.xyz/download/) · [Published Windows alpha](https://github.com/Arjun-Walia/opcodex/releases/tag/v1.0.0-alpha.2) · [First analysis](https://opcodex.xyz/docs/getting-started/first-analysis/)

The public preview is **1.0.0-alpha.2**, installer **0.1.13** for Windows 10 and 11 x64. Verify the MSI with its matching SHA-256 file before opening it. This preview is unsigned. It installs for your user and bundles Java. The desktop needs Microsoft WebView2. GitHub source archives contain source code only.

This branch prepares **1.0.0-alpha.3**, installer **0.1.15**. Read the [candidate notes](docs/releases/1.0.0-alpha.3.md) for the changes and remaining checks.

Create or open a project, import a program you are authorized to inspect, and review the linked functions, code and graph views. The Windows desktop also includes an integrated terminal, optional agent connections, a CLI and an MCP server. Keep backups of your projects when evaluating a preview.

## Build from source

Follow [Building](docs/BUILDING.md) for dependencies and native toolchains. For the Windows MSI, use JDK 25, Rust, Node.js, the Windows build tools and WiX 5 with its UI and Util extensions.

~~~powershell
.\gradlew.bat -I gradle/support/fetchDependencies.gradle
.\gradlew.bat testOpcodex
.\gradlew.bat buildOpcodexInstaller
~~~

Output goes to the build/releases directory. The Windows MSI contains the new desktop. Portable archives and the Linux installer currently use the Java workbench. Check the [release process](docs/releases/RELEASING.md) before distributing a build.

## License

Opcodex additions are Apache-2.0. Included components retain their original terms. [LICENSE](LICENSE), [NOTICE](NOTICE), [third-party notices](THIRD_PARTY_NOTICES.md) and [modifications](MODIFICATIONS.md) provide the required terms, attribution and change records.
