# Contributing

Thank you for helping with Tabletop RPG Simulator. Bug reports, ideas, documentation fixes, and code are all welcome. This guide takes you from a first look at the project to a merged pull request.

> [!IMPORTANT]
> **New here? Read the [contributor handoff](docs/CONTRIBUTOR-HANDOFF.md) first.** It is the map of the whole project: which specification covers what, which one wins when they differ, what milestone the project is on, and the rules every change follows. Ten minutes there saves hours later.

**On this page:** [Ways to contribute](#ways-to-contribute) · [Understand the project](#understand-the-project) · [Set up your environment](#set-up-your-environment) · [Make your change](#make-your-change) · [Open a pull request](#open-a-pull-request) · [Review and merge](#review-and-merge) · [Licensing and contribution terms](#project-license-and-contribution-terms) · [DCO sign-off](#dco-sign-off)

Just want to run the app? You do not need this page. Follow the [deployment guide](deploy/README.md).

## Ways to contribute

- **Report a bug.** [Open an issue](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/issues) with the release version, how you installed it (release bundle or source build), the steps that cause the problem, and what you expected to happen instead. Leave out passwords, `.env` contents, and campaign exports.
- **Suggest an idea.** Open an issue that describes the problem you want solved before you describe the solution. The project follows approved specifications and a milestone plan, so ideas are weighed against them.
- **Improve the documentation.** Fixes to wording, broken links, and unclear steps are always useful, and they are the easiest first contribution.
- **Send code.** For anything bigger than a small fix, open an issue or ask the owner first, so you do not build something that conflicts with the specifications. Coordinate frontend changes with the owner too: production design work stays with them. If you use an AI coding agent, point it at [`AGENTS.md`](AGENTS.md) first. You remain responsible for everything it submits, so read the whole diff before you open the pull request.
- **Report a security problem.** Do not use a public issue. Follow the [security policy](SECURITY.md).

## Understand the project

Read in this order, and stop as soon as you know enough for your change:

1. The [README](README.md) shows what the app does and how it fits together.
2. The [contributor handoff](docs/CONTRIBUTOR-HANDOFF.md) lists the approved specifications and the working rules. This is the one to read before writing anything.
3. The [architecture](docs/architecture.md) explains system boundaries, the rules engine, and the security model.
4. The specification for your area: [Requirements](docs/Tabletop%20RPG%20Simulator%20Requirements%20Specification.md) and [UX and API](docs/Tabletop%20RPG%20Simulator%20UX%20and%20API%20Specification.md) for what users get, the [Ruleset](docs/Tabletop%20RPG%20Simulator%20Ruleset%20Specification.md) for game mechanics, and the [Content Schema](docs/Tabletop%20RPG%20Simulator%20Content%20Schema%20Specification.md) for content packs.
5. The [Decision Log and Progress Tracker](docs/Tabletop%20RPG%20Simulator%20Decision%20Log%20and%20Progress%20Tracker.md) records what was decided and why.

## Set up your environment

- Use Java 25 and the checked-in Maven Wrapper. Docker must be running for the PostgreSQL Testcontainers suite.
- To run the whole app from source, follow [Build from source](deploy/README.md#build-from-source). For C++ work, use the [pathfinder build and tests](pathfinder/README.md).
- Run the Java checks from the repository root in Bash.

```bash
cd app
./mvnw -B -ntp spotless:check test forbiddenapis:check forbiddenapis:testCheck
./mvnw -B -ntp verify -Pintegration
```

On Windows PowerShell, use `cd app` and `.\mvnw.cmd` with the same arguments. The standalone integration profile exercises the app against real PostgreSQL. The [CI pathfinder-contract job](.github/workflows/ci.yml) also starts C++ and compares it with Java against the shared cases. For Markdown changes, run `git diff --check` and verify links and commands you changed.

## Make your change

### Branches

Create short-lived branches from an up-to-date `main`:

- `feat/<short-description>`: new capability
- `fix/<short-description>`: bug fix
- `test/<short-description>`: tests
- `refactor/<short-description>`: behavior-preserving refactor
- `docs/<short-description>`: documentation
- `ci/<short-description>`: CI/CD and repository automation
- `chore/<short-description>`: maintenance

Do not commit directly to `main`. All proposed project changes must be submitted through a pull request. Community contributors can use forks and submit pull requests without being granted write access to the repository. The [repository governance](docs/REPOSITORY-GOVERNANCE.md) page describes the three active branch rulesets.

### Commit messages

Use Conventional Commits:

`<type>(<optional-scope>): <imperative summary>`

Examples:

- `chore(repo): establish repository governance`
- `ci: add Java unit-test workflow`
- `test(engine): cover dice parser limits`
- `feat(engine): parse keep-highest dice modifiers`
- `docs: record release-publishing decision`

Prefer one demonstrable task per commit. Do not bundle unrelated formatting, refactoring, and feature work. Sign off every commit with `git commit -s`; see [DCO sign-off](#dco-sign-off).

## Open a pull request

1. Push your branch to your fork (or to the repository, if you have write access) and open a pull request against `main`.
2. Give it a title in the same Conventional Commit style as a commit message. The pull request is squash-merged into a single commit on `main`, so write the title as you would write that commit.
3. Fill in the three sections of the [pull request template](.github/pull_request_template.md):
   - **Summary** says what changed and why. Lead with the reason, not the diff.
   - **Verification** lists the commands you ran and their actual results. Tick a box only if it is true.
   - **Risk / rollback** names any migration, compatibility, security, or deployment risk. Write "None identified" only after you have thought it through.
4. Watch the CI checks. All of them must pass before the owner can merge.

### An example to copy

The simplest well-formed pull request in this repository is [#69, fix(release): preserve Compose bundle filenames](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/pull/69). It changes three files and nine lines in one commit. Look at what it does:

- **A title that reads as a commit.** `fix(release): ...` says the kind of change and the area.
- **A branch named for the change.** `fix/release-bundle-filenames` follows the prefixes above.
- **A summary that explains why.** It says GitHub renamed a standalone release asset, which is the reason the archive was added, not just that the archive was added.
- **Verification with real results.** It says what was executed and what it showed, including `git diff --check`. Nothing is claimed that was not run.
- **One small, focused change.** It does one thing, so the reviewer can check it in a minute.

Your pull request should also fill in the template's **Risk / rollback** section, which #69 leaves out.

### Pull request checklist

- Explain the purpose and the user-visible or architectural impact.
- Link the relevant issue or task when one exists.
- Include how the change was tested and the actual result.
- Add regression tests for bug fixes. Engine tests are test-first.
- Keep migrations additive and check a fresh database.
- Do not add secrets, real environment files, unlicensed SRD material, or official artwork.
- Do not claim checks passed unless they actually ran and passed.

## Review and merge

The repository owner, [@SamarthBadola](https://github.com/SamarthBadola), reviews proposed changes and is the only person authorized to merge pull requests into `main`. All required CI checks must pass before merge. The owner uses squash merge so `main` keeps a linear history.

## Project license and contribution terms

Project-owned code and documentation are licensed under the Apache License 2.0; see [LICENSE](LICENSE). This is a permissive open-source license that permits use, modification, and redistribution subject to its terms. It includes an express patent license.

By intentionally submitting a contribution for inclusion (including through a pull request), you offer that contribution under Apache-2.0, consistent with Section 5 of the license, unless a separate written agreement says otherwise. You retain copyright in your contribution. Do not submit material that you do not have the right to contribute under these terms. A Contributor License Agreement (CLA) is not currently required.

The Apache license applies to project-owned material, not automatically to SRD 5.1 content, external dependencies, or third-party assets. SRD material must remain properly attributed and used under its own CC-BY-4.0 terms. Do not add unlicensed D&D material or official artwork.

## DCO sign-off

The repository uses the Developer Certificate of Origin (DCO) to record that contributors have the right to submit their changes under the project's open-source license. The DCO check is provided by the [DCO GitHub App](https://github.com/apps/dco).

Every commit from a non-owner contributor in a pull request must include a valid `Signed-off-by` trailer, and the trailer email must match that commit's author email. In your local Git configuration, set the name and email you intend to use for commits:

```bash
git config user.name "Your Name"
git config user.email "the-email-used-for-your-commits"
git commit -s -m "feat: describe your change"
```

The `-s` option adds the sign-off trailer to that commit. Check the result before pushing:

```bash
git show -s --format=%B HEAD
```

The commit message should end with a line like `Signed-off-by: Your Name <your-email@example.com>`. Repeat `git commit -s` for every commit you create. A pull request fails the DCO check if any applicable commit is missing a valid sign-off. If you have already made unsigned commits, amend or interactively rebase your own commits to add sign-offs before opening or updating the pull request; do not sign off on work you are not authorized to certify.

The repository configuration exempts the repository owner from sign-off on a personal repository; it does not exempt community contributors. DCO is a provenance and contribution-rights check, not a substitute for code review, tests, or security checks.
