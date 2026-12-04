package dev.sms.wallet

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SolanaTxTest {
    private fun key(seed: Int) = ByteArray(32) { (seed + it).toByte() }

    private fun buildTx(versioned: Boolean, numRequired: Int, keys: List<ByteArray>): ByteArray {
        val out = mutableListOf<Byte>()
        out.add(numRequired.toByte())
        repeat(numRequired * 64) { out.add(0) }
        if (versioned) out.add(0x80.toByte()) // v0
        out.add(numRequired.toByte())
        out.add(0) // readonly signed
        out.add(0) // readonly unsigned
        out.add(keys.size.toByte())
        keys.forEach { k -> k.forEach { out.add(it) } }
        repeat(32) { out.add(0x11) } // blockhash
        out.add(0) // 0 instructions
        return out.toByteArray()
    }

    @Test
    fun parsesAndSignsLegacyTransaction() {
        val signer = key(1)
        val other = key(99)
        val tx = buildTx(versioned = false, numRequired = 1, keys = listOf(signer, other))
        val parsed = SolanaTx.parse(tx)
        assertEquals(1, parsed.numSignatures)
        assertEquals(0, SolanaTx.signerIndex(parsed, signer))
        assertEquals(-1, SolanaTx.signerIndex(parsed, other))

        val sig = ByteArray(64) { 0x42 }
        val signed = SolanaTx.withSignature(tx, signer, sig)
        assertArrayEquals(sig, signed.copyOfRange(1, 65))
        assertArrayEquals(SolanaTx.message(tx), SolanaTx.message(signed))
    }

    @Test
    fun parsesAndSignsV0MultiSignerTransaction() {
        val s0 = key(10)
        val s1 = key(20)
        val tx = buildTx(versioned = true, numRequired = 2, keys = listOf(s0, s1))
        val parsed = SolanaTx.parse(tx)
        assertEquals(2, parsed.numSignatures)
        assertEquals(1, SolanaTx.signerIndex(parsed, s1))

        val sig1 = ByteArray(64) { 0x7a }
        val signed = SolanaTx.withSignature(tx, s1, sig1)
        assertArrayEquals(ByteArray(64), signed.copyOfRange(1, 65))
        assertArrayEquals(sig1, signed.copyOfRange(65, 129))
    }

    @Test
    fun rejectsUnknownSignerAndUnsupportedVersion() {
        val signer = key(1)
        val stranger = key(2)
        val tx = buildTx(versioned = false, numRequired = 1, keys = listOf(signer))
        assertThrows(IllegalArgumentException::class.java) {
            SolanaTx.withSignature(tx, stranger, ByteArray(64))
        }

        val v1 = tx.clone().also { it[65] = 0x81.toByte() }
        assertThrows(IllegalArgumentException::class.java) {
            SolanaTx.parse(v1)
        }
    }

    @Test
    fun base58EncodesLeadingZerosAndKnownBytes() {
        assertEquals("", Base58.encode(ByteArray(0)))
        assertEquals("11111111111111111111111111111111", Base58.encode(ByteArray(32)))
        assertEquals("2g", Base58.encode(byteArrayOf(0x61)))
    }
}
