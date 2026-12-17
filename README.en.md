<h1><img src="assets/brand/icon.png" width="56" height="56" align="absmiddle" alt=""> Transitera (物流纪元)</h1>

[简体中文](README.md) · **English**

![Transitera (物流纪元) project cover](assets/brand/cover.jpg)

> `main` tracks 4.x. `Legacy` retains 3.9.9. Keep the original world and upgrade a copy on the same Minecraft and loader versions. Machinera 4.0.0 [backs up and migrates the copy](https://github.com/spectrum527/Machinera/blob/v4.0.0/tools/migration/README.md) on first opening a 3.2.5 or 3.9.9 world. A 4.x world cannot be downgraded.

Transitera (`trera`) is a logistics addon for [Machinera](https://github.com/spectrum527/Machinera). It adds autonomous electric cargo boats and transport drones that keep moving through unloaded chunks, along with a Communication Base Station and Operation Terminal for remote station control.

## Gallery

Click an image to view it at full size.

<table>
  <tr>
    <td align="center">
      <a href="docs/gallery/01-machine-wall.png"><img src="docs/gallery/01-machine-wall.png" alt="Machine wall" width="260"></a><br>
      Machine wall
    </td>
    <td align="center">
      <a href="docs/gallery/en/02-gui-smart-port.png"><img src="docs/gallery/en/02-gui-smart-port.png" alt="Smart Port" width="260"></a><br>
      Smart Port
    </td>
    <td align="center">
      <a href="docs/gallery/en/03-gui-cargo-station.png"><img src="docs/gallery/en/03-gui-cargo-station.png" alt="Cargo Station" width="260"></a><br>
      Cargo Station
    </td>
  </tr>
</table>

## Download and install

Transitera 4.x requires Machinera `[4.0.0,5.0.0)` for the same Minecraft version and loader. Install matching builds on the client and server.

### Legacy · 3.9.9 archive

The release notes, checksums and files below are for `Legacy` only. Use matching 4.x builds on the main branch.

[v3.9.9 release notes](https://github.com/spectrum527/Transitera/releases/tag/v3.9.9) · [SHA-256 checksums](https://github.com/spectrum527/Transitera/releases/download/v3.9.9/SHA256SUMS.txt)

| Minecraft | Loader | Java | Legacy 3.9.9 |
| --- | --- | ---: | --- |
| 1.19.2 | Forge 43.5.0 | 17 | [Forge 1.19.2 JAR](https://github.com/spectrum527/Transitera/releases/download/v3.9.9/trera-forge-1.19.2-3.9.9.jar) |
| 1.20.1 | Forge 47.4.28 | 17 | [Forge 1.20.1 JAR](https://github.com/spectrum527/Transitera/releases/download/v3.9.9/trera-forge-1.20.1-3.9.9.jar) |
| 1.21.1 | NeoForge 21.1.265 | 21 | [NeoForge 1.21.1 JAR](https://github.com/spectrum527/Transitera/releases/download/v3.9.9/trera-neoforge-1.21.1-3.9.9.jar) |
| 26.1.2 | NeoForge 26.1.2.128 | 25 | [NeoForge 26.1.2 JAR](https://github.com/spectrum527/Transitera/releases/download/v3.9.9/trera-neoforge-26.1.2-3.9.9.jar) |
| 26.2 | NeoForge 26.2.0.95 | 25 | [NeoForge 26.2 JAR](https://github.com/spectrum527/Transitera/releases/download/v3.9.9/trera-neoforge-26.2-3.9.9.jar) |

## Getting started

The mod has two transport systems plus remote scheduling: water routes using the Smart Port and Electric Smart Cargo Boat, air routes using the Cargo Station and transport drones, and remote control using the Communication Base Station and Operation Terminal. Drones can also carry batteries between Energy Transport Stations. You can check crafting recipes in JEI/EMI or in [docs/DESIGN.md](docs/DESIGN.md).

### Station inventory and power

Each Smart Port and Cargo Station has 54 internal cargo slots split into two 27-slot zones so incoming cargo does not get loaded right back onto outgoing vehicles.

The left half is Outbound (27 slots). Hoppers, pipes, and Machinera Pulling Upgrades insert items here, and departing boats or drones load from here before pulling extra cargo from adjacent containers. A vanilla redstone comparator reads only the Outbound slots, so you can wire a simple circuit to launch when stock arrives or when the buffer fills up.

The right half is Storage (27 slots). Arriving vehicles unload into adjacent containers first and leave any overflow here. Hoppers, pipes, and Machinera Ejector Upgrades extract only from Storage. To relay or send back received items, click the Swap button (`<->`) between the two grids to trade all 27 Outbound slots with all 27 Storage slots at once.

Stations accept power in two ways, and a toggle in the top bar switches between FE First and Bat First. If the preferred source does not cover the full trip cost, the station falls back to the other source without splitting the cost between them.

- Smart Ports and Cargo Stations each store 57,600 FE. All six sides share an input limit of 128 FE/t. Each I/O Upgrade multiplies the limit by four, up to 32,768 FE/t with four upgrades. Each Energy Storage Upgrade adds 40,000 FE.
- The battery slot on the right accepts only Machinera Single-Use Batteries (`mhera:single_use_battery`).

### Waterway routes: Smart Port and cargo boat

Boats work well for bulk hauling across open water or dug canals. Each Electric Smart Cargo Boat (`trera:electric_cargo_boat`) has a 54-slot hold, the same size as a double chest.

1. Place a Smart Port (`trera:smart_port`) at each water edge with its front facing the water (rotate it with a Machinera wrench if needed). Make sure a continuous path of water connects the two ports; even a 1-block canal works.
2. Right-click the starting Smart Port with an Electric Smart Cargo Boat item, or place the boat on the water right next to the port to dock it. While the boat is docked, sneak-right-click to open its cargo hold or right-click to sit inside.
3. Open the port GUI to name the station, pick a target port in the same dimension with `<` and `>` (or enter X, Y, Z coordinates manually and click Set), toggle auto-return if needed, and supply FE or single-use batteries.
4. Put cargo into Outbound (or place chests next to the port), then click Launch in the GUI or power the port with redstone.

A one-way trip costs 12,000 FE or 2 single-use batteries. Turning on auto-return doubles the departure cost to 24,000 FE or 4 batteries, and the boat returns on its own after unloading. To ride along, sit in the boat before redstone launches it. You cannot board a boat once it is underway. On waterways 3 blocks wide or more, boats keep to the right, and in narrow canals they yield to avoid deadlocks.

### Airway routes: Cargo Station and drones

Drones fly straight over terrain and can run several routes at once. Each Cargo Station (`trera:cargo_station`) has 6 landing bays on top.

1. Place a Cargo Station at each end with open air above it for vertical takeoff and landing. Open the GUI and install an RF Chip in the chip slot; the station will not launch without one.
2. Put one or more Transport Drones (`trera:transport_drone`) or Heavy Transport Drones (`trera:heavy_transport_drone`) into the 6 bay slots in the GUI. Parked drones render on top of the block.
3. Select a Cargo Station within RF range or use a Dimension Rift Upgrade to select one in another dimension, supply FE or single-use batteries, load items into Outbound, and click Launch or apply a redstone signal. The station checks for a free bay at the destination and reserves it on takeoff. If all 6 target bays are full, the drone will not take off.

The base cost of a local flight depends on the Manhattan distance (`|dx| + |dy| + |dz|`) between stations. Heavy drones carry three times as much cargo at twice the energy cost.

| RF Chip | Max range | Transport Drone (12 slots, 16 blocks/s) | Heavy Transport Drone (36 slots, 10 blocks/s) |
| --- | ---: | --- | --- |
| RF Chip I (`rf_chip_1`) | 256 blocks | 3,200 FE or 1 battery | 6,400 FE or 2 batteries |
| RF Chip II (`rf_chip_2`) | 512 blocks | 8,000 FE or 2 batteries | 16,000 FE or 4 batteries |
| RF Chip III (`rf_chip_3`) | 1,024 blocks | 28,000 FE or 5 batteries | 56,000 FE or 10 batteries |

Install a **Dimension Rift Upgrade** (`trera:dimension_rift_upgrade`) and an RF Chip at the departing station. Use the arrows to select a station marked with a dimension name. Typed coordinates stay local. The drone crosses after 3 seconds and lands on its reserved pad, regardless of distance. Each leg costs 56,000 FE or 10 single-use batteries, doubled for heavy drones. A station paying for a heavy crossing in FE needs at least two Energy Storage Upgrades. Receiving cargo and sending the drone back automatically require no additional upgrade or chip.

Stack up to four **Signal Amplifier Upgrades** (`trera:signal_amplifier_upgrade`) in one slot. Each doubles local RF range and adds 25% of the base dispatch cost. Four give 16× range at twice the cost. Beyond 1,024 blocks, every additional 1,024 blocks or part thereof adds 14,000 FE or 3 batteries to the standard base cost. Battery counts round up. Automatic returns and rift flights incur no amplifier surcharge.

With auto-return turned on for a drone route, the origin station pays for the outbound flight and the destination station pays for the return trip after unloading. If the destination lacks energy or the origin has no free bay, the drone stays parked at the destination and retries once power and a bay open up. Opposing flights and overlapping routes cruise at separate altitudes, and drones change height if two paths come close.

### Energy Transport Station

Place an Energy Transport Station (`trera:energy_station`) at each end of the route. Use the gear button to set the energy direction for each face. The station holds 131,072 FE. Cable input and battery discharge share a 512 FE/t input limit. Cable output and battery charging share a separate 512 FE/t output limit.

Each I/O Upgrade quadruples both limits. With four upgrades the station transfers up to 131,072 FE/t each way, matching an Ultra High Voltage Cable. Additional upgrades have no effect. Individual batteries retain their own charge and discharge rates.

- Install an RF Chip and a drone and select another Energy Transport Station. The 30 left slots charge outgoing batteries. The 30 right slots discharge delivered batteries into the station. Each socket holds one battery. The counters show full or depleted batteries out of the number installed. Single-Use Batteries have a separate fuel slot.
- Redstone sends full batteries only. If none are full, the drone stays docked and no fare is charged. Manual dispatch accepts any charge level. Swap the banks and dispatch manually to return spent batteries.
- Flight costs, landing bays and upgrades follow the Cargo Station rules. Auto-return brings back the drone alone. The destination pays for the return flight and can draw power from the batteries it just received.

### Remote Control: Communication Base Station & Operation Terminal

To inspect stations, change targets, or launch vehicles from anywhere in the same dimension, place a **Communication Base Station** beside your stations and carry an **Operation Terminal** (target chunks must be loaded and the base station must stay powered).

1. Place a Communication Base Station (`trera:comm_base_station`) beside up to six stations. It stores 16,000 FE, accepts 128 FE/t across all sides, and drains 8 FE/t while online. Right-click with an empty hand to inspect its balance and connected stations.
2. Use an Operation Terminal (`trera:operation_terminal`) on a relay to bind it. Sneak and right-click to unbind. Each terminal stores 40,000 FE, accepts 128 FE/t from FE chargers, and can bind up to 256 base stations.
3. **Open the selection screen**: Right-click air or another block with the terminal, or press the hotkey (default **`G`**, which also finds a terminal in your inventory or a Curios `charm`/`belt` slot). The screen shows a flat, deduplicated, online-first list of bound stations in your current dimension with unlimited range, live search, manual refresh, status LEDs, and per-row unbind controls.
4. **Remote read-only scheduling and energy cost**: Click **Connect** on an online station to open its GUI remotely, complete with a **Remote Read-Only** indicator and a **Back** button in the header. To avoid wireless item teleportation, all machine slots are strictly **read-only**, while renaming, target selection, auto-return, energy priority, Outbound/Storage Swap (`<->`), and **Launch** remain usable.
   - **Energy rule**: Browsing, viewing, and changing settings cost **0 FE** (even at `0 FE`, you can still inspect and configure stations). Only a **successful remote launch** deducts **400 FE** from the terminal (failed launches cost nothing, and Creative mode bypasses the cost).
   - **Live disconnect guard**: If you change dimensions, the chunk unloads, the base station loses power or breaks, the station is removed or no longer adjacent, or the bound terminal leaves your inventory/Curios, the remote GUI closes immediately with a status message.

### Unloaded chunks and mod integrations

Once a boat or drone leaves loaded chunks, the server continues moving it in the background without loading intermediate chunks. Vehicles reappear as normal entities when they enter loaded chunks, and active trips survive world restarts.

To keep stations dispatching, unloading, and reachable via a Communication Base Station while no player is nearby, place a Chunk Loading Upgrade (`trera:chunk_loading_upgrade`) in the upgrade slots at the start and end stations. It drains 8 FE/t to keep a 3x3 chunk area around the station loaded, and releases the chunks right away if power runs out or you remove the upgrade.

Stations exchange cargo with nearby chests, barrels, shulker boxes and Machinera storage boxes. Four slots accept I/O, Energy Storage, Overclocker, Ejector, Pulling and Redstone Inverter upgrades.

Runtime configuration & commands:
- **`config/trera/general.json`** & **datapacks** (`data/<ns>/trera/{vehicles,rf_chips,upgrades,battery_fuels,navigable_fluids}/*.json`): tune global energy/speed multipliers, standby drains, pathfinder limits, custom RF chips, vehicles, upgrades, and navigable fluids; reload live with `/reload` or `/trera reload`.
- **Commands**: `/trera status`, `/trera stations`, `/trera transits`, `/trera reload` (OP), and `/trera dispatch <x> <y> <z>` (OP), plus the `TreraCommandRegistry` extension point.

Optional integrations (no hard dependencies, strictly isolated in `compat/`):
- With Monetera 4.x, each trip costs 1 UC per 800 FE, rounded half up with a minimum of 1 UC. A 12,000 FE boat trip quotes 15 UC for either 1 or 640 items if they fit. The station pays in FE or batteries. The interface does not debit a bank account.
- **Wikiera (`wikiera`)**: Ships built-in bilingual `assets/trera/era_wiki/` documentation plus an `EraRecipeProvider` SPI exposing all 11 crafting recipes.
- **Computera (`cpera`)**: Exposes `TransiteraApi.network()` for dimension-wide station telemetry, active transit ETA tracking, target routing, and programmatic dispatching.
- The One Probe, Jade and WTHIT can show stored FE, input limits, online status and linked stations. Addons can expose additional details through `TreraTelemetryProvider`.
- **Curios**: Equip the Operation Terminal in `charm` or `belt` slots and open it anytime with **`G`**.
- **JEI and EMI**: Full recipe lookup plus built-in info pages for the Communication Base Station and Operation Terminal.

## Advancements

Obtain a Transitera machine, vehicle or component to reveal 14 advancements. Boat and drone departures count when you dispatch them successfully. Use an Operation Terminal to launch a drone to another dimension to earn “Remote Dispatch” and “Special Delivery” together. Redstone launches do not count toward personal progress.

## Build from source

### Requirements

- JDK matching your target version: Java 17 for Forge 1.19.2 and Forge 1.20.1, Java 21 for core tests and NeoForge 1.21.1, and Java 25 for NeoForge 26.1.2 and 26.2.
- Python 3, which the build invokes via `src/datagen/generate_resources.py` to generate block models, recipes, and loot tables.

### Add the Machinera dependency JARs

Build Machinera 4.1.0 first and place the following five JARs in `.mhera-deps/`. Set `-Pmnera_common_jar=../Monetera/src/common/build/libs/common-4.1.0.jar` to select the Monetera 4.x API explicitly.

```text
.mhera-deps/
├── mhera-forge-1.19.2-4.1.0.jar
├── mhera-forge-1.20.1-4.1.0.jar
├── mhera-neoforge-1.21.1-4.1.0.jar
├── mhera-neoforge-26.1.2-4.1.0.jar
└── mhera-neoforge-26.2-4.1.0.jar
```

The unified root Gradle 9.2.1 build checks the NeoForge dependency JARs during configuration; keep all five `mhera` JARs in `.mhera-deps/` to build every target from the root wrapper.

### Run the build

Run Gradle from the repository root (on Windows, replace `./gradlew` with `gradlew.bat`).

```sh
# Core unit tests + all five release JARs (including SRG-reobfuscated Forge 1.19.2 & 1.20.1)
./gradlew check build

# Single target examples
./gradlew :forge:1.20.1:reobfJar
./gradlew :neoforge:1.21.1:jar

# Static & bytecode audit across all five production JARs
python3 src/qa/audit_jars.py
```

### Find the built JARs

Copy the finished JAR for your version from its `build/libs/` folder into `mods/`.

- `src/forge/1.19.2/build/libs/trera-forge-1.19.2-4.1.0.jar`
- `src/forge/1.20.1/build/libs/trera-forge-1.20.1-4.1.0.jar`
- `src/neoforge/1.21.1/build/libs/trera-neoforge-1.21.1-4.1.0.jar`
- `src/neoforge/26.1.2/build/libs/trera-neoforge-26.1.2-4.1.0.jar`
- `src/neoforge/26.2/build/libs/trera-neoforge-26.2-4.1.0.jar`

For technical details and addon APIs, see [docs/ADDON_INTEGRATION.md](docs/ADDON_INTEGRATION.md), [docs/DESIGN.md](docs/DESIGN.md), [docs/GUI_LAYOUT.md](docs/GUI_LAYOUT.md), and [docs/DRONE_MODEL_UV.md](docs/DRONE_MODEL_UV.md).

## License

Source code is licensed under [LGPL-3.0-only](LICENSE) (see companion text in [COPYING](COPYING)). Original authored artwork and textures are licensed under [CC BY-SA 4.0](LICENSE-ASSETS). See [NOTICE.md](NOTICE.md) for attribution details. All Era tech mod ecosystem repositories (hosted across `spectrum527`, `Alexme9125`, and `MongolslingoNavy` on GitHub) are authored and maintained by the same maintainer team (Alex9125 / Era Ecosystem).
