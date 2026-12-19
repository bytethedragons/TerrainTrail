# TerrainTrail

TerrainTrail turns in-game waypoints into walkable Minecraft paths. Use it for village streets, gardens, farm tracks, waterfronts, switchbacks and cliff trails. Preview the route before placing anything, then choose from 30 building styles.

## Install

1. Download `TerrainTrail-1.1.0.jar` from [Releases](https://github.com/bytethedragons/TerrainTrail/releases). Keep only one TerrainTrail JAR in your server’s plugins folder.
2. Put it in your Paper server's `plugins/` folder and restart the server.
3. Give trusted builders `terraintrail.build`. Server operators have it by default.

Tested on Paper **26.4** (build 71) and **26.4.1** (build 75) with the same JAR. Java 25 is required. TerrainTrail uses Paper APIs; it is not a client mod and does not require WorldEdit. Use it first in a test world or take a backup before reshaping a large area.

## Build a trail

1. Run `/terraintrail wand` to equip the golden pickaxe.
2. **Right-click** to add waypoints; **left-click** a block to remove the last waypoint. Mark at least two points.
3. Run `/tt` to open the preview and style menu. Choose alignment, width (1, 3 or 5 blocks), terrain mode and vertical profile.
4. Choose a style to build. To require a separate confirmation, set `build-on-style-click: false` in the configuration.
5. Run `/tt undo` to restore the previous terrain, including excavation, fills, supports, vegetation and decorative borders. `/tt undo safe` stops rather than replacing later changes. Plain undo can overwrite later edits in the recorded footprint, but will not overwrite a block with stored data.
6. Run `/tt redo` to rebuild the last undone trail. Redo stops if something was edited in the meantime. Building a new trail clears redo for that player and world.

`/tt` and `/trail` are aliases. Other subcommands: `menu`, `points`, `remove`, and `clear`.

### Vertical profile

- **Slabs + stairs** (default): half-height treads at gentler rises and bends, stairs where the rise continues, and natural-material detailing.
- **Slabs only**: uses top and bottom slabs with no stairs. The centre advances by at most half a block per tread. If a slope is too steep for the selected length, extend the switchback or use the mixed profile.
- **Stairs only**: uses correctly oriented stairs for climbs, with full blocks on the regular walking surface. No new slabs.

The preview shows the added width around turns. Auto mode still narrows locally rather than overwrite protected terrain or create unsupported edges. Existing full paving is not replaced.

### Terrain modes

| Mode | Behavior |
| --- | --- |
| Auto | Seeks a walkable route and can add rock supports, span water or lava, and narrow the trail near obstacles. |
| Grade | Follows the alignment and cuts or fills natural terrain within the configured limit. |
| Follow | Keeps cuts and fills to a small tolerance. |

TerrainTrail clears foliage, flowers and crops in the passage, but does not intentionally cut tree trunks or replace storage blocks. A supported crossing can use nonflammable material near lava instead of a wooden surface. Existing full-block paving can act as a read-only connection in Auto mode. A low roof or an existing slab or stair connection may still cause an adjustment or refusal; inspect the preview before building.

Waypoints and up to five recent undo/redo entries per builder and world are saved across restarts. This applies to jobs recorded by 1.1.0 or newer; earlier undo history cannot be recovered. Restoration tracks the actual block states affected during the job, including nearby fragile terrain changes observed during construction. It does not rewind independent edits outside that footprint or Minecraft simulation indefinitely. Large or unsupported routes may need to be split.

### GitHub update notifications

By default, the plugin checks GitHub Releases in the background after startup and roughly every six hours. It reports newer stable releases in the console and gives operators a link on joining. It does not download, install or restart anything. Set `check-for-updates: false` in `plugins/TerrainTrail/config.yml` to turn this off.

## Build from source

With Java 25 and Maven, run `mvn package`. The plugin is built against the Paper 26.4 API and does not bundle the server.
