package org.telegram.messenger.proxy

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.FileLog
import org.telegram.messenger.SharedConfig
import org.telegram.tgnet.ConnectionsManager
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class TgWsProxyService : Service() {

    companion object {
        @JvmField
        val isRunning = AtomicBoolean(false)

        @JvmStatic
        fun toggle(context: Context, enable: Boolean) {
            TgWsProxyConfig.setEnabled(context, enable)
            val intent = Intent(context, TgWsProxyService::class.java)
            if (enable) {
                context.startService(intent)
            } else {
                context.stopService(intent)
            }
        }

        @JvmStatic
        fun restartIfRunning(context: Context) {
            if (isRunning.get()) {
                context.stopService(Intent(context, TgWsProxyService::class.java))
                context.startService(Intent(context, TgWsProxyService::class.java))
            }
        }
    }

    private var serverSocket: ServerSocket? = null
    private val executor = Executors.newCachedThreadPool()
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .pingInterval(25, TimeUnit.SECONDS)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (isRunning.compareAndSet(false, true)) {
            val port = TgWsProxyConfig.getPort(this)
            val secret = TgWsProxyConfig.getSecret(this)
            startBridge(port, secret)
        }
        return START_STICKY
    }

    private fun startBridge(port: Int, secret: String) {
        executor.execute {
            try {
                serverSocket = ServerSocket(port, 64, InetAddress.getByName(TgWsProxyConfig.LOCAL_HOST))
                AndroidUtilities.runOnUIThread {
                    applyTelegramProxy(port, secret)
                }
                while (isRunning.get()) {
                    val client = serverSocket?.accept() ?: break
                    executor.execute { handleClient(client) }
                }
            } catch (e: Exception) {
                FileLog.e("TgWsProxy server error", e)
                isRunning.set(false)
            }
        }
    }

    private fun handleClient(client: Socket) {
        var ws: WebSocket? = null
        try {
            client.tcpNoDelay = true
            val input: InputStream = client.getInputStream()
            val output: OutputStream = client.getOutputStream()

            val targetHost = TgWsProxyConfig.getCfProxy(this).ifEmpty {
                TgWsProxyConfig.getWsDomain(this)
            }
            val wsUrl = "wss://$targetHost/apiws"
            val request = Request.Builder()
                .url(wsUrl)
                .header("Sec-WebSocket-Protocol", "binary")
                .build()

            val closed = AtomicBoolean(false)
            ws = httpClient.newWebSocket(request, object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    try {
                        output.write(bytes.toByteArray())
                        output.flush()
                    } catch (e: Exception) {
                        if (closed.compareAndSet(false, true)) {
                            webSocket.close(1000, null)
                            try { client.close() } catch (_: Exception) {}
                        }
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    FileLog.e("TgWsProxy WS failure: $wsUrl", t)
                    if (closed.compareAndSet(false, true)) {
                        try { client.close() } catch (_: Exception) {}
                    }
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (closed.compareAndSet(false, true)) {
                        try { client.close() } catch (_: Exception) {}
                    }
                }
            })

            val buffer = ByteArray(16 * 1024)
            while (isRunning.get() && !closed.get() && !client.isClosed) {
                val read = input.read(buffer)
                if (read <= 0) break
                val sent = ws.send(buffer.toByteString(0, read))
                if (!sent) break
            }
        } catch (e: Exception) {
            FileLog.e("TgWsProxy client error", e)
        } finally {
            try { ws?.close(1000, "EOF") } catch (_: Exception) {}
            try { client.close() } catch (_: Exception) {}
        }
    }

    private fun applyTelegramProxy(port: Int, secret: String) {
        com.exteragram.messenger.proxy.TgWsDebugLog.init(this)
        com.exteragram.messenger.proxy.TgWsDebugLog.logWithStack("LEGACY org.telegram.messenger.proxy.TgWsProxyService.applyTelegramProxy port=" + port)
        SharedConfig.loadProxyList()
        var info = SharedConfig.proxyList.firstOrNull {
            it.address == TgWsProxyConfig.LOCAL_HOST && it.port == port
        }
        if (info == null) {
            info = SharedConfig.ProxyInfo(TgWsProxyConfig.LOCAL_HOST, port, "", "", secret)
            SharedConfig.addProxy(info)
        } else {
            info.secret = secret
        }
        SharedConfig.currentProxy = info
        SharedConfig.saveProxyList()

        val prefs = ApplicationLoader.applicationContext
            .getSharedPreferences("mainconfig", Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean("proxy_enabled", true)
            .putString("proxy_ip", TgWsProxyConfig.LOCAL_HOST)
            .putInt("proxy_port", port)
            .putString("proxy_secret", secret)
            .apply()

        ConnectionsManager.setProxySettings(true, TgWsProxyConfig.LOCAL_HOST, port, "", "", secret)
    }

    override fun onDestroy() {
        isRunning.set(false)
        try { serverSocket?.close() } catch (_: Exception) {}
        executor.shutdownNow()
        AndroidUtilities.runOnUIThread {
            ConnectionsManager.setProxySettings(false, "", 0, "", "", "")
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
