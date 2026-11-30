# Mod body capability data-pack experiment

All seven clone-mob expansion areas are approved. This first experiment adds optional entity type tags under data/rlclones/tags/entity_types/body/ (JSON values are entity registry IDs). Example water_breathing.json:

```json
{"replace":false,"values":[{"id":"examplemod:aquatic_mob","required":false}]}
```

Supported positive / negative tags:
- flight / no_flight
- phase / no_phase
- water_breathing / no_water_breathing
- fire_safe / not_fire_safe
- fall_safe / not_fall_safe
- sun_sensitive / sun_safe
- water_sensitive / water_safe
- native_ai / no_native_ai

Negative tags win. Untagged types retain existing behavior. Tags are queried live, no custom reload cache. These are AI/body-control hints, not a universal grant of actual physical damage immunity to external mods. Pack authors should match the real mob abilities. Native AI opt-in extends the existing main-body borrowing fallback to types without an ATTACK_DAMAGE attribute; opt-out disables only that fallback, not explicit vanilla attacks. Native AI remains potentially unsafe or incompatible for individual external mods; verify them before enabling. No fictional mod IDs are enabled by default.

Fixture uses vanilla cows/pigs and optional absent mod ID to verify actual tag loading, precedence, opt-in, opt-out and unchanged plain clones. This is not evidence of actual third-party mod compatibility. Next: real mod test matrix, all chimera special attacks, per-body cooldown and learning, geometry-aware navigation, goal-aware use of abilities, body/soul lifecycle, civilization roles and target learning. Keep original AI rates and visual quality.
