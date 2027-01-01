package legend.game.saves;

import legend.game.characters.CharacterData2c;
import legend.game.types.GameState52c;
import org.legendofdragoon.modloader.registries.RegistryId;

import javax.annotation.Nullable;

public interface SavedCharacter {
  CharacterData2c make(final GameState52c gameState);
  void render(final SavedGame savedGame, final int x, final int y);
  boolean inParty();

  /** Who this is, or null if the save does not say */
  @Nullable
  default RegistryId templateId() {
    return null;
  }
}
