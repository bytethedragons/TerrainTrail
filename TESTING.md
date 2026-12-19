# TerrainTrail 1.1.0 verification

Tested with the same JAR and Java 25.

| Paper | Scenarios |
| --- | --- |
| 26.4 build 71 | All three slope profiles via the in-game inventory event; nine water, lava, and vegetation regression scenarios |
| 26.4.1 build 75 | All three slope profiles via the in-game inventory event |

The native fixture builds five-wide slopes, checks each placed block, compares exact terrain states after undo, reopens the serialized history from disk, verifies redo and undo again, and checks that redo refuses later edits. The mixed-profile fixture simulates a grass/snow change beside the footprint and validates that undo restores both. These fixtures used isolated test worlds, not a live multiplayer world. Planner tests cover slope width 1/3/5, curves, cliffs and preserved entrances; the GitHub checker is tested using controlled public-release API responses, not a live future release.
