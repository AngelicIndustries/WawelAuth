# Direct Forge and Crucible checks

This opt-in test runs a real 1.7.10 client against a disposable dedicated server on
127.0.0.1. All three modes use the built WA client with the vanilla picker enabled.
Run all three against Forge first, then change only the server distribution.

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

## Crucible dev-286

Use a prepared [staging 945aae8 server](https://github.com/CrucibleMC/Crucible/releases/tag/staging-945aae8).
Point `CRUCIBLE_RUNTIME` at the directory with the original
`Crucible-1.7.10-staging-945aae8-dev-286-server.jar`, accepted `eula.txt` and
the installed `libraries/` tree including its `.jar.md5` files. The runner
checks the release SHA-256 and the startup banner. It copies no plugins,
server configs or worlds. Use the same Java 8 runtime and client jars.

```sh
set -- --mcharness ../McHarness --server crucible --runtime "$CRUCIBLE_RUNTIME" \
  --wa "$WA_JAR" --angel "$ANGEL_JAR" --java "$JAVA8_HOME/bin/java"
python3 -Bu tests/harness/forge.py "$@"
python3 -Bu tests/harness/forge.py "$@" --wa-disabled
python3 -Bu tests/harness/forge.py "$@" --local-auth
```

## What counts as a pass

Each row starts with a new ping. The probe saves the reminder through WA,
uses the picker keyboard controls, reloads the saved entry from disk and
connects via Forge. The client must see the expected UUID, name and XP level.
The server must log a loopback login with an entity ID and a departure.
Crucible can send the join announcement to the client without logging it.
The reminder count comes
from the client chat log for that join alone.

| Server start | Account | Reminder | XP level |
|---|---|---|---|
| First | WaAlpha | Sign in once | 0 to 7 |
| First | WaBeta | None | 0 to 19 |
| Second | WaAlpha | Register once | 7 |
| Second | WaBeta | Sign in once | 19 |

With local auth, the first ping after each server start also triggers three
independent protocol 5 status checks. An ordinary ping should get one reply
without WA, an AngelLib ping should get one with local auth, then another
ordinary ping should get one without WA. The AngelLib handshake declares
port zero while connecting to the same listening port. Count all status
packets up to the pong. Reject duplicate replies even if the first is valid.
After each local-account join, wait for the server's cached population
sample to refresh. Both ordinary and AngelLib replies must report one
online player and include the current name and UUID in the hover sample.
This catches the case where the Bukkit response keeps the count but
drops the profiles used by the multiplayer screen and TabFaces.

The unpatched dev-286 run with AngelLib 1.0.4 and WA `3ec7762` fails here.
The marked ping returns `['local', 'none']`. The second reply clears the
provider in the real client. The dev-286 mixins keep the Bukkit reply and
apply AngelLib metadata to it. The expected sequence matches Forge.
Verify both accounts still join after restart. Offline controls exercise
the join path without requiring the local provider.

The dedicated server mixins target the original dev-286 jar by SHA-256.
A different jar with the Crucible bootstrap marker stops at mixin
selection, including when WA's server module is off. A version string
alone does not establish compatibility.

The runner stops the server, checks both UUID-named player files and reopens
the same world. XP is deterministic. In 1.7.10 the give command drops an item
that a stationary player can miss. The test covers saved player state.
The single-client control covers XP. The two-client replay below adds inventory
markers and teams. Plugin approval remains a separate check. A missing-team
message from GTNHLib is reported as a warning.

## Same-name replay

Use the same arguments as the Forge or Crucible control above. Use the matching
McHarness checkout with the `skin`, `source`, `markers` and `team` probe actions.
Budget for two bare clients and two dedicated servers. Run one distribution at
a time.

```sh
python3 -Bu tests/harness/collisions.py "$@"
python3 -Bu tests/harness/collisions.py "$@" --seed 67 --expect-shared-team
```

The default checks for separate scoreboard teams and currently reports a
regression on 1.7.10. The second command requires the exact known behavior.
Remove `--expect-shared-team` when verifying a fix. Other discrepancies fail
either way. The optional seed varies join order and adds one to three extra
reconnects on each side of the restart. The sequence is printed before play.

The primary server accepts its own local accounts and the second WA server
as a fallback called Zeta. Both issue a profile named WaTwin. The test reads
their UUIDs independently from the two temporary databases, checks the saved
picker choice, the server's remembered provider, the client's provider mapping
and the ordinary and AngelLib status samples. It checks both UUID-named
player files and repeats the visits after restarting only the primary.

| Issuer | XP | Inventory marker | Skin RGB | Operator command | Intended team |
| --- | --- | --- | --- | --- | --- |
| local | 7 | One diamond | d44617 | Allowed | TwinRed |
| Zeta | 19 | One emerald | 176bd4 | Denied | None |

The probe uploads solid-color skins through the account manager. It reads
a face pixel from each entity's decoded skin. A second client stays on the
server across the post-restart switches and checks those same pixels and
provider associations. This checks the selected texture, not the rendered
frame. Only the local profile gets assigned to TwinRed. On affected builds
the other profile inherits the team after that assignment.

Finally the other issuer supplies a second WaAlpha while the observer is
online as WaAlpha. Require duplicate-name refusal, continued observer
presence with the original UUID and issuer, and no admission, saved player
file or remembered join binding for the rejected UUID.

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
