# Endlink

[![Build](https://github.com/luibara2/endlink/actions/workflows/build.yml/badge.svg)](https://github.com/luibara2/endlink/actions/workflows/build.yml)
[![Release](https://img.shields.io/github/v/release/luibara2/endlink?include_prereleases&sort=semver)](https://github.com/luibara2/endlink/releases)
[![Licence](https://img.shields.io/github/license/luibara2/endlink)](LICENSE)
[![Minecraft](https://img.shields.io/badge/Minecraft%20Bedrock-1.26.70-brightgreen)](https://github.com/luibara2/endlink#versions-run-the-latest-on-both-ends)

A Velocity-style proxy for Minecraft: Bedrock. Players stay connected to the proxy while switching
between backend servers, keeping their session, identity and permissions; the proxy owns
authentication and forges offline logins to the backends.

**Backends run on vanilla Bedrock Dedicated Server.** No plugin, no mod, no patched server — Endlink
talks to BDS over the ordinary Bedrock protocol. [Endstone](https://github.com/EndstoneMC/endstone)
works too and adds a plugin API, but it is a choice, not a requirement. See
[Backends](#backends).

By analogy: BDS is vanilla, Endstone is Paper, and Endlink is Velocity.

```
java -jar Endlink.jar [config.properties]
```

On first start it writes a fully documented `config.properties` and creates a `plugins/` folder.

> ### Status: in production on one server, still young
>
> **Proven in real use:** Minecraft 1.26.40 through 1.26.51 clients against 1.26.40 through 1.26.45
> backends, including a 1.26.45 client and a 1.26.44 client on the same backend at once. Players
> join, play, and switch between backends keeping their session, identity and permissions. That has
> run a live server at around ten concurrent players.
>
> **New in v0.9.0: far less memory churn, and switches that wait for slow devices.** Chunk
> sections are searched for stairs, fences and repeaters without unpacking them, and packet traces
> are kept as bytes until a trace file is written, so the proxy creates much less short-lived memory
> and stops less often to clean it up. A client that is still answering during a backend switch now
> gets up to 24 seconds more instead of being pushed on after 8. A NetherNet player's real leave
> reason (closed, timed out, connection lost) is logged instead of always *disconnect.lost*. Backends
> can be added, changed and removed with a config reload. **Experimental:** split screen players can
> join through the proxy; this has not been tried on a real console yet.
>
> **In v0.8.0: Minecraft 1.26.70.** Endlink speaks protocol 2259 and translates down to older
> backends. Played with a real 1.26.70 client against vanilla BDS 1.26.70 and 1.26.45, and on a live
> network. See [1.26.70 clients on older backends](#12670-clients-on-older-backends).
>
> **In v0.6.0: one Endlink, with the addon API.** The direct-frontend API that ViaEndlink is
> built on is now part of every release instead of a separate development line, so addons can be
> written against the jar on the releases page. The plugin contract is versioned (`Endlink-Plugin-API-Version: 2`
> in the manifest) and addons built against 0.4.1 keep loading. See [Addons](#addons). Bedrock
> players are still matched by XUID in `permissions.admins`, so existing entries keep working;
> players who come in through an addon frontend are matched by their `direct-frontend:` principal.
> Everything from v0.5.5 to v0.5.7 is included.
>
> **In v0.5.7: NetherNet backends.** PowerNukkitX 3.0.6 dropped RakNet and serves NetherNet
> only, so Endlink could not reach it. `backend.<name>.transport=nethernet` now dials such a backend
> the way a 1.26.60 client does, and `auto` asks the backend which it serves. RakNet stays the
> default, so existing configs behave as before. The backend leg carries no Bedrock encryption over
> NetherNet; see [NetherNet backends](#nethernet-backends). Played on with a real 1.26.65 client
> against PowerNukkitX 3.0.6 and BDS 1.26.60: joins verified by EndlinkGuard, switches both ways
> between a NetherNet and a RakNet backend, `auto` on both, failover when the NetherNet backend dies,
> and join failover while it is down.
>
> **In v0.5.6: NetherNet, so 1.26.60 players can join again.** 1.26.60 clients stopped opening
> RakNet sessions to dedicated servers and failed with "Terracotta". Endlink now also accepts them
> over NetherNet (WebRTC): an HTTP(S) join on TCP `listener.port` and gameplay on UDP
> `listener.port + 8`, beside RakNet for older clients. Backends stay on RakNet. Tested with a real
> 1.26.60 client against a live 1.26.40 network.
>
> **In v0.5.5: Minecraft 1.26.60, played on.** 1.26.60 renumbered the protocol to 2225 and gave
> six blocks new properties: chorus plant, fire, both repeaters, redstone wire and scaffolding.
> Endlink speaks 2225 and translates down to 1.26.50 and older backends, renumbering those blocks so
> a 1.26.60 player does not see them as air. Tested with a real 1.26.60 client against vanilla BDS
> 1.26.60.6 and against 1.26.44 backends.
>
> **In v0.5.4: BDS to PowerNukkitX without the reconnect.** v0.5.3 reached a PowerNukkitX
> backend by sending the player round a reconnect. Endlink now answers the client's sub-chunk
> requests itself: it takes each whole chunk PowerNukkitX sends apart, gives the client the
> biome-only chunk a BDS server would, and serves the sub-chunks from what it kept, so switches
> between BDS or Endstone and PowerNukkitX are seamless both ways. Also fixed: log output was
> written on the network threads, so a console that could not keep up (MCSManager, with packet
> logging on) stalled the backend a player was on; it now goes through a background writer.
> Tested with a real 1.26.51 client against a PowerNukkitX 3.0.5 server behind an Endstone hub.
>
> **In v0.5.3: PowerNukkitX backends, played on.** A player who met a BDS or Endstone backend
> first and then switched to a PowerNukkitX one sat on *Building terrain* for good, or fell through
> an empty world. BDS has the client request terrain a sub-chunk at a time and the client keeps that
> mode for the session; PowerNukkitX sends whole chunks and never answers the requests. Endlink now
> learns which kind each backend is from its first chunk and reaches a whole-chunk backend by
> reconnect, the same way it already reaches a Java server through Geyser. Also fixed: translated
> chat from any backend arriving as raw keys (*%multiplayer.player.joined*), new players landing at
> a backend's y=32768 staging point after a switch, and a chunk occasionally lost at the end of one.
> Tested with a real 1.26.51 client against a PowerNukkitX 3.0.5 server behind an Endstone hub.
>
> **In v0.5.2: the protocol number 1.26.50 actually shipped with.** v0.5.1 was built against
> Preview 26.50.27, which asks for **2192**. The stable release renumbered to **2193** on the way
> out, so v0.5.1 refused every real 1.26.50 and 1.26.51 player at the door with *client protocol
> 2193, proxy speaks up to 2192*. Nothing else about 1.26.50 changed across the renumber — Mojang's
> own schema dump for the preview against the one for the release differs in two files, a README and
> that number — so everything below is as it was, under the number clients send. **Anyone running
> v0.5.1 should upgrade**; there is no configuration that works around it.
>
> **In v0.5.1: Minecraft 1.26.50 and 1.26.51, played on.** 1.26.50 renumbered the protocol
> again and this time the format really moved — thirteen packets changed shape and two are new — and
> it also added properties to 139 block types, which is the part that broke worlds rather than
> connections. A block's network id is a hash of its state, so every stair, fence, glass pane, iron
> and copper bar and trip wire became a number the other side had never heard of, and a client with
> no block for an id draws air: the first 1.26.50 player through an untranslated proxy saw none of
> them at all. Endlink renumbers them in the chunk data itself, and computes the states the older
> backend cannot send — a stair's corner shape, and which way a fence, pane or bar reaches out.
> Confirmed in play on a 1.26.51 client against a live 1.26.44 backend, and checked against a
> 1.26.45 client standing in the same place. See
> [1.26.50 clients on older backends](#12650-clients-on-older-backends).
>
> **In v0.5.0:** Minecraft 1.26.45, protocol 2169. Mojang renumbered the protocol in a hotfix
> for a single field, and server software has not followed — so a 1.26.45 client on a 1.26.44
> backend is the configuration to expect for as long as that lasts, and it needs no configuration
> here. Confirmed on a live server. See
> [1.26.45 clients on 1.26.44 backends](#12645-clients-on-12644-backends).
>
> **Also in v0.5.0, not confirmed in play:** a fix for a mount that stops taking input after a
> backend switch ([#1](https://github.com/luibara2/endlink/issues/1)). The cause was found by
> reading the relay and the fix is covered by tests, but nobody has ridden a horse across a switch
> to confirm it. If mounts still misbehave after a switch, that issue is where to say so.
>
> **Verified but not yet at scale (since v0.2.0):** the cross-backend item, entity and block
> registries, resource packs loaded from unpacked folders, and backend packs cached and served by the
> proxy. Confirmed by hand with a handful of players, not under a full server.
>
> **Deliberately unfinished:** the older-version translation chain (see
> [Versions](#versions-run-the-latest-on-both-ends)). Run the current Minecraft release on both ends.

## What it does

- **One connection, many servers.** Players switch backends without reconnecting, keeping their
  session, identity and permissions.
- **Vanilla BDS backends.** Nothing is installed on the backend. A stock Bedrock Dedicated Server
  with `online-mode=false`, reachable only by the proxy, is a complete backend. Player data —
  inventory, scoreboard, position — carries across a switch; operator permissions do not, because an
  offline-mode backend never sees a real XUID. See
  [Operator permissions on the backend](#operator-permissions-on-the-backend).
- **The proxy owns authentication.** Backends run in offline mode behind it, which is what lets one
  session move between servers. That makes it the deployment's job to keep them unreachable from
  outside — by network isolation, or by [EndlinkGuard](https://github.com/luibara2/endlinkguard) on
  an Endstone backend. See [Keeping backends private](#keeping-backends-private).
- **A version-translation layer** for the window where a backend lags a Minecraft release, through a
  registry of adjacent-version translators that chain across longer gaps. Read the note on versions
  below before relying on it.
- **Failover and forced hosts.** A dead backend moves players rather than dropping them; a hostname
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
  [ViaEndlink](https://github.com/luibara2/viaendlink) addon. Java clients join, chat and walk
  around; they cannot open a chest yet. Read its status notice before relying on it. Endlink itself
  does not need it and knows nothing about Java.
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
   [NetherNet backends](#nethernet-backends).

Pick the backend server for the features you want, not for Endlink's sake:

| Backend | When |
| --- | --- |
| **Vanilla BDS** | You want unmodified Minecraft behaviour and nothing to maintain. Fully supported. Requires network isolation, and operator permissions do not persist — see [Operator permissions on the backend](#operator-permissions-on-the-backend) |
| **[Endstone](https://github.com/EndstoneMC/endstone)** | You want a plugin API, operator permissions that survive a switch, or [EndlinkGuard](https://github.com/luibara2/endlinkguard)'s join verification for backends you cannot close off at the network layer |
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
version from its NetherNet status instead of a RakNet pong.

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

The direct approach: make the backend's port unreachable from anywhere except the proxy. BDS listens
on all interfaces and has no bind-address setting, so this is done at the network layer rather than
in `server.properties`.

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

Most player state survives a backend switch untouched — inventory, position, scoreboards and the
rest of the world-side data. **Operator permissions are the exception**, and it is worth knowing why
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

### 1.26.45 clients on 1.26.44 backends

This is the gap right now, and it is the one the rule above is about. Minecraft 1.26.45 is a hotfix
that renumbered the protocol from 2168 to 2169, while server software — Endstone included — is still
built against 1.26.44. Clients update themselves; backends do not.

Endlink speaks both, so a 1.26.45 player reaches a 1.26.44 backend with nothing to configure. The
two protocols differ in exactly one field, a scoreboard removal, and the proxy converts it on the
way through. Leave `backend.protocol=auto` and it resolves the pair on its own.

This is the supported short-term gap, not a reason to stay on 1.26.44 — move the backends up when
their server software does.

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

**Tested, but only partly played on.** The codec comes from CloudburstMC's, built against Mojang's
preview 26.50.27. The block translation was written after a 26.50.27 player reported the missing
stairs, and it is covered by tests down to the chunk payload — but a release client has not been
through every path of it. If something is wrong with a 1.26.50 join, that is where to look first.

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

Endlink loads addons from `plugins/*.jar` at startup. [ViaEndlink](https://github.com/luibara2/viaendlink),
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
and commands) before the new one starts. Addons that add protocol translation, a trusted listener or a
player frontend, such as ViaEndlink, are refused and still need a proxy restart. A changed command shows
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
| [ViaEndlink](https://github.com/luibara2/viaendlink) | **Beta.** Optional addon for Minecraft: Java Edition *players* joining Bedrock backends. Joining, chat and terrain work; containers do not — read its status notice first |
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

**No GPL code is used here, deliberately.** Anything built on GPL-3.0 libraries lives in a separate
addon rather than in this repository, so that Endlink itself can stay permissively licensed. Bundling
or linking such code here would place Endlink under GPL-3.0 too.
