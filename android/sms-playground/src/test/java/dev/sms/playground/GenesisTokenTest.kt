package dev.sms.playground

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GenesisTokenTest {
    private val group = Base58.decode(GenesisToken.GROUP)
    private fun ext(type: Int, value: ByteArray) = byteArrayOf(type.toByte(), 0, value.size.toByte(), 0) + value
    private fun mint(vararg extensions: ByteArray) =
        extensions.fold(ByteArray(166).also { it[165] = 1 }) { all, e -> all + e }

    private val metadata = ext(18, ByteArray(32) + group)
    private val member = ext(23, ByteArray(32) + group + ByteArray(8))

    @Test fun acceptsGenesisToken() = assertTrue(GenesisToken.isGenesisMint(mint(metadata, member)))
    @Test fun rejectsPlainToken2022() = assertFalse(GenesisToken.isGenesisMint(mint()))
    @Test fun rejectsMetadataOnly() = assertFalse(GenesisToken.isGenesisMint(mint(metadata)))
    @Test fun rejectsOtherGroup() = assertFalse(GenesisToken.isGenesisMint(mint(metadata, ext(23, ByteArray(72)))))
    @Test fun rejectsCutOffData() = assertFalse(GenesisToken.isGenesisMint(mint(metadata, member.copyOf(20))))
}
