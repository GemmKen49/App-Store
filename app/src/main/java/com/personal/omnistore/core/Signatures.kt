package com.personal.omnistore.core

object Signatures {
    /**
     * True only when both signers are known and share no certificate. Android refuses such an update,
     * so it is reported before installing. Unknown signers are never treated as a conflict.
     */
    fun conflict(offered: Set<String>?, installed: Set<String>?) =
        !offered.isNullOrEmpty() && !installed.isNullOrEmpty() && offered.intersect(installed).isEmpty()
}
