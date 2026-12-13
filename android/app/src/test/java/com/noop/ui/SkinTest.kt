package com.noop.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SkinTest {
    /** Any score at all lights a mark, and only a full score lights the last one. */
    @Test
    fun litMarksMatchTheScore() {
        assertEquals(0, skinLitMarks(0f, 40))
        assertEquals(0, skinLitMarks(Float.NaN, 40))
        assertEquals(1, skinLitMarks(0.001f, 40))
        assertEquals(20, skinLitMarks(0.5f, 40))
        assertEquals(39, skinLitMarks(0.999f, 40))
        assertEquals(40, skinLitMarks(1f, 40))
        assertEquals(40, skinLitMarks(1.4f, 40))
    }
}
