# HD shapes for birds, blown leaves and the first dragon (Developer Documentation)

Birds, leaves and some monsters on the discs are not skinned characters: each piece is rigid and the animation only moves the pieces. They keep their native animation, scripts, lighting and depth. Only the shape of each piece is replaced, in that piece's own space.

- `HdRigidParts` reads `src/main/resources/legend/game/tmd/rigid/<SHA-256 of the native model>.parts.gz` when a model is loaded.
- It follows the **Play HD** / **Play Native** choice. A missing or damaged file, or another number of pieces, leaves the original in place.
- Shapes are closed and opaque. Version 1 is coloured by vertex and needs no texture, so a texture override has no effect on it. Version 2 is painted: a PNG with the same name lies next to the file.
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

The green dragon of cuts 677, 703 and 704 (`1f01d97a`, 53 pieces, also in cut 503) is painted. It is an original sculpture: each piece is a few closed shells described by formulas (overlapping plates, limbs with four edges, horns, claws), and only the sizes, the joints and the mean colours were measured on the disc. No vertex or picture of the discs or of a texture pack is in it. About 244,000 triangles, 10 MB with its picture.

- The two ends of every limb are round and sink into each other, so that no gap opens when it bends.
- Cut 677 splits the dragon between three actors, drawn twice as large, and its script hides the other pieces of each. So a face may only be left out when it is buried in those groups too.
- The paint carries the relief (scales, cracks, plate edges). The vertex colours carry a soft sky light and the hollows between pieces, averaged over fifteen poses of the three scenes. The game adds its own lighting to both.
- `HdRigidPictures` decodes the picture while the map loads, away from the thread that draws. The actors that have the same model share one texture, which is freed with the last of them.
- `UserNpcReplacement.replacesAppearance` refuses a pack's texture for this model, since it does not fit the new coordinates. The skinned draft of `FeyrbrandFieldMod` steps aside. **Play Native** keeps the model of the discs.
- A picture that cannot be read leaves the original in place, with the textures of the discs.

## File format

Big-endian, gzip compressed: `LODP`, version, piece count; then for each piece the vertex count, the index count, positions (3 floats), normals (3 signed bytes, 127 is 1), colours (3 unsigned bytes), in version 2 the place in the picture (2 unsigned shorts, 65535 is 1, from the top left) and indices (unsigned shorts). Triangles are listed so that their normal points outwards in native space (Y down).

| Version | Colours | Picture |
| --- | --- | --- |
| `1` | 255 is 1 | none |
| `2` | multiply the picture, 128 is 1, so a vertex can also brighten it | `<SHA-256>.png`, up to 4096 x 4096, drawn with smaller copies |

The shapes are original work made for this project. Run `studioUnitTest` after changing one: `HdRigidPartsTest` checks every shipped file.
