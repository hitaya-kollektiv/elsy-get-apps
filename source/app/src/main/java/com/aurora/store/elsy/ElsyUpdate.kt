/*
 * Added for the Elsy Phone, 2026. Not part of Aurora Store.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.aurora.store.elsy

import com.aurora.store.data.model.DownloadStatus

/** What Elsy is told about an update somebody asked for. Pure, like [ElsyState]. Null: nobody asked. */
data class ElsyUpdate(val name: String, val progress: Int = -1, val reason: String? = null) {
    companion object {
        const val CHECKING = "checking"
        const val NEWEST = "newest"
        const val AVAILABLE = "available"
        const val UNAVAILABLE = "unavailable"

        /**
         * @param asked somebody waits for an answer
         * @param answer [NEWEST], [AVAILABLE] or [UNAVAILABLE] once it is known
         * @param status where the download of the newer version stands, null without one
         */
        fun of(
            asked: Boolean,
            answer: String?,
            status: DownloadStatus?,
            progress: Int,
            online: Boolean,
            trouble: String?
        ): ElsyUpdate? {
            if (!asked) return answer?.let { ElsyUpdate(it) }
            val state = ElsyState.of(
                installed = false,
                wanted = true,
                removing = false,
                unavailable = false,
                status = status,
                progress = progress,
                online = online,
                trouble = trouble
            )
            // Waiting for nothing in particular: the catalogue has not answered yet
            if (state.name == ElsyState.WAITING && state.reason == null) return ElsyUpdate(CHECKING)
            return ElsyUpdate(state.name, state.progress, state.reason)
        }
    }
}
