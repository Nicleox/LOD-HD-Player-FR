package legend.game.unpacker.scripts;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

import static legend.core.GameEngine.SCRIPTS;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Runs with -Dlod.discs=french. Some scripts have code for a table that they don't have: it uses the address of the first text or size as
 * one. The assembler puts an empty table there, which replaces a word and moves the text.
 */
class FrenchScriptTablesTest {
  private static final String CODE = "entrypoint :START\nSTART:\nmemcpy 0x1, inl[:TABLE[:TABLE[stor[8]]]], stor[9]\nmemcpy 0x1, inl[:%s[:%s[stor[8]]]], stor[9]\nreturn\nTABLE:\nrel :TEXT\nrel :SIZE\nTEXT:\ndata str[ab]\nSIZE:\ndata 0x7\ndata 0x1\n";

  private static IntBuffer assemble(final String label) {
    return ByteBuffer.wrap(SCRIPTS.assemble("test", CODE.formatted(label, label))).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
  }

  /** The two pointers, the text and the size */
  private static void check(final IntBuffer script) {
    final int text = script.limit() - 4;
    assertEquals(2, script.get(text - 2), "pointer to the text");
    assertEquals(4, script.get(text - 1), "pointer to the size");
    assertEquals(assemble("TABLE").get(text), script.get(text), "text");
    assertEquals(0xa0ff, script.get(text + 1) & 0xffff, "end of the text");
    assertEquals(7, script.get(text + 2), "width");
    assertEquals(1, script.get(text + 3), "height");
  }

  @Test
  void keepsATextThatIsUsedAsATable() {
    check(assemble("TEXT"));
  }

  @Test
  void keepsASizeThatIsUsedAsATable() {
    check(assemble("SIZE"));
  }

  @Test
  void realTablesAreNotChanged() {
    check(assemble("TABLE"));
  }
}
