<!-- Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 -->

# Opcodex modifications

Baseline: Ghidra_12.1.4_build, commit `8b6bbb857accdfa20dc5b2f5dea471178c2e9fbc`. Date: 2026-10-20. Product: Opcodex 1.0.0-alpha.2.

All paths below are modified upstream files and carry an `OPCODEX:` marker (text or embedded image metadata). Original headers remain intact. The original stable LICENSE, NOTICE, dependency notices, engine, decompiler, loader, processor and program database implementation remain unchanged. New files live under opcodex/, docs/, .github/, ui-assets/ and original-brand UI resource/class paths; their notices supplement upstream licensing.

| Upstream file | Modification |
|---|---|
| `Ghidra/Features/FunctionGraph/src/main/java/ghidra/app/plugin/core/functiongraph/graph/vertex/ListingGraphComponentPanel.java` | Flat themed node boundaries; retain graph interactions, listing content and grouping. |
| `Ghidra/Features/FunctionGraph/src/main/java/ghidra/app/plugin/core/functiongraph/graph/vertex/GroupedFunctionGraphComponentPanel.java` | Flat themed node boundaries; retain graph interactions, listing content and grouping. |
| `Ghidra/Framework/Docking/src/test/java/docking/widgets/tab/GTabPanelTest.java` | Keep overflow tests deterministic across product fonts by sizing from the tab strip. |
| `Ghidra/Framework/Help/src/test/java/help/HelpBuildUtilsTest.java` | Assert that runtime help references resolve the current refresh artwork. |
| `Ghidra/Framework/Docking/build.gradle` | Declare the existing audited JNA version for Windows shell file selection. |
| `Ghidra/Framework/Docking/Module.manifest` | Retain Apache 2.0 dependency notices for native picker support. |
| `Ghidra/Framework/Docking/src/main/java/docking/widgets/filechooser/GhidraFileChooser.java` | Use Windows Common Item Dialog for supported local files and folders; preserve virtual models, custom filters and cancellation. |
| `Ghidra/Framework/Gui/src/main/java/ghidra/util/filechooser/GhidraFileFilter.java` | Optional exact native filter patterns; existing filters retain custom-model behavior. |
| `Ghidra/Framework/Gui/src/main/java/ghidra/util/filechooser/ExtensionFileFilter.java` | Export exact extension patterns for the native picker. |
| `Ghidra/Framework/Docking/src/main/java/docking/framework/AboutDialog.java` | Flat About surface with consistent dialog padding. |
| `Ghidra/Framework/Docking/src/main/java/docking/DialogComponentProvider.java` | Padded, flat dialog surfaces in product themes; retain dialog behavior. |
| `Ghidra/Framework/Docking/src/main/java/docking/SplitPanel.java` | Visible resize grips, hover feedback and a 10px drag target; retain docking geometry and support equal sizes on double-click. |
| `Ghidra/Framework/Docking/src/main/java/ghidra/util/task/ChompingBitsAnimationPanel.java` | Replace the animated mascot with an indeterminate progress bar; retain the public compatibility class and task lifecycle. |
| `Ghidra/Framework/Docking/src/main/java/docking/ComponentNode.java` | Flat pane boundaries in product themes; retain original borders in other themes. |
| `Ghidra/Framework/Docking/src/main/java/docking/StatusBar.java` | Quiet status strip with readable spacing instead of sunken boxes. |
| `Ghidra/Framework/Docking/src/main/java/docking/widgets/tabbedpane/DockingTabRenderer.java` | Compact vector close controls and text-only provider tabs for product themes. |
| `Ghidra/Framework/Docking/src/main/java/docking/ComponentPlaceholder.java` | Short navigator tab labels; preserve technical provider names and persisted identity. |
| `Ghidra/Framework/Docking/src/main/java/docking/menu/MultipleActionDockingToolbarButton.java` | Preserve dropdown actions with flat chrome and vector disabled icons. |
| `Ghidra/Framework/Docking/src/main/java/docking/menu/ToolBarManager.java` | Focused toolbars, vector action sizing and flat panel chrome; preserve command dispatch and docking identities. |
| `Ghidra/Framework/Docking/src/main/java/docking/menu/ToolBarItemManager.java` | Focused toolbars, vector action sizing and flat panel chrome; preserve command dispatch and docking identities. |
| `Ghidra/Framework/Docking/src/main/java/docking/DockableToolBarManager.java` | Focused toolbars, vector action sizing and flat panel chrome; preserve command dispatch and docking identities. |
| `Ghidra/Framework/Docking/src/main/java/docking/widgets/EmptyBorderButton.java` | Focused toolbars, vector action sizing and flat panel chrome; preserve command dispatch and docking identities. |
| `Ghidra/Framework/Docking/src/main/java/docking/GenericHeader.java` | Focused toolbars, vector action sizing and flat panel chrome; preserve command dispatch and docking identities. |
| `.github/ISSUE_TEMPLATE/bug_report.md` | Provide Opcodex contribution and issue guidance with this repository as the destination. |
| `.github/ISSUE_TEMPLATE/feature_request.md` | Provide Opcodex contribution and issue guidance with this repository as the destination. |
| `.github/ISSUE_TEMPLATE/question.md` | Provide Opcodex contribution and issue guidance with this repository as the destination. |
| `CONTRIBUTING.md` | Provide Opcodex contribution and issue guidance with this repository as the destination. |
| `Ghidra/Configurations/Public_Release/src/main/resources/UserAgreement.html` | Product document title; preserve upstream agreement and usage terms. |
| `Ghidra/Configurations/Public_Release/src/main/resources/defaultTools/CodeBrowser.tool` | Product-facing identity and focused default workspace; retain technical classes, help anchors and data formats. |
| `Ghidra/Configurations/Public_Release/src/main/resources/splash.txt` | Use a concise product-only About summary; complete original terms and attribution remain in the included LICENSE, NOTICE and third-party notices. |
| `Ghidra/Debug/Debugger/certification.manifest` | Register original Apache-2.0 artwork, theme assets and the inherited modern Debugger layout in the distribution license audit. |
| `Ghidra/Features/Base/certification.manifest` | Register original Apache-2.0 artwork and theme assets in the distribution license audit. |
| `Ghidra/Features/Base/data/base.icons.theme.properties` | OPCODEX: retain stable classic artwork mappings without affecting modern theme overrides. |
| `Ghidra/Features/Base/src/main/help/help/TOC_Source.xml` | Rebrand visible help tree labels; preserve all technical IDs, anchor targets and links. |
| `Ghidra/Features/Base/src/main/help/help/topics/Misc/Welcome_to_Ghidra_Help.htm` | Use product-facing help-home text and original identity while retaining existing anchors. |
| `Ghidra/Features/Base/src/main/java/ghidra/GhidraRun.java` | Product-facing desktop/menu/dialog identity; retain technical classes, help anchors and data formats. |
| `Ghidra/Features/Base/src/main/java/ghidra/app/plugin/core/archive/ArchiveDialog.java` | Product-facing desktop/menu/dialog identity; retain technical classes, help anchors and data formats. |
| `Ghidra/Features/Base/src/main/java/ghidra/app/plugin/core/archive/RestoreDialog.java` | Product-facing desktop/menu/dialog identity; retain technical classes, help anchors and data formats. |
| `Ghidra/Features/Base/src/main/java/ghidra/app/plugin/core/totd/TipOfTheDayPlugin.java` | Make the workspace the first-run surface; preserve saved tip preferences and Help access. |
| `Ghidra/Features/Base/src/main/java/ghidra/app/plugin/runtimeinfo/VersionInfoPanel.java` | Show product version and technical engine compatibility without an engine-brand headline. |
| `Ghidra/Features/Base/src/main/java/ghidra/framework/main/GhidraApplicationInformationDisplayFactory.java` | Product-facing desktop/menu/dialog identity; retain technical classes, help anchors and data formats. |
| `Ghidra/Features/Base/src/main/java/ghidra/framework/main/InfoPanel.java` | Use original themed identity and product-only version presentation; retain complete legal files. |
| `Ghidra/Framework/Docking/certification.manifest` | Register original Apache-2.0 artwork and theme assets in the distribution license audit. |
| `Ghidra/Framework/Docking/data/docking.theme.properties` | OPCODEX: preserve the original classic icon mappings; modern theme bindings remain isolated. |
| `Ghidra/Framework/Docking/src/main/java/docking/help/HelpManager.java` | Product-facing desktop/menu/dialog identity; retain technical classes, help anchors and data formats. |
| `Ghidra/Framework/Gui/certification.manifest` | Register original Apache-2.0 artwork and theme assets in the distribution license audit. |
| `Ghidra/Framework/Gui/data/gui.theme.properties` | OPCODEX: restore the original stable theme defaults for Classic; modern themes explicitly bind their own icons and colors. |
| `Ghidra/Framework/Gui/src/main/java/generic/theme/ThemeManager.java` | Use Opcodex Dark for new profiles; saved theme preferences retain precedence. |
| `Ghidra/Framework/Gui/src/main/java/generic/theme/laf/FlatLookAndFeelManager.java` | Install product-theme sizing after FlatLaf loading and before component refresh. |
| `Ghidra/Framework/Project/data/project.theme.properties` | OPCODEX: preserve original Classic resource mappings alongside independent modern bindings. |
| `Ghidra/Framework/Project/src/main/java/ghidra/framework/main/AcceptUrlContentTask.java` | Product-facing desktop/menu/dialog identity; retain technical classes, help anchors and data formats. |
| `Ghidra/Framework/Project/src/main/java/ghidra/framework/main/EditPluginPathDialog.java` | Product-facing desktop/menu/dialog identity; retain technical classes, help anchors and data formats. |
| `Ghidra/Framework/Project/src/main/java/ghidra/framework/main/FileActionManager.java` | Product-facing identity and New/Open/Save Project toolbar access using the existing commands; retain technical classes, help anchors and data formats. |
| `Ghidra/Framework/Project/src/main/java/ghidra/framework/main/FrontEndPlugin.java` | Add welcome/project cards using existing Create/Open commands, cleaner spacing and product wording. |
| `Ghidra/Framework/Project/src/main/java/ghidra/app/plugin/gui/ThemeManagerPlugin.java` | Product-facing theme descriptions; retain plugin identifiers and theme commands. |
| `Ghidra/Framework/Project/src/main/java/ghidra/framework/main/FrontEndTool.java` | Use product wording; new profiles start in the workspace while saved startup preferences remain respected. |
| `Ghidra/Framework/Project/src/main/java/ghidra/framework/main/ImportGhidraToolsDialog.java` | Product-facing desktop/menu/dialog identity; retain technical classes, help anchors and data formats. |
| `Ghidra/Framework/Project/src/main/java/ghidra/framework/main/ProjectToolBar.java` | Use a quiet inset and consistently sized, labelled startup-tool tiles without changing launch behavior. |
| `Ghidra/Framework/Project/src/main/java/ghidra/framework/main/RepositoryChooser.java` | Product-facing desktop/menu/dialog identity; retain technical classes, help anchors and data formats. |
| `Ghidra/Framework/Project/src/main/java/ghidra/framework/main/ToolActionManager.java` | Product-facing desktop/menu/dialog identity; retain technical classes, help anchors and data formats. |
| `Ghidra/Framework/Project/src/main/java/ghidra/framework/main/UserAgreementDialog.java` | Product-facing desktop/menu/dialog identity; retain technical classes, help anchors and data formats. |
| `Ghidra/Framework/Project/src/main/java/ghidra/framework/main/projectdata/actions/VersionControlAction.java` | Product-facing desktop/menu/dialog identity; retain technical classes, help anchors and data formats. |
| `Ghidra/Framework/Project/src/main/java/ghidra/framework/main/wizard/project/SelectProjectPanel.java` | Product-facing desktop/menu/dialog identity; retain technical classes, help anchors and data formats. |
| `Ghidra/Framework/Project/src/main/java/ghidra/framework/plugintool/PluginTool.java` | Product-facing desktop/menu/dialog identity; retain technical classes, help anchors and data formats. |
| `Ghidra/Framework/Project/src/main/java/ghidra/framework/plugintool/dialog/PluginManagerComponent.java` | Display Opcodex Core while preserving the persisted plugin-package identifier. |
| `Ghidra/RuntimeScripts/Windows/support/ghidra.ico` | Replace inherited product/tool artwork with original Opcodex exports; retain legacy filenames for callers and embed modification metadata. |
| `Ghidra/RuntimeScripts/certification.manifest` | Register original Apache-2.0 artwork and theme assets in the distribution license audit. |
| `Ghidra/application.properties` | Product name, release identity and independent version; engine/API version remains 12.1.4. |
| `README.md` | Replace upstream project marketing/install instructions with Opcodex status, downloads, build, releases and attribution. |
| `build.gradle` | Apply isolated Opcodex packaging/test tasks; retain upstream distribution tasks. |
| `Ghidra/Framework/Gui/src/main/java/resources/ResourceManager.java` | OPCODEX: adapt explicitly registered built-in filenames to live vectors while preserving URL identity, dimensions, user images and other themes; preserve vector scaling and disabled opacity through ImageIcon APIs. |
| `Ghidra/Framework/Gui/src/main/java/resources/icons/ReflectedIcon.java` | OPCODEX: paint reflected original vectors at device scale, retaining legacy reflection behavior for other images. |
| `Ghidra/Features/FunctionGraph/src/main/java/ghidra/app/plugin/core/functiongraph/graph/vertex/SetVertexMostRecentColorAction.java` | OPCODEX: replace the raised color swatch with an outline palette and current-color underline, keeping every color action. |

| `Ghidra/Configurations/Public_Release/certification.manifest` | OPCODEX: address release-test findings in presentation and interaction while retaining original APIs, feature registration and license headers. |

| `Ghidra/Features/Base/src/main/help/help/topics/GhidraScriptMgrPlugin/GhidraScriptMgrPlugin.htm` | OPCODEX: address release-test findings in presentation and interaction while retaining original APIs, feature registration and license headers. |

| `Ghidra/Features/Base/src/main/java/ghidra/app/plugin/core/console/ConsoleComponentProvider.java` | OPCODEX: address release-test findings in presentation and interaction while retaining original APIs, feature registration and license headers. |

| `Ghidra/Features/Base/src/main/java/ghidra/app/plugin/core/navigation/ProviderNavigationPlugin.java` | OPCODEX: address release-test findings in presentation and interaction while retaining original APIs, feature registration and license headers. |

| `Ghidra/Features/Base/src/main/java/ghidra/app/plugin/core/progmgr/AbstractUndoRedoAction.java` | OPCODEX: address release-test findings in presentation and interaction while retaining original APIs, feature registration and license headers. |

| `Ghidra/Features/Base/src/main/java/ghidra/app/plugin/core/references/ExternalReferencesProvider.java` | OPCODEX: address release-test findings in presentation and interaction while retaining original APIs, feature registration and license headers. |

| `Ghidra/Features/Base/src/main/java/ghidra/app/plugin/core/scalartable/ScalarSearchDialog.java` | OPCODEX: address release-test findings in presentation and interaction while retaining original APIs, feature registration and license headers. |

| `Ghidra/Features/Base/src/main/java/ghidra/app/plugin/core/strings/DefinedStringsProvider.java` | OPCODEX: address release-test findings in presentation and interaction while retaining original APIs, feature registration and license headers. |

| `Ghidra/Features/Base/src/main/java/ghidra/app/plugin/core/totd/TipOfTheDayDialog.java` | OPCODEX: address release-test findings in presentation and interaction while retaining original APIs, feature registration and license headers. |

| `Ghidra/Features/Base/src/main/java/ghidra/plugins/importer/tasks/ImportBatchTask.java` | OPCODEX: address release-test findings in presentation and interaction while retaining original APIs, feature registration and license headers. |

| `Ghidra/Features/Base/src/main/resources/ghidra/app/plugin/core/totd/tips.txt` | OPCODEX: address release-test findings in presentation and interaction while retaining original APIs, feature registration and license headers. |

| `Ghidra/Features/DecompilerDependent/src/main/help/help/topics/DecompilerTaint/DecompilerTaint.html` | OPCODEX: address release-test findings in presentation and interaction while retaining original APIs, feature registration and license headers. |

| `Ghidra/Features/PyGhidra/src/main/java/ghidra/pyghidra/PyGhidraScriptProvider.java` | OPCODEX: address release-test findings in presentation and interaction while retaining original APIs, feature registration and license headers. |

| `Ghidra/Features/PyGhidra/src/main/java/ghidra/pyghidra/interpreter/PyGhidraInterpreter.java` | OPCODEX: address release-test findings in presentation and interaction while retaining original APIs, feature registration and license headers. |

| `Ghidra/Framework/Docking/src/main/java/docking/DetachedWindowNode.java` | OPCODEX: address release-test findings in presentation and interaction while retaining original APIs, feature registration and license headers. |

| `Ghidra/Framework/Docking/src/main/java/docking/DockingWindowManager.java` | OPCODEX: address release-test findings in presentation and interaction while retaining original APIs, feature registration and license headers. |

| `Ghidra/Framework/Docking/src/main/java/docking/RootNode.java` | OPCODEX: address release-test findings in presentation and interaction while retaining original APIs, feature registration and license headers. |

| `Ghidra/Framework/Docking/src/main/java/docking/theme/gui/ThemeValueEditor.java` | OPCODEX: address release-test findings in presentation and interaction while retaining original APIs, feature registration and license headers. |

| `Ghidra/Framework/Docking/src/main/java/docking/widgets/filter/FilterTextField.java` | OPCODEX: address release-test findings in presentation and interaction while retaining original APIs, feature registration and license headers. |

| `Ghidra/Framework/Docking/src/main/java/docking/widgets/table/GTableFilterPanel.java` | OPCODEX: address release-test findings in presentation and interaction while retaining original APIs, feature registration and license headers. |

| `Ghidra/Framework/Docking/src/main/java/docking/widgets/tree/GTree.java` | OPCODEX: address release-test findings in presentation and interaction while retaining original APIs, feature registration and license headers. |

| `Ghidra/Framework/FileSystem/src/main/java/ghidra/framework/store/local/LocalFileSystem.java` | OPCODEX: address release-test findings in presentation and interaction while retaining original APIs, feature registration and license headers. |

| `Ghidra/Framework/Gui/src/main/java/generic/theme/ApplicationThemeManager.java` | OPCODEX: address release-test findings in presentation and interaction while retaining original APIs, feature registration and license headers. |

| `Ghidra/Framework/Gui/src/main/java/generic/theme/ThemePreferences.java` | OPCODEX: address release-test findings in presentation and interaction while retaining original APIs, feature registration and license headers. |

| `Ghidra/Framework/Project/src/main/java/ghidra/framework/data/DefaultProjectData.java` | OPCODEX: address release-test findings in presentation and interaction while retaining original APIs, feature registration and license headers. |

| `Ghidra/Framework/Docking/src/main/java/docking/widgets/filter/FilterOptions.java` | OPCODEX: distinguish tree/category filter controls from table filter controls; preserve match mode and inversion badges. |
| `Ghidra/Framework/Docking/src/main/java/docking/widgets/tree/DefaultGTreeFilterProvider.java` | OPCODEX: distinguish tree/category filter controls from table filter controls; preserve match mode and inversion badges. |
| `Ghidra/Framework/Docking/src/main/java/docking/widgets/tree/GTreeFilterFactory.java` | OPCODEX: distinguish tree/category filter controls from table filter controls; preserve match mode and inversion badges. |

| `Ghidra/Framework/Gui/src/main/java/generic/util/image/ImageUtils.java` | OPCODEX: keep themed/vector sources live through transparent icon transforms; preserve opacity and original bitmap behavior. |

## Verification and release evidence

See [docs/releases/VERIFICATION.md](docs/releases/VERIFICATION.md) for exact commands/results and [release notes](docs/releases/1.0.0-alpha.1.md) for scope. Commit identities for this change series are in Git history and the release build manifests. No successful build, platform launch or published release is implied by this inventory.

| `Ghidra/Framework/Docking/src/main/java/docking/framework/ApplicationInformationDisplayFactory.java` | OPCODEX: refresh native window branding and improve command hover labels and pointer affordances. |

| `Ghidra/Framework/Docking/src/main/java/docking/menu/DockingToolBarUtils.java` | OPCODEX: refresh native window branding and improve command hover labels and pointer affordances. |

| `Ghidra/Framework/Docking/src/main/java/docking/widgets/button/GButton.java` | OPCODEX: consistent pointer cursors for enabled welcome and dialog buttons. |

| `Ghidra/Debug/Debugger/src/main/java/ghidra/app/plugin/core/debug/gui/breakpoint/DebuggerBreakpointsProvider.java` | OPCODEX: distinguish location-filter controls while preserving matching and inversion settings. |

| `Ghidra/Framework/Docking/src/main/java/docking/help/DockingHelpBroker.java` | OPCODEX: resolve current theme branding for newly opened help windows. |

| `Ghidra/Framework/Docking/src/main/java/docking/DockableComponent.java` | OPCODEX: pass-2 identity, readability and workspace presentation corrections; original APIs and licensing preserved. |

| `Ghidra/Framework/Docking/src/main/java/docking/ErrLogDialog.java` | OPCODEX: pass-2 identity, readability and workspace presentation corrections; original APIs and licensing preserved. |

| `Ghidra/Framework/Docking/src/main/java/docking/widgets/filechooser/FileChooserToggleButton.java` | OPCODEX: pass-2 identity, readability and workspace presentation corrections; original APIs and licensing preserved. |

| `Ghidra/Framework/Utility/src/main/java/ghidra/framework/ApplicationProperties.java` | OPCODEX: pass-2 identity, readability and workspace presentation corrections; original APIs and licensing preserved. |

| `Ghidra/RuntimeScripts/Common/support/launch.properties` | OPCODEX: pass-2 identity, readability and workspace presentation corrections; original APIs and licensing preserved. |

| `Ghidra/RuntimeScripts/Linux/support/launch.sh` | OPCODEX: pass-2 identity, readability and workspace presentation corrections; original APIs and licensing preserved. |

| `Ghidra/Framework/Docking/src/main/java/docking/widgets/filechooser/LocalFileChooserModel.java` | OPCODEX: modern Help presentation and themed local chooser icons; original actions, browsing behavior and notices retained. |

| `Ghidra/Framework/Help/src/main/java/help/GHelpHTMLEditorKit.java` | OPCODEX: modern Help presentation and themed local chooser icons; original actions, browsing behavior and notices retained. |

| `Ghidra/Framework/Docking/src/main/java/docking/actions/dialog/ActionChooserDialog.java` | OPCODEX: Visible ribbon command discovery, cached purpose/menu search and readable availability details; original action runner and Classic chooser retained. |

| `Ghidra/Framework/Docking/src/main/java/docking/actions/dialog/ActionsModel.java` | OPCODEX: Deduplicate ribbon search results and capture original per-action contexts; retain the original chooser behavior by default. |

| `Ghidra/Features/Base/src/main/java/ghidra/app/nav/ListingPanelContainer.java` | OPCODEX: Preserve the original listing/comparison views under an optional session empty-state layer. |

| `Ghidra/Debug/Debugger/src/main/java/ghidra/app/plugin/core/debug/gui/listing/DebuggerListingProvider.java` | OPCODEX: Explain a missing trace in modern themes, driven by real trace activation; retain all original engine operations. |

| `Ghidra/Features/Base/src/main/java/ghidra/app/plugin/core/script/GhidraScriptActionManager.java` | OPCODEX: Name the visible API Reference by purpose while retaining the original documentation target. |

| `Ghidra/Features/Base/src/main/java/ghidra/app/plugin/debug/JavaHelpPlugin.java` | OPCODEX: Follow the renamed API Reference action in help diagnostics. |

| `Ghidra/Features/Base/src/main/java/ghidra/app/util/exporter/GzfExporter.java` | OPCODEX: Present the program archive by format without changing its extension or contents. |


| `Ghidra/Framework/Docking/src/main/java/docking/WindowNode.java` | OPCODEX: Identify text editors in the actual toolbar of the focused tool window. |

| `Ghidra/Framework/Docking/src/main/java/docking/widgets/fieldpanel/FieldPanel.java` | OPCODEX: Keep horizontal wheel scrolling in range and available while hovering over a field. |

| `Ghidra/Framework/Project/src/main/java/ghidra/app/plugin/core/help/AboutDomainObjectUtils.java` | OPCODEX: Label the engine version in summaries while retaining stored metadata keys. |

| `Ghidra/Features/Base/src/main/java/ghidra/app/plugin/core/analysis/AutoAnalysisPlugin.java` | OPCODEX: Re-publish the current code location after analysis so linked panels refresh without moving the cursor. |

| `Ghidra/Features/Base/src/main/java/ghidra/app/plugin/core/interpreter/InterpreterConnection.java` | OPCODEX: Give interpreter integrations an optional display label while keeping their stored title. |
| `Ghidra/Features/Base/src/main/java/ghidra/app/plugin/core/interpreter/InterpreterComponentProvider.java` | OPCODEX: Use the visible console label while retaining the provider identity and Help target. |

| `Ghidra/Framework/Docking/src/main/java/docking/OpcodexWorkspaceRail.java` | OPCODEX: Expose Program Trees directly in the workbench navigation. |

| `Ghidra/Framework/Docking/src/main/java/docking/menu/OpcodexRibbon.java` | OPCODEX: Keep command search distinct and align the ribbon group labels. |

| `Ghidra/Framework/Gui/src/main/java/generic/theme/builtin/OpcodexUi.java` | OPCODEX: Paint rounded panel outlines using existing theme tokens. |

| `Ghidra/Framework/Project/src/main/java/ghidra/framework/main/LogPanel.java` | OPCODEX: Use a flat status presentation in the modern themes. |

| `Ghidra/Framework/Project/src/main/java/ghidra/framework/main/ProjectDataPanel.java` | OPCODEX: Place the existing explorer views inside the project workspace frame. |

| `Ghidra/Framework/Project/src/main/java/ghidra/framework/main/ToolButton.java` | OPCODEX: Frame the existing launch buttons without replacing their commands or drag behavior. |

| `Ghidra/Framework/Project/src/main/java/ghidra/framework/main/WorkspacePanel.java` | OPCODEX: Group the running tools and workspace chooser in one strip. |

| `Ghidra/Framework/Project/src/main/java/ghidra/framework/main/OpcodexProjectWorkspace.java` | OPCODEX: Arrange the real explorer and tool launcher side by side in modern themes. |


## Workspace presets and imported palettes

The shared docking layout registry, workflow, rail, ribbon and reset actions cover Emulator and Version Tracking. The original Emulator default and the stored Classic Version Tracking preset retain the original panel layout. Detached panels use the shared modern frame. Existing action and provider IDs remain in place.

Project domain-file icons use name and extension rules before composing existing status badges. Rename and move operations invalidate the cached icons. The MIT rules and distribution notice accompany the source and packaged licenses.

Theme Import accepts standalone VS Code palette files. The desktop theme manager composes imported color overrides on an Opcodex base theme. The built-in themes keep their existing colors and assets.

## Fourth-audit follow-up

The project wizard honors the step's preferred focus field. Listing comments wrap by default and retain the existing display option. About shows engine compatibility and source revision. The Debugger publishes its module mapping service through the normal plugin registration path. Opcodex Classic retains the original palette, assets and layout under the product name.

The release build stages both checksum-pinned Eclipse plugin archives from the matching upstream binary distribution. The Java launcher regression test builds its own sample class.

The SSH GDB launcher incorporates the upstream GP-7332 correction for escaping the target image passed to the remote command. [Upstream fix](https://github.com/NationalSecurityAgency/ghidra/commit/3468bc5120e30e05a99d3e2eff2c6ef2a3911abc)

Native theme ZIP import validates entry counts, uncompressed sizes and icon destinations before extraction. Theme names are checked before creating a settings file. This protects the theme import path. Extension extraction and shared-server TLS still require their own security review.

The BSim query tests generate two x86 functions and keep the existing query assertions. Surface colors initialize on first use so headless resource loading can complete without re-entering theme initialization.

## Engine host, CLI and MCP (milestone 1 of the new front end)

The engine host is a new module, `Ghidra/Features/OpcodexEngine`. It uses the existing headless application, project, loader, auto-analysis, decompiler, listing and symbol APIs, and changes no upstream file. The `opcodex` CLI and MCP server are a new Rust crate in `opcodex/cli`. Both carry the Opcodex Apache-2.0 header. See `docs/superpowers/specs/2026-11-15-opcodex-new-front-end-design.md`.

## 2026-12-16 | Windows preview preparation

- OPCODEX: `Ghidra/application.properties` advances the product preview to 1.0.0-alpha.3. Engine compatibility stays at 12.1.4.
- OPCODEX: `Ghidra/Features/VersionTracking/src/test/java/ghidra/feature/vt/db/VTDomainObjectEventsTest.java` disables automatic event delivery in the test fixture so a queued notification cannot cross its explicit flush boundary. Production event handling is unchanged.
