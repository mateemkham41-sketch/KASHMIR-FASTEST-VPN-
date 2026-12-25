package com.example

import android.app.Application
import com.example.vpn.data.VpnPreferences
import com.example.vpn.engine.VpnStateHolder
import com.example.vpn.model.LogLevel
import com.tim.basevpn.vpn.api.VpnApplicationsFilter
import com.tim.basevpn.vpn.api.VpnLogger
import com.tim.openvpn.init.initializeOpenVpnLibrary

class AeroVpnApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        val logger = object : VpnLogger {
            override fun log(
                level: VpnLogger.Level,
                tag: String,
                message: String,
                throwable: Throwable?
            ) {
                val mapped = when (level) {
                    VpnLogger.Level.ERROR -> LogLevel.ERROR
                    VpnLogger.Level.WARNING -> LogLevel.WARN
                    VpnLogger.Level.INFO -> LogLevel.INFO
                    VpnLogger.Level.DEBUG, VpnLogger.Level.VERBOSE -> return
                }
                val detail = if (throwable?.message != null) " (${throwable.message})" else ""
                VpnStateHolder.addLog(mapped, "[OpenVPN] $message$detail")
            }
        }

        val appsFilter = VpnApplicationsFilter.Disallowed {
            VpnPreferences(applicationContext).loadSettings().bypassedPackages
        }

        runCatching {
            initializeOpenVpnLibrary(
                { },
                logger,
                null,
                appsFilter
            )
        }
    }
}
