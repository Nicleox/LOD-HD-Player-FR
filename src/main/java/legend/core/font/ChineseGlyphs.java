package legend.core.font;

import it.unimi.dsi.fastutil.chars.Char2ObjectMap;
import it.unimi.dsi.fastutil.chars.Char2ObjectOpenHashMap;

/**
 * The characters of one of the game's fonts, with those it takes from the Chinese fonts. They can all be looked up, but only the font's own are listed.
 * <p>
 * Mods that draw the game's letters themselves make a picture of everything that is listed, and expect it in the order that {@link Font#init} uses.
 * With thousands of Chinese characters in the list, that picture would be too large for any graphics card.
 */
class ChineseGlyphs extends Char2ObjectOpenHashMap<Glyph> {
  private final Char2ObjectMap<Glyph> borrowed = new Char2ObjectOpenHashMap<>();

  /** A character of another font hides the font's own */
  @Override
  public Glyph put(final char chr, final Glyph glyph) {
    return glyph.source == null ? super.put(chr, glyph) : this.borrowed.put(chr, glyph);
  }

  @Override
  public Glyph putIfAbsent(final char chr, final Glyph glyph) {
    return this.containsKey(chr) ? this.get(chr) : this.put(chr, glyph);
  }

  @Override
  public Glyph get(final char chr) {
    final Glyph glyph = this.borrowed.get(chr);
    return glyph == null ? super.get(chr) : glyph;
  }

  @Override
  public boolean containsKey(final char chr) {
    return this.borrowed.containsKey(chr) || super.containsKey(chr);
  }
}
