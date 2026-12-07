package com.liveglance.app.engine.device

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BluetoothConnectionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val device = intent.getParcelableExtra(
            BluetoothDevice.EXTRA_DEVICE,
            BluetoothDevice::class.java
        ) ?: return

        when (intent.action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> {
                BluetoothMonitor.handleConnectionEvent(context, device, connected = true)
            }
            BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                BluetoothMonitor.handleConnectionEvent(context, device, connected = false)
            }
            BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> {
                val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                if (state == BluetoothProfile.STATE_CONNECTED) {
                    BluetoothMonitor.handleConnectionEvent(context, device, connected = true)
                } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                    BluetoothMonitor.handleConnectionEvent(context, device, connected = false)
                }
            }
        }
    }
}
