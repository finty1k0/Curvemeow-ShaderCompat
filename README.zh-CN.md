# Curvemeow Shader Compat

[English](README.md) · 简体中文

Minecraft Java 1.20.1 · Forge 47.x · Beta 0.2.2 · [LGPL-3.0-only](LICENSE.txt) · [第三方声明](NOTICE.txt)

Curvemeow Shader Compat: 修正部分光影包在雕刻面上的显示问题、让 NeoVoxy 远景显示方块的实际形状和贴纸的客户端 Mod

部分光影包按矩形面计算纹理范围，遇到斜面或曲面时渲染出的纹理可能错位;
Helian-MMCO 和 Continuum 的兼容规则会改用原始纹理坐标采样

[内置规则](src/main/resources/curvemeow_shader_compat/defaults.toml)还包括 Eclipse 的图像格式修正、Continuum 的查色表路径修正，以及 Intel Arc 显卡上 Photon 的环境光遮蔽残影处理;
在加载光影时规则动态应用于内存中，原光影包文件不变

LOD0 桥接需要 Curvemeow 0.6.2 的区段接口。每个 32³ 远景批次复用最多八个 16³ 区段网格。仅在子区段几何已就绪且未超出顶点预算时遮罩对应地形。独立编辑和旧缓存沿用原有逐格几何。

已加载区域的形状和贴纸单独缓存在本地，重新进入世界后可直接从远处看到
缓存独立于 NeoVoxy 的数据库，远处建筑的改动会在相应区块重新同步后显示

目前适配 Oculus 1.8.0、Embeddium 0.3.31、Curvemeow 0.6.2 和 [NeoVoxy Forge](https://github.com/NHblock-Johnsnow/neo-voxy-multiversion) 0.4.0-beta.2

## 远景地形读取

Curvemeow MCP 可通过可选的 `terrain.TerrainReader` 读取当前客户端已有的 NeoVoxy 0.4.0-beta.2 缓存。每次请求使用一个读取器，用完关闭。支持 LOD 0–4，区段为 32³ 个采样单元。未覆盖位置与已知空气分开处理。读取不需要启用光影，不会申请原版区块票。缓存可能过期，粗层级会丢失细节。

## 开发验证

使用 JDK 17。先在相邻的本体仓库 `../0` 运行 `./gradlew classes`，也可以用 `-PcurveClasses=<编译后的类目录>` 指定路径。运行 `./gradlew check`（Windows 用 `.\gradlew.bat check`）即可执行回归测试和依赖检查，无需启动游戏。只检查依赖时运行 `architectureCheck`。

---

部分代码由 AI 辅助编写
**当前为测试版本，请谨慎使用并注意备份存档数据**
