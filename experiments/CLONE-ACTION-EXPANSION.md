# Clone action expansion: approved scope (2026-11-30)

This complements CLONE-INTELLIGENCE-ROADMAP.md and MOD-BODY-CAPABILITIES.md. The user approved packages 1–10 in the latest action-expansion proposal with the following explicit exceptions: package 5 must include structures from other mods; package 7 adopts only settlement splitting and migration; golem construction is gated on successful golem-farm construction. All other packages are approved.

## 1. Items and blocks
Scaffolding, ladders, leads, name tags, fishing rod utility, powder snow bucket, Riptide/Loyalty tridents, elytra and fireworks, shulker boxes, ender chests, signs/item frames, maps/compasses. Audit existing behavior before adding duplicates. Use actual inventory, enchantments, interactions and valid placement.

## 2. Redstone and automation
Sugar cane and other appropriate automated farms, hopper/furnace smelting, automatic doors, sorting. Begin with verified survival-buildable templates, then planning from desired function. Do not grant free blocks, assume unloaded machinery operates, or simplify simulation.

## 3. Infrastructure
Roads, house expansion, repairs, underground storage, bubble elevators, renewable tree farms, rail and canal routes, Nether transport and underground settlements. Track actual usage and maintain existing structures. Use dimension-specific routing.

## 4. Animals and mobs
Wolves, cats, horses, chest-equipped mules, bees, allays, curing zombie villagers, striders and villager profession/POI use.
Golem farm first: verify real spawn conditions in the current environment, real villager mechanics, water collection/iron drops and sustainable operation. Only after a clone-built farm passes construction and actual production tests, enable the separate active golem manufacturing behavior. Existing vanilla naturally spawned golems need not be disabled. Distinguish farm spawning from active block-built iron/snow golems.

## 5. Structure and boss exploration
All proposed vanilla sites (ocean monument, woodland mansion, ancient city, Nether fortress, bastion, End dragon/crystals, End city, Wither) AND generated structures of third-party mods. No hard-coded namespace allowlist. Existing Structures.tick already discovers registry-backed structures from visible chest positions and shares STRUCT coordinates; it merely marks proximity as visited. Extend recognition using observed structural markers and visible points inside loaded chunks; retain registry ID and dimension, avoid treating proximity as cleared. Add an expedition state machine: discovered -> preparation -> approach -> investigate/enter -> explore/handle threats -> recover loot -> safe return, with retry and retreat states; completion requires observed goals rather than a universal kill-all rule. Use optional tags/profiles for mod-specific clues, doors, puzzle blocks, bosses, protected sites, requirements. No forced chunk generation or omniscient search. For unknown mod mechanics, observe ordinary interactions and defer unsafe or unsupported operations rather than falsely report success. Test a custom namespaced datapack structure and representative actual external mods separately.

## 6. Mining and resources
Branch mining, Fortune/Silk Touch choices, sponge drainage, lava handling, gravity blocks, mineshaft reuse, renewable resource management.

## 7. Society: only splitting and migration
Approved: migration in response to resource shortage or sustained danger; settlement splitting when growth strains capacity. Other package-7 proposals (trade posts, formal joint research/education, debates, diplomacy, alliances, ruin settlement, communal reserves) are NOT new implementation targets in this package. Do not remove previously existing functionality or unrelated knowledge-sharing requirements from other approved packages.
Use existing Bases, Expedition and WorkBoard where applicable. Evaluate candidate destinations using discovered supplies, terrain, danger and travel cost. Prepare supplies and escort dependents; move in stages, retain old base until new settlement is viable. Splitting must preserve population, ownership/team and actual inventory; no duplicated resources or despawn teleport. Track settlement membership and dimensions. Prevent oscillating migration with evidence-based triggers and hysteresis.

## 8. MOD machinery/items
Discover Forge item tags, recipes, item handlers and relevant capabilities, conservative interaction trials. Optional adapters for Create, Mekanism, AE2, magic mods and other installed mods. No direct dependency on absent mods; only interact via supported APIs and legitimate gameplay. GUI/energy/kinetic/magic mechanics may require explicit adapters. Real mod fixtures mandatory before compatibility claims.

## 9. Production planning
Reverse plan from a required item/structure using actual recipes, tags, tool requirements, transport and costs; handle cycles, missing inputs and failed tasks; reuse cached recipes and team work claims.

## 10. Imitation
Learn from observed player/clone use, construction, navigation and completed task sequences; generalize with context and share verified knowledge under existing approved learning policies. Do not copy private/unobserved inventory or inject items.

## Delivery and safeguards
Priority: generic structure discovery and exploration foundations, recipe/dependency planning, safe basic item actions; then automatic infrastructure and machinery, golem farm before active golem manufacturing; staged settlement migration/splitting. Parallel work is allowed when isolated. Preserve existing update rates, visual quality, real game mechanics, clone counts and mod compatibility. Measure 300/400 performance, test ordinary and modded scenarios, no premature release. This file is a scope decision, not evidence that new features have been implemented.
