package app.lumen.launcher

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.provider.Settings
import android.view.View
import java.util.TimeZone

/** The projector's own functions behind the dock: HDMI inputs, projector settings, Wi-Fi, Bluetooth. */
class DeviceMenus(
    private val activity: Activity,
    private val overlays: Overlays,
    private val toast: (String) -> Unit,
) {
    private val menu get() = overlays.menu

    /** HDMI inputs. This projector does not report whether a cable is plugged in, so no status is claimed. */
    private fun inputs(): List<TvInputInfo> {
        val tim = activity.getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager ?: return emptyList()
        return tim.tvInputList.filter { it.isPassthroughInput }.sortedBy { inputLabel(it) }
    }

    private fun inputLabel(info: TvInputInfo) =
        info.loadCustomLabel(activity)?.toString()?.takeIf { it.isNotBlank() } ?: info.loadLabel(activity).toString()

    fun inputSummary(): String {
        val list = inputs()
        if (list.isEmpty()) return "Keine Eingänge gefunden"
        return list.joinToString(" · ") { inputLabel(it) } + " – Konsole, Apple TV, Laptop"
    }

    fun showInputs(focus: View?) {
        val list = inputs()
        menu.build("Eingang", "Gerät per HDMI anschließen, dann hier öffnen.")
        for (info in list) menu.row(inputLabel(info), "›") { overlays.closeAll(); openInput(info) }
        if (list.isEmpty()) menu.row("Keine HDMI-Eingänge gefunden")
        overlays.open(menu, focus)
    }

    private fun openInput(info: TvInputInfo) {
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(info.id)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            toast(activity.getString(R.string.no_inputs))
        }
    }

    fun showProjector(focus: View?) {
        menu.build("Projektor")
        menu.row("Trapezkorrektur", "›", "Bild gerade ziehen") { overlays.closeAll(); openSystem("com.android.tv.settings.action.KEYSTONE_SETTING") }
        menu.row("Turbo-Helligkeit", "›", "Lichtleistung des Projektors") { overlays.closeAll(); openSystem("com.android.tv.settings.action.TURBO_LIGHT_SETTING") }
        menu.row("Ton", "›", "Lautsprecher und Klang") { overlays.closeAll(); openSystem(Settings.ACTION_SOUND_SETTINGS) }
        menu.row("Bildschirmschoner", "›", "Lumen Showcase als Bildschirmschoner") { overlays.closeAll(); openSystem("android.settings.DREAM_SETTINGS") }
        menu.row("Datum & Uhrzeit", "›", "Zeitzone: ${TimeZone.getDefault().id}") { overlays.closeAll(); openSystem(Settings.ACTION_DATE_SETTINGS) }
        overlays.open(menu, focus)
    }

    fun wifiStatus(): String {
        val cm = activity.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork) ?: return "Nicht verbunden"
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return "Per Kabel verbunden"
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "Verbunden"
        @Suppress("DEPRECATION")
        val rssi = activity.applicationContext.getSystemService(WifiManager::class.java)?.connectionInfo?.rssi ?: return "Verbunden"
        @Suppress("DEPRECATION")
        val level = WifiManager.calculateSignalLevel(rssi, 4)
        return "Verbunden · Signal " + listOf("schwach", "mittel", "gut", "sehr gut")[level.coerceIn(0, 3)]
    }

    fun openBluetooth() {
        for (action in listOf(Settings.ACTION_BLUETOOTH_SETTINGS, "com.google.android.intent.action.CONNECT_INPUT", Settings.ACTION_SETTINGS)) {
            try {
                activity.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: ActivityNotFoundException) {
            }
        }
    }

    /** A system screen by its action; the general settings if this projector does not have that one. */
    fun openSystem(action: String) {
        try {
            activity.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            try {
                activity.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: ActivityNotFoundException) {
                toast(activity.getString(R.string.launch_failed))
            }
        }
    }
}
