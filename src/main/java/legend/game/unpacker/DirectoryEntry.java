package legend.game.unpacker;

import legend.core.MathHelper;

import java.util.HashMap;

public record DirectoryEntry(String name, int entryLength, int sector, int length, boolean isDirectory, IsoReader reader, HashMap<String, DirectoryEntry> children) {
  public static DirectoryEntry fromArray(final IsoReader reader, final byte[] data, final int offset) {
    final int entryLength = data[offset];
    final int sector = MathHelper.getInt(data, offset +  2);
    final int length = MathHelper.getInt(data, offset + 10);
    final int flags = data[offset + 25];
    final boolean isDirectory = (flags & 0x2) != 0;

    final int nameLength = data[offset + 32];
    final String originalName = new String(data, offset + 33, nameLength);
    final String name;

    if("\0".equals(originalName)) {
      name = ".";
    } else if("\1".equals(originalName)) {
      name = "..";
    } else {
      name = originalName.contains(";") ? originalName.substring(0, originalName.lastIndexOf(';')) : originalName;

      if(!isFileName(name)) {
        throw new UnpackerException("The disc image has an unexpected file name: " + name);
      }
    }

    return new DirectoryEntry(name, entryLength, sector, length, isDirectory, reader, new HashMap<>());
  }

  /** The files are extracted under these names, so a modified image mustn't be able to choose a place outside the output */
  private static boolean isFileName(final String name) {
    return !name.isEmpty() && !".".equals(name) && !"..".equals(name) && name.chars().noneMatch(chr -> chr < ' ' || chr == '/' || chr == '\\' || chr == ':');
  }
}
