package org.telegram.messenger.proxy

import android.content.Context
import java.security.SecureRandom

object TgWsProxyConfig {
    private const val PREFS = "tg_ws_proxy_prefs"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_PORT = "port"
    private const val KEY_SECRET = "secret"
    private const val KEY_WS_DOMAIN = "ws_domain"
    private const val KEY_CF_PROXY = "cf_proxy"

    const val LOCAL_HOST = "127.0.0.1"
    const val DEFAULT_PORT = 1443
    const val DEFAULT_WS_DOMAIN = "kws1.web.telegram.org"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @JvmStatic
    fun isEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLED, false)

    @JvmStatic
    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    @JvmStatic
    fun getPort(context: Context): Int =
        prefs(context).getInt(KEY_PORT, DEFAULT_PORT)

    @JvmStatic
    fun setPort(context: Context, port: Int) {
        val safePort = port.coerceIn(1024, 65535)
        prefs(context).edit().putInt(KEY_PORT, safePort).apply()
    }

    @JvmStatic
    fun getSecret(context: Context): String {
        val p = prefs(context)
        val existing = p.getString(KEY_SECRET, null)
        if (!existing.isNullOrBlank()) return existing
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        val generated = "dd" + bytes.joinToString("") { "%02x".format(it) }
        p.edit().putString(KEY_SECRET, generated).apply()
        return generated
    }

    @JvmStatic
    fun setSecret(context: Context, secret: String) {
        val cleaned = secret.trim().lowercase()
        if (cleaned.length >= 32) {
            prefs(context).edit().putString(KEY_SECRET, cleaned).apply()
        }
    }

    @JvmStatic
    fun regenerateSecret(context: Context): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        val generated = "dd" + bytes.joinToString("") { "%02x".format(it) }
        prefs(context).edit().putString(KEY_SECRET, generated).apply()
        return generated
    }

    @JvmStatic
    fun getWsDomain(context: Context): String =
        prefs(context).getString(KEY_WS_DOMAIN, DEFAULT_WS_DOMAIN) ?: DEFAULT_WS_DOMAIN

    @JvmStatic
    fun setWsDomain(context: Context, domain: String) {
        val cleaned = domain.trim().removePrefix("wss://").removePrefix("https://").trimEnd('/')
        prefs(context).edit().putString(KEY_WS_DOMAIN, if (cleaned.isNotEmpty()) cleaned else DEFAULT_WS_DOMAIN).apply()
    }

    @JvmStatic
    fun getCfProxy(context: Context): String =
        prefs(context).getString(KEY_CF_PROXY, "") ?: ""

    @JvmStatic
    fun setCfProxy(context: Context, value: String) {
        prefs(context).edit().putString(KEY_CF_PROXY, value.trim()).apply()
    }
}
