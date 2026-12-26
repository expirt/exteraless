package app.exteraless.settings;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.ShadowSectionCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;

/**
 * Native Telegator Features hub (Telegator Preferences -> Telegator Features).
 * Hosts built-in toggleable enhancements ported from plugins and Quanta!.
 */
public class TelegatorFeaturesActivity extends BaseFragment {

    private static final int TYPE_HEADER = 0;
    private static final int TYPE_CHECK = 1;
    private static final int TYPE_VALUE = 2;
    private static final int TYPE_SHADOW = 3;
    private static final int TYPE_INFO = 4;

    private static final class Entry {
        final int type;
        final String title;
        final String subtitle;
        final String key;

        Entry(int type, String title, String subtitle, String key) {
            this.type = type;
            this.title = title;
            this.subtitle = subtitle;
            this.key = key;
        }
    }

    private final ArrayList<Entry> entries = new ArrayList<>();
    private RecyclerListView listView;
    private ListAdapter adapter;

    @Override
    public boolean onFragmentCreate() {
        buildEntries();
        return super.onFragmentCreate();
    }

    private void buildEntries() {
        entries.clear();

        entries.add(new Entry(TYPE_HEADER, "Media & Downloads", null, null));
        entries.add(new Entry(TYPE_CHECK, "Keep Background Downloads",
                "Continue downloading files after leaving a chat", TelegatorFeaturesConfig.KEEP_BACKGROUND_DOWNLOADS));
        entries.add(new Entry(TYPE_CHECK, "Rename Files Before Sending",
                "Edit file name before uploading a document", TelegatorFeaturesConfig.RENAME_FILE_BEFORE_SEND));
        entries.add(new Entry(TYPE_CHECK, "Always Show Download Manager",
                "Keep download manager shortcut accessible", TelegatorFeaturesConfig.ALWAYS_SHOW_DOWNLOAD_MANAGER));
        entries.add(new Entry(TYPE_SHADOW, null, null, null));

        entries.add(new Entry(TYPE_HEADER, "Chats & Messages", null, null));
        entries.add(new Entry(TYPE_CHECK, "Online Dot in Chat Header",
                "Show a green dot on the avatar when the contact is online", TelegatorFeaturesConfig.ONLINE_DOT_IN_CHAT));
        entries.add(new Entry(TYPE_CHECK, "No Forward & Delete Limit",
                "Bypass the 100-message batch selection limit", TelegatorFeaturesConfig.NO_FORWARD_LIMIT));
        entries.add(new Entry(TYPE_CHECK, "Hide Bot Button in Input Bar",
                "Keep the message input bar cleaner", TelegatorFeaturesConfig.HIDE_BOT_BUTTON));
        entries.add(new Entry(TYPE_CHECK, "Always Show Schedule Button",
                "Show send-scheduled shortcut without long press", TelegatorFeaturesConfig.ALWAYS_SHOW_SCHEDULE));
        entries.add(new Entry(TYPE_VALUE, "Custom Emoji in Notifications",
                "Choose how incoming custom emojis appear in alerts", TelegatorFeaturesConfig.NOTIFICATION_CUSTOM_EMOJI_MODE));
        entries.add(new Entry(TYPE_CHECK, "Disable Emoji Suggestions",
                "Turn off floating emoji popups while typing", TelegatorFeaturesConfig.DISABLE_EMOJI_SUGGESTIONS));
        entries.add(new Entry(TYPE_CHECK, "Hide Star Reaction",
                "Remove paid Star reaction from menus", TelegatorFeaturesConfig.HIDE_STAR_REACTION));
        entries.add(new Entry(TYPE_CHECK, "Disable Link Previews",
                "Do not generate link preview cards when sending", TelegatorFeaturesConfig.DISABLE_LINK_PREVIEW));
        entries.add(new Entry(TYPE_SHADOW, null, null, null));

        entries.add(new Entry(TYPE_HEADER, "Privacy & Safety", null, null));
        entries.add(new Entry(TYPE_CHECK, "Hide Phone Number in Profiles",
                "Mask phone numbers for safer screenshots", TelegatorFeaturesConfig.HIDE_PHONE_IN_PROFILE));
        entries.add(new Entry(TYPE_CHECK, "Confirm External Links",
                "Ask before opening external or deep links", TelegatorFeaturesConfig.CONFIRM_EXTERNAL_LINKS));
        entries.add(new Entry(TYPE_CHECK, "Disable Auto Web Login",
                "Prevent automatic Telegram web authorization", TelegatorFeaturesConfig.DISABLE_AUTO_WEB_LOGIN));
        entries.add(new Entry(TYPE_SHADOW, null, null, null));

        entries.add(new Entry(TYPE_HEADER, "Navigation & Profiles", null, null));
        entries.add(new Entry(TYPE_CHECK, "Unread Badge on Back Button",
                "Display unread chat count on the back arrow", TelegatorFeaturesConfig.UNREAD_BADGE_ON_BACK));
        entries.add(new Entry(TYPE_CHECK, "Mutual Contact Indicator",
                "Show when a contact has added you back", TelegatorFeaturesConfig.MUTUAL_CONTACT_INDICATOR));
        entries.add(new Entry(TYPE_INFO, "Built-in native features — zero plugins or Python overhead required.", null, null));
    }

    private void showNotificationEmojiModeDialog(View rowView) {
        if (getParentActivity() == null) {
            return;
        }
        final CharSequence[] options = {
                "Off (Normal emoji)",
                "Small Inline PNG (Wide transparent)",
                "Right Thumbnail (Compact icon)"
        };
        new AlertDialog.Builder(getParentActivity(), resourceProvider)
                .setTitle("Custom Emoji in Notifications")
                .setItems(options, (d, which) -> {
                    TelegatorFeaturesConfig.setNotificationCustomEmojiMode(which);
                    if (rowView instanceof TextSettingsCell) {
                        ((TextSettingsCell) rowView).setTextAndValue(
                                "Custom Emoji in Notifications",
                                TelegatorFeaturesConfig.getNotificationCustomEmojiModeLabel(),
                                true);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showJpegQualityDialog(View rowView) {
        if (getParentActivity() == null) {
            return;
        }
        Context ctx = getParentActivity();
        int initial = Math.max(0, Math.min(100, TelegatorFeaturesConfig.getJpegQuality()));
        final int[] pending = {initial};

        android.widget.LinearLayout wrap = new android.widget.LinearLayout(ctx);
        wrap.setOrientation(android.widget.LinearLayout.VERTICAL);
        wrap.setPadding(org.telegram.messenger.AndroidUtilities.dp(24),
                org.telegram.messenger.AndroidUtilities.dp(12),
                org.telegram.messenger.AndroidUtilities.dp(24),
                org.telegram.messenger.AndroidUtilities.dp(8));

        android.widget.TextView label = new android.widget.TextView(ctx);
        label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 16);
        label.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        label.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourceProvider));
        label.setText(initial == 0 ? "0% (Default)" : (initial + "%"));
        wrap.addView(label, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 12));

        android.widget.SeekBar seek = new android.widget.SeekBar(ctx);
        seek.setMax(100);
        seek.setProgress(initial);
        seek.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(android.widget.SeekBar seekBar, int progress, boolean fromUser) {
                pending[0] = progress;
                label.setText(progress == 0 ? "0% (Default)" : (progress + "%"));
            }

            @Override
            public void onStartTrackingTouch(android.widget.SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(android.widget.SeekBar seekBar) {}
        });
        wrap.addView(seek, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        new AlertDialog.Builder(ctx, resourceProvider)
                .setTitle("Photo Upload Quality (0%–100%)")
                .setView(wrap)
                .setPositiveButton("Save", (d, w) -> {
                    TelegatorFeaturesConfig.setJpegQuality(pending[0]);
                    if (rowView instanceof TextSettingsCell) {
                        ((TextSettingsCell) rowView).setTextAndValue("Photo Upload Quality", TelegatorFeaturesConfig.getJpegQualityLabel(), true);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    @Override
    public View createView(Context context) {
        if (entries.isEmpty()) {
            buildEntries();
        }
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle("Telegator Features");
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

        listView = new RecyclerListView(context);
        listView.setLayoutManager(new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false));
        adapter = new ListAdapter(context);
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((view, position) -> {
            if (position < 0 || position >= entries.size()) {
                return;
            }
            Entry e = entries.get(position);
            if (e.type == TYPE_CHECK && e.key != null) {
                boolean next = TelegatorFeaturesConfig.toggle(e.key);
                if (view instanceof TextCheckCell) {
                    ((TextCheckCell) view).setChecked(next);
                }
            } else if (e.type == TYPE_VALUE && TelegatorFeaturesConfig.NOTIFICATION_CUSTOM_EMOJI_MODE.equals(e.key)) {
                showNotificationEmojiModeDialog(view);
            } else if (e.type == TYPE_VALUE && TelegatorFeaturesConfig.JPEG_UPLOAD_QUALITY.equals(e.key)) {
                showJpegQualityDialog(view);
            }
        });
        root.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        fragmentView = root;
        return fragmentView;
    }

    private final class ListAdapter extends RecyclerListView.SelectionAdapter {
        private final Context context;

        ListAdapter(Context context) {
            this.context = context;
        }

        @Override
        public int getItemCount() {
            return entries.size();
        }

        @Override
        public int getItemViewType(int position) {
            return entries.get(position).type;
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            int t = holder.getItemViewType();
            return t == TYPE_CHECK || t == TYPE_VALUE;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v;
            switch (viewType) {
                case TYPE_HEADER:
                    v = new HeaderCell(context);
                    v.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                    break;
                case TYPE_CHECK:
                    v = new TextCheckCell(context);
                    v.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                    break;
                case TYPE_VALUE:
                    v = new TextSettingsCell(context);
                    v.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                    break;
                case TYPE_INFO:
                    v = new TextInfoPrivacyCell(context);
                    break;
                case TYPE_SHADOW:
                default:
                    v = new ShadowSectionCell(context);
                    break;
            }
            return new RecyclerListView.Holder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            Entry e = entries.get(position);
            boolean needDivider = position + 1 < entries.size()
                    && (entries.get(position + 1).type == TYPE_CHECK || entries.get(position + 1).type == TYPE_VALUE);
            switch (e.type) {
                case TYPE_HEADER:
                    ((HeaderCell) holder.itemView).setText(e.title);
                    break;
                case TYPE_CHECK:
                    if (e.subtitle != null) {
                        ((TextCheckCell) holder.itemView).setTextAndValueAndCheck(
                                e.title, e.subtitle, TelegatorFeaturesConfig.isEnabled(e.key), true, needDivider);
                    } else {
                        ((TextCheckCell) holder.itemView).setTextAndCheck(
                                e.title, TelegatorFeaturesConfig.isEnabled(e.key), needDivider);
                    }
                    break;
                case TYPE_VALUE: {
                    String val = TelegatorFeaturesConfig.NOTIFICATION_CUSTOM_EMOJI_MODE.equals(e.key)
                            ? TelegatorFeaturesConfig.getNotificationCustomEmojiModeLabel()
                            : TelegatorFeaturesConfig.getJpegQualityLabel();
                    ((TextSettingsCell) holder.itemView).setTextAndValue(e.title, val, needDivider);
                    break;
                }
                case TYPE_INFO:
                    ((TextInfoPrivacyCell) holder.itemView).setText(e.title);
                    break;
            }
        }
    }
}
