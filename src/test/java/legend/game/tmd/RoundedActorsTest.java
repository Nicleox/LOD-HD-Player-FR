package legend.game.tmd;

import legend.game.submap.feyrbrand.FeyrbrandSkin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoundedActorsTest {
  @AfterEach
  void nativeAgain() {
    HdRigidParts.activate(false);
  }

  @Test
  void theDragonOfTheFirstForestIsRoundedInHdOnly() {
    assertFalse(RoundedActors.wanted(FeyrbrandSkin.NATIVE_SHA), "Play Native keeps the discs' shape");

    HdRigidParts.activate(true);
    assertTrue(RoundedActors.wanted(FeyrbrandSkin.NATIVE_SHA));
    assertTrue(RoundedActors.replaces(FeyrbrandSkin.NATIVE_SHA), "its old HD model steps aside");
  }

  @Test
  void theOthersWaitForThePlayersChoice() {
    HdRigidParts.activate(true);
    assertFalse(RoundedActors.wanted("0".repeat(64)));
    assertFalse(RoundedActors.wanted(null));
    assertFalse(RoundedActors.replaces(null));
  }
}
