# Selected integration experiment (2026-11-30)

This branch is an experiment, not a release. Parent is the recipe-use index
candidate (644caf50). Only the lazy replay storage patch and its unit test
are imported from 46e8d739. The original 4096-experience limit and serialized
representation remain unchanged. No other experimental AI changes are merged.

## Individual 400-clone measurements
Each experiment used three paired fresh worlds, 2400 ticks, seed rlclones;
different runner speeds and AI stochasticity prevent adding percentages.
Mean sampled MSPT / p95 of sampled MSPT / mean used heap:
- Recipe index: 174.45 -> 167.32 ms (-4.09%), p95 -2.26%, heap -3.64%.
- Lazy replay: 137.92 -> 131.45 ms (-4.69%), p95 -2.39%, heap +10.70%.
- Live inventory: +5.12%, p95 +5.50%, heap -2.34%; hold.
- Event history index: +1.87%, p95 +2.80%, heap +8.83%; hold.
- Guarded shared path: 137.866 -> 138.683 ms (+0.59%), p95 +5.01%,
  heap -12.42%; nine focused tests passed; hold as performance optimization,
  assess separately as a terrain correctness change.
- Live geometry: +1.69% mean at 400; hold.

Full regression prior to integration: Brain parity parent had 5 required
failures of 476; recipe-only had 5 of 477 (three overlapping, two different).
Do not publish as stable. Compare original assertions on both revisions.
The capacity experiment compares recipe-only versus recipe+replay directly.
If the replay patch increases heap or hurts performance, keep recipe-only
as candidate. Neither CI MSPT nor used heap is the user's laptop FPS.

No cave frontiers, terrain path guards, FOV, inventory aggregation, or event
history experiment is included. No AI frequency or graphics changes.
