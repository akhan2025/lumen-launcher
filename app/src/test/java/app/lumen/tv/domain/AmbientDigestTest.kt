package app.lumen.tv.domain

import org.junit.Assert.*
import org.junit.Test
import java.security.MessageDigest

class AmbientDigestTest {
    @Test fun digestComparisonRequiresEveryCanonicalHexDigit() {
        val digest = MessageDigest.getInstance("SHA-256").digest("abc".toByteArray())
        val canonical = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        assertTrue(sha256HexMatches(digest, canonical))
        assertFalse(sha256HexMatches(digest, canonical.uppercase()))
        for (index in canonical.indices) {
            val changed = canonical.toCharArray().apply { this[index] = if (this[index] == '0') '1' else '0' }
            assertFalse(sha256HexMatches(digest, changed.concatToString()))
        }
        assertFalse(sha256HexMatches(digest, canonical.dropLast(1)))
        assertFalse(sha256HexMatches(digest.copyOf(31), canonical))
        assertTrue(sha256HexMatches(ByteArray(32), "0".repeat(64)))
        assertTrue(sha256HexMatches(ByteArray(32) { 0xff.toByte() }, "f".repeat(64)))
    }
}
