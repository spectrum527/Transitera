<h1><img src="assets/brand/icon.png" width="56" height="56" align="absmiddle" alt=""> 物流纪元 (Transitera)</h1>

**简体中文** · [English](README.en.md)

![物流纪元 (Transitera) 项目封面](assets/brand/cover.jpg)

> `main` 分支仅维护 4.x，3.9.9 保留在 `Legacy` 分支。升级旧存档前请先保留原档，仅在相同 Minecraft 与加载器版本的副本上迁移。机电纪元 4.0.0 首次打开 3.2.5 或 3.9.9 世界时会[自动备份并迁移](https://github.com/spectrum527/Machinera/blob/v4.0.0/tools/migration/README.md)，4.x 世界无法降级。

物流纪元（Transitera，Mod ID：`trera`）是 [机电纪元 (Machinera)](https://github.com/spectrum527/Machinera) 的远程货运与电力转运扩展模组，属于纪元（Era）科技模组生态。模组提供跨未加载区块运行的电动智能运输船、货运无人机与能源运输基站，以及由通讯基站与操作终端组成的同维度远程调度系统。

## 游戏画廊

中文界面截图启用了 Modern UI；点击图片可查看原图。

<table>
  <tr>
    <td align="center">
      <a href="docs/gallery/01-machine-wall.png"><img src="docs/gallery/01-machine-wall.png" alt="设备墙" width="260"></a><br>
      设备墙
    </td>
    <td align="center">
      <a href="docs/gallery/zh-cn/01-gui-smart-port.png"><img src="docs/gallery/zh-cn/01-gui-smart-port.png" alt="智能港口（Modern UI）" width="260"></a><br>
      智能港口（Modern UI）
    </td>
  </tr>
</table>

## 下载与安装

4.x 需搭配相同 Minecraft 版本与加载器的机电纪元 `[4.0.0,5.0.0)`。多人联机时客户端与专服需同时安装对应平台的 JAR。

### Legacy · 3.9.9 历史下载

下列发行说明、校验文件与安装包仅适用于 `Legacy`（3.x）分支，不可与 4.x 混用。

[v3.9.9 发行说明](https://github.com/spectrum527/Transitera/releases/tag/v3.9.9) · [SHA-256 校验](https://github.com/spectrum527/Transitera/releases/download/v3.9.9/SHA256SUMS.txt)

| Minecraft | 加载器 | Java | Legacy 3.9.9 |
| --- | --- | ---: | --- |
| 1.19.2 | Forge 43.5.0 | 17 | [Forge 1.19.2 JAR](https://github.com/spectrum527/Transitera/releases/download/v3.9.9/trera-forge-1.19.2-3.9.9.jar) |
| 1.20.1 | Forge 47.4.28 | 17 | [Forge 1.20.1 JAR](https://github.com/spectrum527/Transitera/releases/download/v3.9.9/trera-forge-1.20.1-3.9.9.jar) |
| 1.21.1 | NeoForge 21.1.265 | 21 | [NeoForge 1.21.1 JAR](https://github.com/spectrum527/Transitera/releases/download/v3.9.9/trera-neoforge-1.21.1-3.9.9.jar) |
| 26.1.2 | NeoForge 26.1.2.128 | 25 | [NeoForge 26.1.2 JAR](https://github.com/spectrum527/Transitera/releases/download/v3.9.9/trera-neoforge-26.1.2-3.9.9.jar) |
| 26.2 | NeoForge 26.2.0.95 | 25 | [NeoForge 26.2 JAR](https://github.com/spectrum527/Transitera/releases/download/v3.9.9/trera-neoforge-26.2-3.9.9.jar) |

## 核心内容

1. 水路大宗航运：通过智能港口（`trera:smart_port`）与 54 格电动智能运输船（`trera:electric_cargo_boat`）在连通的自然水域或人工运河上往返运货，支持多船避让、红石发船与自动返航。
2. 无人机空运与跨维投送：每座货运基站（`trera:cargo_station`）设有 6 个停机位，可按三级射频芯片调度普通或重型运输无人机，并支持通过通讯强度倍增升级扩展同维航程，或安装维度撕裂升级执行跨维度运输。
3. 能源运输基站：在发电侧与用电侧之间用无人机往返转运充放电电池，实现跨远距离或跨地形的电力补给。
4. 远程调度与后台模拟：通讯基站与手持操作终端支持在同维度内远程查看关联站点库存、调整目标航线与手动发车；运输船与无人机离开已加载区块后自动转为服务端后台模拟，站点也可装入区块加载升级维持周围 `3×3` 区块常驻加载。
5. 配置、指令与生态联动：站点内置收发分离货区，兼容原版容器及机电纪元机器升级，支持 `config/trera/general.json` 配置、数据包自定义载具与 `/trera` 诊断管理指令；可选联动经贸纪元（商业运费报价与枢纽收发）、百科纪元（内置双语手册与配方查询）、计算纪元（网络状态与程序化调度接口）以及 JEI / EMI、Jade / WTHIT / The One Probe 和 Curios。

详细的站点接线、运费计算与开发接口说明见 [设计文档](docs/DESIGN.md) 与 [附属与数据包开发指南](docs/ADDON_INTEGRATION.md)，也可在游戏内安装百科纪元查阅。

## 从源码构建

### 环境与前置依赖

- JDK：Forge 1.19.2 与 1.20.1 使用 JDK 17，核心单测与 NeoForge 1.21.1 使用 JDK 21，NeoForge 26.1.2 与 26.2 使用 JDK 25。
- Python 3：构建过程中自动调用 `src/datagen/generate_resources.py` 生成各端模型、配方与战利品表。
- 机电纪元依赖：先构建机电纪元 4.1.0，将下列五个平台 JAR 放入本仓根目录的 `.mhera-deps/`（如需固定经贸纪元编译期接口，可附加 `-Pmnera_common_jar=../Monetera/src/common/build/libs/common-4.1.0.jar`）。

```text
.mhera-deps/
├── mhera-forge-1.19.2-4.1.0.jar
├── mhera-forge-1.20.1-4.1.0.jar
├── mhera-neoforge-1.21.1-4.1.0.jar
├── mhera-neoforge-26.1.2-4.1.0.jar
└── mhera-neoforge-26.2-4.1.0.jar
```

### 构建与校验命令

在仓库根目录执行下列命令（Windows 请将 `./gradlew` 替换为 `gradlew.bat`），各端产物输出至 `src/<加载器>/<游戏版本>/build/libs/`。

```sh
# 运行核心单测并构建全部五个平台版本（含 Forge 1.19.2 / 1.20.1 重混淆发行包）
./gradlew check build

# 单独构建指定平台版本示例
./gradlew :forge:1.20.1:reobfJar
./gradlew :neoforge:1.21.1:jar

# 运行五端发行 JAR 静态与字节码隔离审计
python3 src/qa/audit_jars.py
```

界面与模型规格文档见 [附属与数据包开发指南](docs/ADDON_INTEGRATION.md)、[设计文档](docs/DESIGN.md)、[GUI 布局](docs/GUI_LAYOUT.md) 与 [无人机模型贴图规格](docs/DRONE_MODEL_UV.md)。

## 开源协议与声明

- 源代码采用 [LGPL-3.0-only](LICENSE) 许可（配套文本见 [COPYING](COPYING)）。
- 原创游戏美术资源采用 [CC BY-SA 4.0](LICENSE-ASSETS) 许可。
- 权利声明见 [NOTICE.md](NOTICE.md)。纪元生态各仓库分布在 `spectrum527`、`Alexme9125` 与 `MongolslingoNavy` 三个 GitHub 账号下，均由同一维护团队（Alex9125 / Era Ecosystem）开发维护。
