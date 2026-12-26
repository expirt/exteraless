package app.exteraless.plugins.ui;

import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.Context;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import org.telegram.messenger.ImageLocation;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.TextView;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UniversalRecyclerView;
import java.util.Locale;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import com.exteragram.messenger.preferences.BasePreferencesActivity;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import app.exteraless.plugins.catalog.PluginCatalogManager;
import app.exteraless.plugins.catalog.PluginCatalogManager.CatalogPlugin;
import app.exteraless.plugins.catalog.PluginCatalogManager.CatalogRepo;

/**
 * Plugin Catalog UI with universal search across ALL repositories (name, id,
 * author, description, category) and support for both Git (extera-plugins.json)
 * and public Telegram channel repositories (no join required).
 */
public class PluginCatalogActivity extends BasePreferencesActivity {

    private static final int MENU_SEARCH = 1;
    private static final int MENU_ADD = 2;
    private static final int MENU_REFRESH = 3;

    private final String repoKey; // null = catalog root (all repos + universal search)
    private String searchQuery;
    private final HashMap<Integer, CatalogRepo> repoByItemId = new HashMap<>();
    private final HashMap<Integer, CatalogPlugin> pluginByItemId = new HashMap<>();
    private final Runnable catalogListener = this::refreshList;

    public PluginCatalogActivity() {
        this(null);
    }

    public PluginCatalogActivity(String repoKey) {
        this.repoKey = repoKey;
    }

    @Override
    public String getTitle() {
        if (repoKey != null) {
            CatalogRepo repo = PluginCatalogManager.getInstance().findRepo(repoKey);
            if (repo != null && !TextUtils.isEmpty(repo.name)) {
                return repo.name;
            }
        }
        return "Plugin Catalog";
    }

    @Override
    public boolean onFragmentCreate() {
        PluginCatalogManager.getInstance().addListener(catalogListener);
        if (repoKey == null) {
            PluginCatalogManager.getInstance().refreshAll(false);
        }
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        PluginCatalogManager.getInstance().removeListener(catalogListener);
        super.onFragmentDestroy();
    }

    @Override
    public View createView(Context context) {
        View view = super.createView(context);
        ActionBarMenuItem search = actionBar.createMenu()
                .addItem(MENU_SEARCH, R.drawable.ic_ab_search_solar)
                .setIsSearchField(true)
                .setActionBarMenuItemSearchListener(new ActionBarMenuItem.ActionBarMenuItemSearchListener() {
                    @Override
                    public void onSearchCollapse() {
                        searchQuery = null;
                        refreshList();
                    }

                    @Override
                    public void onTextChanged(EditText editText) {
                        searchQuery = editText.getText().toString();
                        refreshList();
                    }
                });
        search.setSearchFieldHint(repoKey == null ? "Search all repos & descriptions..." : "Search plugins...");

        actionBar.createMenu().addItem(MENU_REFRESH, R.drawable.msg_retry)
                .setOnClickListener(v -> {
                    if (repoKey == null) {
                        PluginCatalogManager.getInstance().refreshAll(true);
                    } else {
                        CatalogRepo repo = PluginCatalogManager.getInstance().findRepo(repoKey);
                        if (repo != null) {
                            PluginCatalogManager.getInstance().refreshRepo(repo, true);
                        }
                    }
                });
        if (repoKey == null) {
            actionBar.createMenu().addItem(MENU_ADD, R.drawable.msg_add)
                    .setOnClickListener(v -> showAddRepoDialog());
        }
        return view;
    }

    private void refreshList() {
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    }

    @Override
    public void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        repoByItemId.clear();
        pluginByItemId.clear();
        PluginCatalogManager manager = PluginCatalogManager.getInstance();
        int nextId = 100;

        boolean searching = !TextUtils.isEmpty(searchQuery);
        if (searching) {
            String q = searchQuery.trim().toLowerCase();
            List<CatalogPlugin> matches;
            if (repoKey == null) {
                matches = manager.searchAll(q);
                items.add(UItem.asHeader("Search Results (" + matches.size() + " across all repos)"));
            } else {
                CatalogRepo repo = manager.findRepo(repoKey);
                matches = new ArrayList<>();
                if (repo != null) {
                    for (CatalogPlugin p : repo.plugins) {
                        if (p.matchesQuery(q)) {
                            matches.add(p);
                        }
                    }
                }
                items.add(UItem.asHeader("Results (" + matches.size() + ")"));
            }
            if (matches.isEmpty()) {
                items.add(UItem.asShadow("No matching plugins found."));
                return;
            }
            for (CatalogPlugin plugin : matches) {
                int id = nextId++;
                pluginByItemId.put(id, plugin);
                UItem cardItem = UItem.ofFactory(CatalogPluginFactory.class);
                cardItem.id = id;
                cardItem.object = plugin;
                cardItem.text = repoKey == null ? plugin.repoName : null;
                items.add(cardItem);
            }
            items.add(UItem.asShadow("Tap any plugin to download and install."));
            return;
        }

        if (repoKey != null) {
            CatalogRepo repo = manager.findRepo(repoKey);
            if (repo == null) {
                items.add(UItem.asShadow("Repository not found."));
                return;
            }
            if (repo.loading && repo.plugins.isEmpty()) {
                items.add(UItem.asShadow("Loading plugins from " + repo.name + "..."));
                return;
            }
            if (!TextUtils.isEmpty(repo.lastError) && repo.plugins.isEmpty()) {
                items.add(UItem.asShadow("Error: " + repo.lastError));
                return;
            }
            items.add(UItem.asHeader(repo.name + " (" + repo.plugins.size() + ")"));
            for (CatalogPlugin plugin : repo.plugins) {
                int id = nextId++;
                pluginByItemId.put(id, plugin);
                UItem cardItem = UItem.ofFactory(CatalogPluginFactory.class);
                cardItem.id = id;
                cardItem.object = plugin;
                cardItem.text = null;
                items.add(cardItem);
            }
            items.add(UItem.asShadow(repo.type == PluginCatalogManager.RepoType.CHANNEL
                    ? "Installed directly from public channel without joining."
                    : "Verified by size and SHA-256 before install."));
            return;
        }

        List<CatalogRepo> repos = manager.getRepos();
        if (repos.isEmpty()) {
            items.add(UItem.asShadow("No repositories added yet.\nTap + in the top right to add a Git repo (extera-plugins.json) or public Telegram channel (@username)."));
            return;
        }
        items.add(UItem.asHeader("Repositories"));
        for (CatalogRepo repo : repos) {
            int id = nextId++;
            repoByItemId.put(id, repo);
            String status;
            if (repo.loading) {
                status = "Refreshing...";
            } else if (!TextUtils.isEmpty(repo.lastError)) {
                status = "Error: " + repo.lastError;
            } else {
                status = repo.plugins.size() + " plugins • " + (repo.type == PluginCatalogManager.RepoType.CHANNEL ? "Channel" : "Git");
            }
            UItem repoItem = UItem.ofFactory(CatalogRepoFactory.class);
            repoItem.id = id;
            repoItem.object = repo;
            repoItem.text = status;
            items.add(repoItem);
        }
        items.add(UItem.asShadow("Use search to find plugins or descriptions across all repositories. Long-press a repository to remove it."));
    }

    static {
        UItem.UItemFactory.setup(new CatalogPluginFactory());
        UItem.UItemFactory.setup(new CatalogRepoFactory());
    }

    private static final int[] ICON_PALETTE = {
            0xFFE53935, 0xFF8E24AA, 0xFF3949AB, 0xFF1E88E5,
            0xFF00897B, 0xFF43A047, 0xFFFB8C00, 0xFF6D4C41
    };

    private static String cleanPluginDescription(String raw) {
        if (TextUtils.isEmpty(raw)) {
            return "";
        }
        return raw.replace('\n', ' ').replaceAll("\\s+", " ").trim();
    }

    private static Drawable makeFallbackPluginIcon(Context context, int color) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(12));
        bg.setColor(color);
        Drawable icon = context.getResources().getDrawable(R.drawable.msg_plugins).mutate();
        icon.setColorFilter(0xFFFFFFFF, android.graphics.PorterDuff.Mode.SRC_IN);
        LayerDrawable layer = new LayerDrawable(new Drawable[]{bg, icon});
        int inset = AndroidUtilities.dp(10);
        layer.setLayerInset(1, inset, inset, inset, inset);
        return layer;
    }

    private static boolean isHttpUrl(String url) {
        return url != null && (url.startsWith("https://") || url.startsWith("http://"));
    }

    private static final class CatalogRepoCell extends LinearLayout {
        private final BackupImageView avatarView;
        private final AvatarDrawable avatarDrawable;
        private final TextView titleView;
        private final TextView subtitleView;

        CatalogRepoCell(Context context) {
            super(context);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(AndroidUtilities.dp(16), AndroidUtilities.dp(10), AndroidUtilities.dp(16), AndroidUtilities.dp(10));
            setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));

            avatarDrawable = new AvatarDrawable();
            avatarView = new BackupImageView(context);
            avatarView.setRoundRadius(AndroidUtilities.dp(22));
            addView(avatarView, LayoutHelper.createLinear(44, 44, Gravity.CENTER_VERTICAL, 0, 0, 14, 0));

            LinearLayout body = new LinearLayout(context);
            body.setOrientation(VERTICAL);
            addView(body, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));

            titleView = new TextView(context);
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            titleView.setTypeface(Typeface.DEFAULT_BOLD);
            titleView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
            titleView.setSingleLine(true);
            titleView.setEllipsize(TextUtils.TruncateAt.END);
            body.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

            subtitleView = new TextView(context);
            subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            subtitleView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2));
            subtitleView.setSingleLine(true);
            subtitleView.setEllipsize(TextUtils.TruncateAt.END);
            body.addView(subtitleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));
        }

        void bind(CatalogRepo repo, CharSequence status) {
            if (repo == null) {
                return;
            }
            String displayName = !TextUtils.isEmpty(repo.name) ? repo.name : repo.source;
            titleView.setText(displayName);
            subtitleView.setText(status != null ? status : "");

            if (repo.chat != null) {
                avatarDrawable.setInfo(repo.chat);
                avatarView.setForUserOrChat(repo.chat, avatarDrawable);
            } else {
                int hash = Math.abs((displayName != null ? displayName : "").hashCode());
                avatarDrawable.setInfo(hash, displayName, null);
                if (isHttpUrl(repo.icon)) {
                    avatarView.setImage(repo.icon, null, avatarDrawable);
                } else {
                    avatarView.setImageDrawable(avatarDrawable);
                }
            }
        }
    }

    public static final class CatalogRepoFactory extends UItem.UItemFactory<CatalogRepoCell> {
        @Override
        public CatalogRepoCell createView(Context context, RecyclerListView listView, int currentAccount,
                                          int classGuid, Theme.ResourcesProvider resourcesProvider) {
            return new CatalogRepoCell(context);
        }

        @Override
        public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter,
                             UniversalRecyclerView listView) {
            CatalogRepoCell cell = (CatalogRepoCell) view;
            cell.bind(item.object instanceof CatalogRepo ? (CatalogRepo) item.object : null, item.text);
        }

        @Override
        public boolean equals(UItem a, UItem b) {
            return a.id == b.id;
        }

        @Override
        public boolean contentsEquals(UItem a, UItem b) {
            return a.id == b.id && a.object == b.object && TextUtils.equals(a.text, b.text);
        }
    }

    private static final class CatalogPluginCell extends LinearLayout {
        private final BackupImageView iconView;
        private final TextView titleView;
        private final TextView versionBadge;
        private final TextView descView;
        private final TextView metaView;
        private final LinearLayout chipsRow;

        CatalogPluginCell(Context context) {
            super(context);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.TOP);
            setPadding(AndroidUtilities.dp(16), AndroidUtilities.dp(12), AndroidUtilities.dp(16), AndroidUtilities.dp(12));
            setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));

            iconView = new BackupImageView(context);
            iconView.setRoundRadius(AndroidUtilities.dp(12));
            addView(iconView, LayoutHelper.createLinear(44, 44, Gravity.TOP, 0, 2, 14, 0));

            LinearLayout body = new LinearLayout(context);
            body.setOrientation(VERTICAL);
            addView(body, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));

            LinearLayout titleRow = new LinearLayout(context);
            titleRow.setOrientation(HORIZONTAL);
            titleRow.setGravity(Gravity.CENTER_VERTICAL);
            body.addView(titleRow, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

            titleView = new TextView(context);
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            titleView.setTypeface(Typeface.DEFAULT_BOLD);
            titleView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
            titleView.setSingleLine(true);
            titleView.setEllipsize(TextUtils.TruncateAt.END);
            titleRow.addView(titleView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0f, Gravity.CENTER_VERTICAL, 0, 0, 8, 0));

            versionBadge = new TextView(context);
            versionBadge.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
            versionBadge.setTypeface(Typeface.DEFAULT_BOLD);
            versionBadge.setPadding(AndroidUtilities.dp(6), AndroidUtilities.dp(1), AndroidUtilities.dp(6), AndroidUtilities.dp(1));
            versionBadge.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2));
            GradientDrawable verBg = new GradientDrawable();
            verBg.setCornerRadius(AndroidUtilities.dp(6));
            verBg.setColor(Theme.multAlpha(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2), 0.16f));
            versionBadge.setBackground(verBg);
            titleRow.addView(versionBadge, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL));

            descView = new TextView(context);
            descView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            descView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
            descView.setMaxLines(2);
            descView.setEllipsize(TextUtils.TruncateAt.END);
            body.addView(descView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 3, 0, 0));

            metaView = new TextView(context);
            metaView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            metaView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2));
            metaView.setSingleLine(true);
            metaView.setEllipsize(TextUtils.TruncateAt.END);
            body.addView(metaView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 0));

            chipsRow = new LinearLayout(context);
            chipsRow.setOrientation(HORIZONTAL);
            body.addView(chipsRow, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 6, 0, 0));
        }

        void bind(CatalogPlugin p, CharSequence repoLabel) {
            if (p == null) {
                return;
            }
            int hash = Math.abs((p.name != null ? p.name : "").hashCode());
            Drawable fallback = makeFallbackPluginIcon(getContext(), ICON_PALETTE[hash % ICON_PALETTE.length]);
            if (isHttpUrl(p.icon)) {
                iconView.setImage(p.icon, null, fallback);
            } else {
                iconView.setImageDrawable(fallback);
            }

            titleView.setText(!TextUtils.isEmpty(p.name) ? p.name : (p.fileName != null ? p.fileName : "Plugin"));

            if (!TextUtils.isEmpty(p.version)) {
                versionBadge.setText(p.version);
                versionBadge.setVisibility(View.VISIBLE);
            } else {
                versionBadge.setVisibility(View.GONE);
            }

            String desc = cleanPluginDescription(p.description);
            if (!TextUtils.isEmpty(desc)) {
                descView.setText(desc);
                descView.setVisibility(View.VISIBLE);
            } else {
                descView.setVisibility(View.GONE);
            }

            StringBuilder meta = new StringBuilder();
            if (!TextUtils.isEmpty(p.author)) {
                meta.append(p.author);
            }
            if (!TextUtils.isEmpty(repoLabel)) {
                if (meta.length() > 0) meta.append(" • ");
                meta.append(repoLabel);
            }
            if (meta.length() > 0) {
                metaView.setText(meta.toString());
                metaView.setVisibility(View.VISIBLE);
            } else {
                metaView.setVisibility(View.GONE);
            }

            chipsRow.removeAllViews();
            if (!TextUtils.isEmpty(p.category)) {
                String[] cats = p.category.split(",");
                int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueText4);
                int shown = 0;
                for (String rawCat : cats) {
                    String cat = rawCat.trim().toUpperCase(Locale.ROOT);
                    if (cat.isEmpty() || shown >= 3) continue;
                    TextView chip = new TextView(getContext());
                    chip.setText(cat);
                    chip.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10);
                    chip.setTypeface(Typeface.DEFAULT_BOLD);
                    chip.setTextColor(accent);
                    chip.setPadding(AndroidUtilities.dp(6), AndroidUtilities.dp(2), AndroidUtilities.dp(6), AndroidUtilities.dp(2));
                    GradientDrawable chipBg = new GradientDrawable();
                    chipBg.setCornerRadius(AndroidUtilities.dp(5));
                    chipBg.setColor(Theme.multAlpha(accent, 0.14f));
                    chip.setBackground(chipBg);
                    chipsRow.addView(chip, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 0, 6, 0));
                    shown++;
                }
                chipsRow.setVisibility(shown > 0 ? View.VISIBLE : View.GONE);
            } else {
                chipsRow.setVisibility(View.GONE);
            }
        }
    }

    public static final class CatalogPluginFactory extends UItem.UItemFactory<CatalogPluginCell> {
        @Override
        public CatalogPluginCell createView(Context context, RecyclerListView listView, int currentAccount,
                                            int classGuid, Theme.ResourcesProvider resourcesProvider) {
            return new CatalogPluginCell(context);
        }

        @Override
        public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter,
                             UniversalRecyclerView listView) {
            CatalogPluginCell cell = (CatalogPluginCell) view;
            cell.bind(item.object instanceof CatalogPlugin ? (CatalogPlugin) item.object : null, item.text);
        }

        @Override
        public boolean equals(UItem a, UItem b) {
            return a.id == b.id;
        }

        @Override
        public boolean contentsEquals(UItem a, UItem b) {
            return a.id == b.id && a.object == b.object;
        }
    }

    private static String buildPluginSubtitle(CatalogPlugin p, boolean includeRepo) {
        StringBuilder sb = new StringBuilder();
        if (!TextUtils.isEmpty(p.version)) {
            sb.append(p.version);
        }
        if (includeRepo && !TextUtils.isEmpty(p.repoName)) {
            if (sb.length() > 0) sb.append(" • ");
            sb.append(p.repoName);
        }
        if (!TextUtils.isEmpty(p.description)) {
            if (sb.length() > 0) sb.append(" — ");
            String desc = p.description.replace('\n', ' ').trim();
            sb.append(desc.length() > 80 ? desc.substring(0, 80) + "…" : desc);
        }
        return sb.toString();
    }

    @Override
    public void onClick(UItem item, View view, int position, float x, float y) {
        if (item == null) {
            return;
        }
        CatalogRepo repo = repoByItemId.get(item.id);
        if (repo != null) {
            presentFragment(new PluginCatalogActivity(repo.key()));
            return;
        }
        CatalogPlugin plugin = pluginByItemId.get(item.id);
        if (plugin != null && getParentActivity() != null) {
            BulletinFactory.of(this).createSimpleBulletin(R.raw.info, "Downloading " + plugin.name + "...").show();
            PluginCatalogManager.getInstance().downloadAndInstall(getParentActivity(), plugin, (ok, error) -> {
                if (!ok && getParentActivity() != null) {
                    BulletinFactory.of(this).createErrorBulletin(error != null ? error : "Download failed").show();
                }
            });
        }
    }

    @Override
    public boolean onLongClick(UItem item, View view, int position, float x, float y) {
        if (item == null) {
            return false;
        }
        CatalogRepo repo = repoByItemId.get(item.id);
        if (repo != null && getParentActivity() != null) {
            new AlertDialog.Builder(getParentActivity(), resourceProvider)
                    .setTitle("Remove Repository")
                    .setMessage("Remove \"" + repo.name + "\" from Plugin Catalog?")
                    .setPositiveButton(getString(R.string.Delete), (d, w) -> PluginCatalogManager.getInstance().removeRepo(repo.key()))
                    .setNegativeButton(getString(R.string.Cancel), null)
                    .show();
            return true;
        }
        return false;
    }

    private void showAddRepoDialog() {
        Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        String[] options = {"Add Git Repository (https://...)", "Add Telegram Channel (@username)"};
        new AlertDialog.Builder(activity, resourceProvider)
                .setTitle("Add Plugin Repository")
                .setItems(options, (d, which) -> showAddInputDialog(which == 0))
                .setNegativeButton(getString(R.string.Cancel), null)
                .show();
    }

    private void showAddInputDialog(boolean isGit) {
        Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        EditText input = new EditText(activity);
        input.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        input.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        input.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText));
        input.setHint(isGit ? "https://github.com/owner/repo" : "@channel_username");
        input.setSingleLine(true);

        FrameLayout box = new FrameLayout(activity);
        box.addView(input, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 24, 8, 24, 4));

        new AlertDialog.Builder(activity, resourceProvider)
                .setTitle(isGit ? "Add Git Repository" : "Add Telegram Channel")
                .setView(box)
                .setPositiveButton(getString(R.string.Add), (d, w) -> {
                    String value = input.getText() != null ? input.getText().toString().trim() : "";
                    String err = isGit
                            ? PluginCatalogManager.getInstance().addGitRepo(value)
                            : PluginCatalogManager.getInstance().addChannelRepo(value);
                    if (err != null) {
                        BulletinFactory.of(this).createErrorBulletin(err).show();
                    }
                })
                .setNegativeButton(getString(R.string.Cancel), null)
                .show();
    }
}
