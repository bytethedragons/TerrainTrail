# Compatibility tests

TerrainTrail 1.0.0 was tested with the same JAR on Java 25:

| Server | Build | Result |
| --- | --- | --- |
| Paper 26.4 | 71 | 9 integration scenarios passed |
| Paper 26.4.1 | 75 | 9 integration scenarios passed |

The integration tests marked and previewed trails, built flat crossings in widths of 1, 3 and 5, checked vegetation clearing and fire-resistant surfaces, and verified undo against 72,828 block states per server version. Each run used an isolated test world. Planner tests also covered curves, slopes, rock ledges and approach to existing full-block pavement.
