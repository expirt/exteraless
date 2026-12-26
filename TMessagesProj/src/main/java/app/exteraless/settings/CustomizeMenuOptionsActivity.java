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
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.ShadowSectionCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;

/**
 * Customize visibility of Conversation (chat menu) and Contact (profile menu) options,
 * including the Ghost Mode Exception toggle inside conversations.
 */
public class CustomizeMenuOptionsActivity extends BaseFragment {

    private static final int TYPE_HEADER = 0;
    private static final int TYPE_CHECK = 1;
    private static final int TYPE_SHADOW = 2;
    private static final int TYPE_INFO = 3;

    private static final class Entry {
        final int type;
        final String label;
        final String key;

        Entry(int type, String label, String key) {
            this.type = type;
            this.label = label;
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
        // Section 1: Conversation Options
        entries.add(new Entry(TYPE_HEADER, "Conversation Options", null));
        entries.add(new Entry(TYPE_CHECK, "Ghost Mode Exception", MenuOptionsConfig.CHAT_GHOST_EXCLUSION));
        entries.add(new Entry(TYPE_CHECK, "Translate", MenuOptionsConfig.CHAT_TRANSLATE));
        entries.add(new Entry(TYPE_CHECK, "Change Wallpaper", MenuOptionsConfig.CHAT_WALLPAPER));
        entries.add(new Entry(TYPE_CHECK, "Clear History", MenuOptionsConfig.CHAT_CLEAR_HISTORY));
        entries.add(new Entry(TYPE_CHECK, "To Beginning", MenuOptionsConfig.CHAT_TO_BEGINNING));
        entries.add(new Entry(TYPE_CHECK, "Go To Message", MenuOptionsConfig.CHAT_GO_TO_MESSAGE));
        entries.add(new Entry(TYPE_CHECK, "Hide Title", MenuOptionsConfig.CHAT_HIDE_TITLE));
        entries.add(new Entry(TYPE_CHECK, "View Deleted", MenuOptionsConfig.CHAT_VIEW_DELETED));
        entries.add(new Entry(TYPE_CHECK, "Clear Deleted", MenuOptionsConfig.CHAT_CLEAR_DELETED));
        entries.add(new Entry(TYPE_CHECK, "Delete Chat", MenuOptionsConfig.CHAT_DELETE_CHAT));
        entries.add(new Entry(TYPE_SHADOW, null, null));

        // Section 2: Contact / Profile Options
        entries.add(new Entry(TYPE_HEADER, "Contact Options", null));
        entries.add(new Entry(TYPE_CHECK, "Add to Folder", MenuOptionsConfig.PROFILE_ADD_TO_FOLDER));
        entries.add(new Entry(TYPE_CHECK, "Clear Cache", MenuOptionsConfig.PROFILE_CLEAR_CACHE));
        entries.add(new Entry(TYPE_CHECK, "Share Contact", MenuOptionsConfig.PROFILE_SHARE_CONTACT));
        entries.add(new Entry(TYPE_CHECK, "Shadow Ban", MenuOptionsConfig.PROFILE_SHADOW_BAN));
        entries.add(new Entry(TYPE_CHECK, "Block User", MenuOptionsConfig.PROFILE_BLOCK_USER));
        entries.add(new Entry(TYPE_CHECK, "Edit Contact", MenuOptionsConfig.PROFILE_EDIT_CONTACT));
        entries.add(new Entry(TYPE_CHECK, "Delete Contact", MenuOptionsConfig.PROFILE_DELETE_CONTACT));
        entries.add(new Entry(TYPE_CHECK, "Manage Privacy", MenuOptionsConfig.PROFILE_MANAGE_PRIVACY));
        entries.add(new Entry(TYPE_CHECK, "Send a Gift", MenuOptionsConfig.PROFILE_SEND_GIFT));
        entries.add(new Entry(TYPE_CHECK, "Send Money", MenuOptionsConfig.PROFILE_SEND_MONEY));
        entries.add(new Entry(TYPE_CHECK, "Start Secret Chat", MenuOptionsConfig.PROFILE_START_SECRET));
        entries.add(new Entry(TYPE_CHECK, "Add to Home Screen", MenuOptionsConfig.PROFILE_ADD_SHORTCUT));
        entries.add(new Entry(TYPE_CHECK, "Save to Gallery", MenuOptionsConfig.PROFILE_SAVE_GALLERY));
        entries.add(new Entry(TYPE_CHECK, "Report", MenuOptionsConfig.PROFILE_REPORT));
        entries.add(new Entry(TYPE_INFO, "Changes apply the next time you open a chat or profile menu.", null));
    }

    @Override
    public View createView(Context context) {
        if (entries.isEmpty()) {
            buildEntries();
        }
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle("Contact & Conversation Options");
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
                boolean next = MenuOptionsConfig.toggle(e.key);
                if (view instanceof TextCheckCell) {
                    ((TextCheckCell) view).setChecked(next);
                }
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
            return holder.getItemViewType() == TYPE_CHECK;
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
            switch (e.type) {
                case TYPE_HEADER:
                    ((HeaderCell) holder.itemView).setText(e.label);
                    break;
                case TYPE_CHECK: {
                    boolean needDivider = position + 1 < entries.size() && entries.get(position + 1).type == TYPE_CHECK;
                    ((TextCheckCell) holder.itemView).setTextAndCheck(e.label, MenuOptionsConfig.isEnabled(e.key), needDivider);
                    break;
                }
                case TYPE_INFO:
                    ((TextInfoPrivacyCell) holder.itemView).setText(e.label);
                    break;
            }
        }
    }
}
