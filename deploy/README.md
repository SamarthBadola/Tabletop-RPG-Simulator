# Deployment guide

This guide covers a single self-hosted installation of Tabletop RPG Simulator. Start with the published release on a machine that can stay online during play. The browser app runs on the host and players connect using its LAN address.

## Install from a release

1. Install Docker with Compose and use a Bash shell with OpenSSL. Use Linux containers on x86-64 or ARM64. On Windows, Docker Desktop with Git Bash or WSL works. [Docker Compose installation](https://docs.docker.com/compose/install/)
2. Download `compose-bundle.zip` from [GitHub Releases](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/releases) and extract it into a dedicated folder. It contains `docker-compose.yml`, `.env.example`, and `init-env.sh`. Keep this folder for later stops, upgrades, and recovery.
3. For same-machine access, change the app's port mapping in `docker-compose.yml` to `"127.0.0.1:8080:8080"` before starting. The default mapping, `"8080:8080"`, makes the app reachable on the host's network interfaces. PostgreSQL and the pathfinder stay on the internal Compose network.
4. Start the stack from Bash in the bundle folder.

   ```bash
   bash init-env.sh
   docker compose --profile cpp up -d --wait
   ```

5. When the app is ready, open [http://localhost:8080](http://localhost:8080) and register the first account on the fresh instance. This account becomes the instance administrator. Create a campaign and finish its setup wizard. Later registrations use campaign invites.

The first start can take a moment while the app migrates PostgreSQL and seeds the bundled SRD pack. Check `/health` for readiness if the page does not open. The initializer generates `DB_PASSWORD` and `APP_INSTANCE_KEY` in `.env` and selects the release version. Copy `.env` only to private storage or a trusted recovery host.

### Java-only mode

Set `PATHFINDER_MODE=java` in `.env` and start with `docker compose up -d --wait`. If switching from an already running C++ stack, run `docker compose --profile cpp stop pathfinder` as well. With the C++ profile enabled and `PATHFINDER_MODE=auto`, the app uses Java when the C++ service is unavailable.

### Build from source

Run the source build from the repository root in Bash with the local build override.

```bash
bash deploy/scripts/init-env.sh
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.build.yml --env-file deploy/.env --profile cpp up -d --build --wait
```

The source initializer uses a local image tag. Use the same Compose files and `--env-file` for subsequent source-stack commands. For Java-only development, use `PATHFINDER_MODE=java` in `deploy/.env` and omit `--profile cpp`.

## LAN access and HTTPS

For a trusted LAN, finish first-account registration from the host, then allow inbound TCP `8080` on the private network. Open the app on the host's LAN address, such as `http://192.168.1.20:8080`. In the campaign, open **Players** and select **Make a new code**. Copy the code while it is visible, then share it and the join address. The form defaults to one use and seven days. The join address is generated from the address you opened, so use your LAN address before copying it. Verify it on a second device before play.

For access over the internet, use an HTTPS reverse proxy. If the proxy runs on the host, bind the Compose app port to loopback. Have the trusted proxy replace forwarded headers from clients and pass the public host, scheme, and port to the app. Under `app.environment` in the Compose file, add `SERVER_REQUEST_HEADER_FORWARDED_STRATEGY: framework` so Spring Boot uses that public address for joins and same-origin form checks. Set `APP_COOKIE_SECURE=true` in `.env` and recreate the app with `docker compose --profile cpp up -d --wait`. Test sign-in, a campaign form submission, and the join address through the public HTTPS URL before sharing it. [Spring Boot proxy configuration](https://docs.spring.io/spring-boot/how-to/webserver.html#howto.webserver.use-behind-a-proxy-server)

## Configuration

| Setting | What it controls |
| --- | --- |
| `RPG_VERSION` | Image tag for the app and pathfinder. Use the release number without the leading `v`, such as `1.0.0`. |
| `DB_PASSWORD` | PostgreSQL password generated on first initialization. Keep it with the database backup. |
| `APP_INSTANCE_KEY` | Generated instance key. Keep it with the database backup. |
| `APP_COOKIE_SECURE` | Set to `true` when serving over HTTPS. The default `false` supports plain HTTP on a trusted LAN. |
| `PATHFINDER_MODE` | `auto` uses C++ when available and falls back to Java. `java` uses the in-process pathfinder. |
| `PATHFINDER_TOKEN` | Optional shared token for the internal pathfinder. Compose passes it to both services. |

## Health and troubleshooting

Inspect the services and check readiness from the Compose folder.

```bash
docker compose --profile cpp ps
docker compose --profile cpp logs --tail 100 app db pathfinder
curl -fsS http://localhost:8080/health
```

- **The browser cannot connect.** Check that the app is healthy and that the port is free. To use host port `8081`, change the app mapping to `"8081:8080"` and use that port in the browser and firewall. Keep `127.0.0.1:` at the start of the mapping for same-machine use.
- **Players received a localhost address.** Open the campaign on the LAN address and copy the join address again from **Players**. Verify that the host firewall allows the port and that the devices can reach each other.
- **The pathfinder is unavailable.** The app can still be healthy and use its Java fallback. **This installation** in the administrator menu shows database and pathfinder health, storage usage, and release version.
- **A pull fails.** Check `RPG_VERSION` and network access to GHCR and Docker Hub. The v1.0.0 application and pathfinder images are public.

`GET /health` checks database readiness and returns only status. `GET /actuator/health/liveness` checks the process. Instance administrators can read HTTP and pathfinder metrics at `GET /actuator/prometheus`.

To stop the release stack and keep the database and assets, run `docker compose --profile cpp down`. Adding `--volumes` deletes the named volumes.

## Recover the administrator

Use an interactive terminal on the host. The command prompts for a new password, then revokes the administrator's existing browser sessions.

```bash
docker compose run --rm --no-deps app --recover-administrator
```

## Backup

Back up the database, uploaded assets, and `.env` together. Run the following in Bash from the release folder while the database is running. It stops the app while taking the snapshot and starts it again when the block finishes.

```bash
(
  set -eu
  umask 077
  snapshot="backup/$(date -u +%Y%m%dT%H%M%SZ)"
  mkdir -p backup
  mkdir "$snapshot"
  docker compose stop app
  trap 'docker compose start app' EXIT
  docker compose exec -T db pg_dump -U rpg -d rpg -Fc > "$snapshot/rpg.dump"
  MSYS_NO_PATHCONV=1 docker compose run --rm --no-deps -T --user 0 \
    --entrypoint tar app -C /data/assets -czf - . > "$snapshot/assets.tar.gz"
  cp .env "$snapshot/.env"
  docker compose exec -T db pg_restore --list < "$snapshot/rpg.dump" > /dev/null
  tar -tzf "$snapshot/assets.tar.gz" > /dev/null
)
```

Store the entire snapshot in private storage. It contains campaign records, media, credentials, and the version needed for a restore.

## Restore

Use an empty Compose project with a unique project name and the image version recorded in the backup's `.env`. Keep the original installation available until you verify the restore. Extract that version's bundle into a new directory, copy the snapshot there as `backup/`, and copy `backup/.env` to `.env`. Bind the restore app to a different host port if the original is still running.

Restore the snapshot from the new directory in Bash.

```bash
docker compose -p rpg-restore up -d --wait db
docker compose -p rpg-restore exec -T db pg_restore --exit-on-error --no-owner \
  -U rpg -d rpg < backup/rpg.dump
MSYS_NO_PATHCONV=1 docker compose -p rpg-restore run --rm --no-deps -T --user 10001 \
  --entrypoint tar app -C /data/assets -xzf - < backup/assets.tar.gz
docker compose -p rpg-restore --profile cpp up -d --wait
```

Replace `rpg-restore` in all four commands if that project name is already in use. Sign in and check campaigns, characters, and uploaded images. Apply the Java-only startup option if the installation uses that mode.

## Upgrade and rollback

Back up the current installation. Read the new release notes and compare its Compose file with your local copy. Keep your local port or proxy changes. Set `RPG_VERSION` in the existing `.env` to the new release number, then start the upgraded stack.

```bash
docker compose --profile cpp up -d --pull always --wait
```

Sign in and test a campaign before the next session. For rollback, restart with the previous version when it can read the current database. If the upgrade made incompatible changes to the database, restore the pre-upgrade snapshot into a clean project at the previous version.

## Publish a release for maintainers

1. Wait for CI on the selected `main` commit. The run must publish both SHA-tagged images and pass the Compose smoke test using those images.
2. Confirm that both GHCR images can be pulled without credentials for a public release.
3. Push the version tag, such as `v1.0.0`, on the tested commit. The release workflow promotes the existing image digests and publishes `compose-bundle.zip`.
4. Verify that the release archive contains `docker-compose.yml`, `.env.example`, and `init-env.sh`, and that the version tags resolve to the same two-platform digests as the SHA tags. Start a clean installation from the downloaded bundle.
