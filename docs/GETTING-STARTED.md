# How to join several Bedrock servers into one network

This guide puts two vanilla Bedrock Dedicated Servers (BDS), a hub and a survival world, behind one address. Players join once and
move between them with `/server` and `/hub`, without going back to the menu.

It uses [Endlink](https://github.com/luibara2/endlink), a proxy for Bedrock servers. Players connect to the proxy, and the proxy
connects them to the servers behind it. The servers need no plugin or mod.

The steps were tested on Windows with BDS 1.26.71 and Endlink 0.9.0, with three servers and one Bedrock player. Everything runs on
one machine here.

![A player moves from the hub to survival, to creative and back on one connection](images/switch-servers.webp)

## 1. What you need

- Java 17 or newer, to run the proxy.
- [Bedrock Dedicated Server](https://www.minecraft.net/en-us/download/server/bedrock), unpacked into one folder for each server.
- `Endlink.jar` from the [releases](https://github.com/luibara2/endlink/releases).

## 2. Set up the servers

Every server needs its own port and its own range of UDP ports. Change these lines in each `server.properties`:

**Hub**

```properties
server-name=hub
level-name=hub
online-mode=false
allow-list=false
enable-lan-visibility=false
transport=nethernet
server-ip=127.0.0.1
server-port=19141
server-udp-ports=19600-19619
```

**Survival**

```properties
server-name=survival
level-name=survival
online-mode=false
allow-list=false
enable-lan-visibility=false
transport=nethernet
server-ip=127.0.0.1
server-port=19142
server-udp-ports=19620-19639
```

| Setting | Why |
| --- | --- |
| `online-mode=false` | The proxy checks the players and logs them in to the server itself. A server in online mode refuses that login |
| `server-ip=127.0.0.1` | The server accepts logins only from its own machine. **Without this, or a firewall, anyone who can reach the server gets in under any name** |
| `allow-list=false` | New servers have it on, and it refuses everyone who is not on the list |
| `transport=nethernet` | BDS 1.26.70 and newer answers only over NetherNet |
| `server-udp-ports` | At least one port per player. With a single port, the server drops a player as soon as another one joins |

Start both servers.

For servers older than 1.26.70, or on another machine, see [other setups](#other-setups).

## 3. Set up Endlink

Put `Endlink.jar` in its own folder and start it once:

```sh
java -jar Endlink.jar
```

It writes `config.properties`. Stop it again. In that file, remove the two `backend.default.` lines and
set these. Add the ones that are not there yet:

```properties
backends=hub,survival
backend.name=hub
hubBackend=hub
join.try=hub
failover.fallbacks=hub

backend.hub.host=127.0.0.1
backend.hub.port=19141
backend.hub.transport=nethernet
backend.hub.protocol=1.26.70

backend.survival.host=127.0.0.1
backend.survival.port=19142
backend.survival.transport=nethernet
backend.survival.protocol=1.26.70
```

The names in `backends` are yours to choose. They are what players type after `/server`. Use `1.26.70` for BDS 1.26.71 as well.

Start the proxy again. It is ready when it prints a line like this:

```text
Endlink 0.9.1 listening on 0.0.0.0:19132 ...
```

## 4. Open the ports for players

These are the proxy's ports. Open them in the firewall, and forward them if the machine is behind a router. Do not open the ports of
the servers.

| Port | For |
| --- | --- |
| UDP 19132 and TCP 19132 | Players |
| UDP 19140 | Players on 1.26.60 and newer |

Behind a router, also set `nethernet.advertisedAddresses` in `config.properties` to your public address.

## 5. Join and switch

Add your address with port 19132 in Minecraft and join. You land in the hub. Then type:

- `/server survival` to go to the survival server.
- `/hub` to go back.

The game shows a short loading screen while it changes worlds. In the test each switch took about two and a half seconds.

**Every server keeps its own inventory and position.** What you carry in survival does not come along to the hub. It is there again
when you go back.

## 6. When a server stops

If a server stops while players are on it, Endlink moves them to the hub instead of dropping them to the menu.

![The survival server is stopped and the player is moved to the hub](images/server-stops.webp)

## Other setups

**BDS 1.26.66 and older.** These can use RakNet. Set `transport=raknet` in `server.properties`, or leave it out on 1.26.44 and older,
which have no such setting. Leave out `server-udp-ports`, and leave out the `transport` and `protocol` lines in Endlink's config. The
proxy finds the version itself. `server-ip` does nothing with RakNet, so close the servers' ports with a firewall.

**Servers on other machines.** Leave out `server-ip`, put the server's address in `backend.<name>.host`, and allow only the proxy's
address in the server's firewall. See [keeping backends private](../README.md#keeping-backends-private).

**Endstone or PowerNukkitX.** Both work as servers behind the proxy. See [backends](../README.md#backends).

**Java Edition players.** The [EndlinkJava](https://luibara2.github.io/endlinkjava/) addon lets them join the same servers. It is a
beta.

## Common errors

| What you see | What to do |
| --- | --- |
| `Unable to connect to backend server` | The server is not running, or its port or `transport` in Endlink's config is wrong |
| `did not accept the proxy's offline backend login` in the log | Set `online-mode=false` on that server and restart it |
| The first player is dropped when a second one joins, with `Got STUN Binding error response, code=401` in the log | Set the `server-udp-ports` range, see [step 2](#2-set-up-the-servers) |
| `sent StartGame for ... without consuming backend verification` in the log | Normal without [EndlinkGuard](https://github.com/luibara2/endlinkguard). Make sure the servers are closed to everyone but the proxy |
| The proxy or a server cannot open port 19132 | Something else uses it. Check `server-port` and `enable-lan-visibility` in [step 2](#2-set-up-the-servers) |

Still stuck? Ask in the [discussions](https://github.com/luibara2/endlink/discussions).
