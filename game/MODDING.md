# Java mods
Implement `Mod`; `BuiltInMods.java` is a working example. You get `Game`:
- `addBlock(name, pixels)`, `addTile`, `addOre`, `addButton`, `onNewWorld`, `get`, `set`, `inventory`
- Block fields: `unbreakable`, `glows`, `onUse`, `onBreak`, `onPlace`, `top/side/bottom`
- Lists: `breakRules`, `placeRules`, `ticks`, `heightHooks`, `decorators`
- Fields: `speed`, `jumpPower`, `gravity`, `reach`, `sky`

To make a mod file, add `mods/<name>/` with your `.java` files and a `mod.txt` holding the full class name. The GitHub build turns each folder into `<name>.bvmod`. Open that file on your device to install it.
Mods are not sandboxed. Only add ones you trust.

## Sounds, keys, HUD and textures
`addSound(name, bytes)` with `Block.sound`, `audio.play(name)`, `keyListeners` (Android key codes), `hudDraws`, `setTexture(id, top, side, bottom)`.
