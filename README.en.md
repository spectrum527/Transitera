<h1><img src="assets/brand/icon.png" width="56" height="56" align="absmiddle" alt=""> Transitera (物流纪元)</h1>

[简体中文](README.md) · **English**

![Transitera (物流纪元) project cover](assets/brand/cover.jpg)

> `main` tracks 4.x, and `Legacy` retains 3.9.9. Keep your original world and upgrade only a copy on the same Minecraft and loader versions. Machinera 4.0.0 [backs up and migrates the copy](https://github.com/spectrum527/Machinera/blob/v4.0.0/tools/migration/README.md) on first opening a 3.2.5 or 3.9.9 save, and 4.x worlds cannot be downgraded.

Transitera (`trera`) is a long-range freight and battery-transport addon for [Machinera](https://github.com/spectrum527/Machinera) in the Era tech mod ecosystem. It adds electric cargo boats, transport drones, and battery energy stations that keep operating across unloaded chunks, paired with a Communication Base Station and Operation Terminal for remote scheduling within the same dimension.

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

Transitera 4.x requires Machinera `[4.0.0,5.0.0)` on the same Minecraft version and mod loader. Install matching builds on both the client and the dedicated server.

### Legacy · 3.9.9 archive

The release notes, checksums, and downloads below apply only to the `Legacy` (3.x) branch and cannot be mixed with 4.x builds.

[v3.9.9 release notes](https://github.com/spectrum527/Transitera/releases/tag/v3.9.9) · [SHA-256 checksums](https://github.com/spectrum527/Transitera/releases/download/v3.9.9/SHA256SUMS.txt)

| Minecraft | Loader | Java | Legacy 3.9.9 |
| --- | --- | ---: | --- |
| 1.19.2 | Forge 43.5.0 | 17 | [Forge 1.19.2 JAR](https://github.com/spectrum527/Transitera/releases/download/v3.9.9/trera-forge-1.19.2-3.9.9.jar) |
| 1.20.1 | Forge 47.4.28 | 17 | [Forge 1.20.1 JAR](https://github.com/spectrum527/Transitera/releases/download/v3.9.9/trera-forge-1.20.1-3.9.9.jar) |
| 1.21.1 | NeoForge 21.1.265 | 21 | [NeoForge 1.21.1 JAR](https://github.com/spectrum527/Transitera/releases/download/v3.9.9/trera-neoforge-1.21.1-3.9.9.jar) |
| 26.1.2 | NeoForge 26.1.2.128 | 25 | [NeoForge 26.1.2 JAR](https://github.com/spectrum527/Transitera/releases/download/v3.9.9/trera-neoforge-26.1.2-3.9.9.jar) |
| 26.2 | NeoForge 26.2.0.95 | 25 | [NeoForge 26.2 JAR](https://github.com/spectrum527/Transitera/releases/download/v3.9.9/trera-neoforge-26.2-3.9.9.jar) |

## Core features

1. Waterway bulk shipping: Connects Smart Ports (`trera:smart_port`) with 54-slot Electric Smart Cargo Boats (`trera:electric_cargo_boat`) across natural water bodies and dug canals, supporting traffic yielding, redstone dispatch, and auto-return.
2. Drone air freight and cross-dimension delivery: Each Cargo Station (`trera:cargo_station`) houses six landing bays for standard and heavy transport drones using three tiers of RF Chips, with Signal Amplifier Upgrades for extended local range and Dimension Rift Upgrades for interdimensional routes.
3. Energy Transport Stations: Ferries rechargeable batteries by drone between power-generating outposts and remote consumers to supply electricity across long distances.
4. Remote scheduling and background transit: Communication Base Stations and the handheld Operation Terminal let players inspect station inventories, update destinations, and trigger dispatches remotely within the same dimension. Boats and drones continue moving on the server through unloaded chunks, and stations accept Chunk Loading Upgrades to keep a surrounding `3×3` chunk area active.
5. Configuration, commands, and integrations: Stations split cargo into dedicated outbound and inbound zones, work with vanilla containers and Machinera machine upgrades, and support `config/trera/general.json` tuning, datapack extensions, and `/trera` operator commands. Optional integrations cover Monetera (freight tariff quotes and hub cargo handling), Wikiera (bilingual in-game handbook and recipe lookup), Computera (station telemetry and scripted dispatch API), JEI / EMI, Jade / WTHIT / The One Probe, and Curios.

Full setup instructions, trip energy tables, and extension APIs are documented in [docs/DESIGN.md](docs/DESIGN.md), [docs/ADDON_INTEGRATION.md](docs/ADDON_INTEGRATION.md), and the in-game Wikiera handbook.

## Build from source

### Requirements and Machinera JARs

- JDK 17 for Forge 1.19.2 and 1.20.1, JDK 21 for core unit tests and NeoForge 1.21.1, and JDK 25 for NeoForge 26.1.2 and 26.2.
- Python 3, invoked during the build via `src/datagen/generate_resources.py` to generate models, recipes, and loot tables.
- Machinera 4.1.0 JARs placed in `.mhera-deps/` at the repository root (pass `-Pmnera_common_jar=../Monetera/src/common/build/libs/common-4.1.0.jar` if compiling against a specific local Monetera API JAR).

```text
.mhera-deps/
├── mhera-forge-1.19.2-4.1.0.jar
├── mhera-forge-1.20.1-4.1.0.jar
├── mhera-neoforge-1.21.1-4.1.0.jar
├── mhera-neoforge-26.1.2-4.1.0.jar
└── mhera-neoforge-26.2-4.1.0.jar
```

### Build and verification commands

Run Gradle from the repository root (replace `./gradlew` with `gradlew.bat` on Windows). Finished JARs are written to `src/<loader>/<mc_version>/build/libs/`.

```sh
# Run core unit tests and build all five release JARs (including reobfuscated Forge outputs)
./gradlew check build

# Build a single target
./gradlew :forge:1.20.1:reobfJar
./gradlew :neoforge:1.21.1:jar

# Audit bytecode isolation and metadata across all five built JARs
python3 src/qa/audit_jars.py
```

Additional technical references are available in [docs/ADDON_INTEGRATION.md](docs/ADDON_INTEGRATION.md), [docs/DESIGN.md](docs/DESIGN.md), [docs/GUI_LAYOUT.md](docs/GUI_LAYOUT.md), and [docs/DRONE_MODEL_UV.md](docs/DRONE_MODEL_UV.md).

## License and notice

- Source code is licensed under [LGPL-3.0-only](LICENSE) (companion text in [COPYING](COPYING)).
- Original game artwork and textures are licensed under [CC BY-SA 4.0](LICENSE-ASSETS).
- Attribution notices are listed in [NOTICE.md](NOTICE.md). All Era ecosystem repositories across the `spectrum527`, `Alexme9125`, and `MongolslingoNavy` GitHub accounts are developed and maintained by the same team (Alex9125 / Era Ecosystem).
