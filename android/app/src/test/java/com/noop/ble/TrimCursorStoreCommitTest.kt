package com.noop.ble

import java.io.IOException
import org.junit.Assert.assertThrows
import org.junit.Test

class TrimCursorStoreCommitTest {
    @Test
    fun failedPreferenceCommitFailsClosed() {
        assertThrows(IOException::class.java) {
            CursorCommitResult.requireDurable(false)
        }
    }

    @Test
    fun successfulPreferenceCommitAllowsAckPathToContinue() {
        CursorCommitResult.requireDurable(true)
    }
}
