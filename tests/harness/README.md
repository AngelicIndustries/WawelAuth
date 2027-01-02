# Direct Forge and Crucible checks

This opt-in test runs a real 1.7.10 client against a disposable dedicated server on
127.0.0.1. All three modes use the built WA client and its standalone picker.
Run all three against Forge first, then change only the server distribution.

## Compare the packaged 1.7.10 and 1.20.1 clients

Build with `./gradlew fatJar` and `./gradlew -p ports/forge1201 assemble`.
Use the bundled desktop jar and the remapped 1.20.1 distribution jar. Launch
Forge 47.4.29 in Fjord once to populate its libraries and assets. The probe
uses JDK 17, Pillow, Python cryptography, Xvfb, xdotool and ImageMagick.

```sh
python3 -B tests/harness/gui_ports.py --mcharness ../McHarness \
  --wa "$WA_JAR" --angel "$ANGEL_JAR" --modern-wa "$MODERN_WA_JAR" \
  --fjord "$HOME/.local/share/FjordLauncher" --java /usr/lib/jvm/java-17-openjdk/bin/java \
  --out build/reports/gui-ports --check-frames
```

Use `--client DIR` for a separate Forge installation with `versions/` and
`libraries/`. Both games run in disposable directories with synthetic data.
Legacy pack setup may download dependencies. The 1.20.1 probe compiles into
a temporary mod. No test mod is installed in Fjord or bundled with WA.

Open `index.html` in the output folder. Click an image and press Space to
swap versions. Filter by status or use a link such as `#delete_provider`.
The page embeds the images and works offline. Keep the other files to
refresh individual views with `--only managed login`, list IDs with `--list`,
or rebuild with `--render-only --out build/reports/gui-ports`. Use a fresh
output folder after changing any jar.

`--check-frames` fails after publishing the report if paired WA popups
differ in frame bounds or button top edges and colors. Selected manager
dialogs also check the dimmed heading behind the popup. Inspect text,
previews, tooltips and full screens visually. Every scene requires both
ports. Several legacy settings pages share a modern counterpart. The probes
also check empty and populated server pickers for extra launcher rows. The
modern probe checks that dismissal writes no account and that accepting
a synthetic profile produces the toast without a second sign-in. No live login or account deletion is required.

## Historical ModularUI comparison

Use the current desktop WA jar, the desktop jar built from `ba02a1a` as
`CLASSIC_WA_JAR`, and AngelLib. Run from the WawelAuth checkout.

```sh
python3 -B tests/harness/gui_gallery.py --mcharness ../McHarness \
  --wa "$WA_JAR" --classic-wa "$CLASSIC_WA_JAR" --angel "$ANGEL_JAR" \
  --out build/reports/gui-gallery
```

Open `build/reports/gui-gallery/index.html`. The page embeds every PNG and
works offline. Use the arrow keys to browse, click to enlarge or append a
view ID such as `#credentials` to the URL. Keep the adjacent files for reruns.

- `--list` prints the view IDs.
- Add `--only login picker` to the capture command to refresh individual views.
- `--render-only --out build/reports/gui-gallery` rebuilds the page without
  launching Minecraft. Use a fresh directory when changing either WA jar.
- Add `--check-frames` to either command to compare the outer borders of
  paired popups in pixels. This requires Pillow. The page stays available
  if a check fails. Review control placement and full screens visually.

McHarness launches two disposable Forge clients in sequence. The first omits
ModularUI and captures the standalone and shared screens. The second runs
the default ModularUI manager and picker. Both use a 960×540 window at
scale 2. The probe opens real forms with synthetic profiles, sample keys and
mock responses. Connection-dependent popups render over a menu without a
live session. Native file pickers, external browsers and transient animation
frames are outside this catalog. Use the replays below for behavior checks.

To add a view, declare its steps and expected panel in `gui_gallery.py`.
Add any new fixture actions to `WawelGalleryVerbs.java`. The harness compiles
that file only in the scratch probe for this replay.

## Standalone account screens

Use the McHarness checkout with `WawelStandaloneVerbs.java` and the HTTPS
fixture support in `WawelAuthVerbs.java`. The menu replay
creates two disposable offline profiles and checks provider settings, proxy
draft reset and the server binding after reloading the server list. It also
passes a synthetic file to the drop handler, cancels the preview, checks
native dialog cancellation, applies a skin, verifies byte-for-byte export,
exports a cape and tests cancelled and confirmed resets. The scratch probe
supplies file selections at the platform boundary. Native dialogs and OS
drag events need separate checks. Pass `--lan` for a scratch world's LAN settings.
Screenshots are optional and require a new directory. Add `--sizes` to either
replay to check visible buttons for overlap and clipping. Nine views across
the two replays also resize to 320×240 and 640×360 GUI units at scale 2,
then return to the original viewport. With `--shots`, the replay checks each
PNG's pixel dimensions and keeps a separate capture for each size.

```sh
python3 -B tests/harness/standalone_ui.py --mcharness ../McHarness \
  --wa "$WA_JAR" --angel "$ANGEL_JAR" --lan --shots "$NEW_DIRECTORY"
```

For cape playback replace `--lan` with `--animated-cape first.gif
--animated-cape second.png`. Each input should be a GIF or APNG with
visibly different frames. The replay copies the files into scratch,
applies each in turn, reads back the OpenGL texture across multiple ticks,
then checks removal. Using several files tests texture reuse. With
`--shots`, screenshots include the supplied artwork.

Use `--check-renderer cape --extra-mod "$SKIN_MOD_JAR"` to compare the active
and preview renderer classes, model isolation and texture height. The replay
checks the camera and player after drawing. Review the resulting classic and
slim screenshots for missing limbs. For wings use `--check-renderer elytra`
with `--extra-mod "$ET_FUTURUM_JAR"`. Repeat `--extra-mod` to test combinations.

Omit `--angel` to run the entire replay without AngelLib.
The default fixture includes ModularUI for coexistence checks. Add
`--without-modular-ui` to omit it. Both use the standalone screens.
To check a registered
account, replace `--lan` with `--runtime "$CRUCIBLE" --java "$JAVA8_HOME/bin/java"`.
This mode exercises registration and login against a disposable local server,
then opens Credentials and reads the initial two-step verification status.
It stops before enrollment. Install Python `cryptography` and put a JDK with
`keytool` on PATH for this mode. Only the scratch client's copy of the Java trust
store receives the local issuer.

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

For the minimal client and server, omit `--angel` from the arguments above
and add `--without-modular-ui`. With `--angel`, use `--angel-side client`
or `--angel-side server` to test mixed installs against a WA server. The
default installs AngelLib on both sides when its jar is supplied.

The local control also checks the legacy AngelLib hostname marker and
an HTTP path outside WA. With server-side AngelLib, a disposable loopback
service receives that request through a configured reverse proxy route.
Without it WA returns 404. All configuration stays in the test directory.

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

For two-step sign-in, install Python `cryptography` in the test environment.
Run `python3 -Bu tests/harness/factors.py "$@" --dependencies "$DEPS"` with
the folder containing GTNHLib, ModularUI2 and UniMixins. This dedicated test
uses a synthetic WA account, trusts only the temporary HTTPS certificate and
checks enrollment, session revocation, a restart, sign-in with an external
authenticator, profile continuity, device replacement, recovery code regeneration,
removal and a confirmed console reset. It can
take an extra 30 seconds for a fresh code. It also supports Crucible below.

Add `--external-https` to use a temporary CA, intermediate and wildcard
certificate. The connection stays on loopback and verifies `mc.wa.example.test`
without changing DNS. The replay replaces the two PEM symlinks separately,
checks that a partial renewal keeps the old leaf, and waits for automatic
reload. It also checks expiry warnings, manual reload, factor key rotation,
restart, sign-in and recovery. All keys stay in the disposable server tree.

For an intercepted join, run `python3 -Bu tests/harness/forge.py "$@" --login-screen`.
It checks login cancellation, the saved binding and exactly one admission after login.
It clears the choice, picks an existing row to join and reloads the entry for a direct rejoin.
It then opens Multiplayer with the saved row, renders the list and clicks its castle to open the picker.

Run `python3 -Bu tests/harness/forge.py "$@" --registration-screen INVITE_ONLY`
with `OPEN`, `INVITE_ONLY` or `CLOSED`. Joining with an empty store must
open the picker. Check the advertised policy and Register button. Closed servers must
still allow sign-in. The other runs clear the ping mid-form, cancel, reopen,
check password confirmation and sign in to resume the join. The
invite-only run also checks a missing invite, rejection and a one-use invite.

Run `python3 -Bu tests/harness/forge.py "$@" --provider-screen` to exercise
the manager's provider actions. Compare the review with the server ping,
check that only Trust saves the provider, and verify account IDs through
rename and deletion. The last step opens the existing proxy dialog.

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

To test client-only AuthMe sign-in, run
`python3 -Bu tests/harness/authme.py "$@" --authme "$AUTHME_JAR"`
with the pinned [AuthMe 5.4.0 release](https://github.com/AuthMe/AuthMeReloaded/releases/tag/5.4.0).
The fixture installs no server mods. It checks that stock prompts open the right
form with no picker setup, session restoration stays quiet, and dismissal lasts
through repeated prompts. It checks a rejected registration and a corrected
retry in the same form, reopening, cancelling and confirming logout through
the pause menu button, the absence of that button in chat and login on rejoin. The fixture cycles **Plugin login forms**
through all four modes, saves Disabled, then switches
Minecraft accounts and checks that the server setting still applies. It uses a
fresh synthetic password in a disposable game. Crucible can log command arguments
by default, so the fixture sets `commands.log` to `false` in its own `spigot.yml`
and checks the game logs.

Add `--registration-timeout` for a separate 15-second AuthMe timeout test.
Cancel the first draft, complete the second offline and reconnect manually.
The fixture checks for two timeout kicks and reads AuthMe's SQLite database
before and after confirmation. Only the final Register click should create a row.

For the separate two-factor test, set `PAPER_RUNTIME` to a directory containing
an accepted `eula.txt` and the five jars pinned in `authme_totp.py` (Paper
1.21.11 build 133, AuthMe 6.1.0 for Paper, ViaVersion and ViaBackwards 5.13.2,
ViaRewind 4.2.1). Use Java 21 for Paper and install Python's `cryptography`
package. First startup needs network access for server dependencies.

```sh
python3 -Bu tests/harness/authme_totp.py --mcharness ../McHarness \
  --runtime "$PAPER_RUNTIME" --java "$JAVA21_HOME/bin/java" \
  --wa "$WA_JAR" --angel "$ANGEL_JAR"
```

The fixture uses chat prompts for the 1.7.10 client and disables session
restoration. It enrolls a disposable player, reconnects, checks that the
challenge follows Login, retries an expired code with a fresh one and cancels
logout. Keep the temporary logs private. Enrollment details appear in chat.

For LimboAuth, use a separate runtime directory with an accepted `eula.txt`,
`minecraft-1.7.10-server.jar`, `velocity-4.2.0-30.jar`,
[`limboapi-1.2.0.jar`](https://github.com/Elytrium/LimboAPI/releases/tag/1.2.0)
and [Elytrium's development build of `limboauth-1.1.14.jar`](https://github.com/Elytrium/LimboAuth/releases/tag/dev-build).
The identically named release jar failed on the first command with
`NoSuchMethodError` in Velocity's `Ratelimiter.attempt`. The harness checks
the exact SHA-256 values in `limboauth.py`. Install Python's `cryptography`
package and ZBar's `zbarimg`. Allow network access for first-start dependencies.

```sh
python3 -Bu tests/harness/limboauth.py --mcharness ../McHarness \
  --runtime "$LIMBO_RUNTIME" --java "$JAVA8_HOME/bin/java" \
  --proxy-java "$JAVA25_HOME/bin/java" --wa "$WA_JAR" --angel "$ANGEL_JAR"
```

The fixture runs one client, a loopback proxy and two vanilla backends.
Add `--registration-timeout` to run the registration draft check separately.
LimboAuth disconnects the client after 15 seconds. On the first timeout,
Escape must discard the draft and show the disconnect screen. On the second,
finish the confirmation offline. A mismatch must keep the player disconnected.
Reconnect should restore both fields only after a fresh registration prompt.
The backend must stay empty until the player confirms Register.

The default run keeps the longer two-minute timeout.
It checks registration, session restoration, a fresh login and two-step
verification. Registration, login and code entry each get a rejected
submission and a corrected retry. The test enables 2FA from the pause menu’s **#** button,
reads the generated QR with ZBar, deletes the image and checks the game
logs for enrollment data. It opens the recovery page, then uses the red
account icon to open logout directly. It unchecks **Disconnect afterwards**
and confirms logout. The player stays connected and needs
a fresh login on rejoin. After both transfers the test turns off 2FA,
cancels an unchecked logout and reopens the dialog. Confirming the
restored default returns the client to Multiplayer and requires login again. A subsequent ordinary
disconnect still allows session restoration.
The backends send literal test prompts so the client can transfer with an
open or dismissed form. No response is sent to these prompts. The test
database and scripted inputs stay in the disposable run.

The harness compiles McHarness's `probe/server/LimboVeto.java` with the
JDK beside `--proxy-java`. It cancels the first `PostAuthorizationEvent`
after successful password and code verification. LimboAuth may already
have printed a success message. Check the actual disconnect reason, the
absence of the player on both backends and a fresh two-step login on retry.

### Proxy profile forwarding

Use an installed Crucible dev-286 runtime with its libraries and accepted
EULA, Python with Pillow, and a proxy directory containing the pinned jars
for the chosen run. Velocity uses `velocity-4.2.0-30.jar`. The BungeeCord
fixture uses the 1.7-compatible fork Travertine, `travertine-1.16-191.jar`
and its matching `cmd_send-1.16-191.jar`. Use Java 8 for Crucible and
Travertine and JDK 25 for Velocity and compiling the test plugins.

```sh
for proxy in velocity travertine; do
  python3 -Bu tests/harness/forwarding.py --proxy "$proxy" --mcharness ../McHarness \
    --runtime "$CRUCIBLE_RUNTIME" --proxies "$PROXY_JARS" --java "$JAVA8_HOME/bin/java" \
    --proxy-java "$JAVA25_HOME/bin/java" --wa "$WA_JAR" --angel "$ANGEL_JAR" || break
done
```

A real WA client visits two Crucible backends in order, first → second →
first. The offline control has a UUID-specific permission on first. The
client then registers a same-named account on a separate WA issuer and
uploads a skin. The proxy fixture supplies that public profile. Each visit
checks the login reply, client player, Bukkit identity, permission, signed
texture property and client skin where present. Each backend must save
both UUIDs separately. A final reconnect selects the offline account
while the proxy keeps the WA profile to check the client UUID guard.

For the two-client replay, add `--tabfaces "$TABFACES_JAR"` to the command above.
Use a release jar with a matching sources jar for McHarness. This mode runs two
Forge clients and two WA issuers. Each client knows only its own issuer at login.
The runner provides public issuer data. Both plugins compile against the
portable classes extracted from `--wa` and use WA's codecs for `WAUTH|CAPS`
and `WAUTH|PP`. Use matching versions of WA and the McHarness server probes.

The first backend receives automatic announcements after Velocity's
`ServerPostConnectEvent` or Travertine's `ServerSwitchEvent`. The fixture
sends capabilities and the full roster to everyone on that backend after
each arrival or departure. The second backend stays silent. No console
command triggers delivery.

The replay checks both clients' provider mappings after every move, even
when one player stays behind. It compares the remote entity, TabFaces
lookup and rendered tab overlay on join, transfer to the silent backend,
return and reconnect. After both clients disconnect, the runner restarts
the proxy JVM with the same temporary SQLite directory. It checks the rows
before and after restart. Each admitted identity must keep its name and
UUID with exactly one write across both processes.

Add `--same-name` alongside `--tabfaces` to register `Jack` on both issuers.
The runner supplies one public profile at a time, always under the original
name. The first client cancels from the connecting screen after reserving
`Jack`. Neither backend should see a player and the directory must stay
empty. On retry the fixture holds that reservation while the second client
joins as `Jack_2`. Only the second assignment should be saved at this point.
Once both are online, the clients check the login reply, local player, tab
list, entity names and world lookups. After restart `Jack_2` reconnects
first. Bukkit must receive the original UUID and signed textures on each
visit.

### Online proxy authentication

Add `--online --same-name --tabfaces "$TABFACES_JAR"` to either proxy
command above. Both clients sign in with disposable WA accounts on separate
issuers. The fixture provides only the two issuer URLs and public keys.
Velocity uses `mojang.sessionserver` and Travertine uses `waterfall.auth.url`
to call the same loopback `hasJoined` handler. It verifies the session, reserves the name and returns
the UUID, assigned name and signed properties. The login event must match
that verification before forwarding. Velocity supplies the server ID hash.
Travertine carries a one-use reference in the verified response. Its login
event removes the reference and retains the result on the pending connection
until player creation.

The runner first limits the proxy to the other issuer and checks for a
refusal. It restores both issuers, pauses the first authenticated login
before player creation and clicks Cancel. Neither attempt should reach
Bukkit or persist a name. After the 15-second reservation expires, the
clients join in sequence, play together and reconnect in reverse order
after a proxy restart. The first player's UUID has a test permission on the
first backend only. Every visit checks the signed texture against the
property returned for that login. Both worlds must save both UUIDs.

### Standalone Velocity plugin

Build the plugin as described in [the proxy guide](../../tools/proxy/README.md).
For the two-client Velocity run, add `--velocity-plugin "$PLUGIN_JAR"`
with `--online --same-name --admission --tabfaces "$TABFACES_JAR"`.
Use `--split-hosts` or the WireGuard wrapper below. The runner installs
only the supplied jar on the proxy. It first excludes one issuer, checks
the refusal and then restarts with both. McHarness `69e27cd` or newer
checks the ordered provider list on both clients before login and again
after refreshing the same entry. Both destinations must publish
the correct provider roster. Each player must retain their texture
fingerprint across transfers within a login. The runner stages two certificates
for the second backend under the same temporary CA. It tests the original
certificate, restarts Velocity and reconnects both players in reverse order.
With both players on the first backend, it restarts the second with its new
certificate and repeats the transfer. Finally it removes the old peer, rotates
the proxy certificate and repeats the trip after another proxy restart.
Each round checks both assignments in `names.db` and the player list.
The final check reads the UUID inside each player save on both servers
and compares it with the assigned profile.
Keep the fixture run for injected errors and the silent backend control.

Add `--existing-worlds` to the standalone two-client command to run a
separate migration rehearsal. It creates two independent Crucible worlds
with the same two players, different inventories, XP and opposite operator
grants. Both players are named Jack at their respective issuers. One world
uses unique names from the start. The other begins with both players named
Jack and goes through WA's operator review using known fixture UUIDs.
The [migration planner](../../tools/proxy/README.md#plan-a-migration-from-stopped-worlds)
must block both unassigned saves before review. After approval it must
retain both owners and both holds, and flag the stale operator label.
The runner checks conflicting assignments, issuers and holds on extra
database copies.

The runner approves the verified fixture report by digest. A whitespace
change to a separate copy of `ops.json` must invalidate approval. The
[staging tool](../../tools/proxy/README.md#stage-an-approved-directory-offline)
then builds a fresh database from the unchanged inputs. The runner checks
the receipt and exact rows before starting the trial network.

It copies each world and its `ops.json` to a separate backend, joins
Jack_2 first, switches both players and returns them to the first world.
It checks the live clients, Bukkit permissions, saved player data and
unchanged source files. Compare operator UUIDs with the effective Bukkit
permission. The old `ops.json` label can still say Jack for Jack_2.

After shutdown the runner restores the previous proxy database byte for
byte and checks its original hold after restarting Velocity. Both clients
then join each restored standalone world directly. The same UUID, name,
inventory and XP checks apply after rollback.

Add `--permissions-ex "$PEX_JAR"` with
[PermissionsEx 1.22.10](https://github.com/PEXPlugins/PermissionsEx/releases/tag/STABLE-1.22.10)
to exercise the file backend. Each world grants the non-operator
`wa.fixture` and denies the operator by UUID. The observer checks the
effective permission on standalone joins, transfers and restored joins.
This variant changes a copy of `permissions.yml` for the stale approval
check and copies each stopped plugin store alongside its world.

The default rehearsal uses synthetic Galacticraft and EnderStorage NBT
for the legacy name review. The runner accepts no existing world or
database paths.

#### Modded transfers

Add `--world-mods "$MOD_DIR"` alongside `--existing-worlds` and
`--permissions-ex "$PEX_JAR"` to run the two clients and both worlds with
real mods. Use McHarness with `probe/server/WorldTransferProbe.java`
and the `wagc stations` action in `probe/src/harness/WawelGcVerbs.java`.
Supply the six release jars named in [world_mods.py](world_mods.py).
The runner verifies their SHA-256 hashes. Galacticraft 3.4.41-GTNH and
EnderStorage 1.8.9 come from GTNH 2.9.3. The four dependencies match the
multiplayer Galacticraft replay below.

Both worlds assign unique names from the start. The station owner,
Galacticraft equipment, XP, inventory and private frequency 123 differ
by player and world. The server probe seeds the station and channels on
the original standalone joins. On transfers and rollback it reads them
using the logged-in player. It checks the orbit provider and Galacticraft's
list of possible destinations. Both clients inspect the synchronized
oxygen mask and thermal boots slots. They must register only the current
world's station (901 or 902) after each transfer. After shutdown the runner
reads the active EnderStorage bank because the mod can rotate files
during a save. The inventory check looks up the Tinkers' Construct
starter manual in the saved Forge registry.

Add `--orbit` with McHarness's `wagc dimension` action to exercise
Galacticraft travel and saved-dimension recovery. The standalone owner
travels via `WorldUtil.transferEntityToDimension` in creative mode to
avoid suffocation during the test. The server places a marker block
in the station chunk and the owner disconnects there. The other player
stays in the overworld. Before staging, both players rejoin independent
copies directly to check that a fresh connection restores the saved
dimension without Velocity. Each stopped save must retain the right
`Dimension` tag before staging, after transfers and after rollback.
On the first, second and first backends in sequence, Jack must see
901, 0, 901 and Jack_2 must see 0, 902, 0. Both the client and server
check the player, world provider and station block. The restored
standalone joins repeat the checks without another teleport.
These IDs exceed the signed byte in the 1.7.10 join packet. A client
reading `-123/901/57` has found the right world and marker but assigned
the truncated dimension to the player.

The pinned Velocity 4.2.0 build 30 fails this optional case on the first
switch to station 902. It copies the signed byte (`-122`) into the final
respawn packet. An isolated trial with a patched proxy restored the full
Forge dimension on both transfers. The stock `--world-mods` run omits
orbital travel and still checks station ownership and synchronization.

#### Full-pack persistence

Run the complementary mod-save test on Forge 1614 with the GTNH 2.9.3
Java 8 server archive and McHarness's updated `EnderStorageProbe`.

```sh
python3 -Bu tests/harness/pack_migration.py --mcharness "$MCH" \
  --runtime "$FORGE_RUNTIME" --java "$JAVA8" --proxy-java "$JAVA25" \
  --wa "$WA" --angel "$ANGEL" --gtnh "$SERVER_ZIP"
```

Pass `--dependencies "$MODS"` to reuse the adjacent FalsePattern cache.
The pack supplies the mods and configs. The probe uses Forge fake players,
Galacticraft's station data API and actual EnderStorage chests and tanks.
It reopens a copy with the staged directory and visits the suffix owner
first. This checks server persistence separately from the two-client
Velocity run. Allow 6 GiB of heap and 18 GiB of free disk before starting.

#### Status only

For startup and status checks without game clients, run the following
command. Only the marked 1.7.10 status request should receive WA data.

```sh
python3 -B tests/harness/velocity_release.py --proxies "$PROXY_DIR" \
    --proxy-java "$JAVA25_HOME/bin/java" --velocity-plugin "$PLUGIN_JAR"
```

### Backend admission on Crucible

Add `--admission` to either online replay and install Python's
`cryptography` package (42 or newer). Use McHarness `d546ff1` or newer. The
runner installs WA alone for admission on both fresh Crucible backends.
It provisions a disposable CA with `tools/proxy/admission.py`.
Direct WA account hosting stays off on those two servers.
The proxy and the backends use separate temporary certificates for the
confirmation channel. The forwarded transfer ID is only a correlation
value. The backend removes it before loading the player.

The backend checks the transfer on a worker before Forge asks for the
saved dimension. Only confirmed returning owners may use that lookup.
After channel registration, a worker waits for the proxy to commit ownership
before the server loads the player. The server thread must still process a
console command during a delayed response.

Exercise a veto, a disconnect before commit and a lost acknowledgement.
Only the last case may leave an owner. None may create a player save.
Then refuse a switch while both clients are together, check the original
world and roster and retry. Check dimension lookup, admission, player load
and Bukkit join in order. The proxy or first backend must see assigned-name
support when the renamed player signs in. Transfers can use that evidence
until the client disconnects.

Add `--split-hosts` to the guarded replay to simulate separate hosts
on Linux. The proxy uses 127.0.0.1 and the backends use 127.0.0.2 and
127.0.0.3. A status ping from 127.0.0.4 must be refused. Each backend
binds its admission socket to its own address and the proxy compares
the route with the authenticated peer.

For separate network stacks on Linux, replace
`python3 -Bu tests/harness/forwarding.py` with
`tests/harness/wireguard.sh` in the two-client replay. Include
`--same-name` and `--tabfaces`. The wrapper adds `--online`, `--admission`
and `--split-hosts`. Run as a regular user with unprivileged user namespaces,
iproute2, util-linux, WireGuard kernel support and `wg`. Supply an already
prepared Crucible runtime.

The wrapper stages dependencies in a disposable directory. The proxy
and both backends then run in three network namespaces. Two WireGuard
links carry game traffic and admission. A second source address on the
proxy must still be rejected. The harness checks both links carried
traffic in each direction. All interfaces and routes exist only inside
the test namespaces.

All player-facing proxy listeners stay on loopback. The default forwarding controls
use staged public profiles without authenticating the player. The online
test still uses isolated, fresh backends with legacy forwarding. WA supplies
the admission transport. The proxy event adapters and fault controls are
test fixtures. Never deploy them.

### Temporary runtime for direct Crucible tests

To use a temporary Crucible installation, add `--bootstrap-crucible` and
point `--runtime` at the existing EULA-accepted Forge server instead.
Only `eula.txt` is copied from that server. This opt-in step needs network
access. It downloads dev-286 into the scratch directory, verifies the release
before Java runs and checks the installed libraries against a pinned SHA-256
manifest before starting the clients. Cleanup includes the runtime.

```sh
set -- --mcharness ../McHarness --server crucible --bootstrap-crucible \
  --runtime "$FORGE_RUNTIME" --wa "$WA_JAR" --angel "$ANGEL_JAR" --java "$JAVA8_HOME/bin/java"
python3 -Bu tests/harness/server_names.py "$@" --legacy-review
```

## Ownership matrix and fuzzer

Use the [scanner](../../tools/compat/README.md) to inventory a mod directory.
Planning reads the snapshot without starting Java. It pairs supported builds
with dedicated replays and lists missing or ambiguous jars. Client scenarios
and complete GTNH server archives still use the individual runners below.
For execution use prepared server runtimes and a dependency directory with
the GTNHLib, ModularUI 2 and UniMixins jars. The matrix runs one disposable
server at a time. Each launch needs 4 GiB available RAM and 14 GiB free disk
including the 12 GiB reserve.

```sh
set -- --mcharness ../McHarness --runtime "$FORGE_RUNTIME" \
  --wa "$WA_JAR" --angel "$ANGEL_JAR" --java "$JAVA8_HOME/bin/java"
python3 -B tests/harness/matrix.py "$SNAPSHOT"
python3 -Bu tests/harness/matrix.py "$SNAPSHOT" "$@" --execute \
  --mods "$MODS" --dependencies "$DEPS" --crucible-runtime "$CRUCIBLE_RUNTIME" \
  --group SERVER_NAMES --group NEI_SAVES
```

Omit the group filters for all detected cases. Resolve blocked rows or select
specific groups before execution. Use `--server forge` or `--server crucible`
to narrow the plan. For individual dedicated runs on Crucible, set
`--runtime "$CRUCIBLE_RUNTIME" --server crucible` with a provisioned runtime.

```sh
python3 -Bu tests/harness/ownership.py "$@" --seed 67 --cases 4096 --steps 64
python3 -Bu tests/harness/ownership.py "$@" --trace "$TRACE"
python3 -Bu tests/harness/ownership.py "$@" --live --dependencies "$DEPS" --seed 68
python3 -B tests/harness/region_owners.py "$STOPPED_WORLD" > owner-hints.jsonl
```

The fast probe compares a Python model with the built WA directory using
synthetic players from two providers and an in-memory store. A different answer
or a Java exception during an action triggers deletion of irrelevant steps,
retaining the failing action, expected result and observed symptom. The JSON
in `build/reports/ownership/` includes both sequences. Set `TRACE` to that file.
Add `--trace "$TRACE"` to the matrix command to replay the reduced actions on
each server alongside the built-in name cases. Live traces allow 16 restarts.

The two built-in live cases swap reservation order and check an owned dropped
item before and after restart, including the saved Anvil chunk. The grave probe
checks a tile at a known location. For manual audits the region reader reports
selected direct owner fields in saved entities and tiles, including unloaded
chunks in other dimensions. It skips nested inventories and never assigns data.
Treat these hints as private world data. A read error returns exit code 2 and
leaves a partial report.

### Review region-only names

The default scan is read-only. To add name-only records to the normal WA
migration review, stop the server, back up the world and run the following
before the first join with unique names enabled.

```sh
python3 -B tests/harness/region_owners.py "$STOPPED_WORLD" \
  --export-review "$STOPPED_WORLD/wawelauth-region-owners.json" > owner-hints.jsonl
```

Only direct `owner` names on PortalGun turrets and ChickenChunks chunk or spot
loaders enter this export. Other hints stay in the private JSONL report.
The scanner refuses to overwrite the export. A failed scan publishes no new
file. Check the exit code before starting the server. Keep the export in
place through approval of `server-names-review.json`. Match verified owners
manually and leave unresolved names on hold. Existing assignments stay in
force. A malformed export pauses unique-name admission. After successful
import the assignments and holds persist independently of the export.
Archive it while stopped before repeating the scan.

The `REGION_OWNERS` matrix case uses the pinned PortalGun beta-6 or beta-6-fix-1
and iChunUtil 4.2.3. With ChickenChunks installed, it also checks both
powered-off loader types. It moves a region and Forge block mappings into
a fresh world with no name index. It checks turret targeting, fixed and
personal server-side channels, review and a restart without the export.

## What counts as a pass

Each row starts with a new ping. The probe saves the reminder through WA,
uses the picker keyboard controls, reloads the saved entry from disk and
connects via Forge. The client must see the expected UUID, name and XP level.
The server must log a loopback login with an entity ID and a departure.
Crucible can send the join announcement to the client without logging it.
Count reminders in the client chat log for that join alone.

| Server start | Account | Reminder | XP level |
|---|---|---|---|
| First | WaAlpha | Sign in once | 0 to 7 |
| First | WaBeta | None | 0 to 19 |
| Second | WaAlpha | Register once | 7 |
| Second | WaBeta | Sign in once | 19 |

With local auth, check three pings after each server start. Ordinary,
marked (port zero) and ordinary must each return exactly one status
reply with providers `none`, `local` and `none` respectively. After each
join, both ping types must report one online player and include the
correct name and UUID in the hover sample.

The runner checks both UUID-named player files and reopens the same world
to verify XP. A missing-team message from GTNHLib is a warning.

## Same-name replay

Use the same arguments as the Forge or Crucible control above. Use the matching
McHarness checkout with the `skin`, `source`, `markers`, `team` and `team UUID` probe actions.
Budget for two bare clients and two dedicated servers. Run one distribution at
a time.

```sh
python3 -Bu tests/harness/collisions.py "$@"
python3 -Bu tests/harness/collisions.py "$@" --seed 67 --verify-patches \
  --observer-injector "$INJECTOR_JAR" --scores isolated
```

- `--verify-patches` checks applied and executed hooks on both starts.
  Crucible must also reject a changed copy of its jar before world load.
- `--observer-injector` uses authlib-injector 1.2.8 to join without WA.
  Omit it to check the observer's WA provider and skin data too.
- `--scores isolated` checks per-profile points, selectors, resets,
  legacy entries and a non-player label. To reproduce shared scores on
  the old jar, use `--scores shared` and omit `--verify-patches`.

Both commands require separate scoreboard teams. To reproduce the defect
on an older jar, add `--expect-shared-team`. This requires Zeta to inherit
TwinRed and skips the offline migration check. The optional seed varies
join order and adds one to three extra reconnects on each side of the
restart. The sequence is printed before play.

The primary server and its fallback Zeta each issue a WaTwin profile.
The picker, provider mappings, player files and status samples must agree
with the issuer databases before and after the primary server restarts.

| Issuer | XP | Inventory marker | Skin RGB | Operator command | Intended team |
| --- | --- | --- | --- | --- | --- |
| local | 7 | One diamond | d44617 | Allowed | TwinRed |
| Zeta | 19 | One emerald | 176bd4 | Denied | None |

After restart, the observer checks each UUID's decoded skin pixel,
provider and team. Both clients must agree with the server's team count.

An offline Legacy assignment for WaAlpha must survive restart and grant
no team on first join. Online assignment and removal must work. A second
WaAlpha must be refused without disturbing the observer or creating a
player file or provider binding for the rejected UUID.

## Persistent server names

Run `python3 -Bu tests/harness/server_names.py "$@"` with the Forge or Crucible
arguments above. Add `--fallback-first` to give Zeta the first claim. Two WA
clients connect together as WaTwin and WaTwin_2, then return in reverse order.
The replay checks a refused admission, name bindings, UUIDs, tab and entity
names, skin markers, teams, scores, XP and qualified command targets.

Add `--automatic-scores` to run four primary server starts. The first two
exercise damage, a player kill and respawn. The clients rejoin in reverse
order after the first restart. Compare health, deaths, player kills, total
kills and the death statistic with the server, including absent counters.
The third start disables unique names in the disposable world. Each UUID
takes a turn as WaTwin. The fourth start restores unique names and checks
that both players recover their own scores, including the row hidden at save.

Use `--observer-injector "$INJECTOR_JAR"` to attempt the renamed join without
WA. The client must see its assigned name and instructions to install or
update WA. The replay checks refusal with the original player online, then
offline after restart. No assignment, binding or player file may be created
for the refused UUID.

Alternatively, `--legacy-review` removes only the two disposable assignments
after the first shutdown. Player files and provider bindings remain. Run the
operator preview in legacy mode, then enable the directory. The client must
see the pending review message. The replay approves both names by UUID in
`config/wawelauth/data/server-names-review.json`, restarts and checks both
assignments before the players rejoin in reverse order. Before and after
import, the equipment preview must flag an orphan Twilight Forest backup
and a conflicting Baubles UUID backup in `server-equipment-review.json`.
Both UUIDs must appear for the shared name after import. The fixture checks
file preservation without loading either mod.
The original `collisions.py` tests an existing config without `uniquePlayerNames`.

## Better Questing parties and GTNHLib teams

Use the Forge or Crucible arguments above and set `BQ_JAR` to the
Better Questing 3.8.96-GTNH or
[Better Questing 3.10.1-GTNH release jar](https://nexus.gtnewhorizons.com/repository/public/com/github/GTNewHorizons/BetterQuesting/3.10.1-GTNH/BetterQuesting-3.10.1-GTNH.jar).
The runner checks its SHA-256 and requires McHarness with `WawelParties.java`.

```sh
python3 -Bu tests/harness/parties.py "$@" --better-questing "$BQ_JAR"
```

Crucible dev-286 registers GTNHLib 0.12.20 commands under one Bukkit
permission, including `gtnhteam_admin`. The stock control enables this
permission only in the disposable primary. Keep it out of live configs.

To test a GTNHLib build with separate permissions, add
`--per-root-gtnhlib "$CANDIDATE_JAR"` to the Crucible run. Only the primary
server uses that jar. The fixture grants just `gtnhlib.brigadier.gtnhteam`.
The runner checks separate registrations for `brigadier`, `gtnhteam` and
`gtnhteam_admin` before the players join. Neither player runs admin commands.

Two clients use different issuers for the same name. The replay checks both
clients' team IDs and roles through `/gtnhteam` invite, accept, promote,
demote and kick. It then operates the Better Questing party buttons at
320 × 240, where both names clip to the same text. Each Kick button must
match its portrait UUID and show the full server name on hover. Both clients
must agree on membership after a kick, a second invite and a voluntary exit.

## Command targets

Use the Forge arguments above with production jars for OpenBlocks,
OpenModsLib and Dimensional Doors. Tested with 1.13.6-GTNH, 0.10.15 and
the Dimensional Doors snapshot with SHA-256 prefix `71543e203a62`.

```sh
python3 -Bu tests/harness/command_targets.py "$@" \
  --openblocks "$OPENBLOCKS" --openmods "$OPENMODS" --dimdoors "$DIMDOORS"
```

Two clients join as WaTwin and WaTwin_2. The replay checks XP by UUID
and reads back OpenBlocks luck by assigned name and by radius after
`/spreadplayers` and `/dd-tp`. It checks unknown providers, the native
missing-player error and a qualified kick followed by offline lookups.
Only the missing-provider case runs through `/ban-ip`.

## OpenBlocks graves

Use the Forge arguments and McHarness with `probe/server/GraveProbe.java`.
Set `DEPS` to a directory with one production jar each for GTNHLib,
ModularUI 2 and UniMixins. The runner checks the OpenBlocks and OpenModsLib
jar digests. Run once per OpenBlocks build (1.12.22, 1.12.26 or 1.13.6 GTNH)
with OpenModsLib 0.10.15.

```sh
python3 -Bu tests/harness/graves.py "$@" --dependencies "$DEPS" \
  --openblocks "$OPENBLOCKS_JAR" --openmods "$OPENMODS_JAR"
```

This server-only replay uses Forge fake players. It places a grave with a
diamond through OpenBlocks' death task, saves the world, then checks who
can recover the item after restart. The three digits represent the owner,
the same UUID renamed, and a different UUID with the original name. Expect
`owned=110 historical=000 blank=000`. Add `--wa-disabled` for the original
placement and ownership checks with WA's server module off. To test an
upgrade, start with 1.12.22 and add `--upgrade-to "$OPENBLOCKS_1136_JAR"`.
Only the temporary server changes versions.

## Twilight Forest Charm of Keeping

Use the same Forge arguments and `DEPS` as for graves, with McHarness
`probe/server/KeepingProbe.java`. The runner checks the release jars for
Twilight Forest 2.3.7, 2.7.47, 2.8.8 or 2.8.10. Run 2.3.7 on Forge without
`--baubles`. Its in-memory inventory uses a separate version and digest
selector. The replay checks same-name respawn, unrelated logout and logout
under the owner's changed name. For equipment tests pair 2.7.47
with BaublesExpanded 2.2.30-GTNH and the newer builds with 2.3.2-GTNH.

```sh
python3 -Bu tests/harness/twilight.py "$@" --dependencies "$DEPS" \
  --twilight "$TWILIGHT_JAR" --baubles "$BAUBLES_JAR"
```

The probe calls Twilight Forest's event handlers with Forge fake players.
Each triple checks a different UUID, the owner and a repeat respawn. Each
pair tracks a diamond and an equipped Charm of Life. After a name change
expect `reuse=00/11/00`. Another player's logout must leave both items
intact. The owner's logout clears the pending main inventory, so expect
`logout=00/01/00`. With WA disabled, 2.7.47 restores equipment to the old
name and throws while displaying the charm effect (`01NPE`). The probe
accepts this exception only in that control at the known call site.

The restart checks saved equipment separately, using primary and backup
files and valid name-only records. Omit `--baubles` to test just the diamond
without the optional mod. Add `--wa-disabled` for native behavior.
For a version check use Twilight Forest 2.7.45 without Baubles and add
`--version-control`. WA stays active and the test expects the original
name-based transfer on this unsupported build.

## BaublesExpanded equipment

Use Forge 1614, BaublesExpanded 2.2.30-GTNH or 2.3.2-GTNH and McHarness with
`probe/server/BaublesProbe.java` and the `equipment` client query.

```sh
python3 -Bu tests/harness/baubles.py "$@" --baubles "$BAUBLES_JAR"
```

One client alternates between two local issuers. The server probe reads
slot zero after load, then seeds a diamond or emerald before the initial
equipment packet. The client checks what arrived. Three starts cover
distinct names, shared names and a return to distinct names. The final
start loads one player from backup. Valid name-only files must stay
untouched, including when the new player has no UUID file yet.

For just the cache checks, add `--cache-only "$DEPS"` with the dependencies
described under OpenBlocks. The probe tests clearing, replacing and
rebinding inventories using Forge fake players. Add `--wa-disabled` to
that command to check the original name-based behavior.

## Stock Baubles and Thaumcraft

Use Baubles 1.0.1.10, Thaumcraft 4.2.3.5 and McHarness with
`probe/server/ClassicSaveProbe.java`. The two archives are pinned by hash.

```sh
set -- --mcharness ../McHarness --runtime "$FORGE_RUNTIME" \
  --java "$JAVA8_HOME/bin/java" --baubles "$BAUBLES_JAR" --thaumcraft "$THAUMCRAFT_JAR"
python3 -Bu tests/harness/classic_saves.py "$@" --reproduce
set -- "$@" --wa "$WA" --angel "$ANGEL" --dependencies "$DEPS"
python3 -Bu tests/harness/classic_saves.py "$@"
python3 -Bu tests/harness/classic_saves.py "$@" --wa-disabled --reproduce
```

The dedicated Forge probe posts player load and save events with fake
players. `R` means a Runic Ring in slot one and `N` means Nitor research.
The second start checks the renamed owner, reuse of both original names,
an existing UUID pair, a pre-1.7.10 file and backup-only recovery. WA must
leave the UUID pair and old name-only files intact. The stock controls
expect conversion to names and deletion of the UUID originals. No clients
or real accounts participate.

### GTNH 2.9.3 server

Repeat the save test with the [Java 8 server archive](https://downloads.gtnewhorizons.com/ServerPacks/GT_New_Horizons_2.9.3_Server_Java_8.zip).
Allow 18 GiB free on the temporary filesystem and a 6 GiB Java heap.

```sh
set -- --mcharness ../McHarness --runtime "$FORGE_RUNTIME" --java "$JAVA8_HOME/bin/java" \
  --wa "$WA" --angel "$ANGEL" --gtnh "$SERVER_ZIP"
python3 -Bu tests/harness/classic_saves.py "$@"
python3 -Bu tests/harness/classic_saves.py "$@" --wa-disabled --reproduce
```

The runner verifies the archive digest, extracts `mods`, `config` and
`serverutilities`, and uses the harness's loopback Forge server and flat
world. It disables Spark's background profiler. The optional flag
`--dependencies "$DEPS"` supplies a sibling FalsePattern cache only. Both starts
must show Salis Arcana and WA transforming the same Thaumcraft handler
and WA transforming BaublesExpanded. This test covers server saves only.

## Cleanup and limits

Each run gets a temporary McHarness root, game homes, databases, world, logs,
probe build and display. WA clients check the local database path before
creating accounts. The observer without WA registers on the temporary
primary server. Desktop profiles and worlds are never inputs. The launcher
dependency cache is shared.

On completion, exceptions, Ctrl-C or SIGTERM the runner attempts an orderly
stop, retires its process groups and calls McHarness scratch cleanup. A pass
requires a client quit, clean server saves and removal of the temporary root.
SIGKILL and machine failure cannot run Python cleanup.
This runner is intended for local use. Keep the terminal output for failure reports.

## NEI and Galacticraft player saves

Run the stock controls on a disposable dedicated Forge 1614 server without WA or a client.
Use McHarness with `NeiSaveProbe.java` and `GcInventoryProbe.java`. Set
`CCC` to CodeChickenCore 1.5.3 and `NEI` to NotEnoughItems 2.8.178-GTNH,
2.9.32-GTNH or 2.9.43-GTNH. For Galacticraft, use 3.4.41-GTNH with
NEI 2.8.178 or 3.5.10-GTNH with NEI 2.9.43 and UniMixins 0.3.1.

```sh
set -- --mcharness ../McHarness --runtime "$FORGE_RUNTIME" \
  --java "$JAVA8_HOME/bin/java" --core "$CCC" --nei "$NEI"
python3 -Bu tests/harness/inventory_saves.py "$@" --reproduce
python3 -Bu tests/harness/inventory_saves.py "$@" --reproduce \
  --galacticraft "$GALACTICRAFT" --unimixins "$UNIMIXINS"
```

`--reproduce` requires known jars and verifies their observed behavior.
Omit it to require that inventory follows the original UUID, a namesake
starts empty and an unchanged player keeps both items across restart.

For the WA server replay add the same WA, AngelLib and dependency paths
as the other Forge probes. Keep the CodeChicken jars from one release.

```sh
# Start with the same positional arguments as above.
set -- "$@" --wa "$WA" --angel "$ANGEL" --dependencies "$MODS"
python3 -Bu tests/harness/inventory_saves.py "$@"
python3 -Bu tests/harness/inventory_saves.py "$@" --wa-disabled --reproduce
```

The NEI replay checks the UUID cache, the real name in PlayerSave, UUID
filenames and a clean unload. Between starts it places a valid emerald save
under the owner's old name. The namesake must receive nothing and the
server must warn and leave that file byte-for-byte intact. The disabled
control expects stock names and ownership. For a version selector control
use 2.9.34-GTNH with WA enabled and `--reproduce` alone.

Tested with NEI 2.8.178, 2.9.32, 2.9.35 and 2.9.43-GTNH on Core 1.5.3.
For 2.4.13-GTNH, 1.0.4.83, 1.0.4.102, 1.0.4.107, 1.0.5.120 and
1.0.5.120-JADED_PATCHED add `--lib "$CCL"` with the pack's CodeChickenLib
and use its CodeChickenCore. ModularUI 2.4.7 refuses NEI 1.x. The
dedicated fixture omits its private ModularUI copy for those runs.
These checks cover dedicated servers. For the client menu replay use
`standalone_ui.py --without-modular-ui --lan --check-renderer cape` with
`--extra-mod` for each of NEI 1.0.5.111, CodeChickenCore 1.0.7.46 and
CodeChickenLib 1.1.3.138. Omit `--angel`. This covers WA screens with NEI
loaded. It does not exercise the NEI inventory overlay.

The NEI probe calls the load and unload methods used by the login hooks.
It saves a diamond and a control emerald through the server's extended
creative slots. On reload it checks the control, the renamed owner and a
different UUID using the original name.

### Galacticraft equipment and real joins

Use the same WA arguments as above with `--galacticraft "$GALACTICRAFT"`.
For Project Ozone 1.8.0 and Ozone 2 Reloaded 2.4.0, point this option at
GalacticraftCore 3.0.12.454 or .498. Keep the matching Galacticraft-Planets
and MicdoodleCore jars alongside it with their release filenames.
`--repack-control --reproduce` changes the scratch copy's archive comment
to check that WA skips an unknown Core jar with the same version.

The active probe checks all ten slots, immediate and post-restart restores,
a second restore, a namesake, an unchanged owner, occupied slots on login
the operator preview and an unclaimed legacy entry after final shutdown. Add
`--wa-disabled --reproduce` for the original two-item transfer and restart loss. For the
GTNH 2.9.3 Java 8 dedicated archive, replace the individual CodeChicken
and Galacticraft arguments with `--gtnh "$SERVER_ZIP"`. Allow 6 GiB for
the heap and 18 GiB free disk space.

For multiplayer use CodeChickenCore 1.5.3, NEI 2.9.32, TConstruct
1.15.0-GTNH and Mantle 0.6.0. The real client switches between two
synthetic providers, checks the assigned suffix and offline restore, then repeats with raw
names. It equips a mask and thermal boots in the Galacticraft tab and
checks the server's replies to console commands and automatic restore.

```sh
set -- --mcharness ../McHarness --runtime "$FORGE_RUNTIME" --java "$JAVA8_HOME/bin/java" \
  --wa "$WA" --angel "$ANGEL"
python3 -Bu tests/harness/galacticraft.py "$@" --core "$CCC" --nei "$NEI" \
  --galacticraft "$GALACTICRAFT" --tconstruct "$TCONSTRUCT" --mantle "$MANTLE"
```

### Private channels, rooms and progression

Use the five arguments above with the following dedicated probes. The
examples use GTNH CodeChickenCore 1.4.24 and EnderStorage 1.8.9, Random
Things 2.2.4 or 2.7.15, Mariculture Deluxe 1.2.4.2a with Enchiridion
2.0.2a, and InfiniteInvo 1.0.52. Each runner checks its mod hashes.

```sh
set -- "$@" --dependencies "$MODS"
python3 -Bu tests/harness/ender_storage.py "$@" --ender "$ENDER" --core "$GTNH_CCC" --assigned
python3 -Bu tests/harness/ender_storage.py "$@" --ender "$ENDER" --core "$GTNH_CCC" --unassigned
python3 -Bu tests/harness/spectre.py "$@" --random-things "$RANDOM_THINGS" --unassigned
python3 -Bu tests/harness/mariculture.py "$@" --mariculture "$MARICULTURE" --enchiridion "$ENCHIRIDION"
python3 -Bu tests/harness/infinite_invo.py "$@" --infinite-invo "$INFINITE_INVO"
```

`--unassigned` moves only the relevant mod saves from a stock world,
approves one owner, leaves the other reserved and checks both after
restart. Older EnderStorage builds need `--lib "$CCL"` and Core 1.1.13
also needs `--nei "$NEI"`. The 1.4.5.24 tank tile fails on Forge 1614,
so that build checks only chests and pouches.

For stock controls omit WA and AngelLib, use `--reproduce` in place
of any mode and omit `--dependencies` except for Spectre. Mariculture
and InfiniteInvo also accept the WA arguments with
`--wa-disabled --reproduce`. Mariculture's `--repack-control --reproduce` checks
that a modified jar is skipped with WA active.

## FTB Utilities, StartingInventory and HQM

Dedicated Forge 1614, Java 8. Use McHarness with FtbInventoryProbe,
StartingInventoryProbe and HqmProgressProbe. Each runner pins its own jars.

```sh
set -- --mcharness ../McHarness --runtime "$FORGE_RUNTIME" --java "$JAVA8_HOME/bin/java"
python3 -Bu tests/harness/ftb_inventory.py "$@" --ftblib "$FTBLIB" --ftbu "$FTBU" --reproduce
python3 -Bu tests/harness/starting_inventory.py "$@" --core "$BSPKRS" --starting-inventory "$SI" --reproduce
python3 -Bu tests/harness/hqm_progress.py "$@" --hqm "$HQM" --reproduce

set -- "$@" --wa "$WA" --angel "$ANGEL" --dependencies "$DEPS"
python3 -Bu tests/harness/ftb_inventory.py "$@" --ftblib "$FTBLIB" --ftbu "$FTBU"
python3 -Bu tests/harness/starting_inventory.py "$@" --core "$BSPKRS" --starting-inventory "$SI"
python3 -Bu tests/harness/hqm_progress.py "$@" --hqm "$HQM" --assigned
python3 -Bu tests/harness/hqm_progress.py "$@" --hqm "$HQM" --unassigned
```

- FTB Utilities and FTBLib 1.0.18.3. Call the two inventory command handlers
  directly. Check default saves, a shared template, an offline namesake and
  a missing save. Add `--repack-control --reproduce` to the WA run to change
  only the scratch jar's ZIP comment and check the version guard.
- StartingInventory r03 with bspkrsCore 6.15 or 6.16. Exercise the delayed
  login grant across repeat visits and a restart. Both this runner and FTB
  accept `--wa-disabled --reproduce` as a further stock control.
- HQM 4.2.3, 4.2.4, 4.4.4 and 4.4.5-blight. Compare raw names (`--reproduce`, with or without WA), retained
  WA assignments (`--assigned`) and an HQM-only import into a fresh directory
  (`--unassigned`). The import checks a pending review, explicit owner and
  member assignments, a reserved solo name and a roster-only member across
  four boots. An outstanding invitation stays outside the review. The other
  issuer arrives first and starts fresh. All identities and the quest are synthetic.
