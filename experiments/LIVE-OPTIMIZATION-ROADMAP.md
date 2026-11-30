# All 17 optimization proposals approved (2026-11-30)
Goal: preserve AI update rates, game rules, RNG semantics, visual quality, clone count and other mods. No offscreen approximation. Existing rejected tracking skip remains rejected: Forge Start/StopTracking side effects were observed. Previous profiling is not proof of present bottlenecks.
1 tracking: profile real vanilla/Forge loops, preserve every visibility event/packet order.
2 spatial indexes: conservative candidates, live mutations and large/fast bodies; first candidate exact arrow segment broadphase.
3 vision: share exact geometry only; invalidate on world/pose changes.
4 paths: terrain version and actor constraints; never reuse invalid routes.
5 event lookups: preserve ordering and observation times.
6 recipe indexes: actual reload/ingredient semantics; revisit earlier crafting experiment.
7 inventory: live mutation/durability correctness.
8 body traits: separate static class information from dynamic entity state.
9 special list: first candidate early-return direct slot search, no persistent stale cache.
10 sync: preserve body updates and lifecycle; profile first.
11 allocations: measured temporary allocations and GC.
12 learning storage: identical evidence and serialization compatibility.
13 parallel pure calculations: immutable snapshot, deterministic application on server thread, no live world reads off thread.
14 structure clues: dimension-aware share confirmed facts, not hidden information.
15 plan reuse: immutable recipes/templates; individual feasibility remains live.
16 rendering: profile draw submission, preserve textures/models/shaders.
17 body/soul unification: independent architectural research, not production until full compatibility.
First candidate branch includes only exact geometry rejection and slot allocation changes. No performance claim until benchmark; random geometry checks and existing five behavior fixtures plus 300/400 population comparison. Ordinary clone soak does not represent all combat or modded chimera cases; targeted combat benchmark still needed.
