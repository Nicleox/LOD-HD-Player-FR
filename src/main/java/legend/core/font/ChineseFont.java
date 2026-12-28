package legend.core.font;

import it.unimi.dsi.fastutil.chars.Char2ObjectMap;
import it.unimi.dsi.fastutil.chars.Char2ObjectOpenHashMap;
import legend.core.gte.MV;
import legend.core.lang.I18nText;
import legend.core.renderer.QueuedModelStandard;
import legend.core.renderer.Texture;
import legend.core.renderer.Translucency;
import legend.game.unpacker.ChineseDiscs;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;

/**
 * Smooth characters for the Chinese discs and menus, from images made by tools/lang/chinese_font.py. They take up the same space on
 * screen as the characters of the disc font, which is used instead if the image can't be loaded. One image has the characters of the
 * discs, and another one those that aren't on them, nearly all for Traditional Chinese. They're only loaded when one of their characters is drawn.
 */
class ChineseFont extends Font {
  private static final Logger LOGGER = LogManager.getFormatterLogger(ChineseFont.class);

  static final String IMAGE = "/chinese/font.png";
  static final String TRADITIONAL_IMAGE = "/chinese/font-tw.png";
  // Same as in chinese_font.py
  static final int COLUMNS = 56;
  static final int SIZE = 64;
  static final int SPACING = 72;
  static final int IMAGE_WIDTH = COLUMNS * SPACING;
  static final int IMAGE_HEIGHT = imageHeight(ChineseDiscs.ROWS * ChineseDiscs.COLUMNS);

  /** The numbers in ordinary text, in the same style as those of the menus. Made by tools/lang/menu_labels.py. */
  static final String DIGITS_IMAGE = "/chinese/digits.png";
  static final String DIGITS = "0123456789";
  // Same as in menu_labels.py
  static final int DIGIT_SCALE = 8;
  static final int DIGIT_HEIGHT = 16;

  private final String image;
  private final int imageWidth;
  private final int imageHeight;
  private final Font fallback;
  private boolean failed;

  /** @param characters see {@link ChineseDiscs#characters()} */
  ChineseFont(final char[] characters, final Font discFont) {
    this(IMAGE, IMAGE_WIDTH, IMAGE_HEIGHT, glyphs(characters), discFont);
  }

  private ChineseFont(final String image, final int imageWidth, final int imageHeight, final Char2ObjectMap<Glyph> glyphs, final Font fallback) {
    super(Path.of(image.substring(1).replace('/', '-')), new I18nText("lod_core.font.invalid.name"), glyphs);
    this.image = image;
    this.imageWidth = imageWidth;
    this.imageHeight = imageHeight;
    this.fallback = fallback;
  }

  /** @param characters see {@link ChineseDiscs#traditionalCharacters()}. The disc font doesn't have them, so they'd be empty boxes. */
  static ChineseFont traditional(final String characters, final Font discFont) {
    return new ChineseFont(TRADITIONAL_IMAGE, IMAGE_WIDTH, imageHeight(characters.length()), traditionalGlyphs(characters), discFont);
  }

  /** @param fallback The font's own numbers */
  static ChineseFont digits(final Font fallback) {
    return new ChineseFont(DIGITS_IMAGE, DIGITS.length() * SPACING, DIGIT_HEIGHT * DIGIT_SCALE, digitGlyphs(), fallback);
  }

  static Char2ObjectMap<Glyph> digitGlyphs() {
    final Char2ObjectMap<Glyph> glyphs = new Char2ObjectOpenHashMap<>();

    for(int i = 0; i < DIGITS.length(); i++) {
      final char chr = DIGITS.charAt(i);
      final int width = chr == '1' ? 4 : 8;
      glyphs.put(chr, new Glyph(chr, i * SPACING, 0, width * DIGIT_SCALE, DIGIT_HEIGHT * DIGIT_SCALE, 0, 0, width, DIGIT_HEIGHT, true));
    }

    return glyphs;
  }

  static int imageHeight(final int cells) {
    return Math.ceilDiv(cells, COLUMNS) * SPACING;
  }

  static Char2ObjectMap<Glyph> traditionalGlyphs(final String characters) {
    final Char2ObjectMap<Glyph> glyphs = new Char2ObjectOpenHashMap<>();

    for(int i = 0; i < characters.length(); i++) {
      FontManager.addChineseGlyph(glyphs, characters.charAt(i), i % COLUMNS * SPACING, i / COLUMNS * SPACING, SIZE);
    }

    return glyphs;
  }

  static Char2ObjectMap<Glyph> glyphs(final char[] characters) {
    final Char2ObjectMap<Glyph> glyphs = new Char2ObjectOpenHashMap<>();

    for(int i = 0; i < ChineseDiscs.ROWS * ChineseDiscs.COLUMNS; i++) {
      final char character = characters[ChineseDiscs.code(i)];

      if(character != ChineseDiscs.NO_CHARACTER) {
        final int u = i % COLUMNS * SPACING;
        final int v = i / COLUMNS * SPACING;

        // Text from the discs uses private codes, the menus use Unicode
        FontManager.addChineseGlyph(glyphs, (char)(ChineseDiscs.FIRST_CHAR + i), u, v, SIZE);
        FontManager.addChineseGlyph(glyphs, character, u, v, SIZE);
      }
    }

    return glyphs;
  }

  static byte[] image(final String image) throws IOException {
    try(final InputStream stream = ChineseFont.class.getResourceAsStream(image)) {
      if(stream == null) {
        throw new IOException(image + " is missing");
      }

      return stream.readAllBytes();
    }
  }

  @Override
  protected Texture loadTexture(final String textureName, final String fontName) {
    final Texture texture;
    try {
      texture = Texture.filteredPngBytes(textureName, image(this.image));
    } catch(final IOException e) {
      throw new RuntimeException(e);
    }

    if(texture.width != this.imageWidth || texture.height != this.imageHeight) {
      texture.delete();
      throw new RuntimeException(this.image + " has the wrong size");
    }

    texture.generateMipmaps();
    return texture;
  }

  @Override
  public void init() {
    if(!this.failed) {
      try {
        super.init();
        return;
      } catch(final RuntimeException e) {
        LOGGER.error("Failed to load %s, using the original characters", this.image);
        LOGGER.error("", e);
        this.failed = true;
      }
    }

    this.fallback.init();
  }

  @Override
  public QueuedModelStandard queueChar(final char chr, final MV transforms) {
    if(this.failed) {
      return this.fallback.queueChar(chr, transforms);
    }

    return smooth(super.queueChar(chr, transforms));
  }

  /**
   * Blends the edges with what's behind them. Callers can still set another translucency or alpha. The alpha has to be set for the
   * edges to stay smooth with {@link Translucency#B_PLUS_F}.
   */
  static QueuedModelStandard smooth(final QueuedModelStandard model) {
    return model.translucency(Translucency.HALF_B_PLUS_HALF_F).alpha(1.0f).useTextureAlpha();
  }
}
