package com.emilioeh.semachorus.work

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.PowerManager
import com.emilioeh.semachorus.Trouble
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Watches real phone temperature, battery level/charging state, and internet connectivity. */
class PhoneHealth(private val context: Context) {
    private val power = context.getSystemService(PowerManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val current = MutableStateFlow(Trouble())
    val trouble: StateFlow<Trouble> = current

    private var started = false
    private val thermalListener = PowerManager.OnThermalStatusChangedListener { status ->
        update { copy(hot = status >= PowerManager.THERMAL_STATUS_SEVERE) }
    }
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent == null) return
            update { copy(lowBattery = readLowBattery(intent)) }
        }
    }
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = refreshNetwork()
        override fun onLost(network: Network) = refreshNetwork()
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = refreshNetwork()
    }

    fun start() {
        if (started) return
        started = true
        runCatching {
            val hot = (power?.currentThermalStatus ?: 0) >= PowerManager.THERMAL_STATUS_SEVERE
            val sticky = context.registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val low = sticky?.let(::readLowBattery) ?: false
            val offline = !isOnline()
            current.value = Trouble(hot = hot, lowBattery = low, offline = offline)
        }
        runCatching { power?.addThermalStatusListener(thermalListener) }
        runCatching { connectivity?.registerDefaultNetworkCallback(networkCallback) }
    }

    fun stop() {
        if (!started) return
        started = false
        runCatching { power?.removeThermalStatusListener(thermalListener) }
        runCatching { context.unregisterReceiver(batteryReceiver) }
        runCatching { connectivity?.unregisterNetworkCallback(networkCallback) }
    }

    private fun refreshNetwork() = update { copy(offline = !isOnline()) }

    private fun isOnline(): Boolean {
        val cm = connectivity ?: return true
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun readLowBattery(intent: Intent): Boolean {
        // The cable counts, not what the battery says about itself: that can still say “charging” a while after.
        val charging = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        if (level < 0) return false
        return !charging && (level * 100 / scale) < 20
    }

    private fun update(change: Trouble.() -> Trouble) {
        current.value = current.value.change()
    }
}
