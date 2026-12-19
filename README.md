# TerrainTrail

TerrainTrail turns in-game waypoints into walkable Minecraft paths. Use it for village streets, gardens, farm tracks, waterfronts, switchbacks and cliff trails. Preview the route before placing anything, then choose from 30 building styles.

## Install

1. Download `TerrainTrail-1.0.0.jar` from [Releases](https://github.com/bytethedragons/TerrainTrail/releases).
2. Put it in your Paper server's `plugins/` folder and restart the server.
3. Give trusted builders `terraintrail.build`. Server operators have it by default.

Tested on Paper **26.4** (build 71) and **26.4.1** (build 75) with the same JAR. Java 25 is required. TerrainTrail uses Paper APIs; it is not a client mod and does not require WorldEdit. Use it first in a test world or take a backup before reshaping a large area.

## Build a trail

1. Run `/terraintrail wand` to equip the golden pickaxe.
2. **Right-click** to add waypoints; **left-click** a block to remove the last waypoint. Mark at least two points.
3. Run `/terraintrail` to open the preview and style menu. Use the controls for curved or segmented alignment, a width of 1, 3 or 5 blocks, and stairs or full blocks.
4. Choose a style to build. To require a separate confirmation, set `build-on-style-click: false` in the configuration.
5. Use `/terraintrail undo safe` to undo without overwriting later block changes. `/terraintrail undo` also restores changed blocks within the original edit footprint, except when a new block with stored data prevents it.

`/tt` and `/trail` are aliases. Other subcommands: `menu`, `points`, `remove`, and `clear`.

### Terrain modes

| Mode | Behavior |
| --- | --- |
| Auto | Seeks a walkable route and can add rock supports, span water or lava, and narrow the trail near obstacles. |
| Grade | Follows the alignment and cuts or fills natural terrain within the configured limit. |
| Follow | Keeps cuts and fills to a small tolerance. |

TerrainTrail clears foliage, flowers and crops in the passage, but does not intentionally cut tree trunks or replace storage blocks. A supported crossing can use nonflammable material near lava instead of a wooden surface. Existing full-block paving can act as a read-only connection in Auto mode. A low roof or an existing slab or stair connection may still cause an adjustment or refusal; inspect the preview before building.

Waypoints are saved across restarts. Undo is kept in memory only, with up to five recent jobs per builder. Large or unsupported routes may need to be split.

## Build from source

With Java 25 and Maven, run `mvn package`. The plugin is built against the Paper 26.4 API and does not bundle the server.
