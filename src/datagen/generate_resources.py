#!/usr/bin/env python3
"""Version-aware resource, model, recipe, loot table, and tag generator for Transitera (trera).

Supports five targets with exact Minecraft/loader JSON schemas:
  - forge-1.19.2
  - forge-1.20.1
  - neoforge-1.21.1
  - neoforge-26.1.2
  - neoforge-26.2

Usage:
  python3 src/datagen/generate_resources.py --target <target> --output <dir>
"""

import argparse
from contextlib import contextmanager
import json
import os
from pathlib import Path
import tempfile

TARGETS = ("forge-1.19.2", "forge-1.20.1", "neoforge-1.21.1", "neoforge-26.1.2", "neoforge-26.2")
MOD_ID = "trera"
MARKER_NAME = ".trera-generated-output"

BLOCK_ITEMS = ("smart_port", "cargo_station", "energy_station", "comm_base_station")
SPRITE_ITEMS = (
    "electric_cargo_boat",
    "transport_drone",
    "heavy_transport_drone",
    "rf_chip_1",
    "rf_chip_2",
    "rf_chip_3",
    "chunk_loading_upgrade",
    "dimension_rift_upgrade",
    "signal_amplifier_upgrade",
    "operation_terminal",
)
ALL_ITEMS = BLOCK_ITEMS + SPRITE_ITEMS

# Canonical crafting recipes (v1.0-v1.1 + v1.2.0 Comm Base Station & Operation Terminal).
# Entries prefixed with "#common:" are resolved to "#forge:" on Forge 1.19.2/1.20.1 and "#c:" on NeoForge 1.21.1/26.x.
SHAPED_RECIPES: dict[str, tuple[list[str], dict[str, str], int]] = {
    "smart_port": (
        ["CMC", "IHI", "CRC"],
        {
            "C": "#common:circuits/basic",
            "M": "mhera:machine",
            "I": "#common:plates/iron",
            "H": "minecraft:hopper",
            "R": "mhera:re_battery",
        },
        1,
    ),
    "electric_cargo_boat": (
        ["XCX", "PBP", "PEP"],
        {
            "X": "#common:chests/wooden",
            "C": "#common:circuits/basic",
            "P": "#common:plates/iron",
            "B": "mhera:electric_boat",
            "E": "mhera:electric_motor",
        },
        1,
    ),
    "cargo_station": (
        ["AFA", "PMP", "HCH"],
        {
            "A": "#common:circuits/advanced",
            "F": "mhera:frequency_transmitter",
            "P": "#common:plates/steel",
            "M": "mhera:advanced_machine",
            "H": "minecraft:hopper",
            "C": "mhera:energy_crystal",
        },
        1,
    ),
    "energy_station": (
        ["ACA", "BSB", "ACA"],
        {
            "A": "#common:plates/steel",
            "C": "#common:circuits/advanced",
            "B": "mhera:energy_crystal",
            "S": "trera:cargo_station",
        },
        1,
    ),
    "transport_drone": (
        ["BCB", "EXE", "BPB"],
        {
            "B": "mhera:iron_rotor_blade",
            "C": "#common:circuits/basic",
            "E": "mhera:electric_motor",
            "X": "#common:chests/wooden",
            "P": "mhera:carbon_plate",
        },
        1,
    ),
    "heavy_transport_drone": (
        ["BAB", "XDX", "LEL"],
        {
            "B": "mhera:carbon_rotor_blade",
            "A": "#common:circuits/advanced",
            "X": "#common:chests/wooden",
            "D": "trera:transport_drone",
            "L": "mhera:alloy",
            "E": "mhera:electric_motor",
        },
        1,
    ),
    "rf_chip_1": (
        ["WFW", "CRC", "WGW"],
        {
            "W": "mhera:insulated_copper_cable",
            "F": "mhera:frequency_transmitter",
            "C": "#common:circuits/basic",
            "R": "#common:dusts/redstone",
            "G": "#common:plates/copper",
        },
        1,
    ),
    "rf_chip_2": (
        ["WAW", "GIG", "WEW"],
        {
            "W": "mhera:insulated_gold_cable",
            "A": "#common:circuits/advanced",
            "G": "#common:plates/gold",
            "I": "trera:rf_chip_1",
            "E": "#common:ender_pearls",
        },
        1,
    ),
    "rf_chip_3": (
        ["WAW", "CIC", "WLW"],
        {
            "W": "mhera:glass_fibre_cable",
            "A": "#common:circuits/advanced",
            "C": "mhera:carbon_plate",
            "I": "trera:rf_chip_2",
            "L": "mhera:lapotron_crystal",
        },
        1,
    ),
    "chunk_loading_upgrade": (
        ["ALA", "CKC", "AEA"],
        {
            "A": "mhera:alloy",
            "L": "mhera:insulated_gold_cable",
            "C": "#common:circuits/advanced",
            "K": "mhera:chunk_loader",
            "E": "minecraft:ender_eye",
        },
        1,
    ),
    "dimension_rift_upgrade": (
        ["AEA", "CRC", "ALA"],
        {
            "A": "mhera:alloy",
            "E": "minecraft:ender_eye",
            "C": "#common:circuits/advanced",
            "R": "trera:rf_chip_3",
            "L": "mhera:lapotron_crystal",
        },
        1,
    ),
    "signal_amplifier_upgrade": (
        ["WFW", "GCG", "WFW"],
        {
            "W": "mhera:insulated_gold_cable",
            "F": "mhera:frequency_transmitter",
            "G": "#common:plates/gold",
            "C": "#common:circuits/advanced",
        },
        1,
    ),
    "comm_base_station": (
        ["CFC", "IMI", "WBW"],
        {
            "C": "#common:circuits/basic",
            "F": "mhera:frequency_transmitter",
            "I": "#common:plates/iron",
            "M": "mhera:machine",
            "W": "mhera:insulated_copper_cable",
            "B": "mhera:re_battery",
        },
        1,
    ),
    "operation_terminal": (
        ["IGI", "CFC", "WBW"],
        {
            "I": "#common:plates/iron",
            "G": "#common:glass_panes",
            "C": "#common:circuits/basic",
            "F": "mhera:frequency_transmitter",
            "W": "mhera:insulated_copper_cable",
            "B": "mhera:re_battery",
        },
        1,
    ),
}


@contextmanager
def lock_file(path: Path):
    with path.open("a+b") as handle:
        if os.name == "nt":
            import msvcrt
            if not path.stat().st_size:
                handle.write(b"0")
                handle.flush()
            handle.seek(0)
            msvcrt.locking(handle.fileno(), msvcrt.LK_LOCK, 1)
            try:
                yield
            finally:
                handle.seek(0)
                msvcrt.locking(handle.fileno(), msvcrt.LK_UNLCK, 1)
        else:
            import fcntl
            fcntl.flock(handle, fcntl.LOCK_EX)
            try:
                yield
            finally:
                fcntl.flock(handle, fcntl.LOCK_UN)


def publish(staged: Path, destination: Path):
    """Atomically commit generated resource files and prune stale files from prior runs."""
    names = {
        path.relative_to(staged).as_posix()
        for path in staged.rglob("*")
        if path.is_file() and path.suffix in (".json", ".mcmeta")
    }
    marker = destination / MARKER_NAME
    with lock_file(destination.parent / ("." + destination.name + ".lock")):
        if destination.exists() and not destination.is_dir():
            raise SystemExit("Resource output must be a directory")
        destination.mkdir(parents=True, exist_ok=True)
        if marker.is_file():
            previous = set(marker.read_text(encoding="utf-8").splitlines()[1:])
        elif any(destination.iterdir()):
            if not (destination.name == "trera-resources" and destination.parent.name == "generated"):
                raise SystemExit(f"Choose an empty directory for the generated pack: {destination}")
            previous = set()
        else:
            previous = set()
        for name in sorted(names):
            target = destination / name
            target.parent.mkdir(parents=True, exist_ok=True)
            os.replace(staged / name, target)
        for name in previous - names:
            rel = Path(name)
            if not rel.is_absolute() and ".." not in rel.parts and rel.suffix in (".json", ".mcmeta"):
                (destination / rel).unlink(missing_ok=True)
        ready = staged / MARKER_NAME
        ready.write_text("Transitera generated resources\n" + "\n".join(sorted(names)) + "\n", encoding="utf-8")
        os.replace(ready, marker)


def generate_advancements(target: str, write) -> int:
    """Emit the native logistics tree. Separate criteria retain progress between visits."""
    forge = target.startswith("forge-")
    directory = "advancements" if forge else "advancement"
    background = ("minecraft:gui/advancements/backgrounds/end" if target.startswith("neoforge-26.")
                  else "minecraft:textures/gui/advancements/backgrounds/end.png")
    emitted = set()

    def inventory(*items):
        predicate = {"items": [f"{MOD_ID}:{item}" for item in items]}
        return {"trigger": "minecraft:inventory_changed", "conditions": {"items": [predicate]}}

    def placed(block):
        block_id = f"{MOD_ID}:{block}"
        conditions = ({"block": block_id} if target == "forge-1.19.2" else
                      {"location": [{"condition": "minecraft:block_state_property", "block": block_id}]})
        return {"trigger": "minecraft:placed_block", "conditions": conditions}

    def add(name, parent, icon, frame="task", **criteria):
        if name in emitted or (parent is not None and parent not in emitted):
            raise ValueError(f"Invalid advancement or parent: {name} -> {parent}")
        emitted.add(name)
        key = f"advancements.{MOD_ID}.logistics.{name}"
        display = {
            "icon": {"item" if forge else "id": f"{MOD_ID}:{icon}"},
            "title": {"translate": key + ".title"},
            "description": {"translate": key + ".description"},
            "frame": frame, "show_toast": parent is not None,
            "announce_to_chat": frame == "challenge", "hidden": False,
        }
        if not criteria:
            criteria = {"acquired": inventory(icon)}
        data = {"display": display, "criteria": criteria, "requirements": [[c] for c in criteria]}
        if parent:
            data["parent"] = f"{MOD_ID}:logistics/{parent}"
            data["rewards"] = {"experience": {"task": 5, "goal": 15, "challenge": 35}[frame]}
        else:
            display["background"] = background
        write(f"{directory}/logistics/{name}", data)

    dispatch = {"trigger": "minecraft:impossible"}
    add("root", None, "smart_port", equipment=inventory(*ALL_ITEMS))
    add("port", "root", "smart_port", port=placed("smart_port"))
    add("boat", "port", "electric_cargo_boat")
    add("sailing", "boat", "smart_port", "goal", dispatched=dispatch)
    add("station", "root", "cargo_station", station=placed("cargo_station"))
    add("aircraft", "station", "transport_drone",
        drone=inventory("transport_drone", "heavy_transport_drone"),
        chip=inventory("rf_chip_1", "rf_chip_2", "rf_chip_3"))
    add("flying", "aircraft", "rf_chip_1", "goal", dispatched=dispatch)
    add("heavy", "aircraft", "heavy_transport_drone")
    add("range", "flying", "rf_chip_3", "goal",
        chip=inventory("rf_chip_3"), amplifier=inventory("signal_amplifier_upgrade"))
    add("rift", "flying", "dimension_rift_upgrade", "challenge", dispatched=dispatch)
    add("communications", "root", "comm_base_station", base=placed("comm_base_station"))
    add("terminal", "communications", "operation_terminal")
    add("remote", "terminal", "operation_terminal", "goal", dispatched=dispatch)
    add("chunks", "communications", "chunk_loading_upgrade")
    return len(emitted)


def generate(target: str, destination: Path) -> int:
    forge = target.startswith("forge-")
    forge_1201 = target == "forge-1.20.1"
    newest = target in ("neoforge-26.1.2", "neoforge-26.2")

    destination = destination.resolve()
    if destination == Path("/") or len(destination.parts) < 3:
        raise SystemExit("Choose a dedicated resource output directory")
    destination.parent.mkdir(parents=True, exist_ok=True)

    with tempfile.TemporaryDirectory(prefix=".trera-pack-", dir=destination.parent) as tmp_dir:
        out = Path(tmp_dir)

        def write_json(rel_path: str, value: dict):
            file_path = out / rel_path
            file_path.parent.mkdir(parents=True, exist_ok=True)
            file_path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

        def asset(path: str, value: dict):
            write_json(f"assets/{MOD_ID}/{path}.json", value)

        def data(path: str, value: dict):
            write_json(f"data/{MOD_ID}/{path}.json", value)

        def mod(name: str) -> str:
            return f"{MOD_ID}:{name}"

        generate_advancements(target, data)

        def item_definition(name: str):
            if newest:
                asset(
                    f"items/{name}",
                    {"model": {"type": "minecraft:model", "model": mod(f"item/{name}")}},
                )

        # ---------------------------------------------------------------------
        # 1. Blockstates & Block Models
        # ---------------------------------------------------------------------

        # Smart Port: 4 horizontal facings x active=false/true
        rotations = {"north": 0, "east": 90, "south": 180, "west": 270}
        sp_variants = {}
        for active in (False, True):
            model_name = "smart_port_active" if active else "smart_port"
            front_tex = "block/smart_port_front_active" if active else "block/smart_port_front"
            asset(
                f"models/block/{model_name}",
                {
                    "parent": "minecraft:block/cube",
                    "textures": {
                        "north": mod(front_tex),
                        "south": mod("block/smart_port_side"),
                        "east": mod("block/smart_port_side"),
                        "west": mod("block/smart_port_side"),
                        "up": mod("block/smart_port_top"),
                        "down": mod("block/smart_port_bottom"),
                        "particle": mod("block/smart_port_side"),
                    },
                },
            )
            for facing, deg in rotations.items():
                entry = {"model": mod(f"block/{model_name}")}
                if deg:
                    entry["y"] = deg
                sp_variants[f"active={str(active).lower()},facing={facing}"] = entry
        asset("blockstates/smart_port", {"variants": sp_variants})

        # Both drone terminals share the six-bay roof and underside.
        for station in ("cargo_station", "energy_station"):
            for active in (False, True):
                suffix = "_active" if active else ""
                asset(
                    f"models/block/{station}{suffix}",
                    {
                        "parent": "minecraft:block/cube_bottom_top",
                        "textures": {
                            "top": mod(f"block/cargo_station_top{suffix}"),
                            "side": mod(f"block/{station}_side{suffix}"),
                            "bottom": mod("block/cargo_station_bottom"),
                        },
                    },
                )
            asset(
                f"blockstates/{station}",
                {
                    "multipart": [
                        {"when": {"active": "false"}, "apply": {"model": mod(f"block/{station}")}},
                        {"when": {"active": "true"}, "apply": {"model": mod(f"block/{station}_active")}},
                    ]
                },
            )

        # Communication Base Station: custom 3D multi-element model strictly within [0,0,0]..[16,16,16]
        for active in (False, True):
            suffix = "_active" if active else ""
            beacon_element = {
                "from": [6.5, 14.5, 6.5],
                "to": [9.5, 16, 9.5],
                "faces": {
                    "up": {"uv": [6, 1, 10, 5], "texture": "#antenna"},
                    "down": {"uv": [6, 4, 10, 5], "texture": "#antenna"},
                    "north": {"uv": [6, 2, 10, 4], "texture": "#antenna"},
                    "south": {"uv": [6, 2, 10, 4], "texture": "#antenna"},
                    "east": {"uv": [6, 2, 10, 4], "texture": "#antenna"},
                    "west": {"uv": [6, 2, 10, 4], "texture": "#antenna"},
                },
            }
            if active:
                beacon_element["shade"] = False
            asset(
                f"models/block/comm_base_station{suffix}",
                {
                    "parent": "minecraft:block/block",
                    "textures": {
                        "base": mod("block/comm_base_station_base"),
                        "top": mod("block/comm_base_station_top"),
                        "front": mod(f"block/comm_base_station_front{suffix}"),
                        "antenna": mod(f"block/comm_base_station_antenna{suffix}"),
                        "particle": mod("block/comm_base_station_base"),
                    },
                    "elements": [
                        {
                            "from": [0, 0, 0],
                            "to": [16, 9, 16],
                            "faces": {
                                "down": {"uv": [0, 0, 16, 16], "texture": "#base", "cullface": "down"},
                                "up": {"uv": [0, 0, 16, 16], "texture": "#top"},
                                "north": {"uv": [0, 7, 16, 16], "texture": "#front", "cullface": "north"},
                                "south": {"uv": [0, 7, 16, 16], "texture": "#front", "cullface": "south"},
                                "east": {"uv": [0, 7, 16, 16], "texture": "#front", "cullface": "east"},
                                "west": {"uv": [0, 7, 16, 16], "texture": "#front", "cullface": "west"},
                            },
                        },
                        {
                            "from": [4, 9, 4],
                            "to": [12, 11, 12],
                            "faces": {
                                "up": {"uv": [4, 4, 12, 12], "texture": "#top"},
                                "north": {"uv": [4, 5, 12, 7], "texture": "#front"},
                                "south": {"uv": [4, 5, 12, 7], "texture": "#front"},
                                "east": {"uv": [4, 5, 12, 7], "texture": "#front"},
                                "west": {"uv": [4, 5, 12, 7], "texture": "#front"},
                            },
                        },
                        {
                            "from": [7, 11, 7],
                            "to": [9, 15, 9],
                            "faces": {
                                "north": {"uv": [7, 11, 9, 15], "texture": "#antenna"},
                                "south": {"uv": [7, 11, 9, 15], "texture": "#antenna"},
                                "east": {"uv": [7, 11, 9, 15], "texture": "#antenna"},
                                "west": {"uv": [7, 11, 9, 15], "texture": "#antenna"},
                            },
                        },
                        {
                            "from": [4, 12.5, 7.5],
                            "to": [12, 13.5, 8.5],
                            "faces": {
                                "north": {"uv": [4, 7, 12, 8], "texture": "#antenna"},
                                "south": {"uv": [4, 7, 12, 8], "texture": "#antenna"},
                                "up": {"uv": [4, 8, 12, 9], "texture": "#antenna"},
                                "down": {"uv": [4, 8, 12, 9], "texture": "#antenna"},
                                "east": {"uv": [2, 7, 3, 8], "texture": "#antenna"},
                                "west": {"uv": [2, 7, 3, 8], "texture": "#antenna"},
                            },
                        },
                        {
                            "from": [7.5, 12.5, 4],
                            "to": [8.5, 13.5, 12],
                            "faces": {
                                "east": {"uv": [4, 7, 12, 8], "texture": "#antenna"},
                                "west": {"uv": [4, 7, 12, 8], "texture": "#antenna"},
                                "up": {"uv": [4, 8, 12, 9], "texture": "#antenna"},
                                "down": {"uv": [4, 8, 12, 9], "texture": "#antenna"},
                                "north": {"uv": [2, 7, 3, 8], "texture": "#antenna"},
                                "south": {"uv": [2, 7, 3, 8], "texture": "#antenna"},
                            },
                        },
                        beacon_element,
                    ],
                },
            )
        asset(
            "blockstates/comm_base_station",
            {
                "multipart": [
                    {"when": {"active": "false"}, "apply": {"model": mod("block/comm_base_station")}},
                    {"when": {"active": "true"}, "apply": {"model": mod("block/comm_base_station_active")}},
                ]
            },
        )

        # ---------------------------------------------------------------------
        # 2. Item Models & 26.x Client Item Definitions
        # ---------------------------------------------------------------------
        for block_name in BLOCK_ITEMS:
            asset(f"models/item/{block_name}", {"parent": mod(f"block/{block_name}")})
            item_definition(block_name)

        for item_name in SPRITE_ITEMS:
            asset(
                f"models/item/{item_name}",
                {
                    "parent": "minecraft:item/generated",
                    "textures": {"layer0": mod(f"item/{item_name}")},
                },
            )
            item_definition(item_name)

        # ---------------------------------------------------------------------
        # 3. Crafting Recipes (Version-Specific Schema & Common Tags)
        # ---------------------------------------------------------------------
        recipe_dir = "recipes/" if forge else "recipe/"
        common_ns = "forge" if forge else "c"

        def resolve_ingredient(item_id: str) -> str:
            if item_id.startswith("#common:"):
                return f"#{common_ns}:{item_id[len('#common:'):]}"
            return item_id

        def format_ingredient(item_id: str):
            resolved = resolve_ingredient(item_id)
            if newest:
                # MC 1.21.2+ / 26.x: bare string item/tag identifier
                return resolved
            if resolved.startswith("#"):
                return {"tag": resolved[1:]}
            return {"item": resolved}

        def format_result(item_name: str, count: int) -> dict:
            return {("item" if forge else "id"): mod(item_name), "count": count}

        for recipe_name, (pattern, keys, count) in SHAPED_RECIPES.items():
            data(
                recipe_dir + recipe_name,
                {
                    "type": "minecraft:crafting_shaped",
                    "pattern": pattern,
                    "key": {k: format_ingredient(v) for k, v in keys.items()},
                    "result": format_result(recipe_name, count),
                },
            )

        # ---------------------------------------------------------------------
        # 4. Block Loot Tables, Common Tags, Curios Tags & Mod Grouping Tags
        # ---------------------------------------------------------------------
        loot_dir = "loot_tables/blocks/" if forge else "loot_table/blocks/"
        block_tag_dir = "tags/blocks/" if forge else "tags/block/"
        item_tag_dir = "tags/items/" if forge else "tags/item/"

        for block_name in BLOCK_ITEMS:
            data(
                loot_dir + block_name,
                {
                    "type": "minecraft:block",
                    "pools": [
                        {
                            "rolls": 1,
                            "conditions": [{"condition": "minecraft:survives_explosion"}],
                            "entries": [{"type": "minecraft:item", "name": mod(block_name)}],
                        }
                    ],
                },
            )

        write_json(
            f"data/minecraft/{block_tag_dir}mineable/pickaxe.json",
            {"replace": False, "values": [mod(b) for b in BLOCK_ITEMS]},
        )

        # Common relocation protection block tag (forge: on 1.19.2, c: on 1.21.1/26.x)
        write_json(
            f"data/{common_ns}/{block_tag_dir}relocation_not_supported.json",
            {"replace": False, "values": [mod(b) for b in BLOCK_ITEMS]},
        )

        # Machinera cable visual connection block tag (replaces legacy CableBlockMixin)
        write_json(
            f"data/mhera/{block_tag_dir}cable_connectable.json",
            {"replace": False, "values": [mod(b) for b in BLOCK_ITEMS]},
        )

        # Curios API item tags (optional integration; version-specific tags/items vs tags/item)
        for curio_slot in ("charm", "belt"):
            write_json(
                f"data/curios/{item_tag_dir}{curio_slot}.json",
                {"replace": False, "values": [mod("operation_terminal")]},
            )
        # Curios 5.x (Forge 1.20.1) data-driven player slot assignment
        if forge_1201:
            write_json(
                f"data/{MOD_ID}/curios/entities/trera_player.json",
                {
                    "entities": ["minecraft:player"],
                    "slots": ["charm", "belt"],
                },
            )

        # Mod-internal grouping tags (block + symmetric item tags where applicable)
        station_ids = [mod("smart_port"), mod("cargo_station"), mod("energy_station")]
        power_block_ids = [mod(b) for b in BLOCK_ITEMS]
        write_json(
            f"data/{MOD_ID}/{block_tag_dir}stations.json",
            {"replace": False, "values": station_ids},
        )
        write_json(
            f"data/{MOD_ID}/{block_tag_dir}power_blocks.json",
            {"replace": False, "values": power_block_ids},
        )
        write_json(
            f"data/{MOD_ID}/{item_tag_dir}stations.json",
            {"replace": False, "values": station_ids},
        )
        write_json(
            f"data/{MOD_ID}/{item_tag_dir}power_blocks.json",
            {"replace": False, "values": power_block_ids},
        )
        write_json(
            f"data/{MOD_ID}/{item_tag_dir}rf_chips.json",
            {"replace": False, "values": [mod("rf_chip_1"), mod("rf_chip_2"), mod("rf_chip_3")]},
        )
        write_json(
            f"data/{MOD_ID}/{item_tag_dir}drones.json",
            {"replace": False, "values": [mod("transport_drone"), mod("heavy_transport_drone")]},
        )
        write_json(
            f"data/{MOD_ID}/{item_tag_dir}single_use_batteries.json",
            {"replace": False, "values": ["mhera:single_use_battery"]},
        )

        # ---------------------------------------------------------------------
        # 4b. Default Datapack Catalog Presets (built-in layer documentation & template)
        # ---------------------------------------------------------------------
        data(
            "rf_chips/default",
            {
                "layer": "built_in",
                "entries": [
                    {
                        "chipId": mod("rf_chip_1"),
                        "itemId": mod("rf_chip_1"),
                        "tierIndex": 1,
                        "maxRange": 256,
                        "energyCostMultiplier": 1.0,
                        "crossDimension": False,
                    },
                    {
                        "chipId": mod("rf_chip_2"),
                        "itemId": mod("rf_chip_2"),
                        "tierIndex": 2,
                        "maxRange": 512,
                        "energyCostMultiplier": 1.0,
                        "crossDimension": False,
                    },
                    {
                        "chipId": mod("rf_chip_3"),
                        "itemId": mod("rf_chip_3"),
                        "tierIndex": 3,
                        "maxRange": 1024,
                        "energyCostMultiplier": 1.0,
                        "crossDimension": False,
                    },
                ],
            },
        )
        data(
            "vehicles/default",
            {
                "layer": "built_in",
                "entries": [
                    {
                        "vehicleId": mod("electric_cargo_boat"),
                        "itemId": mod("electric_cargo_boat"),
                        "entityTypeId": mod("electric_cargo_boat"),
                        "stationTypeId": mod("smart_port"),
                        "cargoSlots": 54,
                        "baseSpeed": 0.35,
                        "energyMultiplier": 1.0,
                        "airborne": False,
                        "rideableWhenDocked": True,
                    },
                    {
                        "vehicleId": mod("standard_drone"),
                        "itemId": mod("transport_drone"),
                        "entityTypeId": mod("cargo_drone"),
                        "stationTypeId": mod("cargo_station"),
                        "cargoSlots": 12,
                        "baseSpeed": 0.80,
                        "energyMultiplier": 1.0,
                        "airborne": True,
                        "rideableWhenDocked": False,
                    },
                    {
                        "vehicleId": mod("heavy_drone"),
                        "itemId": mod("heavy_transport_drone"),
                        "entityTypeId": mod("cargo_drone"),
                        "stationTypeId": mod("cargo_station"),
                        "cargoSlots": 36,
                        "baseSpeed": 0.50,
                        "energyMultiplier": 2.0,
                        "airborne": True,
                        "rideableWhenDocked": False,
                    },
                ],
            },
        )
        data(
            "upgrades/default",
            {
                "layer": "built_in",
                "entries": [
                    {
                        "upgradeId": "mhera:transformer_upgrade",
                        "itemId": "mhera:transformer_upgrade",
                        "ioUpgrades": 1,
                    },
                    {
                        "upgradeId": "mhera:energy_storage_upgrade",
                        "itemId": "mhera:energy_storage_upgrade",
                        "energyStorageBonusFe": 40000,
                    },
                    {
                        "upgradeId": "mhera:overclocker_upgrade",
                        "itemId": "mhera:overclocker_upgrade",
                        "transferRateBonusPerTick": 8,
                        "speedBonus": 0.08,
                    },
                    {
                        "upgradeId": "mhera:ejector_upgrade",
                        "itemId": "mhera:ejector_upgrade",
                        "ejector": True,
                    },
                    {
                        "upgradeId": "mhera:advanced_ejector_upgrade",
                        "itemId": "mhera:advanced_ejector_upgrade",
                        "advancedEjector": True,
                    },
                    {
                        "upgradeId": "mhera:pulling_upgrade",
                        "itemId": "mhera:pulling_upgrade",
                        "pulling": True,
                    },
                    {
                        "upgradeId": "mhera:advanced_pulling_upgrade",
                        "itemId": "mhera:advanced_pulling_upgrade",
                        "advancedPulling": True,
                    },
                    {
                        "upgradeId": "mhera:redstone_inverter_upgrade",
                        "itemId": "mhera:redstone_inverter_upgrade",
                        "redstoneInverter": True,
                    },
                    {
                        "upgradeId": mod("dimension_rift_upgrade"),
                        "itemId": mod("dimension_rift_upgrade"),
                        "maxStack": 1,
                    },
                    {
                        "upgradeId": mod("signal_amplifier_upgrade"),
                        "itemId": mod("signal_amplifier_upgrade"),
                        "maxStack": 4,
                    },
                    {
                        "upgradeId": mod("chunk_loading_upgrade"),
                        "itemId": mod("chunk_loading_upgrade"),
                        "chunkLoaderRadius": 1,
                        "chunkLoaderStandbyDrainFePerTick": 8,
                    },
                ],
            },
        )

        # ---------------------------------------------------------------------
        # 5. pack.mcmeta
        # ---------------------------------------------------------------------
        if target == "forge-1.19.2":
            write_json(
                "pack.mcmeta",
                {
                    "pack": {
                        "pack_format": 9,
                        "forge:resource_pack_format": 9,
                        "forge:data_pack_format": 10,
                        "description": "Transitera resources for Minecraft 1.19.2",
                    }
                },
            )
        elif forge_1201:
            write_json(
                "pack.mcmeta",
                {
                    "pack": {
                        "pack_format": 15,
                        "description": "Transitera resources for Minecraft 1.20.1",
                    }
                },
            )
        elif target == "neoforge-1.21.1":
            write_json(
                "pack.mcmeta",
                {
                    "pack": {
                        "pack_format": 34,
                        "description": "Transitera resources for Minecraft 1.21.1",
                    }
                },
            )
        else:
            mc_ver = target.removeprefix("neoforge-")
            write_json(
                "pack.mcmeta",
                {
                    "pack": {
                        "min_format": 84,
                        "max_format": 999,
                        "description": f"Transitera resources for Minecraft {mc_ver}",
                    }
                },
            )

        count = sum(1 for p in out.rglob("*") if p.is_file() and p.suffix in (".json", ".mcmeta"))
        publish(out, destination)
        print(f"{target}: generated {count} files in {destination}")
        return count


def main():
    parser = argparse.ArgumentParser(description="Generate Transitera (trera) version-specific resources and data.")
    parser.add_argument("--target", required=True, choices=TARGETS)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    generate(args.target, args.output)


if __name__ == "__main__":
    main()
