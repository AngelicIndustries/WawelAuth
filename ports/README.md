# Wawel Auth builds

Run each build from the checkout root. The wrapper is shared. Each project owns its Minecraft plugin, mappings, toolchain, resources and output directory.

| Target | Command | Output |
| --- | --- | --- |
| Minecraft 1.7.10, GTNH build | `./gradlew build` | `build/libs/` |
| Minecraft 1.20.1, Forge 47.4.29, Java 17 | `./gradlew -p ports/forge1201 build` | `ports/forge1201/build/libs/wawelauth-forge-1.20.1-0.1.0-dev.jar` |
| Minecraft 1.20.1, Fabric Loader 0.20.1, Java 17 | `./gradlew -p ports/fabric1201 build` | `ports/fabric1201/build/libs/wawelauth-fabric-1.20.1-0.1.0-dev.jar` |

Run Gradle on JDK 25 with a JDK 17 toolchain for the modern targets. Use the remapped jar in the table for a client or a dedicated server. The jars ending in `-thin.jar` and `-unobfuscated.jar` are build intermediates. Each `clean` affects only its own project. Both modern builds also produce a `-curseforge.jar` variant that omits the launcher import prompt and integration.

Run `./ports/check.sh` to build and test all three targets in sequence, then run the Python harness tests. Pass `--offline` to use cached Gradle dependencies. The modern builds check the shared translations, provider defaults, logo and web files in both distribution jars. [Packaged client replays](../tests/harness/README.md) run separately.

## Experimental snapshots

The release workflow publishes a seven-character commit tag ending in `-snapshot` as a GitHub prerelease. The legacy job runs first. Each 1.20.1 job tests its build, attaches the remapped jar to the same release, publishes it to Angelic Maven and lists a separate beta on 67minecraft. Snapshots skip Modrinth and CurseForge.

To reproduce the modern version metadata locally, add `-PwaVersion=0.1.0-<tag>` to either modern build command. Without this property both ports keep the development version.

## Sharing code

The [shared 1.20.1 build](minecraft1201/shared.gradle) selects portable Java files and tests directly from the root source trees. The clients use the same account store, provider registry, account picker, login and registration forms, [manager and texture editors](manager-sources.txt), login services, session verification and name allocation. The root `compilePortableAccounts` check builds [the account sources](account-sources.txt) without Minecraft or Forge on the classpath. The modern jar contains the selected classes. There is no separate core mod to install.

The root `compilePortableLocalAuth` check builds the [Local Auth routes](host-sources.txt) without Minecraft or Forge. All dedicated servers use the same service and HTTPS implementation. Each 1.20.1 build packages its matching Netty HTTP codec, Java OTP and Bouncy Castle in private packages.

Define each dialog once in the [shared GUI sources](manager-sources.txt). The account picker, LAN Access and Manage LAN use `PopupView` for layout, drawing and actions. Each target supplies the available game modes, how permission changes apply, and any extra dialogs. Keep native input, font rendering, loader events, mixin targets and Minecraft types in the target project. A change to shared code should pass each affected build. When another modern Minecraft version needs the same adapters, compare the actual differences before introducing Stonecutter for version-specific edits. Keep the GTNH build independent.

The [shared test list](test-sources.txt) is relative to the root WA test package. Modern `check` flags a shared class whose matching `ClassNameTest.java` was left out. Add integration suites with other names explicitly.

Both 1.20.1 loaders compile [the same screens, client mixins, server code and tests](minecraft1201/src). Keep layout and interactions in the shared client. Use `ClientLoader` for loader APIs such as popup layers and mod settings. Keep provider verification, name admission, Local Auth, commands, scoreboard ownership and Velocity in that directory. The loader projects supply `ServerPlatform` and the hooks for their respective network and startup APIs.

## Minecraft 1.20.1 dedicated servers

Choose the jar matching the loader. On Fabric, put just the remapped WA jar in `mods/` on each client or server. It bundles nine modules from Fabric API 0.92.13+1.20.1. Leave the full API installed if the pack already uses it. Both configurations were tested with Loader 0.20.1.

For a private Velocity backend, follow the [proxy setup](../tools/proxy/README.md#minecraft-1201-backend).
The following direct server settings are for standalone installations.

Use a fresh dedicated server with `online-mode=true`. With no provider config or managed world, login follows Minecraft's normal path. To accept external accounts, create `config/wawelauth/fallback-servers.json` before starting the server.

```json
{
  "fallbackServers": [
    { "name": "Microsoft", "sessionServerUrl": "https://sessionserver.mojang.com" }
  ]
}
```

List every trusted provider, including Microsoft if wanted. WA checks enabled session servers in order and accepts the first positive response. Use HTTPS. Loopback HTTP is supported for tests. Provider details are public through marked server-list pings. Minecraft's optional IP check forwards the client address to each queried provider.

On a dedicated server with WA verification active, use the assigned in-game name for `/op`, `/deop`, `/whitelist add`, `/whitelist remove`, `/ban` and `/pardon`. For example, `/op Jack_2` targets the second player even while both players are offline. WA ignores the vanilla name cache for these arguments. Unassigned plain names fail. Vanilla player selectors still work.

For live player arguments such as `/msg Jack@Drasl hello` and `/experience add Jack@Drasl 3 points`, use the player's original username followed by the configured provider name. WA matches connected players by their verified provider and original username. With WA on the client, type `Jack@` and press Tab to complete the provider. Moderation commands suggest configured providers for additions and saved entries for removals. Completion never contacts an external service.

Before a player's first join, use the provider username and configured provider name, for example `/whitelist add Jack@Microsoft`, `/op Jack@local` or `/ban Jack@Drasl reason`. Use distinct, single-word provider names. External lookups run asynchronously. Wait for Minecraft's confirmation before relying on a grant. The immediate command result is zero. Remove entries by qualified name or UUID even if the provider is offline. A grant pins the UUID to the provider. The first successful join assigns the in-game name. Back up `config/wawelauth/data/wawelauth.db` with the player lists even on external-only servers.

To host accounts on the Minecraft port, create `config/wawelauth/server.json` with the public HTTPS origin and your registration policy. This example allows anyone to register. The default policy is `INVITE_ONLY`. Local Auth works alone or alongside the external providers above, with local joins checked first.

```json
{
  "wawelAuthEnabled": true,
  "enableLocalAuth": true,
  "publicBaseUrl": "https://mc.example.org:25565",
  "http": { "useExternalCertificate": true },
  "registration": { "policy": "OPEN" }
}
```

Put the certificate chain and matching unencrypted private key in `config/wawelauth/https/fullchain.pem` and `privkey.pem`. WA watches for renewals. For isolated tests, omitting `useExternalCertificate` generates a self-signed certificate. Clients must already trust that certificate for HTTPS. The picker separately checks the provider signing key.

For invite-only registration, run `wawelauth invite create 1` in the dedicated console. Operators can also list, delete and purge invites. Use `wawelauth names preview` for the assigned and renamed player counts. Certificate reload and factor key maintenance are console-only.

For a local player who lost both the authenticator and all recovery codes, verify ownership independently first. Run `wawelauth factors reset <username>` in the dedicated console and follow the confirmation prompt within 60 seconds. The reset signs out the account, removes its authenticator and recovery codes, and leaves the password and profiles intact. Ask the owner to set up verification again. Set `admin.factorReset` in `server.json` to `CONSOLE_ONLY` (default), `DISABLED`, or `CONSOLE_AND_PANEL` to also allow authenticated resets in **Users**. Restart after changing the policy.

Back up `config/wawelauth/data/` privately with the world. It contains the account database, signing keys and textures. Local Auth skin and cape changes update connected WA clients through the optional `wawelauth:textures` channel. Other clients receive new profile properties on their next join.

Set `admin.enabled` to true in `server.json` and supply `WAWELAUTH_ADMIN_TOKEN` in the server environment to use the HTTPS panel at `/admin`. Granting whitelist or operator status through the panel pins the UUID to the selected provider. The player gets a server name on first admission. Changing a local profile UUID does not move world saves or grants. The modern panel refuses a destination UUID that already has a world assignment or permission binding.

To publish the server page on modern, explicitly set `enablePublicPage` and `enablePublicInfoApi` to true in `server.json`. The information endpoint includes connected player names and UUIDs. `enablePublicModList` separately opts into listing mod versions and filenames. Edit the seeded files under `config/wawelauth/public-page/` and restart. Avatars use the local skin store or the assigned provider’s permitted texture domains.

Back up `world/data/wawelauth-names.json` and `world/data/scoreboard.dat` together with the world. The server refuses to load a managed world without its config. A conflicting issuer for the same UUID is refused.

If existing saves, scoreboard owners or access lists contain UUIDs with no assignment, startup stops and creates `world/data/wawelauth-names-review.json`. Check every UUID against your records. Cached names are hints only. Fill in the provider key, original username and unique server name, set `approved` to true and restart. WA checks the whole list against the current world and providers before importing and archiving it. To regenerate a stale draft, move it aside and restart.

During a reviewed rename, scores and team membership follow the recorded UUID and provider. WA stops if the provider differs or the destination has unowned scoreboard data. For an older world without ownership records, keep the prior in-game names during the first restore. Let the upgraded server save once before changing assignments. WA leaves old scores in place and records exact matches on save.

The first admitted player keeps an available name. New assignments skip names with unowned scores or team membership. A player whose name is taken gets `_2`, then `_3`, with the base shortened to fit 16 characters. Each player keeps their assignment across reconnects and provider name changes. Only clients that need a different name must support WA's `wawelauth:assigned_names` Forge channel. Other clients can still join under their original name.

## Forge 1.20.1 client prototype

Install the same remapped jar on the client. In **Multiplayer**, hover over the castle to see the accepted providers. Hold Shift for details. Click the castle to change the server account. Shift-click the castle to manage Local Auth, or Shift-click the face to clear the saved account. Select a row to save the choice and return to Multiplayer. To add an account, open **Manage Accounts**, sign in and return to the picker. Click the icon beside an account or press Shift+Enter to manage it.

The server picker shows saved WA accounts only. **Import** on the title screen adds the launcher profile. **Not now** leaves the store unchanged. On 1.20.1 the import saves a reference to the profile. Minecraft handles authentication and chat signing when launched with that profile. To use the account with a different launcher profile or to manage provider credentials, sign in through **Manage Accounts**. An existing WA sign-in stays intact.

Choose an offline profile only on a server that uses vanilla offline identities. WA checks the returned name and UUID and refuses an online sign-in request for that choice.

For AuthMe or LimboAuth, join with your usual Minecraft identity. **Plugin login forms** in the picker defaults to **Automatic**. A recognized server prompt opens the form. Pause to reopen it or use the plugin controls. The server can log commands, so use a unique password. WA saves the preference per server and sends commands only on confirmation.

If the server advertises **Manage Local Auth**, check its HTTPS address and compare the SHA-256 fingerprint with the server owner. **Trust** verifies the provider and opens the manager with that provider selected. **Manage Local Auth** goes straight there on subsequent visits. Use **Register** or **Login** in the picker to bind an account to this server.

Both clients use the same OS-wide `wawelauth/accounts.db` by default. Keep this file private. It contains session and refresh tokens. To isolate an instance, set `useOsConfigDir` to `false` in `config/wawelauth/local.json` before launching. This uses `config/wawelauth/client/accounts.db` and `config/wawelauth/default-providers/`.

Open **Config** in the account manager menu or under **Mods → Wawel Auth**. Debug logging and provider rules apply on Save. Switching the shared account folder takes effect on restart and leaves existing accounts in place. Provider rules accept one case-insensitive regular expression per line, matched against provider names and API URLs.

On the first join, choose a saved account. WA remembers it in the instance’s `servers.dat` and connects immediately. Cancel leaves the entry unchanged. Clearing a binding or losing access to a saved identity brings the picker back on the next join. Opening the picker from the castle lets you change the choice without connecting. Older explicit launcher bindings still work.

In **Select World**, click the face at the right of a world to choose a saved account. **Create World** has the same control at the top right. Choose **Launcher** or Shift-click the face to clear the choice. The world keeps the provider, UUID and name in `wawelauth/world.json`. Inventories follow the player UUID. If the account is missing, the world opens with the launcher and keeps the saved choice.

Choose **LAN Access** in a saved world's picker or **Open to LAN** before starting the LAN world. Default providers start enabled. Custom providers and unverified offline guests require explicit opt-in. Keep `wawelauth/lan-names.json` with the save. It records guest ownership separately from the host. Guests select a discovered world and click **Join Server** to choose an account for that join.

While sharing, open **Pause → Manage LAN**. Provider and game mode changes apply to the next join. **Allow Cheats** changes permissions for everyone immediately. **Stop LAN World** disconnects guests and restores the previous cheats setting. The host stays in the world and can open it again on the same port. With e4mc installed, **Manage LAN** also lets you copy the current relay address and respects hidden domains. Stopping LAN closes the relay.

Open the dragon icon in **Multiplayer** or **Select World**, or choose **Manage Accounts** in the server picker. During play, use **Open Account Manager** from Controls (unbound by default). The manager lists all WA accounts, including offline accounts. Select a provider to sign in or add an offline name. Use **Add Provider** to review the endpoint and fingerprint before trusting a custom provider. Changes to shared accounts and custom providers apply across instances. Select a configured WA provider to register or manage a hosted account.

Select an account to see which skin and cape actions its provider supports. Choose a file or drop a PNG or GIF on the manager, preview it and confirm. Offline accounts keep local file paths. The menu below the preview opens **Cape Creator** and can save available textures to disk. The preview button cycles through cape, Elytra and hidden. **Show on Elytra** controls whether the artwork is included on the wings when you export.

Two configured API roots use browser sign-in. Set the server's `sessionServerUrl` to the corresponding root followed by `/sessionserver`.

| Provider | Client `apiRoot` |
| --- | --- |
| Ely.by | `https://account.ely.by/api/authlib-injector` |
| LittleSkin | `https://littleskin.cn/api/yggdrasil` |

Choose **Open browser**, check the code and approve on the provider site. For LittleSkin, select the character there. Cancel closes the form and discards late results. A rejected session on join gets one validation or renewal attempt through WA. Sign in again if the provider declines.

An assigned name applies only while connected to that server. The picker keeps the provider's name and the launcher stays intact. External accounts cannot use the launcher's chat key. The Microsoft button in the manager uses WA’s browser flow. Select the matching imported Microsoft profile for signed chat. The dedicated server still needs a separate provider for hosted accounts. Existing world migration and chat signing for external accounts remain open.

### Hosted accounts

The manager checks the selected provider’s metadata. **Register** appears when registration is available. After registration, sign in with the prefilled username. **Credentials** offers the operations enabled by that provider, including password changes and account deletion. Deleting the account on the provider requires a separate confirmation.

For a WA provider that supports two-step verification over HTTPS, open **Credentials -> Two-step verification**. Scan the QR code or enter the key in your authenticator. Verify a code, save the single-use recovery codes and sign in again. Enabling or disabling two-step verification expires all sessions.

Lost your authenticator? Sign in with one recovery code. Within five minutes, open **Two-step verification -> Replace authenticator** and enter your password. The old device works until you verify the new one. If you still have the device, **Get new recovery codes** requires the password and a fresh code. Both actions sign out all sessions and issue eight new codes.

### Launcher environment

On 1.20.1, imported launcher profiles keep Minecraft’s authlib environment. For custom endpoints set all four JVM properties together, using the URLs supplied by your provider.

```text
-Dminecraft.api.auth.host=<URL>
-Dminecraft.api.account.host=<URL>
-Dminecraft.api.session.host=<URL>
-Dminecraft.api.services.host=<URL>
```

A recognized `minecraft.api.env` takes precedence. WA leaves the launcher account in Minecraft. Explicit WA accounts use their configured providers even with custom launcher endpoints or authlib-injector. A managed server still needs its own list of trusted providers.

### Proxy settings

Choose **Proxy Settings** on a provider to route WA requests for that provider. Choose **Server Proxy** in the picker to route WA discovery and the game connection for one saved address. Minecraft still resolves addresses and performs ordinary server list pings itself.

Both forms support HTTP and SOCKS. **Test** checks the draft, **Apply** saves it, and **Reset** restores the saved values. Provider settings live in the account store. Server settings stay in the instance’s `servers.dat` across account switches. Both files may contain proxy passwords in plain text.

### Provider skins and capes

For players on a WA server, the client can render signed Yggdrasil skins and capes from providers in the WA registry. The client reads `signaturePublickey` and `skinDomains` from the configured API root. It checks the texture signature, profile ID, original provider name and download host. Each viewer needs the provider configured. A server announcement alone cannot authorize downloads. Microsoft profiles use Minecraft's own skin loader.

The port supports 64×32 and 64×64 PNG skins and their integer multiples up to 1024 pixels wide, slim metadata and 2:1 capes from 64×32 to 1280×640 in PNG, GIF or APNG format. For signed HTTP URLs without an explicit port, WA tries HTTPS on the same allowed host and path. Only same-origin loopback fixtures use plain HTTP. Missing or invalid provider data leaves the default appearance. The texture replay checks animation in the manager. The signed multiplayer replay uses static capes.

### Secure chat and No Chat Reports

The picker warns when the server requests secure chat and the selected external account lacks a chat key. Hover the message for details. Choosing the active Microsoft profile clears the account warning.

[No Chat Reports](https://modrinth.com/mod/no-chat-reports) is optional. When a server advertises `preventsChatReports`, the picker shows that announcement. If the server also advertises `enforcesSecureChat`, the tooltip explains the possible restriction. These are pre-join hints. WA makes no guarantee about delivery or reporting. It uses the multiplayer screen's normal join path and leaves chat prompts, settings and signing to Minecraft and installed mods.

## Local replay

Use a Linux Forge 47.4.29 server installation, an accepted EULA file, Python with `cryptography`, and Java 17. The runner copies the runtime libraries into a temporary directory. It uses two synthetic providers and protocol clients on loopback. It restarts the server to exercise recovery and removes the temporary world when finished.

```sh
python3 -B tests/harness/forge1201.py \
  --runtime "$FORGE_SERVER" --eula "$FORGE_SERVER/eula.txt" \
  --java "$JAVA17_HOME/bin/java" \
  --wa ports/forge1201/build/libs/wawelauth-forge-1.20.1-0.1.0-dev.jar
```

For Fabric, use the same runner with these arguments. The server installation must contain `fabric-server-launch.jar`, `server.jar` and `libraries/`.

```sh
python3 -B tests/harness/forge1201.py \
  --runtime "$FABRIC_SERVER" --eula "$FABRIC_SERVER/eula.txt" \
  --java "$JAVA17_HOME/bin/java" --fabric \
  --wa ports/fabric1201/build/libs/wawelauth-fabric-1.20.1-0.1.0-dev.jar
```

Add `--fabric-api "$FABRIC_API"` to install the full API alongside WA for a compatibility check. This flag also implies `--fabric`.

The replay checks ordinary and marked pings, whitelist rejection, provider order, profile properties, conflicting UUIDs, same-name refusal, player saves and ownership after restart. It tests rejected reviews, a rename with saved scores, trigger state and team membership, and a further restart. Add `--local-auth` to register and join over same-port HTTPS, then restart with a second issuer and check both logins.

Pass `--commands` to verify the UUIDs written by moderation commands with a stale cache and after a restart with no cache. It also checks pre-join grants, cancellation, issuer conflicts, offline removals, selectors, command suggestions before and after op, team and score persistence, and vanilla cache behavior with WA inactive. The `--local-auth` replay covers local aliases.

### Velocity replay

Build the [Velocity plugin](../tools/proxy/README.md) and supply the directory
containing the pinned Velocity jar. Two disposable 1.20.1 backends share
one proxy. The replay checks discovery, whitelist refusal, same-name
accounts, a server switch and the resulting UUID saves.

```sh
python3 -B tests/harness/velocity1201.py \
  --runtime "$FORGE_SERVER" --eula "$FORGE_SERVER/eula.txt" \
  --java "$JAVA17_HOME/bin/java" --proxy-java "$JAVA25_HOME/bin/java" \
  --proxies "$PROXY_DIR" --velocity-plugin "$VELOCITY_PLUGIN" \
  --wa ports/forge1201/build/libs/wawelauth-forge-1.20.1-0.1.0-dev.jar
```

For Fabric backends, substitute the Fabric runtime and WA jar and supply
`--fabric` as above. The graphical replay uses the same loader as the backends.

Add `--fjord "$FJORD" --mcharness "$MCHARNESS"` to check the packaged client,
skin, cape and Tab face before and after the switch. Add `--shots` with
a new directory to retain images.

On Linux, replace `python3 -B tests/harness/velocity1201.py` with
`bash tests/harness/wireguard.sh --forge1201` and keep the remaining arguments
to exercise private routing. The script runs unprivileged in three network
namespaces. It needs `unshare`, `nsenter`, `ip` and `wg`. Both backends must
accept the proxy address, refuse a second source and exchange traffic over
their own WireGuard link. All dependencies must be available locally.

Use `--migrate` without the graphical options to [rehearse a cutover](../tools/proxy/README.md#minecraft-1201-snapshots).
It creates two direct-login worlds with the same UUID, distinct inventories,
scores and privileges, then runs the planner and stages a trial directory.
The replay checks transfers and a reserved scoreboard name before returning
to direct login on both original worlds. It takes no real world paths.

Use `--expand` to start Velocity with the first world's assignments, stop it,
and [add the second world](../tools/proxy/README.md#expand-a-stopped-proxy-directory).
The replay checks the additions, tests both held names, then starts Velocity
again with the original database and verifies rollback.

Run `--recovery` separately to refuse a transfer, retry it on the same
connection and abruptly stop the disposable proxy during play. Both backends
stay up. The replay checks the directory before anyone rejoins, then connects
the two players in reverse order and verifies the assigned names.

For a pack requiring the Forge handshake, add these arguments to the graphical replay.

```sh
--forge-mods "$MODS" --ambassador "$AMBASSADOR_JAR" --pcf "$PCF_JAR"
```

Use a directory of extra jars suitable for both sides, excluding WA and PCF.
The runner checks the pinned [Ambassador 1.4.5](https://modrinth.com/plugin/ambassador/version/YeQbhgna)
and [Proxy Compatible Forge 1.3.1](https://modrinth.com/mod/proxy-compatible-forge/version/qiZ49HIW)
jars. It installs Ambassador on Velocity and PCF on each backend with only
command wrapping enabled. Omit `--pcf` for packs with no custom arguments.

The pack run uses two real clients in place of the protocol clients. Run both
modes to cover whitelist refusal and unsupported clients too. The two providers
supply the same player name. The runner checks both views, chat,
`/list`, the reconnect through the saved binding and the UUID saves on both
backends. This scenario assumes the default survival HUD and Ambassador's
default reconnect prompt, without a client reset mod.

### Graphical replay

The graphical runner needs Fjord with public 1.20.1 libraries and assets, McHarness, Xvfb, xdotool and ImageMagick on Linux. It creates its own game directory. It reads no launcher accounts or instance settings.

```sh
python3 -B tests/harness/forge1201_gui.py \
  --runtime "$FORGE_SERVER" --eula "$FORGE_SERVER/eula.txt" \
  --java "$JAVA17_HOME/bin/java" --client "$FORGE_CLIENT" \
  --fjord "$HOME/.local/share/FjordLauncher" --mcharness ../McHarness \
  --wa ports/forge1201/build/libs/wawelauth-forge-1.20.1-0.1.0-dev.jar
```

For Fabric on both ends, use the Fabric server arguments above, including `--fabric`, and pass `--client "$FABRIC_SERVER"`. The runner uses the installer libraries from that directory and the vanilla client jar from Fjord. Use a clean installer directory with one version of each library. Add `--fabric-api "$FABRIC_API"` to load the full API on both sides. Use the same Fabric arguments for `--worlds`, `--lan` and `--import-profile`. Pass `--manager` to check the account manager, previews and nested dialogs.

To join a Fabric server with two Forge clients, use the Fabric server arguments above, keep the Forge client distribution and add `--client-wa "$FORGE_WA" --collisions`. This tests same-name admission, chat, appearances and reconnects across loaders. Use `--dedicated-local` in place of `--collisions` for same-port HTTPS registration, live skin and cape changes, the public roster and avatar.

`$FORGE_CLIENT` contains the installed `versions/1.20.1-forge-47.4.29` and `libraries` folders. Pass `--shots` with a new directory to keep the synthetic screenshots. The replay uses a 960×540 window at GUI scale 2. It tests a rejected sign-in, WaAlpha through the picker, WaBeta through the multiplayer screen and a return to WaAlpha. It compares UUIDs and issuers against the saved world directory. Each issuer signs its own test textures. The replay checks the colors of the skin, cape and tab face across account changes. Both providers use the same filenames, and the second visit to WaAlpha must reuse cached images.

Pass `--settings` to check Config from the manager and, on Forge, the Mods screen. The replay edits rules, cancels and saves changes, then restarts with a separate disposable account folder. The replay also repairs a malformed expression entered while Minecraft was closed.

Pass `--textures` to test drag and drop, native file selection, model choice, GIF and APNG playback, cape creation, export and resets with a disposable offline account. This Linux replay needs Zenity, xclip, Python GTK 3 bindings and Pillow.

Pass `--plugin-forms` to test client-only plugin dialogs, an interrupted registration and the pause controls. The runner uses a loopback Forge server with a small test mod accepting only fixed synthetic commands. It requires a JDK 17 with `javac` beside `java`. For a Fabric client, start with the Forge command, keep the Forge server runtime and `--wa`, and use `--client "$FABRIC_SERVER" --client-wa "$FABRIC_WA" --plugin-forms`. The server fixture replaces WA. The client loads the packaged Fabric jar.

To run stock plugins with WA only on the client, point `--runtime` at a directory of the pinned jars below. Keep `--java` on JDK 17 and supply an accepted EULA file via `--eula`. For a Fabric client use `--fabric --client "$FABRIC_SERVER"` and the Fabric WA jar. Each run starts fresh loopback servers and a disposable player. The client exercises registration, two-step login and logout. The Python environment needs `cryptography`.

| Replay | Additional arguments | Runtime files |
| --- | --- | --- |
| Paper | `--live-plugin authme --server-java "$JAVA21_HOME/bin/java"` | Paper 1.21.11 build 133, AuthMe 6.1.0 Paper build 2795, ViaVersion and ViaBackwards 5.13.2 |
| Velocity | `--live-plugin limboauth --server-java "$JAVA25_HOME/bin/java"` | Velocity 4.2.0 build 30, LimboAPI 1.2.0, LimboAuth 1.1.14 dev build, vanilla 1.20.1 server |

See `tests/harness/{authme_totp,limboauth,proxy_fixture,forge1201_live_plugins}.py` for filenames and SHA-256 checks. Paper can use a cached `mojang_1.21.11.jar` and downloads plugin libraries at startup. The Velocity replay requires `zbarimg` for local QR decoding and runs two vanilla backends to check transfers.

Use `--live-plugin limboauth-veto` with the same Velocity jars and a full JDK 25 to test a refusal after two-step verification. This variant compiles McHarness’s `probe/server/LimboVeto.java`. The first login must end on the disconnect screen without reaching either backend. The next login must ask for both factors and reach the first backend. The regular `limboauth` run keeps the proxy free of test plugins and exercises a registration timeout.

Pass `--dedicated-local` to register, sign in and join a dedicated server through the picker. The harness issues a temporary certificate trusted only by the disposable client.

Pass `--worlds` to create a flat world with an offline account, switch to the launcher, and switch back. The replay checks the custom skin, saved account, and inventories. It needs native image dialogs.

Pass `--lan` to check discovery, live access changes, guest game modes, shutdown and reopening on the same port with two clients. Run the graphical command inside an isolated Linux network namespace. Start it with `unshare -Urn sh`, run the following commands there, then run the graphical replay with `--lan` and exit the shell. The temporary address and routes disappear when the last process exits.

```sh
ip link set lo up multicast on
ip addr add 192.0.2.1/32 dev lo
ip route add 224.0.0.0/4 dev lo src 192.0.2.1
```

For a private e4mc replay, add `--e4mc JAR NATIVE` to `--lan` in the same namespace. Supply e4mc 5.5.4 or 6.2.3 for the host loader and `libnetty_quiche_linux_x86_64_74.so` from its native distribution. On Fabric, also pass `--fabric-api "$FABRIC_API"`. This requires Python 3.11+, `aioquic` and `xclip`. The fixture checks both files, supplies a local broker and QUIC relay, and installs e4mc only on the host. Add `--e4mc-control` to omit WA from both clients and compare direct and relayed disconnects.

Pass `--dedicated-account` for the full Local Auth replay. It uses the manager to enroll a synthetic account, sign in with a fresh authenticator code and a recovery code, replace the authenticator, regenerate codes, turn off two-step verification, and upload a skin and cape. It checks the manager preview, F5 and Tab. This replay needs xclip and native image dialogs. It uses the private McHarness display for clipboard operations and skips screenshots of passwords, setup keys and recovery codes.

Pass `--local-auth` to check picker trust, cancellation, invite registration, binding and policy refresh against a simulated status service and a real HTTPS fixture. Pass `--hosted` to exercise registration, two-step setup, recovery sign-in, disabling two-step verification, password change and confirmed deletion. Both modes need `keytool` on PATH. Only the test client trusts the temporary HTTPS fixture.

Pass `--api-hosts` to launch with four custom authlib URLs, use an older explicit launcher binding, join as a different WA account and switch back. The replay checks both identities and their textures. It then saves the launcher profile explicitly and checks that it appears once.

Pass `--import-profile` to import a synthetic profile on the title screen, join, restart, and rejoin directly. A third launch without that identity checks the warning and preserves the saved binding.

Pass `--proxies` separately to test the two proxy editors, a game join and a refused connection with a loopback fixture.

Pass `--manager` to exercise the manager in a disposable instance. This checks both ways in from multiplayer, the signed skin and cape, cape visibility, offline account removal and cancellation, and the full custom provider lifecycle. Browsing must preserve the server selection without joining.

Pass `--accounts` for a separate three-launch replay. It checks startup renewal and direct rejoin, then keeps the game open while a second client deletes the shared account. Reopening Multiplayer must clear the stale choice in the first client. Both clients use disposable directories.

Pass `--collisions` to launch two clients on separate private displays. Both providers issue `WaAlpha` with distinct UUIDs. The replay checks each player’s view of the other’s skin, cape, tab face and chat name, then uses Tab to address a private message by provider and checks the operator UUID, automatic XP scores and team membership before reconnecting `WaAlpha_2` alone. This mode uses optional secure profiles so both synthetic accounts can send chat.

### Chat policy replay

Run the graphical command twice, first with `--chat required`, then with `--chat optional`. Use a different screenshot directory for each run. These switches set `enforce-secure-profile` only on the disposable test server. Both tests use online mode, check the effective policy in ordinary and marked status replies, and exercise chat, `/me` and `/list` after each account switch.

A successful join confirms the game profile. Chat signing also requires a valid signing key for that profile. The external accounts in this prototype have no chat keys. Their game sessions never use the launcher's signing key.


| Effective Minecraft policy | Join and `/list` | Chat and `/me` |
| --- | --- | --- |
| Secure profiles required | Passed | Server returned the missing profile key error. The player stayed connected. |
| Secure profiles optional | Passed | Delivered with the selected name. Both logs marked messages `Not Secure`. |

These cases use synthetic accounts on Forge 47.4.29 and Fabric Loader 0.20.1. They do not test signed Microsoft messages or a second player's chat filters.

To repeat the compatibility checks, use No Chat Reports 2.2.6 for [Forge](https://modrinth.com/mod/no-chat-reports/version/nxKNBgJb) or [Fabric](https://modrinth.com/mod/no-chat-reports/version/Qg7Ovjuy) with the matching graphical replay. The Fabric runs used `--fabric-api "$FABRIC_API"`. Run with `--chat required` and `--chat optional`. For each mode, test every combination of `--ncr-client "$NCR_JAR"` and `--ncr-server "$NCR_JAR"`, including neither. The runner copies the jar only into the requested temporary game directories. It checks the marked and ordinary pings, picker hint, selected sender and server response after each switch.

The stock NCR server announced both flags even with `enforce-secure-profile=false`. In these fixtures, chat and `/me` reached the sender with the selected name under both settings. Client-only NCR displayed its own refusal message on a plain server requiring secure profiles. With optional profiles, that server logged the chat as unsigned even though the NCR client omitted the log prefix.

### Browser sign-in

Pass `--browser-prompts` to the graphical runner to contact both providers, wait for **Copy code** to become active and cancel each prompt. The runner skips screenshots while the code is visible. This check needs internet access and stops before approval.

For real joins, use the live runner below with `--oauth` instead of `--assigned`. Launch the game once the server is ready. Sign in, join and disconnect once with each provider in either order. Check the character, skin and cape in F5 and the face in Tab. The server checks each issuer and the join and disconnect events. It uses optional secure profiles for this test. The runner reads no browser or launcher account data.

Use `--restart` to check both identities across launches. Pick each account, join and disconnect. Quit completely and relaunch. Use ordinary **Join Server** first, then choose the other account and join again. The runner checks log rotation and both issuer/UUID pairs. It never opens the account database.

### Local website and admin panel

Use the dedicated server command with `tests/harness/forge1201_live.py` and add
`--web --game <fresh-game-directory> --minutes 90`. Use `--fabric` for Fabric.
The loopback server accepts Local Auth registration and serves HTTPS on the game port.
Use the printed CA in a temporary browser profile and the printed JVM argument
in the test instance. The runner prints the admin token file path, keeps accounts
inside the instance and deletes the server and token at timeout. To finish early,
create an empty `STOP` file beside the token. Remove the test profiles after use.

### Signed launcher replay

Use the dedicated server command above with `tests/harness/forge1201_live.py` and add `--game` pointing to a **new, nonexistent** game directory in a matching Forge or Fabric instance. Start the game from the launcher once the server prints its address. The fixture exposes only loopback listeners and also contacts Microsoft's session server for launcher joins. It uses secure chat and vanilla's default IP forwarding setting.

For a restart check, add `--import-restart`. Launch with Microsoft, choose **Import**, check the toast and join with the saved Microsoft profile. Send `wa-before`, quit Minecraft, relaunch with the same profile, join directly and send `wa-after`. The runner checks the saved profile, a new client log and both signed messages.

For an account switch in one game process, omit `--import-restart`.

1. Launch with Microsoft, choose **Import**, join with the saved Microsoft profile and send `wa-before`.
2. Disconnect. Click the castle, open **Manage Accounts**, choose **Second** and click **Login**. The disposable test identity is `WaBeta` with the fixture password `synthetic`. Return to the picker, select **WaBeta**, join and check for an orange skin and blue cape.
3. Disconnect, select the saved Microsoft profile, join again and send `wa-after`.

The fixture checks the two trusted chat broadcasts, intervening provider join and issuer ownership. It exits on success or after `--minutes` (default 30). It removes the world and its temporary provider settings. The launcher instance remains local.

Add `--assigned <Microsoft profile name>` to reserve that name for a synthetic owner in the disposable world. Both signed messages must use the suffixed name. Follow the same steps in one game process.

To rerun in a prepared test instance, use `--reuse-port <saved loopback port>` with its existing `--game` directory. The runner checks that `mods/wawelauth.jar` matches the supplied jar. Real-provider runs leave the WA configuration alone. The synthetic launcher run needs an empty WA configuration directory for temporary links to its isolated store. It leaves the server list, mods and options alone.
