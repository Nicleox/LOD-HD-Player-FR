package legend.game.inventory;

import legend.core.gte.MV;
import legend.core.memory.types.IntRef;
import legend.core.tags.MapTag;
import legend.game.additions.AdditionHits80;
import legend.game.characters.CharacterData2c;
import legend.game.characters.CharacterTemplate;
import legend.game.characters.Element;
import legend.game.characters.ElementSet;
import legend.game.characters.FractionalStatModConfig;
import legend.game.characters.FractionalStatModType;
import legend.game.characters.LevelUpActions;
import legend.game.characters.StatCollection;
import legend.game.characters.UnaryStatModConfig;
import legend.game.characters.UnaryStatModType;
import legend.game.characters.VitalsStatType;
import legend.game.combat.bent.PlayerBattleEntity;
import legend.game.saves.SavedCharacter;
import legend.game.textures.Image;
import legend.game.types.EquipmentSlot;
import legend.game.types.GameState52c;
import legend.game.unpacker.FileData;
import legend.lodmod.LodMod;
import org.junit.jupiter.api.Test;
import org.legendofdragoon.modloader.registries.Registry;
import org.legendofdragoon.modloader.registries.RegistryDelegate;
import org.legendofdragoon.modloader.registries.RegistryEntry;
import org.legendofdragoon.modloader.registries.RegistryId;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import static legend.core.GameEngine.REGISTRIES;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EquipmentTest {
  @Test
  void zeroValueEquipmentRemovesStaleModsOnUnequip() throws ReflectiveOperationException {
    withStatRegistries(() -> {
      final CharacterData2c character = makeCharacter();
      final RegistryId itemId = new RegistryId("test", "ring");
      final RegistryId otherId = new RegistryId("test", "other");
      final Equipment zeroRing = makeEquipment(itemId, 0, 0, 0);

      character.stats.getStat(LodMod.HP_STAT.get()).addMod(itemId, LodMod.FRACTIONAL_STAT_MOD_TYPE.get().make(new FractionalStatModConfig().percent(25).permanent()));
      character.stats.getStat(LodMod.MP_STAT.get()).addMod(itemId, LodMod.FRACTIONAL_STAT_MOD_TYPE.get().make(new FractionalStatModConfig().percent(20).permanent()));
      character.stats.getStat(LodMod.SPEED_STAT.get()).addMod(itemId, LodMod.UNARY_STAT_MOD_TYPE.get().make(new UnaryStatModConfig().flat(10).permanent().contributesToOtherMods(true)));

      character.stats.getStat(LodMod.HP_STAT.get()).addMod(otherId, LodMod.FRACTIONAL_STAT_MOD_TYPE.get().make(new FractionalStatModConfig().percent(10).permanent()));
      character.stats.getStat(LodMod.MP_STAT.get()).addMod(otherId, LodMod.FRACTIONAL_STAT_MOD_TYPE.get().make(new FractionalStatModConfig().percent(10).permanent()));
      character.stats.getStat(LodMod.SPEED_STAT.get()).addMod(otherId, LodMod.UNARY_STAT_MOD_TYPE.get().make(new UnaryStatModConfig().flat(5).permanent()));

      zeroRing.onUnequip(character);

      assertFalse(character.stats.getStat(LodMod.HP_STAT.get()).hasMod(itemId));
      assertFalse(character.stats.getStat(LodMod.MP_STAT.get()).hasMod(itemId));
      assertFalse(character.stats.getStat(LodMod.SPEED_STAT.get()).hasMod(itemId));

      assertTrue(character.stats.getStat(LodMod.HP_STAT.get()).hasMod(otherId));
      assertTrue(character.stats.getStat(LodMod.MP_STAT.get()).hasMod(otherId));
      assertTrue(character.stats.getStat(LodMod.SPEED_STAT.get()).hasMod(otherId));

      assertEquals(110, character.stats.getStat(LodMod.HP_STAT.get()).getMax());
      assertEquals(55, character.stats.getStat(LodMod.MP_STAT.get()).getMax());
      assertEquals(45, character.stats.getStat(LodMod.SPEED_STAT.get()).get());
    });
  }

  @Test
  void zeroValueEquipmentUnequipWithoutModsIsNoOp() throws ReflectiveOperationException {
    withStatRegistries(() -> {
      final CharacterData2c character = makeCharacter();
      final Equipment zeroRing = makeEquipment(new RegistryId("test", "plain_ring"), 0, 0, 0);

      zeroRing.onUnequip(character);

      assertEquals(100, character.stats.getStat(LodMod.HP_STAT.get()).getMax());
      assertEquals(50, character.stats.getStat(LodMod.MP_STAT.get()).getMax());
      assertEquals(40, character.stats.getStat(LodMod.SPEED_STAT.get()).get());
    });
  }

  @Test
  void nonZeroEquipmentOnEquipThenOnUnequipRestoresStats() throws ReflectiveOperationException {
    withStatRegistries(() -> {
      final CharacterData2c character = makeCharacter();
      final RegistryId itemId = new RegistryId("test", "power_ring");
      final Equipment ring = makeEquipment(itemId, 20, 10, 5);

      ring.onEquip(character);
      assertEquals(120, character.stats.getStat(LodMod.HP_STAT.get()).getMax());
      assertEquals(55, character.stats.getStat(LodMod.MP_STAT.get()).getMax());
      assertEquals(45, character.stats.getStat(LodMod.SPEED_STAT.get()).get());

      ring.onUnequip(character);
      assertEquals(100, character.stats.getStat(LodMod.HP_STAT.get()).getMax());
      assertEquals(50, character.stats.getStat(LodMod.MP_STAT.get()).getMax());
      assertEquals(40, character.stats.getStat(LodMod.SPEED_STAT.get()).get());
    });
  }

  private static CharacterData2c makeCharacter() throws ReflectiveOperationException {
    final StatCollection stats = new StatCollection(LodMod.HP_STAT.get(), LodMod.MP_STAT.get(), LodMod.SPEED_STAT.get());
    stats.getStat(LodMod.HP_STAT.get()).setMaxRaw(100);
    stats.getStat(LodMod.HP_STAT.get()).setCurrent(100);
    stats.getStat(LodMod.MP_STAT.get()).setMaxRaw(50);
    stats.getStat(LodMod.MP_STAT.get()).setCurrent(50);
    stats.getStat(LodMod.SPEED_STAT.get()).setRaw(40);

    final CharacterTemplate template = new StubCharacterTemplate();
    setRegistry(template, REGISTRIES.characterTemplates, new RegistryId("test", "char"));
    return new CharacterData2c(null, template, stats);
  }

  private static Equipment makeEquipment(final RegistryId id, final int hpMult, final int mpMult, final int speed) throws ReflectiveOperationException {
    final Equipment equipment = new Equipment(
      0, 0, EquipmentSlot.ACCESSORY, null, new ElementSet(), new ElementSet(), 0,
      0, 0, 0, 0, hpMult, mpMult, 0,
      false, false, false, false,
      0, 0, 0, 0, 0,
      ItemIcon.RING, speed, 0, 0, 0, 0,
      0, 0, 0, 0, 0, 0
    );
    setRegistry(equipment, REGISTRIES.equipment, id);
    return equipment;
  }

  @SuppressWarnings("unchecked")
  private static void withStatRegistries(final ThrowingRunnable body) throws ReflectiveOperationException {
    final Field entriesField = Registry.class.getDeclaredField("entries");
    entriesField.setAccessible(true);

    final Map<RegistryId, RegistryEntry> statTypeEntries = (Map<RegistryId, RegistryEntry>)entriesField.get(REGISTRIES.statTypes);
    final Map<RegistryId, RegistryEntry> statModTypeEntries = (Map<RegistryId, RegistryEntry>)entriesField.get(REGISTRIES.statModTypes);
    final Map<RegistryId, RegistryEntry> prevStatTypes = new HashMap<>(statTypeEntries);
    final Map<RegistryId, RegistryEntry> prevStatModTypes = new HashMap<>(statModTypeEntries);

    final RegistryDelegate<?>[] delegates = {
      LodMod.HP_STAT,
      LodMod.MP_STAT,
      LodMod.SPEED_STAT,
      LodMod.FRACTIONAL_STAT_MOD_TYPE,
      LodMod.UNARY_STAT_MOD_TYPE,
    };

    try {
      putEntry(statTypeEntries, REGISTRIES.statTypes, LodMod.HP_STAT, new VitalsStatType());
      putEntry(statTypeEntries, REGISTRIES.statTypes, LodMod.MP_STAT, new VitalsStatType());
      putEntry(statTypeEntries, REGISTRIES.statTypes, LodMod.SPEED_STAT, new legend.game.characters.UnaryStatType());
      putEntry(statModTypeEntries, REGISTRIES.statModTypes, LodMod.FRACTIONAL_STAT_MOD_TYPE, new FractionalStatModType());
      putEntry(statModTypeEntries, REGISTRIES.statModTypes, LodMod.UNARY_STAT_MOD_TYPE, new UnaryStatModType());

      for(final RegistryDelegate<?> delegate : delegates) {
        delegate.clear();
      }

      body.run();
    } finally {
      statTypeEntries.clear();
      statTypeEntries.putAll(prevStatTypes);
      statModTypeEntries.clear();
      statModTypeEntries.putAll(prevStatModTypes);
      for(final RegistryDelegate<?> delegate : delegates) {
        delegate.clear();
      }
    }
  }

  private static void putEntry(final Map<RegistryId, RegistryEntry> entries, final Registry<?> registry, final RegistryDelegate<?> delegate, final RegistryEntry entry) throws ReflectiveOperationException {
    setRegistry(entry, registry, delegate.getId());
    entries.put(delegate.getId(), entry);
  }

  private static void setRegistry(final RegistryEntry entry, final Registry<?> registry, final RegistryId id) throws ReflectiveOperationException {
    final Method method = RegistryEntry.class.getDeclaredMethod("setRegistry", Registry.class, RegistryId.class);
    method.setAccessible(true);
    method.invoke(entry, registry, id);
  }

  @FunctionalInterface
  private interface ThrowingRunnable {
    void run() throws ReflectiveOperationException;
  }

  private static final class StubCharacterTemplate extends CharacterTemplate {
    @Override protected CharacterData2c makeCharacter(final GameState52c gameState) { return null; }
    @Override public SavedCharacter deserialize(final FileData data, final IntRef offset) { return null; }
    @Override public void serialize(final CharacterData2c character, final MapTag tag) { }
    @Override public SavedCharacter deserialize(final MapTag tag) { return null; }
    @Override public Image loadPortrait() { return null; }
    @Override public void renderTransformIcon(final CharacterData2c character, final PlayerBattleEntity bent, final MV transforms, final int frame) { }
    @Override public void applyLevelUp(final CharacterData2c character, @Nullable final LevelUpActions actions) { }
    @Override public void applyDragoonLevelUp(final CharacterData2c character, @Nullable final LevelUpActions actions) { }
    @Override public void checkUnlocks(final CharacterData2c character, final LevelUpActions actions) { }
    @Override public int getXpToNextLevel(final CharacterData2c character) { return 0; }
    @Override public int getDxpToNextLevel(final CharacterData2c character) { return 0; }
    @Override public Element getElement(final CharacterData2c character) { return null; }
    @Override public boolean hasDragoon(final CharacterData2c character) { return false; }
    @Override public AdditionHits80 getDragoonAddition(final CharacterData2c character) { return null; }
    @Override public CanEquip canEquip(final CharacterData2c character, final EquipmentSlot slot, final Equipment equipment) { return CanEquip.NORMAL; }
    @Override public Path getAttackSoundsPath(final CharacterData2c character, final PlayerBattleEntity bent) { return null; }
    @Override public Path getDragoonAttackSoundsPath(final CharacterData2c character, final PlayerBattleEntity bent) { return null; }
    @Override public Path getDragoonTransformSoundsPath(final CharacterData2c character, final PlayerBattleEntity bent) { return null; }
    @Override public Path getBattleModelPath(final CharacterData2c character, final PlayerBattleEntity bent) { return null; }
    @Override public Path getBattleTexturePath(final CharacterData2c character, final PlayerBattleEntity bent) { return null; }
    @Override public Path getBattleSoundsPath(final CharacterData2c character, final PlayerBattleEntity bent) { return null; }
    @Override public void loadWorldMapModel(final CharacterData2c character, final Consumer<List<FileData>> onLoad) { }
    @Override public CompletableFuture<List<FileData>> loadAttackAnimations(final CharacterData2c character, final PlayerBattleEntity bent) { return null; }
    @Override public int getWeaponTrailColour(final CharacterData2c character, final PlayerBattleEntity bent) { return 0; }
    @Override public int getSpellRingColour(final CharacterData2c character, final PlayerBattleEntity bent) { return 0; }
    @Override public int getParticleColour(final CharacterData2c character, final PlayerBattleEntity bent) { return 0; }
    @Override public int getLeftHandModelPart(final CharacterData2c character, final PlayerBattleEntity bent) { return 0; }
    @Override public int getRightHandModelPart(final CharacterData2c character, final PlayerBattleEntity bent) { return 0; }
    @Override public int getFootModelPart(final CharacterData2c character, final PlayerBattleEntity bent) { return 0; }
    @Override public int getWeaponModelPart(final CharacterData2c character, final PlayerBattleEntity bent) { return 0; }
    @Override public int getWeaponTrailVertexComponent(final CharacterData2c character, final PlayerBattleEntity bent) { return 0; }
    @Override public int getShadowSize(final CharacterData2c character, final PlayerBattleEntity bent) { return 0; }
    @Override public int getSpecialTransformStage(final CharacterData2c character, final PlayerBattleEntity bent) { return 0; }
    @Override public int getDragoonTransformDeff(final CharacterData2c character, final PlayerBattleEntity bent) { return 0; }
    @Override public int getDragoonAttackDeff(final CharacterData2c character, final PlayerBattleEntity bent) { return 0; }
    @Override public int getDragoonAttackSounds(final CharacterData2c character, final PlayerBattleEntity bent) { return 0; }
    @Override public int[] getSpBarColours(final int index) { return new int[0]; }
  }
}
