package io.github.bqj6666.sonyear

import android.app.PendingIntent
import android.app.slice.SliceManager
import android.app.slice.SliceProvider
import android.app.slice.SliceSpec
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import androidx.core.graphics.drawable.IconCompat
import androidx.slice.Slice
import androidx.slice.SliceConvert
import androidx.slice.builders.ListBuilder
import androidx.slice.builders.SliceAction

/**
 * Provides AOSP Settings "Hearable Controls" Slice for Sony headphones (3 modes: Off / ANC / Ambient).
 */
class HearableSliceProvider : SliceProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val ctx = requireNotNull(context)
        if (!isSystemLifecycleCall(Binder.getCallingUid(), method)) {
            HookIpc.enforceCaller(ctx, allowSettings = true, allowSoundConnect = false, allowSystemUi = true)
        }
        if (method == "bind_slice") {
            val uri = extras?.getParcelable<Uri>("slice_uri") ?: return null
            if (!isModuleUri(uri)) return null
            val caller = Binder.getCallingUid()
            val token = Binder.clearCallingIdentity()
            try {
                for (pkg in ctx.packageManager.getPackagesForUid(caller).orEmpty()) {
                    if (pkg == HookIpc.SETTINGS || pkg == HookIpc.GMS || pkg == HookIpc.SYSTEM_UI) {
                        ctx.getSystemService(SliceManager::class.java).grantSlicePermission(pkg, uri)
                    }
                }
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }
        return super.call(method, arg, extras)
    }

    @Synchronized
    override fun onBindSlice(sliceUri: Uri, supportedSpecs: Set<SliceSpec>): android.app.slice.Slice? {
        val ctx = requireNotNull(context)
        HookIpc.enforceCaller(ctx, allowSettings = true, allowSoundConnect = false, allowSystemUi = true)
        if (!isModuleUri(sliceUri)) return null
        val token = Binder.clearCallingIdentity()
        try {
            androidx.slice.SliceProvider.setSpecs(SliceConvert.wrap(supportedSpecs))
            return SliceConvert.unwrap(buildLocal(ctx, sliceUri))
        } finally {
            androidx.slice.SliceProvider.setSpecs(null)
            Binder.restoreCallingIdentity(token)
        }
    }

    companion object {
        const val AUTHORITY = "io.github.bqj6666.sonyear.slices"

        fun uriFor(address: String, name: String?): Uri =
            Uri.parse("content://$AUTHORITY/hearable").buildUpon()
                .appendQueryParameter("address", address)
                .appendQueryParameter("name", name ?: "")
                .build()

        internal fun isSystemLifecycleCall(uid: Int, method: String): Boolean =
            uid == Process.SYSTEM_UID && method in setOf("pin", "unpin", "get_permissions")

        private fun isModuleUri(uri: Uri): Boolean =
            uri.scheme == "content" && uri.authority == AUTHORITY && uri.path == "/hearable"

        internal fun isHostUri(scheme: String?, authority: String?, path: String?): Boolean =
            scheme == "content" && authority == "com.google.android.gms.nearby.fastpair" &&
                path == "/hearable_control"

        @Suppress("DEPRECATION")
        fun buildFor(context: Context?, sliceUri: Uri): android.app.slice.Slice? {
            val ctx = context ?: return null
            if (!isHostUri(sliceUri.scheme, sliceUri.authority, sliceUri.path)) return null
            val address = sliceUri.getQueryParameter("address") ?: return null
            val extras = Bundle().apply {
                putParcelable("slice_uri", uriFor(address, sliceUri.getQueryParameter("name")))
                putParcelableArrayList(
                    "supported_specs",
                    arrayListOf(
                        SliceSpec("androidx.slice.LIST", 1),
                        SliceSpec("androidx.slice.BASIC", 1),
                    ),
                )
            }
            return ctx.contentResolver.call(Uri.parse("content://$AUTHORITY"), "bind_slice", null, extras)
                ?.getParcelable("slice")
        }

        private fun buildLocal(ctx: Context, sliceUri: Uri): Slice? {
            SonyEngineManager.ensureStarted(ctx)
            AncBridge.bind(ctx)
            val address = sliceUri.getQueryParameter("address")
            val name = sliceUri.getQueryParameter("name")
            SonyDeviceMatcher.loadPersisted(ctx)
            val isSony = SonyDeviceMatcher.isSony(address = address, name = name) ||
                (!address.isNullOrBlank() && DeviceSettingsConfigService.isSonyAddressOrBondedName(
                    ctx,
                    address.trim().uppercase(),
                    SonyEngineManager.connectedAddress()?.trim()?.uppercase(),
                ))
            if (!isSony) return null

            val labels = SonyAncModel.modeNames(ctx)
            val cur = AncBridge.getCurrentMode()
            val lb = ListBuilder(ctx, sliceUri)
            val hb = ListBuilder.HeaderBuilder(lb, sliceUri)
            hb.setTitle(labels.getOrNull(cur) ?: Lang.t(ctx, "降噪控制", "降噪控制", "Noise Control"))

            val row = ListBuilder.RowBuilder(lb, sliceUri)
            row.setTitle(labels.getOrNull(cur) ?: Lang.t(ctx, "降噪控制", "降噪控制", "Noise Control"))
            SonyAncModel.SUPPORTED_MODES.forEach { mode ->
                val pi = PendingIntent.getBroadcast(
                    ctx,
                    200 + mode,
                    Intent(ctx, NotifActionReceiver::class.java).apply {
                        action = DeviceNotif.ACTION_ANC
                        putExtra(DeviceNotif.EXTRA_MODE, mode)
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val action = SliceAction(
                    pi,
                    IconCompat.createWithResource(ctx, SonyAncModel.modeIconRes(mode)),
                    ListBuilder.ICON_IMAGE,
                    labels[mode],
                )
                row.addEndItem(action)
            }
            lb.setHeader(hb)
            lb.addRow(row)
            return lb.build()
        }
    }
}
