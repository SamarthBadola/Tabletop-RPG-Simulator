# Tabletop RPG Simulator

Tabletop RPG Simulator is a self-hosted web app for Dungeon Masters running D&D 5e games with the 2014 SRD 5.1 rules. Create a campaign, invite players on your local network, and run encounters from the DM's browser. Players use their browsers to join and manage their own character sheets.

**Milestone A** · [v1.0.0](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/releases/tag/v1.0.0) · [Download the Compose bundle](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/releases/download/v1.0.0/compose-bundle.zip)

## What you can do in v1

- **Build a party.** Create and level Fighters, Rogues, Paladins, Bards, and Wizards from level 1 to 5. Keep character sheets, portraits, equipment, and spells together.
- **Run combat.** Assemble an encounter from the SRD monster roster and run initiative, turns, reactions, spells, damage, and healing on the DM's screen. The DM adjudicates table rulings and monster actions that need manual resolution.
- **Play on a grid or without one.** Create a blank 5-foot grid, mark walls and difficult terrain, place tokens, and move around obstacles. The optional C++ service finds paths, with Java fallback when the service is unavailable.
- **Track the campaign.** Manage sessions, scenes, the game clock, rests, and the campaign log. Live player combat views, image-based map import, and homebrew pack upload are planned for Milestone B. [Requirements and release scope](docs/Tabletop%20RPG%20Simulator%20Requirements%20Specification.md#11-release-scope)

## Quick start

On the host machine, install Docker with Compose and use a Bash shell with OpenSSL. On Windows, use Docker Desktop and Git Bash or WSL. The published images support Linux containers on x86-64 and ARM64. Check that Docker is running with `docker compose version` and `docker info`. [Install Docker Compose](https://docs.docker.com/compose/install/)

1. Download [`compose-bundle.zip`](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/releases/download/v1.0.0/compose-bundle.zip) and extract it into a dedicated folder. Open Bash in that folder.
2. Generate the installation configuration and start the app, database, and pathfinder.

   ```bash
   bash init-env.sh
   docker compose --profile cpp up -d --wait
   ```

3. Open [http://localhost:8080](http://localhost:8080) once the app is ready. The first start can take a moment. Register the first account to become the instance administrator, then create a campaign and finish its setup wizard.
4. To invite players, open the app using the host's LAN address, such as `http://192.168.1.20:8080`. In the campaign, open **Players** and select **Make a new code**. Share the join address and invite code with your players, and check that another device on the same network can open the address.

The default app port is `8080`. The [deployment guide](deploy/README.md) covers loopback-only access, LAN firewall setup, HTTPS, port conflicts, Java-only mode, backups, and upgrades. Keep the generated `.env` with your installation. To stop the containers and keep your campaigns, run `docker compose --profile cpp down` from the same folder.

## Develop and contribute

The application is Java 25 with Spring Boot, Thymeleaf, htmx, and PostgreSQL 16. The C++20 pathfinder is a separate service. The build manifests pin the dependency and tool versions.

| Directory | Purpose |
| --- | --- |
| [`app/`](app/) | Web application, game engine, migrations, bundled SRD content, and Java tests |
| [`pathfinder/`](pathfinder/) | C++ service, shared contract cases, and benchmarks |
| [`deploy/`](deploy/) | Compose files, environment initializer, smoke test, and operator guide |
| [`docs/`](docs/) | Specifications, design decisions, progress, and repository governance |

See the [contributor guide](CONTRIBUTING.md) for source builds, tests, and signed-off pull requests. To report a security issue, read the [security policy](SECURITY.md).

## Project documentation

- [Requirements](docs/Tabletop%20RPG%20Simulator%20Requirements%20Specification.md) and [UX and API Specification](docs/Tabletop%20RPG%20Simulator%20UX%20and%20API%20Specification.md)
- [Ruleset](docs/Tabletop%20RPG%20Simulator%20Ruleset%20Specification.md) and [Content Schema](docs/Tabletop%20RPG%20Simulator%20Content%20Schema%20Specification.md)
- [Architecture](docs/architecture.md) and [Grid and Pathfinder Specification (draft)](docs/Tabletop%20RPG%20Simulator%20Grid%20and%20Pathfinder%20Specification%20%28v0.4%29.md)
- [Decision Log and Progress Tracker](docs/Tabletop%20RPG%20Simulator%20Decision%20Log%20and%20Progress%20Tracker.md) and [implementation progress](docs/PROGRESS.md)
- [AI Build Brief](docs/Tabletop%20RPG%20Simulator%20AI%20Build%20Brief.md) and [contributor handoff](docs/AI-HANDOFF.md)

## License and attribution

Project-owned code and documentation are licensed under [Apache 2.0](LICENSE). See [NOTICE](NOTICE) for third-party licenses and attribution.

This work includes material taken from the System Reference Document 5.1 (“SRD 5.1”) by Wizards of the Coast LLC and available at https://dnd.wizards.com/resources/systems-reference-document. The SRD 5.1 is licensed under the Creative Commons Attribution 4.0 International License available at https://creativecommons.org/licenses/by/4.0/legalcode.
