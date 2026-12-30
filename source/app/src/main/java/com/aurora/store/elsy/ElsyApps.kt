/*
 * Added for the Elsy Phone, 2026. Not part of Aurora Store.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.aurora.store.elsy

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.SigningInfo
import java.io.File
import java.security.MessageDigest

/**
 * The apps Elsy may ask for, each with the SHA-256 of its maker's certificate as the maker publishes it
 * on its own website (assetlinks.json). Fixed in the build. A list from Elsy's server can take this place later.
 */
object ElsyApps {
    class Entry(val packageName: String, val offered: Boolean, vararg val certificates: String)

    private val entries = listOf(
        Entry(
            "jp.naver.line.android",
            true,
            "e682fe0bcd60907dfed515e0b8a4de03aa1c281d111a07833986602b6098afd2"
        ),
        Entry(
            "com.whatsapp",
            true,
            "3987d043d10aefaf5a8710b3671418fe57e0e19b653c9df82558feb5ffce5d44"
        ),
        Entry(
            "com.facebook.katana",
            true,
            "e3f9e1e0cf99d0e56a055ba65e241b3399f7cea524326b0cdd6ec1327ed0fdc1"
        ),
        Entry(
            "com.facebook.orca",
            true,
            "e3f9e1e0cf99d0e56a055ba65e241b3399f7cea524326b0cdd6ec1327ed0fdc1"
        ),
        Entry(
            "com.google.android.youtube",
            true,
            "7fd2cea30c3a6022eb29419ce8f6f92ce8a4bd35b0cc879ed3cca6cbf5e9992d",
            "3d7a1223019aa39d9ea0e3436ab7c0896bfb4fb679f4de5fe7c23f326c8f994a"
        ),
        Entry(
            "com.google.android.apps.maps",
            true,
            "1975b2f17177bc89a5dff31f9e64a6cae281a53dc1d1d59b1d147fe1c82afa00",
            "f0fd6c5b410f25cb25c3b53346c8972fae30f8ee7411df910480ad6b2d60db83"
        )
    ).associateBy { it.packageName }

    val offered: List<String> = entries.values.filter { it.offered }.map { it.packageName }

    fun isOffered(packageName: String?): Boolean = entries[packageName]?.offered == true

    /** Whether [hashes], all the certificates of one file, come from the maker of [packageName]. */
    fun isFromMaker(packageName: String, hashes: Collection<String>): Boolean {
        val entry = entries[packageName] ?: return true
        return hashes.isNotEmpty() && hashes.any { it in entry.certificates }
    }

    /**
     * For one of the six: the downloaded file names this package and carries its maker's certificate.
     * Android has checked the signature itself when it hands out [SigningInfo]. Other apps pass.
     */
    fun isFromMaker(context: Context, packageName: String, base: File): Boolean {
        if (packageName !in entries) return true
        val info = context.packageManager.getPackageArchiveInfo(
            base.absolutePath,
            PackageManager.GET_SIGNING_CERTIFICATES
        ) ?: return false
        val signing = info.signingInfo ?: return false
        return info.packageName == packageName && isFromMaker(packageName, hashes(signing))
    }

    private fun hashes(signing: SigningInfo): List<String> {
        // The history is proven by the older key, so an app that has changed its key still counts
        val signers = if (signing.hasMultipleSigners()) {
            signing.apkContentsSigners
        } else {
            signing.signingCertificateHistory
        }
        return signers.orEmpty().map { signer ->
            MessageDigest.getInstance("SHA-256").digest(signer.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }
    }
}
