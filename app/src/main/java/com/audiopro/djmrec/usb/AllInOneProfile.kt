package com.audiopro.djmrec.usb

import androidx.annotation.StringRes
import com.audiopro.djmrec.R

/** Identities from official Windows audio-driver INFs. Wire formats must come from USB descriptors.
 * These are recognition profiles, not proprietary DJM routing contracts or hardware certification.
 * Also the class-compliant controllers, whose master-return pair comes from VirtualDJ's preset setups.
 */
enum class AllInOneProfile(val displayName: String, val productIds: Set<Int>, val recordChannelOffset: Int?) {
    XDJ_XZ("XDJ-XZ", setOf(0x002D), 4),
    XDJ_RX3("XDJ-RX3", setOf(0x003D), null),
    OPUS_QUAD("OPUS-QUAD", setOf(0x0043), 0),
    OMNIS_DUO("OMNIS-DUO", setOf(0x0048), 0),
    XDJ_AZ("XDJ-AZ", setOf(0x004A), 0),
    XDJ_AN("XDJ-AN", setOf(0x0068, 0x0069, 0x006A, 0x006B), 0),
    DDJ_FLX10("DDJ-FLX10", setOf(0x0041), 0),
    DDJ_REV5("DDJ-REV5", setOf(0x0046), 0),
    DDJ_REV7("DDJ-REV7", setOf(0x003B), 4);

    @get:StringRes
    val setupHint: Int get() = if (this == XDJ_RX3) R.string.usb_hint_rx3 else R.string.usb_hint_all_in_one

    companion object {
        fun find(vendorId: Int, productId: Int): AllInOneProfile? =
            if (vendorId == 0x2B73) entries.firstOrNull { productId in it.productIds } else null
    }
}
