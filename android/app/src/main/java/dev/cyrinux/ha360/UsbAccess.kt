package dev.cyrinux.ha360

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import dev.cyrinux.ha360.usb.Protocol

/** Finds the camera, asks for USB permission and reports unplugging. */
class UsbAccess(
    private val context: Context,
    private val onGranted: (UsbDevice) -> Unit,
    private val onDenied: () -> Unit,
    private val onDetached: () -> Unit,
) {
    val manager: UsbManager = context.getSystemService(UsbManager::class.java)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            val device = intent.usbDevice() ?: return
            if (!isCamera(device)) return
            when (intent.action) {
                ACTION_PERMISSION ->
                    if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) onGranted(device)
                    else onDenied()
                UsbManager.ACTION_USB_DEVICE_DETACHED -> onDetached()
            }
        }
    }

    fun register() {
        val filter = IntentFilter().apply {
            addAction(ACTION_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerLegacy(filter)
        }
    }

    // Before Android 13 there is no export flag; the permission action is package-scoped.
    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private fun registerLegacy(filter: IntentFilter) {
        context.registerReceiver(receiver, filter)
    }

    fun unregister() {
        runCatching { context.unregisterReceiver(receiver) }
    }

    fun findCamera(): UsbDevice? = manager.deviceList.values.firstOrNull(::isCamera)

    /** Calls [onGranted] directly when permission is already held, otherwise asks the user. */
    fun request(device: UsbDevice) {
        if (manager.hasPermission(device)) {
            onGranted(device)
            return
        }
        // Explicit intent: required for a mutable PendingIntent on Android 14+.
        val intent = Intent(ACTION_PERMISSION).setPackage(context.packageName)
        val pi = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_MUTABLE)
        manager.requestPermission(device, pi)
    }

    companion object {
        private const val ACTION_PERMISSION = "dev.cyrinux.ha360.USB_PERMISSION"

        fun isCamera(d: UsbDevice) = d.vendorId == Protocol.VENDOR_ID && d.productId == Protocol.PRODUCT_ID

        fun Intent.usbDevice(): UsbDevice? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                getParcelableExtra(UsbManager.EXTRA_DEVICE)
            }
    }
}
