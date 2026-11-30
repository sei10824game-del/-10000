# Inter-settlement route validation and next migration milestones

The first courier branch passed 27 focused community GameTests (run 46391608389).
That established acceptance, team checks, cancellation and existing local delivery
conservation, not an actual long-distance journey. This branch adds an isolated
76-block walking fixture with physical inventory pickup and exact conservation.
No production behavior is changed in this follow-up.

For migration and village fission, first add persistent verified settlement
membership and team/founder UUIDs, rather than treating the globally nearest
base as home. Legacy bases have only founder names; unresolved ownership must
remain unknown. Then choose a viable destination with housing and resources,
reserve limited migration slots, move existing clones (never spawn duplicates),
and commit home membership only after physical arrival. Abort on combat,
starvation or ownership change, and test restart/cancellation before enabling
autonomous fission. Do not treat these milestones as implemented.
