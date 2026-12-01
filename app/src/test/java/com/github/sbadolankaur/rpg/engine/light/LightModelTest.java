package com.github.sbadolankaur.rpg.engine.light;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

/** T-80, the part that exists in version 1 (RS-ENV-001 to RS-ENV-008). */
class LightModelTest {
  private static final LightModel MODEL = new SceneAmbientLight();
  private static final LightResult TORCH = new LightResult(LightLevel.BRIGHT, false);
  private static final LightResult DAYLIGHT = new LightResult(LightLevel.BRIGHT, true);

  private static LightResult at(LightScene scene, LightSpot spot) {
    return MODEL.lightAt(scene, spot);
  }

  @Test
  void theLevelsAreOrderedAndTheBestWins() {
    assertThat(LightLevel.BRIGHT.best(LightLevel.DIM)).isEqualTo(LightLevel.BRIGHT);
    assertThat(LightLevel.DIM.best(LightLevel.BRIGHT)).isEqualTo(LightLevel.BRIGHT);
    assertThat(LightLevel.DARKNESS.best(LightLevel.DIM)).isEqualTo(LightLevel.DIM);
    assertThat(LightLevel.DARKNESS.best(LightLevel.DARKNESS)).isEqualTo(LightLevel.DARKNESS);
  }

  @Test
  void aTorchInADarkRoomLightsItAndTheSameRoomInDaylightStaysBright() {
    var darkRoom = LightResult.DARK;
    assertThat(LightResult.bestOf(List.of(darkRoom, TORCH))).isEqualTo(TORCH);
    assertThat(LightResult.bestOf(List.of(DAYLIGHT, TORCH))).isEqualTo(DAYLIGHT);
    assertThat(LightResult.bestOf(List.of())).isEqualTo(LightResult.DARK);
  }

  @Test
  void sunlightIsSetOnlyByAnInputAtTheWinningLevel() {
    var dimSunlight = new LightResult(LightLevel.DIM, true);
    assertThat(LightResult.bestOf(List.of(dimSunlight, TORCH))).isEqualTo(TORCH);
    assertThat(LightResult.bestOf(List.of(dimSunlight, TORCH)).sunlit()).isFalse();
    assertThat(LightResult.bestOf(List.of(dimSunlight, LightResult.DARK))).isEqualTo(dimSunlight);
  }

  @Test
  void theSceneAmbientLightIsWhatACreatureStandsIn() {
    assertThat(at(new LightScene(LightLevel.BRIGHT, true, 0), LightSpot.PLAIN))
        .isEqualTo(new LightResult(LightLevel.BRIGHT, true));
    assertThat(at(new LightScene(LightLevel.BRIGHT, false, 0), LightSpot.PLAIN).sunlit()).isFalse();
    assertThat(at(new LightScene(LightLevel.DIM, false, 0), LightSpot.PLAIN))
        .isEqualTo(new LightResult(LightLevel.DIM, false));
    assertThat(at(new LightScene(LightLevel.DARKNESS, false, 0), LightSpot.PLAIN))
        .isEqualTo(LightResult.DARK);
  }

  @Test
  void aDmOverrideWinsOverTheComputedValue() {
    var bright = new LightScene(LightLevel.BRIGHT, true, 0);
    var darkOverride = new LightSpot(LightResult.DARK, false);
    var dimOverride = new LightSpot(new LightResult(LightLevel.DIM, false), false);
    var overrideInMagicalDarkness = new LightSpot(new LightResult(LightLevel.BRIGHT, false), true);

    assertThat(at(bright, darkOverride)).isEqualTo(LightResult.DARK);
    assertThat(at(bright, dimOverride)).isEqualTo(new LightResult(LightLevel.DIM, false));
    assertThat(at(bright, overrideInMagicalDarkness))
        .isEqualTo(new LightResult(LightLevel.BRIGHT, false));
  }

  @Test
  void magicalDarknessIsDarknessAndNonmagicalLightNeverBrightensIt() {
    var daylight = new LightScene(LightLevel.BRIGHT, true, 0);
    var zone = new LightSpot(null, true);

    assertThat(at(daylight, zone)).isEqualTo(LightResult.DARK);
    assertThat(at(daylight, zone).sunlit()).isFalse();
  }

  @Test
  void theLightVersionGoesUpOnAChangeAndTheOldSceneIsUntouched() {
    var scene = new LightScene(LightLevel.DIM, false, 7);
    var changed = scene.bumped();

    assertThat(changed.lightVersion()).isEqualTo(8L);
    assertThat(scene.lightVersion()).isEqualTo(7L);
    assertThat(changed.ambient()).isEqualTo(LightLevel.DIM);
  }

  @Test
  void impossibleLightIsRejected() {
    assertThatThrownBy(() -> new LightResult(LightLevel.DARKNESS, true))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new LightScene(LightLevel.DARKNESS, true, 0))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new LightScene(LightLevel.DIM, false, -1))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new LightScene(null, false, 0))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
