package app.pitstop.video.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class UiScaleTest {
    @Test fun designPhoneIsUnscaled() = assertEquals(1f, UiScale.factor(411), 0.001f)
    @Test fun narrowPhoneShrinks() = assertEquals(360f / 411f, UiScale.factor(360), 0.001f)
    @Test fun tinyAndHugeAreClamped() {
        assertEquals(UiScale.MIN, UiScale.factor(240), 0.001f)
        assertEquals(UiScale.MAX, UiScale.factor(900), 0.001f)
    }
    @Test fun unknownWidthIsUnscaled() = assertEquals(1f, UiScale.factor(0), 0.001f)
}
