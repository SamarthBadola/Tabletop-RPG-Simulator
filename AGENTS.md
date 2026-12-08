# Agent instructions

You are working on Tabletop RPG Simulator, a self-hosted web app for running D&D 5e (2014 SRD 5.1) games. Read this file in full before you change anything. It is a map of where the truth lives and a short list of rules. It deliberately holds no project state, so it does not go stale: the documents it links to do.

A person is responsible for every change you propose. If you cannot tell what is wanted, or two sources disagree, stop and ask. Do not guess.

## Read before you write

1. [Contributor handoff](docs/CONTRIBUTOR-HANDOFF.md): the reading order, which specification governs what, the current milestone, and the working rules. Always read this first.
2. [Implementation progress](docs/PROGRESS.md): what is built and what is next. Check the current branch, open pull requests and CI too, so you do not redo or contradict work in flight.
3. The specification for your area. Do not implement game rules, API behavior or schemas from memory.

| You are changing | Source of truth |
| --- | --- |
| What users get, screens, routes | [Requirements](docs/Tabletop%20RPG%20Simulator%20Requirements%20Specification.md) and [UX and API Specification](docs/Tabletop%20RPG%20Simulator%20UX%20and%20API%20Specification.md) |
| Game mechanics | [Ruleset Specification](docs/Tabletop%20RPG%20Simulator%20Ruleset%20Specification.md) |
| Content packs and their format | [Content Schema Specification](docs/Tabletop%20RPG%20Simulator%20Content%20Schema%20Specification.md) |
| System boundaries, security model | [Architecture](docs/architecture.md) |
| Pathfinder service and its contract | [Grid and Pathfinder Specification](docs/Tabletop%20RPG%20Simulator%20Grid%20and%20Pathfinder%20Specification%20%28v0.4%29.md) and [`pathfinder/`](pathfinder/README.md) |
| Build order and working constraints | [AI Build Brief](docs/Tabletop%20RPG%20Simulator%20AI%20Build%20Brief.md) |
| Why something was decided | [Decision Log and Progress Tracker](docs/Tabletop%20RPG%20Simulator%20Decision%20Log%20and%20Progress%20Tracker.md) |

The specifications carry requirement and test ids (`RS-MON-024`, `T-92`, `SEC-013`). The more specific specification governs its own domain. If one conflicts with another or with the code, report it and ask the owner. Do not pick a side.

## Rules that are not negotiable

- **Server-side authorization.** Enforce campaign membership and audience filtering on the server. Player views come from separate view models that leave out DM-only data. Hiding a field in a template is not enough.
- **Pure engine.** The rules engine is JDK-only and does no I/O. Architecture tests enforce this. Do not add framework imports to it.
- **Strict content security policy.** No inline `<script>`, no inline event handlers, no `style` attributes, and nothing from another origin. Set styles through classes, or through the element's `style` property from a script.
- **Additive migrations.** Add a new Flyway migration. Never edit one that has been released, because that changes its checksum and breaks existing installations.
- **Pinned versions.** Do not use floating versions or `latest`. Take versions from the build manifests, never from memory.
- **Content licensing.** Add no unlicensed D&D material or official artwork. SRD content stays attributed.
- **No secrets or personal data** in code, tests, commits, issues or pull requests. Report a suspected vulnerability through the [security policy](SECURITY.md), never in a pull request.
- **Frontend design belongs to the owner.** Wire templates to backend contracts minimally. Do not invent new screens or restyle existing ones. The design lives in Figma.

## How to work

- **Do the task asked, and only that.** Make the smallest change that solves it. Do not refactor nearby code, reformat files, rename things or bump dependencies on the side. One task per pull request.
- **Match the code around you.** Read the neighbouring code and follow its patterns before you add anything new. Do not add abstractions, options or layers nobody asked for.
- **Tests come with the change.** A bug fix starts with a failing regression test. Engine tests are test-first. Never delete, skip or weaken a test to make a check pass.
- **Keep the comments.** Existing comments carry specification ids the project relies on, so do not strip them. Write a new comment only to say why something exists, citing the id where there is one, and never to restate what the code does.
- **Do not invent.** Do not make up versions, API names, file paths or results. Check them in the repository.
- **Run the checks, then report what happened.** Run the commands in [Set up your environment](CONTRIBUTING.md#set-up-your-environment). State the real result in the pull request, and never claim a check passed unless it ran and passed.

## Git and pull requests

- Branch from an up-to-date `main`, using the prefixes in [Branches](CONTRIBUTING.md#branches): `feat/`, `fix/`, `test/`, `refactor/`, `docs/`, `ci/`, `chore/`.
- Write [Conventional Commit](CONTRIBUTING.md#commit-messages) messages and sign off every commit with `git commit -s`. The sign-off email must match the commit author. Details are in [DCO sign-off](CONTRIBUTING.md#dco-sign-off).
- Never push to `main` and never merge. Only the repository owner merges.
- Do not open a pull request unless you were asked to. When you do, fill in all three sections of the [template](.github/pull_request_template.md): Summary, Verification, and Risk / rollback. [PR #69](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/pull/69) is a small, well-formed example, explained in [An example to copy](CONTRIBUTING.md#an-example-to-copy).
- Read the whole diff yourself before you open it. A pull request that nobody has read and stands behind is not ready.

## Stop and ask first

Pause and ask the owner before you:

- change behavior that a specification defines, or resolve a conflict between two specifications;
- add a dependency, or change a pinned version or a build tool;
- add a migration that rewrites or removes existing data;
- touch CI, the release workflow, repository settings or security configuration;
- do anything beyond the task you were given.
