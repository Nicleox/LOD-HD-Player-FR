package legend.game.tmd;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;

class RoundedActorsTest {
  @AfterEach
  void nativeAgain() {
    HdRigidParts.activate(false);
  }

  @Test
  void roundingWaitsForThePlayersChoice() {
    assertFalse(RoundedActors.wanted());

    HdRigidParts.activate(true);
    assertFalse(RoundedActors.wanted());
  }
}
