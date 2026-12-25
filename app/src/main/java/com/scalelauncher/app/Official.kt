package com.scalelauncher.app

import android.content.Context
import android.content.pm.PackageManager
import java.security.MessageDigest

/** Tells whether this copy was signed with the developer's release key. */
object Official {
    private const val RELEASE_CERT = "24c221d91ece2b0993b3dc2194ce6c70455f1c1472b58f68f0cb2ee49225e4bc"

    fun signedByDeveloper(context: Context): Boolean = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val signers = info.signingInfo!!.apkContentsSigners
        signers.size == 1 && MessageDigest.getInstance("SHA-256").digest(signers[0].toByteArray())
            .joinToString("") { "%02x".format(it) } == RELEASE_CERT
    }.getOrDefault(false)

    fun allowed(context: Context) = !BuildConfig.OFFICIAL_CHECK || signedByDeveloper(context)
}
