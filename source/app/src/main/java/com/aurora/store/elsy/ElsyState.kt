/*
 * Added for the Elsy Phone, 2026. Not part of Aurora Store.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.aurora.store.elsy

import com.aurora.store.data.model.DownloadStatus

/** What Elsy is told about one app. Pure, so that a test covers every case. */
data class ElsyState(val name: String, val progress: Int = -1, val reason: String? = null) {
    companion object {
        const val NONE = "none"
        const val WAITING = "waiting"
        const val GETTING = "getting"
        const val INSTALLING = "installing"
        const val INSTALLED = "installed"
        const val REMOVING = "removing"
        const val UNAVAILABLE = "unavailable"

        const val OFFLINE = "offline"
        const val RETRY = "retry"
        const val FULL = "full"

        /**
         * @param wanted Elsy has asked for it and it is not here yet
         * @param status where its download stands, null without one
         * @param trouble [RETRY] or [FULL] after a failed try, null before the first one
         */
        fun of(
            installed: Boolean,
            wanted: Boolean,
            removing: Boolean,
            unavailable: Boolean,
            status: DownloadStatus?,
            progress: Int,
            online: Boolean,
            trouble: String?
        ): ElsyState {
            if (removing) return ElsyState(REMOVING)
            // An update of an app that is here does not concern the member
            if (installed) return ElsyState(INSTALLED)
            val waiting = ElsyState(WAITING, reason = if (online) trouble else OFFLINE)
            return when (status) {
                DownloadStatus.QUEUED -> waiting
                DownloadStatus.PURCHASING -> if (online) ElsyState(GETTING, 0) else waiting
                DownloadStatus.DOWNLOADING ->
                    if (online) ElsyState(GETTING, progress.coerceIn(0, 100)) else waiting

                DownloadStatus.VERIFYING,
                DownloadStatus.COMPLETED,
                DownloadStatus.INSTALLING -> ElsyState(INSTALLING)

                else -> when {
                    wanted -> waiting
                    unavailable -> ElsyState(UNAVAILABLE)
                    else -> ElsyState(NONE)
                }
            }
        }
    }
}
