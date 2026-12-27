package legend.core.font;

import it.unimi.dsi.fastutil.chars.Char2ObjectMap;
import it.unimi.dsi.fastutil.chars.Char2ObjectOpenHashMap;
import legend.core.gte.MV;
import legend.core.lang.RawText;
import legend.core.renderer.QueuedModelStandard;
import legend.core.renderer.Texture;
import legend.core.renderer.Translucency;
import legend.game.unpacker.ChineseDiscs;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.awt.image.Raster;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Uses only the committed resources, no disc data */
class ChineseFontTest {
  private static final int CELLS = ChineseDiscs.ROWS * ChineseDiscs.COLUMNS;

  private static Font font(final Char2ObjectMap<Glyph> glyphs) {
    return new Font(Path.of("test.json"), new RawText("test"), glyphs);
  }

  @Test
  void imageHasEveryCharacterAndNothingBetweenThem() throws IOException {
    final char[] characters = ChineseDiscs.characters();
    final StringBuilder cells = new StringBuilder();
    for(int i = 0; i < CELLS; i++) {
      cells.append(characters[ChineseDiscs.code(i)]);
    }

    checkImage(ChineseFont.IMAGE, cells.toString());
    checkImage(ChineseFont.TRADITIONAL_IMAGE, ChineseDiscs.traditionalCharacters());
  }

  private static void checkImage(final String name, final String cells) throws IOException {
    final BufferedImage image = ImageIO.read(new ByteArrayInputStream(ChineseFont.image(name)));
    assertEquals(ChineseFont.IMAGE_WIDTH, image.getWidth());
    assertEquals(ChineseFont.imageHeight(cells.length()), image.getHeight());
    assertTrue(Math.max(image.getWidth(), image.getHeight()) <= 4096);

    final boolean[] drawn = new boolean[Math.ceilDiv(cells.length(), ChineseFont.COLUMNS) * ChineseFont.COLUMNS];
    boolean smooth = false;
    final Raster alpha = image.getAlphaRaster();
    for(int y = 0; y < image.getHeight(); y++) {
      for(int x = 0; x < image.getWidth(); x++) {
        final int a = alpha.getSample(x, y, 0);

        if(a != 0) {
          assertTrue(x % ChineseFont.SPACING < ChineseFont.SIZE && y % ChineseFont.SPACING < ChineseFont.SIZE, "Outside of the cells: " + x + ", " + y);
          drawn[y / ChineseFont.SPACING * ChineseFont.COLUMNS + x / ChineseFont.SPACING] = true;
          smooth |= a != 255;
        }
      }
    }
    assertTrue(smooth);

    for(int i = 0; i < drawn.length; i++) {
      final char character = i < cells.length() ? cells.charAt(i) : ChineseDiscs.NO_CHARACTER;
      assertEquals(character != ChineseDiscs.NO_CHARACTER && character != '\u3000', drawn[i], "Cell " + i + " " + character);
    }
  }

  /** The cells are in the order of the character tables, so the images have to be made again when those change */
  @Test
  void imagesWereMadeFromTheCurrentCharacterTables() throws Exception {
    checkTable(ChineseFont.IMAGE, "/chinese/characters.txt");
    checkTable(ChineseFont.TRADITIONAL_IMAGE, "/chinese/characters-tw.txt");
  }

  private static void checkTable(final String image, final String characters) throws Exception {
    final byte[] table;
    try(final var stream = ChineseFontTest.class.getResourceAsStream(characters)) {
      table = new String(stream.readAllBytes(), StandardCharsets.UTF_8).replaceAll("[\r\n]", "").getBytes(StandardCharsets.UTF_8);
    }

    final String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(table));
    assertTrue(new String(ChineseFont.image(image), StandardCharsets.ISO_8859_1).contains("characters\0" + hash), "Run tools/lang/chinese_font.py");
  }

  @Test
  void charactersTakeUpTheSameSpaceAsInTheDiscFont() throws IOException {
    final Font discFont = new FontManager().discFont();
    final Char2ObjectMap<Glyph> disc = new Char2ObjectOpenHashMap<>();
    font(disc).addMissing(discFont);
    final Char2ObjectMap<Glyph> chinese = ChineseFont.glyphs(ChineseDiscs.characters());

    for(final Glyph glyph : chinese.values()) {
      final Glyph other = disc.get(glyph.chr);
      assertEquals(List.of(other.x, other.y, other.w, other.h, other.colour), List.of(glyph.x, glyph.y, glyph.w, glyph.h, glyph.colour));
      assertEquals(ChineseFont.SIZE, glyph.texW);
      assertEquals(ChineseFont.SIZE, glyph.texH);

      // Both pictures have to show the same character
      final int discCell = other.texV / ChineseDiscs.SPACING * ChineseDiscs.COLUMNS + other.texU / ChineseDiscs.SPACING;
      final int cell = glyph.texV / ChineseFont.SPACING * ChineseFont.COLUMNS + glyph.texU / ChineseFont.SPACING;
      assertEquals(ChineseDiscs.characters()[ChineseDiscs.code(discCell)], ChineseDiscs.characters()[ChineseDiscs.code(cell)]);
    }
  }

  @Test
  void normalCharactersAreKeptAndTheDiscFontFillsTheGaps() throws IOException {
    final char[] characters = ChineseDiscs.characters();
    final Font discFont = new FontManager().discFont();
    final Font chinese = new ChineseFont(characters, discFont);

    final Char2ObjectMap<Glyph> glyphs = new Char2ObjectOpenHashMap<>();
    final Glyph letter = new Glyph('A', 0, 0, 8, 12, 0, 0, 8, 12, true);
    final Glyph times = new Glyph('\u00d7', 0, 0, 8, 12, 0, 0, 8, 12, true); // Also in the Chinese fonts
    glyphs.put('A', letter);
    glyphs.put('\u00d7', times);
    final Font main = font(glyphs);
    main.addMissing(chinese);
    main.addMissing(discFont);

    assertSame(letter, glyphs.get('A'));
    assertSame(times, glyphs.get('\u00d7'));
    assertNull(letter.source);
    assertEquals(8, main.charWidth('A'));

    int gaps = 0;
    for(int i = 0; i < CELLS; i++) {
      final char character = characters[ChineseDiscs.code(i)];
      final char code = (char)(ChineseDiscs.FIRST_CHAR + i);
      final boolean known = character != ChineseDiscs.NO_CHARACTER;
      assertSame(known ? chinese : discFont, glyphs.get(code).source, "Cell " + i);
      assertEquals(ChineseDiscs.SPACING - 1, main.charWidth(code));

      if(!known) {
        gaps++;
      } else if(character != '\u00d7') {
        assertSame(chinese, glyphs.get(character).source, "Character " + character);
        assertEquals(ChineseDiscs.SPACING - 1, main.charWidth(character));
      }
    }
    assertTrue(gaps > 0);
  }

  @Test
  void traditionalCharactersAreAddedAndNothingElseChanges() throws IOException {
    final String extra = ChineseDiscs.traditionalCharacters();
    final Font discFont = new FontManager().discFont();
    final Font traditional = ChineseFont.traditional(extra, discFont);

    final Char2ObjectMap<Glyph> glyphs = new Char2ObjectOpenHashMap<>();
    final Font main = font(glyphs);
    main.addMissing(new ChineseFont(ChineseDiscs.characters(), discFont));
    main.addMissing(discFont);
    final Char2ObjectMap<Glyph> before = new Char2ObjectOpenHashMap<>(glyphs);
    main.addMissing(traditional);

    before.forEach((chr, glyph) -> assertSame(glyph, glyphs.get(chr.charValue())));
    assertEquals(before.size() + extra.length(), glyphs.size(), "A character is in both tables, or twice in one");
    for(final char chr : extra.toCharArray()) {
      assertSame(traditional, glyphs.get(chr).source);
      assertEquals(ChineseDiscs.SPACING - 1, main.charWidth(chr));
    }
  }

  @Test
  void discFontIsUsedIfTheImageCannotBeLoaded() throws IOException {
    final List<String> calls = new ArrayList<>();
    final Font discFont = new Font(Path.of("disc.png"), new RawText("disc"), new Char2ObjectOpenHashMap<>()) {
      @Override
      public void init() {
        calls.add("init");
      }

      @Override
      public QueuedModelStandard queueChar(final char chr, final MV transforms) {
        calls.add("draw " + chr);
        return null;
      }
    };
    final int[] attempts = {0};
    final Font chinese = new ChineseFont(ChineseDiscs.characters(), discFont) {
      @Override
      protected Texture loadTexture(final String textureName, final String fontName) {
        attempts[0]++;
        throw new RuntimeException("Expected by the test");
      }
    };
    final Font main = font(new Char2ObjectOpenHashMap<>());
    main.addMissing(chinese);

    main.queueChar('\u9f99', new MV());
    main.queueChar('\u9a91', new MV());
    assertEquals(List.of("init", "draw \u9f99", "init", "draw \u9a91"), calls);
    assertEquals(1, attempts[0]);
  }

  /** Smooth edges need all three: blending, the image's alpha, and an alpha value for the additive battle text */
  @Test
  void edgesAreBlended() throws ReflectiveOperationException {
    final QueuedModelStandard model = new QueuedModelStandard(null, null, null, null);
    assertSame(model, ChineseFont.smooth(model));
    assertTrue(model.shouldRender(Translucency.HALF_B_PLUS_HALF_F));
    assertFalse(model.shouldRender(null));
    assertEquals(1.0f, field(model, "alpha"));
    assertEquals(true, field(model, "useTextureAlpha"));
  }

  /** Text must not move, so the numbers are as wide as those they replace */
  @Test
  void digitsKeepTheirWidth() throws java.io.IOException {
    final var digits = ChineseFont.digitGlyphs();
    assertEquals(10, digits.size());

    for(final String name : List.of("default.json", "smooth.json")) {
      final Font font = new FontManager().get(Path.of("gfx", "fonts", name));

      for(final Glyph digit : digits.values()) {
        assertEquals(font.charWidth(digit.chr), digit.w, name + ' ' + digit.chr);
        assertEquals(Font.CHAR_HEIGHT + 4, digit.h);
      }

      final Font only = font.only(ChineseFont.DIGITS);
      assertEquals(8, only.charWidth('0'));
      assertEquals(0, only.lineWidth("A"));

      font.replace(ChineseFont.digits(only));
      assertEquals(4, font.charWidth('1'));
      assertTrue(font.usesColour('1'));
      assertEquals(0, only.lineWidth("A"));
    }

    final var image = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(ChineseFont.image(ChineseFont.DIGITS_IMAGE)));
    assertEquals(10 * ChineseFont.SPACING, image.getWidth());
    assertEquals(ChineseFont.DIGIT_HEIGHT * ChineseFont.DIGIT_SCALE, image.getHeight());
  }

  /** Mods that draw the letters themselves make a picture of all that are listed, and find them by their place in the list */
  @Test
  void onlyTheOwnCharactersAreListed() throws ReflectiveOperationException, IOException {
    final var field = Font.class.getDeclaredField("glyphs");
    field.setAccessible(true);

    for(final String name : List.of("default.json", "smooth.json")) {
      final Path path = Path.of("gfx", "fonts", name);
      @SuppressWarnings("unchecked")
      final Char2ObjectMap<Glyph> original = (Char2ObjectMap<Glyph>)field.get(new FontManager().get(path, false));
      final Font font = new FontManager().get(path, true);
      @SuppressWarnings("unchecked")
      final Char2ObjectMap<Glyph> glyphs = (Char2ObjectMap<Glyph>)field.get(font);

      // The same characters in the same order as without the Chinese discs, and all of them in this font's own image
      assertEquals(original.values().stream().map(glyph -> glyph.chr).toList(), glyphs.values().stream().map(glyph -> glyph.chr).toList());
      assertTrue(glyphs.values().stream().allMatch(glyph -> glyph.source == null));

      // The picture that the HD dialogue of the 4K pack makes: 12 pixels for one of the game, 2048 wide, rows of 198. Common limits are 8192 and more.
      int rows = 1;
      int x = 3;
      for(final Glyph glyph : glyphs.values()) {
        final int width = glyph.w * 12 + 6;
        if(x + width > 2048) {
          rows++;
          x = 3;
        }
        x += width;
      }
      assertTrue(rows * 198 <= 4096, name + " needs " + rows + " rows");

      // The others can still be looked up
      final char chinese = '\u9f99';
      assertTrue(glyphs.containsKey(chinese));
      assertTrue(font.usesColour(chinese));
      assertEquals(ChineseDiscs.SPACING - 1, font.charWidth(chinese));
      for(int i = 0; i < CELLS; i++) {
        assertTrue(glyphs.get((char)(ChineseDiscs.FIRST_CHAR + i)).source != null, "Cell " + i);
      }
      for(final char chr : (ChineseDiscs.traditionalCharacters() + ChineseFont.DIGITS).toCharArray()) {
        assertTrue(glyphs.get(chr).source != null, "Character " + chr);
      }

      assertNull(glyphs.get('A').source);
      assertEquals(original.get('A').w, font.charWidth('A'));
    }
  }

  @Test
  void nothingChangesWithoutTheChineseDiscs() {
    assertFalse(ChineseDiscs.enabled());
    final Font font = new FontManager().get(Path.of("gfx", "fonts", "smooth.json"));
    assertTrue(font.usesColour('A'));
    assertFalse(font.usesColour('\u9f99'));
    assertFalse(font.usesColour(ChineseDiscs.FIRST_CHAR));
    assertEquals(12, Font.LINE_HEIGHT);
  }

  private static Object field(final QueuedModelStandard model, final String name) throws ReflectiveOperationException {
    final var field = QueuedModelStandard.class.getDeclaredField(name);
    field.setAccessible(true);
    return field.get(model);
  }
}
