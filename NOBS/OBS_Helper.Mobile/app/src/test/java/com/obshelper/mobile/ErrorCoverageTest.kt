package com.obshelper.mobile

import com.obshelper.mobile.model.ErrorCodes
import com.obshelper.mobile.ui.ErrorText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorCoverageTest {

    @Test
    fun everyKnownCodeHasLocalizedText() {
        val missing = ErrorCodes.all.filterNot { it in ErrorText.covered }
        assertTrue("missing mappings: " + missing.joinToString(), missing.isEmpty())
    }

    @Test
    fun noStrayMappings() {
        val extra = ErrorText.covered.filterNot { it in ErrorCodes.all }
        assertTrue("stray mappings: " + extra.joinToString(), extra.isEmpty())
    }

    @Test
    fun authFailuresAreClassified() {
        assertTrue(ErrorCodes.isAuthFailure(ErrorCodes.MobTokenInvalid))
        assertTrue(ErrorCodes.isAuthFailure(ErrorCodes.LocalNotPaired))
        assertTrue(!ErrorCodes.isAuthFailure(ErrorCodes.MobObsOffline))
    }

    @Test
    fun retryableCodes() {
        assertTrue(ErrorCodes.isRetryable(ErrorCodes.LocalNetwork))
        assertTrue(ErrorCodes.isRetryable(ErrorCodes.LocalTimeout))
        assertTrue(!ErrorCodes.isRetryable(ErrorCodes.MobRoleDenied))
    }

    @Test
    fun codesAreUnique() {
        assertEquals(ErrorCodes.all.size, ErrorCodes.all.toSet().size)
    }
}
