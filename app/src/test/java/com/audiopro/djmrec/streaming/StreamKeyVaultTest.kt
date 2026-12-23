package com.audiopro.djmrec.streaming

import javax.crypto.KeyGenerator
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class StreamKeyVaultTest {
    private fun newKey() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test
    fun `a kept stream key comes back only with the same phone key`() {
        val key = newKey()
        val sealed = StreamKeyVault.seal("live_123_ábc", key)
        assertFalse("live_123" in sealed)
        assertEquals("live_123_ábc", StreamKeyVault.open(sealed, { key }))
        assertEquals("", StreamKeyVault.open(sealed, ::newKey))
        assertEquals("", StreamKeyVault.open("not base64!", { key }))
        assertEquals("", StreamKeyVault.open(null, { error("no key needed") }))
    }
}
