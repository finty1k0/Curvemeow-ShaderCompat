# Curvemeow Shader Compat

English · [简体中文](README.zh-CN.md)

Minecraft Java 1.20.1 · Forge 47.x · Beta 0.2.2 · [LGPL-3.0-only](LICENSE.txt) · [Third-party notices](NOTICE.txt)

Curvemeow Shader Compat is a client-side mod for shader fixes on carved surfaces and distant rendering with NeoVoxy. The two features work independently.

Some shader packs calculate texture bounds assuming a rectangular face. On a slope or curved surface, the bounds can vary across a single triangle and shift the texture.\
The Helian-MMCO and Continuum rules use the original texture coordinates on affected faces.

The [built-in rules](src/main/resources/curvemeow_shader_compat/defaults.toml) also correct an image format in Eclipse, fix a color lookup table path in Continuum and reduce ambient occlusion ghosting in Photon on Intel Arc GPUs.\
The rules apply in memory as Oculus loads the pack, leaving the original files and player settings intact.

A curved road beyond the normal render distance retains its slope, voxel details and lane markings while NeoVoxy draws it at the finest level of detail (LOD0). Coarser levels use NeoVoxy’s own models.

The LOD0 bridge requires the Curvemeow 0.6.2 section API. Each 32³ tile reuses up to eight 16³ meshes. A child only hides the matching terrain when its geometry is ready and fits the vertex budget. Independent edits and older cached cells retain their original per-block geometry.

A local cache stores shapes and decals separately from NeoVoxy’s database, so they can appear in the distance as soon as the world reopens.\
Changes made since the last visit appear when the client receives fresh chunk data.

This beta targets Oculus 1.8.0, Embeddium 0.3.31, Curvemeow 0.6.2 and [NeoVoxy Forge](https://github.com/NHblock-Johnsnow/neo-voxy-multiversion) 0.4.0-beta.2.

## Terrain cache access

Curvemeow MCP can open an optional `terrain.TerrainReader` for the current client's existing NeoVoxy 0.4.0-beta.2 cache. Close the reader after each request. Sections contain 32³ samples at LOD 0–4. Unknown samples are distinct from known air. Reading needs no shader pack and requests no vanilla chunk tickets. Cached observations can be stale and coarse levels lose detail.

## Developer checks

Use JDK 17. First run `./gradlew classes` in the adjacent Curvemeow checkout (`../0`), or pass `-PcurveClasses=<compiled classes directory>`. Run `./gradlew check` (`.\gradlew.bat check` on Windows) for regression tests and dependency checks without launching the game. Use `architectureCheck` to check dependencies alone.

---

This code was written with AI assistance.

**This is a beta release. Use it with caution and back up your Minecraft worlds.**
