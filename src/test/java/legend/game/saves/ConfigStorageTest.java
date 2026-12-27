package legend.game.saves;

import legend.game.modding.coremod.CoreMod;
import legend.game.modding.coremod.config.FrameSkipConfigEntry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.legendofdragoon.modloader.registries.Registry;
import org.legendofdragoon.modloader.registries.RegistryDelegate;
import org.legendofdragoon.modloader.registries.RegistryEntry;
import org.legendofdragoon.modloader.registries.RegistryId;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;

import static legend.core.GameEngine.REGISTRIES;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ConfigStorageTest {
  private static final RegistryId PAYLOAD_ID = new RegistryId("test", "payload");

  @Test
  void savesAndLoadsSettingsUnder100Kb(@TempDir final Path dir) throws Exception {
    final byte[] payload = pattern(1024);
    withConfigRegistry(entry -> {
      final Path file = dir.resolve("under.cfg");
      final ConfigCollection saved = new ConfigCollection(false);
      saved.setConfig(entry, payload);

      ConfigStorage.saveConfig(saved, ConfigStorageLocation.GLOBAL, file);

      assertEquals(expectedFileSize(payload.length), Files.size(file));
      assertEquals(1, listingCount(dir));

      final ConfigCollection loaded = new ConfigCollection(false);
      ConfigStorage.loadConfig(loaded, ConfigStorageLocation.GLOBAL, file);
      assertArrayEquals(payload, loaded.getConfig(entry));
    });
  }

  @Test
  void savesAndLoadsSettingsOver100Kb(@TempDir final Path dir) throws Exception {
    final byte[] payload = pattern(150 * 1024);
    withConfigRegistry(entry -> {
      final Path file = dir.resolve("over.cfg");
      final ConfigCollection saved = new ConfigCollection(false);
      saved.setConfig(entry, payload);

      ConfigStorage.saveConfig(saved, ConfigStorageLocation.GLOBAL, file);

      assertEquals(expectedFileSize(payload.length), Files.size(file));
      assertEquals(1, listingCount(dir));

      final ConfigCollection loaded = new ConfigCollection(false);
      ConfigStorage.loadConfig(loaded, ConfigStorageLocation.GLOBAL, file);
      assertArrayEquals(payload, loaded.getConfig(entry));
    });
  }

  @Test
  void readingBackExistingSettingsLeavesFileUnchanged(@TempDir final Path dir) throws Exception {
    final byte[] payload = pattern(512);
    withConfigRegistry(entry -> {
      final Path file = dir.resolve("existing.cfg");
      final ConfigCollection saved = new ConfigCollection(false);
      saved.setConfig(entry, payload);
      ConfigStorage.saveConfig(saved, ConfigStorageLocation.GLOBAL, file);

      final byte[] bytesBeforeLoad = Files.readAllBytes(file);
      final ConfigCollection loaded = new ConfigCollection(false);
      ConfigStorage.loadConfig(loaded, ConfigStorageLocation.GLOBAL, file);

      assertArrayEquals(payload, loaded.getConfig(entry));
      assertArrayEquals(bytesBeforeLoad, Files.readAllBytes(file));
    });
  }

  @Test
  void savingOverExistingFileReplacesCleanlyWithNoTempFiles(@TempDir final Path dir) throws Exception {
    final byte[] first = pattern(1024);
    final byte[] second = pattern(150 * 1024);
    withConfigRegistry(entry -> {
      final Path file = dir.resolve("replace.cfg");
      final ConfigCollection configs = new ConfigCollection(false);

      configs.setConfig(entry, first);
      ConfigStorage.saveConfig(configs, ConfigStorageLocation.GLOBAL, file);
      assertEquals(expectedFileSize(first.length), Files.size(file));

      configs.setConfig(entry, second);
      ConfigStorage.saveConfig(configs, ConfigStorageLocation.GLOBAL, file);
      assertEquals(expectedFileSize(second.length), Files.size(file));
      assertEquals(1, listingCount(dir));

      final ConfigCollection loaded = new ConfigCollection(false);
      ConfigStorage.loadConfig(loaded, ConfigStorageLocation.GLOBAL, file);
      assertArrayEquals(second, loaded.getConfig(entry));
    });
  }

  private static int expectedFileSize(final int payloadLength) {
    final int frameSkipIdLen = CoreMod.FRAME_SKIP_CONFIG.getId().toString().length();
    final int payloadIdLen = PAYLOAD_ID.toString().length();
    return 4
      + (3 + frameSkipIdLen + 4 + 1)
      + (3 + payloadIdLen + 4 + payloadLength);
  }

  private static byte[] pattern(final int length) {
    final byte[] data = new byte[length];
    for(int i = 0; i < length; i++) {
      data[i] = (byte)(i * 31 + 17);
    }
    return data;
  }

  private static long listingCount(final Path dir) throws IOException {
    try(final Stream<Path> s = Files.list(dir)) {
      return s.count();
    }
  }

  @SuppressWarnings("unchecked")
  private static void withConfigRegistry(final ThrowingConsumer body) throws Exception {
    final Field entriesField = Registry.class.getDeclaredField("entries");
    entriesField.setAccessible(true);

    final Map<RegistryId, RegistryEntry> entries = (Map<RegistryId, RegistryEntry>)entriesField.get(REGISTRIES.config);
    final Map<RegistryId, RegistryEntry> previous = new HashMap<>(entries);
    final RegistryDelegate<?> payloadDelegate = REGISTRIES.config.getEntry(PAYLOAD_ID);

    try {
      entries.clear();

      final FrameSkipConfigEntry frameSkip = new FrameSkipConfigEntry();
      setRegistry(frameSkip, REGISTRIES.config, CoreMod.FRAME_SKIP_CONFIG.getId());
      entries.put(CoreMod.FRAME_SKIP_CONFIG.getId(), frameSkip);

      final ConfigEntry<byte[]> payloadEntry = new ConfigEntry<>(
        new byte[0],
        ConfigStorageLocation.GLOBAL,
        ConfigCategory.OTHER,
        bytes -> bytes,
        bytes -> bytes
      );
      setRegistry(payloadEntry, REGISTRIES.config, PAYLOAD_ID);
      entries.put(PAYLOAD_ID, payloadEntry);

      CoreMod.FRAME_SKIP_CONFIG.clear();
      payloadDelegate.clear();

      body.accept(payloadEntry);
    } finally {
      entries.clear();
      entries.putAll(previous);
      CoreMod.FRAME_SKIP_CONFIG.clear();
      payloadDelegate.clear();
    }
  }

  private static void setRegistry(final RegistryEntry entry, final Registry<?> registry, final RegistryId id) throws ReflectiveOperationException {
    final Method method = RegistryEntry.class.getDeclaredMethod("setRegistry", Registry.class, RegistryId.class);
    method.setAccessible(true);
    method.invoke(entry, registry, id);
  }

  @FunctionalInterface
  private interface ThrowingConsumer {
    void accept(ConfigEntry<byte[]> entry) throws Exception;
  }
}
