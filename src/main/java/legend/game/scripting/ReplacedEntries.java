package legend.game.scripting;

import org.legendofdragoon.scripting.tokens.Data;
import org.legendofdragoon.scripting.tokens.LodString;
import org.legendofdragoon.scripting.tokens.PointerTable;
import org.legendofdragoon.scripting.tokens.Script;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * If code uses a label as a table, script-recompiler 0.7.11 puts one there even if the label doesn't have any pointers. Some retail scripts
 * have unused code like that, which refers to their first text or message box size. It would lose a word, and the text would move.
 */
final class ReplacedEntries {
  private ReplacedEntries() { }

  private static final Pattern DATA = Pattern.compile("data\\s+(-?)(0x[a-f\\d]{1,8}|\\d{1,10})\\b.*", Pattern.CASE_INSENSITIVE);

  /** Puts back what was in the place of tables without pointers */
  static void restore(final Script script, final String source) {
    for(int i = 0; i < script.entries.length; i++) {
      if(!(script.entries[i] instanceof final PointerTable table) || table.labels.length != 0) {
        continue;
      }

      // A text is in the list once for every word
      if(i + 1 < script.entries.length && script.entries[i + 1] instanceof final LodString text && text.address == i * 4) {
        script.entries[i] = text;
        continue;
      }

      final Integer value = dataAt(source, script.labels.getOrDefault(i * 4, List.of()));
      if(value != null) {
        script.entries[i] = new Data(i * 4, value);
      }
    }
  }

  /** The number on the line after any of these labels */
  private static Integer dataAt(final String source, final List<String> labels) {
    for(final String label : labels) {
      final Matcher matcher = Pattern.compile("(?m)^\\s*" + Pattern.quote(label) + ":\\s*$").matcher(source);

      if(matcher.find()) {
        final String next = source.substring(matcher.end()).lines().map(String::strip).filter(line -> !line.isEmpty() && !line.endsWith(":")).findFirst().orElse("");
        final Matcher data = DATA.matcher(next);

        if(data.matches()) {
          final int value = (int)(long)Long.decode(data.group(2));
          return data.group(1).isEmpty() ? value : -value;
        }
      }
    }

    return null;
  }
}
