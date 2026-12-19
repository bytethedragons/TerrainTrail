## 1.1.0
- Undo restores the recorded terrain, fills, supports and borders in a stable order and checks the result.
- Add safe `/tt redo`, with per-player/per-world undo and redo history saved across restarts.
- Optional asynchronous release notifications from GitHub; no automatic installation.
- Three vertical profiles in the menu: mixed, slabs only, stairs only.
- Half-block grading in the slab-only profile; mixed half-height landings can continue through corners.
- Wider, connected shoulders through turns with narrower local fallback around obstacles.
- Preview respects half-block elevations and reports separate slab and stair totals after construction.

# Changelog

## 1.0.0

- Mark waypoints with a golden pickaxe and preview curved or segmented routes.
- Use /tt as a shortcut for /terraintrail.
- Choose from 30 styles, three trail widths, and full-block or stair profiles.
- Build around terrain features, connect to full-block paving, and cross liquids where supported.
- Clear plants within the route and switch to nonflammable materials beside lava.
- Undo recent edits and keep waypoint selections across restarts.
