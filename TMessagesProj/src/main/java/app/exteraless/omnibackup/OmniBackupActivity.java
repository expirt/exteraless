package app.exteraless.omnibackup;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.InputType;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Keep;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Standalone Omni-Backup screen (completely separate from Telegator's existing backup UI).
 * Allows password-encrypted full /data/data/<pkg> backup & startup-swapped restore.
 */
@Keep
public class OmniBackupActivity extends BaseFragment {

    private static final int REQ_CREATE_BACKUP = 9401;
    private static final int REQ_PICK_RESTORE = 9402;

    private int headerRow;
    private int createRow;
    private int restoreRow;
    private int infoRow;
    private int rowCount;

    private char[] pendingExportPassword;
    private boolean pendingIncludeMedia;

    @Override
    public boolean onFragmentCreate() {
        rowCount = 0;
        headerRow = rowCount++;
        createRow = rowCount++;
        restoreRow = rowCount++;
        infoRow = rowCount++;
        return super.onFragmentCreate();
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle("Omni-Backup");
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        FrameLayout root = new FrameLayout(context);
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));

        RecyclerListView list = new RecyclerListView(context);
        list.setLayoutManager(new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false));
        list.setAdapter(new RecyclerListView.SelectionAdapter() {
            @Override
            public int getItemCount() {
                return rowCount;
            }

            @Override
            public boolean isEnabled(RecyclerView.ViewHolder holder) {
                int p = holder.getAdapterPosition();
                return p == createRow || p == restoreRow;
            }

            @Override
            public int getItemViewType(int position) {
                if (position == headerRow) return 0;
                if (position == infoRow) return 2;
                return 1;
            }

            @NonNull
            @Override
            public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
                View v;
                if (viewType == 0) {
                    v = new HeaderCell(context);
                    v.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                } else if (viewType == 1) {
                    v = new TextSettingsCell(context);
                    v.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                } else {
                    v = new TextInfoPrivacyCell(context);
                }
                return new RecyclerListView.Holder(v);
            }

            @Override
            public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
                if (position == headerRow) {
                    ((HeaderCell) holder.itemView).setText("Internal Data (/data/data)");
                } else if (position == createRow) {
                    ((TextSettingsCell) holder.itemView).setTextAndValue("Create Omni-Backup", "Encrypted .tgbak", true);
                } else if (position == restoreRow) {
                    ((TextSettingsCell) holder.itemView).setTextAndValue("Omni-Restore", "Verify & restart", false);
                } else if (position == infoRow) {
                    ((TextInfoPrivacyCell) holder.itemView).setText(
                            "Completely separate from Telegator Cloud/Backup. Always password-encrypted with Tink Streaming AEAD + PBKDF2-HMAC-SHA256.\n\n"
                                    + "Note: Android Keystore keys (passcode/biometrics, FCM token) cannot transfer between devices. Restoring an old backup may break secret chats or log sessions out."
                    );
                }
            }
        });
        list.setOnItemClickListener((view, position) -> {
            Activity act = getParentActivity();
            if (act == null) return;
            if (position == createRow) {
                showCreateBackupDialog(act);
            } else if (position == restoreRow) {
                promptPickRestoreFile(this);
            }
        });
        root.addView(list, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        fragmentView = root;
        return fragmentView;
    }

    private void showCreateBackupDialog(Activity activity) {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = AndroidUtilities.dp(20);
        layout.setPadding(pad, AndroidUtilities.dp(12), pad, AndroidUtilities.dp(4));

        int textColor = Theme.getColor(Theme.key_dialogTextBlack, getResourceProvider());
        int hintColor = Theme.getColor(Theme.key_dialogTextHint, getResourceProvider());
        int subColor = Theme.getColor(Theme.key_dialogTextGray3, getResourceProvider());

        TextView warn = new TextView(activity);
        warn.setText("Always password-encrypted. Never uploaded automatically. Media is optional (default OFF).");
        warn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        warn.setTextColor(subColor);
        layout.addView(warn);

        EditText pass = new EditText(activity);
        pass.setHint("Password (min 8 characters)");
        pass.setTextColor(textColor);
        pass.setHintTextColor(hintColor);
        pass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        layout.addView(pass);

        EditText confirm = new EditText(activity);
        confirm.setHint("Confirm password");
        confirm.setTextColor(textColor);
        confirm.setHintTextColor(hintColor);
        confirm.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        layout.addView(confirm);

        CheckBox mediaCb = new CheckBox(activity);
        mediaCb.setText("Include media files (larger backup)");
        mediaCb.setTextColor(textColor);
        mediaCb.setChecked(false);
        layout.addView(mediaCb);

        new AlertDialog.Builder(activity, getResourceProvider())
                .setTitle("Create Omni-Backup")
                .setView(layout)
                .setPositiveButton("Choose Location", (d, w) -> {
                    String p1 = pass.getText().toString();
                    String p2 = confirm.getText().toString();
                    if (p1.length() < 8) {
                        Toast.makeText(activity, "Password must be at least 8 characters.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    if (!p1.equals(p2)) {
                        Toast.makeText(activity, "Passwords do not match.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    pendingExportPassword = p1.toCharArray();
                    pendingIncludeMedia = mediaCb.isChecked();
                    String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
                    Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    intent.setType("application/octet-stream");
                    intent.putExtra(Intent.EXTRA_TITLE, "telegator-omni-" + stamp + ".tgbak");
                    startActivityForResult(intent, REQ_CREATE_BACKUP);
                })
                .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                .show();
    }

    /** Shared helper also called from IntroActivity / LoginActivity Omni-Restore button. */
    public static void promptPickRestoreFile(BaseFragment fragment) {
        Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        new AlertDialog.Builder(activity, fragment.getResourceProvider())
                .setTitle("Omni-Restore")
                .setMessage("Select an encrypted .tgbak Omni-Backup file.\n\nWarning: Restoring an old backup can break secret chats or log sessions out. Any untransferred passcode lock will be cleared automatically so you won't be locked out.")
                .setPositiveButton("Choose File", (d, w) -> {
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    intent.setType("*/*");
                    fragment.startActivityForResult(intent, REQ_PICK_RESTORE);
                })
                .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                .show();
    }

    /** Shared helper to prompt password, verify & stage in noBackupFilesDir, and restart. */
    public static void handleRestoreFilePicked(BaseFragment fragment, Uri uri) {
        Activity activity = fragment.getParentActivity();
        if (activity == null || uri == null) {
            return;
        }
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = AndroidUtilities.dp(20);
        layout.setPadding(pad, AndroidUtilities.dp(12), pad, AndroidUtilities.dp(4));

        EditText pass = new EditText(activity);
        pass.setHint("Backup password");
        pass.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, fragment.getResourceProvider()));
        pass.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, fragment.getResourceProvider()));
        pass.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        layout.addView(pass);

        new AlertDialog.Builder(activity, fragment.getResourceProvider())
                .setTitle("Enter Backup Password")
                .setView(layout)
                .setPositiveButton("Verify & Restore", (d, w) -> {
                    char[] pw = pass.getText().toString().toCharArray();
                    if (pw.length == 0) {
                        Toast.makeText(activity, "Password is required.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    AlertDialog spinner = new AlertDialog(activity, AlertDialog.ALERT_TYPE_SPINNER, fragment.getResourceProvider());
                    spinner.setCanCancel(false);
                    spinner.show();
                    Utilities.globalQueue.postRunnable(() -> {
                        OmniBackupManager.StageResult sr = null;
                        String err = null;
                        try {
                            sr = OmniBackupManager.verifyAndStageRestore(activity.getApplicationContext(), uri, pw);
                        } catch (Throwable t) {
                            err = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
                        }
                        final OmniBackupManager.StageResult finalSr = sr;
                        final String finalErr = err;
                        AndroidUtilities.runOnUIThread(() -> {
                            try { spinner.dismiss(); } catch (Throwable ignored) {}
                            if (finalSr == null) {
                                new AlertDialog.Builder(activity, fragment.getResourceProvider())
                                        .setTitle("Omni-Restore Failed")
                                        .setMessage("Verification failed. Your existing data was not touched.\n\n" + finalErr)
                                        .setPositiveButton(LocaleController.getString(R.string.OK), null)
                                        .show();
                            } else {
                                AlertDialog restartDialog = new AlertDialog.Builder(activity, fragment.getResourceProvider())
                                        .setTitle("Verified — Restart to Apply")
                                        .setMessage("Verified " + finalSr.fileCount + " files (" + (finalSr.stagedBytes / 1024) + " KB).\n\nTelegator will restart now and swap the data before tgnet, databases, or preferences load.")
                                        .setPositiveButton("Restart Now", (d2, w2) -> OmniBackupManager.restartApp(activity))
                                        .create();
                                restartDialog.setCanCancel(false);
                                restartDialog.show();
                            }
                        });
                    });
                })
                .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                .show();
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        super.onActivityResultFragment(requestCode, resultCode, data);
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        Uri uri = data.getData();
        if (requestCode == REQ_CREATE_BACKUP && pendingExportPassword != null) {
            final char[] pw = pendingExportPassword;
            final boolean media = pendingIncludeMedia;
            pendingExportPassword = null;
            AlertDialog spinner = new AlertDialog(activity, AlertDialog.ALERT_TYPE_SPINNER, getResourceProvider());
            spinner.setCanCancel(false);
            spinner.show();
            Utilities.globalQueue.postRunnable(() -> {
                OmniBackupManager.BackupResult res = null;
                String err = null;
                try {
                    res = OmniBackupManager.createBackup(activity.getApplicationContext(), uri, pw, media);
                } catch (Throwable t) {
                    err = t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName();
                }
                final OmniBackupManager.BackupResult finalRes = res;
                final String finalErr = err;
                AndroidUtilities.runOnUIThread(() -> {
                    try { spinner.dismiss(); } catch (Throwable ignored) {}
                    if (finalRes == null) {
                        new AlertDialog.Builder(activity, getResourceProvider())
                                .setTitle("Omni-Backup Failed")
                                .setMessage(finalErr != null ? finalErr : "Unknown error")
                                .setPositiveButton(LocaleController.getString(R.string.OK), null)
                                .show();
                    } else {
                        new AlertDialog.Builder(activity, getResourceProvider())
                                .setTitle("Omni-Backup Created")
                                .setMessage("Files: " + finalRes.fileCount
                                        + "\nRaw size: " + (finalRes.rawBytes / 1024) + " KB"
                                        + "\nMedia included: " + (finalRes.includedMedia ? "Yes" : "No")
                                        + "\nTime: " + finalRes.elapsedMs + " ms")
                                .setPositiveButton(LocaleController.getString(R.string.OK), null)
                                .show();
                    }
                });
            });
        } else if (requestCode == REQ_PICK_RESTORE) {
            handleRestoreFilePicked(this, uri);
        }
    }
}
