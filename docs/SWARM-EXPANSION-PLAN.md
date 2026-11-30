# Approved swarm development scope (2026-11-30)

All proposals approved for experiments; not all are implemented. Keep separate
behavior changes and exact optimization candidates. Do not reduce AI tick rate,
population, rendering quality or silently change gameplay to claim speedup.

## Exact optimization backlog
- Terrain delta tracking: extend existing section indexes only after same-tick edit parity.
- Shared path intermediate results: validate complete read-set and exact start,
  goal, actor dimensions, costs and tie order; never assume a cached path is valid.
- Shared combat candidates: preserve per-clone FOV, visibility, threat and order.
- Crafting: first candidate indexes recipe uses; actual ingredient tests retained.
  Later share immutable recipe graphs, not mutable inventories or learned prices.
- Deduplicate brain data: copy on write only after all mutable-array owners audited.
- Worker precomputation: detached immutable inputs, ordered validation and serial fallback.
- Inventory delta: audit direct ItemStack mutation and menu/mod paths before caching.
- Path failure memory: extend existing UnreachableMemory with exact invalidation.
- MOD ability metadata: per registry/reload generation, live per-body overrides.
- Allocation reduction: profile GC and allocation hotspots, exact decisions first.
- Adaptive execution: select only independently verified equivalent algorithms.

## Behavior expansion backlog
- Cooperative cave exploration, mapped exits, hazards, known-vs-observed resources.
- Settlement defense, actual walls/moats/lighting, path access and construction costs.
- Settlement logistics, migration and founding new villages, no duplicated items.
- MOD dungeon exploration: discover visible clues, role assignment, safe retreat.
- Working contraptions: real block placement and measured output; golem production
  gated on verified functional golem farm.
- Share confirmed failures and successful procedures; provenance, trust and expiry.
- Learn failure causes, long-horizon tasks, unknown MOD items/abilities, combined actions.
- Learn companion aptitudes, skill inheritance and confidence; retain individual decisions.

## Gates
400 clones first, then 500/750/1000 as research, not promises. Compare paired
seeded real-server runs, mean and tail MSPT, heap, missing clones and errors.
Client FPS on the user's RTX 3050 laptop requires separate real client measurements.
Do not integrate performance regressions. For intended behavior changes require
focused original and new GameTests, not identical gameplay decisions.
