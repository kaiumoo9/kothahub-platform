package com.example.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class NetworkConnectivityObserver(context: Context) {

    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val validNetworks = mutableSetOf<Network>()
    private val _isOnline = MutableStateFlow(checkCurrentlyOnline())
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val caps = connectivityManager.getNetworkCapabilities(network)
            if (isValidatedInternet(caps)) {
                synchronized(validNetworks) {
                    validNetworks.add(network)
                }
                _isOnline.value = true
            }
        }

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities
        ) {
            synchronized(validNetworks) {
                if (isValidatedInternet(networkCapabilities)) {
                    validNetworks.add(network)
                } else {
                    validNetworks.remove(network)
                }
                _isOnline.value = validNetworks.isNotEmpty()
            }
        }

        override fun onLost(network: Network) {
            synchronized(validNetworks) {
                validNetworks.remove(network)
                _isOnline.value = validNetworks.isNotEmpty() || checkCurrentlyOnline()
            }
        }

        override fun onUnavailable() {
            synchronized(validNetworks) {
                if (validNetworks.isEmpty()) {
                    _isOnline.value = false
                }
            }
        }
    }

    init {
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching {
            connectivityManager.registerNetworkCallback(request, networkCallback)
        }
    }

    fun checkCurrentlyOnline(): Boolean {
        val activeNetwork = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(activeNetwork) ?: return false
        return isValidatedInternet(capabilities)
    }

    fun refreshState(): Boolean {
        val online = checkCurrentlyOnline()
        _isOnline.value = online
        return online
    }

    fun unregister() {
        runCatching {
            connectivityManager.unregisterNetworkCallback(networkCallback)
        }
    }

    private fun isValidatedInternet(capabilities: NetworkCapabilities?): Boolean {
        if (capabilities == null) return false
        val hasInternet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val isValidated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        return hasInternet && isValidated
    }
}
