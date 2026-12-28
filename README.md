# Endlink

[![Build](https://github.com/luibara2/endlink/actions/workflows/build.yml/badge.svg)](https://github.com/luibara2/endlink/actions/workflows/build.yml)
[![Release](https://img.shields.io/github/v/release/luibara2/endlink?include_prereleases&sort=semver)](https://github.com/luibara2/endlink/releases)
[![Licence](https://img.shields.io/github/license/luibara2/endlink)](LICENSE)
[![Minecraft](https://img.shields.io/badge/Minecraft%20Bedrock-1.26.40%20to%201.26.70-brightgreen)](https://github.com/luibara2/endlink#versions-run-the-latest-on-both-ends)

**A proxy for Minecraft Bedrock servers, like Velocity but for Bedrock.** It joins several servers, such
as a hub and a survival world, into one network. Players stay connected to the proxy while switching
between backend servers, keeping their session, identity and permissions; the proxy owns
authentication and forges offline logins to the backends.

**Backends run on vanilla Bedrock Dedicated Server.** No plugin, no mod, no patched server — Endlink
talks to BDS over the ordinary Bedrock protocol. [Endstone](https://github.com/EndstoneMC/endstone)
works too and adds a plugin API, but it is a choice, not a requirement. See
[Backends](#backends).

By analogy: BDS is vanilla, Endstone is Paper, and Endlink is Velocity.

![A player moves from the hub to survival, to creative and back on one connection](docs/images/switch-servers.webp)

*Three vanilla Bedrock Dedicated Servers 1.26.71 behind one Endlink proxy. The player never goes back to the menu.*

**New here?** Follow the guide: [How to join several Bedrock servers into one network](docs/GETTING-STARTED.md).
The website is [luibara2.github.io/endlink](https://luibara2.github.io/endlink/).

```
java -jar Endlink.jar [config.properties]
```

On first start it writes a fully documented `config.properties` and creates a `plugins/` folder.

> ### Status: used on a live network, still young
>
> Current release: **v0.9.0**. It runs a real network with Endstone and PowerNukkitX backends, and players join, play and
> switch servers on it every day. Some parts are newer or less tested than others; the tables below say which.
> What changed in each version is on the [releases page](https://github.com/luibara2/endlink/releases).

## What works and what is tested

| Feature | State |
| --- | --- |
| Joining, playing and switching backends on one connection | Used on a live network |
| Failover when a backend dies, forced hosts, permissions, maintenance mode | Works |
| Clients over RakNet, and over NetherNet for 1.26.60 and newer | Used on a live network |
| Endstone and PowerNukkitX backends, with seamless switches between them | Used on a live network |
| Vanilla BDS backends | Tested with a real client, up to BDS 1.26.71 |
| NetherNet backends | Tested with real clients against PowerNukkitX 3.0.6 and BDS 1.26.60, 1.26.70 and 1.26.71 |
| Custom items, blocks, entities and packs across a switch | Works, checked with a handful of players |
| Addons, with hot reload | Used on a live network |
| Java Edition players, through [EndlinkJava](https://github.com/luibara2/endlinkjava) | Beta |
| Java servers as backends, through Geyser | Works, less proven than the Bedrock backends |
| Split screen players | **Experimental**, not tried on a real console yet |
| Riding a mount across a backend switch | Works, confirmed by a player |

**Known issue:** when a very slow client answers the first step of a switch only after the 32 second limit, that late
answer can count for the second step too, so the switch ends early.

## Java Edition players

**Java players can join your Bedrock servers too**, through [EndlinkJava](https://github.com/luibara2/endlinkjava),
an optional addon for this proxy. It is like Geyser in reverse: Java and Bedrock players share the same
worlds, with no mod on either side. It is a beta; its
[gameplay checks](https://luibara2.github.io/endlinkjava/gameplay-checks/) show what was tried on a vanilla BDS
and what failed. Start with the guide
[How to let Java players join a Bedrock Dedicated Server](https://github.com/luibara2/endlinkjava/blob/main/docs/JAVA-PLAYERS-ON-BEDROCK-SERVER.md).

To send Bedrock players to a Java *server* instead, see [Minecraft: Java backends](#minecraft-java-backends).

## What it does

- **One connection, many servers.** Players switch backends without reconnecting, keeping their
  session, identity and permissions.
- **Vanilla BDS backends.** Nothing is installed on the backend. A stock Bedrock Dedicated Server
  with `online-mode=false`, reachable only by the proxy, is a complete backend. Each server
  keeps its own player data: inventory, scoreboard and position are there again when a player comes back,
  and are not copied to the other servers. Operator permissions do not work there, because an
  offline-mode backend never sees a real XUID. See
  [Operator permissions on the backend](#operator-permissions-on-the-backend).
- **The proxy owns authentication.** Backends run in offline mode behind it, which is what lets one
  session move between servers. That makes it the deployment's job to keep them unreachable from
  outside — by network isolation, or by [EndlinkGuard](https://github.com/luibara2/endlinkguard) on
  an Endstone backend. See [Keeping backends private](#keeping-backends-private).
- **A version-translation layer** for the window where a backend lags a Minecraft release, through a
  registry of adjacent-version translators that chain across longer gaps. Read the note on versions
  below before relying on it.
- **Failover and forced hosts.** A dead backend moves players rather than dropping them
  ([clip](docs/GETTING-STARTED.md#6-when-a-server-stops)); a hostname
  can route to a specific backend.
- **Addon content that survives the switch.** Bedrock reads a client's resource packs, item registry,
  entity list and block definitions once, at level init, and a seamless switch does not re-run it —
  so without help, a backend's custom items draw arbitrary vanilla textures and its custom entities
  and blocks are invisible to anyone who arrived from somewhere else. Endlink serves packs from
  `resourcePacks.dir` and caches each backend's own packs as it learns them, and gives every client
  the combined registries of all backends, translating each backend's network ids to match. See
  `resourcePacks.cacheBackendPacks` and `crossBackendPalette` in the config.
- **Rate limiting and abuse controls** on the public listener: per-address session caps, connection
  attempt windows, RakNet packet limits and optional connection cookies.
- **An addon API.** Anything in `plugins/` is discovered at startup and can extend the proxy. With
  an empty `plugins/` folder, Endlink is exactly a Bedrock proxy and nothing else.
- **Minecraft: Java Edition players — in beta**, through the optional
  [EndlinkJava](https://github.com/luibara2/endlinkjava) addon. Java 26.2 to 26.4.1 clients join, build,
  fight, trade and use chests on the same servers as Bedrock players. Endlink itself does not need it
  and knows nothing about Java.
- **Minecraft: Java *servers* as backends**, through a Geyser instance in front of one. Bedrock
  players can be sent to a Java server alongside the Bedrock ones, keeping their identity and their
  player data. Moving across that boundary reconnects them to the proxy rather than handing them
  over, for a reason that cannot be worked around; see
  [Minecraft: Java backends](#minecraft-java-backends).

## Backends

**Any server built on Bedrock Dedicated Server works, vanilla BDS included.** Endlink needs nothing
installed on the backend to move a player into it — it connects as an ordinary Bedrock client and
forges the login. What it needs from the backend is only this:

1. **Offline mode.** `online-mode=false` in `server.properties`. The proxy has already authenticated
   the player against Xbox Live and passes their real identity and XUID through; a backend that
   re-authenticated would reject the forged login and break the handoff.
2. **Unreachable except through the proxy.** A backend in offline mode will accept anyone who finds
   its address. See below.
3. **A transport both sides agree on.** Endlink dials backends over RakNet unless told otherwise.
   For BDS and Endstone, set `transport=raknet` in `server.properties`: a fresh vanilla 1.26.5x BDS
   writes `transport=nethernet`, logs "Accepting clients on [::]:<port>" and then opens no UDP socket
   Endlink can reach over RakNet, so the backend looks down and every join is "Unable to connect to
   backend". BDS 1.26.44 has no such setting; any server built on 1.26.5x BDS should be checked for
   it. A backend that serves only NetherNet, such as PowerNukkitX 3.0.6, needs
   `backend.<name>.transport=nethernet` in Endlink's config instead; see
   [NetherNet backends](#nethernet-backends). Vanilla BDS 1.26.70 and 1.26.71 belong here too: they
   answer only over NetherNet, whatever `transport` says.

Pick the backend server for the features you want, not for Endlink's sake:

| Backend | When |
| --- | --- |
| **Vanilla BDS** | You want unmodified Minecraft behaviour and nothing to maintain. Fully supported. Requires network isolation, and operator permissions do not persist — see [Operator permissions on the backend](#operator-permissions-on-the-backend) |
| **[Endstone](https://github.com/EndstoneMC/endstone)** | You want a plugin API, operator permissions that survive a switch, or [EndlinkGuard](https://github.com/luibara2/endlinkguard)'s join verification for backends you cannot close off at the network layer |
| **[PowerNukkitX](https://github.com/PowerNukkitX/PowerNukkitX)** | You want a server written in Java with its own plugin API. Version 3.0.6 and newer need `backend.<name>.transport=nethernet`; see [NetherNet backends](#nethernet-backends) |
| **Java server via [Geyser](https://geysermc.org)** | You have an existing Java server to offer alongside the Bedrock ones. See [Minecraft: Java backends](#minecraft-java-backends) |

### NetherNet backends

The transport players use to reach Endlink and the one Endlink uses to reach a backend are chosen
separately, so all four combinations work: a RakNet or NetherNet player on a RakNet or NetherNet
backend, and switches between the two kinds of backend in either direction.

```properties
backend.s5.host=127.0.0.1
backend.s5.port=19132
backend.s5.transport=nethernet
```

`backend.<name>.transport` is `raknet` (the default, so existing configs behave exactly as before),
`nethernet`, or `auto`, which sends a RakNet ping and a NetherNet probe side by side and keeps RakNet
when both answer. For a NetherNet backend Endlink does what a 1.26.60 client does: an HTTPS probe of
`/v1/join` on TCP `<port>`, plain HTTP when the backend has no TLS, then an SDP offer and a WebRTC
connection to the UDP media port the backend's answer names. The offer is signed with a key Endlink
generates at startup and names the player's XUID and name; PowerNukkitX accepts it in offline mode,
which it has to run in behind a proxy anyway. `backend.<name>.protocol=auto` reads the backend's
version from its NetherNet status instead of a RakNet pong. Vanilla BDS does not put its version there, so
`auto` then assumes the player's own version. Set `backend.<name>.protocol=1.26.70` for BDS 1.26.70 and
1.26.71; Java players from EndlinkJava cannot join such a server without it.

**Vanilla BDS 1.26.70 and newer needs a range of UDP ports.** By default all its NetherNet clients
share one port, and with two players coming from the same proxy it mixes up their connections: the
first player is dropped within seconds of the second one joining, with "Got STUN Binding error
response, code=401" in Endlink's log. Set `server-udp-ports=19700-19799` in the server's
`server.properties`, with at least one port per player, and allow those ports from the proxy only.

**Encryption differs.** Over RakNet the backend starts the Bedrock encryption handshake and the
proxy completes it, so that leg is encrypted with a key tied to the forged login. A NetherNet backend
sends no handshake at all: it answers the login with `LOGIN_SUCCESS` directly, and the packets travel
inside the WebRTC DTLS session, which is encrypted but not bound to the login key. Everything else is
unchanged on that leg: EndlinkGuard's HMAC verification against `/verify`, the player's real address
and XUID, `/server` switches, failover, disconnect reasons, connect timeouts
(`switch.connectTimeoutMillis` bounds the whole signaling and WebRTC handshake) and permission sync.

Two things behave differently in practice. A NetherNet backend that dies without a word is noticed
when WebRTC's connectivity check expires, about 25 to 30 seconds, rather than after RakNet's shorter
session timeout; failover starts then. And PowerNukkitX says goodbye on shutdown with a written
"Server closed" message instead of a bare shutdown reason. `failover.onBackendKick=auto` still fails
its players over, because a kick whose whole text is a shutdown notice listed in
`failover.shutdownKickMessages` (or that carries the `SHUTDOWN` reason) counts as the host going away.
The defaults cover "Server closed", "Server restarting", "Server shutting down" and similar; colour
codes, case and trailing punctuation are ignored, and only the whole message matches, so a ban that
mentions a restart still stands. Add your own restart notices there, or set it empty to turn this off.

**Network isolation for a NetherNet backend** covers two ports, not one: the TCP signaling port and
the UDP media port (`network-settings.nethernet.udpPort` on PowerNukkitX; with `0` it shares the
server port while query is off). Allow both from the proxy only. EndlinkGuard's `allowed_proxy_ips`
must hold the address the backend sees the proxy's WebRTC media come from. That is not necessarily
the address in `backend.<name>.host`: ICE tries every interface the two hosts share and keeps the
first pair that answers, so with a VPN such as Tailscale or WireGuard on both machines the media can
arrive from the proxy's VPN address. List every address the proxy has on a network the backend can
reach, or close the extra paths.

### Keeping backends private

This is the one operational requirement Endlink cannot satisfy on its own. Offline mode is what
makes a session portable between servers, and it also means an unprotected backend will let anyone
in under any name. **Do not skip this.** There are two ways to close it, and either is sufficient on
its own.

#### Network isolation — works with vanilla BDS, nothing to install

The direct approach: make the backend's port unreachable from anywhere except the proxy. Over
RakNet, BDS listens on all interfaces and has no bind-address setting, so this is done at the network
layer rather than in `server.properties`.

**Vanilla BDS on NetherNet, on the same machine as the proxy.** Put `server-ip=127.0.0.1` in the server's
`server.properties`. It then accepts logins only from its own machine. BDS ignores this setting with
`transport=raknet`. Tested with BDS 1.26.71.

**Proxy and backends on the same machine.** Deny the backend ports at the firewall; loopback traffic
from the proxy is unaffected.

```bash
# backends on 19133, 19134 — reachable from this machine only
ufw deny 19133/udp
ufw deny 19134/udp
```

**Backends on separate machines.** Allow only the proxy's address.

```bash
# on each backend host
ufw allow from 10.0.0.5 to any port 19133 proto udp   # 10.0.0.5 = the proxy
ufw deny 19133/udp
```

Or with iptables, if you prefer:

```bash
iptables -A INPUT -p udp --dport 19133 -s 10.0.0.5 -j ACCEPT
iptables -A INPUT -p udp --dport 19133 -j DROP
```

**Docker.** Put the backends on an internal network with the proxy and simply do not publish their
ports — no `ports:` entry for the backend services. Nothing else is needed.

**Verify it.** From a machine that is not the proxy, add the backend's address directly in the
Minecraft client's server list. It must fail to connect. If it lets you in, the backend is open.

#### EndlinkGuard — verification without a firewall

Some deployments cannot close the port: shared hosting that will not run a firewall for you, or
backends on public addresses across providers. [EndlinkGuard](https://github.com/luibara2/endlinkguard)
closes the gap in software instead — it verifies every join against the proxy over an HMAC-signed
handshake and rejects the rest, so a direct connection to an exposed backend is refused.

It also restores operator permissions on join, which offline-mode backends otherwise lose; that is a
separate reason to run it even on backends you have already isolated. See
[Operator permissions on the backend](#operator-permissions-on-the-backend).

It runs as an Endstone plugin, so this route means running
[Endstone](https://github.com/EndstoneMC/endstone) rather than vanilla BDS on those backends.
Endstone is BDS with a plugin loader, so you keep full vanilla behaviour either way.

Set `backendVerification.sharedSecret` here and `shared_secret` in EndlinkGuard's `config.toml` to
the same value. Mismatch fails closed: proxied joins are rejected and both sides say so in the log.

Nothing stops you mixing the two — isolated vanilla BDS backends and guarded Endstone backends can
sit behind the same proxy.

### Operator permissions on the backend

Each backend keeps its own player data — inventory, position, scoreboards and the rest of the world-side
data — and a player finds it again on every return. **Operator permissions are the exception**, and it is worth knowing why
before you plan a network around it.

Backends run in offline mode, so they never receive the player's real XUID. BDS keys
`permissions.json` by XUID, so it has nothing to match a player against: an op'd player arriving
through the proxy is not op on the backend. This is not something Endlink can fix by forwarding the
XUID — an offline-mode backend does not accept one, and no amount of proxy-side work changes that.

**On vanilla BDS**, the practical consequence is that backend-side op does not work through the
proxy. Endlink's own `permissions.admins` still governs its commands (`/send`, `/alert`, `/glist`,
`/perm`), so proxy administration is unaffected. If your backends are survival or minigame worlds
where nobody needs op in play, this costs you nothing.

**On Endstone with [EndlinkGuard](https://github.com/luibara2/endlinkguard)**, permissions persist.
The plugin does not forward the XUID either — it cannot — but it re-applies the player's permissions
on each join, which produces the behaviour you expect. If your backends need op'd players, this is
the reason to run Endstone rather than vanilla BDS.

### Minecraft: Java backends

A backend can also be a **Java server**, reached through a [Geyser](https://geysermc.org) instance
that the proxy treats as an ordinary Bedrock backend. Bedrock players join Endlink as usual and can
be sent to it alongside the Bedrock ones. Install
[EndlinkGuard's `geyser/` build](https://github.com/luibara2/endlinkguard) into that Geyser's
`extensions/` folder — it does the same job there as the Endstone build does on a Bedrock backend,
and additionally carries the player's real IP through to the Java server.

Nothing in Endlink's config needs setting for this. There is one behaviour to know about:

**Moving to or from a Java backend reconnects the player instead of handing them over.** A Bedrock
client reads its block-id scheme from the StartGame it logs in with and cannot be told otherwise
while it is playing. Bedrock servers hash block ids from the block state; Geyser numbers them by
palette position. A seamless handoff across that boundary delivers chunks the client cannot decode —
the player would stand in an empty or scrambled world with nothing in any log to say why.

So Endlink learns each backend's scheme from its first StartGame, remembers it, and moves players
across that boundary by transferring them back to **its own address** and putting them where they
asked. The player never leaves the proxy: same listener, same identity check, same permissions, and
backends stay unreachable from outside. They see a loading screen. Switches between backends of the
same kind are seamless as before.

A Bedrock backend that sends whole chunks, such as **PowerNukkitX**, needs no reconnect. BDS and
Endstone have the client request terrain a sub-chunk at a time, and a client keeps that mode for its
whole session, while a whole-chunk server never answers those requests. So for a player who met a BDS
backend first, Endlink answers them itself: it takes each whole chunk apart, sends the client the
biome-only chunk a BDS server would, and serves the sub-chunks from what it kept, holding any request
that arrives before its chunk. Switches between BDS and PowerNukkitX are seamless both ways. Start the
proxy with `-Dproxy.noSubChunkBridge=true` to reach such backends by reconnect instead.

That transfer needs an address to send the client back to. By default the proxy uses whatever address
each player connected with, which is correct per player and needs no configuration; set
`publicAddress` when that is not good enough.

## Versions: run the latest, on both ends

**Keep clients and backends on the current Minecraft release.** That is the configuration Endlink is
built for, tested in, and the only one that is expected to work properly.

The translator chain that lets an older client onto a newer backend, or the reverse, exists because
backends lag a release by days or weeks after an update. It is useful for exactly that gap. Beyond
it, **the older-version chain is unstable and incomplete, and it is not going to be finished.**

That is a deliberate decision rather than a backlog item. Bedrock updates itself, there is no
supported way for an ordinary player to stay on an old version, so a version-locked player is not a
real audience to build for. Effort spent there buys nothing that keeping current does not.

Practically: after a Minecraft update, update the backends promptly. `backend.protocol=auto` reads
the version from each backend rather than trusting a pinned value, so the proxy follows them without
a config change — the pinned-value route is how version skew gets introduced by accident.

### Which client reaches which backend

| Client | Protocol | Backends it can join | Tested |
| --- | ---: | --- | --- |
| 1.26.70 | 2259 | 1.26.40 to 1.26.70 | Real client on BDS 1.26.70 and 1.26.45, and on a live network |
| 1.26.60 to 1.26.66 | 2225 | 1.26.40 to 1.26.66 | Real client on BDS 1.26.60 and 1.26.44, and on PowerNukkitX |
| 1.26.50 to 1.26.52 | 2193 | 1.26.40 to 1.26.52 | Real client on a live 1.26.44 backend |
| 1.26.45 | 2169 | 1.26.40 to 1.26.52 | Real client on a live 1.26.44 backend; the step up to 1.26.50 by automated tests |
| 1.26.40 to 1.26.44 | 2168 | 1.26.40 to 1.26.44 | Real client on a live network |

Clients older than 1.26.40 still have codecs here, but nobody tests them. A client older than its
backend is refused, except in the one step the table shows.

### 1.26.45 clients on 1.26.44 backends

Minecraft 1.26.45 is a hotfix
that renumbered the protocol from 2168 to 2169, while server software built against 1.26.44 stayed on
the old number. Clients update themselves; backends do not.

Endlink speaks both, so a 1.26.45 player reaches a 1.26.44 backend with nothing to configure. The
two protocols differ in exactly one field, a scoreboard removal, and the proxy converts it on the
way through. Leave `backend.protocol=auto` and it resolves the pair on its own.

This is a way across a short gap, not a reason to stay on 1.26.44 — move the backends up when their
server software does.

### 1.26.70 clients on older backends

Minecraft 1.26.70 renumbered the protocol to 2259. A 1.26.70 player reaches older backends with
nothing to configure. Leave `backend.protocol=auto` and the proxy resolves the pair itself.

**Known limit:** swapping to the offhand with a key is new in 1.26.70, so it does nothing on an older
backend.

### 1.26.60 clients on older backends

Minecraft 1.26.60 renumbered the protocol to 2225. Seven packets changed shape and eight are new.
Endlink speaks 2225, so a 1.26.60 player reaches a 1.26.51, 1.26.45, 1.26.44 or 1.26.40 backend with
nothing to configure. Leave `backend.protocol=auto` and it resolves the pair itself.

**Six blocks are translated.** 1.26.60 added properties to chorus plant and fire (connection faces),
both repeaters (`locked`), redstone wire (its four sides) and scaffolding (`bottom`). Endlink
renumbers them in the chunk data in both directions from a table diffed out of Mojang's block
metadata. Each added property takes its neutral value on the way up, so redstone wire from an older
backend draws as a dot rather than a line and fire burns on the floor. The blocks are visible and
solid, but not in the shapes a 1.26.60 server would give them.

**Only this direction.** There is no edge from older clients to a 1.26.60 backend. Clients update
themselves, so once the backends move to 1.26.60 every player is expected to be on it already.

### 1.26.50 clients on older backends

Minecraft 1.26.50 renumbered the protocol again, 2169 to 2193. Unlike the 1.26.45 hotfix above this
is a real format change — thirteen packets moved and two are new — so it is not a pair of numbers
for one wire format, and the proxy translates across it in earnest rather than passing packets
through.

Endlink speaks 2193, so a 1.26.50 or 1.26.51 player reaches a 1.26.45, 1.26.44 or 1.26.40 backend
with nothing to configure. Leave `backend.protocol=auto` and it resolves the pair itself.

**2192 was the preview's number, not the release's.** Mojang's dumps for Preview 26.50.27 and for
stable 1.26.50.5 differ in two files: a README and the protocol number. Everything written against
the preview was therefore correct except the one number that decides whether a player is let in at
all, and a proxy pinned to 2192 refuses every real 1.26.50 client with `LOGIN_FAILED_SERVER_OLD`.
If you are reading a codec, a changelog or a third-party table that says 1.26.50 is 2192, it was
written before the release shipped.

**Blocks are translated across this step, not just packets.** 1.26.50 added properties to 139 block
types — every stair gained a corner state, and every fence, glass pane, iron and copper bar and trip
wire gained four connection states. A block's network id is a hash of its state, so each of those
became a number the other side has never heard of, and a client with no block for an id draws air:
the first 1.26.50 player through an untranslated proxy saw no stairs, no fences, no panes and no bars
at all. Endlink renumbers them in the chunk data itself, in both directions, from a table diffed out
of Mojang's own per-version block metadata.

**Stair corner shapes are computed, not defaulted.** The corner state is derived from surrounding
stairs, so a backend that has no such state cannot send one, and leaving it empty renders every inner
and outer corner in the world as a straight stair facing the wrong way. Endlink works the shape out
from the stairs around each block, using the same rule Java Edition uses — which is the rule Mojang
says the new state exists for parity with. Stairs on a chunk's outer edge are left straight, because
the neighbouring chunk may not have arrived.

**Fence, pane and bar connections are computed too**, by the same rule and in the same place, and
with the whole of Java's rule: a fence connects to a fence of the same woodiness, a pane or bar to any
other pane or bar, and either also connects to a block whose face beside it is solid. That last
clause is what makes a glass pane set into a stone window frame connect to the frame, and it is
answered from a generated table of Java's own `connectsTo` and `attachsTo` run against every block
state — because these states exist for parity with Java, so Java's answers are the right ones.

Going the other way, a state the older version cannot express — an inner-corner stair, a fence
connected on two sides — arrives as the plain block, which is what that version drew for itself
before these were block states. Blocks 1.26.50 did not change keep their id untouched.

**The other direction is covered too.** Once the backends move to 1.26.50, a player who has not
updated would otherwise have no path through the version graph at all and be refused at the door.
1.26.45 clients can reach a 1.26.50 backend, with the same block table read the other way. This is
the one upgrade edge the proxy owns; every other one belongs to an addon.

## Configuration

Everything lives in one `config.properties`, generated with comments explaining each setting — the
file the jar writes is byte-for-byte the documented template, so the copy on a server is its own
documentation. `config.example.properties` here is that template.

The settings worth knowing before a first run:

| Setting | Why |
| --- | --- |
| `backends` / `backend.<name>.host` | The servers players can be sent to |
| `backendVerification.sharedSecret` | Only for backends running EndlinkGuard — must match its `shared_secret`. Leave unset when backends are isolated at the network layer instead |
| `permissions.admins` | Bedrock XUIDs, direct-frontend principals, or names allowed to run admin commands |
| `commands.enabled` | Set `false` to disable all proxy command injection and handling, including qualified `/proxy:*` forms; backend commands are forwarded unchanged |
| `backend.protocol` | Leave `auto` — it reads the version from the backend rather than trusting a pinned value |
| `backend.<name>.transport` | `raknet` (default), `nethernet` for backends that serve only NetherNet such as PowerNukkitX 3.0.6, or `auto`. See [NetherNet backends](#nethernet-backends) |
| `network.udp.*BufferBytes` | Kernel buffers for the shared listener and backend sockets. Endlink warns when the OS caps them; on Linux, raise `net.core.rmem_max` / `net.core.wmem_max` above the configured values to avoid RakNet retransmission stalls under bursts |
| `join.splitScreen` | Lets extra split screen players on one console join (default `true`). Each one is its own player with its own backend session, on the same backend as the first player, and follows them on a server switch. Backends need no split screen support |
| `nethernet.*` | Bedrock 1.26.60+ clients join over NetherNet (WebRTC), not RakNet. Endlink serves its signaling over HTTP(S) on TCP `listener.port` and its media on UDP `nethernet.icePort` (default `listener.port + 8`). Open both in the firewall besides UDP `listener.port`, and let TCP 443 refuse with a reset rather than drop silently, because the client waits for its HTTPS probe there and otherwise fails with "Terracotta". Keep `nethernet-identity.pem`: clients pin that operator key |
| `publicAddress` | Only for networks with a Java backend: the address players are sent back to when a move needs a reconnect. Empty uses the address each player connected with, which is usually right |
| `resourcePacks.dir` | Packs every client gets at login, as `.mcpack` files or unpacked folders |
| `resourcePacks.cacheBackendPacks` | Learns each backend's packs into `cache/packs` and serves them itself, so packs work after a switch without copying them into the directory above. The first player to switch to an unlearned backend waits for one download. A pack edited on a backend is noticed and re-learned even when its `manifest.json` version does not change |
| `crossBackendPalette` | Leave on if any backend has custom items or entities — it is what keeps them rendering after a switch. The proxy learns each backend's registry on the first visit and caches it in `cache/backend-palettes.nbt`; after an addon change, the first player there sees the old registry until they rejoin |

## Changing backends without a restart

Edit `config.properties`, then run `greload` on the console (or `/greload` in game as an
administrator). Backends are added, changed and removed live, together with everything that names
them: `hubBackend`, `join.*`, `failover.*`, `forcedHost.*`, `commands.*` and `permissions.*`.
Players stay connected. Someone on a removed backend stays there until they switch or leave.

If the file cannot be read or is invalid, nothing changes and the command says why. Settings of the
proxy itself (listener, NetherNet, security, switch timings, MOTD and so on) still need a restart,
and `greload` names any of them you changed.

## Maintenance mode

Close the network to everyone but a few players without touching a backend:

```
maintenance.enabled=true
maintenance.message=Season 5 is being prepared.
Please come back later!
maintenance.allow=YourGamertag
```

`maintenance on|off|status` does the same at runtime, from the console or in game (administrators
only). Turning it on also kicks everyone online who is not allowed. Administrators may join unless
`maintenance.allowAdmins=false`. The message is read as UTF-8, so colour codes and emoji work.

## Addons

Endlink loads addons from `plugins/*.jar` at startup. [EndlinkJava](https://github.com/luibara2/endlinkjava),
which lets Java Edition players join, is one. An addon implements
`org.endstone.proxy.plugin.EndlinkPlugin` and names it in an `endlink-plugin.properties` at the root
of its jar:

```
name=MyAddon
main=com.example.myaddon.MyAddonPlugin
```

- `onEnable(PluginContext)` runs before anything is bound. It is where an addon adds protocol edges
  (`addProtocolUpgrade`) or a loopback listener (`addTrustedListener`), and gets its data folder
  `plugins/<name>/`.
- `onProxyReady(PluginRuntime)` runs once the proxy is listening. A frontend that brings players in
  from outside Bedrock registers itself there through `runtime.frontends()` and opens sessions
  through the `FrontendAcceptor` it gets back (`org.endstone.proxy.frontend`).
- `onDisable()` runs on shutdown, in reverse order.
- `context.addLoginCheck(check)` (in `onEnable`) sees every login once Xbox Live has vouched for it,
  before the player is registered or reaches a backend, and can refuse it with a message:

```java
context.addLoginCheck(attempt -> attempt.name().equalsIgnoreCase("griefer")
        ? LoginDecision.deny("You are not welcome here")
        : LoginDecision.allow());
```

  `LoginAttempt` carries the gamertag, XUID, address, game version and whether the player came
  through a bridge. Checks run in addon order after maintenance mode; the first refusal wins. A
  check that throws is logged and skipped, so a broken addon never locks the network.

### Players, packets, events and commands (since 0.7.0)

Everything a network plugin needs, Velocity-style:

| In `onEnable(PluginContext)` | What it does |
|---|---|
| `addPacketListener(PacketListener)` | `serverbound(PacketEvent)` and `clientbound(PacketEvent)` see every packet of every player. Read it, change its fields or `event.cancel()` it. Serverbound packets are in the client's version, clientbound in the backend's, both before translation. Runs on the network thread: keep it fast, never block. Besides the decoded packet, `PacketEvent` carries `packetId()`, `protocolVersion()` and `rawPayload()` — the exact wire bytes including the header, copied on first access and valid only while the event is dispatched, so copy it again if you keep it past your callback. |
| `addPlayerListener(PlayerListener)` | `joined(player)`, `switched(player, from, to)` (switches, failover, internal transfers) and `left(player)`, in order, on one event thread. |
| `addCommand(PluginCommand)` | A proxy command with autocomplete, console support and the `/proxy:` prefix. `adminOnly` limits it to proxy administrators. A backend that has its own command of that name keeps it with `backend.<name>.passthroughCommands`. |
| `addJoinListener`, `addLoginCheck` | Login-time hooks, see above. |

| On `PluginRuntime` (from `onProxyReady`) | |
|---|---|
| `players()`, `player(name)` | Everyone online as `ProxyPlayer` handles. |
| `backends()` | Configured backend names. |
| `broadcast(message)` | Chat message to everyone in game. |
| `scheduler()` | The addon's own `ScheduledExecutorService`, shut down with the addon. |

A `ProxyPlayer` has `name()`, `xuid()`, `identity()`, `address()`, `backend()`, `isInGame()`,
`isSwitching()`, `isAdmin()`, `position()`, `rotation()`, and can be sent `sendMessage`,
`sendActionBar`, `sendTitle`, `clearTitle`, `playSound`, raw `sendPacket` (to the client) and
`sendPacketToBackend`, moved with `connect(backend)` or kicked with `disconnect(reason)`. Handles are
stable for the whole connection, so they work as map keys, and are safe to use from any thread.

```java
public final class Greeter implements EndlinkPlugin, PlayerListener {
    @Override
    public void onEnable(PluginContext context) {
        context.addPlayerListener(this);
        context.addCommand(new PluginCommand("lobbyall", "Send everyone to the hub", true,
                (source, args) -> source.sendMessage("Moving everyone...")));
    }

    @Override
    public void switched(ProxyPlayer player, String from, String to) {
        player.sendTitle("§a" + to, "§7from " + from, 5, 40, 10);
        player.playSound("random.orb", 1f, 1f);
    }
}
```

### Changing addons without a restart (since 0.7.0)

`addons list`, `addons load <file.jar>`, `addons unload <name>` and `addons reload <name>` work from the
console and in game (administrators only). Replace the jar in `plugins/`, run `addons reload <name>`,
and players stay connected. Endlink shuts the old version down (its `onDisable`, scheduler, listeners
and commands) before the new one starts. Since 0.8.0 this also works for addons that add protocol
translation or a player frontend, such as EndlinkJava; players who are connected through that addon are
disconnected when it reloads. A changed command shows
up in autocomplete when a player next joins or switches; it works at once. If an unloaded version is
still in memory five minutes later, the console says so.

A real example is an AFK mover addon: it watches input packets,
warns idle players with titles and sounds, moves them to an AFK backend and sends them back where
they came from.

Compile against the released `Endlink.jar` as a compile-only dependency and do not bundle it. The
Cloudburst packet and codec types the API exposes are supplied by the proxy at runtime. A broken
addon is logged and skipped; it never takes the proxy down.

The jar manifest carries `Endlink-Plugin-API-Version`. It only changes when the contract breaks.
Additions keep the number, so an addon built for API 2 keeps working on every release that says 2.

## Building

Needs a JDK 21+ in `JAVA_HOME`. From this directory:

```
gradle build
```

`dist/Endlink.jar` is the deployable artifact. `gradle test` runs the suite. Nothing else is needed —
the Bedrock codecs and the RakNet and NetherNet transports are vendored under `protocol/` and `network/`, so a fresh
clone builds on its own.

**On Windows, clone with long paths enabled.** The vendored codecs nest deeply enough to exceed the
260-character `MAX_PATH` limit, and git fails partway through with `Filename too long`:

```
git -c core.longpaths=true clone https://github.com/luibara2/endlink.git
```

Or enable it once for good: `git config --global core.longpaths true`.

## Related

| | |
| --- | --- |
| [EndlinkGuard](https://github.com/luibara2/endlinkguard) | Optional backend plugin. Verifies proxy joins and rejects direct ones — for backends you cannot close off at the network layer. Requires Endstone |
| [Endstone](https://github.com/EndstoneMC/endstone) | Optional backend server: Bedrock Dedicated Server with a plugin API. Needed only for plugins or for EndlinkGuard |
| [EndlinkJava](https://github.com/luibara2/endlinkjava) | **Beta.** Optional addon that lets Minecraft: Java Edition *players* join the Bedrock backends. It replaces ViaEndlink, which is archived |
| [Geyser](https://geysermc.org) | Not an addon: run one in front of a Java *server* to offer it as a backend. See [Minecraft: Java backends](#minecraft-java-backends) |

## Licence

Endlink is licensed under the **Apache License 2.0** — see `LICENSE`. Use it, fork it, ship it,
including commercially; keep the notice and state what you changed.

It builds on Apache-2.0 work and keeps their notices:

| | |
| --- | --- |
| [CloudburstMC Protocol](https://github.com/CloudburstMC/Protocol) | Apache 2.0 — the Bedrock codecs, via a fork carrying additional hand-written ones |
| [Netty](https://netty.io), [jose4j](https://bitbucket.org/b_c/jose4j) | Apache 2.0 |
| [Endstone](https://github.com/EndstoneMC/endstone) | Apache 2.0 — an optional backend server |

**No GPL code is used here, deliberately**, so that Endlink can stay permissively licensed. Bundling or
linking GPL-3.0 code here would place Endlink under GPL-3.0 too.

Endlink is not an official Minecraft product and is not approved by or associated with Mojang or
Microsoft. Not affiliated with GeyserMC.
