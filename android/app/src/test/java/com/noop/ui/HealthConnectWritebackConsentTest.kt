package com.noop.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthConnectWritebackConsentTest {
    @Test fun oldWritebackOptInMustBeReconfirmedAfterScopeDisclosureChanges() {
        assertTrue(shouldRevokeHcWritebackConsent(0))
        assertTrue(shouldRevokeHcWritebackConsent(NoopPrefs.HC_WRITEBACK_SCOPE_VERSION - 1))
        assertFalse(shouldRevokeHcWritebackConsent(NoopPrefs.HC_WRITEBACK_SCOPE_VERSION))
        assertTrue(shouldResetHcHrFrontier(0))
        assertTrue(shouldResetHcHrFrontier(NoopPrefs.HC_WRITEBACK_SCOPE_VERSION - 1))
        assertFalse(shouldResetHcHrFrontier(NoopPrefs.HC_WRITEBACK_SCOPE_VERSION))
    }
}
