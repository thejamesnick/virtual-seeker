package dev.sms.playground

/** Tells a Seeker Genesis Token mint apart from any other Token-2022 mint. */
object GenesisToken {
    const val TOKEN_2022 = "TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb"
    const val GROUP = "GT22s89nU4iWFkNXj1Bw6uYhJJWDRPpShHt4Bk8f99Te"

    /** The mint's metadata and its group must both be the SGT group. */
    fun isGenesisMint(data: ByteArray): Boolean {
        if (data.size < 166 || data[165].toInt() != 1) return false
        val group = Base58.decode(GROUP)
        fun u16(at: Int) = (data[at].toInt() and 0xff) or ((data[at + 1].toInt() and 0xff) shl 8)
        var metadataOk = false
        var memberOk = false
        var at = 166
        while (at + 4 <= data.size) {
            val type = u16(at)
            val length = u16(at + 2)
            val start = at + 4
            if (type == 0 || start + length > data.size) break
            val second = { data.copyOfRange(start + 32, start + 64).contentEquals(group) }
            if (type == 18 && length == 64) metadataOk = second() // MetadataPointer
            if (type == 23 && length == 72) memberOk = second() // TokenGroupMember
            at = start + length
        }
        return metadataOk && memberOk
    }
}
