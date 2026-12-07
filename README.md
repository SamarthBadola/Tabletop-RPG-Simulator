# Tabletop RPG Simulator

A self-hosted, browser-based tool for Dungeon Masters: character management and encounter running, backed by a pure-Java rules engine and PostgreSQL. The optional pathfinding service is a separate C++20 process. This is not a virtual tabletop.

## Project baseline

- Java 25 (Temurin LTS)
- Spring Boot 4.1.1
- Maven Wrapper targeting Maven 3.10.0
- PostgreSQL 16.15 with Flyway migrations
- Thymeleaf + self-hosted HTMX
- C++20 pathfinder service (optional at runtime; Java fallback remains available)
- Docker Compose for local/LAN use
- GitHub Actions for CI and GHCR for versioned container images
- D&D 5e SRD 5.1 (2014 rules) only, with the required CC-BY-4.0 attribution

The toolchain entries are selected baselines. See the current implementation status below before assuming a component is already available.

## Maven and Java identifiers

- Maven \`groupId\`: \`com.github.sbadolankaur\`
- Maven \`artifactId\`: \`tabletop-rpg-simulator\`
- Java root package: \`com.github.sbadolankaur.rpg\`

## Licensing and third-party attribution

Project-owned code and documentation are licensed under the Apache License, Version 2.0. See [LICENSE](LICENSE). Third-party components and SRD material retain their own license terms.

### SRD 5.1 attribution

This work includes material taken from the System Reference Document 5.1 (“SRD 5.1”) by Wizards of the Coast LLC and available at https://dnd.wizards.com/resources/systems-reference-document. The SRD 5.1 is licensed under the Creative Commons Attribution 4.0 International License available at https://creativecommons.org/licenses/by/4.0/legalcode.

The attribution is also recorded in [NOTICE](NOTICE). Do not add non-SRD official D&D text or artwork.

## Current status

**Step 1 — walking skeleton: accepted.** On 2026-10-12, the project owner reported a successful laptop source-build startup: the app image built, PostgreSQL became healthy, the application started, and first-account registration and sign-in succeeded.

The initial full image build took approximately **197.8 seconds**. This is a cold-build baseline, not a diagnosis; build-time optimization is tracked in the combined Decision Log and Progress Tracker.

**Current milestone: Step 15 — C++ pathfinder and version 1 release preparation.** Step 14 merged in PR #61.

## Project specification set

- [Requirements Specification v1.20](docs/Tabletop%20RPG%20Simulator%20Requirements%20Specification.md)
- [Architecture v5.17](docs/architecture.md)
- [AI Build Brief v1.29](docs/Tabletop%20RPG%20Simulator%20AI%20Build%20Brief.md)
- [Ruleset Specification v1.4](docs/Tabletop%20RPG%20Simulator%20Ruleset%20Specification.md)
- [Decision Log and Progress Tracker v1.35](docs/Tabletop%20RPG%20Simulator%20Decision%20Log%20and%20Progress%20Tracker.md)
- [Content Schema Specification v1.2](docs/Tabletop%20RPG%20Simulator%20Content%20Schema%20Specification.md)
- [Grid and Pathfinder Specification v0.4 (draft)](docs/Tabletop%20RPG%20Simulator%20Grid%20and%20Pathfinder%20Specification%20%28v0.4%29.md)
- [UX and API Specification v1.18](docs/Tabletop%20RPG%20Simulator%20UX%20and%20API%20Specification.md)
- [AI handoff and Step 2 contract review](docs/AI-HANDOFF.md)
- [Repository governance](docs/REPOSITORY-GOVERNANCE.md)

The Ruleset Specification is the source of truth for D&D mechanics. Step 2 and Step 3 use Part A only; Part B is reserved for the combat implementation step specified in the build brief. Where a more specific document disagrees with the brief, the specific document wins. Where an implementation-critical ambiguity remains, stop and ask rather than inventing a rule.

The implemented platform baseline remains Java 25 (Temurin 25.0.4.1), Spring Boot 4.1.1, Maven Wrapper 3.10.0, and PostgreSQL 16.15 unless the project owner explicitly approves a change.

## Install from a release

Download `docker-compose.yml`, `.env.example` and `init-env.sh` from the same [GitHub Release](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/releases). Put the files in a new directory. With Docker Compose and Bash (Git Bash or WSL on Windows), run:

```bash
bash init-env.sh
docker compose --profile cpp up -d
```

Open http://localhost:8080 and register the first account. It becomes the installation administrator. Create a campaign and issue an invite from **Players**.

For players on the same network, open the app on the host's LAN address, such as `http://192.168.1.20:8080`, before copying the join address from **Players**. Allow inbound TCP 8080 on the host's private-network firewall. Open the same address from another device to verify it works, then share it and the invite code with your group. Keep plain HTTP on a trusted LAN and use HTTPS if guests share the network.

See the [deployment guide](deploy/README.md) for Java-only startup, backup, restore and rollback.

## Local startup from source

Use Bash (Git Bash or WSL on Windows). From the repository root:

\`\`\`bash
./deploy/scripts/init-env.sh
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.build.yml --env-file deploy/.env up --build -d
\`\`\`

Then open http://localhost:8080 and create the first account. It becomes the instance administrator. After that, registration requires a campaign invite. Finish campaign setup, then use Create invite on Players.

To enable the internal C++ pathfinder from source, run the same startup with `--profile cpp`. Set `PATHFINDER_MODE=auto` in `deploy/.env`, especially in a checkout that already generated an older environment file. The app uses its Java pathfinder when the service is offline. Keep the pathfinder and PostgreSQL unexposed to the LAN.

```bash
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.build.yml --env-file deploy/.env --profile cpp up --build -d
```

To inspect logs:

\`\`\`bash
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.build.yml --env-file deploy/.env logs -f app db
\`\`\`

To stop the services without deleting database data:

\`\`\`bash
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.build.yml --env-file deploy/.env down
\`\`\`

Use \`down -v\` only when you intend to delete the database volume. Do not commit \`deploy/.env\` or disclose the generated database password.

## Engineering rules

- Implement D&D mechanics only from the project ruleset specification; do not implement mechanics from memory.
- Keep \`engine\` JDK-only and free of I/O, Spring, JPA and HTTP dependencies.
- Do not commit secrets, real \`.env\` files, local build output, or user data.
- Use additive Flyway migrations; never edit an applied migration.
- Test behavior, including negative cases. Never weaken or skip tests just to make them pass.
- Prefer efficient, simple implementations and self-documenting names. Do not add comments that merely repeat code; document public contracts or non-obvious constraints where that context is useful.
- Use short-lived branches, Conventional Commits, pull requests, and squash merges.
