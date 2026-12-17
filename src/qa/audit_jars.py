#!/usr/bin/env python3
"""Static production JAR & bytecode auditor for all 5 Transitera (trera) 4.0.0 targets.

Enforces:
  - Zero Mixin JSON / zero refmap / zero MixinConfigs / zero [[mixins]] / zero /mixin/ classes
  - Zero reflection against Machinera internals (no privateLookupIn / getMethod("matchesFilter") / setAccessible)
  - Zero bundled third-party or sibling classes (only com/transitera/trera/**)
  - Strict /compat/ bytecode isolation for ALL optional mods (mnera, wikiera, jei, jade, emi, wthit, top, curios)
  - Clean resource/data namespace isolation (allowing data/mhera/tags/* ONLY for #mhera:cable_connectable)
  - Cross-version tag/recipe/loot schema compliance (Forge 1.19.2/1.20.1 plural vs NeoForge 1.21+/26.x singular)
  - Bilingual lang symmetry, placeholder parity, 4.0.0 keys, and era_wiki zh_cn/en_us symmetry
  - Forge 1.19.2 & 1.20.1 SRG reobfuscation check and Forge 1.20.1 pack_format=15 + Curios 5.x JSONs
"""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import re
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[2]
WIKIERA_SPI_SRC = ROOT.parent / "WikiEra/src/common/src/main/java/com/wikiera/core/api/EraRecipeProvider.java"
MONETERA_API_SRC = ROOT.parent / "Monetera/src/common/src/main/java/com/monetera/mnera/api/logistics/LogisticsProvider.java"
DEPS_DIR = ROOT / ".mhera-deps"


def _read_mod_version(props_path: Path) -> str:
    for line in props_path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if line.startswith("mod_version="):
            return line.split("=", 1)[1].strip()
    raise RuntimeError(f"Missing mod_version in {props_path}")


MOD_VER = _read_mod_version(ROOT / "gradle.properties")

OPTIONAL_MOD_BYTECODE_PREFIXES = (
    b"com/monetera/mnera",
    b"com.monetera.mnera",
    b"com/wikiera",
    b"com.wikiera",
    b"mezz/jei",
    b"mezz.jei",
    b"snownee/jade",
    b"snownee.jade",
    b"dev/emi/emi",
    b"dev.emi.emi",
    b"mcp/mobius/waila",
    b"mcp.mobius.waila",
    b"mcjty/theoneprobe",
    b"mcjty.theoneprobe",
    b"top/theillusivec4/curios",
    b"top.theillusivec4.curios",
)

EXPECTED_RECIPES = (
    "smart_port",
    "cargo_station",
    "energy_station",
    "comm_base_station",
    "operation_terminal",
    "electric_cargo_boat",
    "transport_drone",
    "heavy_transport_drone",
    "rf_chip_1",
    "rf_chip_2",
    "rf_chip_3",
    "chunk_loading_upgrade",
    "dimension_rift_upgrade",
    "signal_amplifier_upgrade",
)

TARGETS = [
    (
        "neoforge-1.21.1",
        ROOT / f"src/neoforge/1.21.1/build/libs/trera-neoforge-1.21.1-{MOD_VER}.jar",
        "META-INF/neoforge.mods.toml",
        False,
        False,
    ),
    (
        "neoforge-26.1.2",
        ROOT / f"src/neoforge/26.1.2/build/libs/trera-neoforge-26.1.2-{MOD_VER}.jar",
        "META-INF/neoforge.mods.toml",
        False,
        True,
    ),
    (
        "neoforge-26.2",
        ROOT / f"src/neoforge/26.2/build/libs/trera-neoforge-26.2-{MOD_VER}.jar",
        "META-INF/neoforge.mods.toml",
        False,
        True,
    ),
    (
        "forge-1.19.2",
        ROOT / f"src/forge/1.19.2/build/libs/trera-forge-1.19.2-{MOD_VER}.jar",
        "META-INF/mods.toml",
        True,
        False,
    ),
    (
        "forge-1.20.1",
        ROOT / f"src/forge/1.20.1/build/libs/trera-forge-1.20.1-{MOD_VER}.jar",
        "META-INF/mods.toml",
        True,
        False,
    ),
]


def _has_monetera_compile_input() -> bool:
    if MONETERA_API_SRC.is_file():
        return True
    if DEPS_DIR.is_dir():
        for jar in DEPS_DIR.glob("mnera-*.jar"):
            if jar.is_file():
                return True
    return False


def _is_allowed_resource_entry(entry: str) -> bool:
    if not entry.startswith(("assets/", "data/")):
        return True
    parts = entry.split("/")
    if len(parts) <= 2:
        return True
    root_dir, ns = parts[0], parts[1]
    if ns in {"trera", "minecraft", "forge", "c", "curios"}:
        return True
    if root_dir == "data" and ns == "mhera":
        if entry == "data/mhera/" or entry.startswith("data/mhera/tags/"):
            return True
    return False


def audit_jar(name: str, jar_path: Path, mods_toml_path: str, is_forge: bool, is_26x: bool) -> list[str]:
    issues: list[str] = []
    if not jar_path.is_file():
        return [f"[{name}] Missing JAR: {jar_path}"]
    size = jar_path.stat().st_size
    if size < 50_000:
        issues.append(f"[{name}] Suspiciously small JAR ({size} bytes): {jar_path}")

    with zipfile.ZipFile(jar_path, "r") as zf:
        entries = set(zf.namelist())
        class_entries = [e for e in entries if e.endswith(".class")]

        # 1. QA leaks, package root isolation, namespace isolation, preview leaks
        qa_leaks = [e for e in entries if "/qa/" in e or "trera_qa" in e]
        if qa_leaks:
            issues.append(f"[{name}] QA leaks in production JAR: {qa_leaks[:5]}")
        unexpected_pkgs = [e for e in class_entries if not e.startswith("com/transitera/trera/")]
        if unexpected_pkgs:
            issues.append(f"[{name}] Unexpected package root in production JAR: {unexpected_pkgs[:5]}")
        bad_ns = [e for e in entries if not _is_allowed_resource_entry(e)]
        if bad_ns:
            issues.append(f"[{name}] Unexpected resource/data namespace in production JAR: {bad_ns[:5]}")
        preview_leaks = [e for e in entries if "preview" in e.lower() and e.endswith(".png")]
        if preview_leaks:
            issues.append(f"[{name}] Preview PNG leaked in production JAR: {preview_leaks}")

        # 2. LICENSE / COPYING / LICENSE-ASSETS / NOTICE.md / logo.png
        for lic_file in ("LICENSE", "COPYING", "LICENSE-ASSETS", "NOTICE.md", "logo.png"):
            if lic_file not in entries:
                issues.append(f"[{name}] Missing {lic_file} in JAR")

        # 3. mods.toml / neoforge.mods.toml
        if mods_toml_path not in entries:
            issues.append(f"[{name}] Missing {mods_toml_path}")
        else:
            toml_text = zf.read(mods_toml_path).decode("utf-8")
            unexpanded = re.findall(r"\$\{[^}]+\}", toml_text)
            if unexpanded:
                issues.append(f"[{name}] Unexpanded template vars in {mods_toml_path}: {unexpanded}")
            if 'modId="trera"' not in toml_text and 'modId = "trera"' not in toml_text:
                issues.append(f"[{name}] modId=trera not found in {mods_toml_path}")
            if 'license="LGPL-3.0-only"' not in toml_text and 'license = "LGPL-3.0-only"' not in toml_text:
                issues.append(f"[{name}] Expected license=\"LGPL-3.0-only\" in {mods_toml_path}")
            if "[[mixins]]" in toml_text:
                issues.append(f"[{name}] Forbidden [[mixins]] section found in {mods_toml_path}")
            for opt_mod in ("mnera", "wikiera", "ecera", "avera", "cpera"):
                pattern = re.compile(
                    rf'modId\s*=\s*"{opt_mod}".*?(?:mandatory\s*=\s*true|type\s*=\s*"required")',
                    re.DOTALL,
                )
                for block in toml_text.split("[[dependencies"):
                    if pattern.search(block):
                        issues.append(f"[{name}] Optional mod '{opt_mod}' marked REQUIRED/mandatory in {mods_toml_path}!")
            mhera_blocks = [
                b for b in toml_text.split("[[dependencies")
                if re.search(r'modId\s*=\s*"mhera"', b)
            ]
            if not mhera_blocks or not any(re.search(r"\[4\.0\.0,5\.0\.0\)", b) for b in mhera_blocks):
                issues.append(f"[{name}] Required 'mhera' dependency must specify versionRange [4.0.0,5.0.0) in {mods_toml_path}")
            mnera_blocks = [
                b for b in toml_text.split("[[dependencies")
                if re.search(r'modId\s*=\s*"mnera"', b)
            ]
            if not mnera_blocks:
                issues.append(f"[{name}] Optional 'mnera' dependency missing from {mods_toml_path}")

        # 4. ZERO Mixin / ZERO Refmap / ZERO MixinConfigs / ZERO /mixin/ classes hard gate
        mixin_jsons = [e for e in entries if e.endswith(".mixins.json") or e.endswith("refmap.json")]
        if mixin_jsons:
            issues.append(f"[{name}] Forbidden Mixin/Refmap files found in 4.0.0 JAR: {mixin_jsons}")
        mixin_classes = [e for e in class_entries if "/mixin/" in e]
        if mixin_classes:
            issues.append(f"[{name}] Forbidden /mixin/ classes found in 4.0.0 JAR: {mixin_classes}")
        if "META-INF/MANIFEST.MF" in entries:
            manifest = zf.read("META-INF/MANIFEST.MF").decode("utf-8")
            if "MixinConfigs" in manifest:
                issues.append(f"[{name}] Forbidden 'MixinConfigs' entry found in META-INF/MANIFEST.MF")

        # 5. Bilingual lang symmetry, placeholder parity, and 4.0.0 keys
        for lang in ("assets/trera/lang/en_us.json", "assets/trera/lang/zh_cn.json"):
            if lang not in entries:
                issues.append(f"[{name}] Missing {lang}")
        if "assets/trera/lang/en_us.json" in entries and "assets/trera/lang/zh_cn.json" in entries:
            en = json.loads(zf.read("assets/trera/lang/en_us.json").decode("utf-8"))
            zh = json.loads(zf.read("assets/trera/lang/zh_cn.json").decode("utf-8"))
            if set(en.keys()) != set(zh.keys()):
                issues.append(f"[{name}] Lang key mismatch: en={len(en)}, zh={len(zh)}")
            else:
                for key in sorted(en.keys()):
                    ev, zv = str(en[key]), str(zh[key])
                    if ev.count("%s") != zv.count("%s"):
                        issues.append(
                            f"[{name}] Placeholder %s mismatch on '{key}': en={ev.count('%s')}, zh={zv.count('%s')}"
                        )
            for req_key in (
                "block.trera.energy_station",
                "container.trera.energy_station",
                "gui.trera.zone.charge",
                "gui.trera.zone.discharge",
                "item.trera.dimension_rift_upgrade",
                "item.trera.signal_amplifier_upgrade",
                "status.trera.failure.no_dimension_rift",
                "status.trera.failure.event_cancelled",
                "command.trera.status",
                "command.trera.stations.header",
                "command.trera.stations.empty",
                "command.trera.stations.entry",
                "command.trera.transits.header",
                "command.trera.transits.empty",
                "command.trera.transits.entry",
                "command.trera.reload.ok",
                "command.trera.dispatch.ok",
                "command.trera.dispatch.fail",
                "command.trera.station_not_found",
                "probe.trera.station.tier",
                "probe.trera.comm.fe",
            ):
                if req_key not in en:
                    issues.append(f"[{name}] Missing 4.0.0 lang key: {req_key}")

        # 6. Era Wiki symmetry
        zh_wiki = {
            e.removeprefix("assets/trera/era_wiki/entries/zh_cn/")
            for e in entries
            if e.startswith("assets/trera/era_wiki/entries/zh_cn/") and e.endswith(".json")
        }
        en_wiki = {
            e.removeprefix("assets/trera/era_wiki/entries/en_us/")
            for e in entries
            if e.startswith("assets/trera/era_wiki/entries/en_us/") and e.endswith(".json")
        }
        if not zh_wiki or zh_wiki != en_wiki:
            issues.append(f"[{name}] era_wiki zh_cn/en_us mismatch: zh={len(zh_wiki)}, en={len(en_wiki)}")

        # 7. Recipes, loot tables, tags, and default datapack presets
        recipe_dir = "data/trera/recipes" if is_forge else "data/trera/recipe"
        loot_dir = "data/trera/loot_tables/blocks" if is_forge else "data/trera/loot_table/blocks"
        expected_ns = "forge" if is_forge else "c"
        block_tag_dir = "tags/blocks" if is_forge else "tags/block"
        item_tag_dir = "tags/items" if is_forge else "tags/item"

        for rec in EXPECTED_RECIPES:
            rpath = f"{recipe_dir}/{rec}.json"
            if rpath not in entries:
                issues.append(f"[{name}] Missing recipe: {rpath}")
        for upgrade in ("dimension_rift_upgrade", "signal_amplifier_upgrade"):
            for resource in (
                f"assets/trera/models/item/{upgrade}.json",
                f"assets/trera/textures/item/{upgrade}.png",
                f"assets/trera/era_wiki/entries/zh_cn/{upgrade}.json",
                f"assets/trera/era_wiki/entries/en_us/{upgrade}.json",
            ):
                if resource not in entries:
                    issues.append(f"[{name}] Missing upgrade resource: {resource}")
        for blk in ("smart_port", "cargo_station", "energy_station", "comm_base_station"):
            lpath = f"{loot_dir}/{blk}.json"
            if lpath not in entries:
                issues.append(f"[{name}] Missing block loot table: {lpath}")

        for resource in (
            "blockstates/energy_station.json", "models/item/energy_station.json",
            "models/block/energy_station.json", "models/block/energy_station_active.json",
            "textures/gui/energy_station.png", "textures/block/energy_station_side.png",
            "textures/block/energy_station_side_active.png",
            "era_wiki/entries/zh_cn/energy_station.json", "era_wiki/entries/en_us/energy_station.json",
        ):
            if f"assets/trera/{resource}" not in entries:
                issues.append(f"[{name}] Missing energy station resource: {resource}")

        cable_tag_path = f"data/mhera/{block_tag_dir}/cable_connectable.json"
        for req_tag in (
            cable_tag_path,
            f"data/{expected_ns}/{block_tag_dir}/relocation_not_supported.json",
            f"data/curios/{item_tag_dir}/charm.json",
            f"data/curios/{item_tag_dir}/belt.json",
            f"data/trera/{item_tag_dir}/single_use_batteries.json",
        ):
            if req_tag not in entries:
                issues.append(f"[{name}] Missing required tag: {req_tag}")

        if cable_tag_path in entries:
            cable_tag = json.loads(zf.read(cable_tag_path).decode("utf-8"))
            vals = set(cable_tag.get("values") or [])
            if cable_tag.get("replace") is not False:
                issues.append(f"[{name}] {cable_tag_path} must set replace=false")
            for blk in ("trera:smart_port", "trera:cargo_station", "trera:energy_station", "trera:comm_base_station"):
                if blk not in vals:
                    issues.append(f"[{name}] {cable_tag_path} missing {blk}")

        for preset in (
            "data/trera/rf_chips/default.json",
            "data/trera/vehicles/default.json",
            "data/trera/upgrades/default.json",
        ):
            if preset not in entries:
                issues.append(f"[{name}] Missing default datapack preset: {preset}")

        if is_forge:
            c_leaks = [e for e in entries if e.startswith("data/c/")]
            if c_leaks:
                issues.append(f"[{name}] Forge JAR contains NeoForge data/c/ tags: {c_leaks[:5]}")
            singular_leaks = [
                e for e in entries
                if e.startswith("data/") and ("/tags/item/" in e or "/tags/block/" in e)
            ]
            if singular_leaks:
                issues.append(f"[{name}] Forge JAR contains 1.21+ singular tag paths: {singular_leaks[:5]}")
            if name == "forge-1.20.1":
                if "data/trera/curios/entities/trera_player.json" not in entries:
                    issues.append(f"[{name}] Missing Curios 5.x slot JSON: data/trera/curios/entities/trera_player.json")
                if "pack.mcmeta" in entries:
                    pack_meta = json.loads(zf.read("pack.mcmeta").decode("utf-8"))
                    if (pack_meta.get("pack") or {}).get("pack_format") != 15:
                        issues.append(f"[{name}] Expected pack_format=15 in pack.mcmeta, got {pack_meta}")
        else:
            plural_leaks = [
                e for e in entries
                if e.startswith("data/") and ("/tags/items/" in e or "/tags/blocks/" in e)
            ]
            if plural_leaks:
                issues.append(f"[{name}] NeoForge 1.21+/26.x JAR contains legacy plural tag paths: {plural_leaks[:5]}")
            forge_leaks = [e for e in entries if e.startswith("data/forge/")]
            if forge_leaks:
                issues.append(f"[{name}] NeoForge 1.21+/26.x JAR contains legacy data/forge/ tags: {forge_leaks[:5]}")

        if is_26x:
            items_26 = [e for e in entries if e.startswith("assets/trera/items/") and e.endswith(".json")]
            if len(items_26) < 14:
                issues.append(f"[{name}] Expected >=14 26.x item definitions under assets/trera/items/, found {len(items_26)}")

        # 8. WTHIT, JEI, Jade, EMI, optional Monetera & Wikiera SPI checks
        if "wthit_plugins.json" not in entries:
            issues.append(f"[{name}] Missing wthit_plugins.json")
        else:
            wthit_cfg = json.loads(zf.read("wthit_plugins.json").decode("utf-8"))
            for _, spec in wthit_cfg.items():
                entrypoints = spec.get("entrypoints", {}) if isinstance(spec, dict) else {}
                for side_key, fqcn in entrypoints.items():
                    cls_path = fqcn.replace(".", "/") + ".class"
                    if cls_path not in entries:
                        issues.append(f"[{name}] WTHIT {side_key} entrypoint class missing from JAR: {cls_path}")

        def has_compat_class(suffix: str) -> bool:
            return any(e.endswith(suffix) and "/compat/" in e for e in class_entries)

        for req_compat in ("/TreraJeiPlugin.class", "/TreraJadePlugin.class", "/TreraEmiPlugin.class"):
            if not has_compat_class(req_compat):
                issues.append(f"[{name}] Missing compat plugin class {req_compat}")

        # Verify every META-INF/services provider declared in the JAR exists as a compiled class
        for svc in sorted(e for e in entries if e.startswith("META-INF/services/") and not e.endswith("/")):
            providers = [
                ln.strip()
                for ln in zf.read(svc).decode("utf-8").splitlines()
                if ln.strip() and not ln.strip().startswith("#")
            ]
            for fqcn in providers:
                cls_path = fqcn.replace(".", "/") + ".class"
                if cls_path not in entries:
                    issues.append(f"[{name}] Declared SPI class missing from JAR ({svc}): {cls_path}")

        wikiera_svc = "META-INF/services/com.wikiera.core.api.EraRecipeProvider"
        if WIKIERA_SPI_SRC.is_file() and wikiera_svc not in entries:
            issues.append(f"[{name}] Sibling WikiEra present but missing {wikiera_svc}")

        if _has_monetera_compile_input():
            if not has_compat_class("/TreraMoneteraBridge.class") or not has_compat_class("/TreraMoneteraLogisticsProvider.class"):
                issues.append(f"[{name}] Monetera compile input present but missing TreraMoneteraBridge/TreraMoneteraLogisticsProvider")

        # 9. Validate ALL JSON files & ensure zero legacy lc2 namespace tokens
        for e in entries:
            if e.endswith(".json"):
                text = zf.read(e).decode("utf-8")
                try:
                    json.loads(text)
                except Exception as exc:
                    issues.append(f"[{name}] Invalid JSON {e}: {exc}")
                if '"lc2:' in text:
                    issues.append(f"[{name}] Legacy lc2 namespace token found in {e}")

        # 10. Bytecode audit: zero legacy packages, zero Machinera reflection, strict /compat/ isolation
        legacy_lc2_slash = b"com/" + b"logisticscraft"
        legacy_lc2_dot = b"com." + b"logisticscraft"
        bad_legacy: list[str] = []
        bad_reflect: list[str] = []
        bad_opt_refs: list[str] = []
        for cls in class_entries:
            raw = zf.read(cls)
            if legacy_lc2_slash in raw or legacy_lc2_dot in raw:
                bad_legacy.append(cls)
            if b"privateLookupIn" in raw:
                bad_reflect.append(cls)
            if ("AbstractLogisticsStationBlockEntity" in cls or "ContainerIoHelper" in cls) and (
                b"getMethod" in raw or b"getDeclaredMethod" in raw or b"setAccessible" in raw
            ):
                bad_reflect.append(cls)
            if cls.endswith("/TreraMoneteraBridge.class") and (
                b"com/monetera/mnera" in raw or b"com.monetera.mnera" in raw
            ):
                bad_opt_refs.append(f"{cls} (outer bridge must not link Monetera classes)")
            if "/compat/" in cls:
                continue
            if any(prefix in raw for prefix in OPTIONAL_MOD_BYTECODE_PREFIXES):
                bad_opt_refs.append(cls)
        if bad_legacy:
            issues.append(f"[{name}] Classes still reference legacy logisticscraft package: {bad_legacy}")
        if bad_reflect:
            issues.append(f"[{name}] Forbidden reflection found in classes: {bad_reflect}")
        if bad_opt_refs:
            issues.append(f"[{name}] Non-compat classes reference optional mod APIs: {bad_opt_refs}")

        # 11. Forge 1.19.2 & 1.20.1 SRG reobfuscation check
        if is_forge:
            for cls_name in (
                "com/transitera/trera/forge/block/AbstractLogisticsStationBlockEntity.class",
                "com/transitera/trera/forge/item/OperationTerminalItem.class",
            ):
                if cls_name not in entries:
                    issues.append(f"[{name}] Missing core Forge class: {cls_name}")
                elif not re.search(rb"m_\d+_", zf.read(cls_name)):
                    issues.append(f"[{name}] {cls_name} does not appear SRG-reobfuscated (missing m_*_)")

        print(
            f"[AUDIT] {name}: {size:,} bytes | {len(class_entries)} classes | "
            f"{len(entries)} entries | {'OK' if not issues else f'{len(issues)} ISSUES'}"
        )
    return issues


def main() -> int:
    parser = argparse.ArgumentParser(description="Static production JAR auditor for Transitera (trera) 4.0.0.")
    parser.add_argument(
        "--target",
        action="append",
        choices=[t[0] for t in TARGETS],
        help="Optional subset of targets to audit (default: all 5 targets).",
    )
    args = parser.parse_args()
    selected = set(args.target) if args.target else None

    all_issues: list[str] = []
    audited = 0
    for target_args in TARGETS:
        if selected is not None and target_args[0] not in selected:
            continue
        audited += 1
        all_issues.extend(audit_jar(*target_args))

    if all_issues:
        print("\nAUDIT FAILED:")
        for item in all_issues:
            print(f"  - {item}")
        return 1

    print(f"\nALL {audited} PRODUCTION JARS PASSED STATIC AUDIT!")
    return 0


if __name__ == "__main__":
    sys.exit(main())
