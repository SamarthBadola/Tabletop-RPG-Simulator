# Security policy

Tabletop RPG Simulator is a self-hosted app. A Dungeon Master installs it and players join over a network. This policy explains how to report a vulnerability, what you can expect in return, and how to run your own installation safely.

## Supported versions

| Version | Security fixes |
| --- | --- |
| Latest release ([v1.0.x](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/releases/latest)) | Yes |
| `main` branch (in development) | Yes. Fixes land here first, then ship in the next release |
| Previous release (the one before the latest, once there is one) | Yes |
| Older or unreleased builds | No. Upgrade to a supported release |

## Report a vulnerability

**Please do not open a public issue or pull request for a suspected vulnerability.** Public reports put every installation at risk until a fix is out.

1. Open the repository's **Security** tab and choose **[Report a vulnerability](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/security/advisories/new)**. This opens a private report that only you and the maintainer can see.
2. If that option is not available, [open an issue](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/issues/new) titled **Security contact request**. Put no details in it, not even the type of problem. The maintainer will reply with a private way to send the report.

A useful report includes:

- what an attacker can do, and who is affected (for example, a player seeing something only the DM should see);
- the version or release tag, and how it was installed (release bundle or source build);
- the steps to reproduce it, and which account role you needed (none, player, or DM);
- how the app was reached (plain HTTP on a LAN, or behind an HTTPS proxy).

Do not include real passwords, access tokens, personal data, or private campaign exports. A description and a way to reproduce it are enough.

## What to expect

- **Acknowledgement** within 1 day, and a first assessment within 1 week.
- **Updates** as the investigation moves, and a clear answer on whether it is accepted as a vulnerability.
- **A fix or a mitigation** as soon as practical, released as a new version. Severe issues come first.
- **Coordinated disclosure.** Please keep the details private until a fix is released, or for 90 days from your report, whichever comes first. You will be credited in the release notes unless you prefer to stay anonymous.

This is a small project with a single maintainer, so these are good-faith targets and not a service-level agreement.

## What is in scope

Reports about the project's own code and release artifacts are welcome, especially:

- sign-in, sessions, invite codes, and account recovery;
- campaign authorization: one campaign's data reaching another campaign, or a player receiving DM-only data (monster hit points, hidden notes, secret doors);
- cross-site request forgery, cross-site scripting, and injection;
- unsafe handling of uploaded images, and of exports and imports;
- the pathfinder service, the Compose bundle, and the release workflow and published images.

The [architecture's security section](docs/architecture.md#10-security) lists what the design is meant to guarantee. A report that shows the app breaking one of those guarantees is exactly what we want to hear about.

## What is out of scope

- Exposing the app directly to the internet over plain HTTP. The app is built for a trusted network, and the [deployment guide](deploy/README.md#lan-access-and-https) says to put an HTTPS reverse proxy in front of it for anything else.
- Weaknesses in the host operating system, Docker, or the network the app runs on.
- Anything that needs physical access to the host, or access to its `.env` file or backups.
- Denial of service that needs a legitimate account on the same network, and social engineering.
- Vulnerabilities in a third-party dependency that have no effect on this app. Report those to the dependency's own maintainers.
- Game-rule or SRD content errors. Those are ordinary bugs, so use a normal issue.

## Run your installation safely

- Keep the generated `.env` and your backups private. They hold the database password and the instance key. See [Backup](deploy/README.md#backup).
- For access beyond a trusted network, use HTTPS through a reverse proxy, as described in [LAN access and HTTPS](deploy/README.md#lan-access-and-https).
- Install new releases promptly. See [Upgrade and rollback](deploy/README.md#upgrade-and-rollback).
- If you lose the administrator account, use [Recover the administrator](deploy/README.md#recover-the-administrator).

## Good-faith research

Testing against your own installation is welcome. Please do not access or change other people's data, and do not test against an instance you do not own or have permission to test. Research done in good faith under this policy will not be met with legal action.
