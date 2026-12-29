package legend.game.saves;

import legend.game.saves.serializers.V10Serializer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Runs with -Dlod.discs=french, in a directory without saves */
class FrenchCampaignNameTest {
  @Test
  void suggestsAFrenchName() {
    assertEquals("Nouvelle campagne", new SaveManager(SaveVersion.V10, V10Serializer::toV10).generateCampaignName());
  }
}
