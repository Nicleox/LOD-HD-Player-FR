# NPC replacements (Developer Documentation)

> **Status:** `v0.1.8-beta` and earlier ship no NPC packages. `v0.1.9-beta` is the first release with built-in NPCs: three HD farmers. `v0.2.0-beta` and later have 25 HD villagers.

**Play HD** can replace field NPCs from three sources. Party actors and specialized built-ins remain protected.

| Source | Location | Who changes it |
| --- | --- | --- |
| User rules | `state/user-npc-packages` | The player, with LOD Character Studio. Updates leave this folder alone. |
| Built-in batches | `runtime/assets/npc/<batch>`, listed in `npc_batches` in the release catalog | The release |
| Sculptures (French version only) | `src/main/resources/legend/game/npc/sculptures`, in the engine itself | The engine |

- If any user rule matches an actor, it decides, whatever its scope. **Use default** keeps the original actor.
- An actor with no matching user rule uses the built-in NPC or the sculpture, if there is one. Disabling all NPC rules, or a user registry that fails validation, also leaves the built-in NPCs on.
- **Play Native** uses neither source and always shows the original actors.
- Each rule matches the actor's exact model and verified retail texture. If a package cannot be loaded or drawn, the game draws the original actor.
- Built-in NPCs write nothing into `state`, and receipts cover user rules only.
- All of them are separate from HD Backgrounds, which stay in their own provider files.

## User rules

Create a test package at `state/user-npc-packages/<id>/manifest.json` with `{"schema":"npc-dry-run-package-v1","id":"<id>"}`. Use a lowercase package ID such as `test-villager`. A test package holds no model, so its actor stays original; Studio pins the manifest bytes when saving a rule.

Author a rule from the live actor inspector, Native Actor Library, or Scene Explorer. An NPC that is already drawn in HD by a built-in or user package can be given a new rule. Live selections with a proven placement default to **Placed actor**; offline selections default to **Scene**. Inspect all matching catalog rows before choosing **Global appearance**. Global appearance requires both the model and the verified retail texture to match.

Use **Replacements → NPCs** to inspect the winning rule and matching rules for the last recorded actor, choose **Use default**, roll back to the previous revision, or disable all NPC rules. Relaunch Play HD after editing the registry. A receipt clears when the matching actor leaves or its appearance no longer matches.

## A character who does not only stand

An HD body normally stands and walks with the shared gaits, and the original is drawn whenever the actor bends, kneels or lies down. A story character such as Plos limps, falls and stays on the ground. Add `"followOriginal": true` at the end of `profile.json` for such a body: it then takes every motion from the original's parts and stays HD in every pose. Check the body against all of the actor's clips first. Older versions refuse a profile with this field and draw the original.

A character who only sits or lies can have both legs inside his hip part, as the wounded Plos does. Declare all six leg roles in `missingRoles` (`LeftUpLeg` carried by `Hips`, `LeftLeg` by `LeftUpLeg`, `LeftFoot` by `LeftLeg`, and the same on the right) together with `followOriginal`. The legs then move with the hips. Sculpt them in the seated pose, and keep the leg joints of the HD skeleton below the hips, without weights. The automatic and inspection routes of the Studio analysis still refuse such a body, because its legs never move.

Plos is no longer reserved: he follows the NPC rules, unless `plos.assetDir` starts the separate module written for him.

## Add a built-in batch

A batch needs no Java changes. Prepare the packages and rules in Studio in a separate state folder, check them in the game, then run:

```
python -I tools/release/add_npc_batch.py <state folder> <batch name> <packages folder>
```

The tool checks every package, copies the batch to `<packages folder>/<batch>`, and adds the file hashes and rules to `release-catalog-v1.json`. Commit the catalog. Model files are not stored in Git; give the packages folder to the release builder with `--npc-packages`.

The release preflight checks every built-in file against the catalog. Package IDs must be unique across batches, and rules that conflict stop the HD preflight, so run `studioUnitTest` after adding a batch.

## Add a sculpture to the engine

The French version brings eight models for seven characters of Seles and the first forest that the original project does not have. They are original work made for it: sizes, joints and mean colours were measured on the discs, and no mesh or picture comes from them. They lie in the engine, because the release assets are downloaded from the original project and checked against its own list.

Put `manifest.json`, `profile.json` and `source.glb` in `src/main/resources/legend/game/npc/sculptures/<package ID>`, then add the rule to `rules.json` in the same folder. A package ID or an appearance that a built-in batch already uses stops the HD start, so add the ID to `FrenchSculptedNpcsTest` and run `frenchTest`. Then run `python3 tools/french/formes_hd.py`: the archive only takes the shapes in that list.
