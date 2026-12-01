package dev.sms.playground

import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.io.ByteArrayOutputStream
import java.math.BigInteger

/** Small Solana helpers: Base58, legacy transactions, Ed25519 checks. */
object Solana {
    const val LAMPORTS_PER_SOL = 1_000_000_000L
    val SYSTEM_PROGRAM: ByteArray = ByteArray(32)
    val MEMO_PROGRAM: ByteArray = Base58.decode("MemoSq4gqABAXKb96qnH8TysNcWxMyWCqXgDLGmfcHr")

    /** Legacy transaction transferring [lamports] from [from] to [to], with an empty signature slot. */
    fun transferTx(from: ByteArray, to: ByteArray, lamports: Long, blockhash: ByteArray): ByteArray {
        val data = ByteArrayOutputStream().apply {
            writeLe(2, 4)          // SystemInstruction::Transfer
            writeLe(lamports, 8)
        }.toByteArray()
        // keys: [from (signer, writable), to (writable), system program (readonly)]
        return legacyTx(
            header = byteArrayOf(1, 0, 1),
            keys = listOf(from, to, SYSTEM_PROGRAM),
            blockhash = blockhash,
            programIndex = 2,
            accountIndexes = byteArrayOf(0, 1),
            data = data,
        )
    }

    /** Legacy transaction writing [memo] with the Memo program, signed by [signer]. */
    fun memoTx(signer: ByteArray, memo: String, blockhash: ByteArray): ByteArray = legacyTx(
        header = byteArrayOf(1, 0, 1),
        keys = listOf(signer, MEMO_PROGRAM),
        blockhash = blockhash,
        programIndex = 1,
        accountIndexes = byteArrayOf(0),
        data = memo.toByteArray(),
    )

    private fun legacyTx(
        header: ByteArray,
        keys: List<ByteArray>,
        blockhash: ByteArray,
        programIndex: Int,
        accountIndexes: ByteArray,
        data: ByteArray,
    ): ByteArray {
        val message = ByteArrayOutputStream().apply {
            write(header)
            writeCompact(keys.size); keys.forEach { write(it) }
            write(blockhash)
            writeCompact(1)                      // one instruction
            write(programIndex)
            writeCompact(accountIndexes.size); write(accountIndexes)
            writeCompact(data.size); write(data)
        }.toByteArray()
        return ByteArrayOutputStream().apply {
            writeCompact(1)                      // one signature slot (filled by the wallet)
            write(ByteArray(64))
            write(message)
        }.toByteArray()
    }

    /** Checks an Ed25519 signature (Android 13+). */
    /**
     * Ed25519 check done in-app with BouncyCastle. Android's own "Ed25519" KeyFactory belongs to the
     * Keystore and refuses to import a public key, so it can't verify someone else's signature.
     */
    fun verify(publicKey: ByteArray, message: ByteArray, signature: ByteArray): Boolean = runCatching {
        Ed25519Signer().run {
            init(false, Ed25519PublicKeyParameters(publicKey, 0))
            update(message, 0, message.size)
            verifySignature(signature)
        }
    }.getOrDefault(false)

    /** The signed part of a legacy transaction (everything after the signatures). */
    fun messageOf(signedTx: ByteArray): ByteArray {
        val n = signedTx[0].toInt()   // < 128 signatures, single-byte compact length
        return signedTx.copyOfRange(1 + 64 * n, signedTx.size)
    }

    fun firstSignature(signedTx: ByteArray): ByteArray = signedTx.copyOfRange(1, 65)

    private fun ByteArrayOutputStream.writeCompact(value: Int) {
        var v = value
        while (true) {
            val byte = v and 0x7f
            v = v ushr 7
            if (v == 0) { write(byte); return }
            write(byte or 0x80)
        }
    }

    private fun ByteArrayOutputStream.writeLe(value: Long, bytes: Int) {
        for (i in 0 until bytes) write(((value ushr (8 * i)) and 0xff).toInt())
    }
}

object Base58 {
    private const val ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"

    fun encode(input: ByteArray): String {
        if (input.isEmpty()) return ""
        val zeros = input.takeWhile { it == 0.toByte() }.size
        var n = BigInteger(1, input)
        val sb = StringBuilder()
        val base = BigInteger.valueOf(58)
        while (n > BigInteger.ZERO) {
            val (q, r) = n.divideAndRemainder(base)
            sb.append(ALPHABET[r.toInt()]); n = q
        }
        repeat(zeros) { sb.append('1') }
        return sb.reverse().toString()
    }

    fun decode(input: String): ByteArray {
        var n = BigInteger.ZERO
        for (c in input) {
            val digit = ALPHABET.indexOf(c)
            require(digit >= 0) { "invalid base58 character '$c'" }
            n = n.multiply(BigInteger.valueOf(58)).add(BigInteger.valueOf(digit.toLong()))
        }
        val bytes = n.toByteArray().let { if (it.size > 1 && it[0] == 0.toByte()) it.copyOfRange(1, it.size) else it }
        // Each leading '1' is a leading zero byte.
        val zeros = input.takeWhile { it == '1' }.length
        return ByteArray(zeros) + (if (n == BigInteger.ZERO) ByteArray(0) else bytes)
    }

    fun short(bytes: ByteArray): String = encode(bytes).let { "${it.take(4)}…${it.takeLast(4)}" }
}
