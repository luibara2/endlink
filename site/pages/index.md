# One network from several Bedrock servers

Endlink is a free proxy for Minecraft Bedrock servers, like Velocity but for Bedrock. Players join one address and move between your hub, survival and other servers without going back to the menu.
{: .lead }

[Set it up](../../docs/GETTING-STARTED.md) [Download](https://github.com/luibara2/endlink/releases) [Features](features.md)
{: .actions }

![A player moves from the hub to survival, to creative and back on one connection](../../docs/images/switch-servers.webp)

Three vanilla Bedrock Dedicated Servers 1.26.71 behind one Endlink proxy. The captions show the commands.
{: .caption }

## Works with vanilla servers

The servers behind the proxy can be plain Bedrock Dedicated Servers. They need no plugin, no mod and no patched files. [Endstone](https://github.com/EndstoneMC/endstone) and [PowerNukkitX](https://github.com/PowerNukkitX/PowerNukkitX) work too. See [which servers work](backends.md).

## A stopped server does not kick your players

If a server stops, Endlink moves its players to the hub. Here the survival server is shut down while the player stands in it.

![The survival server is stopped and the player is moved to the hub](../../docs/images/server-stops.webp)

## Java players can join too

With the [EndlinkJava](https://luibara2.github.io/endlinkjava/) addon, Minecraft Java Edition players join the same servers, like Geyser in reverse. The addon is a beta.

## How finished is it?

Endlink runs a live network with Endstone and PowerNukkitX servers, where players switch servers every day. It is still a young project, and some parts are less tested than others. The [feature list](features.md) says which.

## What you need

- Java 17 or newer for the proxy.
- One or more Bedrock servers that you run yourself, in offline mode and closed to everyone but the proxy.
