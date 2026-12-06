package com.littlelock.app

import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.littlelock.app.databinding.ActivityVisitorWifiBinding

/**
 * The only screen the visitor PIN opens: a Wi-Fi name and password, handed to Android. With the device-owner role LittleLock
 * saves the network itself; otherwise Android shows its own "Save this network?" window (let through kid mode for a moment, see
 * [Visitor]). Then it waits for the tablet to be online, says so, and tells the parent in Discord (the name only, never the password).
 */
class VisitorWifiActivity : AppCompatActivity() {

    private lateinit var binding: ActivityVisitorWifiBinding
    private var ssid = ""
    private var callback: ConnectivityManager.NetworkCallback? = null
    private val timeout = Runnable { binding.tvStatus.setText(R.string.visitor_wifi_not_yet) }

    private val addNetworks = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        Visitor.endDialog()
        val code = r.data?.getIntegerArrayListExtra(Settings.EXTRA_WIFI_NETWORK_RESULT_LIST)?.firstOrNull()
        when {
            r.resultCode != RESULT_OK -> binding.tvStatus.setText(R.string.visitor_wifi_cancelled)
            code == Settings.ADD_WIFI_RESULT_ALREADY_EXISTS -> waitForInternet(R.string.visitor_wifi_already)
            code == Settings.ADD_WIFI_RESULT_ADD_OR_UPDATE_FAILED -> binding.tvStatus.setText(R.string.visitor_wifi_failed)
            else -> waitForInternet(R.string.visitor_wifi_saved)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Accent.apply(this)
        super.onCreate(savedInstanceState)
        binding = ActivityVisitorWifiBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarInsets()
        binding.cbShowPassword.setOnCheckedChangeListener { _, show ->
            binding.etPassword.inputType = InputType.TYPE_CLASS_TEXT or
                if (show) InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD else InputType.TYPE_TEXT_VARIATION_PASSWORD
            binding.etPassword.setSelection(binding.etPassword.text.length)
        }
        binding.btnConnect.setOnClickListener { connect() }
        binding.btnDone.setOnClickListener { finish() }
    }

    private fun connect() {
        val name = binding.etSsid.text.toString().trim()
        val password = binding.etPassword.text.toString()
        when (Visitor.problem(name, password)) {
            Visitor.Problem.NO_NAME -> return binding.tvStatus.setText(R.string.visitor_wifi_no_name)
            Visitor.Problem.NAME_TOO_LONG -> return binding.tvStatus.setText(R.string.visitor_wifi_long_name)
            Visitor.Problem.BAD_PASSWORD -> return binding.tvStatus.setText(R.string.visitor_wifi_bad_password)
            null -> {}
        }
        ssid = name
        val wifi = applicationContext.getSystemService(WifiManager::class.java) ?: return binding.tvStatus.setText(R.string.visitor_wifi_failed)
        try {
            if (!wifi.isWifiEnabled) @Suppress("DEPRECATION") wifi.setWifiEnabled(true)     // works for the device owner; harmless otherwise
        } catch (e: Exception) {
        }
        if (Kiosk.isOwner(this)) {
            // the device owner may save a network itself: no window from Android at all
            @Suppress("DEPRECATION")
            val conf = WifiConfiguration().apply {
                SSID = "\"$name\""
                if (password.isEmpty()) allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE) else preSharedKey = "\"$password\""
            }
            @Suppress("DEPRECATION")
            val id = try { wifi.addNetwork(conf) } catch (e: Exception) { -1 }
            if (id != -1) {
                @Suppress("DEPRECATION")
                wifi.enableNetwork(id, true)
                return waitForInternet(R.string.visitor_wifi_saved)
            }
        }
        val suggestion = WifiNetworkSuggestion.Builder().setSsid(name).apply { if (password.isNotEmpty()) setWpa2Passphrase(password) }.build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = Intent(Settings.ACTION_WIFI_ADD_NETWORKS)
                .putParcelableArrayListExtra(Settings.EXTRA_WIFI_NETWORK_LIST, arrayListOf(suggestion))
            val handler = intent.resolveActivity(packageManager)
            if (handler != null) {
                Visitor.allowDialog(handler.packageName, SystemClock.elapsedRealtime())
                binding.tvStatus.setText(R.string.visitor_wifi_saving)
                try {
                    addNetworks.launch(intent)
                    return
                } catch (e: Exception) {
                    Visitor.endDialog()
                }
            }
        }
        // Android 10, or no "save network" window on this tablet: suggest the network, and Android joins it when it can
        val status = try { wifi.addNetworkSuggestions(listOf(suggestion)) } catch (e: Exception) { -1 }
        if (status == WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS || status == WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_ADD_DUPLICATE) {
            waitForInternet(R.string.visitor_wifi_suggested)
        } else {
            binding.tvStatus.setText(R.string.visitor_wifi_failed)
        }
    }

    /** Shows [message], then waits (up to 45 seconds) for the tablet to be online over Wi-Fi. */
    private fun waitForInternet(message: Int) {
        binding.tvStatus.setText(message)
        stopWaiting()
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) runOnUiThread { connected() }
            }
        }
        val request = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        try {
            cm.registerNetworkCallback(request, cb)
            callback = cb
        } catch (e: Exception) {
            return
        }
        binding.root.postDelayed(timeout, 45_000L)
    }

    private fun connected() {
        if (callback == null) return
        stopWaiting()
        binding.tvStatus.setText(R.string.visitor_wifi_connected)
        val url = Preferences.getWebhookUrl(this)
        if (!url.isNullOrEmpty()) {
            val name = ssid
            Thread { DiscordWebhookService.sendNote(url, Preferences.titled(this, "📶 Visitor Wi-Fi"), "A visiting adult added the Wi-Fi \"$name\" and the tablet is online.") }.start()
        }
    }

    private fun stopWaiting() {
        binding.root.removeCallbacks(timeout)
        val cb = callback ?: return
        callback = null
        try {
            getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb)
        } catch (e: Exception) {
        }
    }

    override fun onDestroy() {
        stopWaiting()
        super.onDestroy()
    }
}
