package org.telegram.messenger.proxy;

import android.content.Context;
import android.text.InputType;
import android.widget.LinearLayout;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;

public final class TgWsProxyHelper {
    private TgWsProxyHelper() {}

    public static void bindToggleCell(TextCheckCell cell, Context context) {
        boolean running = TgWsProxyService.isRunning.get();
        String value = running
                ? TgWsProxyConfig.LOCAL_HOST + ":" + TgWsProxyConfig.getPort(context)
                : "Disabled";
        cell.setTextAndValueAndCheck("TG WS Proxy", value, running, true, true);
    }

    public static void onToggleClicked(TextCheckCell cell, Context context) {
        boolean next = !TgWsProxyService.isRunning.get();
        TgWsProxyService.toggle(context, next);
        cell.setChecked(next);
        cell.setValue(next
                ? TgWsProxyConfig.LOCAL_HOST + ":" + TgWsProxyConfig.getPort(context)
                : "Disabled");
    }

    public static void bindConfigCell(TextSettingsCell cell, Context context) {
        String domain = TgWsProxyConfig.getCfProxy(context).isEmpty()
                ? TgWsProxyConfig.getWsDomain(context)
                : TgWsProxyConfig.getCfProxy(context);
        cell.setTextAndValue("TG WS Proxy Settings", domain, false);
    }

    public static void showConfigDialog(Context context, Runnable onSaved) {
        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(
                AndroidUtilities.dp(24),
                AndroidUtilities.dp(8),
                AndroidUtilities.dp(24),
                AndroidUtilities.dp(8)
        );

        EditTextBoldCursor portInput = makeInput(
                context,
                "Local port (default 1443)",
                String.valueOf(TgWsProxyConfig.getPort(context)),
                InputType.TYPE_CLASS_NUMBER
        );
        EditTextBoldCursor wsInput = makeInput(
                context,
                "WS domain (e.g. kws1.web.telegram.org)",
                TgWsProxyConfig.getWsDomain(context),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
        );
        EditTextBoldCursor cfInput = makeInput(
                context,
                "CF Worker / proxy domain (optional)",
                TgWsProxyConfig.getCfProxy(context),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
        );

        container.addView(portInput, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 10));
        container.addView(wsInput, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 10));
        container.addView(cfInput, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 4));

        new AlertDialog.Builder(context)
                .setTitle("TG WS Proxy Settings")
                .setView(container)
                .setNeutralButton("New Secret", (d, w) -> {
                    TgWsProxyConfig.regenerateSecret(context);
                    TgWsProxyService.restartIfRunning(context);
                    if (onSaved != null) onSaved.run();
                })
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (d, w) -> {
                    try {
                        int port = Integer.parseInt(portInput.getText().toString().trim());
                        TgWsProxyConfig.setPort(context, port);
                    } catch (NumberFormatException ignored) {}
                    TgWsProxyConfig.setWsDomain(context, wsInput.getText().toString());
                    TgWsProxyConfig.setCfProxy(context, cfInput.getText().toString());
                    TgWsProxyService.restartIfRunning(context);
                    if (onSaved != null) onSaved.run();
                })
                .show();
    }

    private static EditTextBoldCursor makeInput(Context context, String hint, String value, int inputType) {
        EditTextBoldCursor et = new EditTextBoldCursor(context);
        et.setHint(hint);
        et.setText(value);
        et.setInputType(inputType);
        et.setTextSize(16);
        et.setSingleLine(true);
        et.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        et.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint));
        et.setBackgroundDrawable(Theme.createEditTextDrawable(context, true));
        return et;
    }
}
