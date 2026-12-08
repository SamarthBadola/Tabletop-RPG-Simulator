# Tabletop RPG Simulator

**Run your D&D 5e game from a browser. Self-hosted, on your own network, with the 2014 SRD 5.1 rules.**

[![CI](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/actions/workflows/ci.yml)
[![Latest release](https://img.shields.io/github/v/release/SamarthBadola/Tabletop-RPG-Simulator)](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/releases/latest)
[![License: Apache 2.0](https://img.shields.io/github/license/SamarthBadola/Tabletop-RPG-Simulator)](LICENSE)

[Download v1.0.0](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/releases/download/v1.0.0/compose-bundle.zip) · [Deployment guide](deploy/README.md) · [What you can do](#what-you-can-do-in-v1) · [Contribute](CONTRIBUTING.md) · [Report a security issue](SECURITY.md)

> [!TIP]
> **Just want to run it?** You can skip everything below and follow the **[deployment guide](deploy/README.md)**. It takes you from the download to your first session, and covers network access, HTTPS, backups, and upgrades. In a hurry? The [quick start](#quick-start) below is the short version.

The Dungeon Master installs the app once on a computer that stays on during play. Everyone else, players included, joins with just a browser, using an address and an invite code from the DM. There is nothing for players to install.

## Where to go next

| I want to... | Start here |
| --- | --- |
| Run a game as the Dungeon Master | [Quick start](#quick-start), then the [deployment guide](deploy/README.md) |
| Join a game as a player | [Joining as a player](#joining-as-a-player) |
| Understand how the project works | The [contributor handoff](docs/CONTRIBUTOR-HANDOFF.md), then [How it fits together](#how-it-fits-together) |
| Contribute code or documentation | The [contributor guide](CONTRIBUTING.md) |
| Use an AI coding agent on the project | Point it at [`AGENTS.md`](AGENTS.md) |
| Report a security problem | The [security policy](SECURITY.md) |
| Report a bug or ask a question | [Open an issue](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/issues) |

## What you can do in v1

Version 1.0 is the first release, called Milestone A.

- **Build a party.** Create and level Fighters, Rogues, Paladins, Bards, and Wizards from level 1 to 5. Keep character sheets, portraits, equipment, and spells together.
- **Run combat.** Assemble an encounter from the SRD monster roster and run initiative, turns, reactions, spells, damage, and healing on the DM's screen. The DM adjudicates table rulings and monster actions that need manual resolution.
- **Play on a grid or without one.** Create a blank 5-foot grid, mark walls and difficult terrain, place tokens, and move around obstacles. The optional C++ service finds paths, with Java fallback when the service is unavailable.
- **Track the campaign.** Manage sessions, scenes, the game clock, rests, and the campaign log.

**Planned for Milestone B:** live player combat views, image-based map import, and homebrew pack upload. See the [requirements and release scope](docs/Tabletop%20RPG%20Simulator%20Requirements%20Specification.md#11-release-scope).

## Quick start

You need Docker with Compose and a Bash shell with OpenSSL on the machine that will host the game. On Windows, use Docker Desktop with Git Bash or WSL. The published images run Linux containers on x86-64 and ARM64. Check that Docker is running with `docker compose version` and `docker info`. [Install Docker Compose](https://docs.docker.com/compose/install/)

1. Download [`compose-bundle.zip`](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/releases/download/v1.0.0/compose-bundle.zip) and extract it into a dedicated folder. Open Bash in that folder.
2. Generate the installation configuration and start the app, database, and pathfinder.

   ```bash
   bash init-env.sh
   docker compose --profile cpp up -d --wait
   ```

3. Open [http://localhost:8080](http://localhost:8080) once the app is ready. The first start can take a moment. Register the first account to become the instance administrator, then create a campaign and finish its setup wizard.
4. To invite players, open the app using the host's LAN address, such as `http://192.168.1.20:8080`. In the campaign, open **Players** and select **Make a new code**. Share the join address and invite code with your players, and check that another device on the same network can open the address.

The default app port is `8080`. Keep the generated `.env` with your installation. To stop the containers and keep your campaigns, run `docker compose --profile cpp down` from the same folder.

The [deployment guide](deploy/README.md) covers loopback-only access, LAN firewall setup, HTTPS, port conflicts, Java-only mode, backups, and upgrades.

## Joining as a player

Your DM gives you a join address and an invite code. Open the address in any modern browser on the same network, enter the invite code, and choose a username and password. Then create and manage your own character sheet from your browser. If the address does not open, ask your DM to check the [network troubleshooting steps](deploy/README.md#health-and-troubleshooting).

## How it fits together

```text
DM and player browsers  ──►  app (Java, Spring Boot)  ──►  PostgreSQL
      (your network)                   │
                                       └──►  pathfinder (C++, optional; the app falls back to Java)
```

The application is Java 25 with Spring Boot, Thymeleaf, htmx, and PostgreSQL 16. The C++20 pathfinder is a separate service. The build manifests pin the dependency and tool versions.

| Directory | Purpose |
| --- | --- |
| [`app/`](app/) | Web application, game engine, migrations, bundled SRD content, and Java tests |
| [`pathfinder/`](pathfinder/) | C++ service, shared contract cases, and benchmarks |
| [`deploy/`](deploy/) | Compose files, environment initializer, smoke test, and operator guide |
| [`docs/`](docs/) | Specifications, design decisions, progress, and repository governance |

## Documentation

**Running the app**
- [Deployment guide](deploy/README.md): install, LAN access, HTTPS, configuration, backup, restore, upgrade

**Understanding and contributing**
- [Contributor handoff](docs/CONTRIBUTOR-HANDOFF.md): the map of the project and the reading order. Start here
- [Contributor guide](CONTRIBUTING.md), [agent instructions](AGENTS.md), and [security policy](SECURITY.md)
- [Architecture](docs/architecture.md) and [implementation progress](docs/PROGRESS.md)

**Specifications**
- [Requirements](docs/Tabletop%20RPG%20Simulator%20Requirements%20Specification.md) and [UX and API Specification](docs/Tabletop%20RPG%20Simulator%20UX%20and%20API%20Specification.md)
- [Ruleset](docs/Tabletop%20RPG%20Simulator%20Ruleset%20Specification.md) and [Content Schema](docs/Tabletop%20RPG%20Simulator%20Content%20Schema%20Specification.md)
- [Grid and Pathfinder Specification (draft)](docs/Tabletop%20RPG%20Simulator%20Grid%20and%20Pathfinder%20Specification%20%28v0.4%29.md)
- [Decision Log and Progress Tracker](docs/Tabletop%20RPG%20Simulator%20Decision%20Log%20and%20Progress%20Tracker.md) and [AI Build Brief](docs/Tabletop%20RPG%20Simulator%20AI%20Build%20Brief.md)

## License and attribution

Project-owned code and documentation are licensed under [Apache 2.0](LICENSE). See [NOTICE](NOTICE) for third-party licenses and attribution.

This work includes material taken from the System Reference Document 5.1 (“SRD 5.1”) by Wizards of the Coast LLC and available at https://dnd.wizards.com/resources/systems-reference-document. The SRD 5.1 is licensed under the Creative Commons Attribution 4.0 International License available at https://creativecommons.org/licenses/by/4.0/legalcode.
