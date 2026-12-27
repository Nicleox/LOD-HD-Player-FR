package legend.game.i18n;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ChineseScriptTest {
  @Test
  void theFirstLanguageThatIsKnownCounts() {
    assertEquals(ChineseScript.TRADITIONAL, ChineseScript.initial("tw", "zh", "zh", "zh-CN"));
    assertEquals(ChineseScript.SIMPLIFIED, ChineseScript.initial("zh", "tw", "tw", "zh-TW"));
    assertEquals(ChineseScript.TRADITIONAL, ChineseScript.initial("", "tw", "zh", "zh-CN"));
    assertEquals(ChineseScript.TRADITIONAL, ChineseScript.initial("", null, "tw", "zh-CN"));
    assertEquals(ChineseScript.SIMPLIFIED, ChineseScript.initial("", null, "", "zh-CN"));
    assertEquals(ChineseScript.SIMPLIFIED, ChineseScript.initial());
  }

  /** The same as the Setup program, see Player-Text.ps1 */
  @Test
  void taiwanHongKongAndMacauAreTraditional() {
    for(final String language : new String[] {"tw", "zh-TW", "zh-Hant-TW", "zh-HK", "zh-MO", "ZH-tw"}) {
      assertEquals(ChineseScript.TRADITIONAL, ChineseScript.initial(language), language);
    }
    for(final String language : new String[] {"zh", "zh-CN", "zh-Hans-HK", "zh-SG", "en-US", "ja-JP", "twi"}) {
      assertEquals(ChineseScript.SIMPLIFIED, ChineseScript.initial(language), language);
    }
  }

  @Test
  void readsTheLanguageOfTheSetupProgram(@TempDir final Path home) throws IOException {
    assertEquals("", ChineseScript.setupLanguage(null));
    assertEquals("", ChineseScript.setupLanguage(home.toString()));

    final Path file = Files.createDirectory(home.resolve("LOD HD Player Chinese Setup")).resolve("install.json");
    Files.writeString(file, "\ufeff{\"root\":\"C:\\\\Games\",\"shortcut\":\"\",\"language\":\"tw\"}");
    assertEquals("tw", ChineseScript.setupLanguage(home.toString()));
    Files.writeString(file, "{\"root\":\"C:\\\\Games\"}");
    assertEquals("", ChineseScript.setupLanguage(home.toString()));
    Files.writeString(file, "damaged");
    assertEquals("", ChineseScript.setupLanguage(home.toString()));
  }

  @Test
  void filesOfEachLanguage() {
    assertEquals("menus.lang", ChineseScript.SIMPLIFIED.fileName("menus.lang"));
    assertEquals("menus-tw.lang", ChineseScript.TRADITIONAL.fileName("menus.lang"));
    assertEquals(ChineseScript.TRADITIONAL, ChineseScript.SIMPLIFIED.other());
    assertEquals(ChineseScript.SIMPLIFIED, ChineseScript.TRADITIONAL.other());
  }

  @Test
  void neverTraditionalWithoutTheChineseDiscs() {
    assertFalse(ChineseScript.traditional());
  }
}
