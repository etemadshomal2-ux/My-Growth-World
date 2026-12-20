package ir.mygrowthworld.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BasicAppTest {
    @Test
    fun parentPinIsSaltedAndVerified() {
        val (salt, hash) = PinSecurity.create("582941")
        assertTrue(PinSecurity.verify("582941", salt, hash))
        assertFalse(PinSecurity.verify("582942", salt, hash))
        val (otherSalt, otherHash) = PinSecurity.create("582941")
        assertNotEquals(salt, otherSalt)
        assertNotEquals(hash, otherHash)
    }

    @Test
    fun invalidPinLengthIsRejected() {
        val (salt, hash) = PinSecurity.create("582941")
        assertFalse(PinSecurity.verify("123", salt, hash))
    }
}
