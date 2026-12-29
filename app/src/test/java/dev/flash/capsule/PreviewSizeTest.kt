package dev.flash.capsule

import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewSizeTest {
    @Test fun landscapeInPortrait() {
        assertEquals(1080 to 540, previewSize(2048, 1024, 1080, 1728))
    }
    @Test fun portraitInLandscape() {
        assertEquals(389 to 778, previewSize(1024, 2048, 2400, 778))
    }
    @Test fun smallImageKeepsOriginalSize() {
        assertEquals(160 to 90, previewSize(160, 90, 1080, 1728))
    }
    @Test fun extremeAspectRatioNeverRoundsToZero() {
        assertEquals(1 to 300, previewSize(1, 2048, 800, 300))
    }
    @Test(expected = IllegalArgumentException::class)
    fun invalidDimensionsRejected() {
        previewSize(1, 0, 800, 300)
    }
}
