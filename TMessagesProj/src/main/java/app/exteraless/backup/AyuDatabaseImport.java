package app.exteraless.backup;

import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;

import androidx.sqlite.db.SupportSQLiteDatabase;

import com.radolyn.ayugram.database.AyuData;
import com.radolyn.ayugram.database.AyuDatabase;
import com.radolyn.ayugram.messages.AyuMessagesController;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.json.JSONObject;
import org.telegram.ui.Components.BulletinFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import kotlin.Unit;
import tw.nekomimi.nekogram.ui.BottomBuilder;
import tw.nekomimi.nekogram.utils.AlertUtil;

public final class AyuDatabaseImport {

    public static final String AYUGRAM_EXPORT_NAME = "database-export.sqlite";

    private static final String DELETED = "DeletedMessage";
    private static final String EDITED = "EditedMessage";
    private static final String REACTIONS = "DeletedMessageReaction";
    private static final String DELETED_DIALOGS = "DeletedDialog";
    private static final String READS = "SpyMessageRead";
    private static final String CONTENTS_READS = "SpyMessageContentsRead";
    private static final String LAST_SEEN = "LastSeenEntity";
    private static final String AYUGRAM_LAST_SEEN = "SpyLastSeen";
    private static final Map<String, String> READ_ALIASES = Collections.singletonMap("date", "entityCreateDate");

    private static final long MAX_IMPORT_BYTES = 1024L * 1024L * 1024L; // 1 GiB

    public static final class ImportStats {
        public int sourceVersion;
        public int deleted;
        public int edited;
        public int reactions;
        public int deletedDialogs;
        public int reads;
        public int contentsReads;
        public int lastSeen;
        public boolean replaced;
        public long elapsedMs;

        public int totalMessages() {
            return deleted + edited;
        }

        public String toSummary() {
            StringBuilder sb = new StringBuilder();
            sb.append(replaced ? "Mode: Replace\n" : "Mode: Merge\n");
            if (sourceVersion > 0) {
                sb.append("Source schema: v").append(sourceVersion).append("\n");
            }
            sb.append("Deleted messages: ").append(deleted).append("\n");
            sb.append("Edited messages: ").append(edited).append("\n");
            sb.append("Reactions: ").append(reactions).append("\n");
            sb.append("Deleted dialogs: ").append(deletedDialogs).append("\n");
            sb.append("Read dates: ").append(reads + contentsReads).append("\n");
            sb.append("Last seen entries: ").append(lastSeen).append("\n");
            sb.append("Time: ").append(elapsedMs).append(" ms");
            return sb.toString();
        }
    }

    private static final class ReplacePlan {
        int sourceVersion;
        final Set<String> replaceTables = new HashSet<>();
        final List<String> replaceLabels = new ArrayList<>();
        final List<String> untouchedLabels = new ArrayList<>();
    }

    private AyuDatabaseImport() {
    }

    public static boolean isAyuGramExport(String name) {
        return AYUGRAM_EXPORT_NAME.equals(name);
    }

    public static void importFromUri(BaseFragment fragment, Uri uri) {
        Activity activity = fragment.getParentActivity();
        if (activity == null || uri == null) {
            return;
        }
        File file = new File(AndroidUtilities.getCacheDir(), "ayu-import-" + System.currentTimeMillis() + ".sqlite");
        AlertDialog progressDialog = new AlertDialog(activity, AlertDialog.ALERT_TYPE_SPINNER, fragment.getResourceProvider());
        progressDialog.setCanCancel(false);
        progressDialog.show();
        Utilities.globalQueue.postRunnable(() -> {
            int state;
            try (InputStream input = ApplicationLoader.applicationContext.getContentResolver().openInputStream(uri)) {
                if (input == null) {
                    state = 0;
                } else {
                    try (OutputStream output = new FileOutputStream(file)) {
                        byte[] buffer = new byte[64 * 1024];
                        int read;
                        while ((read = input.read(buffer)) != -1) {
                            output.write(buffer, 0, read);
                        }
                    }
                    state = 1;
                }
            } catch (Exception e) {
                FileLog.e(e);
                state = -1;
            }
            if (state != 1) {
                file.delete();
            }
            final int result = state;
            AndroidUtilities.runOnUIThread(() -> {
                dismissSafely(progressDialog);
                if (result == 1) {
                    if (fragment.getParentActivity() == null) {
                        file.delete();
                        return;
                    }
                    confirm(fragment, file, true);
                } else if (result < 0 && fragment.getParentActivity() != null) {
                    BulletinFactory.of(fragment).createSimpleBulletin(R.raw.error, getString(R.string.OEAyuDatabaseImportFailed)).show();
                }
            });
        });
    }

    private static void dismissSafely(AlertDialog dialog) {
        try {
            if (dialog.isShowing()) {
                dialog.dismiss();
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    public static void confirm(BaseFragment fragment, File file) {
        confirm(fragment, file, false);
    }

    private static void confirm(BaseFragment fragment, File file, boolean temporary) {
        Activity activity = fragment.getParentActivity();
        if (activity == null) {
            if (temporary) {
                file.delete();
            }
            return;
        }
        if (!temporary) {
            BottomBuilder builder = new BottomBuilder(activity);
            builder.addTitle(getString(R.string.OEAyuDatabaseImport), getString(R.string.OEAyuDatabaseImportInfo));
            builder.addItem("Merge with existing", R.drawable.msg_download, false, cell -> {
                run(fragment, file, false, false);
                return Unit.INSTANCE;
            });
            builder.addItem("Replace existing", R.drawable.msg_delete, true, cell -> {
                prepareReplaceConfirmation(fragment, file, false);
                return Unit.INSTANCE;
            });
            builder.addCancelItem();
            builder.show();
            return;
        }
        boolean[] started = new boolean[1];
        BottomBuilder builder = new BottomBuilder(activity);
        builder.addTitle(getString(R.string.OEAyuDatabaseImport), getString(R.string.OEAyuDatabaseImportInfo));
        builder.addItem("Merge with existing", R.drawable.msg_download, false, cell -> {
            started[0] = true;
            run(fragment, file, true, false);
            return Unit.INSTANCE;
        });
        builder.addItem("Replace existing", R.drawable.msg_delete, true, cell -> {
            started[0] = true;
            prepareReplaceConfirmation(fragment, file, true);
            return Unit.INSTANCE;
        });
        builder.addCancelItem();
        BottomSheet sheet;
        try {
            sheet = builder.show();
        } catch (Exception e) {
            FileLog.e(e);
            file.delete();
            return;
        }
        sheet.setOnDismissListener(dialog -> AndroidUtilities.runOnUIThread(() -> {
            if (!started[0]) {
                file.delete();
            }
        }));
    }

    private static void run(BaseFragment fragment, File file, boolean temporary, boolean replaceExisting) {
        run(fragment, file, temporary, replaceExisting, null);
    }

    private static void run(BaseFragment fragment, File file, boolean temporary, boolean replaceExisting, ReplacePlan plan) {
        Activity activity = fragment.getParentActivity();
        if (activity == null) {
            if (temporary) {
                file.delete();
            }
            return;
        }
        AlertDialog progressDialog = new AlertDialog(activity, AlertDialog.ALERT_TYPE_SPINNER, fragment.getResourceProvider());
        progressDialog.setCanCancel(false);
        progressDialog.show();
        AyuMessagesController.getIoQueue().postRunnable(() -> {
            ImportStats stats = null;
            String error = null;
            try {
                stats = merge(file, temporary, replaceExisting, plan);
            } catch (Exception e) {
                FileLog.e(e);
                error = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            }
            if (temporary) {
                file.delete();
            }
            final ImportStats finalStats = stats;
            final String finalError = error;
            AndroidUtilities.runOnUIThread(() -> {
                dismissSafely(progressDialog);
                Activity parent = fragment.getParentActivity();
                if (parent == null) {
                    return;
                }
                if (finalStats == null) {
                    String msg = finalError != null
                            ? getString(R.string.OEAyuDatabaseImportFailed) + ": " + finalError
                            : getString(R.string.OEAyuDatabaseImportFailed);
                    BulletinFactory.of(fragment).createSimpleBulletin(R.raw.error, msg).show();
                } else {
                    BulletinFactory.of(fragment).createSimpleBulletin(
                            R.raw.done,
                            LocaleController.formatString(R.string.OEAyuDatabaseImportDone, finalStats.totalMessages())
                    ).show();
                    new AlertDialog.Builder(parent, fragment.getResourceProvider())
                            .setTitle("Import Summary")
                            .setMessage(finalStats.toSummary())
                            .setPositiveButton(getString(R.string.OK), null)
                            .show();
                }
            });
        });
    }

    /**
     * Imports any valid AyuGram SQLite schema (including v21..v27 and newer v28..v39+)
     * via dynamic column intersection without altering Telegator's Room v27 schema.
     */
    private static ImportStats merge(File file, boolean staged, boolean replaceExisting, ReplacePlan plan) throws IOException {
        long startNs = System.nanoTime();
        ImportStats stats = new ImportStats();
        stats.replaced = replaceExisting;

        // Constant-RAM Rust SQLite header & size check before staging
        String hdrJson = NativeAyuDbHelper.inspectSqliteFile(file.getAbsolutePath(), MAX_IMPORT_BYTES);
        if (hdrJson != null) {
            try {
                JSONObject hdr = new JSONObject(hdrJson);
                if (!hdr.optBoolean("ok", false)) {
                    throw new IOException(hdr.optString("error", "Invalid SQLite file"));
                }
                stats.sourceVersion = hdr.optInt("user_version", 0);
            } catch (org.json.JSONException ignored) {
            }
        }

        File copy;
        if (staged) {
            copy = file;
        } else {
            copy = new File(AndroidUtilities.getCacheDir(), "ayu-merge-" + System.currentTimeMillis() + ".sqlite");
            if (!AndroidUtilities.copyFile(file, copy)) {
                throw new IOException("Failed to stage database");
            }
        }
        try (SQLiteDatabase source = SQLiteDatabase.openDatabase(copy.getAbsolutePath(), null, SQLiteDatabase.OPEN_READWRITE)) {
            if (!source.isDatabaseIntegrityOk()) {
                throw new IOException("Database integrity check failed");
            }
            if (stats.sourceVersion <= 0) {
                stats.sourceVersion = source.getVersion();
            }
            if (!hasTable(source, DELETED) && !hasTable(source, EDITED)) {
                throw new IOException("Not a message database");
            }
            AyuDatabase database = AyuData.getDatabase();
            if (database == null) {
                throw new IOException("Message database is closed");
            }
            SupportSQLiteDatabase target = database.getOpenHelper().getWritableDatabase();
            if (replaceExisting) {
                if (plan == null || plan.replaceTables.isEmpty()) {
                    throw new IOException("No valid tables to replace");
                }
                createAutomaticBackup(target);
            }
            target.beginTransaction();
            try {
                if (replaceExisting) {
                    clearPlannedTables(target, plan);
                }
                HashMap<Long, Long> deletedIds = new HashMap<>();
                if (!replaceExisting || plan.replaceTables.contains(DELETED)) {
                    stats.deleted = copyDeleted(source, target, deletedIds);
                    if (!replaceExisting || plan.replaceTables.contains(REACTIONS)) {
                        stats.reactions = copyReactions(source, target, deletedIds);
                    }
                }
                if (!replaceExisting || plan.replaceTables.contains(EDITED)) {
                    stats.edited = copyEdited(source, target);
                }
                if (!replaceExisting || plan.replaceTables.contains(DELETED_DIALOGS)) {
                    stats.deletedDialogs = copyAll(source, target, DELETED_DIALOGS, DELETED_DIALOGS, Collections.emptyMap());
                }
                if (!replaceExisting || plan.replaceTables.contains(READS)) {
                    stats.reads = copyAll(source, target, READS, READS, READ_ALIASES);
                }
                if (!replaceExisting || plan.replaceTables.contains(CONTENTS_READS)) {
                    stats.contentsReads = copyAll(source, target, CONTENTS_READS, CONTENTS_READS, READ_ALIASES);
                }
                if (!replaceExisting || plan.replaceTables.contains(LAST_SEEN)) {
                    stats.lastSeen = copyLastSeen(source, target);
                }
                target.setTransactionSuccessful();
                AyuMessagesController.invalidateDeletedIdCache();
                stats.elapsedMs = Math.max(1L, (System.nanoTime() - startNs) / 1_000_000L);
                return stats;
            } finally {
                target.endTransaction();
            }
        } finally {
            SQLiteDatabase.deleteDatabase(copy);
        }
    }

    private static void prepareReplaceConfirmation(BaseFragment fragment, File file, boolean temporary) {
        Activity activity = fragment.getParentActivity();
        if (activity == null) {
            if (temporary) {
                file.delete();
            }
            return;
        }
        AlertDialog progressDialog = new AlertDialog(activity, AlertDialog.ALERT_TYPE_SPINNER, fragment.getResourceProvider());
        progressDialog.setCanCancel(false);
        progressDialog.show();
        AyuMessagesController.getIoQueue().postRunnable(() -> {
            ReplacePlan plan = null;
            String error = null;
            try {
                plan = inspectReplacePlan(file);
            } catch (Exception e) {
                FileLog.e(e);
                error = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
            }
            final ReplacePlan finalPlan = plan;
            final String finalError = error;
            AndroidUtilities.runOnUIThread(() -> {
                dismissSafely(progressDialog);
                Activity parent = fragment.getParentActivity();
                if (parent == null) {
                    if (temporary) {
                        file.delete();
                    }
                    return;
                }
                if (finalPlan == null) {
                    if (temporary) {
                        file.delete();
                    }
                    String msg = finalError != null
                            ? getString(R.string.OEAyuDatabaseImportFailed) + ": " + finalError
                            : getString(R.string.OEAyuDatabaseImportFailed);
                    BulletinFactory.of(fragment).createSimpleBulletin(R.raw.error, msg).show();
                    return;
                }
                StringBuilder message = new StringBuilder();
                if (finalPlan.sourceVersion > 0) {
                    message.append("Backup schema: v").append(finalPlan.sourceVersion).append("\n\n");
                }
                message.append("Will replace:\n");
                for (String label : finalPlan.replaceLabels) {
                    message.append("  • ").append(label).append("\n");
                }
                if (!finalPlan.untouchedLabels.isEmpty()) {
                    message.append("\nWill leave untouched:\n");
                    for (String label : finalPlan.untouchedLabels) {
                        message.append("  • ").append(label).append("\n");
                    }
                }
                message.append("\nAn automatic backup of your current database will be saved before replacing.");

                final boolean[] confirmed = new boolean[1];
                new AlertDialog.Builder(parent, fragment.getResourceProvider())
                        .setTitle("Confirm Replace")
                        .setMessage(message.toString())
                        .setPositiveButton("Backup & Replace", (d, w) -> {
                            confirmed[0] = true;
                            run(fragment, file, temporary, true, finalPlan);
                        })
                        .setNegativeButton(getString(R.string.Cancel), null)
                        .setOnDismissListener(d -> {
                            if (temporary && !confirmed[0]) {
                                file.delete();
                            }
                        })
                        .show();
            });
        });
    }

    /**
     * Checks which tables exist in the source backup WITH their required key columns.
     * Older backups missing optional tables still succeed; only valid tables are cleared.
     */
    private static ReplacePlan inspectReplacePlan(File file) throws IOException {
        String hdrJson = NativeAyuDbHelper.inspectSqliteFile(file.getAbsolutePath(), MAX_IMPORT_BYTES);
        ReplacePlan plan = new ReplacePlan();
        if (hdrJson != null) {
            try {
                JSONObject hdr = new JSONObject(hdrJson);
                if (!hdr.optBoolean("ok", false)) {
                    throw new IOException(hdr.optString("error", "Invalid SQLite file"));
                }
                plan.sourceVersion = hdr.optInt("user_version", 0);
            } catch (org.json.JSONException ignored) {
            }
        }
        try (SQLiteDatabase source = SQLiteDatabase.openDatabase(file.getAbsolutePath(), null, SQLiteDatabase.OPEN_READONLY)) {
            if (!source.isDatabaseIntegrityOk()) {
                throw new IOException("Database integrity check failed");
            }
            if (plan.sourceVersion <= 0) {
                plan.sourceVersion = source.getVersion();
            }
            boolean hasDeleted = hasTableWithColumns(source, DELETED, "userId", "dialogId", "messageId");
            boolean hasEdited = hasTableWithColumns(source, EDITED, "userId", "dialogId", "messageId", "entityCreateDate", "editDate");
            if (!hasDeleted && !hasEdited) {
                throw new IOException("Backup has no valid DeletedMessage or EditedMessage table");
            }
            recordTable(plan, DELETED, "Deleted messages", hasDeleted);
            boolean hasReactions = hasDeleted && hasTableWithColumns(source, REACTIONS, "deletedMessageId");
            recordTable(plan, REACTIONS, "Deleted message reactions", hasReactions);
            recordTable(plan, EDITED, "Edited messages", hasEdited);
            recordTable(plan, DELETED_DIALOGS, "Deleted dialogs", hasTableWithColumns(source, DELETED_DIALOGS, "dialogId"));
            recordTable(plan, READS, "Message read dates", hasTableWithColumns(source, READS, "dialogId"));
            recordTable(plan, CONTENTS_READS, "Media read dates", hasTableWithColumns(source, CONTENTS_READS, "dialogId"));
            boolean hasLastSeen = hasTableWithColumns(source, LAST_SEEN, "userId", "lastSeen")
                    || hasTableWithColumns(source, AYUGRAM_LAST_SEEN, "userId", "lastSeenDate");
            recordTable(plan, LAST_SEEN, "Last seen dates", hasLastSeen);
            return plan;
        }
    }

    private static void recordTable(ReplacePlan plan, String table, String label, boolean valid) {
        if (valid) {
            plan.replaceTables.add(table);
            plan.replaceLabels.add(label);
        } else {
            plan.untouchedLabels.add(label);
        }
    }

    private static boolean hasTableWithColumns(SQLiteDatabase db, String table, String... required) {
        if (!hasTable(db, table)) {
            return false;
        }
        Set<String> cols = new HashSet<>();
        try (Cursor info = db.rawQuery("PRAGMA table_info(`" + table + "`)", null)) {
            int nameIdx = info.getColumnIndex("name");
            while (info.moveToNext()) {
                if (nameIdx >= 0) {
                    cols.add(info.getString(nameIdx));
                }
            }
        }
        for (String req : required) {
            if (!cols.contains(req)) {
                return false;
            }
        }
        return true;
    }

    private static File createAutomaticBackup(SupportSQLiteDatabase target) throws IOException {
        String currentPath = target.getPath();
        if (currentPath == null || currentPath.isEmpty()) {
            throw new IOException("Unable to locate current database for backup");
        }
        try {
            target.execSQL("PRAGMA wal_checkpoint(FULL)");
        } catch (Throwable t) {
            FileLog.e("AyuDatabaseImport: wal_checkpoint before backup", t);
        }
        File src = new File(currentPath);
        File backupDir = new File(ApplicationLoader.applicationContext.getFilesDir(), "ayu_backups");
        if (!backupDir.exists() && !backupDir.mkdirs()) {
            throw new IOException("Failed to create backup directory");
        }
        File dst = new File(backupDir, "ayu-pre-replace-" + System.currentTimeMillis() + ".sqlite");
        if (!AndroidUtilities.copyFile(src, dst) || !dst.isFile() || dst.length() == 0) {
            throw new IOException("Automatic pre-replace backup failed");
        }
        FileLog.d("AyuDatabaseImport: saved pre-replace backup to " + dst.getAbsolutePath());
        return dst;
    }

    private static void clearPlannedTables(SupportSQLiteDatabase target, ReplacePlan plan) {
        // Delete child reactions before parent deleted messages to satisfy FK constraints.
        if (plan.replaceTables.contains(REACTIONS)) {
            target.execSQL("DELETE FROM `" + REACTIONS + "`");
        }
        if (plan.replaceTables.contains(DELETED)) {
            target.execSQL("DELETE FROM `" + DELETED + "`");
        }
        if (plan.replaceTables.contains(EDITED)) {
            target.execSQL("DELETE FROM `" + EDITED + "`");
        }
        if (plan.replaceTables.contains(DELETED_DIALOGS)) {
            target.execSQL("DELETE FROM `" + DELETED_DIALOGS + "`");
        }
        if (plan.replaceTables.contains(READS)) {
            target.execSQL("DELETE FROM `" + READS + "`");
        }
        if (plan.replaceTables.contains(CONTENTS_READS)) {
            target.execSQL("DELETE FROM `" + CONTENTS_READS + "`");
        }
        if (plan.replaceTables.contains(LAST_SEEN)) {
            target.execSQL("DELETE FROM `" + LAST_SEEN + "`");
        }
    }

    /** Reclaims space and refreshes query planner stats on the AyuGram database. */
    public static boolean optimizeDatabase() {
        try {
            AyuDatabase database = AyuData.getDatabase();
            if (database == null) {
                return false;
            }
            SupportSQLiteDatabase db = database.getOpenHelper().getWritableDatabase();
            db.execSQL("PRAGMA wal_checkpoint(FULL)");
            db.execSQL("PRAGMA optimize");
            db.execSQL("VACUUM");
            return true;
        } catch (Throwable t) {
            FileLog.e("AyuDatabaseImport: optimizeDatabase failed", t);
            return false;
        }
    }

    private static int copyDeleted(SQLiteDatabase source, SupportSQLiteDatabase target, HashMap<Long, Long> ids) {
        if (!hasTable(source, DELETED)) {
            return 0;
        }
        Map<String, Boolean> columns = columns(target.query("PRAGMA table_info(`" + DELETED + "`)"));
        int added = 0;
        try (Cursor row = source.rawQuery("SELECT * FROM `" + DELETED + "`", null)) {
            int fakeId = row.getColumnIndex("fakeId");
            int userId = row.getColumnIndex("userId");
            int dialogId = row.getColumnIndex("dialogId");
            int topicId = row.getColumnIndex("topicId");
            int messageId = row.getColumnIndex("messageId");
            if (userId < 0 || dialogId < 0 || messageId < 0) {
                return 0;
            }
            while (row.moveToNext()) {
                if (exists(target, "SELECT 1 FROM `" + DELETED + "` WHERE userId = ? AND dialogId = ? AND topicId = ? AND messageId = ? LIMIT 1",
                        row.getLong(userId), row.getLong(dialogId), topicId < 0 ? 0 : row.getLong(topicId), row.getLong(messageId))) {
                    continue;
                }
                long id = target.insert(DELETED, SQLiteDatabase.CONFLICT_ABORT, values(row, columns, Collections.emptyMap(), "fakeId"));
                if (id != -1) {
                    added++;
                    if (fakeId >= 0) {
                        ids.put(row.getLong(fakeId), id);
                    }
                }
            }
        }
        return added;
    }

    private static int copyReactions(SQLiteDatabase source, SupportSQLiteDatabase target, HashMap<Long, Long> ids) {
        if (ids.isEmpty() || !hasTable(source, REACTIONS)) {
            return 0;
        }
        int added = 0;
        Map<String, Boolean> columns = columns(target.query("PRAGMA table_info(`" + REACTIONS + "`)"));
        try (Cursor row = source.rawQuery("SELECT * FROM `" + REACTIONS + "`", null)) {
            int deletedMessageId = row.getColumnIndex("deletedMessageId");
            if (deletedMessageId < 0) {
                return 0;
            }
            while (row.moveToNext()) {
                Long mapped = ids.get(row.getLong(deletedMessageId));
                if (mapped == null) {
                    continue;
                }
                ContentValues values = values(row, columns, Collections.emptyMap(), "fakeReactionId");
                values.put("deletedMessageId", mapped);
                if (target.insert(REACTIONS, SQLiteDatabase.CONFLICT_IGNORE, values) != -1) {
                    added++;
                }
            }
        }
        return added;
    }

    private static int copyEdited(SQLiteDatabase source, SupportSQLiteDatabase target) {
        if (!hasTable(source, EDITED)) {
            return 0;
        }
        Map<String, Boolean> columns = columns(target.query("PRAGMA table_info(`" + EDITED + "`)"));
        int added = 0;
        try (Cursor row = source.rawQuery("SELECT * FROM `" + EDITED + "`", null)) {
            int userId = row.getColumnIndex("userId");
            int dialogId = row.getColumnIndex("dialogId");
            int messageId = row.getColumnIndex("messageId");
            int entityCreateDate = row.getColumnIndex("entityCreateDate");
            int editDate = row.getColumnIndex("editDate");
            if (userId < 0 || dialogId < 0 || messageId < 0 || entityCreateDate < 0 || editDate < 0) {
                return 0;
            }
            while (row.moveToNext()) {
                if (exists(target, "SELECT 1 FROM `" + EDITED + "` WHERE userId = ? AND dialogId = ? AND messageId = ? AND entityCreateDate = ? AND editDate = ? LIMIT 1",
                        row.getLong(userId), row.getLong(dialogId), row.getLong(messageId), row.getLong(entityCreateDate), row.getLong(editDate))) {
                    continue;
                }
                if (target.insert(EDITED, SQLiteDatabase.CONFLICT_ABORT, values(row, columns, Collections.emptyMap(), "fakeId")) != -1) {
                    added++;
                }
            }
        }
        return added;
    }

    private static int copyAll(SQLiteDatabase source, SupportSQLiteDatabase target, String sourceTable, String targetTable, Map<String, String> aliases) {
        if (!hasTable(source, sourceTable)) {
            return 0;
        }
        int added = 0;
        Map<String, Boolean> columns = columns(target.query("PRAGMA table_info(`" + targetTable + "`)"));
        try (Cursor row = source.rawQuery("SELECT * FROM `" + sourceTable + "`", null)) {
            while (row.moveToNext()) {
                if (target.insert(targetTable, SQLiteDatabase.CONFLICT_IGNORE, values(row, columns, aliases, "fakeId")) != -1) {
                    added++;
                }
            }
        }
        return added;
    }

    private static int copyLastSeen(SQLiteDatabase source, SupportSQLiteDatabase target) {
        String table;
        String column;
        if (hasTable(source, LAST_SEEN)) {
            table = LAST_SEEN;
            column = "lastSeen";
        } else if (hasTable(source, AYUGRAM_LAST_SEEN)) {
            table = AYUGRAM_LAST_SEEN;
            column = "lastSeenDate";
        } else {
            return 0;
        }
        int added = 0;
        try (Cursor row = source.rawQuery("SELECT userId, `" + column + "` FROM `" + table + "`", null)) {
            while (row.moveToNext()) {
                long userId = row.getLong(0);
                long lastSeen = row.getLong(1);
                ContentValues values = new ContentValues();
                values.put("userId", userId);
                values.put("lastSeen", lastSeen);
                if (target.insert(LAST_SEEN, SQLiteDatabase.CONFLICT_IGNORE, values) == -1) {
                    target.execSQL("UPDATE `" + LAST_SEEN + "` SET lastSeen = ? WHERE userId = ? AND lastSeen < ?", new Object[]{lastSeen, userId, lastSeen});
                } else {
                    added++;
                }
            }
        }
        return added;
    }

    private static ContentValues values(Cursor row, Map<String, Boolean> columns, Map<String, String> aliases, String skip) {
        ContentValues values = new ContentValues();
        for (Map.Entry<String, Boolean> column : columns.entrySet()) {
            String name = column.getKey();
            if (name.equals(skip)) {
                continue;
            }
            int index = row.getColumnIndex(name);
            if (index < 0 && aliases.containsKey(name)) {
                index = row.getColumnIndex(aliases.get(name));
            }
            if (index < 0 || row.isNull(index)) {
                if (column.getValue()) {
                    values.put(name, 0);
                }
                continue;
            }
            switch (row.getType(index)) {
                case Cursor.FIELD_TYPE_INTEGER:
                    values.put(name, row.getLong(index));
                    break;
                case Cursor.FIELD_TYPE_FLOAT:
                    values.put(name, row.getDouble(index));
                    break;
                case Cursor.FIELD_TYPE_BLOB:
                    values.put(name, row.getBlob(index));
                    break;
                default:
                    values.put(name, row.getString(index));
                    break;
            }
        }
        return values;
    }

    private static Map<String, Boolean> columns(Cursor info) {
        LinkedHashMap<String, Boolean> columns = new LinkedHashMap<>();
        try (info) {
            int name = info.getColumnIndex("name");
            int notNull = info.getColumnIndex("notnull");
            while (info.moveToNext()) {
                columns.put(info.getString(name), info.getInt(notNull) != 0);
            }
        }
        return columns;
    }

    private static boolean hasTable(SQLiteDatabase database, String table) {
        try (Cursor cursor = database.rawQuery("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?", new String[]{table})) {
            return cursor.moveToFirst();
        }
    }

    private static boolean exists(SupportSQLiteDatabase database, String sql, Object... args) {
        try (Cursor cursor = database.query(sql, args)) {
            return cursor.moveToFirst();
        }
    }
}
