package com.index.app.ai

import com.index.app.data.ai.ImagePayloadEncoder
import org.junit.Assert.assertEquals
import org.junit.Test

class ImagePayloadEncoderTest {

    @Test
    fun doesNotUpscaleSmallerImages() {
        assertEquals(800 to 600, ImagePayloadEncoder.computeScaledDimensions(800, 600, 1600))
        assertEquals(1600 to 1200, ImagePayloadEncoder.computeScaledDimensions(1600, 1200, 1600))
    }

    @Test
    fun scalesLandscapeAndPortraitKeepingAspectRatio() {
        assertEquals(1600 to 1200, ImagePayloadEncoder.computeScaledDimensions(4000, 3000, 1600))
        assertEquals(900 to 1600, ImagePayloadEncoder.computeScaledDimensions(1800, 3200, 1600))
    }

    @Test
    fun handlesInvalidDimensionsGracefully() {
        assertEquals(0 to 0, ImagePayloadEncoder.computeScaledDimensions(0, 1000, 1600))
        assertEquals(0 to 0, ImagePayloadEncoder.computeScaledDimensions(1000, -1, 1600))
    }
}
