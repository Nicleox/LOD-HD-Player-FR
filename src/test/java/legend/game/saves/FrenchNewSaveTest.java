package legend.game.saves;

import legend.game.modding.coremod.CoreMod;
import legend.game.types.GameState52c;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.legendofdragoon.modloader.registries.Registry;
import org.legendofdragoon.modloader.registries.RegistryEntry;
import org.legendofdragoon.modloader.registries.RegistryId;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static legend.core.GameEngine.REGISTRIES;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Runs with -Dlod.discs=french. The saves are made up, and this engine can't read any of them. */
class FrenchNewSaveTest {
  private static final byte[] UNREADABLE = {'D', 'S', 'z', 'z', 1, 2, 3, 4, 5};
  private static final byte[] NEW = {'D', 'S', 'a', 'a', 0x34, 0x12, 0, 0};

  @TempDir
  private Path dir;
  private final SaveManager manager = new SaveManager(SaveVersion.V10, (name, data, offset, campaignType, engineState, gameState) -> data.writeInt(offset, 0x1234));
  private final GameState52c state = new GameState52c();

  /** A campaign only needs the setting that has its name */
  @BeforeEach
  @SuppressWarnings("unchecked")
  void campaign() throws Exception {
    final var entries = Registry.class.getDeclaredField("entries");
    entries.setAccessible(true);
    final var setRegistry = RegistryEntry.class.getDeclaredMethod("setRegistry", Registry.class, RegistryId.class);
    setRegistry.setAccessible(true);
    final RegistryEntry name = new CampaignNameConfigEntry();
    setRegistry.invoke(name, REGISTRIES.config, CoreMod.CAMPAIGN_NAME.getId());
    ((Map<RegistryId, RegistryEntry>)entries.get(REGISTRIES.config)).put(CoreMod.CAMPAIGN_NAME.getId(), name);

    Files.write(this.dir.resolve("seles_1.dsav"), UNREADABLE);
    this.state.campaign = Campaign.load(this.manager, this.dir);
  }

  @AfterEach
  @SuppressWarnings("unchecked")
  void restore() throws Exception {
    final var entries = Registry.class.getDeclaredField("entries");
    entries.setAccessible(true);
    ((Map<RegistryId, RegistryEntry>)entries.get(REGISTRIES.config)).remove(CoreMod.CAMPAIGN_NAME.getId());
    CoreMod.CAMPAIGN_NAME.clear();
  }

  private List<String> saves() throws Exception {
    try(final Stream<Path> found = Files.list(this.dir)) {
      return found.map(file -> file.getFileName().toString()).sorted().toList();
    }
  }

  /** What a quick save does */
  private Path quickSave() throws Exception {
    return this.manager.newSave(this.manager.generateSaveName(this.state.campaign.loadAllSaves(), "Seles"), null, null, this.state);
  }

  @Test
  void aQuickSaveLeavesASaveThatThisEngineCannotReadAlone() throws Exception {
    assertArrayEquals(NEW, Files.readAllBytes(this.quickSave()));
    assertArrayEquals(NEW, Files.readAllBytes(this.quickSave()));
    assertArrayEquals(UNREADABLE, Files.readAllBytes(this.dir.resolve("seles_1.dsav")));
    assertEquals(List.of("seles_1.dsav", "seles_1_2.dsav", "seles_1_3.dsav"), this.saves());
  }

  @Test
  void aNewSaveUsesItsOwnNameIfThatIsFree() throws Exception {
    assertEquals("bale_1.dsav", this.manager.newSave("Bale 1", null, null, this.state).getFileName().toString());
  }

  @Test
  void aSaveThatThePlayerChoseIsStillReplaced() throws Exception {
    this.manager.overwriteSave("seles_1", "Seles 1", null, null, this.state);
    assertArrayEquals(NEW, Files.readAllBytes(this.dir.resolve("seles_1.dsav")));
    assertEquals(List.of("seles_1.dsav"), this.saves());
  }
}
