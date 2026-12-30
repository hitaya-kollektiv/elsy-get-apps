/*
 * Added for the Elsy Phone, 2026. Not part of Aurora Store.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.aurora.store.elsy

import android.content.Context
import com.aurora.store.data.helper.UpdateHelper
import com.aurora.store.data.model.UpdateMode
import com.aurora.store.data.receiver.MigrationReceiver
import com.aurora.store.data.work.CacheWorker
import com.aurora.store.util.Preferences
import com.aurora.store.util.save

/** What Aurora's first pages would have asked. On the Elsy Phone nobody walks through them. */
object ElsyDefaults {
    fun apply(context: Context, updateHelper: UpdateHelper) {
        if (!Preferences.getBoolean(context, Preferences.PREFERENCE_INTRO)) {
            with(context) {
                // Updates only for what came from here. microG and the system's apps stay out of it
                save(Preferences.PREFERENCE_FILTER_AURORA_ONLY, true)
                save(Preferences.PREFERENCE_FILTER_FDROID, true)
                save(Preferences.PREFERENCE_DISPENSER_URLS, emptySet<String>())
                save(Preferences.PREFERENCE_VENDING_VERSION, 0)
                save(Preferences.PREFERENCE_THEME_STYLE, 0)
                save(Preferences.PREFERENCE_DEFAULT_SELECTED_TAB, 0)
                save(Preferences.PREFERENCE_FOR_YOU, true)
                save(Preferences.PREFERENCE_AUTO_DELETE, true)
                save(Preferences.PREFERENCE_INSTALLER_ID, 0)
                save(Preferences.PREFERENCE_UPDATES_EXTENDED, false)
                save(Preferences.PREFERENCE_SELF_UPDATE_ENABLED, false)
                save(Preferences.PREFERENCE_UPDATES_AUTO, UpdateMode.CHECK_AND_INSTALL.ordinal)
                save(Preferences.PREFERENCE_UPDATES_CHECK_INTERVAL, 3)
                // The check looks at the network itself, see ElsyStore.mayUpdate
                save(Preferences.PREFERENCES_UPDATES_RESTRICTIONS_METERED, false)
                save(Preferences.PREFERENCES_UPDATES_RESTRICTIONS_BATTERY, true)
                save(Preferences.PREFERENCES_UPDATES_RESTRICTIONS_IDLE, true)
                save(Preferences.PREFERENCE_MIGRATION_VERSION, MigrationReceiver.PREF_VERSION)
            }
            CacheWorker.scheduleAutomatedCacheCleanup(context)
            Preferences.putBooleanNow(context, Preferences.PREFERENCE_INTRO, true)
        }
        // Harmless when it is scheduled already
        updateHelper.scheduleAutomatedCheck()
    }
}
