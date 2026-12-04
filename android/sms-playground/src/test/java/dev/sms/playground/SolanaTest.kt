package dev.sms.playground

import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SolanaTest {
    @Test
    fun base58RoundtripsArbitraryAndZeroPrefixedKeys() {
        val systemProgram = ByteArray(32)
        assertEquals("11111111111111111111111111111111", Base58.encode(systemProgram))
        assertArrayEquals(systemProgram, Base58.decode("11111111111111111111111111111111"))

        val memoProgram = "MemoSq4gqABAXKb96qnH8TysNcWxMyWCqXgDLGmfcHr"
        assertEquals(memoProgram, Base58.encode(Base58.decode(memoProgram)))
    }

    @Test
    fun transferAndMemoTransactionsHaveValidHeaderAndMessageOffset() {
        val from = ByteArray(32) { 1 }
        val to = ByteArray(32) { 2 }
        val blockhash = ByteArray(32) { 3 }
        val tx = Solana.transferTx(from, to, 1_000_000L, blockhash)
        assertEquals(1, tx[0].toInt())
        assertTrue(Solana.messageOf(tx).size > 32 * 3)

        val memo = Solana.memoTx(from, "hello seeker", blockhash)
        assertEquals(1, memo[0].toInt())
        assertTrue(String(Solana.messageOf(memo)).contains("hello seeker"))
    }

    @Test
    fun verifiesEd25519SignaturesAndRejectsTampering() {
        val priv = Ed25519PrivateKeyParameters(ByteArray(32) { 7 }, 0)
        val pub = priv.generatePublicKey().encoded
        val message = "Sign in to Seeker Playground".toByteArray()

        val signer = Ed25519Signer().apply {
            init(true, priv)
            update(message, 0, message.size)
        }
        val sig = signer.generateSignature()

        assertTrue(Solana.verify(pub, message, sig))
        assertFalse(Solana.verify(pub, "Tampered".toByteArray(), sig))
        val badSig = sig.clone().also { it[0] = (it[0].toInt() xor 0xff).toByte() }
        assertFalse(Solana.verify(pub, message, badSig))
    }
}
