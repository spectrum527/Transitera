# Agent 工作指引 — 物流纪元 / Transitera (`trera`)

> 本文件是参与 `Transitera` 开发与重构的所有 AI Agent 的权威工程约束。**一读即开工的分阶段施工计划见 [`REFACTOR-PLAN.md`](./REFACTOR-PLAN.md)**，遗留项审计明细见 [`REFACTOR-REPORT.md`](./REFACTOR-REPORT.md)。

## 1. 项目与生态定位

- **物流纪元 / Transitera（`trera`）**（注：中文名统一为 **“物流纪元”**，不再使用过往的“航运纪元”或 `LogisticsCraft²` / `lc2`）是 **纪元（Era）科技模组生态** 的远洋智能航运、电动货运无人机与同维度跨未加载区块远程物流调度模组（硬前置 **机电纪元 `Machinera` / `mhera`**）。
- **严禁事项**：
  1. 严禁在新代码、持久化 NBT 键、网络探针键、配置或文档中继续引入 `LogisticsCraft`、`lc2`、`ic2` 等旧标识。
  2. **当前阶段保留项**：游戏内现有**机器、载具与道具显示名称**（及充电说明中引用的 `Machinera` 设备名如 `BatBox`、`CESU`、`MFE`、`MFSU`）**暂不修改**。

## 2. 纪元（Era）模组生态统一规范表

行文中禁止将 `mhera` / `trera` 全大写写作 `MHERA` / `TRERA`（中文写 `机电纪元` / `物流纪元`，英文写 `Machinera` / `Transitera`，指代 ID 时写 `` `mhera` `` / `` `trera` ``；中文行文内引用“机电纪元”两侧不加英文半角空格）：

| 正式中文名 | 正式英文名 | Mod ID | Maven Group / 目标 Java 根包名 | 主入口类 (`@Mod`) | 与本仓关系 |
|---|---|---|---|---|---|
| **机电纪元** | **Machinera** | `mhera` | `com.machinera.mhera` | `Machinera` | 硬前置依赖（JAR 置于 `.mhera-deps/`） |
| **环保纪元** | **Ecolera** | `ecera` | `com.ecolera.ecera` | `Ecolera` | 同生态新能源与巨型工业扩展 |
| **物流纪元** | **Transitera** | `trera` | `com.transitera.trera` | `TransiteraMod` / `TransiteraForgeMod` | **本仓** |
| **经贸纪元** | **Monetera** | `mnera` | `com.monetera.mnera` | `MoneteraMod` / `MoneteraForgeMod` | 软联动识别 `trera:smart_port` / `trera:cargo_station` / `trera:chunk_loading_upgrade` |
| **计算纪元** | **Computera** | `cpera` | `com.computera.cpera` | `Computera` | 同生态计算与自动化模组 |
| **百科纪元** | **Wikiera** | `wikiera` | `com.wikiera` | `WikieraNeoForgeMod` / `WikieraForgeMod` | 自动加载 `assets/trera/era_wiki/` |

## 3. 多平台架构与工程规约

- **五端统一构建结构（Gradle `9.2.1` + ModDevGradle `2.0.148`）**：
  - 根工程统一管理 `:common`（Java 17 纯路由与虚拟运输核心逻辑，零 Minecraft/加载器依赖）、`:test`（JUnit 5 领域单测）、`:forge:1.19.2`（Forge `43.5.0` / Java 17，`net.neoforged.moddev.legacyforge`）、`:forge:1.20.1`（Forge `47.4.28` / Java 17，`net.neoforged.moddev.legacyforge`）及 `:neoforge:1.21.1`（Java 21）、`:neoforge:26.1.2` / `:neoforge:26.2`（Java 25）。
  - Forge 双端共用 `src/forge/shared/`（`1.19.2` 与 `1.20.1` 各仅保留薄适配层，通过 `src/forge/platform.gradle` 以本地 Ivy 仓库 + `modCompileOnly`/`modLocalRuntime` 消费 `.mhera-deps/mhera-forge-*-3.0.0.jar` 并由 `reobfJar` 输出 SRG 发行包）；全五端 **零 Mixin、零反射**。
- **跨模组契约注意事项**：
  - `Monetera` 通过方块与物品注册 ID（`trera:smart_port`、`trera:cargo_station`、`trera:chunk_loading_upgrade`）及 `MoneteraApi.logistics()` 软桥接发现本模组站点与区块加载升级，严禁擅自更改这些注册表 ID。
  - 更新 `Machinera` 依赖时需同步更新 `.mhera-deps/` 下五端 `mhera-*-3.0.0.jar` 并运行全五端构建与静态审计。
- **许可证一致性**：全仓生产与 QA 元数据代码许可证统一为 `LGPL-3.0-only`（`LICENSE` + `COPYING`），原创游戏美术资源采用 `CC BY-SA 4.0`（`LICENSE-ASSETS`）。

## 4. 常用构建与验证命令

```bash
# 重新生成单个目标的本地化与数据包资源（修改 src/datagen/generate_resources.py 后由 Gradle 自动调用）
python3 src/datagen/generate_resources.py --target forge-1.20.1 --output src/forge/1.20.1/build/generated/trera-resources

# 五端统一编译、纯 Java 核心单测与 SRG 重混淆打包
./gradlew check build :forge:1.19.2:reobfJar :forge:1.20.1:reobfJar

# 五端发行 JAR 静态与字节码隔离审计
python3 src/qa/audit_jars.py

# Forge 1.19.2 / 1.20.1 真机服务端 E2E 自动化验证（含冷重启存档恢复）
./gradlew :forge:1.20.1:treraQaTest :forge:1.19.2:treraQaTest
```
