# Is there a Velocity for Bedrock?

Velocity and BungeeCord join several Java servers into one network. They speak the Java protocol, so they cannot sit in front of Bedrock servers. Endlink does the same job for Bedrock servers.
{: .lead }

## Which one do you need?

| Your servers | Your players | Use |
| --- | --- | --- |
| Java | Java | [Velocity](https://papermc.io/software/velocity) |
| Java | Java and Bedrock | Velocity with [Geyser](https://geysermc.org) |
| Bedrock | Bedrock | Endlink, or [WaterdogPE](https://github.com/WaterdogPE/WaterdogPE) |
| Bedrock | Bedrock and Java | Endlink with [EndlinkJava](https://luibara2.github.io/endlinkjava/), a beta |

## Endlink and WaterdogPE

Both are proxies for Bedrock servers, both are written in Java and both have a plugin API.

- **WaterdogPE** is the older project, made by the developers of the original Waterdog proxy. It has a public plugin page and its own list of supported server software. It is licensed under GPL-2.0.
- **Endlink** is newer. It is built and tested for vanilla Bedrock Dedicated Server, Endstone and PowerNukkitX. It is licensed under Apache-2.0.

What this page says about WaterdogPE comes from its readme on 28 December 2026. The two were not measured against each other, so try the one that fits your servers.

## What you may know from Velocity

| Velocity | Endlink |
| --- | --- |
| `/server <name>` | `/server <name>`, and `/hub` |
| `velocity.toml` | `config.properties`, written with comments on the first start |
| Forced hosts | Forced hosts |
| Player info forwarding | [EndlinkGuard](https://github.com/luibara2/endlinkguard) on Endstone servers, or a firewall |
| Plugins | [Addons](addons.md), which can be reloaded while players are online |

Start with the [setup guide](../../docs/GETTING-STARTED.md).
