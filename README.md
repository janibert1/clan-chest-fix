# ClanChestFix

A small Paper plugin for [Horizons SMP](https://github.com/janibert1) that patches an item-duplication exploit in shared "Clan Chests" provided by the **Clans** plugin.

## Background

The Clans plugin gives each clan a shared "Clan Chest" that any member can open. When two or more players open the same clan chest at the same time, Clans hands each viewer their own separate `Inventory` object instead of one shared instance. Because each of those objects gets saved independently when its viewer closes it, a player can duplicate items by having a second viewer close their (stale) copy of the inventory after the first viewer already made changes — a classic "shared chest" dupe window.

ClanChestFix closes that window by intercepting chest opens before Clans (or anyone else) can act on them, and forcing every concurrent viewer of a given clan chest onto the exact same `Inventory` instance.

## What it does

- **Deduplication fix**: Listens for `InventoryOpenEvent` at `LOWEST` priority. For any inventory whose title ends in `" Clan Chest"`, it tracks the first-opened `Inventory` object per chest title. If a second player tries to open the same clan chest while it's already open, their open is cancelled and they are transparently redirected (one tick later) into the already-open, shared `Inventory` instance instead of getting a fresh copy. This guarantees all concurrent viewers see and edit the exact same inventory object, eliminating the dupe window.
- **Cleanup**: On `InventoryCloseEvent` (at `MONITOR` priority, i.e. after Clans has run), it checks whether any other online player still has that chest title open. If nobody else is viewing it, the shared-instance reference is dropped so the next open starts fresh.
- **Solo-clan lockout**: Clan chests require at least 2 clan members (leader + co-leaders + members, read from Clans' own `clans.yml`). If a clan currently has only 1 member, opening its chest is cancelled with a message: *"The clan chest requires at least 2 clan members."*
- **Membership cache**: To avoid disk I/O on every chest open, clan membership counts are read from the Clans plugin's `clans.yml` and cached in memory. The cache is populated asynchronously on plugin enable and refreshed asynchronously every 60 seconds, so it picks up membership changes (joins/leaves/promotions) with up to a 1-minute delay.

## Requirements

- Paper (or a Paper fork) **26.1.2** or compatible, running Java 21+.
- The **Clans** plugin installed and enabled (ClanChestFix reads its `clans.yml` at runtime via `Bukkit.getPluginManager().getPlugin("Clans")`; if Clans isn't present, the membership cache stays empty and the solo-clan check is effectively skipped, but the shared-inventory fix still applies to anything titled `"... Clan Chest"`).

Note: this dependency is only checked at runtime, not declared as a `depend`/`softdepend` in `plugin.yml`, so load order relative to Clans isn't currently enforced by Paper — if you see membership-count issues right after server start, it's most likely nothing loaded `clans.yml` yet and the next 60s refresh will pick it up.

## Building

Requires Maven and JDK 21.

```
mvn package
```

The built jar will be at `target/clan-chest-fix-1.0.0.jar`.

## Installing

1. Build the jar (see above), or grab it from a release/CI artifact if available.
2. Drop `clan-chest-fix-1.0.0.jar` into your server's `plugins/` folder.
3. Make sure the **Clans** plugin is also installed.
4. Restart or reload the server.

There is no configuration file — the plugin has no tunable settings, no commands, and requests no permissions.

## Notes

This is a targeted, single-purpose fix for one specific exploit pattern observed on Horizons SMP. It does not attempt to replace or modify any other Clans functionality.
