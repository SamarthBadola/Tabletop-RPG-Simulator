# Deployment

## Install

Download `compose-bundle.zip` from the [GitHub Release](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/releases) and extract it into an empty directory. The archive preserves the `.env.example` filename. Install Docker with Compose v2 and use a Bash shell with OpenSSL. Git Bash and WSL work on Windows.

```bash
bash init-env.sh
docker compose --profile cpp up -d
```

The initialization script generates the database password and instance key in `.env`. Keep the file private. Compose pulls the requested application and pathfinder images for your platform. The application migrates PostgreSQL and seeds the bundled SRD pack on first start. Open http://localhost:8080, register the first account, and create a campaign. The first account manages installation settings and users. Issue later registrations an invite from **Players**.

For local source development, keep the build override in the command:

```bash
./deploy/scripts/init-env.sh
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.build.yml --env-file deploy/.env --profile cpp up --build -d
```

For a Java-only installation, set `PATHFINDER_MODE=java` in `.env` and start using `docker compose up -d`. While the C++ service is enabled, the app uses Java when the service is unavailable.

## LAN access and HTTPS

Open the app using the host's LAN IP and port 8080, for example `http://192.168.1.20:8080`. Share the join address from **Players**. Opening the app via `localhost` generates an address usable only on the host. Allow TCP 8080 on the private network and have players verify they can reach the address. Only the app port is published.

For same-machine access, bind the app to `127.0.0.1:8080:8080` in the Compose file. For internet access, use an HTTPS reverse proxy, bind the application port to loopback when the proxy runs on the host, and set `APP_COOKIE_SECURE=true` in `.env`. Keep PostgreSQL and the pathfinder on the internal Compose network.

## Health and logs

- `GET /health` checks database readiness and returns only the status. A pathfinder outage does not make the app unready.
- `GET /actuator/health/liveness` checks the process.
- **This installation** in the administrator menu shows database and pathfinder health and storage usage.
- Instance administrators can read the Prometheus exposition at `GET /actuator/prometheus`. It includes HTTP request timing and pathfinder calls, fallbacks and circuit state.

```bash
docker compose --profile cpp ps
docker compose --profile cpp logs --tail 100 app db pathfinder
```

## Recover the administrator

From the Compose directory, a host operator can replace the administrator's password and revoke its browser sessions. Run this from an interactive terminal and type the new password at the prompts.

```bash
docker compose run --rm --no-deps app --recover-administrator
```

## Backup

Back up both named volumes. Stop the app first so the database and asset copies line up. The database service stays up to make a logical dump. Run from the Compose bundle directory:

```bash
umask 077
mkdir -p backup
docker compose stop app
docker compose exec -T db pg_dump -U rpg -d rpg -Fc > backup/rpg.dump
docker compose run --rm --no-deps -T --user 0 --entrypoint tar app -C /data/assets -czf - . > backup/assets.tar.gz
cp .env backup/.env
docker compose --profile cpp up -d
```

Check that both archives are valid and nonempty before moving them to private storage. Keep the environment file with the snapshot so the instance key and database credentials can be restored. Record the version from the snapshot's environment file.

## Restore

Restore into an empty Compose project and use the image version recorded in the backup. Preserve the old installation until you test the restore. Copy the protected backup environment file to `.env` in the new project directory, then run:

```bash
docker compose up -d --wait db
docker compose exec -T db pg_restore --exit-on-error --no-owner -U rpg -d rpg < backup/rpg.dump
docker compose run --rm --no-deps -T --user 10001 --entrypoint tar app -C /data/assets -xzf - < backup/assets.tar.gz
docker compose --profile cpp up -d
```

Sign in and check that your campaigns and uploaded images are available. See the previous section for health checks.

## Upgrade and rollback

Back up the installation, set `RPG_VERSION` in `.env` to the new release version without the leading `v`, and run:

```bash
docker compose --profile cpp up -d --pull always
```

To roll back, restore the previous `RPG_VERSION` and start the stack again. If the upgrade applied migrations that the older release cannot read, restore the pre-upgrade backup into a clean installation at the previous version. Stop the stack with `docker compose --profile cpp down` to retain the database and assets.

## Publish the first release

Wait for the main workflow to pass the smoke test against both SHA-tagged images. Confirm that `rpg-app` and `rpg-pathfinder` can be pulled from GHCR without credentials. GitHub gives a newly published package private visibility. The package owner can make the two release packages public from their settings. [GitHub package visibility](https://docs.github.com/en/packages/learn-github-packages/configuring-a-packages-access-control-and-visibility#configuring-visibility-of-packages-for-your-personal-account)

Tag the verified main commit with a version such as `v1.0.0`. The release workflow promotes the exact image indexes to `1.0.0` and publishes `compose-bundle.zip` with `docker-compose.yml`, `.env.example` and `init-env.sh`.
