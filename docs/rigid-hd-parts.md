# HD shapes for birds and blown leaves (Developer Documentation)

Small creatures on the discs are not skinned characters: each piece is rigid and the animation only moves the pieces. They keep their native animation, scripts, lighting and depth. Only the shape of each piece is replaced, in that piece's own space.

- `HdRigidParts` reads `src/main/resources/legend/game/tmd/rigid/<SHA-256 of the native model>.parts.gz` when a model is loaded.
- It follows the **Play HD** / **Play Native** choice. A missing or damaged file, or another number of pieces, leaves the original in place.
- Shapes are closed, opaque and coloured by vertex. They need no texture, so a texture override has no effect on them.
- A script can hide pieces. The flying crow is also the perched crow: the game hides its four wing pieces, so its body carries the folded wings.

| Model | Pieces | Where it is first seen |
| --- | --- | --- |
| `fa2168f4` perched crow | 32 | Seles, cut 10 |
| `cf74c8c8` crow | 5 | Seles, cut 12 |
| `c83b3524` seven small birds | 35 | Forest, cut 7 |
| `1de18607` twenty dead leaves | 20 | Above Seles, cut 9 |
| `7600bd87` dove | 5 | Cut 38 |
| `b15086be` soldier | 16 | Forest, cut 7 |
| `f3379613` Master Tasman | 18 | Seles, cut 12 |

The soldier and Tasman also have a skinned NPC package, which is what the player sees. Their files here give that package a finer sword, since a sword is a rigid accessory the package leaves to the original, and cover the actors that no NPC rule may replace.

## The dragon of the first forest

The green dragon of cuts 677, 703 and 704 (`1f01d97a`, 53 pieces) has no file here. In HD, `RoundedActors` has `TmdSmoother` round the player's own copy while it is loaded, so its proportions, animations and textures are those of the discs, or of the 4K pack when it is there. The skinned model of `FeyrbrandFieldMod` steps aside: its manifest calls it a draft that was never accepted, and it only covered cuts 703 and 704.

## File format

Big-endian, gzip compressed: `LODP`, version `1`, piece count; then for each piece the vertex count, the index count, positions (3 floats), normals (3 signed bytes, 127 is 1), colours (3 unsigned bytes) and indices (unsigned shorts). Triangles are listed so that their normal points outwards in native space (Y down).

The shapes are original work made for this project. Run `studioUnitTest` after changing one: `HdRigidPartsTest` checks every shipped file.
