package com.hunter.steady

import com.hunter.steady.ui.screens.Crop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CropTest {
    private val wide = Crop(1440, 1080)

    @Test fun `starts as the biggest square in the middle`() { assertEquals(1080f, wide.side); assertEquals(180f, wide.left); assertEquals(0f, wide.top) }

    @Test fun `dragging the photo right shows more of its left, and stops at the edge`() {
        assertEquals(72f, wide.dragged(.1f, 0f).left, .01f)
        val far = wide.dragged(3f, 3f); assertEquals(0f, far.left, .01f); assertEquals(0f, far.top, .01f)
        assertEquals(1440f, wide.dragged(-3f, 0f).let { it.left + it.side }, .01f)
    }
    @Test fun `zooming keeps what's under the fingers in place`() {
        val at = .25f; val before = wide.x + at * wide.side; val z = wide.zoomed(2f, at, 0f)
        assertEquals(540f, z.side, .01f); assertEquals(before, z.x + at * z.side, .01f)
    }
    @Test fun `zoom has limits, and zooming out from a corner stays inside`() {
        assertEquals(Crop.MAX, wide.zoomed(50f).zoom); assertEquals(1f, wide.zoomed(.1f).zoom)
        val out = wide.zoomed(4f).dragged(9f, 9f).zoomed(1f); assertTrue(out.left >= 0 && out.top >= 0 && out.top + out.side <= 1080.01f)
    }
}
