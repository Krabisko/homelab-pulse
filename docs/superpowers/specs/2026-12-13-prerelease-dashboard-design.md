# 1.1.1-prerelease: customisable dashboard metrics, donuts, multiple homelabs

Branch `1.1.1-prerelease`, from `1.1.1-alpha` (`4aa6a49`). Two changes, built in this order: (1) metrics and donuts, (2) homelabs.

## Intent
The top of the dashboard should show what the owner cares about, in their order, and look good doing it. People with a second homelab on another network should be able to use one app for both, without people with one lab ever seeing that option.

## Goals
- Metric tiles at the top of the dashboard can be hidden, re-added and reordered.
- Holding a metric tile enters edit mode and shows the pencil button (the pencil still also appears after scrolling).
- CPU and Memory are donuts, with each machine drawn as its own coloured segment.
- Several homelabs in one app, each on its own network, with its own machines, title, wake relay and broadcast address.

## Non-goals
- New metrics beyond today's six (CPU, Memory, Hottest, Response, Download, Upload). The "Add metric" menu exists so more can be added later.
- Line graphs or sparklines (history data exists; later).
- Drag and drop (dropped in 1.1.0 for lag; arrows are used).
- Switching the active lab automatically by network.
- Checking, alerting or widget refresh for labs other than the active one.

## Anti-goals
- A single-lab user must see no mention of labs: the option lives under Settings → Advanced, off by default; the switcher appears only with the option on and two or more labs.
- No data loss on upgrade: every existing machine, token, history row and relay setting ends up in lab 1.

## Approaches considered (homelabs)
- A. One database, a `labs` table, machines carry `homelabId`. **Chosen.**
- B. One database file per lab: clean isolation but backups, history, widget and checker all have to follow the swap; fragile.
- C. Labs only filter the machine list: does not fit separate networks (relay and broadcast are per lab).

## Design: metrics and donuts
- `MetricId` enum: CPU, MEMORY, HOTTEST, RESPONSE, DOWNLOAD, UPLOAD. `AppSettings.metricOrder` (ids, in order) and `metricHidden` (set), stored in DataStore like other settings. Defaults: today's order, nothing hidden. Unknown or missing ids are ignored; ids not in the order list are appended.
- Tiles render in `metricOrder` minus hidden, two per row as today; CPU and Memory render as donut tiles (taller). A metric with no data (no machine reports it) is skipped, as today.
- Edit mode is the existing flag. Holding a metric tile turns it on. In edit mode each metric tile shows left/right arrows and a hide button; a row "Add metric" lists hidden metrics, tapping one re-adds it at the end.
- Donut, drawn with Compose `Canvas` (no dependency).
  - Memory: one arc per reporting machine, length = its used / total of all reporting machines, in the machine's colour; unused remainder is the track. Centre: percent used and "used / total GB".
  - CPU: the ring is split into one slot per reporting machine; each slot is filled to that machine's CPU %, in the machine's colour. Centre: the average %. (Per-machine CPU cannot be summed without core counts; this is my call.)
  - Machine colours come from the theme palette by machine order; a small legend (dot + name) sits under the donut.
- Pure functions for order/hide and for arc geometry, unit-tested.

## Design: homelabs
- New Room entity `Lab(id, name, wolBroadcast, wolPort, relayHost, relaySshUser, relaySshPort, relayNic, wakeMethod, tileServerId)`. `Server` gets `homelabId` (default 1). Room version 8 → 9 by a hand-written migration: create `labs`, insert lab 1 named from the old title, add `servers.homelabId` default 1.
- Those fields are copied once from the old DataStore settings into lab 1 at first start (flag `labsMigrated`), then read from the lab. Theme, lock, OLED, refresh interval, specs toggle, layout and metric settings stay global.
- `AppSettings` gains `multiLab: Boolean` (false) and `activeLabId: Long` (1).
- Everything that reads machines is scoped to the active lab: dashboard, `StatusChecker.checkAll`, `CheckWorker`, Quick Settings tile, Discover, settings pickers. Widgets keep their machine id and show the last known status for machines outside the active lab. Wake and suspend read relay settings from the machine's lab.
- UI: Settings → Advanced → "Multiple homelabs" switch. On: Settings gets a Homelabs list (add, rename, edit the relay/broadcast fields, delete). Delete asks, and removes that lab's machines, tokens and history; the last lab cannot be deleted. Off: the wake relay fields show as today and edit lab 1. The dashboard title is the active lab's name; a switch chip next to it shows only when `multiLab` and two or more labs.
- Turning `multiLab` off keeps the active lab and all data; it only hides the switcher and the list.
- Backup: file version 2 adds `labs`; version 1 files still import (all machines go to lab 1). Restore never changes `multiLab` or app lock.

## Testing
Unit tests: metric order/hide/add logic, donut arc math, lab scoping of the machine list, backup v1 and v2 parse, migration SQL against the exported v8 schema (Room `MigrationTestHelper` if available in unit tests, else a JVM SQLite check). Manual on the phone: edit mode by hold, donuts with two machines, enabling a second lab, switching, upgrade over the current install keeps all data.

## Left to the builder
Exact colours, spacing and donut thickness; wording of the Advanced switch; where "Add metric" sits visually.

## Calls I made (check these)
CPU donut uses per-machine slots (not a sum); memory segments scale to the combined total; labs delete their machines; widgets don't refresh other labs.
