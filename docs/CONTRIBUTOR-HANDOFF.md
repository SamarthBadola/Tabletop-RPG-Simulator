# Contributor handoff

Last reconciled on 8 December 2026. [v1.0.0](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/releases/tag/v1.0.0) is the Milestone A release. Step 15 merged in [PR #62](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/pull/62), including the production frontend and the portrait, card-state, and combat effects work. See [the deployment guide](../deploy/README.md) for installation.

Step 16, live player view, merged in [PR #76](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/pull/76). The build brief places **Step 17, campaign tools**, next in Milestone B. Check the current branch, PRs, and CI before starting a new step. Follow the approved scope and ask the owner to resolve any implementation-critical differences between specifications. Use decision IDs supplied by the owner.

## Approved specifications

1. [Requirements](Tabletop%20RPG%20Simulator%20Requirements%20Specification.md) and [UX and API Specification](Tabletop%20RPG%20Simulator%20UX%20and%20API%20Specification.md) define what players and DMs receive.
2. [Ruleset Specification](Tabletop%20RPG%20Simulator%20Ruleset%20Specification.md) defines game mechanics. [Content Schema Specification](Tabletop%20RPG%20Simulator%20Content%20Schema%20Specification.md) defines the format and validation rules for content packs.
3. [Architecture](architecture.md) and the [Grid and Pathfinder Specification (draft)](Tabletop%20RPG%20Simulator%20Grid%20and%20Pathfinder%20Specification%20%28v0.4%29.md) define system boundaries and the pathfinder contract.
4. [AI Build Brief](Tabletop%20RPG%20Simulator%20AI%20Build%20Brief.md) defines the implementation sequence and working constraints. [Decision Log and Progress Tracker](Tabletop%20RPG%20Simulator%20Decision%20Log%20and%20Progress%20Tracker.md) records approved decisions and open questions.

Keep the approved wording and version history in these documents. The more specific specification governs its domain. The shared pathfinder corpus runs against Java and C++ in CI. Use the status and revision history in the specification itself for its publication status.

## Working in the repository

- Build and test with the [contributor commands](../CONTRIBUTING.md#set-up-your-environment). The [Maven POM](../app/pom.xml), [wrapper configuration](../app/.mvn/wrapper/maven-wrapper.properties), and [Compose file](../deploy/docker-compose.yml) pin the versions in use.
- Keep the game engine JDK-only and free of I/O. Enforce campaign authorization and audience filtering on the server. Use additive Flyway migrations and keep existing installations readable.
- Coordinate frontend changes with the owner. Use minimal template wiring for new backend contracts and keep production design work with the owner.
- Pin versions in build manifests and Dockerfiles. Never float a dependency to `latest`; take updates as reviewed Dependabot pull requests.
- Comments say why, not what: document public contracts, guarantees, failure modes and non-obvious reasoning, and keep them short and in step with the code. Existing comments carry specification ids, so keep them.
- Open focused, signed-off PRs, update the documentation in the same PR, and leave merges to the owner. See [repository governance](REPOSITORY-GOVERNANCE.md).

## Step 17 decisions confirmed by the owner

- Keep the newest 30 automatic and pre-restore checkpoints per campaign. Keep up to 10 separate manual save slots. When the manual slots are full, the DM chooses which one to replace. Automatic checkpoints never replace them.
- A checkpoint restore preserves current campaign access, including membership, roles and invite state. Recheck character ownership against current access when restoring campaign state.
- Accept up to 300 audio tracks in each campaign, with a limit of 25 MB per track.

## Known gaps in v1

These are open for the owner to decide. Do not fix them as a side effect of other work.

- The registration form has no Confirm password field. The specification has none, and WCAG 3.3.7 argues against re-entry.
- The Rogue expertise list shows every skill.
- The 400 and 405 pages are Spring's fallback. The 404 and 500 pages are the project's own.
- A refused combat command shows a full page, not a message beside the command.
- The creature picker is a list of about 300 entries.
