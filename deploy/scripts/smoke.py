#!/usr/bin/env python3
import argparse
import http.cookiejar
import re
import secrets
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from html.parser import HTMLParser
from pathlib import Path


class CsrfParser(HTMLParser):
    def __init__(self, action=None):
        super().__init__()
        self.tokens = {}
        self.action = action
        self.in_selected_form = False

    def handle_endtag(self, tag):
        if tag == "form":
            self.in_selected_form = False

    def handle_starttag(self, tag, attrs):
        values = dict(attrs)
        if tag == "form":
            self.in_selected_form = urllib.parse.urlsplit(values.get("action", "")).path == self.action
        if tag != "input" or (self.action and not self.in_selected_form):
            return
        if values.get("name") in ("_csrf", "formToken", "actionId", "expectedVersion", "actorId"):
            self.tokens[values["name"]] = values.get("value")


def request(opener, url, data=None, headers=None):
    req = urllib.request.Request(url, data=data, headers=headers or {})
    return opener.open(req, timeout=10)


def csrf_token(opener, url):
    return form_tokens(opener, url)["_csrf"]


def form_tokens(opener, url, action=None):
    with request(opener, url) as response:
        html = response.read().decode("utf-8")
    parser = CsrfParser(action)
    parser.feed(html)
    if not parser.tokens.get("_csrf"):
        raise RuntimeError(f"No CSRF token found in {url}")
    return parser.tokens


def page(opener, url, values=None):
    data = None if values is None else urllib.parse.urlencode(values, doseq=True).encode("utf-8")
    with request(opener, url, data) as response:
        return response.geturl(), response.read().decode("utf-8")


def command(opener, form_url, route, **fields):
    tokens = form_tokens(opener, form_url)
    envelope = {name: tokens[name] for name in ("_csrf", "actionId", "expectedVersion")}
    return page(opener, route, envelope | fields)


def verify_rests(opener, base_url):
    campaign_list = f"{base_url}/campaigns"
    setup, _ = page(opener, campaign_list, form_tokens(opener, campaign_list) | {"name": "Smoke table"})
    if not setup.endswith("/setup"):
        raise RuntimeError("Campaign setup did not open.")
    campaign = setup.removesuffix("/setup")
    command(opener, setup, setup, step=1, skip="true")
    command(opener, campaign, campaign + "/sessions")
    command(opener, campaign + "/settings", campaign + "/settings/hitDiceMethod/decisions", value="FIXED")
    characters = campaign + "/characters"
    sheet, _ = command(
        opener, characters + "/new", characters,
        step="review", speciesKey="srd-5.1:human", classKey="srd-5.1:fighter",
        fightingStyleKey="srd-5.1:defense", abilityMethod="STANDARD_ARRAY",
        abilityScores=[14, 13, 15, 8, 12, 10], skillChoices=["athletics", "perception"],
        languageChoices="elvish", equipmentChoices=[
            "srd-5.1:fighter-kit-0-0", "srd-5.1:fighter-kit-1-0",
            "srd-5.1:fighter-kit-2-0", "srd-5.1:fighter-kit-3-0",
        ], name="Smoke Fighter",
    )
    character = sheet.rsplit("/", 1)[-1]
    command(opener, sheet, sheet + "/edits", section="hit-points", currentHp=1, temporaryHp=0)

    rests = campaign + "/rests"
    for kind, minutes, expected_hp, clock, event in (
        ("short", 60, 10, 3600, "HitDieSpent"),
        ("long", 480, 13, 32400, "HitDiceRecovered"),
    ):
        new_form = rests + "/new?kind=" + kind
        options = dict(kind=kind, durationMinutes=minutes, participantIds=character)
        if kind == "short":
            options[f"spendCount[{character}]"] = 1
        _, preview = command(opener, new_form, rests + "/previews", **options)
        if 'id="rest-preview"' not in preview:
            raise RuntimeError(f"The {kind} rest preview did not render.")
        _, result = command(opener, new_form, rests, **options)
        if f'data-event="{event}"' not in result or f"{clock} seconds elapsed" not in result:
            raise RuntimeError(f"The {kind} rest result or clock was wrong.")
        _, character_sheet = page(opener, sheet)
        if f"{expected_hp} / 13" not in character_sheet:
            raise RuntimeError(f"The {kind} rest did not restore the expected hit points.")
    print("Short rest, long rest, Hit Dice, and game clock passed.")
    return campaign


def verify_no_media_scene_return(opener, campaign):
    scenes = campaign + "/scenes"
    _, listing = command(opener, scenes, scenes, name="Quiet archive", light="BRIGHT")
    scene = re.search(r'(/campaigns/[a-f0-9-]+/scenes/[a-f0-9-]+)/activations"', listing)
    if not scene:
        raise RuntimeError("The quiet scene could not be activated.")
    activation = urllib.parse.urljoin(campaign, scene.group(1) + "/activations")
    command(opener, scenes, activation)

    reminders = campaign + "/reminders"
    command(opener, reminders, reminders, trigger="combat-end", note="Count the shelves")
    encounters = campaign + "/encounters"
    encounter, _ = command(opener, encounters, encounters, name="Quiet archive fight")
    for _ in range(2):
        mapped_command(opener, encounter, encounter + "/combatants", monsterKey="srd-5.1:goblin")
    _, started = mapped_command(opener, encounter, encounter + "/start")
    if "/initiative-ties\"" in started:
        mapped_command(opener, encounter, encounter + "/initiative-ties", rollOff="true")
    mapped_command(opener, encounter, encounter + "/end")

    _, home = page(opener, campaign)
    if not all(text in home for text in (
        "Quiet archive", 'id="story-prompt"', "Count the shelves", "32400",
    )):
        raise RuntimeError("Ending combat without media did not restore the scene and its DM reminder.")
    print("No-media combat returned to the scene at the same game time and offered the DM reminder.")


def mapped_command(opener, encounter, route, trace_id=None, **fields):
    action = urllib.parse.urlsplit(route).path
    inputs = form_tokens(opener, encounter, action)
    body = urllib.parse.urlencode(inputs | fields, doseq=True).encode("utf-8")
    headers = {} if trace_id is None else {"X-Request-Id": trace_id}
    with request(opener, route, body, headers) as result:
        return result.geturl(), result.read().decode("utf-8")


def verify_cpp_fallback(opener, base_url, campaign, compose_project):
    deploy = Path(__file__).resolve().parent.parent
    compose = [
        "docker", "compose", "-p", compose_project, "-f", str(deploy / "docker-compose.yml"),
        "--env-file", str(deploy / ".env"), "--profile", "cpp",
    ]
    status_url = base_url + "/admin/status"
    _, status = page(opener, status_url)
    if "Unavailable. Using the Java pathfinder." in status or "Off. Using the Java pathfinder." in status:
        raise RuntimeError("The C++ pathfinder was not available at the start of the smoke test.")
    encounters = campaign + "/encounters"
    encounter, _ = command(opener, encounters, encounters, name="Pathfinder smoke")
    for _ in range(2):
        mapped_command(opener, encounter, encounter + "/combatants", monsterKey="srd-5.1:goblin")
    encounter_id = encounter.rsplit("/", 1)[-1]
    maps = campaign + "/maps"
    _, grid = mapped_command(
        opener, encounter, maps + "/blank-grids?" + urllib.parse.urlencode({"encounterId": encounter_id}),
        name="Pathfinder smoke grid", columns=30, rows=20,
    )
    match = re.search(r'data-map-id="([a-f0-9-]+)"', grid)
    if not match:
        raise RuntimeError("The blank grid did not render.")
    map_id = match.group(1)
    _, placement = mapped_command(opener, encounter, encounter + "/map-assignments", mapId=map_id)
    actors = re.findall(r'<option value="([a-f0-9-]+)"[^>]*>Goblin[^<]*</option>', placement)
    if len(set(actors)) != 2:
        raise RuntimeError("The map did not offer the two combatants for placement.")
    for actor, row in zip(actors, (0, 10), strict=True):
        mapped_command(opener, encounter, encounter + "/placement/tokens", combatantId=actor, cell=f"0,{row}")
    mapped_command(
        opener, encounter, maps + f"/{map_id}/squares?" + urllib.parse.urlencode({"encounterId": encounter_id}),
        obstacle=["1,0", "1,10"],
    )
    _, started = mapped_command(opener, encounter, encounter + "/start")
    if "/initiative-ties\"" in started:
        mapped_command(opener, encounter, encounter + "/initiative-ties", rollOff="true")
    move_route = encounter + "/moves"
    acting = form_tokens(opener, encounter, urllib.parse.urlsplit(move_route).path)["actorId"]
    row = 0 if acting == actors[0] else 10
    trace_id = str(uuid.uuid4())
    _, moved = mapped_command(opener, encounter, move_route, trace_id=trace_id, destination=f"2,{row}")
    if f"(2, {row})" not in moved:
        raise RuntimeError("The C++ move did not reach the far side of the wall.")
    logs = subprocess.run(compose + ["logs", "--no-color", "pathfinder"], check=True, capture_output=True, text=True)
    if not any(trace_id in line and '"/v1/path"' in line and '"status":200' in line
               for line in (logs.stdout + logs.stderr).splitlines()):
        raise RuntimeError("No successful C++ path lookup matched the movement request.")

    subprocess.run(compose + ["stop", "pathfinder"], check=True)
    try:
        _, moved = mapped_command(opener, encounter, move_route, destination=f"3,{row}")
        if f"(3, {row})" not in moved:
            raise RuntimeError("The move did not finish after the pathfinder stopped.")
        _, status = page(opener, status_url)
        if "Unavailable. Using the Java pathfinder." not in status:
            raise RuntimeError("The installation did not report the Java fallback.")
        wait_until_ready(opener, base_url)
    finally:
        subprocess.run(compose + ["start", "pathfinder"], check=True)
    print("Mapped movement used C++, then succeeded with Java after stopping the pathfinder.")


def wait_until_ready(opener, base_url):
    deadline = time.monotonic() + 120
    last_error = None
    while time.monotonic() < deadline:
        try:
            with request(opener, f"{base_url}/health") as response:
                body = response.read().decode("utf-8")
                if response.status == 200 and '"status":"UP"' in body.replace(" ", ""):
                    return
                last_error = RuntimeError(f"Readiness response was not UP: {body}")
        except (OSError, urllib.error.URLError) as error:
            last_error = error
        time.sleep(2)
    raise RuntimeError(f"Application did not become ready: {last_error}")


def run(base_url, compose_project=None):
    cookies = http.cookiejar.CookieJar()
    opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(cookies))
    wait_until_ready(opener, base_url)

    suffix = secrets.token_hex(4)
    username = f"smoke-{suffix}"
    password = f"Walking-Skeleton-{secrets.token_hex(10)}!"
    display_name = "Smoke Test Admin"

    tokens = form_tokens(opener, f"{base_url}/register")
    payload = urllib.parse.urlencode({
        "_csrf": tokens["_csrf"],
        "formToken": tokens["formToken"],
        "username": username,
        "displayName": display_name,
        "password": password,
    }).encode("utf-8")
    with request(opener, f"{base_url}/register", payload) as response:
        if response.status != 200 or not response.geturl().endswith("/campaigns"):
            raise RuntimeError(f"Registration did not reach the campaign list: {response.geturl()}")
    print("Readiness passed and first-account registration completed.")

    # Start a fresh browser session to verify password sign-in independently of registration.
    opener = urllib.request.build_opener(
        urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar())
    )
    token = csrf_token(opener, f"{base_url}/login")
    payload = urllib.parse.urlencode({
        "_csrf": token,
        "username": username,
        "password": password,
    }).encode("utf-8")
    with request(opener, f"{base_url}/login", payload) as response:
        body = response.read().decode("utf-8")
        if response.status != 200 or not response.geturl().endswith("/campaigns"):
            raise RuntimeError(f"Login did not reach the workspace: {response.geturl()}")
        if not re.search(r"<h1[^>]*>Campaigns</h1>", body):
            raise RuntimeError("The authenticated campaign list did not render.")
    print("Login and authenticated workspace passed.")
    campaign = verify_rests(opener, base_url)
    verify_no_media_scene_return(opener, campaign)
    if compose_project:
        verify_cpp_fallback(opener, base_url, campaign, compose_project)


if __name__ == "__main__":
    try:
        parser = argparse.ArgumentParser()
        parser.add_argument("url", nargs="?", default="http://localhost:8080")
        parser.add_argument("--compose-project", help="Verify a clean Compose project's C++ fallback")
        args = parser.parse_args()
        run(args.url.rstrip("/"), args.compose_project)
    except Exception as error:
        print(f"Smoke test failed: {error}", file=sys.stderr)
        sys.exit(1)
