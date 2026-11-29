# RLClones optimization continuation / 統合引き継ぎ
Updated 2026-11-29 JST.

## Canonical integration target
Reuse this existing branch: `optimization/adaptive-core-selected-20261129`.
Do not create a new branch merely because a new chat starts. Keep the existing historical
branches as evidence/backups; do not delete or merge all branches indiscriminately.
Before editing, fetch this branch's current head and check for concurrent changes.
The stable/default branch is not changed until release gates are met.

## Known checkpoints
- Integration target before this document: af09003bed98cc1643edb71f7c0dc64c7aa9e89c.
- Selected group candidate: 0963c85bc53e5e98de93472dc68c569550e0c6c9.
- Held group: 6dfba4ef236c9a122a688bd5df8de40e29ef338e.
- Quality-preserving initial revision 49f5f2bf4340c462c0705007da75925dd8024700 is an ancestor of the integration target.
- RL save candidate d734053ef7ecfa6ecd7aa713cd68b038bb56a023, V10 bc4fae1623a2f7f9c0497bac7a78daa7ba62f032, World Core c970527c9979442ccfc63cb3f4e6f7a3bedc6572, farm+combat 3d31216d59daa9569614845ed8258e1f71af3da0 and farm bitset 7eb850cc924c2f6a05e0f67d57f28a88f7878233 are divergent from the integration target. A divergent commit is not proof that every underlying change is absent; inspect code before porting.
- Exact brain replay test: c519e14e3decee6e055da60ce155122adf659984. User-supplied report: 10,000 actions/updates and 40 matching checkpoints. This is not whole-world equivalence.
- Farm fixed input 3c52e30; adaptive ce22ca1; packed 5f73e49; clipped bitset 7eb850c. These are experimental, not released.
- Shared clips branch currently points at 7eb850c; no additional shared-clip implementation confirmed.
- User-supplied previous integrated build compiled, 462/467 GameTests passed, heap increased 3.73%. Hold release. ZGC was slower in both tested populations; do not adopt by default.

## Merge policy
1. Inventory existing candidate commits and compare against this branch's current content.
2. Obtain actual CI logs/artifacts and paired benchmarks. Empty PR-only workflow lookup does not prove no runs exist.
3. Port only validated, nonduplicated changes in small commits to this integration branch. Resolve overlaps (especially TerrainSections, Senses, Brain) deliberately. Use existing experiment branches for unvalidated experiments rather than creating branches for chat boundaries.
4. Require passing build, regression tests and deterministic replay where applicable; examine preexisting test failures against baseline. Confirm paired MSPT, p95, allocation/heap and behavior. Do not add improvement percentages.
5. Maintain this document with accepted/held/rejected commit IDs, test results and current handoff. No quality or agent-count reductions. Keep individual AI decisions and learning independent.
6. Release a JAR only after integration gates pass. Do not claim tests were run without logs.

No implementation merge or test run is represented by this documentation commit.

## Consolidation progress (2026-11-29)
- Canonical branch retained; no new branches.
- Initial audit compared the selected branch against 15 other candidate tips (one tool batch reached its call limit). RL-save-integrated d734053 differs from its common ancestor 217eb662 only by a workflow, so do not copy the whole old branch.
- Current TerrainSections contains natural-leaf acceleration absent from the experimental farm lineage. Do not replace the whole file with the farm branch version; port isolated changes only after benchmarks.
- Current ReplayBuffer has the original eager capacity allocation; lazy growth (4dda310) is not integrated. Prior user-reported exact replay passed, but whole-world performance benefit is not established; hold.
- Exact replay test and comparison script copied from c519e14 into the canonical branch (191818a, 5553c10). Verification workflow 0699eea now compares the actual checked-out HEAD for 10/100/300 clones, adds build/unit tests, fixed-input replay comparison and in-game regression. No production optimization changes in this batch.
- Previous workflow compared a pinned old candidate rather than the evolving branch. The new workflow fixes this.
- CI execution/results not yet obtained; do not treat 0699eea as a released build. Next: obtain logs, check baseline failures, then port eligible optimizations one at a time.
