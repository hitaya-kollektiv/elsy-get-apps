/*
 * Added for the Elsy Phone, 2026. Not part of Aurora Store.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.aurora.store.elsy

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.util.Log
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/**
 * The door: Elsy, and nobody else, says "install LINE" and asks how far it is. The permission is a
 * signature permission of the system, so only a program with the system's own signature holds it.
 */
class ElsyAppsProvider : ContentProvider() {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Parts {
        fun store(): ElsyStore
    }

    companion object {
        const val PERMISSION = "com.helloelsy.apps.permission.INSTALL"
        private const val TAG = "ElsyAppsProvider"

        fun store(context: Context): ElsyStore =
            EntryPointAccessors.fromApplication(context.applicationContext, Parts::class.java).store()
    }

    private val store by lazy { store(context!!) }

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        // Android itself does not check a permission for call()
        context!!.enforceCallingPermission(PERMISSION, method)
        val caller = Binder.clearCallingIdentity()
        return try {
            answer(method, arg)
        } catch (exception: Exception) {
            Log.e(TAG, "$method failed", exception)
            no("failed")
        } finally {
            Binder.restoreCallingIdentity(caller)
        }
    }

    private fun answer(method: String, app: String?): Bundle {
        if (method == "state") return store.state().apply { putBoolean("ok", true) }
        if (app == null || !ElsyApps.isOffered(app)) return no("not_allowed")
        when (method) {
            "install" -> store.install(app)
            "cancel" -> store.cancel(app)
            "check" -> if (!store.ask(app, update = false)) return no("not_allowed")
            "update" -> if (!store.ask(app, update = true)) return no("not_allowed")
            "remove" -> if (!store.remove(app)) return no("not_allowed")
            "icon" -> {
                val icon = store.icon(app) ?: return no("not_yet")
                return yes().apply { putByteArray("icon", icon) }
            }
            else -> return no("unknown")
        }
        return yes()
    }

    private fun yes() = Bundle().apply { putBoolean("ok", true) }

    private fun no(error: String) = Bundle().apply {
        putBoolean("ok", false)
        putString("error", error)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0
}
