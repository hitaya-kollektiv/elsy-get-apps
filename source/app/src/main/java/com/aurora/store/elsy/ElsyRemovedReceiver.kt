/*
 * Added for the Elsy Phone, 2026. Not part of Aurora Store.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.aurora.store.elsy

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/** Android's answer to a removal that [ElsyStore.remove] asked for. */
@AndroidEntryPoint
class ElsyRemovedReceiver : BroadcastReceiver() {
    @Inject
    lateinit var store: ElsyStore

    override fun onReceive(context: Context, intent: Intent) {
        val packageName = intent.data?.schemeSpecificPart ?: return
        store.removed(
            packageName,
            intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        )
    }
}
