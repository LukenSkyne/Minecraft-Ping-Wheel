# Testing and verification

Use the subsystem pages to find a test, its inputs and what it observes.
For example, a test can check the quantity in a HUD row without drawing it.
A recording painter can check where the renderer submits the row. A framebuffer
probe can check pixels, but it does not show how the HUD looks in a running game.

For implementation changes, run the relevant automated tests and repository
lint, static-analysis, format, type and compile checks. Build every affected
Fabric, Forge and NeoForge source set, and run `verifyModIdentity` when loader
packaging, artifact identity or the complete shippable artifact set is in scope.
Use the public commands in the
[repository README](../../../README.md#install-build-and-verify).

For documentation alone, check local links, heading anchors, fenced blocks and
the affected coverage claims. See [documentation tools](build-checks.md#documentation-tooling-coverage).
The guide describes coverage, not the results of individual runs. Execution
history, commit IDs, results and repair details belong in the change report.

## Coverage by subsystem

| Page | Checks and scenarios |
| --- | --- |
| [Build checks](build-checks.md) | Which source sets, classpaths, jars and documentation tools each check uses. |
| [Manual and integration verification](manual-integration.md#manual-and-integration-scenarios) | Live selection and settings, multiplayer negotiation, receipts, marker display, cancellation and expiry. Separate GPU scenarios use hidden windows. |
| [Identity and authority](identity-authority.md) | How the server identifies and authorizes targets, how the client manages markers and where rate limits apply. |
| [Presentation](presentation.md) | How peers negotiate fields, apply policy, exchange preview data and assemble receipts. |
| [Interaction](interaction.md) | How input leads to capture, picking, wheel selection or cancellation. |
| [Configuration and settings UI](configuration-ui.md) | Configuration grammar, server settings, logging profiles, HUD controls and screen input. |
| [Shared sources](shared-sources.md) | How readers identify sources, capture values, charge work and publish to separate consumers. |
| [Inventory](inventory.md) | Preview and Tracking, logical containers, shared scans, budgets, snapshots, HUD data and performance measurements. |
| [Rendering](rendering.md) | Names, geometry outcomes, presentation subjects, overlay layout and drawing. |
| [Integrations](integrations.md) | Diagnostics, Create, Sable, Aeronautics, Simulated and optional rendering. |

## Easter eggs

For the [Easter egg scripts](../../architecture/markers/easter-eggs.md), see
[configuration and controls](configuration-ui.md#easter-egg-configuration-and-controls),
[selection and expiry](identity-authority.md#easter-egg-selection-and-expiry),
[script IDs on the wire](presentation.md#logical-target-wire-coverage),
[first receipt and replay](identity-authority.md#client-marker-runtime-coverage)
and [animation, HUD layout and translations](rendering.md#easter-egg-line-coverage).
The [New Year Easter eggs](manual-integration.md#new-year-easter-eggs)
checklist covers the live client and multiplayer scenarios.

## Known gaps

Look at the end of each section for limits on its evidence. The manual and
integration page lists the setup, actions and expected observations for checks
outside the automated suites.
