# CurveMeow Shader Compat

面向 Minecraft 1.20.1 Forge 的独立客户端模组。当前版本 `0.1.0-dev` 用于验证工程和加载流程。客户端启动时会记录是否检测到 CurveMeow、Embeddium 和 Oculus。当前没有启用光影补丁，不会读写光影包。

## 打开与构建

直接在 IDE 中打开本目录的 `settings.gradle`。本工程使用自己的 Git 仓库、Gradle 8.8 Wrapper、ForgeGradle 6.0.54 和 Forge 47.4.0。无需先构建 CurveMeow，也不依赖相邻仓库的位置。

请使用 JDK 17。在本机 PowerShell 中从本目录运行以下命令。

```powershell
.\gradlew.bat clean build
```

生成 `build/libs/curvemeow-shader-compat-0.1.0-dev.jar`。模组 ID 为 `curvemeow_shader_compat`，代码位于 `io.fin1k0.curvemeow.shadercompat`。修改版本时仅需更改本工程的 `gradle.properties`。

## 后续开发

独立 Mixin 配置为 `curvemeow_shader_compat.mixins.json`，当前客户端注入列表为空。新增需要映射的注入时，在该配置中声明 `curvemeow_shader_compat.refmap.json`，并检查注解处理器生成的映射是否已打入成品。
