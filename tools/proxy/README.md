# WA proxy tools

## Standalone Velocity plugin

Experimental target for Velocity 4.2.0 build 30 on Java 25 with
Crucible dev-286 or Minecraft 1.20.1 backends on Forge or Fabric. The proxy authenticates and owns the network
name directory. The backend mod authorizes each transfer before loading
player data. The old McHarness plugins are test fixtures. Do not install
them alongside this plugin.

### Build

Use the [pinned PaperMC distribution](https://fill-data.papermc.io/v1/objects/35a5596a5468a035d8a32c8de5ebb0dc6b8d8f0cc3ff5169d514aca762af8aa8/velocity-4.2.0-30.jar).
The build checks its SHA-256 and uses it only as a compile and test dependency.

```sh
./gradlew velocityJar -PvelocityJar=/path/to/velocity-4.2.0-30.jar
```

Copy the resulting `build/velocity/wawelauth-velocity-*.jar` into
Velocity's `plugins/`. Install the matching WA mod on each backend.
Follow the private network and issuance steps below before first launch.

### Configure a new network

1. Use one proxy and a dedicated admission CA. Put the proxy bundle in
   `plugins/wawelauth/admission/`. The server IDs in `peers` must match
   Velocity's server names and numeric addresses exactly. Every destination
   needs a guarded backend. Keep server names stable.
2. Set `online-mode = true` and `force-key-authentication = false` in
   `velocity.toml`. Set `player-info-forwarding-mode` to `"LEGACY"` for
   Crucible or `"MODERN"` for either 1.20.1 loader. This is a proxy-wide choice.
   Use one backend type per network. Configure the game ports on the
   private network. A minimal server list follows.

```toml
[servers]
survival = "10.77.0.2:25565"
space = "10.77.0.3:25565"
try = ["survival"]
```

3. Create `plugins/wawelauth/velocity.json`. Only list trusted session
   authorities. Each one can assert player identities. The first successful
   provider wins and an existing UUID cannot change issuer. Use the same
   provider fields as the direct server's `fallback-servers.json`. Include
   `signaturePublicKeyBase64` and `skinDomains` for custom provider textures.
   Use HTTPS for remote issuers. Plain HTTP is limited to `127.0.0.1`.
   Enable each storage rule if any backend needs it.

```json
{
  "bind": "10.77.0.1",
  "galacticraft": false,
  "enderStorage": false,
  "fallbackServers": [
    {"name": "Microsoft", "sessionServerUrl": "https://sessionserver.mojang.com"}
  ]
}
```

4. Choose a free loopback port distinct from admission. Start Velocity
   with its [session service setting](https://docs.papermc.io/velocity/reference/system-properties/#mojangsessionserver)
   before `-jar`. This endpoint lives inside the plugin. Keep the proxy
   machine private to trusted operators.

```sh
java -Dmojang.sessionserver=http://127.0.0.1:24451/session/minecraft/hasJoined \
    -jar velocity-4.2.0-30.jar
```

5. Confirm `Wawel Auth ready` with the expected provider and backend
   counts. Check a join and a transfer before opening access. Restart to
   apply configuration changes. Back up `plugins/wawelauth/names.db`
   consistently with the worlds. Keep existing networks offline until
   their saved owners and holds have been reviewed and reconciled.
   The comparison tool below does not import them.

WA clients see the enabled providers in the server list before joining.
The proxy adds the provider list to marked status replies. Legacy clients
also receive a provider map after each backend join. On 1.20.1 the proxy
negotiates assigned names during client login and includes the provider
and original name on the profile when needed. It advertises no local
registration. Keep provider names, URLs and skin domains suitable for
public display. For compatibility with older clients, set `accountUrl`
when it cannot be derived from a `/sessionserver` endpoint.

If the extended reply exceeds 32,767 UTF-8 bytes, the proxy sends the
ordinary reply. Check the favicon and player sample size if discovery
is missing. Renamed players require WA's assigned-name support. Clients
without WA can lose custom skins.

## Issue admission certificates offline

For separate hosts, provide a private encrypted network such as WireGuard.
Allow game connections only from the proxy's tunnel address. Allow the
reverse admission connection only from the backend addresses. Both paths
use the same address pair. Only the proxy's public player listener should
be reachable from the internet. See [Velocity's network guidance](https://docs.papermc.io/velocity/security/).

Run on a private offline machine with Python 3 and `cryptography` 42 or
newer. Use fresh paths outside the checkout. Each command refuses an
existing output directory. Keep the signing directory offline.

```sh
umask 077
python3 tools/proxy/admission.py init /private/wa-ca
python3 tools/proxy/admission.py issue /private/wa-01 --ca /private/wa-ca \
    --proxy 10.77.0.1 --port 24450 survival=10.77.0.2 space=10.77.0.3
```

Copy only the matching subdirectory of `wa-01` to each host over a
protected channel. Each contains an unencrypted private key. Restrict
access to the service user. Keep the CA signing key off all game hosts.

- **Proxy**. The adapter constructs `AdmissionServer` with the proxy
  directory and private IP. Each `peers` line binds one destination ID
  to a source address and a public certificate file. The ID must match the
  configured proxy server name. Never derive it from the player's profile.
- **Crucible backend**. Use the private `server-ip`, Spigot forwarding,
  `online-mode=false`, and `wawelAuthEnabled=false` only on the isolated
  backend. For survival above, put its files in `/etc/wa/admission` and
  pass the following JVM options before `-jar`.

```text
-Dwawelauth.proxyBackend=true
-Dwawelauth.proxyAddress=10.77.0.1
-Dwawelauth.proxyAdmission=/etc/wa/admission
```

### Minecraft 1.20.1 backend

Use Forge 47.4.29 or Fabric Loader 0.20.1. WA bundles the required Fabric API modules.
Install the matching [packaged WA port](../../ports/README.md) on Java 17. Start with a fresh
world. Use the three backend JVM options above, the private `server-ip`,
`online-mode=false` and `enforce-secure-profile=false`. Leave Local Auth
disabled and omit `config/wawelauth/fallback-servers.json`. Copy Velocity's
`forwarding.secret` into **each backend's admission directory** over the
protected link. Keep it private and carry it over when replacing the bundle.

WA handles [Velocity modern forwarding](https://docs.papermc.io/velocity/player-information-forwarding/)
itself. Use a single forwarding handler. The separate admission connection
confirms the destination and the proxy's durable name reservation before
Minecraft loads the player. The backend records `data/wawelauth-velocity` in
the world and refuses startup if its proxy settings go missing.

For packs requiring the [full Forge handshake](https://docs.papermc.io/velocity/server-compatibility/),
install [Ambassador 1.4.5](https://modrinth.com/plugin/ambassador/version/YeQbhgna)
on Velocity. If Ambassador warns about unsupported command arguments, use
[Proxy Compatible Forge 1.3.1](https://modrinth.com/mod/proxy-compatible-forge/version/qiZ49HIW)
on each backend for command wrapping. Before starting Forge, set these values
in `config/proxy-compatible-forge.toml` so WA retains control of forwarding.

```toml
[forwarding]
enabled = false
[crossStitch]
enabled = true
```

If Ambassador displays “Please reconnect” on a server switch, rejoin the same
proxy. Ambassador remembers the destination temporarily. The [pack replay](../../ports/README.md#velocity-replay)
checks that the saved account, assigned name and appearance survive this step.

Keep existing player saves, privileges and scoreboard assignments out of
a new network until they have been reconciled with the proxy directory.

### Rotation

The default leaf lifetime is 90 days. Issue a new directory with the same
CA and endpoint list before expiry. Changes take effect on restart.

1. To rotate survival, copy its new **public** `proxy/peer-survival.der`
   into the current proxy directory as `next-survival.der`. Append
   `survival 10.77.0.2 next-survival.der` to `peers`. Restart the proxy.
2. Install the new survival directory on that backend, restart it and
   check a join. Remove the old row and certificate and restart the proxy.
3. To rotate the proxy leaf, replace its key and certificate together
   while stopped. Retain the active peer mappings and CA. A new CA
   requires coordinated replacement on every endpoint. Retire old keys
   and any unused bundles. For a compromised key, remove trust in it
   immediately without an overlap.

Run `python3 -B tools/proxy/test_admission.py "$WA" "$JAVA8" "$JAVA25"`
with an assembled jar, Java executable paths and JDK 25 on PATH. This
checks peer binding, certificate overlap, retirement, concurrency and
timeouts with disposable Linux loopback endpoints.

## Compare existing WA name directories

This database-only check is for 1.7.10. For both 1.20.1 loaders use the
[stopped-world planner](#minecraft-1201-snapshots) instead.

Use JDK 25 and the assembled WA jar. Supply complete SQLite backups of the
individual backends. Use a consistent snapshot from a stopped server or
the SQLite backup API. Copying the main file of a running database can lose
recent assignments.

```sh
java -cp "$WA" tools/proxy/ReviewNames.java \
    survival=survival.db space=space.db \
    --local=survival=https://survival.example/auth/sessionserver \
    --galacticraft --enderstorage
```

Use a unique label for each snapshot. Map each backend's `local` issuer
explicitly to its reviewed session endpoint. Apply a storage flag if any
destination uses that mod. Galacticraft removes dots from station owners.
EnderStorage reserves `global`. Both rules also apply to held names.

The tool reads only `server_names` and `server_name_holds`. It reports
collisions and lists outstanding holds. Exit 2 means conflicts, 1 means
the check failed and 0 means the supplied directories agreed under the
selected rules. It cannot check an unreviewed world or detect a missing
snapshot. Review the underlying worlds separately. The tool never writes
a merged directory or selects a winning owner.

Run the synthetic cases with `python3 -B tools/proxy/test_review.py "$WA"`.

## Plan a migration from stopped worlds

Use Python 3.10+, JDK 25 and a checkout containing the harness NBT reader.
Give each backend a complete, stopped **server directory copy** including
`config/wawelauth/data/wawelauth.db`, the overworld and player lists.
Keep the JSON in a private location outside the snapshots. It contains
player identifiers, provider endpoints and permission evidence.

```sh
python3 -B tools/proxy/plan.py --wa "$WA" \
    survival=/backups/survival space=/backups/space \
    --world=space=overworld --local=survival=https://survival.example/auth/sessionserver \
    --galacticraft --enderstorage > migration-plan.json
```

The default world folder is `world`. Specify a different direct child with
`--world`. Map each recorded local issuer to its reviewed session endpoint.
Station files and EnderStorage directories activate their respective name
rules for the entire network. Pass the flags explicitly for planned mods.

| Exit | Result | Operator action |
|---|---|---|
| 0 | `review` | Check `proposal.keep` by UUID and `proposal.reserve` against each world's evidence and warnings. |
| 2 | `blocked` | No proposal. Resolve `conflicts` and each server's `blockers` on copies, then rerun. |
| 1 | Incomplete scan | Check stderr, input paths, NBT, database sidecars and schema. Discard any redirected output. |

The command reads each backend independently before proposing a shared
directory. A missing local assignment blocks the plan even if another
server has that UUID. Run `/wawelauth names preview` on an isolated copy
and complete the normal operator review before retrying. Never assign
ownership by matching a stale label alone.

The report covers UUID player files and their embedded IDs, WA provider
bindings, Server Utilities records, WA scoreboard owners, operators, bans,
whitelists, Galacticraft stations and the active EnderStorage bank. It
flags name-based Baubles, Twilight Forest, Thaumcraft and Galacticraft
equipment for review. A stale label is a warning when the UUID agrees.
Missing player lists and assignments with no player file also produce warnings.

For PermissionsEx, the approval digest includes the local
`plugins/PermissionsEx/` tree and `plugins/PermissionsEx*.jar`. The report
warns you to inspect UUIDs, groups and inherited grants separately. Check
the configured backend and back up external databases or custom file paths
separately. Keep each world's permissions with its own backend. Verify a
positive grant and an explicit denial in game before and after rollback.

The planner cannot establish that every backend was supplied or inspect
arbitrary plugin stores and region data. Verify those separately. No files
are imported, no issuer is contacted and the proposal is never applied.
Run `python3 -B tools/proxy/test_plan.py "$WA"` for the offline checks.

### Minecraft 1.20.1 snapshots

Use the same planner with `--mc1201` and the packaged Forge or Fabric
1.20.1 WA jar. The older `--forge1201` spelling selects the same snapshot format. Keep this flag on both commands. All supplied worlds must use the same
platform. Supply stopped **direct-login** servers before they were put
behind a proxy. Each snapshot needs both `world/data/wawelauth-names.json`
and `config/wawelauth/data/wawelauth.db`. Neither file alone is sufficient.

```sh
python3 -B tools/proxy/plan.py --mc1201 --wa "$WA_1201" \
    survival=/backups/survival creative=/backups/creative > migration-plan.json
```

Review each server separately. The planner checks player saves including
`.dat_old`, stats, advancements, access lists and provider bindings. An
unassigned UUID, even one with a pre-join grant, blocks the plan. Resolve
it on an isolated direct-login copy. A stale name on a UUID-based access
list produces a warning. A conflicting issuer blocks staging.

A score or team member with a recorded owner must match the exact name,
UUID and issuer. Unclaimed player-shaped names become network holds. A
hold that would overlap an assignment blocks staging. Review these entries
in `servers.*.holds` and `proposal.reserve`, including placeholders used by
commands or mods. Resolve any pending `wawelauth-names-review.json` on
the direct-login copy first.

### Expand a stopped proxy directory

Pass `--proxy` to both tools with a stopped copy of the WA plugin directory.
Only `names.db` and `velocity.json` are needed. Supply the **incoming**
direct-login worlds as named inputs. Keep backups of all existing network
worlds for rollback. This command builds a separate trial database.

```sh
python3 -B tools/proxy/plan.py --mc1201 --wa "$WA_1201" \
    --proxy /backups/proxy/plugins/wawelauth creative=/backups/creative > expansion.json
# Inspect expansion.json and save its SHA-256 as APPROVED_SHA256.
python3 -B tools/proxy/stage.py --mc1201 --wa "$WA_1201" \
    --proxy /backups/proxy/plugins/wawelauth creative=/backups/creative \
    --approve "$APPROVED_SHA256" --output /private/staging/names.db
```

For 1.7.10 omit `--mc1201` and use its assembled WA jar. Review
`servers.@proxy` and `proposal.additions` alongside the full proposal.
The proxy's existing owners and holds remain in the result. Identical
assignments collapse to one row. An existing hold keeps its source.
Owner conflicts, including different original names, require review.
An unresolved grant on a new backend still blocks the plan.

The comparison includes the proxy's current storage rules and any new
requirements. Check warnings about additional rules and issuers absent
from the enabled list. A disabled issuer's names stay reserved. This tool
never edits provider trust. Review and update the trial configuration
separately. Changes to either proxy input invalidate approval.

Use a closed backup without SQLite sidecars. The tool rejects unexpected
populated tables and changed directory columns. Do not use a server
account database in place of the proxy file. For the offline tests run
`python3 -B tools/proxy/test_expand.py "$WA"`.

## Stage an approved directory offline

Use an immutable stopped snapshot throughout review and staging. Inspect
the JSON from the preceding command, including warnings, before recording
its SHA-256 with `sha256sum migration-plan.json`. Pass that saved digest as
`APPROVED_SHA256`. An edited, reformatted or older report requires fresh
review. The digest identifies the approved bytes. It does not authenticate
the reviewer.

Run from the same checkout with the same inputs. Choose an unused output
path in a private staging folder outside all snapshots and server installs.

```sh
python3 -B tools/proxy/stage.py --wa "$WA" \
    survival=/backups/survival space=/backups/space \
    --world=space=overworld --local=survival=https://survival.example/auth/sessionserver \
    --galacticraft --enderstorage --approve "$APPROVED_SHA256" \
    --output /private/staging/names.db
```

The command regenerates the plan. Its fingerprints cover the assembled
WA jar, local mappings, source WA databases and name reviews, server and
fallback configuration, player lists and every file under each selected
world. Plan and stage each read the full worlds twice. Redacted issuer URLs
block staging. Resolve those endpoints before approval.

Only the assignments and holds enter the new SQLite file. The tool checks
the stored rows and SQLite integrity, then rechecks the inputs before
publishing. The destination filesystem must support hard links. An existing
file or SQLite sidecar stops publication. Keep the receipt with the reviewed
plan. Check the database digest and enable the required `galacticraft` and
`enderStorage` flags in the disposable proxy's `velocity.json`.

For 1.20.1, repeat the exact inputs from the reviewed plan.

```sh
python3 -B tools/proxy/stage.py --mc1201 --wa "$WA_1201" \
    survival=/backups/survival creative=/backups/creative \
    --approve "$APPROVED_SHA256" --output /private/staging/names.db
```

For the trial, start with separate [1.20.1 backend](#minecraft-1201-backend)
directories. Copy each reviewed world and its own access lists to its
matching backend. Keep the original snapshots intact. Set aside
`data/wawelauth-names.json` from each **trial world copy** before launch.
The proxy uses the staged directory. Keep the direct-login configuration
and account databases with the originals. Verify local issuers are still
reachable through the endpoints reviewed in the plan.

### Rehearse rollback

1. Keep stopped backups of the previous proxy directory and every backend.
   Start with a separate trial network and isolated world copies. Leave
   public traffic off. Install a copy of the staged file on the stopped
   trial proxy. Velocity initializes its remaining tables on first start.
2. Verify both join orders, transfers, inventories, XP and effective
   permissions. Stop the proxy and backends cleanly. Retain the trial
   databases and worlds separately. Never swap a database with pending
   SQLite sidecars.
3. Restore the pre-trial proxy and backend copies together. Compare hashes
   before restart, then verify joins through the original connection path.
   This rehearsal discards trial progress. It cannot reconcile writes made
   after a live cutover.

Run `python3 -B tools/proxy/test_stage.py "$WA"` for offline checks or
[the existing-world rehearsal](../../tests/harness/README.md#standalone-velocity-plugin)
for the complete disposable run. The staging command never installs or
rolls back a running server. For 1.20.1, run
`python3 -B tools/proxy/test_forge1201.py "$WA_1201"` and the
[Velocity replay](../../ports/README.md#velocity-replay) with `--migrate`.
