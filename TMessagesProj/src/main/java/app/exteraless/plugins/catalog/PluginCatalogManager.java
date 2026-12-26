package app.exteraless.plugins.catalog;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import app.exteraless.plugins.PluginInstallHelper;

/**
 * Manages plugin catalog repositories (Git extera-plugins.json indexes and public
 * Telegram channels) without joining any channel, with universal search across all repos.
 */
public final class PluginCatalogManager {

    private static final String PREFS_NAME = "exteraless_plugin_catalog";
    private static final String KEY_REPOS = "repos_json";
    private static final String KEY_SEEDED_UNIFIED = "seeded_unified_v1";
    public static final String DEFAULT_UNIFIED_REPO = "https://github.com/expirt/telegator-plugins";
    private static final long MAX_INDEX_BYTES = 1024L * 1024L;
    private static final long MAX_PLUGIN_BYTES = 2L * 1024L * 1024L;
    private static final long MAX_ARCHIVE_BYTES = 10L * 1024L * 1024L;
    private static final long REFRESH_COOLDOWN_MS = 10L * 60L * 1000L;
    private static final int MAX_CHANNEL_DOCS = 2000;

    private static volatile PluginCatalogManager instance;

    public static PluginCatalogManager getInstance() {
        if (instance == null) {
            synchronized (PluginCatalogManager.class) {
                if (instance == null) {
                    instance = new PluginCatalogManager();
                }
            }
        }
        return instance;
    }

    public enum RepoType {
        GIT, CHANNEL
    }

    public static final class CatalogRepo {
        public RepoType type;
        public String source; // Git URL or channel username (without @)
        public String name;
        public String description;
        public String author;
        public String homepage;
        public String icon;
        public TLRPC.Chat chat;
        public String etag;
        public long lastFetchedMs;
        public boolean loading;
        public String lastError;
        public final ArrayList<CatalogPlugin> plugins = new ArrayList<>();

        public String key() {
            return type.name() + ":" + source.toLowerCase(Locale.ROOT);
        }
    }

    public static final class CatalogPlugin {
        public String id;
        public String name;
        public String description;
        public String author;
        public String version;
        public String icon;
        public String appVersion;
        public String sdkVersion;
        public String requirements;
        public String category;
        public String fileUrl;
        public String mirrorUrl;
        public String sha256;
        public long size;
        public String updatedAt;
        public String repoKey;
        public String repoName;
        public RepoType repoType;
        public String fileName;
        public int messageDate;
        public MessageObject messageObject;

        public boolean matchesQuery(String lowerQuery) {
            if (TextUtils.isEmpty(lowerQuery)) {
                return true;
            }
            return contains(name, lowerQuery)
                    || contains(id, lowerQuery)
                    || contains(description, lowerQuery)
                    || contains(author, lowerQuery)
                    || contains(category, lowerQuery)
                    || contains(repoName, lowerQuery);
        }

        private static boolean contains(String field, String lowerQuery) {
            return field != null && field.toLowerCase(Locale.ROOT).contains(lowerQuery);
        }
    }

    public interface InstallCallback {
        void onComplete(boolean ok, String error);
    }

    private final ArrayList<CatalogRepo> repos = new ArrayList<>();
    private final ArrayList<Runnable> listeners = new ArrayList<>();
    private boolean loaded;

    private PluginCatalogManager() {
    }

    public synchronized void addListener(Runnable listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public synchronized void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    private void notifyListeners() {
        final ArrayList<Runnable> snapshot;
        synchronized (this) {
            snapshot = new ArrayList<>(listeners);
        }
        org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> {
            for (Runnable r : snapshot) {
                try {
                    r.run();
                } catch (Throwable t) {
                    FileLog.e(t);
                }
            }
        });
    }

    public synchronized List<CatalogRepo> getRepos() {
        ensureLoaded();
        return new ArrayList<>(repos);
    }

    public synchronized CatalogRepo findRepo(String key) {
        ensureLoaded();
        if (key == null) {
            return null;
        }
        for (CatalogRepo repo : repos) {
            if (key.equals(repo.key())) {
                return repo;
            }
        }
        return null;
    }

    /** Universal search across ALL repositories (ranked via Rust when available, Java fallback). */
    public synchronized List<CatalogPlugin> searchAll(String query) {
        ensureLoaded();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        ArrayList<CatalogPlugin> all = new ArrayList<>();
        for (CatalogRepo repo : repos) {
            all.addAll(repo.plugins);
        }
        if (q.isEmpty() || all.isEmpty()) {
            return all;
        }
        try {
            if (NativePluginVerifier.isAvailable()) {
                JSONArray payload = new JSONArray();
                for (CatalogPlugin p : all) {
                    JSONObject obj = new JSONObject();
                    obj.put("name", p.name != null ? p.name : "");
                    obj.put("id", p.id != null ? p.id : "");
                    obj.put("description", p.description != null ? p.description : "");
                    obj.put("author", p.author != null ? p.author : "");
                    obj.put("category", p.category != null ? p.category : "");
                    obj.put("repo_name", p.repoName != null ? p.repoName : "");
                    payload.put(obj);
                }
                String ranked = NativePluginVerifier.searchPlugins(q, payload.toString(), all.size());
                if (ranked != null) {
                    JSONArray indices = new JSONArray(ranked);
                    ArrayList<CatalogPlugin> rustOut = new ArrayList<>(indices.length());
                    for (int i = 0; i < indices.length(); i++) {
                        int idx = indices.optInt(i, -1);
                        if (idx >= 0 && idx < all.size()) {
                            rustOut.add(all.get(idx));
                        }
                    }
                    return rustOut;
                }
            }
        } catch (Throwable t) {
            FileLog.e("PluginCatalogManager: native search fallback", t);
        }
        ArrayList<CatalogPlugin> out = new ArrayList<>();
        for (CatalogPlugin p : all) {
            if (p.matchesQuery(q)) {
                out.add(p);
            }
        }
        return out;
    }

    private synchronized void ensureLoaded() {
        if (loaded) {
            return;
        }
        loaded = true;
        Context ctx = ApplicationLoader.applicationContext;
        if (ctx == null) {
            return;
        }
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String raw = prefs.getString(KEY_REPOS, null);
        if (!TextUtils.isEmpty(raw)) {
            try {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject obj = arr.optJSONObject(i);
                    if (obj == null) {
                        continue;
                    }
                    CatalogRepo r = new CatalogRepo();
                    r.type = "CHANNEL".equals(obj.optString("type")) ? RepoType.CHANNEL : RepoType.GIT;
                    r.source = obj.optString("source");
                    r.name = obj.optString("name", r.source);
                    r.description = obj.optString("description", "");
                    r.author = obj.optString("author", "");
                    r.homepage = obj.optString("homepage", "");
                    r.etag = obj.optString("etag", null);
                    if (!TextUtils.isEmpty(r.source)) {
                        repos.add(r);
                    }
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        if (!prefs.getBoolean(KEY_SEEDED_UNIFIED, false)) {
            boolean changed = false;
            changed |= seedDefaultRepo(RepoType.GIT, DEFAULT_UNIFIED_REPO,
                    "Telegator Unified Plugins",
                    "Auto-updated catalog aggregating public exteraGram/Telegator plugins from GitHub.");
            changed |= seedDefaultRepo(RepoType.CHANNEL, "exteraPluginsSup",
                    "@exteraPluginsSup", "Community exteraGram plugin repository channel");
            changed |= seedDefaultRepo(RepoType.CHANNEL, "quantaplugins",
                    "@quantaplugins", "Quanta! plugin channel");
            prefs.edit().putBoolean(KEY_SEEDED_UNIFIED, true).apply();
            if (changed) {
                saveRepos();
            }
        }
    }

    private boolean seedDefaultRepo(RepoType type, String source, String name, String description) {
        String key = type.name() + ":" + source.toLowerCase(Locale.ROOT);
        for (CatalogRepo existing : repos) {
            if (existing.key().equals(key)) {
                return false;
            }
        }
        CatalogRepo repo = new CatalogRepo();
        repo.type = type;
        repo.source = source;
        repo.name = name;
        repo.description = description;
        if (type == RepoType.GIT) {
            repo.homepage = source;
        }
        repos.add(repo);
        return true;
    }

    private synchronized void saveRepos() {
        Context ctx = ApplicationLoader.applicationContext;
        if (ctx == null) {
            return;
        }
        try {
            JSONArray arr = new JSONArray();
            for (CatalogRepo r : repos) {
                JSONObject obj = new JSONObject();
                obj.put("type", r.type.name());
                obj.put("source", r.source);
                obj.put("name", r.name != null ? r.name : r.source);
                obj.put("description", r.description != null ? r.description : "");
                obj.put("author", r.author != null ? r.author : "");
                obj.put("homepage", r.homepage != null ? r.homepage : "");
                if (r.etag != null) {
                    obj.put("etag", r.etag);
                }
                arr.put(obj);
            }
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_REPOS, arr.toString())
                    .apply();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    public synchronized String addGitRepo(String rawUrl) {
        ensureLoaded();
        if (TextUtils.isEmpty(rawUrl)) {
            return "Empty URL";
        }
        String trimmed = rawUrl.trim();
        if (!trimmed.startsWith("https://")) {
            return "Only https:// repository URLs are supported";
        }
        String key = RepoType.GIT.name() + ":" + trimmed.toLowerCase(Locale.ROOT);
        for (CatalogRepo existing : repos) {
            if (existing.key().equals(key)) {
                refreshRepo(existing, true);
                return null;
            }
        }
        CatalogRepo repo = new CatalogRepo();
        repo.type = RepoType.GIT;
        repo.source = trimmed;
        repo.name = trimmed;
        repos.add(repo);
        saveRepos();
        notifyListeners();
        refreshRepo(repo, true);
        return null;
    }

    public synchronized String addChannelRepo(String rawUsername) {
        ensureLoaded();
        if (TextUtils.isEmpty(rawUsername)) {
            return "Empty channel username";
        }
        String username = rawUsername.trim();
        if (username.startsWith("https://t.me/")) {
            username = username.substring("https://t.me/".length());
        } else if (username.startsWith("http://t.me/")) {
            username = username.substring("http://t.me/".length());
        }
        if (username.startsWith("@")) {
            username = username.substring(1);
        }
        int slash = username.indexOf('/');
        if (slash >= 0) {
            username = username.substring(0, slash);
        }
        username = username.trim();
        if (TextUtils.isEmpty(username)) {
            return "Invalid channel username";
        }
        String key = RepoType.CHANNEL.name() + ":" + username.toLowerCase(Locale.ROOT);
        for (CatalogRepo existing : repos) {
            if (existing.key().equals(key)) {
                refreshRepo(existing, true);
                return null;
            }
        }
        CatalogRepo repo = new CatalogRepo();
        repo.type = RepoType.CHANNEL;
        repo.source = username;
        repo.name = "@" + username;
        repos.add(repo);
        saveRepos();
        notifyListeners();
        refreshRepo(repo, true);
        return null;
    }

    public synchronized void removeRepo(String key) {
        ensureLoaded();
        for (int i = repos.size() - 1; i >= 0; i--) {
            if (repos.get(i).key().equals(key)) {
                repos.remove(i);
            }
        }
        saveRepos();
        notifyListeners();
    }

    public void refreshAll(boolean force) {
        List<CatalogRepo> snapshot = getRepos();
        for (CatalogRepo repo : snapshot) {
            refreshRepo(repo, force);
        }
    }

    public void refreshRepo(CatalogRepo repo, boolean force) {
        if (repo == null) {
            return;
        }
        long now = System.currentTimeMillis();
        if (!force && !repo.plugins.isEmpty() && now - repo.lastFetchedMs < REFRESH_COOLDOWN_MS) {
            return;
        }
        if (repo.loading) {
            return;
        }
        repo.loading = true;
        repo.lastError = null;
        notifyListeners();
        if (repo.type == RepoType.GIT) {
            Utilities.globalQueue.postRunnable(() -> fetchGitRepo(repo));
        } else {
            fetchChannelRepo(repo);
        }
    }

    private void fetchGitRepo(CatalogRepo repo) {
        try {
            String[] urls = resolveIndexUrls(repo.source);
            String primaryUrl = urls[0];
            String mirrorUrl = urls[1];
            String baseUrl = primaryUrl.substring(0, primaryUrl.lastIndexOf('/') + 1);
            String mirrorBaseUrl = mirrorUrl != null
                    ? mirrorUrl.substring(0, mirrorUrl.lastIndexOf('/') + 1)
                    : null;

            String json = null;
            String newEtag = null;
            boolean usedMirror = false;
            try {
                FetchResult res = httpGetUtf8(primaryUrl, repo.etag, MAX_INDEX_BYTES);
                if (res.notModified) {
                    repo.lastFetchedMs = System.currentTimeMillis();
                    repo.loading = false;
                    notifyListeners();
                    return;
                }
                json = res.body;
                newEtag = res.etag;
            } catch (Exception primaryErr) {
                if (mirrorUrl != null) {
                    FetchResult res = httpGetUtf8(mirrorUrl, null, MAX_INDEX_BYTES);
                    json = res.body;
                    newEtag = res.etag;
                    usedMirror = true;
                } else {
                    throw primaryErr;
                }
            }

            String rustValidation = NativePluginVerifier.validateRepoJson(json);
            if (rustValidation != null) {
                try {
                    JSONObject vr = new JSONObject(rustValidation);
                    if (!vr.optBoolean("ok", true)) {
                        throw new Exception(vr.optString("error", "Repository validation failed"));
                    }
                } catch (org.json.JSONException ignored) {
                }
            }
            JSONObject root = new JSONObject(json);
            int schema = root.optInt("schema", 0);
            if (schema != 1) {
                throw new Exception("Unsupported repository schema: " + schema + " (expected 1)");
            }
            repo.name = root.optString("name", repo.source);
            repo.icon = root.optString("icon", null);
            repo.description = root.optString("description", "");
            repo.author = root.optString("author", "");
            repo.homepage = root.optString("homepage", "");
            if (newEtag != null) {
                repo.etag = newEtag;
            }

            ArrayList<CatalogPlugin> parsed = new ArrayList<>();
            JSONArray plugins = root.optJSONArray("plugins");
            if (plugins != null) {
                String activeBase = usedMirror && mirrorBaseUrl != null ? mirrorBaseUrl : baseUrl;
                for (int i = 0; i < plugins.length(); i++) {
                    JSONObject p = plugins.optJSONObject(i);
                    if (p == null) {
                        continue;
                    }
                    String id = p.optString("id");
                    String name = p.optString("name");
                    String version = p.optString("version");
                    String file = p.optString("file");
                    String sha256 = p.optString("sha256");
                    long size = p.optLong("size", -1L);
                    if (TextUtils.isEmpty(id) || TextUtils.isEmpty(name) || TextUtils.isEmpty(version)
                            || TextUtils.isEmpty(file) || TextUtils.isEmpty(sha256) || size <= 0) {
                        continue;
                    }
                    CatalogPlugin item = new CatalogPlugin();
                    item.id = id;
                    item.name = name;
                    item.version = version;
                    item.description = p.optString("description", "");
                    item.author = p.optString("author", "");
                    item.icon = p.optString("icon", null);
                    item.appVersion = p.optString("app_version", null);
                    item.sdkVersion = p.optString("sdk_version", null);
                    Object reqObj = p.opt("requirements");
                    if (reqObj instanceof JSONArray) {
                        JSONArray ra = (JSONArray) reqObj;
                        ArrayList<String> reqs = new ArrayList<>();
                        for (int j = 0; j < ra.length(); j++) {
                            reqs.add(ra.optString(j));
                        }
                        item.requirements = TextUtils.join(", ", reqs);
                    } else if (reqObj instanceof String) {
                        item.requirements = (String) reqObj;
                    }
                    Object catObj = p.opt("category");
                    if (catObj instanceof JSONArray) {
                        JSONArray ca = (JSONArray) catObj;
                        ArrayList<String> cats = new ArrayList<>();
                        for (int j = 0; j < Math.min(3, ca.length()); j++) {
                            cats.add(ca.optString(j));
                        }
                        item.category = TextUtils.join(", ", cats);
                    } else if (catObj instanceof String) {
                        item.category = (String) catObj;
                    }
                    item.updatedAt = p.optString("updated_at", null);
                    item.fileUrl = file.startsWith("https://") ? file : activeBase + file;
                    item.mirrorUrl = (!file.startsWith("https://") && mirrorBaseUrl != null)
                            ? mirrorBaseUrl + file : null;
                    item.sha256 = sha256.toLowerCase(Locale.ROOT);
                    item.size = size;
                    item.repoKey = repo.key();
                    item.repoName = repo.name;
                    item.repoType = RepoType.GIT;
                    item.fileName = file.contains("/") ? file.substring(file.lastIndexOf('/') + 1) : file;
                    parsed.add(item);
                }
            }
            synchronized (this) {
                repo.plugins.clear();
                repo.plugins.addAll(parsed);
                repo.lastFetchedMs = System.currentTimeMillis();
                repo.loading = false;
                repo.lastError = null;
                saveRepos();
            }
        } catch (Exception e) {
            FileLog.e("PluginCatalogManager fetchGitRepo failed: " + repo.source, e);
            repo.lastError = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            repo.loading = false;
        }
        notifyListeners();
    }

    /** Resolves a Git repository URL into [primaryIndexUrl, optionalJsDelivrMirrorUrl]. */
    private static String[] resolveIndexUrls(String url) {
        String clean = url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
        if (clean.endsWith(".json")) {
            return new String[]{clean, null};
        }
        if (clean.startsWith("https://github.com/")) {
            String rest = clean.substring("https://github.com/".length());
            String[] parts = rest.split("/");
            if (parts.length >= 2) {
                String owner = parts[0];
                String repo = parts[1];
                if (parts.length >= 4 && "tree".equals(parts[2])) {
                    String ref = parts[3];
                    StringBuilder sub = new StringBuilder();
                    for (int i = 4; i < parts.length; i++) {
                        sub.append(parts[i]).append('/');
                    }
                    String primary = "https://raw.githubusercontent.com/" + owner + "/" + repo + "/" + ref + "/" + sub + "extera-plugins.json";
                    String mirror = "https://cdn.jsdelivr.net/gh/" + owner + "/" + repo + "@" + ref + "/" + sub + "extera-plugins.json";
                    return new String[]{primary, mirror};
                }
                String primary = "https://raw.githubusercontent.com/" + owner + "/" + repo + "/HEAD/extera-plugins.json";
                return new String[]{primary, null};
            }
        }
        return new String[]{clean + "/extera-plugins.json", null};
    }

    private void fetchChannelRepo(CatalogRepo repo) {
        int account = UserConfig.selectedAccount;
        TLRPC.TL_contacts_resolveUsername req = new TLRPC.TL_contacts_resolveUsername();
        req.username = repo.source;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            if (error != null || !(response instanceof TLRPC.TL_contacts_resolvedPeer)) {
                repo.lastError = error != null ? error.text : "Channel not found";
                repo.loading = false;
                notifyListeners();
                return;
            }
            TLRPC.TL_contacts_resolvedPeer resolved = (TLRPC.TL_contacts_resolvedPeer) response;
            MessagesController mc = MessagesController.getInstance(account);
            mc.putChats(resolved.chats, false);
            mc.putUsers(resolved.users, false);
            if (resolved.chats.isEmpty()) {
                repo.lastError = "Not a public channel";
                repo.loading = false;
                notifyListeners();
                return;
            }
            TLRPC.Chat chat = resolved.chats.get(0);
            repo.chat = chat;
            repo.name = !TextUtils.isEmpty(chat.title) ? chat.title : "@" + repo.source;
            TLRPC.InputPeer inputPeer = mc.getInputPeer(-chat.id);
            LinkedHashMap<String, CatalogPlugin> byKey = new LinkedHashMap<>();
            fetchChannelDocsPage(account, repo, inputPeer, 0, 0, byKey);
        });
    }

    private void fetchChannelDocsPage(int account, CatalogRepo repo, TLRPC.InputPeer peer,
                                      int offsetId, int scanned, LinkedHashMap<String, CatalogPlugin> byKey) {
        if (scanned >= MAX_CHANNEL_DOCS) {
            finishChannelFetch(repo, byKey);
            return;
        }
        TLRPC.TL_messages_search req = new TLRPC.TL_messages_search();
        req.peer = peer;
        req.q = "";
        req.filter = new TLRPC.TL_inputMessagesFilterDocument();
        req.offset_id = offsetId;
        req.limit = 100;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            if (error != null || !(response instanceof TLRPC.messages_Messages)) {
                finishChannelFetch(repo, byKey);
                return;
            }
            TLRPC.messages_Messages res = (TLRPC.messages_Messages) response;
            if (res.messages == null || res.messages.isEmpty()) {
                finishChannelFetch(repo, byKey);
                return;
            }
            int lastId = offsetId;
            for (TLRPC.Message msg : res.messages) {
                if (msg == null) {
                    continue;
                }
                lastId = msg.id;
                TLRPC.Document doc = msg.media != null ? msg.media.document : null;
                if (doc == null) {
                    continue;
                }
                String fileName = FileLoader.getDocumentFileName(doc);
                if (TextUtils.isEmpty(fileName)) {
                    continue;
                }
                String lower = fileName.toLowerCase(Locale.ROOT);
                boolean isPlugin = lower.endsWith(".plugin");
                boolean isArchive = lower.endsWith(".elyx") || lower.endsWith(".eaf");
                if (!isPlugin && !isArchive) {
                    continue;
                }
                if ((isPlugin && doc.size > MAX_PLUGIN_BYTES) || (isArchive && doc.size > MAX_ARCHIVE_BYTES)) {
                    continue;
                }
                String dedupKey = lower;
                int date = msg.edit_date > 0 ? msg.edit_date : msg.date;
                CatalogPlugin existing = byKey.get(dedupKey);
                if (existing != null && existing.messageDate >= date) {
                    continue;
                }
                CatalogPlugin item = new CatalogPlugin();
                item.id = fileName;
                item.name = fileName.replaceFirst("(?i)\\.(plugin|elyx|eaf)$", "");
                item.version = "Channel";
                item.description = !TextUtils.isEmpty(msg.message) ? msg.message : "";
                item.author = "@" + repo.source;
                item.size = doc.size;
                item.fileName = fileName;
                item.repoKey = repo.key();
                item.repoName = repo.name;
                item.repoType = RepoType.CHANNEL;
                item.messageDate = date;
                item.messageObject = new MessageObject(account, msg, false, false);
                byKey.put(dedupKey, item);
            }
            int newScanned = scanned + res.messages.size();
            if (res.messages.size() < 100 || newScanned >= MAX_CHANNEL_DOCS || lastId == offsetId) {
                finishChannelFetch(repo, byKey);
            } else {
                fetchChannelDocsPage(account, repo, peer, lastId, newScanned, byKey);
            }
        });
    }

    private void finishChannelFetch(CatalogRepo repo, LinkedHashMap<String, CatalogPlugin> byKey) {
        synchronized (this) {
            repo.plugins.clear();
            repo.plugins.addAll(byKey.values());
            repo.lastFetchedMs = System.currentTimeMillis();
            repo.loading = false;
            repo.lastError = null;
            saveRepos();
        }
        notifyListeners();
    }

    public void downloadAndInstall(Activity activity, CatalogPlugin plugin, InstallCallback callback) {
        if (activity == null || plugin == null) {
            return;
        }
        if (plugin.repoType == RepoType.GIT) {
            Utilities.globalQueue.postRunnable(() -> {
                try {
                    byte[] data;
                    try {
                        data = httpGetBytes(plugin.fileUrl, plugin.size + 1024);
                    } catch (Exception e) {
                        if (plugin.mirrorUrl != null) {
                            data = httpGetBytes(plugin.mirrorUrl, plugin.size + 1024);
                        } else {
                            throw e;
                        }
                    }
                    File dir = new File(ApplicationLoader.applicationContext.getCacheDir(), "catalog_plugins");
                    if (!dir.exists()) {
                        dir.mkdirs();
                    }
                    File out = new File(dir, plugin.fileName);
                    try (FileOutputStream fos = new FileOutputStream(out)) {
                        fos.write(data);
                    }
                    // Prefer constant-RAM Rust SHA-256 verification, fallback to Java if unavailable.
                    boolean verifiedViaRust = false;
                    String vJson = NativePluginVerifier.verifyFile(out.getAbsolutePath(), plugin.sha256, plugin.size);
                    if (vJson != null) {
                        try {
                            JSONObject vr = new JSONObject(vJson);
                            if (!vr.optBoolean("ok", false)) {
                                out.delete();
                                throw new Exception(vr.optString("error", "Native verification failed"));
                            }
                            if (vr.optLong("size", -1L) != plugin.size) {
                                out.delete();
                                throw new Exception("Size mismatch (expected " + plugin.size + ", got " + vr.optLong("size", -1L) + ")");
                            }
                            verifiedViaRust = true;
                        } catch (org.json.JSONException ignored) {
                        }
                    }
                    if (!verifiedViaRust) {
                        if (data.length != plugin.size) {
                            out.delete();
                            throw new Exception("Size mismatch (expected " + plugin.size + ", got " + data.length + ")");
                        }
                        String sha = sha256Hex(data);
                        if (!sha.equalsIgnoreCase(plugin.sha256)) {
                            out.delete();
                            throw new Exception("SHA-256 verification failed");
                        }
                    }
                    String lowerName = plugin.fileName != null ? plugin.fileName.toLowerCase(Locale.ROOT) : "";
                    if (lowerName.endsWith(".elyx") || lowerName.endsWith(".eaf") || lowerName.endsWith(".zip")) {
                        String aJson = NativePluginVerifier.inspectArchive(out.getAbsolutePath(), 512, 50L * 1024L * 1024L);
                        if (aJson != null) {
                            try {
                                JSONObject ar = new JSONObject(aJson);
                                if (!ar.optBoolean("ok", false)) {
                                    out.delete();
                                    throw new Exception(ar.optString("error", "Unsafe plugin archive"));
                                }
                            } catch (org.json.JSONException ignored) {
                            }
                        }
                    }
                    org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> {
                        PluginInstallHelper.confirmAndInstall(activity, out);
                        if (callback != null) {
                            callback.onComplete(true, null);
                        }
                    });
                } catch (Exception e) {
                    FileLog.e("PluginCatalogManager downloadAndInstall failed", e);
                    String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                    org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> {
                        if (callback != null) {
                            callback.onComplete(false, msg);
                        }
                    });
                }
            });
        } else if (plugin.messageObject != null) {
            int account = UserConfig.selectedAccount;
            File existing = FileLoader.getInstance(account).getPathToMessage(plugin.messageObject.messageOwner);
            if (existing != null && existing.isFile() && existing.length() > 0) {
                PluginInstallHelper.confirmAndInstall(activity, existing);
                if (callback != null) {
                    callback.onComplete(true, null);
                }
                return;
            }
            final String attachName = FileLoader.getAttachFileName(plugin.messageObject.getDocument());
            NotificationCenter.NotificationCenterDelegate[] holder = new NotificationCenter.NotificationCenterDelegate[1];
            holder[0] = (id, acc, args) -> {
                if (id == NotificationCenter.fileLoaded && args.length > 0 && attachName.equals(args[0])) {
                    NotificationCenter.getInstance(account).removeObserver(holder[0], NotificationCenter.fileLoaded);
                    NotificationCenter.getInstance(account).removeObserver(holder[0], NotificationCenter.fileLoadFailed);
                    File file = null;
                    if (args.length > 1 && args[1] instanceof File) {
                        file = (File) args[1];
                    }
                    if (file == null || !file.isFile() || file.length() == 0) {
                        file = FileLoader.getInstance(account).getPathToAttach(plugin.messageObject.getDocument(), true);
                    }
                    if (file == null || !file.isFile() || file.length() == 0) {
                        file = FileLoader.getInstance(account).getPathToMessage(plugin.messageObject.messageOwner);
                    }
                    if (file != null && file.isFile() && file.length() > 0) {
                        PluginInstallHelper.confirmAndInstall(activity, file);
                        if (callback != null) {
                            callback.onComplete(true, null);
                        }
                    } else if (callback != null) {
                        callback.onComplete(false, "Downloaded file missing");
                    }
                } else if (id == NotificationCenter.fileLoadFailed && args.length > 0 && attachName.equals(args[0])) {
                    NotificationCenter.getInstance(account).removeObserver(holder[0], NotificationCenter.fileLoaded);
                    NotificationCenter.getInstance(account).removeObserver(holder[0], NotificationCenter.fileLoadFailed);
                    if (callback != null) {
                        callback.onComplete(false, "Download failed");
                    }
                }
            };
            NotificationCenter.getInstance(account).addObserver(holder[0], NotificationCenter.fileLoaded);
            NotificationCenter.getInstance(account).addObserver(holder[0], NotificationCenter.fileLoadFailed);
            FileLoader.getInstance(account).loadFile(plugin.messageObject.getDocument(), plugin.messageObject, FileLoader.PRIORITY_HIGH, 0);
        } else if (callback != null) {
            callback.onComplete(false, "Missing file reference");
        }
    }

    private static final class FetchResult {
        final boolean notModified;
        final String body;
        final String etag;

        FetchResult(boolean notModified, String body, String etag) {
            this.notModified = notModified;
            this.body = body;
            this.etag = etag;
        }
    }

    private static FetchResult httpGetUtf8(String urlStr, String etag, long maxBytes) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("User-Agent", "Telegator-PluginCatalog");
        if (!TextUtils.isEmpty(etag)) {
            conn.setRequestProperty("If-None-Match", etag);
        }
        try {
            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_NOT_MODIFIED) {
                return new FetchResult(true, null, etag);
            }
            if (code < 200 || code >= 300) {
                throw new Exception("HTTP " + code);
            }
            byte[] bytes = readLimited(conn.getInputStream(), maxBytes);
            return new FetchResult(false, new String(bytes, "UTF-8"), conn.getHeaderField("ETag"));
        } finally {
            conn.disconnect();
        }
    }

    private static byte[] httpGetBytes(String urlStr, long maxBytes) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setRequestProperty("User-Agent", "Telegator-PluginCatalog");
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new Exception("HTTP " + code);
            }
            return readLimited(conn.getInputStream(), maxBytes);
        } finally {
            conn.disconnect();
        }
    }

    private static byte[] readLimited(InputStream is, long maxBytes) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        long total = 0;
        int read;
        try (InputStream in = is) {
            while ((read = in.read(buf)) >= 0) {
                total += read;
                if (total > maxBytes) {
                    throw new Exception("Response exceeds limit (" + maxBytes + " bytes)");
                }
                bos.write(buf, 0, read);
            }
        }
        return bos.toByteArray();
    }

    private static String sha256Hex(byte[] data) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] digest = md.digest(data);
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            sb.append(String.format(Locale.US, "%02x", b & 0xFF));
        }
        return sb.toString();
    }
}
