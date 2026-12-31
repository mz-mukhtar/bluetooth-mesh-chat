package org.offlinemesh.core

/** Sizes of the GATT characteristic values this build writes or indicates. */
object ValueSize {
    const val DEFAULT_MTU = 23

    /** The default ATT MTU less its 3-byte header. Every link carries this, so HELLO always uses it. */
    const val BASELINE = DEFAULT_MTU - 3

    /**
     * Provisional compatibility cap (D23). Android 14+ asks for MTU 517. On the tested phone and tablet
     * the GATT client reported 517 while the server reported 512, and 512-byte writes failed.
     */
    const val CAP = 180

    /** What one end can carry at the MTU it was told. A link uses the smaller of both ends' values. */
    fun forMtu(mtu: Int): Int = (mtu - 3).coerceIn(BASELINE, CAP)
}
