package legend.game.wmap;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WmapStaticsSelesTest {
  @Test
  void selesRearEntranceUsesCut10Scene9() {
    final Location14 selesRear = WmapStatics.locations_800f0e34[4];
    assertEquals(4, selesRear.placeIndex_02);
    assertEquals("Seles", WmapStatics.places_800f0234[selesRear.placeIndex_02].name_00);
    assertEquals(10, selesRear.submapCutFrom_04);
    assertEquals(9, selesRear.submapSceneFrom_06);
    assertEquals(10, selesRear.submapCutTo_08);
    assertEquals(9, selesRear.submapSceneTo_0a);
  }
}
