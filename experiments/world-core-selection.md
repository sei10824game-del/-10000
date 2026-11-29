# World Core selection
This branch is based directly on the original pre-World-Core commit 1f351f21eab2fd30defc9c3319b88f2105008bd0. It imports only event reward/fact changes and their unit tests, plus screening tooling. It does not include water indexing, geometry, path indexing, batching, parallel view, material or crafting optimizations.

The prior experiment's 100-clone median paired MSPT change for event facts was -10.639%, heap -14.418%; 300 clones were +3.217% and +4.628%. Those figures were relative to World Core 2.0, not the original baseline. This branch tests whether the event changes alone are useful at both sizes. The reward, water and geometry incremental comparisons each change one group on the existing commit chain; those incremental results do not prove independent performance on the original baseline.

No automatic merging. A performance candidate still needs regression and reproducibility evaluation. Prior whole-game state traces diverged even on two baseline runs. Fixed world seed is not fixed full simulation randomness.
