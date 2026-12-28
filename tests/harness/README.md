# Direct Forge checks

This opt-in test runs a real 1.7.10 client against a disposable dedicated server on
127.0.0.1. All three modes use the built WA client with the vanilla picker enabled.
Run all three before comparing another server implementation.

## Run locally

Run the fast checks from WawelAuth with Python 3.10 or later. They use the
standard library and need no Minecraft installation.

```sh
python3 -B -m unittest discover -s tests/harness -v
```

The game runs require Linux, Xvfb, Java 8 for the server, and a working
McHarness bare client setup with Java 25 and ModpackCI.
Use the checkout containing `probe/src/harness/WawelAuthVerbs.java`.
McHarness currently reads the cached Forge universal jar from the Gradle
cache and the wrapper and packwiz metadata for UniMixins, GTNHLib and ModularUI 2
from `~/Projects/Modding/AdventuraArcana`. Provisioning may download dependencies.

Set `FORGE_RUNTIME` to a prepared server directory containing
`forge-1.7.10-10.13.4.1614-1.7.10-universal.jar`, `minecraft_server.1.7.10.jar`,
`libraries/` and an already accepted `eula.txt`. The runner copies those jars
and the EULA file. The source server is never started. Set `WA_JAR` to the
built CurseForge distribution and `ANGEL_JAR` to the production AngelLib jar
(tested with 1.0.4). Use paths without spaces, commas or @ signs.

```sh
set -- --mcharness ../McHarness --runtime "$FORGE_RUNTIME" \
  --wa "$WA_JAR" --angel "$ANGEL_JAR" --java "$JAVA8_HOME/bin/java"
python3 -Bu tests/harness/forge.py "$@"
python3 -Bu tests/harness/forge.py "$@" --wa-disabled
python3 -Bu tests/harness/forge.py "$@" --local-auth
```

- The stock server has no mods and runs in offline mode. The expected UUID
  comes from the vanilla offline player name.
- The WA-disabled server has the same mods as the local-auth server, with WA's
  server module switched off and Forge in offline mode. Verify the startup
  message and absence of a WA database. This separates mod interactions from
  those specific to local authentication.
- The local-auth server runs in online mode with WA, the client dependencies
  and no fallback providers. The client checks the ping advertises the
  fixture's exact local endpoint. It creates two synthetic accounts using
  WA's account manager. Expected UUIDs come from the private server database.

## What counts as a pass

Each row starts with a new ping. The probe saves the reminder through WA,
uses the picker keyboard controls, reloads the saved entry from disk and
connects via Forge. The client must see the expected UUID, name and XP level.
The server must log both admission and departure. The reminder count comes
from the client chat log for that join alone.

| Server start | Account | Reminder | XP level |
|---|---|---|---|
| First | WaAlpha | Sign in once | 0 to 7 |
| First | WaBeta | None | 0 to 19 |
| Second | WaAlpha | Register once | 7 |
| Second | WaBeta | Sign in once | 19 |

The runner stops the server, checks both UUID-named player files and reopens
the same world. XP is deterministic. In 1.7.10 the give command drops an item
that a stationary player can miss. The test covers saved player state.
Inventory contents, team membership, plugin approval and same-name
accounts on different providers need separate checks.
A missing-team message from GTNHLib is reported as a warning.

## Cleanup and limits

Each run gets a temporary McHarness root, game homes, databases, world, logs,
probe build and display. Both games require local WA storage. The client
checks the live database path before creating accounts. Existing desktop
profiles and worlds are never inputs. The launcher dependency cache is shared.

On completion, exceptions, Ctrl-C or SIGTERM the runner attempts an orderly
stop, retires its process groups and calls McHarness scratch cleanup. A pass
requires a client quit, clean server saves and removal of the temporary root.
SIGKILL and machine failure cannot run Python cleanup.
This runner is intended for local use. Keep the terminal output for failure reports.
