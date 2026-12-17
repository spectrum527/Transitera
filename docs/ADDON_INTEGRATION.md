# Transitera (`trera`) 4.x Addon & Datapack Integration Guide

## 4.x energy and freight

All energy fields use FE. Recompile against the 4.x API. `FreightQuote.estimatedEnergyFe()` and `ShipmentResult.estimatedEnergyFe()` report electrical demand. `freightCostUc` and `chargedFreightUc` remain UC. `FreightTariff.oneWayUc` rounds the FE cost of one actual trip divided by 800, with a 1 UC minimum. Two 12,000 FE legs quote 30 UC. Cargo volume affects whether a trip fits. The carrier rejects an overloaded request and does not invent a tracking number. A successful dispatch pays station energy or battery credits once. These API calls do not withdraw bank funds.

Station and terminal metadata expose `storedFe` and `maxFe`. Smart Ports and Cargo Stations store 57,600 FE, enough for one 56,000 FE heavy flight. Four I/O upgrades raise their six-face input limit from 128 to 32,768 FE/t. Energy Transport Stations store 131,072 FE. Four I/O upgrades raise their input and output limits from 512 to 131,072 FE/t each. Use `UpgradeSummary.evaluate(itemCounts, stationType)` to include the correct base rates and capacity. A storage upgrade adds 40,000 FE. Terminal dispatch costs 400 FE separately. Battery credits for boats and drones are independent of FE rates.

> **Target audience**: Modpack authors, datapack creators, and third-party Minecraft mod developers integrating with **Transitera (`trera` 4.x)** across Forge 1.19.2 / 1.20.1 and NeoForge 1.21.1 / 26.1.2 / 26.2.

Transitera 4.x is built on a **zero-Mixin, zero-reflection, four-layer autonomous logistics architecture**:

- The two station types and the relay expose native FE inputs. The handheld terminal accepts FE from item chargers.
- **Layer 1 — Open Catalogs & Runtime Config (`com.transitera.trera.api.catalog`)**: `VehicleSpecRegistry`, `StationTypeRegistry`, `RfChipRegistry`, `LogisticsUpgradeRegistry`, `BatteryFuelRegistry`, and `LogisticsConfig`.
- **Layer 2 — Lifecycle Event Bus & Routing / Cost / Traffic Pipelines (`api.event`, `api.routing`)**: Two-phase `LogisticsEventBus`, composable `FreightCostPipeline`, `NavigableFluidRegistry`, `RoutePlannerRegistry` (including `AirspaceNoFlyZone`), and `TrafficPolicyRegistry`.
- **Layer 3 — Open Remote Communications, Network API & Cross-Ecosystem Bridges (`api.remote`, `api.network`, `compat/`)**: `RemoteStationTarget` / `RemoteStationRegistry`, `LogisticsNetworkApi` (for Computera peripherals, Monetera `LogisticsProvider`, and addon automation), `TreraTelemetryProvider` (HUD probes), and `TreraCommandRegistry` (`/trera`).

All layered catalog registries enforce the deterministic four-tier precedence hierarchy:

```text
built-in  <  Java SPI / API  <  Datapack (data/<ns>/trera/...)  <  Config (config/trera/general.json)
```

Running `/reload` or `/trera reload` resets reloadable datapack/config overlays, cleanly re-applies all discovered `TransiteraExtensionProvider` SPI implementations without duplicating event subscriptions, loads active datapacks, and re-applies `config/trera/general.json`.

---

### Offline migration from Legacy 3.9.9

Migrate a copy on the same Minecraft version and loader with the game closed. Keep the source world and old config. Convert each energy balance only once at four FE per old unit.

| Object | Forge source | NeoForge source | 4.x target |
| --- | --- | --- | --- |
| Smart Port, Cargo Station and Communication Base Station | `StoredEu` | `eu` | `fe`, long |
| Operation Terminal | `treraTerminalEu` | `treraTerminalEu` in custom data | `trera_fe` NBT on Forge or `trera:fe` component on NeoForge, long |

Preserve station identity, energy source priority, terminal bindings, battery counts and in-flight cargo. Leave each existing route, paid status, arrival time and UC quote intact. Do not submit existing shipments again. `StationStatusView` uses `-1L` when energy data is unavailable. `RemoteStationSnapshot` exposes nonnegative long values.

## 1. Zero-Code Datapack Integration (`data/<namespace>/trera/`)

Place JSON files under any mod or datapack namespace `data/<your_ns>/trera/<category>/*.json`. Every entry supports:

- `"requiredModId"` (optional): silently skips the file or entry when that mod ID is not loaded.
- `"layer"` (optional): defaults to `"datapack"`; Transitera's own presets use `"built_in"` so SPI providers can override defaults cleanly.
- `"disabled": true` or `"remove": true` (optional): disables an entry from lower precedence layers during reload.
- Both `camelCase` and `snake_case` field names, and either `{ "entries": [...] }`, `{ "<category>": [...] }`, or a single entry JSON object.

### 1.1 Supported Datapack Directories & Tags

| Path | Target Registry / Hook | Purpose |
| --- | --- | --- |
| `data/<ns>/trera/vehicles/*.json` | `VehicleSpecRegistry` | Tune built-in boat/drone slots, speeds, energy multipliers, or declare custom vehicles |
| `data/<ns>/trera/rf_chips/*.json` | `RfChipRegistry` | Add Tier IV+ / unlimited / energy-discounted RF or quantum chips |
| `data/<ns>/trera/upgrades/*.json` | `LogisticsUpgradeRegistry` | Register custom multi-role machine upgrades (I/O, FE buffer, speed, chunk loading) |
| `data/<ns>/trera/battery_fuels/*.json` | `BatteryFuelRegistry` | Add custom disposable battery fuels with custom battery credit equivalents |
| `data/<ns>/trera/navigable_fluids/*.json` | `NavigableFluidRegistry` | Register additional navigable fluid IDs or `#fluid_tags` for waterway boats |
| `data/trera/tags/{items,item}/single_use_batteries.json` | Station battery slot | Tag any item to be accepted as a 1-credit single-use battery |

### 1.2 Example Datapack Templates

#### Custom Tier IV / Unlimited RF Chip (`data/myaddon/trera/rf_chips/quantum_chip.json`)

```json
{
  "entries": [
    {
      "chipId": "myaddon:quantum_rf_chip",
      "itemId": "myaddon:quantum_rf_chip",
      "tierIndex": 4,
      "unlimitedRange": true,
      "energyCostMultiplier": 0.75,
      "crossDimension": true,
      "requiredModId": "myaddon"
    }
  ]
}
```

#### Custom Multi-Role Station Upgrade (`data/myaddon/trera/upgrades/logistics_core.json`)

```json
{
  "entries": [
    {
      "upgradeId": "myaddon:logistics_core_upgrade",
      "itemId": "myaddon:logistics_core_upgrade",
      "ioUpgrades": 2,
      "energyStorageBonusFe": 160000,
      "transferRateBonusPerTick": 16,
      "speedBonus": 0.15,
      "chunkLoaderRadius": 2,
      "chunkLoaderStandbyDrainFePerTick": 16,
      "maxStack": 4
    }
  ]
}
```

#### Tuning Built-In Vehicles (`data/mypack/trera/vehicles/balance.json`)

```json
{
  "entries": [
    {
      "vehicleId": "trera:heavy_drone",
      "itemId": "trera:heavy_transport_drone",
      "entityTypeId": "trera:cargo_drone",
      "stationTypeId": "trera:cargo_station",
      "cargoSlots": 45,
      "baseSpeed": 0.60,
      "energyMultiplier": 1.75,
      "airborne": true,
      "rideableWhenDocked": false
    }
  ]
}
```

---

## 2. Runtime Configuration (`config/trera/general.json`)

Generated automatically on first launch and reloaded live via `/reload` or `/trera reload`. All values are sanitized and clamped inside `LogisticsConfig`.

| Key | Default | Bounds | Description |
| --- | ---: | --- | --- |
| `energyCostMultiplier` | `1.0` | `0.0 .. 100.0` | Global dispatch energy multiplier |
| `speedMultiplier` | `1.0` | `0.1 .. 10.0` | Global vehicle cruise speed multiplier |
| `chunkLoaderStandbyFePerTick` | `8.0` | `0.0 .. 40000.0` | Standby FE/t drain for `trera:chunk_loading_upgrade` |
| `commBaseStandbyFePerTick` | `8.0` | `0.0 .. 40000.0` | Standby FE/t drain for Communication Base Stations |
| `terminalDispatchCostFe` | `400.0` | `0.0 .. 400000.0` | Operation Terminal FE cost per successful remote launch |
| `waterPathfindMaxNodes` | `64000` | `256 .. 1000000` | Maximum A* node expansions during water pathfinding |
| `defaultBoatOneWayFe` | `12000.0` | `0.0 .. 40000000.0` | Base one-way FE cost for Electric Smart Cargo Boats |
| `defaultBoatOneWayBatteries` | `2` | `0 .. 10000` | Base one-way single-use battery cost for boats |
| `droneBand1Fe` | `3200.0` | `0.0 .. 40000000.0` | Standard drone base FE cost (`<= 256` Manhattan blocks) |
| `droneBand2Fe` | `8000.0` | `0.0 .. 40000000.0` | Standard drone base FE cost (`257 .. 512` blocks) |
| `droneBand3Fe` | `28000.0` | `0.0 .. 40000000.0` | Standard drone base FE cost (`513 .. 1024` blocks) |
| `allowCustomFluidWaterways` | `true` | `boolean` | Enables custom fluids registered in `NavigableFluidRegistry` |
| `enableMoneteraBridge` | `true` | `boolean` | Enables automatic `trera:maritime_and_drone` registration with Monetera |

---

## 3. Java SPI Entry Point (`TransiteraExtensionProvider`)

Pure-Java 17 addons (zero Minecraft or loader imports required) implement `com.transitera.trera.api.TransiteraExtensionProvider` and declare their class in:

```text
META-INF/services/com.transitera.trera.api.TransiteraExtensionProvider
```

Providers execute during `FMLCommonSetupEvent` in ascending `priority()` order (default `100`) and are cleanly replayed on `/reload` / `/trera reload`. Use `context.subscribe(...)` for event listeners so subscriptions are automatically tracked and never duplicated on reload.

```java
package com.example.addon;

import com.transitera.trera.api.TransiteraExtensionContext;
import com.transitera.trera.api.TransiteraExtensionProvider;
import com.transitera.trera.api.catalog.BatteryFuelSpec;
import com.transitera.trera.api.catalog.RfChipSpec;
import com.transitera.trera.api.event.DispatchEvent;
import com.transitera.trera.api.routing.AirspaceNoFlyZone;
import com.transitera.trera.core.EnergyCost;

public final class ExampleLogisticsExtension implements TransiteraExtensionProvider {

    @Override
    public String providerId() {
        return "example:logistics_addon";
    }

    @Override
    public int priority() {
        return 100;
    }

    @Override
    public void register(TransiteraExtensionContext ctx) {
        // Layer 1: Register a Tier IV RF chip and a high-density disposable battery
        ctx.rfChips().register(RfChipSpec.builder("example:rf_chip_4", "example:rf_chip_4")
                .tierIndex(4)
                .maxRange(2048)
                .energyCostMultiplier(0.85)
                .build());
        ctx.batteryFuels().register(BatteryFuelSpec.forItem("example:lithium_cell", 2, 3000.0));

        // Layer 2: Register a navigable lava canal fluid and an airspace no-fly zone
        ctx.navigableFluids().registerFluid("minecraft:lava");
        ctx.routes().registerNoFlyZone(new AirspaceNoFlyZone(
                "example:reactor_exclusion",
                "minecraft:overworld",
                -32, -32, 32, 32,
                180
        ));

        // Layer 2: Modify freight costs dynamically
        ctx.costPipeline().register(
                "example:night_discount",
                100,
                (cost, costCtx) -> new EnergyCost(cost.feCost() * 0.9, cost.batteryCost())
        );

        // Layer 2: Subscribe to two-phase dispatch events (automatically cleaned up on /reload)
        ctx.subscribe(DispatchEvent.Pre.class, event -> {
            if (event.remoteTriggered() && event.originPos().y() < 0) {
                event.cancel("status.example.underground_launch_blocked");
            }
        });
    }
}
```

---

## 4. Layer 2: Lifecycle Events, Freight Cost, Routing & Traffic

### 4.1 Two-Phase Event Bus (`TransiteraApi.events()`)

| Event | Cancellable / Mutable | Fired When |
| --- | --- | --- |
| `DispatchEvent.Pre` | Cancellable; mutable `cost` & `speed` | Before payment debit & transit registration; cancelling returns `DispatchFailure.EVENT_CANCELLED` (or custom `failureOverride` / reason key) |
| `DispatchEvent.Post` | Read-only audit | Immediately after transit registration with `TransitRecord` + `PaymentPlan` |
| `TransitArrivalEvent` | Read-only audit | When a boat or drone reaches its target station |
| `CargoUnloadEvent` | Read-only audit | Each unload pass at destination, carrying exact `acceptedItemCount` and `remainingItemCount` |
| `ReturnDepartEvent.Pre` | Cancellable | Before an auto-return vehicle departs back to origin |
| `ReturnDepartEvent.Post` | Read-only audit | After return leg begins |
| `TransitCompleteEvent` | Read-only audit | When a transit finishes docking and leaves the active table |
| `TransitCancelEvent` | Read-only audit | When a transit is cancelled (`DESTROYED`, `STATION_BROKEN`, `COMMAND`, `API`) |

### 4.2 Custom Route Planners, Navigable Fluids & Traffic Policies

- **`FreightCostPipeline`** (`TransiteraApi.costPipeline()`): Ordered chain of `FreightCostModifier`s evaluated after base boat/drone calculations (and built-in config/RF chip multipliers).
- **`NavigableFluidRegistry`** (`TransiteraApi.navigableFluids()`): Register fluid IDs, `#fluid_tags`, or custom `NavigableFluidPolicy` predicates queried by `LevelWaterGrid` whenever `allowCustomFluidWaterways` is enabled.
- **`RoutePlannerRegistry`** (`TransiteraApi.routes()`): Register custom `RoutePlanner` implementations (evaluated in ascending priority order before built-in `WaterPathfinder` / `AirspaceRouter`) and `AirspaceNoFlyZone` clearance boxes.
- **`TrafficPolicyRegistry`** (`TransiteraApi.traffic()`): Register `TrafficPolicy` hooks that customize vehicle priority and collision-avoidance speed/offset decisions inside `TrafficController`.

---

## 5. Layer 3: Remote Stations, Network API & Cross-Ecosystem Bridges

### 5.1 Open Remote Stations (`RemoteStationTarget` & `RemoteStationRegistry`)

Communication Base Stations (`trera:comm_base_station`) automatically discover all 6 face-adjacent blocks via `TransiteraApi.remoteStations().resolve(dimensionId, pos, blockId, blockEntity)`:

1. Implement `com.transitera.trera.api.remote.RemoteStationTarget` directly on your `BlockEntity` (as Transitera's `AbstractLogisticsStationBlockEntity` does), **or**
2. Register a `RemoteStationAdapter` via `TransiteraApi.remoteStations().registerAdapter(...)` without modifying or subclassing third-party blocks.

Standard remote action IDs in `RemoteStationAction`: `trera:dispatch`, `trera:set_target`, `trera:toggle_auto_return`, `trera:toggle_priority`, `trera:open_ui`.

### 5.2 Autonomous Logistics Network API (`TransiteraApi.network()`)

Designed for **Computera (`cpera`)** peripherals, **Monetera (`mnera`)** commercial logistics, operator commands, and external automation mods. Every loaded dimension automatically binds a `LogisticsNetworkBackend` on server/level load and unbinds cleanly on unload/stop.

```java
LogisticsNetworkApi net = TransiteraApi.network();

// Query all stations in a dimension (including unloaded chunks!)
List<StationStatusView> overworldStations = net.listStations("minecraft:overworld");

// Find stations within 128 blocks of a hub
List<StationStatusView> nearby = net.findStationsWithinRadius(
        "minecraft:overworld", new BlockPos3i(100, 64, -40), 128);

// Inspect live transits & ETA ticks
List<TransitStatusView> inFlight = net.listAllActiveTransits();

// Quote freight without loading chunks
FreightQuoteResult quote = net.quoteFreight(
        "minecraft:overworld", originPos, targetPos, null, false);

// Programmatically dispatch a loaded station
NetworkDispatchOutcome outcome = net.dispatch(
        NetworkDispatchRequest.builder("minecraft:overworld", originPos)
                .targetPos(targetPos)
                .autoReturn(true)
                .ignoreRedstone(true)
                .remoteTriggered(true)
                .requesterId("cpera:dispatch_script")
                .build());
```

#### Drone station addresses

An explicit `NetworkDispatchRequest.targetPos` selects a station in the request's dimension. Leave it unset to use the saved address, including any selected rift destination. For loaded Cargo Stations, `StationStatusView.metadata` includes `trera:target_dimension` (empty for a local target) and `trera:signal_amplifiers` (0 to 4). Quotes for explicit coordinates are local.

A rift leg belongs to the landing world's engine from dispatch onward. Look up its UUID there, and in the original world after automatic return takes off. During ascent the drone entity is still in the departure world. The flight's waypoints contain two vertical segments separated by a discontinuity. The crossing occurs at tick 60 and landing at tick 96. The cost pipeline receives the third distance band and `trera:target_dimension` in the context metadata. The base cost is twice that band.

### 5.3 Unified HUD Telemetry (`TreraTelemetryProvider`)

Append extra tooltip lines to Transitera stations or Communication Base Stations across **Jade**, **WTHIT**, and **The One Probe** simultaneously with zero compile-time dependency on any HUD mod:

- On NeoForge: `com.transitera.trera.compat.TreraTelemetryProvider.Registry.registerBlockContributor(...)`
- On Forge (1.19.2 & 1.20.1): `com.transitera.trera.forge.compat.TreraTelemetryProvider.Registry.registerBlockContributor(...)`

The station probe reports its FE balance, number of effective I/O upgrades and shared input limit. At Energy Transport Stations the same limit also applies independently to output.

### 5.4 Administrative Commands & `TreraCommandRegistry`

Built-in `/trera` commands across all 5 targets:

- `/trera status` — Displays API version, active dimensions, station count, active transits, and loaded extensions.
- `/trera stations` — Lists all registered stations in the current dimension (loaded & unloaded).
- `/trera transits` — Lists active boat/drone transits in the current dimension with phase and remaining ETA ticks.
- `/trera reload` *(OP level 2)* — Reloads datapacks, SPI extensions, `config/trera/general.json`, and optional bridges.
- `/trera dispatch <x> <y> <z>` *(OP level 2)* — Triggers programmatic dispatch from the loaded station at `<x> <y> <z>`.

Addons can mount custom subcommands via `TreraCommandRegistry.registerSubcommand(root -> ...)`.

### 5.5 Cross-Ecosystem Soft Integrations (Strictly Isolated in `compat/`)

- **Monetera (`mnera 4.x`)**: Automatically registers `TreraMoneteraLogisticsProvider` (`providerId = "trera:maritime_and_drone"`, `priority = 50`) into `MoneteraApi.logistics()`, contributing unloaded-chunk station discovery, per-trip UC quotations based on FE, autonomous shipment dispatch, and village logistics pad blueprints (`trera:smart_port_dock` and `trera:cargo_drone_pad`). Toggleable via `enableMoneteraBridge` in `config/trera/general.json`.
- **Wikiera (`wikiera`)**: Ships built-in bilingual manuals under `assets/trera/era_wiki/` and registers `TreraRecipeProvider` via `META-INF/services/com.wikiera.core.api.EraRecipeProvider` exposing all 13 canonical recipes.
- **Computera (`cpera`)**: Accesses `TransiteraApi.network()` for read-only telemetry dashboards, ETA monitors, target routing, and automated dispatch scripts.
