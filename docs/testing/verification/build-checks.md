# Build checks

[Verification index](README.md) ·
[Manual and integration scenarios](manual-integration.md#manual-and-integration-scenarios)

## Build, source-set and artifact verification

Use the [repository README](../../../README.md#install-build-and-verify) for
wrapper commands and JDK requirements.

| Task | What it checks or produces |
| --- | --- |
| `:common:test` | Runs the shared suite on the JUnit Platform. |
| `:fabric:test`, `:forge:test`, `:neoforge:test` | Run headless fixtures on each loader's test classpath. Some [native fixtures](#native-classpath-verification) require a different classpath. |
| `compileJava`, `compileTestJava` | Compile the main and test source sets against their resolved dependencies. |
| `check` | Runs the project's configured verification tasks. |
| `javadoc` | Generates the API documentation. |
| `:fabric:build`, `:forge:build`, `:neoforge:build` | Build each loader's artifacts. |
| `verifyModIdentity` | Builds all three loader packages and inspects the expected main jars in each loader's `build/libs`. It checks fork metadata, resources, Mixin packaging and selected legacy references. |

Each loader compiles the Common Java sources and packages shared resources. Fabric uses the
common Mixin configuration, its input-specific Mixin configuration and Loom's
intermediary refmap. Forge and NeoForge each supply a configuration for
official Mojmap names.

Inspecting a jar does not establish that a loader can launch it.

## Documentation tooling coverage

| Command | Purpose |
| --- | --- |
| `python -B scripts/docs/broken_link_check.py` | Resolve local links and heading anchors. Report external URLs without fetching them. |
| `python -B scripts/docs/count_duplicate_links.py` | Report repeat document links, optionally grouping sections of the same destination with `--ignore-chapter-anchors`. |
| `python -B scripts/docs/tests/test_documentation_links.py -v` | Exercise the shared Markdown scanner and both CLIs. Fixtures check parsing, target resolution, Git ignore rules and UTF-8 handling across processes. |

The work checks count operations on finite inputs. They neither measure
elapsed time nor establish conformance to the full Markdown grammar.

## Native classpath verification

An external Gradle init script supplies `fluidSourceIntegration` for each
loader's native classpath. `pingforit.test.fluidLoader` selects the loader
for `InventoryFluidLoaderIntegrationTest`.

| Fixture | Required input | What the fixture checks |
| --- | --- | --- |
| `InventoryFluidLoaderIntegrationTest` | Native APIs and test fixtures for the selected loader. | Reacquiring a native route with the same detached layout cannot reuse stale proof. After the fixture clears the proof, a fresh scan recovers. |
| Forge fluid tests | Put the patched Forge jar first, including for the Forge fluid source run. | The fixtures exercise `FluidType` descriptions and still textures, native amounts, registry lookup and freezing. |
| `FluidPresentationClassSafetyTest`, `FluidRegistryClassSafetyTest` | Use a classpath without client classes. | Service discovery and selected failure paths work without linking the client. The registry test also discovers a provider through a real service-loader module layer. |

The Common classpath alone lacks the loader fixtures. `:forge:test` puts
vanilla first, so it lacks the patched `Fluid.getFluidType()` API. These
[native fluid checks](inventory.md#native-fluid-boundary-regressions) run
headlessly. They do not launch Forge ModLauncher, FML or the game.

## Archive content checks

These are separate inspections, not assertions made by `verifyModIdentity`.

| Artifact or input | What to check |
| --- | --- |
| Main jars | Look for pool classes and the common tank key in all three loaders. Only NeoForge should contain the tank topology and resolver. Inspect selected production service descriptors and protocol constants. Exclude test fixtures and packages for other loaders. |
| Main, source and Javadoc jars | Check that none of the loader archives contains the test network SPI. |
| Shared pool sources | Normalize line endings before comparing selected Forge and NeoForge sources. In Fabric's remapped sources, check presence rather than text equality. |
| NeoForge creation snapshot | Check that the native loader event class resolves on the test runtime classpath and is absent from the compile classpath. This tests class resolution, not FML launch. |

### Slot-budget artifact check

Use `javap -constants` on each loader's shippable jar to check the packaged slot
cap constants. The network and persistence fixtures are listed under
[configuration verification](configuration-ui.md#server-performance-contract-verification).

## Focused test harnesses

| Fixture | Input and assertion |
| --- | --- |
| `PlatformInventoryResidentTest` (Common) | Compares inherited and overridden methods with a generated overlong class name. A lookup refused at the bound stays unclassified rather than counting as an override. |
| `Log4jDiagnosticOutputBoundaryTest` | A synchronous appender distinguishes logger filters from appender filters. Only output failures that escape the appender reach diagnostics as self-faults. |
| `InventoryMonitorHudAbiTest` | Static checks inspect the hook and rendering calls in mapped bytecode. The executable test varies the conditions for drawing and replaces only the final draw with a counter. On Forge and NeoForge that test needs `LoadingModList` bootstrap. The static checks do not. |

## Stock-GUI GPU probe

The [hidden-window probe](manual-integration.md#stock-gui-gpu-probe) checks
framebuffer pixels and graphics state. The [base-fluid icon fixtures](rendering.md#base-fluid-icon-presentation)
exercise the icon path headlessly. Neither is a live game or loader launch.

## Verification negative controls

| Fixture | Controlled input | Expected behavior |
| --- | --- | --- |
| `InventoryFluidCoordinatedSourceTest` | Remove a sibling during the final authority check on the guarded fluid source. | The provider rejects the read before the getter runs. |
| `InventoryFluidCoordinatedSourceTest` | Reenter the read from a getter or codec. | The outer read fails without publishing its provisional value. |
| `InventoryProductionPolicyTest` | Suppress the initial inventory content in `CREATED`. | The [marker can still be delivered](inventory.md#creation-snapshot-server-coverage) without the selected resource. A [separate client check](presentation.md#immediate-inventory-creation-snapshot-coverage) finds no content chat. |
| `InventoryTerminalPreviewResetTest` | Reset within the same epoch. | [Terminal retry](inventory.md#terminal-preview-evidence-and-active-demand) preserves `INVALID` rather than substituting `INCOMPLETE`. |
| `InventoryPreviewResetLifecycleTest` | Defer replacement `OPENED` or send an old-view `CLOSE`. | Check [handoff order](inventory.md#terminal-preview-evidence-and-active-demand) and [cancellation ownership](inventory.md#current-preview-retry-typed-outcome-and-tracking-feedback-coverage). |
