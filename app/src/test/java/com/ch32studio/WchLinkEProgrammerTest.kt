package com.ch32studio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WchLinkEProgrammerTest {
    @Test
    fun acceptsOnlyTheDocumentedCh32V203K8T6SiliconIdPattern() {
        assertTrue(isCh32V203K8T6ChipId(0x20320500L))
        assertTrue(isCh32V203K8T6ChipId(0x20320510L))
        assertTrue(isCh32V203K8T6ChipId(0x203205F0L))

        // Other CH32V203 variants have distinct silicon IDs and must not be
        // accepted under the K8T6 64 KiB Flash programming profile.
        assertFalse(isCh32V203K8T6ChipId(0x20310510L)) // C8T6
        assertFalse(isCh32V203K8T6ChipId(0x20330510L)) // C6T6
        assertFalse(isCh32V203K8T6ChipId(0x20350510L)) // K6T6
        assertFalse(isCh32V203K8T6ChipId(0x2034051CL)) // RBT6
        assertFalse(isCh32V203K8T6ChipId(0x2080051CL)) // V208
    }
}
