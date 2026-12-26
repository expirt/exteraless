package app.exteraless.contacts;

import android.content.Context;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_account;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.ShadowSectionCell;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;
import java.util.Collections;

/**
 * Native per-contact Privacy screen ("What can they see?" / "What can they do?").
 * Syncs directly with Telegram's account.setPrivacy rules for the target userId.
 */
public class ContactPrivacyActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int TYPE_PROFILE_HEADER = 0;
    private static final int TYPE_DELETE_CONTACT = 1;
    private static final int TYPE_INFO = 2;
    private static final int TYPE_SECTION_HEADER = 3;
    private static final int TYPE_RULE = 4;
    private static final int TYPE_SHADOW = 5;

    private static final int STATE_DEFAULT = 0;
    private static final int STATE_ALLOWED = 1;
    private static final int STATE_DISALLOWED = 2;

    private static final class Entry {
        final int type;
        final String title;
        final int privacyType;

        Entry(int type, String title, int privacyType) {
            this.type = type;
            this.title = title;
            this.privacyType = privacyType;
        }
    }

    private final long userId;
    private final ArrayList<Entry> entries = new ArrayList<>();
    private RecyclerListView listView;
    private ListAdapter adapter;

    public ContactPrivacyActivity(long userId) {
        this.userId = userId;
    }

    @Override
    public boolean onFragmentCreate() {
        NotificationCenter.getInstance(currentAccount).addObserver(this, NotificationCenter.privacyRulesUpdated);
        ContactsController.getInstance(currentAccount).loadPrivacySettings();
        buildEntries();
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.privacyRulesUpdated);
        super.onFragmentDestroy();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.privacyRulesUpdated && adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    private void buildEntries() {
        entries.clear();
        TLRPC.User user = getMessagesController().getUser(userId);
        entries.add(new Entry(TYPE_PROFILE_HEADER, null, -1));
        if (user != null && getContactsController().contactsDict.get(userId) != null) {
            entries.add(new Entry(TYPE_DELETE_CONTACT, LocaleController.getString(R.string.DeleteContact), -1));
        }
        String infoText = user != null
                ? "Control what " + UserObject.getFirstName(user) + " can see and do."
                : "Control what this contact can see and do.";
        entries.add(new Entry(TYPE_INFO, infoText, -1));

        entries.add(new Entry(TYPE_SECTION_HEADER, "What can they see?", -1));
        entries.add(new Entry(TYPE_RULE, "Last Seen & Online", ContactsController.PRIVACY_RULES_TYPE_LASTSEEN));
        entries.add(new Entry(TYPE_RULE, "Profile Photos", ContactsController.PRIVACY_RULES_TYPE_PHOTO));
        entries.add(new Entry(TYPE_RULE, "Phone Number", ContactsController.PRIVACY_RULES_TYPE_PHONE));
        entries.add(new Entry(TYPE_RULE, "Bio", ContactsController.PRIVACY_RULES_TYPE_BIO));
        entries.add(new Entry(TYPE_RULE, "Birthday", ContactsController.PRIVACY_RULES_TYPE_BIRTHDAY));
        entries.add(new Entry(TYPE_SHADOW, null, -1));

        entries.add(new Entry(TYPE_SECTION_HEADER, "What can they do?", -1));
        entries.add(new Entry(TYPE_RULE, "Invites", ContactsController.PRIVACY_RULES_TYPE_INVITE));
        entries.add(new Entry(TYPE_RULE, "Calls", ContactsController.PRIVACY_RULES_TYPE_CALLS));
        entries.add(new Entry(TYPE_RULE, "Peer-to-Peer", ContactsController.PRIVACY_RULES_TYPE_P2P));
        entries.add(new Entry(TYPE_RULE, "Forwarded Messages", ContactsController.PRIVACY_RULES_TYPE_FORWARDS));
        entries.add(new Entry(TYPE_RULE, "Voice Messages", ContactsController.PRIVACY_RULES_TYPE_VOICE_MESSAGES));
    }

    private int getUserRuleState(int privacyType) {
        ArrayList<TLRPC.PrivacyRule> rules = ContactsController.getInstance(currentAccount).getPrivacyRules(privacyType);
        if (rules == null) {
            return STATE_DEFAULT;
        }
        for (TLRPC.PrivacyRule rule : rules) {
            if (rule instanceof TLRPC.TL_privacyValueAllowUsers && ((TLRPC.TL_privacyValueAllowUsers) rule).users.contains(userId)) {
                return STATE_ALLOWED;
            }
            if (rule instanceof TLRPC.TL_privacyValueDisallowUsers && ((TLRPC.TL_privacyValueDisallowUsers) rule).users.contains(userId)) {
                return STATE_DISALLOWED;
            }
        }
        return STATE_DEFAULT;
    }

    private boolean isEffectivelyAllowed(int privacyType) {
        int state = getUserRuleState(privacyType);
        if (state == STATE_ALLOWED) {
            return true;
        }
        if (state == STATE_DISALLOWED) {
            return false;
        }
        ArrayList<TLRPC.PrivacyRule> rules = ContactsController.getInstance(currentAccount).getPrivacyRules(privacyType);
        if (rules == null || rules.isEmpty()) {
            return true;
        }
        boolean isContact = getContactsController().contactsDict.get(userId) != null;
        for (TLRPC.PrivacyRule rule : rules) {
            if (rule instanceof TLRPC.TL_privacyValueAllowAll) {
                return true;
            }
            if (rule instanceof TLRPC.TL_privacyValueDisallowAll) {
                return false;
            }
            if (rule instanceof TLRPC.TL_privacyValueAllowContacts) {
                return isContact;
            }
            if (rule instanceof TLRPC.TL_privacyValueDisallowContacts) {
                return !isContact;
            }
        }
        return true;
    }

    private void toggleRuleForUser(int privacyType, boolean allow) {
        TLRPC.User user = getMessagesController().getUser(userId);
        if (user == null) {
            return;
        }
        TLRPC.InputUser inputUser = getMessagesController().getInputUser(user);
        if (inputUser == null) {
            return;
        }
        ArrayList<TLRPC.PrivacyRule> currentRules = ContactsController.getInstance(currentAccount).getPrivacyRules(privacyType);
        ArrayList<TLRPC.InputPrivacyRule> newRules = new ArrayList<>();

        ArrayList<Long> allowUsers = new ArrayList<>();
        ArrayList<Long> disallowUsers = new ArrayList<>();
        ArrayList<TLRPC.InputPrivacyRule> otherRules = new ArrayList<>();

        if (currentRules != null) {
            for (TLRPC.PrivacyRule r : currentRules) {
                if (r instanceof TLRPC.TL_privacyValueAllowUsers) {
                    allowUsers.addAll(((TLRPC.TL_privacyValueAllowUsers) r).users);
                } else if (r instanceof TLRPC.TL_privacyValueDisallowUsers) {
                    disallowUsers.addAll(((TLRPC.TL_privacyValueDisallowUsers) r).users);
                } else if (r instanceof TLRPC.TL_privacyValueAllowAll) {
                    otherRules.add(new TLRPC.TL_inputPrivacyValueAllowAll());
                } else if (r instanceof TLRPC.TL_privacyValueDisallowAll) {
                    otherRules.add(new TLRPC.TL_inputPrivacyValueDisallowAll());
                } else if (r instanceof TLRPC.TL_privacyValueAllowContacts) {
                    otherRules.add(new TLRPC.TL_inputPrivacyValueAllowContacts());
                } else if (r instanceof TLRPC.TL_privacyValueDisallowContacts) {
                    otherRules.add(new TLRPC.TL_inputPrivacyValueDisallowContacts());
                } else if (r instanceof TLRPC.TL_privacyValueAllowChatParticipants) {
                    TLRPC.TL_inputPrivacyValueAllowChatParticipants ir = new TLRPC.TL_inputPrivacyValueAllowChatParticipants();
                    ir.chats.addAll(((TLRPC.TL_privacyValueAllowChatParticipants) r).chats);
                    otherRules.add(ir);
                } else if (r instanceof TLRPC.TL_privacyValueDisallowChatParticipants) {
                    TLRPC.TL_inputPrivacyValueDisallowChatParticipants ir = new TLRPC.TL_inputPrivacyValueDisallowChatParticipants();
                    ir.chats.addAll(((TLRPC.TL_privacyValueDisallowChatParticipants) r).chats);
                    otherRules.add(ir);
                }
            }
        }
        allowUsers.remove(userId);
        disallowUsers.remove(userId);
        if (allow) {
            allowUsers.add(userId);
        } else {
            disallowUsers.add(userId);
        }

        if (!allowUsers.isEmpty()) {
            TLRPC.TL_inputPrivacyValueAllowUsers allowRule = new TLRPC.TL_inputPrivacyValueAllowUsers();
            for (long uid : allowUsers) {
                TLRPC.User u = getMessagesController().getUser(uid);
                if (u != null) {
                    allowRule.users.add(getMessagesController().getInputUser(u));
                }
            }
            if (!allowRule.users.isEmpty()) {
                newRules.add(allowRule);
            }
        }
        if (!disallowUsers.isEmpty()) {
            TLRPC.TL_inputPrivacyValueDisallowUsers disallowRule = new TLRPC.TL_inputPrivacyValueDisallowUsers();
            for (long uid : disallowUsers) {
                TLRPC.User u = getMessagesController().getUser(uid);
                if (u != null) {
                    disallowRule.users.add(getMessagesController().getInputUser(u));
                }
            }
            if (!disallowRule.users.isEmpty()) {
                newRules.add(disallowRule);
            }
        }
        newRules.addAll(otherRules);
        if (newRules.isEmpty()) {
            newRules.add(new TLRPC.TL_inputPrivacyValueAllowAll());
        }

        TL_account.setPrivacy req = new TL_account.setPrivacy();
        switch (privacyType) {
            case ContactsController.PRIVACY_RULES_TYPE_LASTSEEN:
                req.key = new TLRPC.TL_inputPrivacyKeyStatusTimestamp();
                break;
            case ContactsController.PRIVACY_RULES_TYPE_PHOTO:
                req.key = new TLRPC.TL_inputPrivacyKeyProfilePhoto();
                break;
            case ContactsController.PRIVACY_RULES_TYPE_PHONE:
                req.key = new TLRPC.TL_inputPrivacyKeyPhoneNumber();
                break;
            case ContactsController.PRIVACY_RULES_TYPE_BIO:
                req.key = new TLRPC.TL_inputPrivacyKeyAbout();
                break;
            case ContactsController.PRIVACY_RULES_TYPE_BIRTHDAY:
                req.key = new TLRPC.TL_inputPrivacyKeyBirthday();
                break;
            case ContactsController.PRIVACY_RULES_TYPE_INVITE:
                req.key = new TLRPC.TL_inputPrivacyKeyChatInvite();
                break;
            case ContactsController.PRIVACY_RULES_TYPE_CALLS:
                req.key = new TLRPC.TL_inputPrivacyKeyPhoneCall();
                break;
            case ContactsController.PRIVACY_RULES_TYPE_P2P:
                req.key = new TLRPC.TL_inputPrivacyKeyPhoneP2P();
                break;
            case ContactsController.PRIVACY_RULES_TYPE_FORWARDS:
                req.key = new TLRPC.TL_inputPrivacyKeyForwards();
                break;
            case ContactsController.PRIVACY_RULES_TYPE_VOICE_MESSAGES:
                req.key = new TLRPC.TL_inputPrivacyKeyVoiceMessages();
                break;
            default:
                return;
        }
        req.rules = newRules;
        ConnectionsManager.getInstance(currentAccount).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (error != null) {
                BulletinFactory.of(this).createErrorBulletin(error.text != null ? error.text : "Failed to update privacy").show();
                if (adapter != null) adapter.notifyDataSetChanged();
                return;
            }
            if (response instanceof TL_account.privacyRules) {
                TL_account.privacyRules pr = (TL_account.privacyRules) response;
                getMessagesController().putUsers(pr.users, false);
                getMessagesController().putChats(pr.chats, false);
                ContactsController.getInstance(currentAccount).setPrivacyRules(pr.rules, privacyType);
            }
            if (adapter != null) adapter.notifyDataSetChanged();
        }));
    }

    @Override
    public View createView(Context context) {
        if (entries.isEmpty()) {
            buildEntries();
        }
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle("Privacy");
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
            if (e.type == TYPE_DELETE_CONTACT) {
                TLRPC.User user = getMessagesController().getUser(userId);
                if (user == null || getParentActivity() == null) {
                    return;
                }
                new AlertDialog.Builder(getParentActivity())
                        .setTitle(LocaleController.getString(R.string.DeleteContact))
                        .setMessage("Delete " + UserObject.getUserName(user) + " from your contacts?")
                        .setPositiveButton(LocaleController.getString(R.string.Delete), (d, w) -> {
                            getContactsController().deleteContact(new ArrayList<>(Collections.singletonList(user)), true);
                            finishFragment();
                        })
                        .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                        .show();
            } else if (e.type == TYPE_RULE) {
                boolean nextAllow = !isEffectivelyAllowed(e.privacyType);
                if (view instanceof TextCheckCell) {
                    ((TextCheckCell) view).setTextAndValueAndCheck(e.title, nextAllow ? "Enabled" : "Disabled", nextAllow, true, true);
                }
                toggleRuleForUser(e.privacyType, nextAllow);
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
            return t == TYPE_DELETE_CONTACT || t == TYPE_RULE;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v;
            switch (viewType) {
                case TYPE_PROFILE_HEADER: {
                    LinearLayout row = new LinearLayout(context);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(AndroidUtilities.dp(16), AndroidUtilities.dp(12), AndroidUtilities.dp(16), AndroidUtilities.dp(12));
                    row.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));

                    BackupImageView avatar = new BackupImageView(context);
                    avatar.setRoundRadius(AndroidUtilities.dp(24));
                    avatar.setTag("avatar");
                    row.addView(avatar, LayoutHelper.createLinear(48, 48, Gravity.CENTER_VERTICAL, 0, 0, 14, 0));

                    LinearLayout texts = new LinearLayout(context);
                    texts.setOrientation(LinearLayout.VERTICAL);
                    TextView name = new TextView(context);
                    name.setTag("name");
                    name.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17);
                    name.setTypeface(Typeface.DEFAULT_BOLD);
                    name.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
                    texts.addView(name, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

                    TextView status = new TextView(context);
                    status.setTag("status");
                    status.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
                    status.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
                    texts.addView(status, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));

                    row.addView(texts, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
                    v = row;
                    break;
                }
                case TYPE_DELETE_CONTACT:
                    v = new TextCell(context);
                    v.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                    break;
                case TYPE_INFO:
                    v = new TextInfoPrivacyCell(context);
                    break;
                case TYPE_SECTION_HEADER:
                    v = new HeaderCell(context);
                    v.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                    break;
                case TYPE_RULE:
                    v = new TextCheckCell(context);
                    v.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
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
                case TYPE_PROFILE_HEADER: {
                    TLRPC.User user = getMessagesController().getUser(userId);
                    BackupImageView avatar = holder.itemView.findViewWithTag("avatar");
                    TextView name = holder.itemView.findViewWithTag("name");
                    TextView status = holder.itemView.findViewWithTag("status");
                    if (user != null) {
                        AvatarDrawable ad = new AvatarDrawable();
                        ad.setInfo(user);
                        avatar.setForUserOrChat(user, ad);
                        name.setText(UserObject.getUserName(user));
                        status.setText(LocaleController.formatUserStatus(currentAccount, user));
                    }
                    break;
                }
                case TYPE_DELETE_CONTACT: {
                    TextCell cell = (TextCell) holder.itemView;
                    cell.setTextAndIcon(e.title, R.drawable.msg_delete, false);
                    cell.setColors(Theme.key_text_RedRegular, Theme.key_text_RedRegular);
                    break;
                }
                case TYPE_INFO:
                    ((TextInfoPrivacyCell) holder.itemView).setText(e.title);
                    break;
                case TYPE_SECTION_HEADER:
                    ((HeaderCell) holder.itemView).setText(e.title);
                    break;
                case TYPE_RULE: {
                    int state = getUserRuleState(e.privacyType);
                    boolean allowed = isEffectivelyAllowed(e.privacyType);
                    String sub = state == STATE_DEFAULT ? "Default" : (allowed ? "Enabled" : "Disabled");
                    boolean divider = position + 1 < entries.size() && entries.get(position + 1).type == TYPE_RULE;
                    ((TextCheckCell) holder.itemView).setTextAndValueAndCheck(e.title, sub, allowed, true, divider);
                    break;
                }
            }
        }
    }
}
