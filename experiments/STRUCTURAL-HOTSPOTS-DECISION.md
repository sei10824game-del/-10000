# Structural hotspot decision, 2026-12-01

Baseline: ba43c514db6558149bd7c1ec83245b67e68103b6.
Run 46522832759, candidate 227f12ce4a921ff9ca254c53d401cf2e37053db8.

- AI-only 300: median wall time -6.1417%, sampled MSPT -6.9122%, worst 20-tick window -6.1363%, sampled heap +8.1823%. Reject under heap gate.
- AI-only 400: median wall time +0.0892%, sampled MSPT -0.7912%, worst window +11.0849%, heap -4.6736%. Reject.
- Tracking audit 400: 2,399,763,370 checked, 1,440,688,057 predicted stable, 187,672 mismatch observations (membership and Forge events can count the same transition). The audit executed original tracking. Artifact 15428767807 contains complete log and confirms unexpected StartTracking events and membership changes. Reject fast path, including opt-in for production. Do not confuse these counts with distinct events.
- Combined performance skipped by audit dependency; no measured combined benefit.
- Prior whole-move omission already rejected because it changes Forge tracking events.
- Next: inspect actual Forge 1.20.1 tracked-entity bytecode instead of guessing the eligibility predicate. Never relax the performance or behavioral gate. Isolate AI components before retrying.

Weakness/breeding run 46518459707 completed 91-unit-test stage and reached GameTests, which had six required failures. No weakness-named test failure appears in the failure list; this is not full regression success. No release JAR.
