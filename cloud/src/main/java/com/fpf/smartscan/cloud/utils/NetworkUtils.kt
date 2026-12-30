package com.fpf.smartscan.cloud.utils

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState

fun isConnectedToWifi(context: Context): Boolean {
    val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val network = connectivityManager.activeNetwork ?: return false
    val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
    return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
}

fun isNetworkAvailable(context: Context): Boolean {
    val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val network = connectivityManager.activeNetwork ?: return false
    val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}

@Composable
fun rememberNetworkAvailable(context: Context): Boolean {
    val appContext = context.applicationContext

    val state = produceState(
        initialValue = isNetworkAvailable(appContext),
        appContext
    ) {
        val connectivityManager = appContext.getSystemService(
            Context.CONNECTIVITY_SERVICE
        ) as ConnectivityManager

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(
                network: Network,
                capabilities: NetworkCapabilities
            ) {
                value = capabilities.hasCapability(
                    NetworkCapabilities.NET_CAPABILITY_INTERNET
                ) && capabilities.hasCapability(
                    NetworkCapabilities.NET_CAPABILITY_VALIDATED
                )
            }

            override fun onLost(network: Network) {
                value = false
            }
        }

        connectivityManager.registerDefaultNetworkCallback(callback)

        awaitDispose {
            connectivityManager.unregisterNetworkCallback(callback)
        }
    }

    return state.value
}

@Composable
fun rememberWifiConnected(context: Context): Boolean {
    val appContext = context.applicationContext

    val state = produceState(
        initialValue = isConnectedToWifi(appContext),
        appContext
    ) {
        val connectivityManager = appContext.getSystemService(
            Context.CONNECTIVITY_SERVICE
        ) as ConnectivityManager

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(
                network: Network,
                capabilities: NetworkCapabilities
            ) {
                value = capabilities.hasTransport(
                    NetworkCapabilities.TRANSPORT_WIFI
                )
            }

            override fun onLost(network: Network) {
                value = isConnectedToWifi(appContext)
            }
        }

        connectivityManager.registerDefaultNetworkCallback(callback)

        awaitDispose {
            connectivityManager.unregisterNetworkCallback(callback)
        }
    }

    return state.value
}