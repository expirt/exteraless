package com.exteragram.messenger.proxy

import android.content.Context
import android.graphics.Typeface
import android.text.InputType
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController.getString
import org.telegram.messenger.MessagesController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.messenger.Utilities
import org.telegram.tgnet.ConnectionsManager
import org.telegram.ui.ActionBar.ActionBar
import org.telegram.ui.ActionBar.AlertDialog
import org.telegram.ui.ActionBar.BaseFragment
import org.telegram.ui.ActionBar.Theme
import org.telegram.ui.Cells.HeaderCell
import org.telegram.ui.Cells.ShadowSectionCell
import org.telegram.ui.Cells.TextCheckCell
import org.telegram.ui.Cells.TextInfoPrivacyCell
import org.telegram.ui.Cells.TextSettingsCell
import org.telegram.ui.Components.BulletinFactory
import org.telegram.ui.Components.EditTextBoldCursor
import org.telegram.ui.Components.LayoutHelper
import org.telegram.ui.Components.RecyclerListView

/**
 * Full standalone TG WS Proxy settings screen (all NotRusted options + live logs).
 * Runs purely on the native libtgwsproxy engine without creating fake user proxy rows.
 */
class TgWsProxySettingsActivity : BaseFragment() {

    private lateinit var listView: RecyclerListView
    private lateinit var adapter: ListAdapter
    private lateinit var config: TgWsProxyConfig

    private var rowCount = 0
    private var enableHeaderRow = -1
    private var enableRow = -1
    private var statusRow = -1
    private var enableShadowRow = -1

    private var serverHeaderRow = -1
    private var bindIpRow = -1
    private var portRow = -1
    private var autoPortFallbackRow = -1
    private var secretRow = -1
    private var serverShadowRow = -1

    private var perfHeaderRow = -1
    private var poolSizeRow = -1
    private var bufferSizeRow = -1
    private var perfShadowRow = -1

    private var cfHeaderRow = -1
    private var cfProxyEnabledRow = -1
    private var cfProxyPriorityRow = -1
    private var customCfDomainsRow = -1
    private var cfWorkerDomainsRow = -1
    private var fakeTlsDomainRow = -1
    private var cfShadowRow = -1

    private var advancedHeaderRow = -1
    private var proxyProtocolRow = -1
    private var dcIpsRow = -1
    private var disableSecureRow = -1
    private var forceTestDcRow = -1
    private var advancedShadowRow = -1

    private var logsHeaderRow = -1
    private var verboseRow = -1
    private var viewLogsRow = -1
    private var infoRow = -1

    override fun onFragmentCreate(): Boolean {
        val ctx = context ?: org.telegram.messenger.ApplicationLoader.applicationContext
        if (ctx != null) {
            config = TgWsProxyConfig.load(ctx)
        }
        updateRows()
        return super.onFragmentCreate()
    }

    private fun updateRows() {
        rowCount = 0
        enableHeaderRow = rowCount++
        enableRow = rowCount++
        statusRow = rowCount++
        enableShadowRow = rowCount++

        serverHeaderRow = rowCount++
        bindIpRow = rowCount++
        portRow = rowCount++
        autoPortFallbackRow = rowCount++
        secretRow = rowCount++
        serverShadowRow = rowCount++

        perfHeaderRow = rowCount++
        poolSizeRow = rowCount++
        bufferSizeRow = rowCount++
        perfShadowRow = rowCount++

        cfHeaderRow = rowCount++
        cfProxyEnabledRow = rowCount++
        cfProxyPriorityRow = rowCount++
        customCfDomainsRow = rowCount++
        cfWorkerDomainsRow = rowCount++
        fakeTlsDomainRow = rowCount++
        cfShadowRow = rowCount++

        advancedHeaderRow = rowCount++
        proxyProtocolRow = rowCount++
        dcIpsRow = rowCount++
        disableSecureRow = rowCount++
        forceTestDcRow = rowCount++
        advancedShadowRow = rowCount++

        logsHeaderRow = rowCount++
        verboseRow = rowCount++
        viewLogsRow = rowCount++
        infoRow = rowCount++
    }

    override fun createView(context: Context): View {
        config = TgWsProxyConfig.load(context)
        updateRows()
        actionBar.setBackButtonImage(R.drawable.ic_ab_back)
        actionBar.setAllowOverlayTitle(true)
        actionBar.setTitle("TG WS Proxy")
        actionBar.setActionBarMenuOnItemClick(object : ActionBar.ActionBarMenuOnItemClick() {
            override fun onItemClick(id: Int) {
                if (id == -1) finishFragment()
            }
        })

        val root = FrameLayout(context)
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray))

        listView = RecyclerListView(context)
        listView.layoutManager = LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false)
        adapter = ListAdapter(context)
        listView.adapter = adapter
        listView.setOnItemClickListener { _, position -> onRowClick(position) }
        root.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT.toFloat()))

        fragmentView = root
        return fragmentView
    }

    override fun onResume() {
        super.onResume()
        if (::adapter.isInitialized) adapter.notifyDataSetChanged()
    }

    private fun onRowClick(position: Int) {
        val ctx = parentActivity ?: return
        when (position) {
            enableRow -> toggleEngine(ctx)
            bindIpRow -> showTextInput("Bind IP", config.bindIp, InputType.TYPE_CLASS_TEXT) { v ->
                if (v.isBlank()) {
                    BulletinFactory.of(this).createErrorBulletin("Invalid bind IP").show()
                } else {
                    saveAndMaybeRestart(ctx, config.copy(bindIp = v.trim()))
                }
            }
            portRow -> showTextInput("Local Port", config.port.toString(), InputType.TYPE_CLASS_NUMBER) { v ->
                val p = v.trim().toIntOrNull()
                if (p == null || p !in 1..65535) {
                    BulletinFactory.of(this).createErrorBulletin("Port must be 1..65535").show()
                } else {
                    saveAndMaybeRestart(ctx, config.copy(port = p))
                }
            }
            autoPortFallbackRow -> saveAndMaybeRestart(ctx, config.copy(autoPortFallback = !config.autoPortFallback))
            secretRow -> showSecretDialog(ctx)
            poolSizeRow -> showTextInput("Pool Size", config.poolSize.toString(), InputType.TYPE_CLASS_NUMBER) { v ->
                val n = v.trim().toIntOrNull()
                if (n == null || n !in 1..64) {
                    BulletinFactory.of(this).createErrorBulletin("Pool size must be 1..64").show()
                } else {
                    saveAndMaybeRestart(ctx, config.copy(poolSize = n))
                }
            }
            bufferSizeRow -> showTextInput("Buffer Size (KB)", config.bufferSizeKb.toString(), InputType.TYPE_CLASS_NUMBER) { v ->
                val n = v.trim().toIntOrNull()
                if (n == null || n !in 4..4096) {
                    BulletinFactory.of(this).createErrorBulletin("Buffer size must be 4..4096 KB").show()
                } else {
                    saveAndMaybeRestart(ctx, config.copy(bufferSizeKb = n))
                }
            }
            cfProxyEnabledRow -> saveAndMaybeRestart(ctx, config.copy(cfProxyEnabled = !config.cfProxyEnabled))
            cfProxyPriorityRow -> saveAndMaybeRestart(ctx, config.copy(cfProxyPriority = !config.cfProxyPriority))
            customCfDomainsRow -> showTextInput("Custom CF Domains", config.customCfDomains, InputType.TYPE_CLASS_TEXT) { v ->
                saveAndMaybeRestart(ctx, config.copy(customCfDomains = v.trim()))
            }
            cfWorkerDomainsRow -> showTextInput("CF Worker Domains", config.cfWorkerDomains, InputType.TYPE_CLASS_TEXT) { v ->
                saveAndMaybeRestart(ctx, config.copy(cfWorkerDomains = v.trim()))
            }
            fakeTlsDomainRow -> showTextInput("Fake TLS Domain", config.fakeTlsDomain, InputType.TYPE_CLASS_TEXT) { v ->
                saveAndMaybeRestart(ctx, config.copy(fakeTlsDomain = v.trim()))
            }
            proxyProtocolRow -> saveAndMaybeRestart(ctx, config.copy(proxyProtocol = !config.proxyProtocol))
            dcIpsRow -> showTextInput("DC IPs Override", config.dcIps, InputType.TYPE_CLASS_TEXT) { v ->
                saveAndMaybeRestart(ctx, config.copy(dcIps = v.trim()))
            }
            disableSecureRow -> saveAndMaybeRestart(ctx, config.copy(disableSecure = !config.disableSecure))
            forceTestDcRow -> saveAndMaybeRestart(ctx, config.copy(forceTestDc = !config.forceTestDc))
            verboseRow -> saveAndMaybeRestart(ctx, config.copy(verbose = !config.verbose))
            viewLogsRow -> showLogsDialog(ctx)
        }
    }

    private fun toggleEngine(ctx: Context) {
        val appCtx = ctx.applicationContext
        val enable = TgWsProxyBridge.getState() != TgWsProxyBridge.State.RUNNING
        Utilities.globalQueue.postRunnable {
            if (enable) {
                val res = TgWsProxyBridge.ensureStarted(appCtx, config, true)
                if (res.ok) TgWsProxyHelper.setAutoStartEnabled(appCtx, true)
                AndroidUtilities.runOnUIThread {
                    if (res.ok) {
                        TgWsProxyHelper.applyProxyToTelegram(appCtx, config.bindIp, res.boundPort, res.secretWithPrefix)
                        BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, "TG WS Proxy started on port ${res.boundPort}").show()
                    } else {
                        BulletinFactory.of(this).createErrorBulletin(res.error ?: "Failed to start TG WS Proxy").show()
                    }
                    adapter.notifyDataSetChanged()
                }
            } else {
                TgWsProxyHelper.setAutoStartEnabled(appCtx, false)
                TgWsProxyBridge.stop(appCtx)
                AndroidUtilities.runOnUIThread {
                    MessagesController.getGlobalMainSettings().edit().putBoolean("proxy_enabled", false).apply()
                    ConnectionsManager.setProxySettings(false, null)
                    NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxySettingsChanged)
                    adapter.notifyDataSetChanged()
                }
            }
        }
    }

    private fun saveAndMaybeRestart(ctx: Context, next: TgWsProxyConfig) {
        config = next.sanitized()
        TgWsProxyConfig.save(ctx, config)
        adapter.notifyDataSetChanged()
        if (TgWsProxyBridge.getState() == TgWsProxyBridge.State.RUNNING) {
            val appCtx = ctx.applicationContext
            Utilities.globalQueue.postRunnable {
                val res = TgWsProxyBridge.reconfigure(appCtx, config)
                AndroidUtilities.runOnUIThread {
                    if (res.ok) {
                        TgWsProxyHelper.applyProxyToTelegram(appCtx, config.bindIp, res.boundPort, res.secretWithPrefix)
                        BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, "TG WS Proxy restarted").show()
                    } else {
                        BulletinFactory.of(this).createErrorBulletin(res.error ?: "Restart failed").show()
                    }
                    adapter.notifyDataSetChanged()
                }
            }
        }
    }

    private fun showTextInput(title: String, initial: String, inputType: Int, onSave: (String) -> Unit) {
        val ctx = parentActivity ?: return
        val input = EditTextBoldCursor(ctx).apply {
            setText(initial)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
            setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText))
            setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText))
            setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText4))
            this.inputType = inputType
            isSingleLine = true
            setSelection(text.length)
        }
        val wrap = FrameLayout(ctx)
        wrap.addView(input, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat(), 0, 20f, 12f, 20f, 8f))
        AlertDialog.Builder(ctx, resourceProvider)
            .setTitle(title)
            .setView(wrap)
            .setPositiveButton(getString(R.string.Save)) { _, _ -> onSave(input.text.toString()) }
            .setNegativeButton(getString(R.string.Cancel), null)
            .show()
    }

    private fun showSecretDialog(ctx: Context) {
        val input = EditTextBoldCursor(ctx).apply {
            setText(config.secret)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14f)
            setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText))
            setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText4))
            isSingleLine = true
            setSelection(text.length)
        }
        val wrap = FrameLayout(ctx)
        wrap.addView(input, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT.toFloat(), 0, 20f, 12f, 20f, 8f))
        AlertDialog.Builder(ctx, resourceProvider)
            .setTitle("Secret")
            .setView(wrap)
            .setPositiveButton(getString(R.string.Save)) { _, _ ->
                saveAndMaybeRestart(ctx, config.copy(secret = input.text.toString().trim()))
            }
            .setNeutralButton("Regenerate") { _, _ ->
                saveAndMaybeRestart(ctx, config.copy(secret = TgWsProxyConfig.generateRandomSecret()))
            }
            .setNegativeButton(getString(R.string.Cancel), null)
            .show()
    }

    private fun showLogsDialog(ctx: Context) {
        val rawLogs = try { TgWsProxyBridge.getLogs() } catch (_: Throwable) { "" }
        val text = if (rawLogs.isBlank()) "No logs yet." else rawLogs
        val tv = TextView(ctx).apply {
            this.text = text
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11f)
            setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText))
            setTextIsSelectable(true)
            val pad = AndroidUtilities.dp(16f)
            setPadding(pad, pad, pad, pad)
        }
        val scroll = ScrollView(ctx)
        scroll.addView(tv)
        AlertDialog.Builder(ctx, resourceProvider)
            .setTitle("TG WS Proxy Logs")
            .setView(scroll)
            .setPositiveButton(getString(R.string.OK), null)
            .setNeutralButton("Copy") { _, _ ->
                AndroidUtilities.addToClipboard(text)
                BulletinFactory.of(this).createCopyBulletin("Logs copied").show()
            }
            .setNegativeButton("Clear") { _, _ ->
                try { TgWsProxyBridge.clearLogs() } catch (_: Throwable) {}
                BulletinFactory.of(this).createSimpleBulletin(R.raw.info, "Logs cleared").show()
            }
            .show()
    }

    private fun statusText(): String {
        val state = TgWsProxyBridge.getState()
        return when (state) {
            TgWsProxyBridge.State.RUNNING -> "Running (${config.bindIp}:${TgWsProxyBridge.getBoundPort()})"
            TgWsProxyBridge.State.STOPPING -> "Stopping..."
            TgWsProxyBridge.State.STARTING -> "Starting..."
            else -> "Stopped"
        }
    }

    private inner class ListAdapter(private val context: Context) : RecyclerListView.SelectionAdapter() {
        override fun getItemCount(): Int = rowCount

        override fun isEnabled(holder: RecyclerView.ViewHolder): Boolean {
            val p = holder.adapterPosition
            return p != enableHeaderRow && p != enableShadowRow && p != statusRow
                    && p != serverHeaderRow && p != serverShadowRow
                    && p != perfHeaderRow && p != perfShadowRow
                    && p != cfHeaderRow && p != cfShadowRow
                    && p != advancedHeaderRow && p != advancedShadowRow
                    && p != logsHeaderRow && p != infoRow
        }

        override fun getItemViewType(position: Int): Int = when (position) {
            enableHeaderRow, serverHeaderRow, perfHeaderRow, cfHeaderRow, advancedHeaderRow, logsHeaderRow -> 0
            enableRow, autoPortFallbackRow, cfProxyEnabledRow, cfProxyPriorityRow, proxyProtocolRow, disableSecureRow, forceTestDcRow, verboseRow -> 1
            enableShadowRow, serverShadowRow, perfShadowRow, cfShadowRow, advancedShadowRow -> 3
            infoRow -> 4
            else -> 2
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val view: View = when (viewType) {
                0 -> HeaderCell(context).apply { setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite)) }
                1 -> TextCheckCell(context).apply { setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite)) }
                2 -> TextSettingsCell(context).apply { setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite)) }
                3 -> ShadowSectionCell(context)
                else -> TextInfoPrivacyCell(context)
            }
            return RecyclerListView.Holder(view)
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (holder.itemViewType) {
                0 -> {
                    val h = holder.itemView as HeaderCell
                    h.setText(
                        when (position) {
                            enableHeaderRow -> "Engine"
                            serverHeaderRow -> "Server"
                            perfHeaderRow -> "Performance"
                            cfHeaderRow -> "Cloudflare & Fake TLS"
                            advancedHeaderRow -> "Advanced"
                            else -> "Logs"
                        }
                    )
                }
                1 -> {
                    val c = holder.itemView as TextCheckCell
                    when (position) {
                        enableRow -> c.setTextAndCheck("Enable TG WS Proxy", TgWsProxyBridge.getState() == TgWsProxyBridge.State.RUNNING, true)
                        autoPortFallbackRow -> c.setTextAndCheck("Auto Port Fallback", config.autoPortFallback, true)
                        cfProxyEnabledRow -> c.setTextAndCheck("Enable CF Proxy", config.cfProxyEnabled, true)
                        cfProxyPriorityRow -> c.setTextAndCheck("CF Proxy Priority", config.cfProxyPriority, true)
                        proxyProtocolRow -> c.setTextAndCheck("Proxy Protocol", config.proxyProtocol, true)
                        disableSecureRow -> c.setTextAndCheck("Disable Secure Mode", config.disableSecure, true)
                        forceTestDcRow -> c.setTextAndCheck("Force Test DC", config.forceTestDc, true)
                        verboseRow -> c.setTextAndCheck("Verbose Logging", config.verbose, true)
                    }
                }
                2 -> {
                    val s = holder.itemView as TextSettingsCell
                    when (position) {
                        statusRow -> s.setTextAndValue("Status", statusText(), false)
                        bindIpRow -> s.setTextAndValue("Bind IP", config.bindIp, true)
                        portRow -> s.setTextAndValue("Local Port", config.port.toString(), true)
                        secretRow -> s.setTextAndValue("Secret", if (config.secret.length > 10) config.secret.take(10) + "…" else config.secret, false)
                        poolSizeRow -> s.setTextAndValue("Pool Size", config.poolSize.toString(), true)
                        bufferSizeRow -> s.setTextAndValue("Buffer Size (KB)", config.bufferSizeKb.toString(), false)
                        customCfDomainsRow -> s.setTextAndValue("Custom CF Domains", config.customCfDomains.ifEmpty { "None" }, true)
                        cfWorkerDomainsRow -> s.setTextAndValue("CF Worker Domains", config.cfWorkerDomains.ifEmpty { "None" }, true)
                        fakeTlsDomainRow -> s.setTextAndValue("Fake TLS Domain", config.fakeTlsDomain.ifEmpty { "None" }, false)
                        dcIpsRow -> s.setTextAndValue("DC IPs Override", config.dcIps.ifEmpty { "Default" }, false)
                        viewLogsRow -> s.setTextAndValue("View Logs", "Tap to open", false)
                    }
                }
                4 -> {
                    (holder.itemView as TextInfoPrivacyCell).setText(
                        "Standalone native Rust TG WS Proxy engine (libtgwsproxy.so). Runs independently from your saved SOCKS5 / MTProto proxy list."
                    )
                }
            }
        }
    }
}
