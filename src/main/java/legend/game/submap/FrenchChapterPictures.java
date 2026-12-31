package legend.game.submap;

import legend.core.gpu.Bpp;
import legend.core.gte.MV;
import legend.core.renderer.Obj;
import legend.core.renderer.QuadBuilder;
import legend.core.renderer.QueuedModelStandard;
import legend.core.renderer.Texture;
import legend.core.renderer.Translucency;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;

import static legend.core.GameEngine.RENDERER;

/**
 * The French chapter titles, drawn again at eight times the size of the pictures on the discs. Same letters, same places, same six steps from sharp
 * to blurred. Made by us with a free font (see THIRD_PARTY.md), nothing comes from the discs.
 */
final class FrenchChapterPictures {
  private static final Logger LOGGER = LogManager.getFormatterLogger(FrenchChapterPictures.class);

  static final int CHAPTERS = 4;
  /** From sharp to blurred, like the first files of each chapter on the disc */
  static final int STEPS = 6;
  /** The second row of colours of the discs' pictures is this much darker than the first */
  static final float SHADOW = 12.0f / 31.0f;

  enum Style {
    /** The title once it is there */
    SOLID,
    /** The title while it comes and goes */
    GLOW,
    SHADOW_LIGHT,
    SHADOW_DARK,
  }

  private final Obj quad;
  /** Number then name: the sharp one with transparent edges, then the steps on black */
  private final Texture[][] textures = new Texture[2][STEPS + 1];

  private FrenchChapterPictures(final int chapter) throws IOException {
    try {
      for(int part = 0; part < 2; part++) {
        for(int i = 0; i <= STEPS; i++) {
          final String path = path(chapter, part == 0, i - 1);
          this.textures[part][i] = Texture.filteredPngBytes(path, bytes(path));
          this.textures[part][i].generateMipmaps();
        }
      }
    } catch(final IOException | RuntimeException e) {
      this.deleteTextures();
      throw e;
    }
    this.quad = new QuadBuilder("ChapterCardHd").bpp(Bpp.BITS_24).posSize(1.0f, 1.0f).uv(0.0f, 0.0f).uvSize(1.0f, 1.0f).build();
  }

  /** @return null if they cannot be read, the pictures of the disc are used then */
  static FrenchChapterPictures load(final int chapter) {
    try {
      return new FrenchChapterPictures(chapter);
    } catch(final IOException | RuntimeException e) {
      LOGGER.error("The chapter title stays as it is on the disc", e);
      return null;
    }
  }

  /** @param step -1 for the picture with transparent edges */
  static String path(final int chapter, final boolean number, final int step) {
    return "/french/chapters/" + (number ? "number" : "name") + chapter + (step < 0 ? "" : "-" + step) + ".png";
  }

  static byte[] bytes(final String path) throws IOException {
    try(final var in = FrenchChapterPictures.class.getResourceAsStream(path)) {
      if(in == null) {
        throw new IOException(path + " is missing");
      }
      return in.readAllBytes();
    }
  }

  void queue(final boolean number, final Style style, final int step, final MV transforms, final float brightness) {
    final boolean shadow = style == Style.SHADOW_LIGHT || style == Style.SHADOW_DARK;
    final QueuedModelStandard model = RENDERER.queueOrthoModel(this.quad, transforms, QueuedModelStandard.class)
      .vertices(0, 4)
      .texture(this.textures[number ? 0 : 1][style == Style.SOLID ? 0 : step + 1])
      .monochrome(shadow ? brightness * SHADOW : brightness);

    switch(style) {
      case SOLID -> model.useTextureAlpha().translucency(Translucency.HALF_B_PLUS_HALF_F);
      case GLOW, SHADOW_LIGHT -> model.translucency(Translucency.B_PLUS_F);
      case SHADOW_DARK -> model.translucency(Translucency.B_MINUS_F);
    }
  }

  void delete() {
    this.quad.delete();
    this.deleteTextures();
  }

  private void deleteTextures() {
    for(final Texture[] part : this.textures) {
      for(final Texture texture : part) {
        if(texture != null) {
          texture.delete();
        }
      }
    }
  }
}
