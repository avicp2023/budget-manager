package com.avicp2023.budgetmanager;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class BudgetDb extends SQLiteOpenHelper {
    private static final String DB_NAME = "budget_manager.db";
    private static final int DB_VERSION = 17;
    private static final int MAX_RECURRENCE_ADVANCES_PER_RULE = 100_000;
    private static final int MAX_RECURRING_CATCH_UP_PER_RULE = 5_000;

    public BudgetDb(Context context) { super(context, DB_NAME, null, DB_VERSION); }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE categories (_id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, icon TEXT NOT NULL, type TEXT NOT NULL, monthly_budget INTEGER NOT NULL DEFAULT 0, yearly_budget INTEGER NOT NULL DEFAULT 0, weekly_budget INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE transactions (_id INTEGER PRIMARY KEY AUTOINCREMENT, type TEXT NOT NULL, amount INTEGER NOT NULL, category_id INTEGER, category_name TEXT NOT NULL, category_icon TEXT NOT NULL, note TEXT, date TEXT NOT NULL, payment TEXT, recurring_id INTEGER NOT NULL DEFAULT 0, recurring_due TEXT)");
        db.execSQL("CREATE UNIQUE INDEX idx_recurring_once ON transactions(recurring_id, recurring_due)");
        db.execSQL("CREATE TABLE recurring (_id INTEGER PRIMARY KEY AUTOINCREMENT, type TEXT NOT NULL, amount INTEGER NOT NULL, category_id INTEGER, category_name TEXT NOT NULL, category_icon TEXT NOT NULL, note TEXT, frequency TEXT NOT NULL, next_due TEXT NOT NULL, end_date TEXT, active INTEGER NOT NULL DEFAULT 1, anchor_date TEXT NOT NULL DEFAULT '', end_mode TEXT NOT NULL DEFAULT 'NONE', duration_months INTEGER NOT NULL DEFAULT 0, start_date TEXT NOT NULL DEFAULT '', payment TEXT NOT NULL DEFAULT 'הוראת קבע', schedule_start_date TEXT NOT NULL DEFAULT '', pause_reason TEXT NOT NULL DEFAULT 'USER')");
        db.execSQL("CREATE TABLE settings (key TEXT PRIMARY KEY, value TEXT NOT NULL)");
        db.execSQL("CREATE TABLE recurring_pending_reviews (_id INTEGER PRIMARY KEY AUTOINCREMENT, recurring_id INTEGER NOT NULL, due_date TEXT NOT NULL, created_at TEXT NOT NULL DEFAULT '', candidate_count INTEGER NOT NULL DEFAULT 0, UNIQUE(recurring_id,due_date))");
        db.execSQL("CREATE TABLE category_images (image_key TEXT PRIMARY KEY, image_data TEXT NOT NULL)");
        seed(db);
        putSetting(db, "opening_balance", "0");
        putSetting(db, "monthly_budget", "0");
        putSetting(db, "yearly_budget", "0");
    }


    /**
     * Custom category images are stored once by content hash. Category, transaction
     * and recurring rows keep only a short reference, avoiding one Base64 copy per row.
     */
    private static String storeCategoryIcon(SQLiteDatabase database,String icon) {
        if(icon==null)return "";
        if(!icon.startsWith("IMG:"))return icon;
        final String key;
        try {
            byte[] digest=MessageDigest.getInstance("SHA-256")
                    .digest(icon.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex=new StringBuilder(digest.length*2);
            for(byte value:digest)hex.append(String.format(java.util.Locale.US,"%02x",value&0xff));
            key=hex.toString();
        } catch(Exception unavailable) {
            throw new IllegalStateException("לא ניתן לחשב מזהה לתמונת הקטגוריה",unavailable);
        }
        ContentValues image=new ContentValues();
        image.put("image_key",key);
        image.put("image_data",icon);
        database.insertWithOnConflict("category_images",null,image,SQLiteDatabase.CONFLICT_IGNORE);
        return "IMGREF:"+key;
    }

    private static String resolveCategoryIcon(SQLiteDatabase database,String storedIcon) {
        if(storedIcon==null)return "";
        if(!storedIcon.startsWith("IMGREF:"))return storedIcon;
        String key=storedIcon.substring("IMGREF:".length());
        if(key.isEmpty())return "📦";
        try(Cursor c=database.rawQuery(
                "SELECT image_data FROM category_images WHERE image_key=?",
                new String[]{key})) {
            return c.moveToFirst()?c.getString(0):"📦";
        }
    }

    private void migrateCategoryImageStorage(SQLiteDatabase database) {
        database.execSQL("CREATE TABLE IF NOT EXISTS category_images " +
                "(image_key TEXT PRIMARY KEY, image_data TEXT NOT NULL)");
        migrateCategoryImageColumn(database,"categories","icon");
        migrateCategoryImageColumn(database,"transactions","category_icon");
        migrateCategoryImageColumn(database,"recurring","category_icon");
        pruneUnusedCategoryImages(database);
    }

    private static void migrateCategoryImageColumn(SQLiteDatabase database,
            String table,String column) {
        // Stage only unique image payloads in SQLite's temporary storage. Keeping a
        // ContentValues object for every transaction made upgrades scale with the
        // number of rows (and could exhaust the app heap on large databases).
        final String stagingTable="migration_category_images";
        database.execSQL("DROP TABLE IF EXISTS temp."+stagingTable);
        database.execSQL("CREATE TEMP TABLE "+stagingTable+" (image TEXT PRIMARY KEY)");
        try {
            database.execSQL("INSERT OR IGNORE INTO temp."+stagingTable+"(image) "+
                    "SELECT DISTINCT "+column+" FROM "+table+" WHERE "+column+" LIKE 'IMG:%'");
            try(Cursor images=database.rawQuery(
                    "SELECT image FROM temp."+stagingTable,null)) {
                while(images.moveToNext()) {
                    String legacyImage=images.getString(0);
                    String reference=storeCategoryIcon(database,legacyImage);
                    ContentValues update=new ContentValues();
                    update.put(column,reference);
                    // One update converts every row that used this image.
                    database.update(table,update,column+"=?",new String[]{legacyImage});
                }
            }
        } finally {
            database.execSQL("DROP TABLE IF EXISTS temp."+stagingTable);
        }
    }

    private static void pruneUnusedCategoryImages(SQLiteDatabase database) {
        database.execSQL("DELETE FROM category_images WHERE image_key NOT IN ("+
                "SELECT SUBSTR(icon,8) FROM categories WHERE icon LIKE 'IMGREF:%' "+
                "UNION SELECT SUBSTR(category_icon,8) FROM transactions WHERE category_icon LIKE 'IMGREF:%' "+
                "UNION SELECT SUBSTR(category_icon,8) FROM recurring WHERE category_icon LIKE 'IMGREF:%')");
    }

    private void seed(SQLiteDatabase db) {
        addSeed(db, "משכורת", "💼", "INCOME");
        addSeed(db, "הכנסה נוספת", "💰", "INCOME");
        addSeed(db, "מתנות", "🎁", "INCOME");
        addSeed(db, "רווחי השקעות", "💹", "INCOME");
        addSeed(db, "מזון וקניות", "🛒", "EXPENSE");
        addSeed(db, "דיור", "🏠", "EXPENSE");
        addSeed(db, "חשבונות", "💡", "EXPENSE");
        addSeed(db, "תחבורה", "🚗", "EXPENSE");
        addSeed(db, "בריאות", "🩺", "EXPENSE");
        addSeed(db, "ביגוד", "👕", "EXPENSE");
        addSeed(db, "בילויים", "🎬", "EXPENSE");
        addSeed(db, "חינוך", "📚", "EXPENSE");
        addSeed(db, "השקעות", "📈", "EXPENSE");
        addSeed(db, "אחר", "📦", "EXPENSE");
    }

    private void addSeed(SQLiteDatabase db, String name, String icon, String type) {
        ContentValues v = new ContentValues();
        v.put("name", name); v.put("icon", icon); v.put("type", type);
        db.insert("categories", null, v);
    }

    private void putSetting(SQLiteDatabase db, String key, String value) {
        ContentValues v = new ContentValues(); v.put("key", key); v.put("value", value);
        db.insertWithOnConflict("settings", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if(oldVersion<14 && hasColumn(db,"recurring","active")) {
            // Run the v14 recurring review migration only on a complete application
            // schema. Some migration tests and external tools pass partial tables to
            // earlier-version upgrade steps; those must still run their targeted step.
            if(!hasColumn(db,"recurring","pause_reason"))
                db.execSQL("ALTER TABLE recurring ADD COLUMN pause_reason TEXT NOT NULL DEFAULT 'USER'");
            db.execSQL("CREATE TABLE IF NOT EXISTS recurring_pending_reviews (_id INTEGER PRIMARY KEY AUTOINCREMENT, recurring_id INTEGER NOT NULL, due_date TEXT NOT NULL, created_at TEXT NOT NULL DEFAULT '', candidate_count INTEGER NOT NULL DEFAULT 0, UNIQUE(recurring_id,due_date))");
        }
        if (oldVersion < 2) {
            ensureSeed(db, "השקעות", "📈", "EXPENSE");
            ensureSeed(db, "רווחי השקעות", "💹", "INCOME");
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE categories ADD COLUMN weekly_budget INTEGER NOT NULL DEFAULT 0");
        }
        if (oldVersion < 4) {
            db.execSQL("UPDATE transactions SET payment='הוראת קבע' WHERE payment='הוראה קבועה'");
        }
        if (oldVersion < 5) {
            db.execSQL("ALTER TABLE recurring ADD COLUMN anchor_date TEXT NOT NULL DEFAULT ''");
            db.execSQL("UPDATE recurring SET anchor_date=COALESCE((SELECT MIN(recurring_due) FROM transactions WHERE recurring_id=recurring._id AND recurring_due IS NOT NULL), next_due) WHERE anchor_date IS NULL OR TRIM(anchor_date)=''");
        }
        if (oldVersion < 6) {
            // Older backups stored only the resolved end date. Do not guess whether it
            // came from a duration or an explicit date chosen by the user.
            db.execSQL("ALTER TABLE recurring ADD COLUMN end_mode TEXT NOT NULL DEFAULT 'DATE'");
            db.execSQL("ALTER TABLE recurring ADD COLUMN duration_months INTEGER NOT NULL DEFAULT 0");
            db.execSQL("UPDATE recurring SET end_mode='NONE' WHERE end_date IS NULL OR TRIM(end_date)=''");
        }
        if (oldVersion < 7) {
            db.execSQL("ALTER TABLE recurring ADD COLUMN start_date TEXT NOT NULL DEFAULT ''");
            db.execSQL("UPDATE recurring SET start_date=COALESCE((SELECT MIN(COALESCE(NULLIF(recurring_due,''),date)) FROM transactions WHERE recurring_id=recurring._id), NULLIF(anchor_date,''), next_due) WHERE start_date IS NULL OR TRIM(start_date)=''");
        }
        if (oldVersion < 8) {
            db.execSQL("ALTER TABLE recurring ADD COLUMN payment TEXT NOT NULL DEFAULT 'הוראת קבע'");
            // Prefer the most recent user-selected method. Older auto-created rows
            // were always tagged as a standing order, so they must not hide a later
            // explicit choice such as credit card, cash or bank transfer.
            db.execSQL("UPDATE recurring SET payment=COALESCE((SELECT CASE WHEN transactions.payment='הוראה קבועה' THEN 'הוראת קבע' ELSE NULLIF(TRIM(transactions.payment),'') END FROM transactions WHERE transactions.recurring_id=recurring._id AND transactions.payment IS NOT NULL AND TRIM(transactions.payment)<>'' ORDER BY CASE WHEN transactions.payment='הוראת קבע' OR transactions.payment='הוראה קבועה' THEN 1 ELSE 0 END, transactions.date DESC, transactions._id DESC LIMIT 1),'הוראת קבע')");
        }
        if (oldVersion < 9) {
            db.execSQL("ALTER TABLE recurring ADD COLUMN schedule_start_date TEXT NOT NULL DEFAULT ''");
            // The next due slot marks the beginning of the unprocessed schedule.
            // Older, already-recorded history must not suppress a newly selected
            // frequency window after a rule is edited.
            db.execSQL("UPDATE recurring SET schedule_start_date=COALESCE(NULLIF(next_due,''),NULLIF(start_date,''),NULLIF(anchor_date,'')) WHERE schedule_start_date IS NULL OR TRIM(schedule_start_date)=''");
        }
        if (oldVersion < 10 && newVersion >= 10) {
            repairLegacyMonthlyToYearlyTransitions(db);
        }
        if (oldVersion < 11 && newVersion >= 11) {
            repairLegacyRecurringFrequencyTransitions(db);
        }
        if (oldVersion < 12 && newVersion >= 12) {
            repairFutureDataStartDate(db);
            pauseAmbiguousOverdueRecurringRules(db);
        }
        if (oldVersion < 13 && newVersion >= 13) {
            migrateCategoryImageStorage(db);
        }
        if(oldVersion<14 && newVersion>=14) {
            migrateLegacyAutomaticPauseReasons(db);
        }
        if(oldVersion<15 && newVersion>=15) {
            repairLinkedPendingReviews(db);
        }
        if(oldVersion<16 && newVersion>=16) {
            // Existing 2.8.31 installs may contain overdue instructions that were
            // restored before restore-review state was preserved. Show a neutral,
            // one-time list; never reactivate these rules automatically.
            putSetting(db,"runtime_inactive_overdue_review_pending","1");
        }
        if(oldVersion<17 && newVersion>=17) {
            boolean complete=hasColumn(db,"recurring","end_date")&&
                    hasColumn(db,"recurring","frequency")&&hasColumn(db,"recurring","next_due")&&
                    hasColumn(db,"recurring","anchor_date")&&hasColumn(db,"recurring","active")&&
                    hasColumn(db,"recurring","pause_reason");
            boolean reviewsTable=false,settingsTable=false,transactionsTable=false;
            try(Cursor c=db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name='recurring_pending_reviews'",null)) {
                reviewsTable=c.moveToFirst();
            }
            try(Cursor c=db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name='settings'",null)) {
                settingsTable=c.moveToFirst();
            }
            try(Cursor c=db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name='transactions'",null)) {
                transactionsTable=c.moveToFirst();
            }
            if(complete&&reviewsTable&&settingsTable&&transactionsTable) {
                repairLinkedPendingReviews(db);
                repairLegacyRestoredPausedReviews(db);
                repairRestoredEndedRecurringRules(db);
                refreshInactiveOverdueRecurringReviewNotice(db);
            }
        }
    }

    /**
     * Repairs yearly schedules produced by the old monthly-to-yearly conversion bug.
     * That bug copied the next monthly date into both anchor_date and schedule_start_date.
     * The migration only acts on the recognizable pattern where that copied date is
     * exactly one monthly step after the latest recorded occurrence and the original
     * start date is in a different month/day. Future rows outside the corrected annual
     * due month become standalone transactions rather than being deleted.
     */
    private void repairLegacyMonthlyToYearlyTransitions(SQLiteDatabase database) {
        List<ContentValues> candidates=new ArrayList<>();
        try(Cursor c=database.rawQuery(
                "SELECT _id,start_date,anchor_date,next_due,schedule_start_date,end_date,active " +
                        "FROM recurring WHERE frequency='YEARLY'",
                null)) {
            while(c.moveToNext()) {
                ContentValues row=new ContentValues();
                row.put("_id",c.getLong(0));
                row.put("start_date",c.getString(1));
                row.put("anchor_date",c.getString(2));
                row.put("next_due",c.getString(3));
                row.put("schedule_start_date",c.getString(4));
                row.put("end_date",c.getString(5));
                row.put("active",c.getInt(6));
                candidates.add(row);
            }
        }

        int repaired=0;
        int cycleStartDay=budgetCycleStartDay(database);
        for(ContentValues row:candidates) {
            String startText=row.getAsString("start_date");
            String anchorText=row.getAsString("anchor_date");
            String nextText=row.getAsString("next_due");
            String scheduleStartText=row.getAsString("schedule_start_date");
            if(startText==null||anchorText==null||nextText==null||
                    !nextText.equals(anchorText)||!nextText.equals(scheduleStartText))continue;

            LocalDate originalStart,storedAnchor,storedNext;
            try {
                originalStart=LocalDate.parse(startText);
                storedAnchor=LocalDate.parse(anchorText);
                storedNext=LocalDate.parse(nextText);
            } catch(Exception invalid) {
                continue;
            }
            if(originalStart.getMonthValue()==storedAnchor.getMonthValue()&&
                    originalStart.getDayOfMonth()==storedAnchor.getDayOfMonth())continue;

            long id=row.getAsLong("_id");
            String latestRecorded=null;
            String dueExpression="COALESCE(NULLIF(recurring_due,''),date)";
            try(Cursor c=database.rawQuery(
                    "SELECT MAX("+dueExpression+") FROM transactions WHERE recurring_id=? AND "+
                            dueExpression+"<=?",
                    new String[]{String.valueOf(id),LocalDate.now().toString()})) {
                if(c.moveToFirst()&&!c.isNull(0))latestRecorded=c.getString(0);
            }
            if(latestRecorded==null||latestRecorded.trim().isEmpty())continue;

            LocalDate lastRecorded;
            try { lastRecorded=LocalDate.parse(latestRecorded); }
            catch(Exception invalid) { continue; }
            LocalDate oldMonthlyNext=RecurringDates.nextInBudgetCycle(
                    lastRecorded,"MONTHLY",originalStart,cycleStartDay);
            if(!storedNext.equals(oldMonthlyNext))continue;

            LocalDate correctedNext=originalStart;
            int advances=0;
            while(!correctedNext.isAfter(lastRecorded)) {
                if(++advances>MAX_RECURRENCE_ADVANCES_PER_RULE)
                    throw new IllegalStateException("Legacy annual schedule exceeds migration safety limit");
                LocalDate following=RecurringDates.next(correctedNext,"YEARLY",originalStart);
                if(!following.isAfter(correctedNext))
                    throw new IllegalStateException("Legacy annual schedule did not advance");
                correctedNext=following;
            }

            ContentValues update=new ContentValues();
            update.put("anchor_date",originalStart.toString());
            update.put("next_due",correctedNext.toString());
            update.put("schedule_start_date",correctedNext.toString());
            boolean reviewBeforeCatchUp=row.getAsInteger("active")==1&&
                    !correctedNext.isAfter(LocalDate.now());
            if(reviewBeforeCatchUp) {
                update.put("active",0);update.put("pause_reason","REVIEW");
                addPendingRecurringReview(database,id,correctedNext,0);
                putSetting(database,"runtime_recurring_repair_review_pending","1");
            }
            String endText=row.getAsString("end_date");
            if(row.getAsInteger("active")==1&&endText!=null&&!endText.trim().isEmpty()&&
                    correctedNext.isAfter(LocalDate.parse(endText)))
                update.put("active",0);
            database.update("recurring",update,"_id=?",new String[]{String.valueOf(id)});
            reconcileFutureTransactionsForNewFrequency(database,id,correctedNext,"YEARLY",originalStart);
            repaired++;
            Log.i("BudgetDb","Repaired legacy monthly-to-yearly schedule for recurring rule "+id);
        }
        if(repaired>0)Log.i("BudgetDb","Repaired "+repaired+" legacy annual recurring schedule(s)");
    }

    /**
     * Version 2.8.18 could persist a future date as the data baseline when the
     * first transaction was entered with a future date. Users cannot deliberately
     * select a future baseline, so normalize this legacy value during upgrade/restore.
     */
    private void repairFutureDataStartDate(SQLiteDatabase database) {
        // onUpgrade runs while SQLiteOpenHelper is initializing. Do not call
        // getSetting() here because it calls getReadableDatabase() recursively.
        String saved="";
        try(Cursor c=database.rawQuery(
                "SELECT value FROM settings WHERE key=?",
                new String[]{"data_start_date"})) {
            if(c.moveToFirst())saved=c.getString(0);
        }
        if(saved==null||saved.trim().isEmpty())return;
        try {
            LocalDate baseline=LocalDate.parse(saved);
            LocalDate today=LocalDate.now();
            if(baseline.isAfter(today)) {
                putSetting(database,"data_start_date",today.toString());
                Log.w("BudgetDb","Clamped legacy future data_start_date to today");
            }
        } catch(Exception invalid) {
            Log.w("BudgetDb","Ignored invalid data_start_date while repairing legacy baseline",invalid);
        }
    }

    private boolean hasColumn(SQLiteDatabase database,String table,String column) {
        try(Cursor c=database.rawQuery("PRAGMA table_info("+table+")",null)) {
            while(c.moveToNext())if(column.equals(c.getString(c.getColumnIndexOrThrow("name"))))return true;
        }
        return false;
    }

    private void migrateLegacyAutomaticPauseReasons(SQLiteDatabase database) {
        // Older review entries used either the category name or the instruction
        // note as their label. Preserve both shapes, but only migrate a unique match.
        if(!hasColumn(database,"recurring","active")||
                !hasColumn(database,"recurring","category_name")||
                !hasColumn(database,"recurring","amount")||
                !hasColumn(database,"recurring","next_due")||
                !hasColumn(database,"recurring","note")||
                !hasColumn(database,"recurring","frequency")||
                !hasColumn(database,"recurring","start_date")||
                !hasColumn(database,"recurring","anchor_date")||
                !hasColumn(database,"recurring","schedule_start_date")||
                !hasColumn(database,"recurring","pause_reason"))return;
        try(Cursor settingsTable=database.rawQuery(
                "SELECT 1 FROM sqlite_master WHERE type='table' AND name='settings'",null)) {
            if(!settingsTable.moveToFirst())return;
        }
        String details="";
        try(Cursor c=database.rawQuery("SELECT value FROM settings WHERE key='runtime_recurring_repair_review_details'",null)) {
            if(c.moveToFirst())details=c.getString(0);
        }
        String repairPending="0";
        try(Cursor c=database.rawQuery("SELECT value FROM settings WHERE key='runtime_recurring_repair_review_pending'",null)) {
            if(c.moveToFirst())repairPending=c.getString(0);
        }
        boolean legacyMigrationReviewPending="1".equals(repairPending);
        boolean hasReviewDetails=details!=null&&!details.trim().isEmpty();
        if(!hasReviewDetails&&!legacyMigrationReviewPending)return;
        List<ContentValues> rows=new ArrayList<>();
        try(Cursor c=database.rawQuery(
                "SELECT _id,category_name,amount,next_due,COALESCE(note,''),frequency,start_date,anchor_date,schedule_start_date " +
                        "FROM recurring WHERE active=0 AND pause_reason='USER'",null)) {
            while(c.moveToNext()) {
                ContentValues row=new ContentValues();row.put("_id",c.getLong(0));
                row.put("category_name",c.getString(1));row.put("amount",c.getLong(2));
                row.put("next_due",c.getString(3));row.put("note",c.getString(4));
                row.put("frequency",c.getString(5));row.put("start_date",c.getString(6));
                row.put("anchor_date",c.getString(7));row.put("schedule_start_date",c.getString(8));
                rows.add(row);
            }
        }
        for(ContentValues row:rows) {
            String category=row.getAsString("category_name"),note=row.getAsString("note"),due=row.getAsString("next_due");
            String amount=String.format(java.util.Locale.US,"%.2f",row.getAsLong("amount")/100.0);
            String categoryLabel=category==null?"הוראה מחזורית":category;
            String noteLabel=note==null||note.trim().isEmpty()?categoryLabel:note.trim();
            boolean categoryDetail=details.contains(categoryLabel+" — "+amount+" ₪ — מועד "+due);
            boolean noteDetail=details.contains(noteLabel+" — "+amount+" ₪ — מועד לבדיקה: "+due);
            boolean matched=categoryDetail||noteDetail;

            // One older migration paused an overdue annual/bimonthly slot without
            // writing a detail line. Its exact signature is a moved anchor after the
            // original start, next_due == schedule_start_date == anchor_date, plus a
            // prior recorded occurrence and an empty corrected slot.
            if(!matched&&!hasReviewDetails&&legacyMigrationReviewPending)
                matched=isUnambiguousLegacyFrequencyPause(database,row);

            if(!matched)continue;
            int same=0;
            for(ContentValues candidate:rows) {
                String candidateCategory=candidate.getAsString("category_name");
                String candidateNote=candidate.getAsString("note");
                String candidateDue=candidate.getAsString("next_due");
                String candidateAmount=String.format(java.util.Locale.US,"%.2f",candidate.getAsLong("amount")/100.0);
                String candidateCategoryLabel=candidateCategory==null?"הוראה מחזורית":candidateCategory;
                String candidateNoteLabel=candidateNote==null||candidateNote.trim().isEmpty()?candidateCategoryLabel:candidateNote.trim();
                boolean sameCategory=categoryDetail&&candidateCategoryLabel.equals(categoryLabel);
                boolean sameNote=noteDetail&&candidateNoteLabel.equals(noteLabel);
                boolean sameLegacy=!categoryDetail&&!noteDetail&&
                        candidate.getAsString("frequency").equals(row.getAsString("frequency"))&&
                        sameText(candidate.getAsString("start_date"),row.getAsString("start_date"))&&
                        sameText(candidate.getAsString("anchor_date"),row.getAsString("anchor_date"))&&
                        sameText(candidate.getAsString("schedule_start_date"),row.getAsString("schedule_start_date"));
                if((sameCategory||sameNote||sameLegacy)&&candidateAmount.equals(amount)&&due.equals(candidateDue))same++;
            }
            if(same!=1)continue;
            long id=row.getAsLong("_id");
            ContentValues update=new ContentValues();update.put("pause_reason","REVIEW");
            database.update("recurring",update,"_id=?",new String[]{String.valueOf(id)});
            addPendingRecurringReview(database,id,LocalDate.parse(due),1);
        }
    }

    /**
     * Drops migrated review markers when the due slot is already represented by a
     * recurring transaction. This repairs the 2.8.27 linked-payment upgrade case:
     * the old version could leave a review marker for a payment that was already
     * linked, making both available actions reject the same slot.
     */
    private void repairLinkedPendingReviews(SQLiteDatabase database) {
        List<ContentValues> stale=new ArrayList<>();
        // candidate_count=0 is a legacy/migration marker with no manual candidate.
        // Positive counts are real manual-match decisions; under the non-blocking
        // flow the planned charge may already exist, but the user must still decide
        // whether to link that manual payment or keep both transactions.
        try(Cursor c=database.rawQuery(
                "SELECT p.recurring_id,p.due_date,r.frequency,r.anchor_date,r.next_due,"+
                        "COALESCE(r.end_date,''),r.pause_reason "+
                        "FROM recurring_pending_reviews p JOIN recurring r ON r._id=p.recurring_id "+
                        "WHERE p.candidate_count=0 ORDER BY p.due_date,p.recurring_id",null)) {
            while(c.moveToNext()) {
                long id=c.getLong(0);
                LocalDate due;
                try { due=LocalDate.parse(c.getString(1)); }
                catch(Exception invalid) { continue; }
                if(hasRecurringChargeInPeriod(database,id,due,c.getString(2),-1)) {
                    ContentValues row=new ContentValues();
                    row.put("id",id);row.put("due",due.toString());row.put("frequency",c.getString(2));
                    row.put("anchor",c.getString(3));row.put("next",c.getString(4));
                    row.put("end",c.getString(5));row.put("pause_reason",c.getString(6));
                    stale.add(row);
                }
            }
        }
        for(ContentValues row:stale) {
            long id=row.getAsLong("id");String dueText=row.getAsString("due");
            database.delete("recurring_pending_reviews",
                    "recurring_id=? AND due_date=? AND candidate_count=0",
                    new String[]{String.valueOf(id),dueText});
            boolean anotherPending=false;
            try(Cursor remaining=database.rawQuery(
                    "SELECT 1 FROM recurring_pending_reviews WHERE recurring_id=? LIMIT 1",
                    new String[]{String.valueOf(id)})) { anotherPending=remaining.moveToFirst(); }
            String resolvedPause=row.getAsString("pause_reason");
            // Restore-review markers require an explicit user decision. Only an ordinary
            // REVIEW may be resumed automatically after its already-linked occurrence
            // has been reconciled.
            if(!"REVIEW".equals(resolvedPause)||anotherPending)continue;
            LocalDate due=LocalDate.parse(dueText),next=LocalDate.parse(row.getAsString("next"));
            LocalDate anchor=parseAnchor(row.getAsString("anchor"),row.getAsString("next"));
            if(!next.isAfter(due))next=nextDate(due,row.getAsString("frequency"),anchor);
            String endText=row.getAsString("end");
            LocalDate end=endText==null||endText.trim().isEmpty()?null:LocalDate.parse(endText);
            // The linked occurrence is resolved, but later missed slots may still
            // need review. Do not resume into automatic catch-up during an upgrade.
            next=queueOverdueRecurringReviews(database,id,row.getAsString("frequency"),
                    anchor,next,end);
            boolean pending=hasPendingRecurringReviewForRule(database,id);
            boolean ended=end!=null&&next.isAfter(end);
            ContentValues resume=new ContentValues();
            resume.put("active",pending||ended?0:1);
            resume.put("pause_reason",pending?"REVIEW":(ended?"ENDED":"NONE"));
            resume.put("next_due",next.toString());
            database.update("recurring",resume,"_id=?",new String[]{String.valueOf(id)});
        }
    }

    private boolean isUnambiguousLegacyFrequencyPause(SQLiteDatabase database,ContentValues row) {
        String frequency=row.getAsString("frequency");
        if(!"YEARLY".equals(frequency)&&!"BIMONTHLY".equals(frequency))return false;
        String startText=row.getAsString("start_date"),anchorText=row.getAsString("anchor_date");
        String nextText=row.getAsString("next_due"),scheduleText=row.getAsString("schedule_start_date");
        if(startText==null||anchorText==null||nextText==null||scheduleText==null||
                !nextText.equals(anchorText)||!nextText.equals(scheduleText))return false;
        try {
            LocalDate start=LocalDate.parse(startText),anchor=LocalDate.parse(anchorText),due=LocalDate.parse(nextText);
            if(!anchor.isAfter(start)||due.isAfter(LocalDate.now()))return false;
            String expression="COALESCE(NULLIF(recurring_due,''),date)";
            try(Cursor prior=database.rawQuery(
                    "SELECT 1 FROM transactions WHERE recurring_id=? AND "+expression+"<? AND "+expression+"<=? LIMIT 1",
                    new String[]{String.valueOf(row.getAsLong("_id")),anchor.toString(),LocalDate.now().toString()})) {
                if(!prior.moveToFirst())return false;
            }
            try(Cursor occupied=database.rawQuery(
                    "SELECT 1 FROM transactions WHERE recurring_id=? AND "+expression+"=? LIMIT 1",
                    new String[]{String.valueOf(row.getAsLong("_id")),anchor.toString()})) {
                return !occupied.moveToFirst();
            }
        } catch(Exception invalid) { return false; }
    }

    private void ensureSeed(SQLiteDatabase db, String name, String icon, String type) {
        try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM categories WHERE name=? AND type=?", new String[]{name, type})) {
            if (c.moveToFirst() && c.getInt(0) == 0) addSeed(db, name, icon, type);
        }
    }

    public String getSetting(String key, String fallback) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT value FROM settings WHERE key=?", new String[]{key})) {
            return c.moveToFirst() ? c.getString(0) : fallback;
        }
    }

    public void setSetting(String key, String value) { putSetting(getWritableDatabase(), key, value); }

    /**
     * Repairs the narrow 2.8.32 restore signature: an outstanding due-date decision
     * equal to next_due on an inactive USER-paused rule, without a linked occurrence.
     */
    private void repairLegacyRestoredPausedReviews(SQLiteDatabase database) {
        List<ContentValues> candidates=new ArrayList<>();
        try(Cursor c=database.rawQuery(
                "SELECT p.recurring_id,p.due_date,r.frequency FROM recurring_pending_reviews p "+
                        "JOIN recurring r ON r._id=p.recurring_id "+
                        "WHERE p.candidate_count>=0 AND r.active=0 AND r.pause_reason IN ('USER','RESTORE_REVIEW') "+
                        "AND p.due_date=r.next_due AND p.due_date<=? "+
                        "AND (r.end_date IS NULL OR TRIM(r.end_date)='' OR p.due_date<=r.end_date)",
                new String[]{LocalDate.now().toString()})) {
            while(c.moveToNext()) {
                ContentValues row=new ContentValues();
                row.put("recurring_id",c.getLong(0));row.put("due_date",c.getString(1));
                row.put("frequency",c.getString(2));candidates.add(row);
            }
        }
        for(ContentValues row:candidates) {
            long id=row.getAsLong("recurring_id");
            LocalDate due=LocalDate.parse(row.getAsString("due_date"));
            if(hasRecurringChargeInPeriod(database,id,due,row.getAsString("frequency"),-1))continue;
            ContentValues pending=new ContentValues();pending.put("candidate_count",-1);
            database.update("recurring_pending_reviews",pending,
                    "recurring_id=? AND due_date=? AND candidate_count>=0",
                    new String[]{String.valueOf(id),due.toString()});
            ContentValues rule=new ContentValues();rule.put("active",0);rule.put("pause_reason","RESTORE_REVIEW");
            database.update("recurring",rule,"_id=? AND active=0 AND pause_reason IN ('USER','RESTORE_REVIEW')",
                    new String[]{String.valueOf(id)});
        }
    }

    private boolean hasRestoreReviewMarker(SQLiteDatabase database,long recurringId) {
        try(Cursor c=database.rawQuery(
                "SELECT 1 FROM recurring_pending_reviews WHERE recurring_id=? AND candidate_count<0 LIMIT 1",
                new String[]{String.valueOf(recurringId)})) {
            return c.moveToFirst();
        }
    }

    /**
     * Recover unprocessed installments from expired rules. A restore-review marker
     * stays a single decision for the full catch-up preview; otherwise every missing
     * due date is queued for explicit review. No transactions are created here.
     */
    private void repairRestoredEndedRecurringRules(SQLiteDatabase database) {
        List<ContentValues> rows=new ArrayList<>();
        try(Cursor c=database.rawQuery(
                "SELECT _id,frequency,next_due,anchor_date,end_date,active,pause_reason "+
                        "FROM recurring WHERE end_date IS NOT NULL AND TRIM(end_date)<>'' AND end_date<=? "+
                        "AND NOT (end_date=? AND next_due=?)",
                new String[]{LocalDate.now().toString(),LocalDate.now().toString(),LocalDate.now().toString()})) {
            while(c.moveToNext()) {
                ContentValues row=new ContentValues();
                row.put("id",c.getLong(0));row.put("frequency",c.getString(1));
                row.put("next_due",c.getString(2));row.put("anchor_date",c.getString(3));
                row.put("end_date",c.getString(4));row.put("active",c.getInt(5));
                row.put("pause_reason",c.getString(6));rows.add(row);
            }
        }
        for(ContentValues row:rows) {
            long id=row.getAsLong("id");
            String pause=row.getAsString("pause_reason");
            boolean pending=hasPendingRecurringReviewForRule(database,id);
            boolean recoverable=row.getAsInteger("active")==1||pending||
                    "ENDED".equals(pause)||"REVIEW".equals(pause)||"RESTORE_REVIEW".equals(pause);
            if(!recoverable)continue; // Do not reinterpret a deliberate USER pause.
            LocalDate due=LocalDate.parse(row.getAsString("next_due"));
            LocalDate end=LocalDate.parse(row.getAsString("end_date"));
            LocalDate anchor=parseAnchor(row.getAsString("anchor_date"),row.getAsString("next_due"));
            boolean restoreReview=hasRestoreReviewMarker(database,id);
            if(!due.isAfter(end)&&!restoreReview) {
                due=queueOverdueRecurringReviews(database,id,row.getAsString("frequency"),anchor,due,end);
            }
            pending=hasPendingRecurringReviewForRule(database,id);
            restoreReview=hasRestoreReviewMarker(database,id);
            ContentValues update=new ContentValues();
            update.put("active",0);
            update.put("pause_reason",pending?(restoreReview?"RESTORE_REVIEW":"REVIEW"):"ENDED");
            update.put("next_due",due.toString());
            database.update("recurring",update,"_id=?",new String[]{String.valueOf(id)});
        }
    }

    private boolean hasInactiveOverdueUserPausedRules(SQLiteDatabase database) {
        try(Cursor c=database.rawQuery(
                "SELECT 1 FROM recurring r WHERE r.active=0 AND r.pause_reason='USER' "+
                        "AND r.next_due<=? AND (r.end_date IS NULL OR TRIM(r.end_date)='' OR r.next_due<=r.end_date) "+
                        "AND NOT EXISTS (SELECT 1 FROM recurring_pending_reviews p WHERE p.recurring_id=r._id) LIMIT 1",
                new String[]{LocalDate.now().toString()})) {
            return c.moveToFirst();
        }
    }

    private void refreshInactiveOverdueRecurringReviewNotice(SQLiteDatabase database) {
        putSetting(database,"runtime_inactive_overdue_review_pending",
                hasInactiveOverdueUserPausedRules(database)?"1":"0");
    }

    private LocalDate earliestRestoreReviewDue(SQLiteDatabase database,long recurringId,LocalDate fallback) {
        try(Cursor c=database.rawQuery(
                "SELECT MIN(due_date) FROM recurring_pending_reviews WHERE recurring_id=? AND candidate_count<0",
                new String[]{String.valueOf(recurringId)})) {
            if(c.moveToFirst()&&!c.isNull(0)) {
                try {
                    LocalDate marker=LocalDate.parse(c.getString(0));
                    if(marker.isBefore(fallback))return marker;
                } catch(Exception ignored) { }
            }
        }
        return fallback;
    }

    /**
     * The first transaction ever entered defines the beginning of this user's data.
     * Persist it so edits/deletions and future recurring processing cannot move the baseline.
     */
    public String dataStartDate() {
        String saved=getSetting("data_start_date","");
        if(saved!=null&&!saved.trim().isEmpty()){try{return LocalDate.parse(saved).toString();}catch(Exception ignored){}}
        String first=null;
        try(Cursor c=getReadableDatabase().rawQuery("SELECT date FROM transactions ORDER BY _id ASC LIMIT 1",null)){if(c.moveToFirst())first=c.getString(0);}
        if(first!=null&&!first.trim().isEmpty()){try{String exact=LocalDate.parse(first).toString();setSetting("data_start_date",exact);return exact;}catch(Exception ignored){}}
        return LocalDate.now().toString();
    }

    /** Changes the reporting baseline without deleting or modifying stored transactions. */
    public void setDataStartDate(String isoDate) {
        LocalDate selected;
        try { selected=LocalDate.parse(isoDate); }
        catch(Exception e) { throw new IllegalArgumentException("תאריך תחילת הנתונים אינו תקין",e); }
        if(selected.isAfter(LocalDate.now()))
            throw new IllegalArgumentException("תאריך תחילת הנתונים לא יכול להיות בעתיד");
        setSetting("data_start_date",selected.toString());
    }

    /** A future-dated first entry must not prevent recording transactions through today. */
    private String notAfterToday(String isoDate){String exact=LocalDate.parse(isoDate).toString();if(!exact.equals(getSetting("data_start_date","")))setSetting("data_start_date",exact);return exact;}

    private String clampToDataStart(String start) {
        String first=dataStartDate();
        return start==null || start.compareTo(first)<0 ? first : start;
    }

    public List<Category> categories(String type) {
        List<Category> out = new ArrayList<>();
        String sql = "ALL".equals(type) ? "SELECT * FROM categories ORDER BY type, name" : "SELECT * FROM categories WHERE type=? ORDER BY name";
        try (Cursor c = "ALL".equals(type) ? getReadableDatabase().rawQuery(sql, null) : getReadableDatabase().rawQuery(sql, new String[]{type})) {
            while (c.moveToNext()) out.add(new Category(c.getLong(c.getColumnIndexOrThrow("_id")), c.getString(c.getColumnIndexOrThrow("name")), resolveCategoryIcon(getReadableDatabase(),c.getString(c.getColumnIndexOrThrow("icon"))), c.getString(c.getColumnIndexOrThrow("type")), c.getLong(c.getColumnIndexOrThrow("monthly_budget")), c.getLong(c.getColumnIndexOrThrow("weekly_budget")), c.getLong(c.getColumnIndexOrThrow("yearly_budget"))));
        }
        return out;
    }

    public long addCategory(String name, String icon, String type, long monthly, long weekly, long yearly) {
        requireValidBudget(monthly);requireValidBudget(weekly);requireValidBudget(yearly);
        SQLiteDatabase database=getWritableDatabase();
        database.beginTransaction();
        try {
            ensureCategoryNameAvailable(database,name,type,-1);
            ContentValues v = new ContentValues();
            v.put("name", name.trim()); v.put("icon", storeCategoryIcon(database,icon)); v.put("type", type);
            v.put("monthly_budget", monthly); v.put("weekly_budget", weekly); v.put("yearly_budget", yearly);
            long id=database.insertOrThrow("categories", null, v);
            database.setTransactionSuccessful();
            return id;
        } finally {
            database.endTransaction();
        }
    }

    private void ensureCategoryNameAvailable(SQLiteDatabase database,String name,String type,long excludedId) {
        String normalized=name==null?"":name.trim();
        if(normalized.isEmpty())throw new IllegalArgumentException("נדרש שם קטגוריה");
        try(Cursor c=database.rawQuery(
                "SELECT 1 FROM categories WHERE type=? AND LOWER(TRIM(name))=LOWER(?) AND _id<>? LIMIT 1",
                new String[]{type,normalized,String.valueOf(excludedId)})) {
            if(c.moveToFirst())throw new IllegalArgumentException("כבר קיימת קטגוריה בשם הזה מאותו סוג");
        }
    }

    public long addCategory(String name, String icon, String type, long monthly, long yearly) {
        return addCategory(name, icon, type, monthly, 0, yearly);
    }

    public boolean categoryHasUsage(long id) {
        String value=String.valueOf(id);
        try(Cursor c=getReadableDatabase().rawQuery(
                "SELECT 1 FROM transactions WHERE category_id=? UNION ALL " +
                "SELECT 1 FROM recurring WHERE category_id=? LIMIT 1",
                new String[]{value,value})) {
            return c.moveToFirst();
        }
    }

    public void updateCategory(long id,String name,String icon,String type,long monthly,long weekly,long yearly){
        requireValidBudget(monthly);requireValidBudget(weekly);requireValidBudget(yearly);String normalized=name==null?"":name.trim();if(normalized.isEmpty())throw new IllegalArgumentException("נדרש שם קטגוריה");
        SQLiteDatabase database=getWritableDatabase();database.beginTransaction();
        try{String storedType=null;try(Cursor c=database.rawQuery("SELECT type FROM categories WHERE _id=?",new String[]{String.valueOf(id)})){if(c.moveToFirst())storedType=c.getString(0);}
            if(storedType!=null&&!storedType.equals(type)&&categoryHasUsage(id))throw new IllegalArgumentException("לא ניתן לשנות את סוג הקטגוריה לאחר ששויכו אליה תנועות או הוראות. יש ליצור קטגוריה חדשה.");
            ensureCategoryNameAvailable(database,normalized,type,id);String storedIcon=storeCategoryIcon(database,icon);ContentValues v=new ContentValues();v.put("name",normalized);v.put("icon",storedIcon);v.put("type",type);v.put("monthly_budget",monthly);v.put("weekly_budget",weekly);v.put("yearly_budget",yearly);String[] args={String.valueOf(id)};database.update("categories",v,"_id=?",args);
            ContentValues labels=new ContentValues();labels.put("category_name",normalized);labels.put("category_icon",storedIcon);database.update("transactions",labels,"category_id=?",args);database.update("recurring",labels,"category_id=?",args);pruneUnusedCategoryImages(database);database.setTransactionSuccessful();
        }finally{database.endTransaction();}
    }

    public void updateCategory(long id, String name, String icon, String type, long monthly, long yearly) {
        updateCategory(id, name, icon, type, monthly, 0, yearly);
    }

    public boolean categoryHasRecurringUsage(long id) {
        try(Cursor c=getReadableDatabase().rawQuery(
                "SELECT 1 FROM recurring WHERE category_id=? LIMIT 1",
                new String[]{String.valueOf(id)})) {
            return c.moveToFirst();
        }
    }

    public void deleteCategory(long id) {
        SQLiteDatabase database=getWritableDatabase();
        database.beginTransaction();
        try {
            if(categoryHasRecurringUsage(id))
                throw new IllegalStateException(
                        "לא ניתן למחוק קטגוריה שמשמשת הוראה מחזורית פעילה או מושהית. יש לשנות או למחוק תחילה את ההוראה.");
            database.delete("categories","_id=?",new String[]{String.valueOf(id)});
            pruneUnusedCategoryImages(database);
            database.setTransactionSuccessful();
        } finally {
            database.endTransaction();
        }
    }

    public long addTransaction(String type, long amount, Category category, String note, String date, String payment) {
        return addTransaction(type, amount, category.id, category.name, category.icon, note, date, payment, 0, null);
    }

    public long addTransactionWithRecurring(String type, long amount, Category category, String note,
                                            String date, String payment, String frequency, String endDate,
                                            String endMode, int durationMonths) {
        return addTransactionWithRecurring(type,amount,category,note,date,payment,frequency,
                endDate,endMode,durationMonths,0);
    }

    /**
     * Creates a recurring rule and either creates its first occurrence or links an
     * already-entered manual transaction as that first occurrence. Linking is atomic
     * and never creates a second row for the same payment.
     */
    public long addTransactionWithRecurring(String type, long amount, Category category, String note,
                                            String date, String payment, String frequency, String endDate,
                                            String endMode, int durationMonths,long existingManualTransactionId) {
        return addTransactionWithRecurring(type,amount,category,note,date,payment,frequency,
                endDate,endMode,durationMonths,existingManualTransactionId,false);
    }

    public long addTransactionWithRecurring(String type, long amount, Category category, String note,
                                            String date, String payment, String frequency, String endDate,
                                            String endMode, int durationMonths,long existingManualTransactionId,
                                            boolean skipOverdueOccurrences) {
        SQLiteDatabase database = getWritableDatabase();
        database.beginTransaction();
        try {
            if(category==null)throw new IllegalArgumentException("יש לבחור קטגוריה");
            requireValidAmount(amount);
            LocalDate firstDate = LocalDate.parse(date);
            String normalizedEndMode = normalizeEndMode(endMode, endDate, durationMonths);
            validateRecurringEndDate(firstDate,endDate,normalizedEndMode,durationMonths);
            String resolvedEnd=resolvedEndDate(firstDate,endDate,normalizedEndMode,durationMonths);
            LocalDate endLimit=resolvedEnd==null||resolvedEnd.trim().isEmpty()
                    ?null:LocalDate.parse(resolvedEnd);
            LocalDate nextDue = nextDate(firstDate, frequency, firstDate);
            if(skipOverdueOccurrences) {
                int advances=0;
                while(!nextDue.isAfter(LocalDate.now())&&
                        (endLimit==null||!nextDue.isAfter(endLimit))) {
                    if(++advances>MAX_RECURRENCE_ADVANCES_PER_RULE)
                        throw new IllegalStateException("לוח החיובים חרג ממגבלת הבטיחות בזמן דילוג על מועדים שהוחמצו.");
                    LocalDate following=nextDate(nextDue,frequency,firstDate);
                    if(!following.isAfter(nextDue))
                        throw new IllegalStateException("לוח החיובים אינו מתקדם.");
                    nextDue=following;
                }
            }
            boolean endedBeforeNext=endLimit!=null&&nextDue.isAfter(endLimit);
            ContentValues rule = new ContentValues();
            rule.put("type", type);
            rule.put("amount", amount);
            rule.put("category_id", category.id);
            rule.put("category_name", category.name);
            rule.put("category_icon", storeCategoryIcon(database,category.icon));
            rule.put("note", note);
            rule.put("payment", normalizeRecurringPayment(payment));
            rule.put("frequency", frequency);
            rule.put("next_due", nextDue.toString());
            rule.put("anchor_date", firstDate.toString());
            rule.put("start_date", firstDate.toString());
            rule.put("schedule_start_date",firstDate.toString());
            rule.put("end_date", resolvedEnd);
            rule.put("end_mode", normalizedEndMode);
            rule.put("duration_months", normalizedEndMode.equals("DURATION") ? durationMonths : 0);
            rule.put("active", endedBeforeNext?0:1);
            rule.put("pause_reason",endedBeforeNext?"ENDED":"NONE");
            long ruleId = database.insertOrThrow("recurring", null, rule);
            long transactionId;
            if(existingManualTransactionId>0) {
                boolean matchingManualFound=false;
                for(ContentValues match:findExactManualTransactionsForDue(database,type,amount,
                        category.id,category.name,firstDate,frequency,firstDate,note,payment)) {
                    if(match.getAsLong("_id")==existingManualTransactionId) {
                        matchingManualFound=true;
                        break;
                    }
                }
                if(!matchingManualFound)
                    throw new IllegalStateException(
                            "התנועה הידנית שנבחרה כבר אינה מתאימה למועד הראשון. לא בוצעו שינויים.");
                ContentValues linked=new ContentValues();
                linked.put("recurring_id",ruleId);
                linked.put("recurring_due",firstDate.toString());
                int changed=database.update("transactions",linked,
                        "_id=? AND recurring_id=0",
                        new String[]{String.valueOf(existingManualTransactionId)});
                if(changed!=1)
                    throw new IllegalStateException(
                            "התנועה הידנית כבר שויכה או השתנתה. לא נוצרה תנועה נוספת.");
                transactionId=existingManualTransactionId;
            } else {
                transactionId = addTransaction(type, amount, category.id, category.name, category.icon,
                        note, date, payment, ruleId, date);
                if (transactionId <= 0) throw new IllegalStateException("לא ניתן לשמור את התנועה");
            }
            database.setTransactionSuccessful();
            return transactionId;
        } finally {
            database.endTransaction();
        }
    }

    public long updateTransactionWithRecurring(long id, String type, long amount, Category category,
                                               String note, String date, String payment,
                                               String frequency, String endDate,
                                               String endMode, int durationMonths) {
        return updateTransactionWithRecurring(id,type,amount,category,note,date,payment,
                frequency,endDate,endMode,durationMonths,false);
    }

    /**
     * Converts a normal transaction into a recurring instruction. When requested,
     * matching manually-entered occurrences are linked to the new rule so recurring
     * processing does not create duplicate rows for those same periods.
     */
    public long updateTransactionWithRecurring(long id, String type, long amount, Category category,
                                               String note, String date, String payment,
                                               String frequency, String endDate,
                                               String endMode, int durationMonths,
                                               boolean linkMatchingManualTransactions) {
        Set<Long> selectedIds=new HashSet<>();
        if(linkMatchingManualTransactions) {
            LocalDate anchor=LocalDate.parse(date);
            LocalDate firstNextDue=nextDate(anchor,frequency,anchor);
            Set<String> selectedDueDates=new HashSet<>();
            for(ContentValues row:findMatchingManualOccurrences(getReadableDatabase(),id,type,amount,
                    category.id,anchor,firstNextDue,frequency,note,endDate))
                if(row.getAsLong("amount")==amount&&
                        selectedDueDates.add(row.getAsString("matched_due")))
                    selectedIds.add(row.getAsLong("_id"));
        }
        return updateTransactionWithRecurring(id,type,amount,category,note,date,payment,frequency,
                endDate,endMode,durationMonths,selectedIds);
    }

    /** Converts a transaction and links only the manual occurrences explicitly selected by the user. */
    public long updateTransactionWithRecurring(long id, String type, long amount, Category category,
                                               String note, String date, String payment,
                                               String frequency, String endDate,
                                               String endMode, int durationMonths,
                                               Set<Long> selectedManualTransactionIds) {
        SQLiteDatabase database = getWritableDatabase();
        database.beginTransaction();
        try {
            if(category==null)throw new IllegalArgumentException("יש לבחור קטגוריה");
            requireValidAmount(amount);
            try(Cursor existing=database.rawQuery(
                    "SELECT 1 FROM transactions WHERE _id=? AND recurring_id=0",
                    new String[]{String.valueOf(id)})) {
                if(!existing.moveToFirst())
                    throw new IllegalArgumentException("לא נמצאה תנועה רגילה שניתן להפוך להוראה מחזורית");
            }
            LocalDate anchorDate = LocalDate.parse(date);
            LocalDate nextDue = nextDate(anchorDate, frequency, anchorDate);
            ContentValues rule = new ContentValues();
            rule.put("type", type);
            rule.put("amount", amount);
            rule.put("category_id", category.id);
            rule.put("category_name", category.name);
            rule.put("category_icon", storeCategoryIcon(database,category.icon));
            rule.put("note", note);
            rule.put("payment", normalizeRecurringPayment(payment));
            rule.put("frequency", frequency);
            rule.put("next_due", nextDue.toString());
            rule.put("anchor_date", anchorDate.toString());
            rule.put("start_date", anchorDate.toString());
            rule.put("schedule_start_date",anchorDate.toString());
            String normalizedEndMode = normalizeEndMode(endMode, endDate, durationMonths);
            validateRecurringEndDate(anchorDate,endDate,normalizedEndMode,durationMonths);
            rule.put("end_date", resolvedEndDate(anchorDate, endDate, normalizedEndMode, durationMonths));
            rule.put("end_mode", normalizedEndMode);
            rule.put("duration_months", normalizedEndMode.equals("DURATION") ? durationMonths : 0);
            rule.put("active", 1);rule.put("pause_reason","NONE");
            long ruleId = database.insertOrThrow("recurring", null, rule);
            ContentValues transaction = new ContentValues();
            transaction.put("type", type);
            transaction.put("amount", amount);
            transaction.put("category_id", category.id);
            transaction.put("category_name", category.name);
            transaction.put("category_icon", storeCategoryIcon(database,category.icon));
            transaction.put("note", note);
            transaction.put("date", date);
            transaction.put("payment", payment);
            transaction.put("recurring_id", ruleId);
            transaction.put("recurring_due", date);
            int changed=database.update("transactions",transaction,
                    "_id=? AND recurring_id=0",new String[]{String.valueOf(id)});
            if(changed!=1)
                throw new IllegalArgumentException("התנועה השתנתה או כבר שויכה להוראה מחזורית");
            Set<Long> selectedIds=selectedManualTransactionIds==null
                    ?java.util.Collections.emptySet():selectedManualTransactionIds;
            linkMatchingManualOccurrences(database,ruleId,id,type,amount,category.id,
                    anchorDate,nextDue,frequency,note,endDate,selectedIds);
            database.setTransactionSuccessful();
            return ruleId;
        } finally {
            database.endTransaction();
        }
    }

    /** Counts matching manual transactions without modifying any data. */
    public int previewMatchingManualOccurrences(long firstTransactionId,String type,long amount,long categoryId,String firstDate,String frequency){return previewMatchingManualOccurrences(firstTransactionId,type,amount,categoryId,firstDate,frequency,null,null);}
    public int previewMatchingManualOccurrences(long firstTransactionId,String type,long amount,long categoryId,String firstDate,String frequency,String note,String endDate){
        Set<String> matchingDueDates=new HashSet<>();
        for(ManualOccurrenceMatch match:previewMatchingManualOccurrenceDetails(firstTransactionId,
                type,amount,categoryId,firstDate,frequency,note,endDate))
            if(match.amount==amount)matchingDueDates.add(match.matchedDue);
        return matchingDueDates.size();
    }

    /** Returns the exact candidate rows so the user can select each one before linking. */
    public List<ManualOccurrenceMatch> previewMatchingManualOccurrenceDetails(long firstTransactionId,
            String type,long amount,long categoryId,String firstDate,String frequency,String note,String endDate) {
        if(firstTransactionId<=0||categoryId<=0||amount<=0)
            throw new IllegalArgumentException("נתוני התנועה אינם תקינים");
        LocalDate anchor=LocalDate.parse(firstDate),next=nextDate(anchor,frequency,anchor);
        List<ManualOccurrenceMatch> out=new ArrayList<>();
        for(ContentValues row:findMatchingManualOccurrences(getReadableDatabase(),firstTransactionId,
                type,amount,categoryId,anchor,next,frequency,note,endDate)) {
            out.add(new ManualOccurrenceMatch(row.getAsLong("_id"),row.getAsString("date"),
                    row.getAsLong("amount"),row.getAsString("note"),row.getAsString("matched_due")));
        }
        return out;
    }

    /**
     * Finds manual transactions that could serve as the first occurrence of a new rule.
     * Unlike conversion of an existing transaction, the current form has not inserted
     * a seed row yet, so the first due period itself is included in the search.
     */
    public List<ManualOccurrenceMatch> previewManualTransactionsForNewRecurring(
            String type,long amount,Category category,String firstDate,String frequency) {
        return previewManualTransactionsForNewRecurring(type,amount,category,firstDate,frequency,"","");
    }

    public List<ManualOccurrenceMatch> previewManualTransactionsForNewRecurring(
            String type,long amount,Category category,String firstDate,String frequency,
            String expectedNote,String expectedPayment) {
        if(category==null||amount<=0)
            throw new IllegalArgumentException("נתוני ההוראה אינם תקינים");
        LocalDate due=LocalDate.parse(firstDate);
        List<ManualOccurrenceMatch> out=new ArrayList<>();
        for(ContentValues row:findExactManualTransactionsForDue(getReadableDatabase(),type,amount,
                category.id,category.name,due,frequency,due,expectedNote,expectedPayment)) {
            out.add(new ManualOccurrenceMatch(row.getAsLong("_id"),row.getAsString("date"),
                    row.getAsLong("amount"),row.getAsString("note"),due.toString()));
        }
        return out;
    }

    private int linkMatchingManualOccurrences(SQLiteDatabase database,long recurringId,
            long firstTransactionId,String type,long amount,long categoryId,LocalDate firstDate,
            LocalDate firstNextDue,String frequency,String note,String endDate,Set<Long> selectedIds) {
        List<ContentValues> matches=findMatchingManualOccurrences(database,firstTransactionId,type,
                amount,categoryId,firstDate,firstNextDue,frequency,note,endDate);
        Set<Long> found=new HashSet<>();Set<String> selectedDueDates=new HashSet<>();int linked=0;
        for(ContentValues row:matches) {
            long transactionId=row.getAsLong("_id");found.add(transactionId);
            if(!selectedIds.contains(transactionId))continue;
            String dueDate=row.getAsString("matched_due");
            if(!selectedDueDates.add(dueDate))
                throw new IllegalArgumentException("אפשר לשייך תנועה אחת בלבד לכל מועד חיוב. בטל את הסימון של התנועה הנוספת.");
            ContentValues values=new ContentValues();
            values.put("recurring_id",recurringId);
            values.put("recurring_due",row.getAsString("matched_due"));
            if(database.update("transactions",values,"_id=? AND recurring_id=0",
                    new String[]{String.valueOf(transactionId)})==1)linked++;
        }
        if(!found.containsAll(selectedIds))
            throw new IllegalStateException("אחת מהתנועות שנבחרו לשיוך השתנתה. בדוק את הרשימה ונסה שוב.");
        return linked;
    }

    /**
     * Shared matching logic for preview and linking. Each manual transaction can
     * occupy at most one due period; weekly and daily windows end on the scheduled date.
     */
    private List<ContentValues> findMatchingManualOccurrences(SQLiteDatabase database,
            long firstTransactionId,String type,long amount,long categoryId,LocalDate firstDate,
            LocalDate firstNextDue,String frequency,String note,String endDate) {
        List<ContentValues> candidates=new ArrayList<>();
        String sql="SELECT _id,date,amount,COALESCE(note,'') FROM transactions WHERE _id<>? AND recurring_id=0 AND type=? "+
                "AND category_id=? AND amount=? AND date>? ";
        List<String> args=new ArrayList<>();
        args.add(String.valueOf(firstTransactionId));args.add(type);
        args.add(String.valueOf(categoryId));args.add(String.valueOf(amount));args.add(firstDate.toString());
        // Only exact-amount transactions are offered for linking; different amounts
        // remain ordinary transactions and cannot be selected as recurring occurrences.
        sql+="ORDER BY date,_id LIMIT 10000";
        try(Cursor c=database.rawQuery(sql,args.toArray(new String[0]))) {
            while(c.moveToNext()) {
                ContentValues row=new ContentValues();
                row.put("_id",c.getLong(0));row.put("date",c.getString(1));
                row.put("amount",c.getLong(2));row.put("note",c.getString(3));
                candidates.add(row);
            }
        }
        LocalDate end=endDate==null||endDate.trim().isEmpty()?null:LocalDate.parse(endDate);
        List<ContentValues> matches=new ArrayList<>();
        LocalDate due=firstNextDue;
        LocalDate previousDue=firstDate;
        boolean intervalEndsAtDue="WEEKLY".equals(frequency)||"DAILY".equals(frequency);
        for(ContentValues row:candidates) {
            LocalDate posted=LocalDate.parse(row.getAsString("date"));
            for(int i=0;i<MAX_RECURRENCE_ADVANCES_PER_RULE;i++) {
                if(end!=null&&due.isAfter(end))break;
                if(intervalEndsAtDue) {
                    // The next scheduled date closes the interval: (previous due, due].
                    if(!posted.isAfter(previousDue))break;
                    if(posted.isAfter(due)) {
                        LocalDate next=nextDate(due,frequency,firstDate);
                        if(!next.isAfter(due))
                            throw new IllegalStateException("Recurring schedule did not advance while linking existing transactions");
                        previousDue=due;due=next;continue;
                    }
                } else {
                    LocalDate start=due.withDayOfMonth(1);
                    LocalDate finish=start.plusMonths(1);
                    if(posted.isBefore(start))break;
                    if(!posted.isBefore(finish)) {
                        LocalDate next=nextDate(due,frequency,firstDate);
                        if(!next.isAfter(due))
                            throw new IllegalStateException("Recurring schedule did not advance while linking existing transactions");
                        previousDue=due;due=next;continue;
                    }
                }
                ContentValues match=new ContentValues();
                match.put("_id",row.getAsLong("_id"));match.put("date",row.getAsString("date"));
                match.put("amount",row.getAsLong("amount"));match.put("note",row.getAsString("note"));
                match.put("matched_due",due.toString());
                matches.add(match);
                // Keep the current due slot available for every other candidate in
                // the same period. The caller displays all candidates and permits
                // at most one explicit selection for this due date.
                break;
            }
        }
        return matches;
    }

    private long addTransaction(String type, long amount, long categoryId, String categoryName, String categoryIcon, String note, String date, String payment, long recurringId, String recurringDue) {
        requireValidAmount(amount);
        SQLiteDatabase database=getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("type", type); v.put("amount", amount); v.put("category_id", categoryId);
        v.put("category_name", categoryName); v.put("category_icon", storeCategoryIcon(database,categoryIcon));
        v.put("note", note); v.put("date", date); v.put("payment", payment);
        v.put("recurring_id", recurringId); v.put("recurring_due", recurringDue);
        long inserted = database.insertWithOnConflict("transactions", null, v, SQLiteDatabase.CONFLICT_IGNORE);
        if (inserted > 0 && getSetting("data_start_date", "").trim().isEmpty()) {
            LocalDate first=LocalDate.parse(date);
            LocalDate today=LocalDate.now();
            setSetting("data_start_date",(first.isAfter(today)?today:first).toString());
        }
        return inserted;
    }

    public void updateTransaction(long id,String type,long amount,Category category,String note,String date,String payment) {
        if(category==null)throw new IllegalArgumentException("יש לבחור קטגוריה");
        requireValidAmount(amount);
        SQLiteDatabase database=getWritableDatabase();
        ContentValues values=new ContentValues();
        values.put("type",type);values.put("amount",amount);values.put("category_id",category.id);
        values.put("category_name",category.name);values.put("category_icon",storeCategoryIcon(database,category.icon));
        values.put("note",note);values.put("date",date);values.put("payment",payment);
        if(database.update("transactions",values,"_id=?",new String[]{String.valueOf(id)})!=1)
            throw new IllegalStateException("לא ניתן לעדכן את התנועה");
    }

    public void deleteTransaction(long id) {
        SQLiteDatabase database=getWritableDatabase();
        database.delete("transactions", "_id=?", new String[]{String.valueOf(id)});
        pruneUnusedCategoryImages(database);
    }

    /** Remove a recurring rule and every transaction occurrence it generated, atomically. */
    public void deleteRecurringAndTransactions(long recurringId){deleteRecurring(recurringId);}

    private static String escapeLikeLiteral(String value) {
        return value.replace("\\","\\\\").replace("%","\\%").replace("_","\\_");
    }

    public List<TransactionRecord> transactions(String query,String filter) {
        return transactions(query,filter,null,null);
    }

    public List<TransactionRecord> transactions(String query,String filter,String start,String end) {
        return transactions(query,filter,start,end,0,0);
    }

    /** Returns one ordered slice of the transaction list. A zero limit preserves the legacy unpaged query. */
    public List<TransactionRecord> transactions(String query,String filter,String start,String end,
                                                  int limit,int offset) {
        if(limit<0||offset<0)throw new IllegalArgumentException("limit and offset must not be negative");
        TransactionSelection selection=transactionSelection(query,filter,start,end);
        List<String> args=new ArrayList<>(selection.args);
        StringBuilder sql=new StringBuilder("SELECT * FROM transactions")
                .append(selection.whereSql).append(" ORDER BY date DESC, _id DESC");
        if(limit>0) {
            sql.append(" LIMIT ? OFFSET ?");
            args.add(String.valueOf(limit));
            args.add(String.valueOf(offset));
        } else if(offset>0) {
            sql.append(" LIMIT -1 OFFSET ?");
            args.add(String.valueOf(offset));
        }
        List<TransactionRecord> out=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery(sql.toString(),args.toArray(new String[0]))) {
            while(c.moveToNext())out.add(readTransaction(c));
        }
        return out;
    }

    /** Whole-result totals for the transaction screen; unlike the visible page, these include every match. */
    public TransactionListSummary transactionListSummary(String query,String filter,String start,String end) {
        TransactionSelection selection=transactionSelection(query,filter,start,end);
        String sql="SELECT COUNT(*), " +
                "COALESCE(SUM(CASE WHEN type='INCOME' THEN amount ELSE 0 END),0), " +
                "COALESCE(SUM(CASE WHEN type='EXPENSE' THEN amount ELSE 0 END),0) " +
                "FROM transactions"+selection.whereSql;
        try(Cursor c=getReadableDatabase().rawQuery(sql,selection.args.toArray(new String[0]))) {
            if(c.moveToFirst())return new TransactionListSummary(c.getLong(0),c.getLong(1),c.getLong(2));
        }
        return new TransactionListSummary(0,0,0);
    }

    private TransactionSelection transactionSelection(String query,String filter,String start,String end) {
        start=(start==null||start.trim().isEmpty())?dataStartDate():clampToDataStart(start);
        StringBuilder where=new StringBuilder(" WHERE 1=1");
        List<String> args=new ArrayList<>();
        if(!"ALL".equals(filter)){where.append(" AND type=?");args.add(filter);}
        if(query!=null&&!query.trim().isEmpty()) {
            TransactionSearchQuery parsed=TransactionSearchQuery.parse(query);
            String q="%"+escapeLikeLiteral(parsed.value)+"%";
            switch(parsed.mode) {
                case DATE_OR_AMOUNT:
                    where.append(" AND (date=? OR amount=? OR note LIKE ? ESCAPE '\\' OR category_name LIKE ? ESCAPE '\\' OR payment LIKE ? ESCAPE '\\')");
                    args.add(parsed.exactDate);args.add(String.valueOf(parsed.amountCents));
                    args.add(q);args.add(q);args.add(q);
                    break;
                case DATE:
                    where.append(" AND (date=? OR note LIKE ? ESCAPE '\\' OR category_name LIKE ? ESCAPE '\\' OR payment LIKE ? ESCAPE '\\')");
                    args.add(parsed.exactDate);args.add(q);args.add(q);args.add(q);
                    break;
                case AMOUNT:
                    where.append(" AND (amount=? OR note LIKE ? ESCAPE '\\' OR category_name LIKE ? ESCAPE '\\' OR payment LIKE ? ESCAPE '\\')");
                    args.add(String.valueOf(parsed.amountCents));args.add(q);args.add(q);args.add(q);
                    break;
                default:
                    where.append(" AND (note LIKE ? ESCAPE '\\' OR category_name LIKE ? ESCAPE '\\' OR payment LIKE ? ESCAPE '\\' OR date LIKE ? ESCAPE '\\')");
                    args.add(q);args.add(q);args.add(q);args.add(q);
                    break;
            }
        }
        if(start!=null&&!start.trim().isEmpty()){where.append(" AND date>=?");args.add(start);}
        if(end!=null&&!end.trim().isEmpty()){where.append(" AND date<=?");args.add(end);}
        return new TransactionSelection(where.toString(),args);
    }

    private static class TransactionSelection {
        final String whereSql;
        final List<String> args;
        TransactionSelection(String whereSql,List<String> args){this.whereSql=whereSql;this.args=args;}
    }

    public List<TransactionRecord> paymentTransactions(String payment,String type,String start,String end) {
        start=clampToDataStart(start);
        List<TransactionRecord> out=new ArrayList<>();
        String sql="SELECT * FROM transactions WHERE type=? AND " +
                "COALESCE(NULLIF(TRIM(payment),''),'לא צוין')=? AND date>=? AND date<=? " +
                "ORDER BY date DESC,_id DESC";
        try(Cursor c=getReadableDatabase().rawQuery(sql,new String[]{type,payment,start,end})){
            while(c.moveToNext())out.add(readTransaction(c));
        }
        return out;
    }

    public List<TransactionRecord> potentialDuplicateExpenses(String since,int limit) {
        since=clampToDataStart(since);
        List<TransactionRecord> out=new ArrayList<>();
        String sql="SELECT t.* FROM transactions t WHERE t.type='EXPENSE' AND t.recurring_id=0 AND t.date>=? " +
                "AND EXISTS (SELECT 1 FROM transactions x WHERE x._id<t._id AND x.type=t.type " +
                "AND x.recurring_id=0 AND x.category_id=t.category_id AND x.amount=t.amount " +
                "AND x.date=t.date AND COALESCE(x.payment,'')=COALESCE(t.payment,'')) " +
                "ORDER BY t.date DESC,t._id DESC LIMIT ?";
        try(Cursor c=getReadableDatabase().rawQuery(sql,new String[]{since,String.valueOf(limit)})){
            while(c.moveToNext())out.add(readTransaction(c));
        }
        return out;
    }

    /** True when a category has enough prior non-recurring expenses for comparison. */
    public boolean hasComparableExpenseHistory(long categoryId,String beforeDate,String lookbackStart) {
        if(categoryId<=0)return false;
        lookbackStart=clampToDataStart(lookbackStart);
        try(Cursor c=getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE type='EXPENSE' AND recurring_id=0 " +
                        "AND category_id=? AND date>=? AND date<?",
                new String[]{String.valueOf(categoryId),lookbackStart,beforeDate})) {
            return c.moveToFirst()&&c.getInt(0)>=2;
        }
    }

    public List<TransactionRecord> unusualExpenses(String lookbackStart,int limit) {
        lookbackStart=clampToDataStart(lookbackStart);
        if(limit<=0)return new ArrayList<>();
        List<TransactionRecord> out=new ArrayList<>();
        String sql="WITH candidates AS ("+
                "SELECT * FROM transactions WHERE type='EXPENSE' AND recurring_id=0 AND date>=? "+
                "ORDER BY date DESC,_id DESC LIMIT 60), "+
                "history AS ("+
                "SELECT c._id,COUNT(h._id) AS history_count,COALESCE(AVG(h.amount),0) AS history_average "+
                "FROM candidates c LEFT JOIN transactions h ON h.type='EXPENSE' AND h.recurring_id=0 "+
                "AND h.category_id=c.category_id AND h.date>=? AND h.date<c.date AND h._id<>c._id "+
                "GROUP BY c._id) "+
                "SELECT c.* FROM candidates c JOIN history h ON h._id=c._id "+
                "WHERE c.amount>=CASE WHEN h.history_count>=2 "+
                "THEN MAX(25000,CAST(h.history_average*2.5 AS INTEGER)) ELSE 100000 END "+
                "ORDER BY c.date DESC,c._id DESC LIMIT ?";
        try(Cursor c=getReadableDatabase().rawQuery(sql,new String[]{
                lookbackStart,lookbackStart,String.valueOf(limit)})) {
            while(c.moveToNext())out.add(readTransaction(c));
        }
        return out;
    }

    public List<TransactionRecord> categoryTransactions(long categoryId,String type,String start,String end) {
        start=clampToDataStart(start);
        List<TransactionRecord> out=new ArrayList<>();
        String sql="SELECT * FROM transactions WHERE category_id=? AND type=? AND date>=? AND date<=? ORDER BY date DESC, _id DESC";
        try(Cursor c=getReadableDatabase().rawQuery(sql,new String[]{
                String.valueOf(categoryId),type,start,end
        })){
            while(c.moveToNext()) out.add(readTransaction(c));
        }
        return out;
    }

    public List<TransactionRecord> recentTransactions(int limit) {
        List<TransactionRecord> out = new ArrayList<>();
        String start=dataStartDate();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT * FROM transactions WHERE date>=? ORDER BY date DESC, _id DESC LIMIT ?",
                new String[]{start,String.valueOf(limit)})) {
            while (c.moveToNext()) out.add(readTransaction(c));
        }
        return out;
    }

    private TransactionRecord readTransaction(Cursor c) {
        return new TransactionRecord(c.getLong(c.getColumnIndexOrThrow("_id")), c.getString(c.getColumnIndexOrThrow("type")), c.getLong(c.getColumnIndexOrThrow("amount")), c.getLong(c.getColumnIndexOrThrow("category_id")), c.getString(c.getColumnIndexOrThrow("category_name")), resolveCategoryIcon(getReadableDatabase(),c.getString(c.getColumnIndexOrThrow("category_icon"))), c.getString(c.getColumnIndexOrThrow("note")), c.getString(c.getColumnIndexOrThrow("date")), c.getString(c.getColumnIndexOrThrow("payment")), c.getLong(c.getColumnIndexOrThrow("recurring_id")));
    }

    public long sum(String type, String start, String end) {
        start=clampToDataStart(start);
        StringBuilder sql = new StringBuilder("SELECT COALESCE(SUM(amount),0) FROM transactions WHERE type=?");
        List<String> args = new ArrayList<>(); args.add(type);
        if (start != null) { sql.append(" AND date>=?"); args.add(start); }
        if (end != null) { sql.append(" AND date<=?"); args.add(end); }
        try (Cursor c = getReadableDatabase().rawQuery(sql.toString(), args.toArray(new String[0]))) { return c.moveToFirst() ? c.getLong(0) : 0; }
    }

    public long sumCategory(long categoryId,String type,String start,String end) {
        start=clampToDataStart(start);
        String sql="SELECT COALESCE(SUM(amount),0) FROM transactions WHERE category_id=? AND type=? AND date>=? AND date<=?";
        try(Cursor c=getReadableDatabase().rawQuery(sql,new String[]{String.valueOf(categoryId),type,start,end})) {
            return c.moveToFirst()?c.getLong(0):0;
        }
    }

    public long sumNonRecurring(String type,String start,String end) {
        start=clampToDataStart(start);
        String sql="SELECT COALESCE(SUM(amount),0) FROM transactions WHERE type=? AND recurring_id=0 AND date>=? AND date<=?";
        try(Cursor c=getReadableDatabase().rawQuery(sql,new String[]{type,start,end})){
            return c.moveToFirst()?c.getLong(0):0;
        }
    }

    /** A single source of truth for every not-yet-recorded recurring occurrence in a date range. */
    public List<RecurringForecastItem> recurringForecastItems(String type,long categoryId,
                                                               String start,String end) {
        return recurringForecastItemsInternal(type,categoryId,0,start,end);
    }

    /** Returns unposted occurrences for exactly one recurring instruction. */
    public List<RecurringForecastItem> recurringForecastItemsForRule(long recurringRuleId,
                                                                       String start,String end) {
        if(recurringRuleId<=0)throw new IllegalArgumentException("recurringRuleId must be positive");
        return recurringForecastItemsInternal("ALL",0,recurringRuleId,start,end);
    }

    private List<RecurringForecastItem> recurringForecastItemsInternal(String type,long categoryId,
                                                                         long onlyRecurringRuleId,
                                                                         String start,String end) {
        if(!"ALL".equals(type)&&!"INCOME".equals(type)&&!"EXPENSE".equals(type))
            throw new IllegalArgumentException("type must be ALL, INCOME or EXPENSE");
        LocalDate from=LocalDate.parse(start);
        LocalDate until=LocalDate.parse(end);
        LocalDate dataStart=LocalDate.parse(dataStartDate());
        if(from.isBefore(dataStart))from=dataStart;
        List<RecurringForecastItem> out=new ArrayList<>();
        if(until.isBefore(from))return out;

        for(RecurringRule rule:recurringRules()) {
            try {
                if(onlyRecurringRuleId>0&&rule.id!=onlyRecurringRuleId)continue;
                if(!rule.active)continue;
                if(!"ALL".equals(type)&&!type.equals(rule.type))continue;
                if(categoryId>0&&rule.categoryId!=categoryId)continue;
                LocalDate due=LocalDate.parse(rule.nextDue);
                LocalDate storedAnchor=parseAnchor(rule.anchorDate,rule.nextDue);
                LocalDate anchor=RecurringDates.alignAnchorToCurrentDue(due,rule.frequency,storedAnchor);
                LocalDate ruleEnd=(rule.endDate==null||rule.endDate.trim().isEmpty())
                        ?until:LocalDate.parse(rule.endDate);
                LocalDate limit=ruleEnd.isBefore(until)?ruleEnd:until;
                if(limit.isBefore(from))continue;
                int advances=0;
                while(due.isBefore(from)) {
                    if(++advances>MAX_RECURRENCE_ADVANCES_PER_RULE)
                        throw new IllegalStateException("Forecast schedule exceeds its safety limit");
                    LocalDate following=nextDate(due,rule.frequency,anchor);
                    if(!following.isAfter(due))throw new IllegalStateException("Forecast schedule did not advance");
                    due=following;
                }
                int generated=0;
                while(!due.isAfter(limit)) {
                    if(++generated>MAX_RECURRING_CATCH_UP_PER_RULE) {
                        Log.w("BudgetDb","Forecast truncated at safety limit for recurring rule "+rule.id);
                        break;
                    }
                    if(!hasRecurringChargeInPeriod(getReadableDatabase(),rule.id,due,rule.frequency,-1))
                        out.add(new RecurringForecastItem(rule,due.toString()));
                    LocalDate following=nextDate(due,rule.frequency,anchor);
                    if(!following.isAfter(due))throw new IllegalStateException("Forecast schedule did not advance");
                    due=following;
                }
            } catch(Exception error) {
                Log.w("BudgetDb","Skipping invalid forecast schedule for recurring rule "+rule.id,error);
            }
        }
        out.sort((a,b)->{
            int byDate=a.dueDate.compareTo(b.dueDate);
            if(byDate!=0)return byDate;
            return Long.compare(a.rule.id,b.rule.id);
        });
        return out;
    }

    /** Returns only unposted future recurring occurrences of the requested type. */
    public long sumFutureRecurring(String type,String start,String end) {
        if(!"INCOME".equals(type)&&!"EXPENSE".equals(type))
            throw new IllegalArgumentException("type must be INCOME or EXPENSE");
        LocalDate from=LocalDate.parse(start);
        LocalDate tomorrow=LocalDate.now().plusDays(1);
        if(from.isBefore(tomorrow))from=tomorrow;
        return sumForecastItems(recurringForecastItems(type,0,from.toString(),end));
    }

    /** Returns unposted future recurring amounts for one category within the requested range. */
    public long sumFutureRecurringForCategory(String type,long categoryId,String start,String end) {
        if(!"INCOME".equals(type)&&!"EXPENSE".equals(type))
            throw new IllegalArgumentException("type must be INCOME or EXPENSE");
        LocalDate from=LocalDate.parse(start);
        LocalDate tomorrow=LocalDate.now().plusDays(1);
        if(from.isBefore(tomorrow))from=tomorrow;
        return sumForecastItems(recurringForecastItems(type,categoryId,from.toString(),end));
    }

    public long sumIncludingRecurringForecast(String type,String start,String end) {
        return Math.addExact(sum(type,start,end),
                sumForecastItems(recurringForecastItems(type,0,start,end)));
    }

    public long sumIncludingRecurringForecastForCategory(long categoryId,String type,
                                                          String start,String end) {
        return Math.addExact(sumCategory(categoryId,type,start,end),
                sumForecastItems(recurringForecastItems(type,categoryId,start,end)));
    }

    private long sumForecastItems(List<RecurringForecastItem> items) {
        long total=0;
        for(RecurringForecastItem item:items)total=Math.addExact(total,item.rule.amount);
        return total;
    }

    /**
     * Splits a period total into amounts recorded through today, transactions already
     * entered with a future date, and recurring occurrences that are not recorded yet.
     * The three components always reconcile to the same total used by the dashboard.
     */
    public FinanceInsights.PeriodBreakdown periodBreakdown(String type,String start,String end) {
        return periodBreakdown(type,0,start,end);
    }

    public FinanceInsights.PeriodBreakdown categoryPeriodBreakdown(long categoryId,String type,
                                                                    String start,String end) {
        if(categoryId<=0)throw new IllegalArgumentException("categoryId must be positive");
        return periodBreakdown(type,categoryId,start,end);
    }

    private FinanceInsights.PeriodBreakdown periodBreakdown(String type,long categoryId,
                                                             String start,String end) {
        LocalDate from=LocalDate.parse(start);
        LocalDate until=LocalDate.parse(end);
        LocalDate dataStart=LocalDate.parse(dataStartDate());
        if(from.isBefore(dataStart))from=dataStart;
        if(until.isBefore(from))return FinanceInsights.periodBreakdown(0,0,0);

        LocalDate today=LocalDate.now();
        long recorded=0;
        LocalDate recordedEnd=until.isBefore(today)?until:today;
        if(!from.isAfter(recordedEnd)) {
            recorded=categoryId>0
                    ?sumCategory(categoryId,type,from.toString(),recordedEnd.toString())
                    :sum(type,from.toString(),recordedEnd.toString());
        }

        LocalDate futureStart=today.plusDays(1);
        if(from.isAfter(futureStart))futureStart=from;
        long futureEntered=0;
        if(!futureStart.isAfter(until)) {
            futureEntered=categoryId>0
                    ?sumCategory(categoryId,type,futureStart.toString(),until.toString())
                    :sum(type,futureStart.toString(),until.toString());
        }

        long entered=categoryId>0
                ?sumCategory(categoryId,type,from.toString(),until.toString())
                :sum(type,from.toString(),until.toString());
        long total=categoryId>0
                ?sumIncludingRecurringForecastForCategory(categoryId,type,from.toString(),until.toString())
                :sumIncludingRecurringForecast(type,from.toString(),until.toString());
        long scheduled=total-entered;
        if(scheduled<0)
            throw new IllegalStateException("Recurring forecast is smaller than the entered transactions");
        return FinanceInsights.periodBreakdown(recorded,futureEntered,scheduled);
    }

    private static String categoryStatisticsKey(String type,String name) {
        return (type==null?"":type)+"::"+(name==null?"":name.trim().toLowerCase(java.util.Locale.ROOT));
    }

    public List<CategoryTotal> categoryTotalsIncludingRecurringForecast(String start,String end,String type) {
        Map<String,CategoryTotal> totals=new LinkedHashMap<>();
        Map<Long,Category> categoryLabels=new LinkedHashMap<>();
        Map<String,Category> categoryLabelsByName=new LinkedHashMap<>();
        for(Category category:categories("ALL")) {
            categoryLabels.put(category.id,category);
            if("ALL".equals(type)||type.equals(category.type))
                categoryLabelsByName.put(categoryStatisticsKey(category.type,category.name),category);
        }

        // Old transactions can retain an ID for a category that was deleted and later
        // recreated. Use the current category name as the statistics identity so those
        // historical rows and new rows appear together, while type remains distinct.
        for(CategoryTotal historical:categoryTotals(start,end,type)) {
            Category label=categoryLabelsByName.get(categoryStatisticsKey(type,historical.name));
            String displayName=label==null?historical.name:label.name;
            String displayIcon=label==null?historical.icon:label.icon;
            long displayId=label==null?historical.categoryId:label.id;
            String key=categoryStatisticsKey(type,displayName);
            CategoryTotal existing=totals.get(key);
            if(existing==null)totals.put(key,new CategoryTotal(displayId,displayName,displayIcon,historical.total));
            else existing.total=Math.addExact(existing.total,historical.total);
        }

        for(RecurringForecastItem forecast:recurringForecastItems(type,0,start,end)) {
            RecurringRule rule=forecast.rule;
            Category label=categoryLabels.get(rule.categoryId);
            if(label==null)
                label=categoryLabelsByName.get(categoryStatisticsKey(type,rule.categoryName));
            String displayName=label==null?rule.categoryName:label.name;
            String displayIcon=label==null?rule.categoryIcon:label.icon;
            long displayId=label==null?rule.categoryId:label.id;
            String key=categoryStatisticsKey(type,displayName);
            CategoryTotal item=totals.get(key);
            if(item==null) {
                item=new CategoryTotal(displayId,displayName,displayIcon,0);
                totals.put(key,item);
            }
            item.total=Math.addExact(item.total,rule.amount);
        }
        List<CategoryTotal> result=new ArrayList<>(totals.values());
        result.sort((a,b)->Long.compare(b.total,a.total));
        return result;
    }

    private boolean hasRecurringTransaction(long recurringId,String dueDate) {
        try(Cursor c=getReadableDatabase().rawQuery(
                "SELECT 1 FROM transactions WHERE recurring_id=? AND recurring_due=? LIMIT 1",
                new String[]{String.valueOf(recurringId),dueDate})) {
            return c.moveToFirst();
        }
    }

    public long balance() {
        long opening = 0;
        try { opening = Long.parseLong(getSetting("opening_balance", "0")); } catch (Exception ignored) { }
        String start=dataStartDate();
        String throughToday=LocalDate.now().toString();
        return opening + sum("INCOME", start, throughToday) - sum("EXPENSE", start, throughToday);
    }

    public List<CategoryTotal> categoryTotals(String start, String end, String type) {
        start=clampToDataStart(start);
        List<CategoryTotal> out = new ArrayList<>();
        String sql = "SELECT t.category_id, COALESCE(c.name, MAX(t.category_name)) AS category_name, " +
                "COALESCE(c.icon, MAX(t.category_icon)) AS category_icon, SUM(t.amount) AS total " +
                "FROM transactions t LEFT JOIN categories c ON c._id=t.category_id " +
                "WHERE t.type=? AND t.date>=? AND t.date<=? " +
                "GROUP BY t.category_id, c.name, c.icon ORDER BY total DESC";
        try (Cursor c = getReadableDatabase().rawQuery(sql, new String[]{type, start, end})) {
            while (c.moveToNext()) out.add(new CategoryTotal(c.getLong(0),c.getString(1),resolveCategoryIcon(getReadableDatabase(),c.getString(2)),c.getLong(3)));
        }
        return out;
    }

    public List<PaymentTotal> paymentTotals(String start,String end,String type) {
        start=clampToDataStart(start);
        List<PaymentTotal> out=new ArrayList<>();
        String sql="SELECT COALESCE(NULLIF(TRIM(payment),''),'לא צוין') AS payment_method, " +
                "COALESCE(SUM(amount),0) AS total FROM transactions " +
                "WHERE type=? AND date>=? AND date<=? GROUP BY payment_method ORDER BY total DESC";
        try(Cursor c=getReadableDatabase().rawQuery(sql,new String[]{type,start,end})){
            while(c.moveToNext()) out.add(new PaymentTotal(c.getString(0),c.getLong(1)));
        }
        return out;
    }

    public long addRecurring(String type, long amount, Category category, String note, String payment,
                             String frequency, String nextDue, String endDate, String endMode,
                             int durationMonths) {
        return addRecurring(type,amount,category,note,payment,frequency,nextDue,endDate,
                endMode,durationMonths,false);
    }

    public long addRecurring(String type, long amount, Category category, String note, String payment,
                             String frequency, String nextDue, String endDate, String endMode,
                             int durationMonths,boolean skipOverdueOccurrences) {
        if(category==null)throw new IllegalArgumentException("יש לבחור קטגוריה");
        requireValidAmount(amount);
        LocalDate anchor=LocalDate.parse(nextDue);
        String normalizedEndMode=normalizeEndMode(endMode,endDate,durationMonths);
        validateRecurringEndDate(anchor,endDate,normalizedEndMode,durationMonths);
        String resolvedEnd=resolvedEndDate(anchor,endDate,normalizedEndMode,durationMonths);
        LocalDate endLimit=resolvedEnd==null||resolvedEnd.trim().isEmpty()
                ?null:LocalDate.parse(resolvedEnd);
        LocalDate effectiveNext=anchor;
        if(skipOverdueOccurrences) {
            int advances=0;
            while(!effectiveNext.isAfter(LocalDate.now())&&
                    (endLimit==null||!effectiveNext.isAfter(endLimit))) {
                if(++advances>MAX_RECURRENCE_ADVANCES_PER_RULE)
                    throw new IllegalStateException("לוח החיובים חרג ממגבלת הבטיחות בזמן דילוג על מועדים שהוחמצו.");
                LocalDate following=nextDate(effectiveNext,frequency,anchor);
                if(!following.isAfter(effectiveNext))
                    throw new IllegalStateException("לוח החיובים אינו מתקדם.");
                effectiveNext=following;
            }
        }
        boolean endedBeforeNext=endLimit!=null&&effectiveNext.isAfter(endLimit);
        ContentValues v = new ContentValues(); v.put("type", type); v.put("amount", amount); v.put("category_id", category.id);
        v.put("category_name", category.name); v.put("category_icon", storeCategoryIcon(getWritableDatabase(),category.icon)); v.put("note", note);
        v.put("payment", normalizeRecurringPayment(payment));
        v.put("frequency", frequency); v.put("next_due", effectiveNext.toString()); v.put("anchor_date", nextDue);
        v.put("start_date", nextDue);
        v.put("schedule_start_date",nextDue);
        v.put("end_date", resolvedEnd);
        v.put("end_mode",normalizedEndMode);
        v.put("duration_months",normalizedEndMode.equals("DURATION")?durationMonths:0);
        v.put("active", endedBeforeNext?0:1);
        v.put("pause_reason",endedBeforeNext?"ENDED":"NONE");
        return getWritableDatabase().insert("recurring", null, v);
    }

    /** Backward-compatible overload for older callers and backup behavior. */
    public long addRecurring(String type, long amount, Category category, String note, String frequency,
                             String nextDue, String endDate, String endMode, int durationMonths) {
        return addRecurring(type,amount,category,note,"הוראת קבע",frequency,nextDue,endDate,endMode,durationMonths);
    }

    public List<RecurringRule> recurringRules() {
        List<RecurringRule> out=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT * FROM recurring ORDER BY active DESC, next_due",null)) {
            while(c.moveToNext()) {
                RecurringRule rule=new RecurringRule(
                        c.getLong(c.getColumnIndexOrThrow("_id")),c.getString(c.getColumnIndexOrThrow("type")),
                        c.getLong(c.getColumnIndexOrThrow("amount")),c.getLong(c.getColumnIndexOrThrow("category_id")),
                        c.getString(c.getColumnIndexOrThrow("category_name")),resolveCategoryIcon(getReadableDatabase(),c.getString(c.getColumnIndexOrThrow("category_icon"))),
                        c.getString(c.getColumnIndexOrThrow("note")),c.getString(c.getColumnIndexOrThrow("payment")),
                        c.getString(c.getColumnIndexOrThrow("frequency")),c.getString(c.getColumnIndexOrThrow("next_due")),
                        c.getString(c.getColumnIndexOrThrow("end_date")),
                        c.getString(c.getColumnIndexOrThrow("anchor_date")),c.getString(c.getColumnIndexOrThrow("end_mode")),
                        c.getInt(c.getColumnIndexOrThrow("duration_months")),c.getInt(c.getColumnIndexOrThrow("active"))==1);
                String start=c.getString(c.getColumnIndexOrThrow("start_date"));
                rule.startDate=start==null||start.trim().isEmpty()?rule.anchorDate:start;
                rule.pauseReason=c.getString(c.getColumnIndexOrThrow("pause_reason"));
                out.add(rule);
            }
        }
        return out;
    }

    public RecurringRule recurringRule(long id) {
        try(Cursor c=getReadableDatabase().rawQuery("SELECT * FROM recurring WHERE _id=?",new String[]{String.valueOf(id)})) {
            if(!c.moveToFirst())return null;
            RecurringRule rule=new RecurringRule(
                    c.getLong(c.getColumnIndexOrThrow("_id")),c.getString(c.getColumnIndexOrThrow("type")),
                    c.getLong(c.getColumnIndexOrThrow("amount")),c.getLong(c.getColumnIndexOrThrow("category_id")),
                    c.getString(c.getColumnIndexOrThrow("category_name")),resolveCategoryIcon(getReadableDatabase(),c.getString(c.getColumnIndexOrThrow("category_icon"))),
                    c.getString(c.getColumnIndexOrThrow("note")),c.getString(c.getColumnIndexOrThrow("payment")),
                    c.getString(c.getColumnIndexOrThrow("frequency")),c.getString(c.getColumnIndexOrThrow("next_due")),
                    c.getString(c.getColumnIndexOrThrow("end_date")),
                    c.getString(c.getColumnIndexOrThrow("anchor_date")),c.getString(c.getColumnIndexOrThrow("end_mode")),
                    c.getInt(c.getColumnIndexOrThrow("duration_months")),c.getInt(c.getColumnIndexOrThrow("active"))==1);
            String start=c.getString(c.getColumnIndexOrThrow("start_date"));
            rule.startDate=start==null||start.trim().isEmpty()?rule.anchorDate:start;
            rule.pauseReason=c.getString(c.getColumnIndexOrThrow("pause_reason"));
            return rule;
        }
    }

    private static final class RecurringScheduleResolution {
        final LocalDate requestedNext;
        final LocalDate anchor;
        final LocalDate effectiveNext;
        RecurringScheduleResolution(LocalDate requestedNext,LocalDate anchor,LocalDate effectiveNext) {
            this.requestedNext=requestedNext;
            this.anchor=anchor;
            this.effectiveNext=effectiveNext;
        }
    }

    /**
     * Computes the exact next date that updateRecurring will store, without changing
     * the database. The edit dialog uses this to show the user the result before saving.
     */
    public String previewRecurringNextDue(long id,String frequency,String nextDue) {
        if(hasUnpostedPendingRecurringReviews(id))
            throw new IllegalStateException("יש מועדי חיוב שטרם נרשמו וממתינים להחלטה. יש לפתור אותם לפני שינוי ההוראה.");
        RecurringRule existing=recurringRule(id);
        if(existing==null)throw new IllegalArgumentException("ההוראה המחזורית לא נמצאה");
        return resolveRecurringScheduleForUpdate(getReadableDatabase(),id,existing,frequency,nextDue)
                .effectiveNext.toString();
    }

    private RecurringScheduleResolution resolveRecurringScheduleForUpdate(SQLiteDatabase database,
            long id,RecurringRule existing,String frequency,String nextDue) {
        boolean frequencyChanged=!existing.frequency.equals(frequency);
        boolean nextDateUnchanged=nextDue.equals(existing.nextDue);
        LocalDate requestedNext=LocalDate.parse(nextDue);
        LocalDate anchor=nextDateUnchanged
                ?parseAnchor(existing.anchorDate,existing.nextDue):requestedNext;
        // Preserve the original calendar anniversary when only the frequency changes.
        if(frequencyChanged&&nextDateUnchanged)
            requestedNext=nextDueAfterLatestRecordedOccurrence(
                    database,id,frequency,anchor,requestedNext);
        anchor=RecurringDates.alignAnchorToCurrentDue(requestedNext,frequency,anchor);
        boolean monthWindowFrequency="BIMONTHLY".equals(frequency)||"YEARLY".equals(frequency);
        LocalDate effectiveNext=existing.frequency.equals(frequency)||!monthWindowFrequency
                ?nextUnoccupiedRecurringDue(database,id,requestedNext,frequency,anchor)
                :nextUnoccupiedRecurringDueForNewFrequency(database,id,requestedNext,frequency,anchor);
        return new RecurringScheduleResolution(requestedNext,anchor,effectiveNext);
    }

    /** Update a recurring instruction and synchronize only future fields that still match the old rule. */
    public void updateRecurring(long id,String type,long amount,Category category,String note,
                                String payment,String frequency,String nextDue,String endDate,
                                String endMode,int durationMonths) {
        SQLiteDatabase database=getWritableDatabase();
        database.beginTransaction();
        try {
            if(hasUnpostedPendingRecurringReviews(id))
                throw new IllegalStateException("יש מועדי חיוב שטרם נרשמו וממתינים להחלטה. יש לפתור אותם לפני שינוי ההוראה.");
            if(category==null)throw new IllegalArgumentException("יש לבחור קטגוריה");
            requireValidAmount(amount);
            RecurringRule existing=recurringRule(id);
            if(existing==null)throw new IllegalArgumentException("ההוראה המחזורית לא נמצאה");
            boolean frequencyChanged=!existing.frequency.equals(frequency);
            RecurringScheduleResolution schedule=resolveRecurringScheduleForUpdate(
                    database,id,existing,frequency,nextDue);
            LocalDate requestedNext=schedule.requestedNext;
            LocalDate anchor=schedule.anchor;
            LocalDate effectiveNext=schedule.effectiveNext;
            LocalDate originalStart=parseAnchor(existing.startDate,existing.anchorDate);
            // Moving the next due date before the original start also moves the start boundary.
            if(requestedNext.isBefore(originalStart))originalStart=requestedNext;
            String normalizedEndMode=normalizeEndMode(endMode,endDate,durationMonths);
            String resolved="DURATION".equals(normalizedEndMode)
                    ?RecurringDates.endDateForTotalDuration(originalStart,durationMonths).toString()
                    :resolvedEndDate(anchor,endDate,normalizedEndMode,durationMonths);
            boolean sameEndSchedule=existing.endMode.equals(normalizedEndMode)
                    &&sameNullableText(existing.endDate,resolved)
                    &&existing.durationMonths==(normalizedEndMode.equals("DURATION")?durationMonths:0);
            boolean scheduleUnchanged=existing.frequency.equals(frequency)
                    &&existing.nextDue.equals(nextDue)&&sameEndSchedule;
            boolean alreadyEnded=!existing.active&&existing.endDate!=null&&!existing.endDate.trim().isEmpty()
                    &&LocalDate.parse(existing.nextDue).isAfter(LocalDate.parse(existing.endDate));
            if(alreadyEnded&&scheduleUnchanged) {
                ContentValues details=new ContentValues();
                details.put("type",type);details.put("amount",amount);details.put("category_id",category.id);
                details.put("category_name",category.name);details.put("category_icon",storeCategoryIcon(database,category.icon));
                details.put("note",note);details.put("payment",normalizeRecurringPayment(payment));
                database.update("recurring",details,"_id=?",new String[]{String.valueOf(id)});
                updateFollowingTransactions(database,id,LocalDate.now().toString(),-1,existing,
                        type,amount,category,note,normalizeRecurringPayment(payment));
                database.setTransactionSuccessful();
                return;
            }
            boolean endBeforeNext=resolved!=null&&!resolved.trim().isEmpty()&&LocalDate.parse(resolved).isBefore(effectiveNext);
            ContentValues v=new ContentValues();
            if(frequencyChanged) {
                v.put("schedule_start_date",requestedNext.toString());
                reconcileFutureTransactionsForNewFrequency(database,id,requestedNext,frequency,anchor);
            }
            v.put("type",type);v.put("amount",amount);v.put("category_id",category.id);
            v.put("category_name",category.name);v.put("category_icon",storeCategoryIcon(database,category.icon));
            v.put("note",note);v.put("payment",normalizeRecurringPayment(payment));
            v.put("frequency",frequency);v.put("next_due",effectiveNext.toString());
            v.put("anchor_date",anchor.toString());v.put("start_date",originalStart.toString());
            v.put("end_date",resolved);v.put("end_mode",normalizedEndMode);
            v.put("duration_months",normalizedEndMode.equals("DURATION")?durationMonths:0);
            if(endBeforeNext){v.put("active",0);v.put("pause_reason","ENDED");}
            if(!existing.active&&!endBeforeNext) {
                LocalDate previousEnd=existing.endDate==null||existing.endDate.trim().isEmpty()?null:LocalDate.parse(existing.endDate);
                LocalDate newEnd=resolved==null||resolved.trim().isEmpty()?null:LocalDate.parse(resolved);
                if(RecurringDates.shouldReactivateAfterEndExtension(false,LocalDate.parse(existing.nextDue),previousEnd,newEnd,effectiveNext)) {
                    v.put("active",1);
                    v.put("pause_reason","NONE");
                }
            }
            database.update("recurring",v,"_id=?",new String[]{String.valueOf(id)});
            updateFollowingTransactions(database,id,LocalDate.now().toString(),-1,existing,
                    type,amount,category,note,normalizeRecurringPayment(payment));
            database.setTransactionSuccessful();
        } finally {
            database.endTransaction();
        }
    }

    /**
     * Applies changed rule fields only to future rows that still contain the old rule value.
     * User-edited amounts, categories, notes and payment methods are preserved independently.
     */
    private void updateFollowingTransactions(SQLiteDatabase database,long recurringId,String cutoff,
            long excludedTransactionId,RecurringRule oldRule,String newType,long newAmount,
            Category newCategory,String newNote,String newPayment) {
        if(oldRule==null)return;
        List<ContentValues> rows=new ArrayList<>();
        try(Cursor c=database.rawQuery(
                "SELECT _id,type,amount,category_id,category_name,category_icon,note,payment " +
                "FROM transactions WHERE recurring_id=? AND _id<>? " +
                "AND COALESCE(NULLIF(recurring_due,''),date)>?",
                new String[]{String.valueOf(recurringId),String.valueOf(excludedTransactionId),cutoff})) {
            while(c.moveToNext()) {
                ContentValues row=new ContentValues();
                row.put("_id",c.getLong(0));row.put("type",c.getString(1));row.put("amount",c.getLong(2));
                row.put("category_id",c.getLong(3));row.put("category_name",c.getString(4));
                row.put("category_icon",c.getString(5));row.put("note",c.getString(6));
                row.put("payment",c.getString(7));rows.add(row);
            }
        }
        for(ContentValues row:rows) {
            ContentValues changed=new ContentValues();
            String rowType=row.getAsString("type");
            if(oldRule.type.equals(rowType))changed.put("type",newType);
            Long rowAmount=row.getAsLong("amount");
            if(rowAmount!=null&&rowAmount==oldRule.amount)changed.put("amount",newAmount);
            Long rowCategoryId=row.getAsLong("category_id");
            boolean categoryUnchanged=rowCategoryId!=null&&rowCategoryId==oldRule.categoryId
                    &&sameText(row.getAsString("category_name"),oldRule.categoryName)
                    &&sameText(resolveCategoryIcon(database,row.getAsString("category_icon")),oldRule.categoryIcon);
            if(categoryUnchanged) {
                changed.put("category_id",newCategory.id);
                changed.put("category_name",newCategory.name);
                changed.put("category_icon",storeCategoryIcon(database,newCategory.icon));
            }
            if(sameText(row.getAsString("note"),oldRule.note))changed.put("note",newNote);
            if(normalizeRecurringPayment(row.getAsString("payment")).equals(
                    normalizeRecurringPayment(oldRule.payment)))changed.put("payment",newPayment);
            if(changed.size()>0)
                database.update("transactions",changed,"_id=?",
                        new String[]{String.valueOf(row.getAsLong("_id"))});
        }
    }

    private static boolean sameText(String first,String second) {
        return (first==null?"":first).equals(second==null?"":second);
    }

    /** Compatibility overload retains the current payment method. */
    public void updateRecurring(long id,String type,long amount,Category category,String note,
                                String frequency,String nextDue,String endDate,
                                String endMode,int durationMonths) {
        RecurringRule current=recurringRule(id);
        updateRecurring(id,type,amount,category,note,
                current==null?"הוראת קבע":current.payment,frequency,nextDue,endDate,endMode,durationMonths);
    }

    /** Preview the end date using the number of charges still outstanding in an existing rule. */
    public String previewRecurringDurationEndDate(long id,String frequency,String nextDue,int durationMonths) {
        RecurringRule existing=recurringRule(id);
        LocalDate originalStart=existing==null?LocalDate.parse(nextDue):parseAnchor(existing.startDate,existing.anchorDate);
        return RecurringDates.endDateForTotalDuration(originalStart,durationMonths).toString();
    }

    /** True when another transaction from this instruction already occupies this due date. */
    public boolean hasRecurringOccurrence(long recurringId,String dueDate,long excludedTransactionId) {
        RecurringRule rule=recurringRule(recurringId);
        if(rule!=null) {
            return hasRecurringChargeInPeriod(getReadableDatabase(),recurringId,
                    LocalDate.parse(dueDate),rule.frequency,excludedTransactionId);
        }
        try(Cursor c=getReadableDatabase().rawQuery(
                "SELECT 1 FROM transactions WHERE recurring_id=? AND " +
                "COALESCE(NULLIF(recurring_due,''),date)=? AND _id<>? LIMIT 1",
                new String[]{String.valueOf(recurringId),dueDate,
                        String.valueOf(excludedTransactionId)})) {
            return c.moveToFirst();
        }
    }

    /** Edit the selected occurrence and apply the updated terms to future occurrences. */
    public void updateRecurringFromTransaction(long recurringId,long transactionId,String type,long amount,Category category,String note,String date,String payment,String frequency,String endDate){
        SQLiteDatabase database=getWritableDatabase();database.beginTransaction();
        try{
            if(hasUnpostedPendingRecurringReviews(recurringId))
                throw new IllegalStateException("יש מועדי חיוב שטרם נרשמו וממתינים להחלטה. יש לפתור אותם לפני שינוי ההוראה.");
            if(category==null)throw new IllegalArgumentException("יש לבחור קטגוריה");requireValidAmount(amount);
            String due,oldDate,oldType,oldNote,oldPayment;long oldAmount,oldCat;
            try(Cursor c=database.rawQuery("SELECT COALESCE(NULLIF(recurring_due,''),date),date,type,amount,COALESCE(category_id,0),COALESCE(note,''),COALESCE(payment,'') FROM transactions WHERE _id=? AND recurring_id=?",new String[]{String.valueOf(transactionId),String.valueOf(recurringId)})){
                if(!c.moveToFirst())throw new IllegalArgumentException("התנועה אינה שייכת להוראה המחזורית שנבחרה");
                due=c.getString(0);oldDate=c.getString(1);oldType=c.getString(2);oldAmount=c.getLong(3);oldCat=c.getLong(4);oldNote=c.getString(5);oldPayment=c.getString(6);
            }
            RecurringRule oldRule=recurringRule(recurringId);if(oldRule==null)throw new IllegalArgumentException("ההוראה המחזורית כבר אינה קיימת");
            if(!oldRule.frequency.equals(frequency))throw new IllegalArgumentException("תדירות ההוראה השתנתה. רענן את המסך ונסה שוב");
            String useType=type.equals(oldType)?oldRule.type:type;
            long useAmount=amount==oldAmount?oldRule.amount:amount;
            Category useCat=category.id==oldCat?new Category(oldRule.categoryId,oldRule.categoryName,oldRule.categoryIcon,oldRule.type,0,0,0):category;
            String n=note==null?"":note;
            String useNote=n.equals(oldNote)?(oldRule.note==null?"":oldRule.note):n;
            String p=normalizeRecurringPayment(payment);
            String usePayment=p.equals(normalizeRecurringPayment(oldPayment))?normalizeRecurringPayment(oldRule.payment):p;
            if(!date.equals(oldDate)&&hasRecurringChargeInPeriod(database,recurringId,LocalDate.parse(due),frequency,transactionId))
                throw new IllegalArgumentException("כבר קיים חיוב נוסף לאותו מועד מחזורי");
            ContentValues transaction=new ContentValues();transaction.put("type",type);transaction.put("amount",amount);
            transaction.put("category_id",category.id);transaction.put("category_name",category.name);
            transaction.put("category_icon",storeCategoryIcon(database,category.icon));transaction.put("note",note);transaction.put("date",date);
            transaction.put("payment",payment);transaction.put("recurring_due",due);
            if(database.update("transactions",transaction,"_id=? AND recurring_id=?",new String[]{String.valueOf(transactionId),String.valueOf(recurringId)})!=1)
                throw new IllegalStateException("לא ניתן לעדכן את התנועה שנבחרה");
            ContentValues rule=new ContentValues();rule.put("type",useType);rule.put("amount",useAmount);
            rule.put("category_id",useCat.id);rule.put("category_name",useCat.name);rule.put("category_icon",storeCategoryIcon(database,useCat.icon));
            rule.put("note",useNote);rule.put("payment",usePayment);
            if(database.update("recurring",rule,"_id=?",new String[]{String.valueOf(recurringId)})!=1)
                throw new IllegalStateException("לא ניתן לעדכן את ההוראה המחזורית");
            LocalDate slot=LocalDate.parse(due),cutoff=slot.isAfter(LocalDate.now())?slot:LocalDate.now();
            updateFollowingTransactions(database,recurringId,cutoff.toString(),transactionId,oldRule,useType,useAmount,useCat,useNote,usePayment);
            database.setTransactionSuccessful();
        }finally{database.endTransaction();}
    }

    private ContentValues buildRecurringOccurrenceValues(String type,long amount,Category category,
            String note,String date,String payment,String recurringDue) {
        ContentValues transaction=new ContentValues();
        transaction.put("type",type);transaction.put("amount",amount);
        transaction.put("category_id",category.id);transaction.put("category_name",category.name);
        transaction.put("category_icon",storeCategoryIcon(getWritableDatabase(),category.icon));transaction.put("note",note);
        transaction.put("date",date);transaction.put("payment",payment);
        transaction.put("recurring_due",recurringDue);
        return transaction;
    }

    private boolean hasMatchingManualMonthEntry(SQLiteDatabase database,RecurringRule rule,
            LocalDate due) {
        return !findManualTransactionsForDue(database,rule.type,rule.amount,rule.categoryId,
                rule.categoryName,due,rule.frequency,parseAnchor(rule.anchorDate,rule.nextDue),rule.note,rule.payment).isEmpty();
    }

    /**
     * Finds manual entries that occupy a recurrence period. Month-based schedules
     * use the due calendar month. Weekly and daily schedules use the interval ending
     * on the due date, so a payment made one day before the scheduled date is matched
     * to that upcoming occurrence rather than the following one.
     */
    private LocalDate previousRecurringDue(LocalDate due,String frequency,LocalDate anchor) {
        String f=frequency==null?"MONTHLY":frequency;if(anchor==null)anchor=due;
        switch(f) {
            case "DAILY": return due.minusDays(1);
            case "WEEKLY": return due.minusWeeks(1);
            case "BIMONTHLY": {LocalDate t=due.minusMonths(2);return t.withDayOfMonth(Math.min(anchor.getDayOfMonth(),t.lengthOfMonth()));}
            case "YEARLY": {LocalDate t=due.minusYears(1).withMonth(anchor.getMonthValue());return t.withDayOfMonth(Math.min(anchor.getDayOfMonth(),t.lengthOfMonth()));}
            default: {LocalDate t=due.minusMonths(1);return t.withDayOfMonth(Math.min(anchor.getDayOfMonth(),t.lengthOfMonth()));}
        }
    }
    private static final int MANUAL_MATCH_WINDOW_DAYS=7;

    private long manualOccurrenceAmountTolerance(long amount) {
        return Math.min(10000L,Math.max(500L,Math.round(amount*0.20d)));
    }

    private boolean isMeaningfulManualCandidate(ContentValues candidate,long expectedAmount,String expectedNote) {
        if(candidate==null)return false;
        Long actualAmount=candidate.getAsLong("amount");
        if(actualAmount==null)return false;
        boolean amountClose=Math.abs(actualAmount-expectedAmount)<=manualOccurrenceAmountTolerance(expectedAmount);
        String expected=expectedNote==null?"":expectedNote.trim();
        String actual=candidate.getAsString("note");
        actual=actual==null?"":actual.trim();
        boolean exactNote=!expected.isEmpty()&&expected.equalsIgnoreCase(actual);
        return amountClose||exactNote;
    }

    private List<ContentValues> meaningfulManualCandidates(List<ContentValues> candidates,
            long expectedAmount,String expectedNote) {
        List<ContentValues> meaningful=new ArrayList<>();
        if(candidates==null)return meaningful;
        for(ContentValues candidate:candidates)
            if(isMeaningfulManualCandidate(candidate,expectedAmount,expectedNote))meaningful.add(candidate);
        return meaningful;
    }

    private List<ContentValues> findManualTransactionsForDue(SQLiteDatabase database,String type,long amount,long categoryId,
            String categoryName,LocalDate due,String frequency) {
        return findManualTransactionsForDue(database,type,amount,categoryId,categoryName,due,frequency,due,"","");
    }

    private List<ContentValues> findManualTransactionsForDue(SQLiteDatabase database,String type,long amount,long categoryId,
            String categoryName,LocalDate due,String frequency,String expectedNote,String expectedPayment) {
        return findManualTransactionsForDue(database,type,amount,categoryId,categoryName,due,frequency,due,
                expectedNote,expectedPayment);
    }

    private List<ContentValues> findManualTransactionsForDue(SQLiteDatabase database,String type,long amount,long categoryId,
            String categoryName,LocalDate due,String frequency,LocalDate scheduleAnchor) {
        return findManualTransactionsForDue(database,type,amount,categoryId,categoryName,due,frequency,
                scheduleAnchor,"","");
    }

    /**
     * Candidate lists used for an actual manual link are strict: only a transaction
     * with the exact amount of the recurring instruction may be selected. The broader
     * same-category scan below remains available to recurring duplicate-prevention
     * logic, which must be able to notice a possible variable bill without offering
     * that different amount as a link.
     */
    private List<ContentValues> findExactManualTransactionsForDue(SQLiteDatabase database,String type,long amount,
            long categoryId,String categoryName,LocalDate due,String frequency,LocalDate scheduleAnchor,
            String expectedNote,String expectedPayment) {
        return findManualTransactionsForDue(database,type,amount,categoryId,categoryName,due,frequency,
                scheduleAnchor,expectedNote,expectedPayment,true);
    }

    /**
     * A manual payment can be a few days early or late, but it belongs only to
     * the closest scheduled due date. The narrow window prevents old same-category
     * purchases from blocking a bill many weeks or months later. The nearest-slot
     * check also prevents a late payment from being offered again for next month's
     * due date.
     */
    private List<ContentValues> findManualTransactionsForDue(SQLiteDatabase database,String type,long amount,long categoryId,
            String categoryName,LocalDate due,String frequency,LocalDate scheduleAnchor,
            String expectedNote,String expectedPayment) {
        return findManualTransactionsForDue(database,type,amount,categoryId,categoryName,due,frequency,
                scheduleAnchor,expectedNote,expectedPayment,false);
    }

    private List<ContentValues> findManualTransactionsForDue(SQLiteDatabase database,String type,long amount,long categoryId,
            String categoryName,LocalDate due,String frequency,LocalDate scheduleAnchor,
            String expectedNote,String expectedPayment,boolean exactAmountOnly) {
        LocalDate previous=previousRecurringDue(due,frequency,scheduleAnchor);
        LocalDate following=nextDate(due,frequency,scheduleAnchor);
        long previousCycleDays=ChronoUnit.DAYS.between(previous,due);
        long nextCycleDays=ChronoUnit.DAYS.between(due,following);
        long halfCycleDays=Math.max(MANUAL_MATCH_WINDOW_DAYS,
                Math.min(previousCycleDays,nextCycleDays)/2L);
        // Search within half of the nearest adjacent recurrence cycle. The
        // nearest-slot checks below narrow the effective window when cycles
        // are short or adjacent dates are uneven (for example month ends).
        LocalDate start=due.minusDays(halfCycleDays);
        LocalDate finish=due.plusDays(halfCycleDays+1L);
        String sql="SELECT _id,date,amount,COALESCE(note,''),COALESCE(payment,'') FROM transactions "+
                "WHERE recurring_id=0 AND type=? AND date>=? AND date<? AND ";
        List<String> args=new ArrayList<>();
        args.add(type);args.add(start.toString());args.add(finish.toString());
        if(categoryId>0){sql+="category_id=? AND ";args.add(String.valueOf(categoryId));}
        else {sql+="category_name=? AND ";args.add(categoryName==null?"":categoryName);}
        if(exactAmountOnly){sql+="amount=? AND ";args.add(String.valueOf(amount));}
        String note=expectedNote==null?"":expectedNote.trim();
        String payment=expectedPayment==null?"":expectedPayment.trim();
        // Every same-category/type transaction in the nearest half-cycle is a
        // review candidate, regardless of amount, note or payment method.
        // Those fields only rank/display candidates; they do not hide weak matches.
        sql+="1=1 ORDER BY ABS(julianday(date)-julianday(?)),CASE WHEN amount=? THEN 0 ELSE 1 END,"+
                "CASE WHEN ?<>'' AND LOWER(TRIM(COALESCE(note,'')))=LOWER(TRIM(?)) THEN 0 ELSE 1 END,"+
                "CASE WHEN ?<>'' AND COALESCE(payment,'')=? THEN 0 ELSE 1 END,ABS(amount-?),date,_id LIMIT 100";
        args.add(due.toString());args.add(String.valueOf(amount));
        args.add(note);args.add(note);
        args.add(payment);args.add(payment);args.add(String.valueOf(amount));

        List<ContentValues> matches=new ArrayList<>();
        try(Cursor c=database.rawQuery(sql,args.toArray(new String[0]))) {
            while(c.moveToNext()) {
                LocalDate paid;
                try { paid=LocalDate.parse(c.getString(1)); }
                catch(Exception invalidDate) { continue; }
                long currentDistance=Math.abs(ChronoUnit.DAYS.between(due,paid));
                if(currentDistance>halfCycleDays)continue;
                long previousDistance=Math.abs(ChronoUnit.DAYS.between(previous,paid));
                long followingDistance=Math.abs(ChronoUnit.DAYS.between(following,paid));
                // Ties are intentionally not auto-associated: the user must resolve
                // a genuinely ambiguous payment instead of risking a wrong month.
                if(currentDistance>=previousDistance||currentDistance>=followingDistance)continue;
                long paidAmount=c.getLong(2);
                // A future-dated transaction after the due date is commonly a
                // separately pre-entered upcoming payment, not a payment already
                // made. Never offer it as a past-due manual match.
                if(paid.isAfter(due)&&paid.isAfter(LocalDate.now()))continue;
                ContentValues row=new ContentValues();row.put("_id",c.getLong(0));
                row.put("date",c.getString(1));row.put("amount",c.getLong(2));
                row.put("note",c.getString(3));row.put("payment",c.getString(4));
                row.put("amount_exact",c.getLong(2)==amount?1:0);matches.add(row);
            }
        }
        return matches;
    }

    /**
     * Finds matching manual transactions for the next due date and for earlier due
     * dates that already have a recorded recurring row. Earlier matches are returned
     * as explicit replacement candidates, never as ordinary links.
     */
    private List<ContentValues> findRecurringTransactionsForDue(SQLiteDatabase database,
            long recurringId,LocalDate due,String frequency) {
        boolean monthBased="MONTHLY".equals(frequency)||"BIMONTHLY".equals(frequency)||
                "YEARLY".equals(frequency);
        LocalDate start=monthBased?due.withDayOfMonth(1):
                RecurringDates.recurringPeriodStart(due,frequency);
        LocalDate finish=monthBased?start.plusMonths(1):
                RecurringDates.recurringPeriodEnd(due,frequency);
        String expr="COALESCE(NULLIF(recurring_due,''),date)";
        List<ContentValues> rows=new ArrayList<>();
        try(Cursor c=database.rawQuery(
                "SELECT _id,date,COALESCE(note,''),amount,COALESCE(payment,''),"+expr+" AS slot " +
                        "FROM transactions WHERE recurring_id=? AND "+expr+">=? AND "+expr+"<? ORDER BY date,_id",
                new String[]{String.valueOf(recurringId),start.toString(),finish.toString()})) {
            while(c.moveToNext()) {
                ContentValues row=new ContentValues();
                row.put("_id",c.getLong(0));row.put("date",c.getString(1));
                row.put("note",c.getString(2));row.put("amount",c.getLong(3));
                row.put("payment",c.getString(4));row.put("slot",c.getString(5));
                rows.add(row);
            }
        }
        return rows;
    }

    /**
     * Shows manual matches for the next occurrence and already-recorded earlier
     * occurrences. A previous occurrence is replaceable only when exactly one
     * existing row is linked to that exact due date.
     */
    public List<ManualOccurrenceMatch> previewManualTransactionsForRecurring(long recurringId) {
        SQLiteDatabase database=getReadableDatabase();
        RecurringRule rule=recurringRule(recurringId);
        if(rule==null)throw new IllegalArgumentException("ההוראה המחזורית לא נמצאה");
        LocalDate nextDue=LocalDate.parse(rule.nextDue);
        LocalDate end=rule.endDate==null||rule.endDate.trim().isEmpty()
                ?null:LocalDate.parse(rule.endDate);

        java.util.SortedSet<LocalDate> dueDates=new java.util.TreeSet<>();
        String dueExpression="COALESCE(NULLIF(recurring_due,''),date)";
        try(Cursor c=database.rawQuery(
                "SELECT DISTINCT "+dueExpression+" FROM transactions WHERE recurring_id=? ORDER BY "+dueExpression,
                new String[]{String.valueOf(recurringId)})) {
            while(c.moveToNext()) {
                try {
                    LocalDate recordedDue=LocalDate.parse(c.getString(0));
                    if(!recordedDue.isAfter(nextDue))dueDates.add(recordedDue);
                } catch(Exception invalidDate) {
                    Log.w("BudgetDb","Ignoring invalid linked recurring date for rule "+recurringId,invalidDate);
                }
            }
        }
        dueDates.add(nextDue);
        try(Cursor pending=database.rawQuery("SELECT due_date FROM recurring_pending_reviews WHERE recurring_id=?",
                new String[]{String.valueOf(recurringId)})) {
            while(pending.moveToNext())try{dueDates.add(LocalDate.parse(pending.getString(0)));}
            catch(Exception invalid){Log.w("BudgetDb","Ignoring invalid pending review date",invalid);}
        }
        List<ManualOccurrenceMatch> out=new ArrayList<>();
        java.util.Set<Long> seenTransactions=new java.util.HashSet<>();
        for(LocalDate due:dueDates) {
            if(end!=null&&due.isAfter(end))continue;
            List<ContentValues> occupied=findRecurringTransactionsForDue(database,recurringId,due,rule.frequency);
            long replaceId=0,existingAmount=0;
            String existingDate="",existingNote="",existingPayment="";
            if(occupied.size()==1 && due.toString().equals(occupied.get(0).getAsString("slot"))) {
                replaceId=occupied.get(0).getAsLong("_id");
                existingDate=occupied.get(0).getAsString("date");
                existingNote=occupied.get(0).getAsString("note");
                existingAmount=occupied.get(0).getAsLong("amount");
                existingPayment=occupied.get(0).getAsString("payment");
            }
            for(ContentValues row:findExactManualTransactionsForDue(database,rule.type,rule.amount,
                    rule.categoryId,rule.categoryName,due,rule.frequency,parseAnchor(rule.anchorDate,rule.nextDue),rule.note,rule.payment)) {
                long transactionId=row.getAsLong("_id");
                if(!seenTransactions.add(transactionId))continue;
                out.add(new ManualOccurrenceMatch(transactionId,row.getAsString("date"),
                        row.getAsLong("amount"),row.getAsString("note"),due.toString(),
                        !occupied.isEmpty(),replaceId,existingDate,existingNote,occupied.size(),
                        existingAmount,existingPayment,row.getAsString("payment"),
                        row.getAsInteger("amount_exact")==null||row.getAsInteger("amount_exact")==1,
                        Math.abs(row.getAsLong("amount")-rule.amount)));
            }
        }
        return out;
    }

    /**
     * Links a manual transaction to the next occurrence, or explicitly replaces
     * the single already-recorded occurrence for a previous due date. The old row
     * is removed only after the caller confirms the replacement in the UI.
     */
    public void linkManualTransactionToRecurring(long recurringId,long transactionId,String dueDate) {
        linkManualTransactionToRecurring(recurringId,transactionId,dueDate,0,false);
    }

    public void linkManualTransactionToRecurring(long recurringId,long transactionId,String dueDate,
            long replaceTransactionId) {
        linkManualTransactionToRecurring(recurringId,transactionId,dueDate,replaceTransactionId,false);
    }

    /**
     * A weak same-category candidate may be linked only when the caller has just
     * obtained an explicit user confirmation that the manual transaction is the
     * same real-world payment. Existing overloads remain conservative by default.
     */
    public void linkManualTransactionToRecurring(long recurringId,long transactionId,String dueDate,
            long replaceTransactionId,boolean userConfirmedWeakCandidate) {
        SQLiteDatabase database=getWritableDatabase();
        database.beginTransaction();
        try {
            RecurringRule rule=recurringRule(recurringId);
            if(rule==null)throw new IllegalArgumentException("ההוראה המחזורית לא נמצאה");
            LocalDate due;
            try { due=LocalDate.parse(dueDate); }
            catch(Exception invalid) { throw new IllegalArgumentException("מועד החיוב אינו תקין"); }
            LocalDate nextDue=LocalDate.parse(rule.nextDue);
            boolean pendingReview=hasPendingRecurringReview(database,recurringId,due);
            if(!due.equals(nextDue) && !pendingReview && (replaceTransactionId<=0 || due.isAfter(nextDue)))
                throw new IllegalStateException("מועד החיוב השתנה. רענן את הרשימה ונסה שוב.");
            if(rule.endDate!=null&&!rule.endDate.trim().isEmpty()&&due.isAfter(LocalDate.parse(rule.endDate)))
                throw new IllegalStateException("ההוראה הסתיימה לפני מועד החיוב שנבחר.");

            List<ContentValues> occupied=findRecurringTransactionsForDue(
                    database,recurringId,due,rule.frequency);
            if(replaceTransactionId>0) {
                if(occupied.size()!=1 ||
                        occupied.get(0).getAsLong("_id")!=replaceTransactionId ||
                        !due.toString().equals(occupied.get(0).getAsString("slot")))
                    throw new IllegalStateException("התנועה המחזורית הקיימת השתנתה או שמספר תנועות משויכות לאותו מועד. לא בוצעו שינויים.");
                if(hasRecurringChargeInPeriod(database,recurringId,due,rule.frequency,replaceTransactionId))
                    throw new IllegalStateException("קיימת יותר מתנועה מחזורית אחת בתקופה הזו. לא בוצעו שינויים.");
            } else if(!occupied.isEmpty() ||
                    hasRecurringChargeInPeriod(database,recurringId,due,rule.frequency,-1)) {
                throw new IllegalStateException("כבר קיים חיוב משויך למועד הזה. כדי למנוע כפילות, יש לבחור במפורש החלפה של התנועה הקיימת.");
            }

            boolean candidateFound=false,meaningfulCandidate=false;
            for(ContentValues row:findExactManualTransactionsForDue(database,rule.type,rule.amount,
                    rule.categoryId,rule.categoryName,due,rule.frequency,parseAnchor(rule.anchorDate,rule.nextDue),rule.note,rule.payment)) {
                if(row.getAsLong("_id")==transactionId) {
                    candidateFound=true;
                    meaningfulCandidate=isMeaningfulManualCandidate(row,rule.amount,rule.note);
                    break;
                }
            }
            if(!candidateFound)
                throw new IllegalStateException("התנועה אינה מתאימה עוד למועד החיוב. בדוק את הסכום, הקטגוריה והתאריך.");
            if(!meaningfulCandidate&&!userConfirmedWeakCandidate)
                throw new IllegalStateException("התנועה היא מועמדת חלשה. כדי לקשר אותה יש להציג ולאשר במפורש את סכום ההוראה ואת סכום התנועה הידנית.");

            if(replaceTransactionId>0) {
                int removed=database.delete("transactions","_id=? AND recurring_id=?",
                        new String[]{String.valueOf(replaceTransactionId),String.valueOf(recurringId)});
                if(removed!=1)
                    throw new IllegalStateException("לא ניתן להחליף את התנועה המחזורית הקיימת. לא בוצעו שינויים.");
            }

            ContentValues link=new ContentValues();
            link.put("recurring_id",recurringId);
            link.put("recurring_due",due.toString());
            int changed=database.update("transactions",link,
                    "_id=? AND recurring_id=0",new String[]{String.valueOf(transactionId)});
            if(changed!=1)throw new IllegalStateException("התנועה כבר קושרה להוראה אחרת או השתנתה.");
            database.delete("recurring_pending_reviews","recurring_id=? AND due_date=?",new String[]{String.valueOf(recurringId),due.toString()});
            if(!rule.active&&"REVIEW".equals(rule.pauseReason))
                completeAutomaticReviewDecision(database,rule,due);
            database.setTransactionSuccessful();
        } finally {
            database.endTransaction();
        }
    }

    /**
     * Summarizes all unprocessed due dates before a paused rule is reactivated.
     * Manual transactions matching a due period are exposed for review and are
     * never silently duplicated by the catch-up operation.
     */
    private boolean hasPendingRecurringReview(SQLiteDatabase database,long recurringId,LocalDate due) {
        try(Cursor c=database.rawQuery("SELECT 1 FROM recurring_pending_reviews WHERE recurring_id=? AND due_date=? LIMIT 1",
                new String[]{String.valueOf(recurringId),due.toString()})){return c.moveToFirst();}
    }
    private void addPendingRecurringReview(SQLiteDatabase database,long recurringId,LocalDate due,int candidateCount) {
        ContentValues pending=new ContentValues();pending.put("recurring_id",recurringId);pending.put("due_date",due.toString());
        pending.put("created_at",LocalDate.now().toString());pending.put("candidate_count",candidateCount);
        database.insertWithOnConflict("recurring_pending_reviews",null,pending,SQLiteDatabase.CONFLICT_IGNORE);
    }

    private boolean hasPendingRecurringReviewForRule(SQLiteDatabase database,long recurringId) {
        try(Cursor c=database.rawQuery("SELECT 1 FROM recurring_pending_reviews WHERE recurring_id=? LIMIT 1",
                new String[]{String.valueOf(recurringId)})) {
            return c.moveToFirst();
        }
    }

    /**
     * Queues missed slots during database migration rather than letting the first
     * background processing pass create all overdue charges automatically.
     */
    private LocalDate queueOverdueRecurringReviews(SQLiteDatabase database,long recurringId,
            String frequency,LocalDate anchor,LocalDate firstDue,LocalDate endDate) {
        String savedStart=null;
        try(Cursor c=database.rawQuery("SELECT value FROM settings WHERE key='data_start_date'",null)) {
            if(c.moveToFirst())savedStart=c.getString(0);
        }
        LocalDate dataStart=null;
        try {
            if(savedStart!=null&&!savedStart.trim().isEmpty())dataStart=LocalDate.parse(savedStart);
        } catch(Exception invalidSavedStart) { dataStart=null; }
        if(dataStart==null) {
            try(Cursor c=database.rawQuery("SELECT date FROM transactions ORDER BY _id ASC LIMIT 1",null)) {
                if(c.moveToFirst()) {
                    try { dataStart=LocalDate.parse(c.getString(0)); }
                    catch(Exception invalidFirstDate) { dataStart=LocalDate.now(); }
                }
            }
        }
        if(dataStart==null)dataStart=LocalDate.now();
        LocalDate due=firstDue;
        int advanced=0;
        while(due.isBefore(dataStart)&&(endDate==null||!due.isAfter(endDate))) {
            if(++advanced>MAX_RECURRENCE_ADVANCES_PER_RULE)
                throw new IllegalStateException("Recurring migration exceeds its schedule safety limit");
            LocalDate following=nextDate(due,frequency,anchor);
            if(!following.isAfter(due))throw new IllegalStateException("Recurring schedule did not advance");
            due=following;
        }
        int examined=0;
        while(!due.isAfter(LocalDate.now())&&(endDate==null||!due.isAfter(endDate))) {
            if(++examined>MAX_RECURRING_CATCH_UP_PER_RULE)
                throw new IllegalStateException("Recurring migration has too many overdue slots to review");
            if(!hasRecurringChargeInPeriod(database,recurringId,due,frequency,-1))
                addPendingRecurringReview(database,recurringId,due,0);
            LocalDate following=nextDate(due,frequency,anchor);
            if(!following.isAfter(due))throw new IllegalStateException("Recurring schedule did not advance");
            due=following;
        }
        return due;
    }

    /**
     * Completes a migrated automatic-pause decision without silently creating charges
     * for later overdue slots. Any remaining missed, unrecorded slots become explicit
     * decisions in the same pending-review list before the rule can resume.
     */
    private void completeAutomaticReviewDecision(SQLiteDatabase database,RecurringRule rule,
            LocalDate resolvedDue) {
        if(hasPendingRecurringReviews(rule.id))return;
        LocalDate next=LocalDate.parse(rule.nextDue);
        LocalDate anchor=parseAnchor(rule.anchorDate,rule.nextDue);
        if(!next.isAfter(resolvedDue))next=nextDate(resolvedDue,rule.frequency,anchor);
        LocalDate today=LocalDate.now();
        LocalDate end=rule.endDate==null||rule.endDate.trim().isEmpty()
                ?null:LocalDate.parse(rule.endDate);
        String savedStart=getSetting("data_start_date","");
        LocalDate dataStart=(savedStart==null||savedStart.trim().isEmpty())&&!hasAnyTransaction(database)
                ?LocalDate.MIN:LocalDate.parse(dataStartDate());
        int advanced=0;
        while(next.isBefore(dataStart)&&(end==null||!next.isAfter(end))) {
            if(++advanced>MAX_RECURRENCE_ADVANCES_PER_RULE)
                throw new IllegalStateException("Recurring review exceeds its schedule safety limit");
            LocalDate following=nextDate(next,rule.frequency,anchor);
            if(!following.isAfter(next))throw new IllegalStateException("Recurring schedule did not advance");
            next=following;
        }
        int examined=0;
        while(!next.isAfter(today)&&(end==null||!next.isAfter(end))) {
            if(++examined>MAX_RECURRING_CATCH_UP_PER_RULE)
                throw new IllegalStateException("נמצאו יותר מדי מועדים שהוחמצו. יש לבדוק את ההוראה.");
            if(!hasRecurringChargeInPeriod(database,rule.id,next,rule.frequency,-1))
                addPendingRecurringReview(database,rule.id,next,0);
            LocalDate following=nextDate(next,rule.frequency,anchor);
            if(!following.isAfter(next))throw new IllegalStateException("Recurring schedule did not advance");
            next=following;
        }
        boolean pending=hasPendingRecurringReviews(rule.id);
        boolean ended=end!=null&&next.isAfter(end);
        ContentValues update=new ContentValues();
        update.put("next_due",next.toString());
        update.put("active",pending||ended?0:1);
        update.put("pause_reason",pending?"REVIEW":(ended?"ENDED":"NONE"));
        database.update("recurring",update,"_id=?",new String[]{String.valueOf(rule.id)});
    }
    public List<RecurringPendingReview> pendingRecurringReviews() {
        List<RecurringPendingReview> out=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery(
                "SELECT p.recurring_id,p.due_date,r.amount,r.category_name,COALESCE(r.note,''),r.frequency,r.active,p.candidate_count,"+
                        "CASE WHEN EXISTS (SELECT 1 FROM transactions t WHERE t.recurring_id=p.recurring_id "+
                        "AND COALESCE(NULLIF(t.recurring_due,''),t.date)=p.due_date) THEN 1 ELSE 0 END "+
                        "FROM recurring_pending_reviews p JOIN recurring r ON r._id=p.recurring_id ORDER BY p.due_date,p.recurring_id",null)) {
            while(c.moveToNext())out.add(new RecurringPendingReview(c.getLong(0),c.getString(1),c.getLong(2),
                    c.getString(3),c.getString(4),c.getString(5),c.getInt(6)==1,c.getInt(7)<0,c.getInt(8)==1));
        }
        return out;
    }

    public int pendingRecurringReviewCount() {
        try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM recurring_pending_reviews",null)){return c.moveToFirst()?c.getInt(0):0;}
    }

    public boolean shouldPromptInactiveOverdueRecurringReview() {
        if(!"1".equals(getSetting("runtime_inactive_overdue_review_pending","0")))return false;
        try(Cursor c=getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM recurring r WHERE r.active=0 AND r.pause_reason='USER' AND r.next_due<=? "+
                        "AND (r.end_date IS NULL OR TRIM(r.end_date)='' OR r.next_due<=r.end_date) "+
                        "AND NOT EXISTS (SELECT 1 FROM recurring_pending_reviews p WHERE p.recurring_id=r._id)",
                new String[]{LocalDate.now().toString()})) {
            if(c.moveToFirst()&&c.getInt(0)>0)return true;
        }
        acknowledgeInactiveOverdueRecurringReview();
        return false;
    }

    public String inactiveOverdueRecurringReviewMessage() {
        StringBuilder message=new StringBuilder(
                "נמצאו הוראות מחזוריות מושהות שמועד החיוב הבא שלהן כבר עבר. "+
                "ייתכן שההוראות הושהו בכוונה, וייתכן שההשהיה קשורה לשחזור גיבוי ישן. "+
                "לא הפעלנו אותן ולא יצרנו מהן חיובים. בדוק את הרשימה והפעל רק הוראות שברצונך לחדש.");
        int shown=0,total=0;
        try(Cursor c=getReadableDatabase().rawQuery(
                "SELECT category_name,COALESCE(note,''),amount,next_due FROM recurring r "+
                        "WHERE active=0 AND pause_reason='USER' AND next_due<=? "+
                        "AND (end_date IS NULL OR TRIM(end_date)='' OR next_due<=end_date) "+
                        "AND NOT EXISTS (SELECT 1 FROM recurring_pending_reviews p WHERE p.recurring_id=r._id) "+
                        "ORDER BY next_due,_id",
                new String[]{LocalDate.now().toString()})) {
            while(c.moveToNext()) {
                total++;
                if(shown>=12)continue;
                String label=c.getString(1)==null||c.getString(1).trim().isEmpty()
                        ?c.getString(0):c.getString(1).trim();
                message.append("\n\n").append(label).append(" · ")
                        .append(String.format(java.util.Locale.US,"%.2f ₪",c.getLong(2)/100.0))
                        .append(" · מועד הבא: ").append(DateFormats.display(c.getString(3)));
                shown++;
            }
        }
        if(total>shown)message.append("\n\nועוד ").append(total-shown).append(" הוראות.");
        return message.toString();
    }

    public void acknowledgeInactiveOverdueRecurringReview() {
        setSetting("runtime_inactive_overdue_review_pending","0");
    }

    /** Keeps an ambiguous legacy-backup instruction paused until the user decides. */
    public void dismissRestoredPausedReview(long recurringId) {
        SQLiteDatabase database=getWritableDatabase();database.beginTransaction();
        try {
            RecurringRule rule=recurringRule(recurringId);
            if(rule==null)throw new IllegalArgumentException("ההוראה המחזורית לא נמצאה");
            int removed=database.delete("recurring_pending_reviews",
                    "recurring_id=? AND candidate_count<0",
                    new String[]{String.valueOf(recurringId)});
            if(removed!=1)throw new IllegalStateException("ההוראה אינה ממתינה לבדיקת שחזור.");
            ContentValues keepPaused=new ContentValues();
            keepPaused.put("active",0);keepPaused.put("pause_reason","USER");
            database.update("recurring",keepPaused,"_id=?",new String[]{String.valueOf(recurringId)});
            database.setTransactionSuccessful();
        } finally { database.endTransaction(); }
    }

    /** Skips one reviewed due date without inserting a transaction or pausing the rule. */
    public void skipPendingRecurringReview(long recurringId,String dueText) {
        SQLiteDatabase database=getWritableDatabase();database.beginTransaction();
        try {
            RecurringRule rule=recurringRule(recurringId);
            if(rule==null)throw new IllegalArgumentException("ההוראה המחזורית לא נמצאה");
            LocalDate due=LocalDate.parse(dueText);
            try(Cursor c=database.rawQuery(
                    "SELECT candidate_count FROM recurring_pending_reviews WHERE recurring_id=? AND due_date=?",
                    new String[]{String.valueOf(recurringId),due.toString()})) {
                if(!c.moveToFirst())throw new IllegalStateException("המועד כבר אינו ממתין להחלטה.");
                if(c.getInt(0)<0)throw new IllegalStateException("יש לטפל קודם בהחלטת השחזור של ההוראה.");
            }
            if(hasRecurringChargeInPeriod(database,recurringId,due,rule.frequency,-1))
                throw new IllegalStateException("כבר נרשם חיוב למועד הזה. יש לבחור להשאיר אותו או להחליף אותו במפורש.");
            database.delete("recurring_pending_reviews",
                    "recurring_id=? AND due_date=? AND candidate_count>=0",
                    new String[]{String.valueOf(recurringId),due.toString()});
            if(!rule.active&&"REVIEW".equals(rule.pauseReason))
                completeAutomaticReviewDecision(database,rule,due);
            database.setTransactionSuccessful();
        } finally { database.endTransaction(); }
    }

    /** Returns the unique linked occurrence for an exact due date, or zero when absent. */
    public long recurringOccurrenceIdForDue(long recurringId,String dueDate) {
        RecurringRule rule=recurringRule(recurringId);
        if(rule==null)throw new IllegalArgumentException("ההוראה המחזורית לא נמצאה");
        LocalDate due=LocalDate.parse(dueDate);
        List<ContentValues> rows=findRecurringTransactionsForDue(
                getReadableDatabase(),recurringId,due,rule.frequency);
        long found=0;
        for(ContentValues row:rows) {
            if(!due.toString().equals(row.getAsString("slot")))continue;
            if(found>0)throw new IllegalStateException(
                    "נמצאו כמה חיובים מחזוריים לאותו מועד. לא ניתן להחליף אוטומטית.");
            found=row.getAsLong("_id");
        }
        return found;
    }

    /** Returns the persisted amount for an exact transaction row. */
    public long transactionAmountById(long transactionId) {
        if(transactionId<=0)throw new IllegalArgumentException("מזהה התנועה אינו תקין");
        try(Cursor c=getReadableDatabase().rawQuery(
                "SELECT amount FROM transactions WHERE _id=? LIMIT 1",
                new String[]{String.valueOf(transactionId)})) {
            if(!c.moveToFirst())throw new IllegalStateException("התנועה שאמורה להיות מוחלפת כבר אינה קיימת.");
            return c.getLong(0);
        }
    }

    public boolean hasPendingRecurringReviews(long recurringId) {
        try(Cursor c=getReadableDatabase().rawQuery(
                "SELECT 1 FROM recurring_pending_reviews WHERE recurring_id=? LIMIT 1",
                new String[]{String.valueOf(recurringId)})) { return c.moveToFirst(); }
    }

    public boolean hasUnpostedPendingRecurringReviews(long recurringId) {
        try(Cursor c=getReadableDatabase().rawQuery(
                "SELECT 1 FROM recurring_pending_reviews p WHERE p.recurring_id=? AND "+
                        "(p.candidate_count<0 OR NOT EXISTS (SELECT 1 FROM transactions t "+
                        "WHERE t.recurring_id=p.recurring_id AND "+
                        "COALESCE(NULLIF(t.recurring_due,''),t.date)=p.due_date)) LIMIT 1",
                new String[]{String.valueOf(recurringId)})) {
            return c.moveToFirst();
        }
    }

    public boolean isMeaningfulManualCandidate(long recurringId,long transactionId) {
        RecurringRule rule=recurringRule(recurringId);
        if(rule==null)return false;
        String categoryFilter=rule.categoryId>0?"category_id=?":"category_name=?";
        String categoryValue=rule.categoryId>0?String.valueOf(rule.categoryId):rule.categoryName;
        try(Cursor c=getReadableDatabase().rawQuery(
                "SELECT amount,COALESCE(note,'') FROM transactions WHERE _id=? AND recurring_id=0 "+
                        "AND type=? AND "+categoryFilter+" LIMIT 1",
                new String[]{String.valueOf(transactionId),rule.type,categoryValue==null?"":categoryValue})) {
            if(!c.moveToFirst())return false;
            ContentValues candidate=new ContentValues();
            candidate.put("amount",c.getLong(0));candidate.put("note",c.getString(1));
            return isMeaningfulManualCandidate(candidate,rule.amount,rule.note);
        }
    }

    public List<ManualOccurrenceMatch> previewManualTransactionsForDue(long recurringId,String dueText) {
        RecurringRule rule=recurringRule(recurringId);if(rule==null)throw new IllegalArgumentException("ההוראה המחזורית לא נמצאה");
        LocalDate due=LocalDate.parse(dueText),anchor=parseAnchor(rule.anchorDate,rule.nextDue);
        List<ManualOccurrenceMatch> out=new ArrayList<>();
        for(ContentValues row:findExactManualTransactionsForDue(getReadableDatabase(),rule.type,rule.amount,
                rule.categoryId,rule.categoryName,due,rule.frequency,anchor,rule.note,rule.payment)) {
            long actual=row.getAsLong("amount");
            out.add(new ManualOccurrenceMatch(row.getAsLong("_id"),row.getAsString("date"),actual,row.getAsString("note"),
                    due.toString(),false,0,"","",0,0,"",row.getAsString("payment"),
                    actual==rule.amount,Math.abs(actual-rule.amount)));
        }
        return out;
    }
    public void resolvePendingRecurringReviewAsSeparate(long recurringId,String dueText) {
        SQLiteDatabase database=getWritableDatabase();database.beginTransaction();
        try {
            RecurringRule rule=recurringRule(recurringId);
            if(rule==null)throw new IllegalArgumentException("ההוראה המחזורית לא נמצאה");
            LocalDate due=LocalDate.parse(dueText);
            if(!hasPendingRecurringReview(database,recurringId,due))
                throw new IllegalStateException("המועד כבר אינו ממתין להחלטה. רענן את המסך.");
            if(rule.endDate!=null&&!rule.endDate.trim().isEmpty()&&due.isAfter(LocalDate.parse(rule.endDate)))
                throw new IllegalStateException("ההוראה הסתיימה לפני מועד החיוב הזה.");
            long existingOccurrence=recurringOccurrenceIdForDue(recurringId,due.toString());
            if(existingOccurrence>0) {
                // Keep both transactions and clear only the warning. Do not create
                // another recurring row if the scheduled charge already exists.
                database.delete("recurring_pending_reviews","recurring_id=? AND due_date=?",
                        new String[]{String.valueOf(recurringId),due.toString()});
                if(!rule.active&&"REVIEW".equals(rule.pauseReason))
                    completeAutomaticReviewDecision(database,rule,due);
                database.setTransactionSuccessful();
                return;
            }
            if(hasRecurringChargeInPeriod(database,recurringId,due,rule.frequency,-1))
                throw new IllegalStateException("כבר קיים חיוב מחזורי בתקופת החיוב הזו. לא נוצרה תנועה נוספת.");
            long inserted=addTransaction(rule.type,rule.amount,rule.categoryId,rule.categoryName,rule.categoryIcon,
                    rule.note,due.toString(),rule.payment,recurringId,due.toString());
            if(inserted<=0)throw new IllegalStateException("לא ניתן לרשום את החיוב הנפרד.");
            database.delete("recurring_pending_reviews","recurring_id=? AND due_date=?",
                    new String[]{String.valueOf(recurringId),due.toString()});
            if(!rule.active&&"REVIEW".equals(rule.pauseReason))
                completeAutomaticReviewDecision(database,rule,due);
            database.setTransactionSuccessful();
        } finally { database.endTransaction(); }
    }

    public RecurringActivationPreview previewRecurringActivation(long id) {
        SQLiteDatabase database=getReadableDatabase();
        RecurringRule rule=recurringRule(id);
        if(rule==null)throw new IllegalArgumentException("ההוראה המחזורית לא נמצאה");
        LocalDate today=LocalDate.now();
        LocalDate due=LocalDate.parse(rule.nextDue);
        due=earliestRestoreReviewDue(database,id,due);
        LocalDate anchor=RecurringDates.alignAnchorToCurrentDue(due,rule.frequency,
                parseAnchor(rule.anchorDate,rule.nextDue));
        LocalDate end=rule.endDate==null||rule.endDate.trim().isEmpty()
                ?null:LocalDate.parse(rule.endDate);
        String savedStart=getSetting("data_start_date","");
        LocalDate dataStart=(savedStart==null||savedStart.trim().isEmpty())&&!hasAnyTransaction(database)
                ?LocalDate.MIN:LocalDate.parse(dataStartDate());
        int skippedBeforeStart=0;
        while(due.isBefore(dataStart)) {
            if(++skippedBeforeStart>MAX_RECURRENCE_ADVANCES_PER_RULE)
                throw new IllegalStateException("Recurring activation exceeds its safety limit");
            LocalDate following=nextDate(due,rule.frequency,anchor);
            if(!following.isAfter(due))throw new IllegalStateException("Recurring schedule did not advance");
            due=following;
        }
        int overdue=0,alreadyRecorded=0,missing=0,manualReviewDueCount=0;
        long missingTotalAmount=0;
        List<ManualOccurrenceMatch> manualMatches=new ArrayList<>();
        while(!due.isAfter(today)&&(end==null||!due.isAfter(end))) {
            if(++overdue>MAX_RECURRING_CATCH_UP_PER_RULE)
                throw new IllegalStateException("נמצאו יותר מדי מועדי חיוב שהוחמצו. יש לבדוק את ההוראה לפני הפעלתה.");
            if(hasRecurringChargeInPeriod(database,id,due,rule.frequency,-1)) {
                alreadyRecorded++;
            } else {
                List<ContentValues> matches=findManualTransactionsForDue(database,rule.type,
                        rule.amount,rule.categoryId,rule.categoryName,due,rule.frequency,anchor,rule.note,rule.payment);
                List<ContentValues> meaningful=meaningfulManualCandidates(matches,rule.amount,rule.note);
                if(meaningful.isEmpty()) {
                    missing++;
                    missingTotalAmount+=rule.amount;
                } else {
                    manualReviewDueCount++;
                    for(ContentValues match:meaningful)
                        manualMatches.add(new ManualOccurrenceMatch(
                                match.getAsLong("_id"),match.getAsString("date"),
                                match.getAsLong("amount"),match.getAsString("note"),due.toString()));
                }
            }
            LocalDate following=nextDate(due,rule.frequency,anchor);
            if(!following.isAfter(due))throw new IllegalStateException("Recurring schedule did not advance");
            due=following;
        }
        return new RecurringActivationPreview(overdue,missing,alreadyRecorded,
                manualReviewDueCount,manualMatches,missingTotalAmount,due.toString());
    }

    /**
     * Reactivates a rule only after an explicit choice about past-due occurrences.
     * When registerMissing is true, only unrecorded slots without a matching manual
     * candidate are generated. Dates with manual candidates remain individually reviewable.
     * When false, overdue slots without manual candidates are skipped; candidate dates
     * remain pending for an individual user decision.
     */
    public RecurringActivationResult reactivateRecurring(long id,boolean registerMissing) {
        SQLiteDatabase database=getWritableDatabase();
        database.beginTransaction();
        try {
            RecurringRule rule=recurringRule(id);
            if(rule==null)throw new IllegalArgumentException("ההוראה המחזורית לא נמצאה");
            LocalDate due=LocalDate.parse(rule.nextDue);
            due=earliestRestoreReviewDue(database,id,due);
            database.delete("recurring_pending_reviews","recurring_id=? AND candidate_count<0",
                    new String[]{String.valueOf(id)});
            LocalDate today=LocalDate.now();
            LocalDate anchor=RecurringDates.alignAnchorToCurrentDue(due,rule.frequency,
                    parseAnchor(rule.anchorDate,rule.nextDue));
            LocalDate end=rule.endDate==null||rule.endDate.trim().isEmpty()
                    ?null:LocalDate.parse(rule.endDate);
            String savedStart=getSetting("data_start_date","");
            LocalDate dataStart=(savedStart==null||savedStart.trim().isEmpty())&&!hasAnyTransaction(database)
                    ?LocalDate.MIN:LocalDate.parse(dataStartDate());
            int skippedBeforeStart=0;
            while(due.isBefore(dataStart)) {
                if(++skippedBeforeStart>MAX_RECURRENCE_ADVANCES_PER_RULE)
                    throw new IllegalStateException("Recurring activation exceeds its safety limit");
                LocalDate following=nextDate(due,rule.frequency,anchor);
                if(!following.isAfter(due))throw new IllegalStateException("Recurring schedule did not advance");
                due=following;
            }
            int overdue=0,created=0,manualMatches=0,alreadyRecorded=0,skipped=0;
            while(!due.isAfter(today)&&(end==null||!due.isAfter(end))) {
                if(++overdue>MAX_RECURRING_CATCH_UP_PER_RULE)
                    throw new IllegalStateException("נמצאו יותר מדי מועדי חיוב שהוחמצו. לא בוצעו שינויים.");
                if(hasRecurringChargeInPeriod(database,id,due,rule.frequency,-1)) {
                    alreadyRecorded++;
                } else if(hasPendingRecurringReview(database,id,due)) {
                    // A saved pending decision must remain visible after reactivation.
                } else {
                    List<ContentValues> matches=findManualTransactionsForDue(database,rule.type,
                            rule.amount,rule.categoryId,rule.categoryName,due,rule.frequency,anchor,
                            rule.note,rule.payment);
                    List<ContentValues> meaningful=meaningfulManualCandidates(matches,rule.amount,rule.note);
                    if(!meaningful.isEmpty()) {
                        manualMatches++;
                        addPendingRecurringReview(database,id,due,meaningful.size());
                    } else if(registerMissing) {
                        long inserted=addTransaction(rule.type,rule.amount,rule.categoryId,
                                rule.categoryName,rule.categoryIcon,rule.note,due.toString(),
                                rule.payment,id,due.toString());
                        if(inserted<=0)throw new IllegalStateException("לא ניתן ליצור חיוב חסר");
                        created++;
                    } else {
                        skipped++;
                    }
                }
                LocalDate following=nextDate(due,rule.frequency,anchor);
                if(!following.isAfter(due))throw new IllegalStateException("Recurring schedule did not advance");
                due=following;
            }
            boolean ended=end!=null&&due.isAfter(end);
            ContentValues update=new ContentValues();
            update.put("active",ended?0:1);
            update.put("pause_reason",ended?"ENDED":"NONE");
            update.put("next_due",due.toString());
            update.put("anchor_date",anchor.toString());
            if(database.update("recurring",update,"_id=?",
                    new String[]{String.valueOf(id)})!=1)
                throw new IllegalStateException("לא ניתן לעדכן את מצב ההוראה");
            database.setTransactionSuccessful();
            return new RecurringActivationResult(overdue,created,manualMatches,
                    alreadyRecorded,skipped,ended,due.toString());
        } finally {
            database.endTransaction();
        }
    }

    /** Backward-compatible state setter. Reactivation skips past-due slots safely. */
    public boolean toggleRecurring(long id,boolean active) {
        if(active) {
            RecurringActivationResult result=reactivateRecurring(id,false);
            return result.manualMatches>0;
        }
        ContentValues values=new ContentValues();values.put("active",0);values.put("pause_reason","USER");
        getWritableDatabase().update("recurring",values,"_id=?",
                new String[]{String.valueOf(id)});
        return false;
    }

    /**
     * Delete the recurring instruction but preserve its recorded occurrences as
     * ordinary transactions. This keeps the financial history while allowing a
     * former occurrence to be converted into a new recurring instruction.
     */
    public void deleteRecurring(long id) {
        SQLiteDatabase database=getWritableDatabase();
        database.beginTransaction();
        try {
            ContentValues detached=new ContentValues();
            detached.put("recurring_id",0);
            detached.putNull("recurring_due");
            database.update("transactions",detached,"recurring_id=?",
                    new String[]{String.valueOf(id)});
            database.delete("recurring_pending_reviews","recurring_id=?",new String[]{String.valueOf(id)});
            database.delete("recurring","_id=?",new String[]{String.valueOf(id)});
            database.setTransactionSuccessful();
        } finally {
            database.endTransaction();
        }
    }

    private void repairLegacyRecurringFrequencyTransitions(SQLiteDatabase database) {
        List<ContentValues> rows=new ArrayList<>();
        try(Cursor c=database.rawQuery("SELECT _id,frequency,start_date,anchor_date,next_due,schedule_start_date,end_date,active FROM recurring WHERE frequency IN ('YEARLY','BIMONTHLY')",null)){
            while(c.moveToNext()){
                ContentValues v=new ContentValues();v.put("_id",c.getLong(0));v.put("frequency",c.getString(1));
                v.put("start_date",c.getString(2));v.put("anchor_date",c.getString(3));v.put("next_due",c.getString(4));
                v.put("schedule_start_date",c.getString(5));v.put("end_date",c.getString(6));v.put("active",c.getInt(7));rows.add(v);
            }
        }
        int repaired=0;
        for(ContentValues row:rows){
            String startText=row.getAsString("start_date"),anchorText=row.getAsString("anchor_date"),nextText=row.getAsString("next_due");
            if(startText==null||anchorText==null||nextText==null||!nextText.equals(row.getAsString("schedule_start_date")))continue;
            LocalDate originalStart,anchor,storedNext;
            try{originalStart=LocalDate.parse(startText);anchor=LocalDate.parse(anchorText);storedNext=LocalDate.parse(nextText);}
            catch(Exception invalid){continue;}
            if(!anchor.isAfter(originalStart))continue;
            String frequency=row.getAsString("frequency");
            LocalDate expectedNext=RecurringDates.next(anchor,frequency,anchor);
            if(!storedNext.equals(expectedNext))continue;

            long id=row.getAsLong("_id");
            String dueExpression="COALESCE(NULLIF(recurring_due,''),date)";
            String latestBeforeAnchor=null;
            try(Cursor c=database.rawQuery("SELECT MAX("+dueExpression+") FROM transactions WHERE recurring_id=? AND "+
                    dueExpression+"<? AND "+dueExpression+"<=?",
                    new String[]{String.valueOf(id),anchor.toString(),LocalDate.now().toString()})){
                if(c.moveToFirst()&&!c.isNull(0))latestBeforeAnchor=c.getString(0);
            }
            if(latestBeforeAnchor==null||latestBeforeAnchor.trim().isEmpty())continue;
            try(Cursor c=database.rawQuery("SELECT 1 FROM transactions WHERE recurring_id=? AND "+
                    dueExpression+"=? LIMIT 1",new String[]{String.valueOf(id),anchor.toString()})){
                if(c.moveToFirst())continue;
            }

            // Keep the repaired anchor intact. An overdue migrated slot is paused
            // until the user checks whether it was already entered manually.
            LocalDate corrected=anchor;
            ContentValues update=new ContentValues();
            update.put("anchor_date",anchor.toString());update.put("next_due",corrected.toString());
            update.put("schedule_start_date",corrected.toString());
            boolean reviewBeforeCatchUp=row.getAsInteger("active")==1&&
                    !corrected.isAfter(LocalDate.now());
            if(reviewBeforeCatchUp) {
                update.put("active",0);update.put("pause_reason","REVIEW");
                addPendingRecurringReview(database,id,corrected,0);
                putSetting(database,"runtime_recurring_repair_review_pending","1");
            }
            String end=row.getAsString("end_date");
            if(row.getAsInteger("active")==1&&end!=null&&!end.trim().isEmpty()&&
                    corrected.isAfter(LocalDate.parse(end)))update.put("active",0);
            database.update("recurring",update,"_id=?",new String[]{String.valueOf(id)});
            reconcileFutureTransactionsForNewFrequency(database,id,corrected,frequency,anchor);
            repaired++;
        }
        if(repaired>0)Log.i("BudgetDb","Repaired "+repaired+" legacy annual/bimonthly recurring rule(s)");
    }
    /**
     * A repaired or restored annual/bimonthly rule may have overdue slots that the
     * user already entered manually without linking them to the rule. Before the
     * recurring processor can catch those slots up, pause any rule whose due periods
     * contain a matching manual transaction and request an explicit review.
     */
    private void pauseAmbiguousOverdueRecurringRules(SQLiteDatabase database) {
        LocalDate today=LocalDate.now();
        List<ContentValues> candidates=new ArrayList<>();
        try(Cursor c=database.rawQuery(
                "SELECT _id,type,amount,category_id,category_name,COALESCE(note,''),frequency,next_due,anchor_date,end_date " +
                        "FROM recurring WHERE active=1 AND frequency IN ('YEARLY','BIMONTHLY') ORDER BY _id",null)) {
            while(c.moveToNext()) {
                ContentValues row=new ContentValues();
                row.put("id",c.getLong(0));row.put("type",c.getString(1));row.put("amount",c.getLong(2));
                row.put("category_id",c.getLong(3));row.put("category_name",c.getString(4));
                row.put("note",c.getString(5));row.put("frequency",c.getString(6));
                row.put("next_due",c.getString(7));row.put("anchor_date",c.getString(8));
                row.put("end_date",c.getString(9));candidates.add(row);
            }
        }
        boolean reviewNeeded=false;
        List<String> reviewDetails=new ArrayList<>();
        for(ContentValues row:candidates) {
            long id=row.getAsLong("id");String type=row.getAsString("type"),frequency=row.getAsString("frequency");
            long amount=row.getAsLong("amount"),categoryId=row.getAsLong("category_id");
            String categoryLabel=row.getAsString("category_name");
            if(categoryLabel==null||categoryLabel.trim().isEmpty())categoryLabel="קטגוריה לא ידועה";
            String noteLabel=row.getAsString("note");
            if(noteLabel==null||noteLabel.trim().isEmpty())noteLabel="ללא תיאור";
            String label=categoryLabel+" · תיאור: "+noteLabel.trim();

            // Preserve warnings for manual/recurring duplicate pairs already recorded
            // in completed periods. These do not pause future recurring charges.
            try(Cursor duplicates=database.rawQuery(
                    "SELECT manual.date,COALESCE(manual.note,'')," +
                            "COALESCE(NULLIF(generated.recurring_due,''),generated.date) " +
                            "FROM transactions generated JOIN transactions manual ON " +
                            "manual.recurring_id=0 AND manual.type=generated.type AND " +
                            "manual.amount=generated.amount AND manual.category_id=generated.category_id AND " +
                            "substr(manual.date,1,7)=substr(COALESCE(NULLIF(generated.recurring_due,''),generated.date),1,7) " +
                            "WHERE generated.recurring_id=? AND " +
                            "COALESCE(NULLIF(generated.recurring_due,''),generated.date)<=? " +
                            "ORDER BY generated.date,manual.date LIMIT 100",
                    new String[]{String.valueOf(id),today.toString()})) {
                while(duplicates.moveToNext()) {
                    String manualNote=duplicates.getString(1);
                    if(manualNote==null||manualNote.trim().isEmpty())manualNote="ללא תיאור";
                    reviewDetails.add(label+" — "+String.format(java.util.Locale.US,"%.2f",amount/100.0)+
                            " ₪ — חיוב מחזורי: "+DateFormats.display(duplicates.getString(2))+
                            ", תנועה ידנית: "+DateFormats.display(duplicates.getString(0))+" ("+manualNote+") — "+
                            "נמצאה התאמה לחיוב שכבר נרשם; יש לבדוק אם מדובר בכפילות.");
                    reviewNeeded=true;
                }
            }

            LocalDate due,anchor;
            try { due=LocalDate.parse(row.getAsString("next_due"));
                anchor=parseAnchor(row.getAsString("anchor_date"),row.getAsString("next_due")); }
            catch(Exception invalid) { continue; }
            String endText=row.getAsString("end_date");LocalDate end=null;
            try { if(endText!=null&&!endText.trim().isEmpty())end=LocalDate.parse(endText); }
            catch(Exception invalid) { continue; }
            int advanced=0;
            while(!due.isAfter(today)&&(end==null||!due.isAfter(end))&&advanced<MAX_RECURRING_CATCH_UP_PER_RULE) {
                if(!hasRecurringChargeInPeriod(database,id,due,frequency,-1)) {
                    List<ContentValues> matches=findManualTransactionsForDue(database,type,amount,
                            categoryId,row.getAsString("category_name"),due,frequency,anchor,
                            row.getAsString("note"),"");
                    List<ContentValues> meaningful=meaningfulManualCandidates(matches,amount,row.getAsString("note"));
                    if(!meaningful.isEmpty()) {
                        addPendingRecurringReview(database,id,due,meaningful.size());
                        reviewDetails.add(label+" — "+String.format(java.util.Locale.US,"%.2f",amount/100.0)+
                                " ₪ — מועד לבדיקה: "+DateFormats.display(due.toString())+
                                " — נמצאה תנועה בסכום קרוב או בתיאור זהה; יש לבחור אם לקשר אותה או לרשום תשלום נפרד.");
                        reviewNeeded=true;
                    }
                }
                LocalDate following=nextDate(due,frequency,anchor);
                if(!following.isAfter(due))break;
                due=following;advanced++;
            }
        }
        if(reviewNeeded) {
            putSetting(database,"runtime_recurring_repair_review_pending","1");
            putSetting(database,"runtime_recurring_repair_review_details",
                    android.text.TextUtils.join("\n",reviewDetails));
        }
    }

    private boolean pauseForSuspiciousDeviceDate(SQLiteDatabase database,LocalDate today){
        try(Cursor active=database.rawQuery("SELECT COUNT(*) FROM recurring WHERE active=1",null)) {
            if(active.moveToFirst()&&active.getInt(0)==0) {
                putSetting(database,"runtime_last_device_date",today.toString());
                putSetting(database,"runtime_recurring_clock_review_pending","0");
                putSetting(database,"runtime_recurring_clock_review_from","");
                putSetting(database,"runtime_recurring_clock_review_to","");
                return false;
            }
        }
        if("1".equals(getSetting("runtime_recurring_clock_review_pending","")))return true;
        if(today.toString().equals(getSetting("runtime_recurring_clock_review_confirmed_date","")))return false;
        boolean suspicious=false;String from="",lastText=getSetting("runtime_last_device_date","");
        if(lastText!=null&&!lastText.trim().isEmpty()){
            try{LocalDate last=LocalDate.parse(lastText);long days=java.time.temporal.ChronoUnit.DAYS.between(last,today);if(days>14||days< -1){suspicious=true;from=last.toString();}}catch(Exception ignored){}
        }else{
            try(Cursor c=database.rawQuery("SELECT MIN(next_due) FROM recurring WHERE active=1",null)){if(c.moveToFirst()&&!c.isNull(0)){LocalDate first=LocalDate.parse(c.getString(0));if(first.isBefore(today.minusDays(14))){suspicious=true;from=first.toString();}}}catch(Exception ignored){}
        }
        if(suspicious){putSetting(database,"runtime_recurring_clock_review_pending","1");putSetting(database,"runtime_recurring_clock_review_from",from);putSetting(database,"runtime_recurring_clock_review_to",today.toString());return true;}
        return false;
    }
    public boolean isRecurringClockReviewPending(){return "1".equals(getSetting("runtime_recurring_clock_review_pending",""));}
    public boolean shouldPromptRecurringClockReview(){return isRecurringClockReviewPending()&&!LocalDate.now().toString().equals(getSetting("runtime_recurring_clock_review_dismissed_date",""));}
    public String recurringClockReviewMessage(){String from=getSetting("runtime_recurring_clock_review_from",""),to=getSetting("runtime_recurring_clock_review_to",LocalDate.now().toString());return "נראה שתאריך המכשיר השתנה בצורה חריגה או שהאפליקציה לא נפתחה במשך זמן רב."+(from==null||from.trim().isEmpty()?"":"\nהטווח שנבדק: "+from+" עד "+to+".")+"\n\nיצירת התנועות המחזוריות נעצרה כדי למנוע חיובים שגויים. בדוק את תאריך המכשיר. רק לאחר אישור מפורש יטופלו מועדים שהוחמצו.";}
    public void confirmRecurringClockReview(){String today=LocalDate.now().toString();setSetting("runtime_recurring_clock_review_pending","0");setSetting("runtime_recurring_clock_review_confirmed_date",today);setSetting("runtime_last_device_date",today);setSetting("runtime_recurring_clock_review_dismissed_date","");}
    public void dismissRecurringClockReviewForToday(){setSetting("runtime_recurring_clock_review_dismissed_date",LocalDate.now().toString());}
    public boolean shouldPromptRecurringRepairReview(){return "1".equals(getSetting("runtime_recurring_repair_review_pending",""));}
    public String recurringRepairReviewMessage(){
        String details=getSetting("runtime_recurring_repair_review_details","");
        return "נמצאו מועדי חיוב שבהם תנועה ידנית עשויה להיות קשורה להוראה. ההוראה ממשיכה לפעול, אך המועד המסוים ממתין להחלטה כדי למנוע כפילות."+
                (details==null||details.trim().isEmpty()?"":"\n\nפרטים לבדיקה:\n"+details)+
                "\n\nפתח את מסך הבית ובחר אם לקשר לתנועה קיימת או לרשום גם את החיוב המתוכנן.";
    }
    public void acknowledgeRecurringRepairReview(){setSetting("runtime_recurring_repair_review_pending","0");setSetting("runtime_recurring_repair_review_details","");}


    public boolean shouldPromptRecurringDataStartReview() {
        return "1".equals(getSetting("runtime_recurring_data_start_review_pending","0"));
    }

    public String recurringDataStartReviewMessage() {
        String details=getSetting("runtime_recurring_data_start_review_details","");
        return "תאריך תחילת הנתונים מוגדר ל־"+DateFormats.display(dataStartDate())+
                ". כדי שלא להוסיף להיסטוריה תנועות מלפני תחילת השימוש, המערכת דילגה על מועדי חיוב קודמים ולא יצרה עבורם תנועות.\n\n"+
                (details==null||details.trim().isEmpty()?"":details+"\n\n")+
                "הוראות שעדיין פעילות ימשיכו מהמועד הראשון שאינו קודם לתאריך תחילת הנתונים. הוראה שהסתיימה לפני התאריך הזה לא תיצור חיובים חדשים. אם חסרים לך חיובים היסטוריים, יש להזין אותם כתנועות רגילות או לשנות את תאריך תחילת הנתונים.";
    }

    public void acknowledgeRecurringDataStartReview() {
        setSetting("runtime_recurring_data_start_review_pending","0");
        setSetting("runtime_recurring_data_start_review_details","");
        setSetting("runtime_recurring_data_start_review_markers","");
    }

    private static String recurringFrequencyLabel(String frequency) {
        if("WEEKLY".equals(frequency))return "שבועי";
        if("BIMONTHLY".equals(frequency))return "אחת לחודשיים";
        if("YEARLY".equals(frequency))return "שנתי";
        if("DAILY".equals(frequency))return "יומי";
        return "חודשי";
    }

    private void recordRecurringDataStartReview(SQLiteDatabase database,long ruleId,
            String categoryName,String note,long amount,String frequency,LocalDate skippedFrom,
            LocalDate firstDueAtOrAfterStart,int skippedCount,LocalDate dataStart,
            boolean endedBeforeStart) {
        String details=getSetting("runtime_recurring_data_start_review_details","");
        String marker="הוראה #"+ruleId+" · תחילת נתונים "+dataStart;
        String markers=getSetting("runtime_recurring_data_start_review_markers","");
        // Older builds kept acknowledged details. Start a clean message after a prior
        // acknowledgement, while preserving multiple entries in the currently pending review.
        if(!"1".equals(getSetting("runtime_recurring_data_start_review_pending","0"))) {
            details="";
            markers="";
        }
        // Keep the internal identifier only in a private marker setting, never in the message.
        if((markers!=null&&markers.contains(marker))||
                (details!=null&&details.contains(marker)))return;
        String category=categoryName==null||categoryName.trim().isEmpty()
                ?"קטגוריה לא ידועה":categoryName.trim();
        String description=note==null||note.trim().isEmpty()
                ?"ללא תיאור":note.trim();
        String status=endedBeforeStart
                ?" ההוראה הסתיימה לפני תאריך תחילת הנתונים, ולכן לא ייווצרו עבורה חיובים נוספים."
                :" המועד הבא לחיוב לאחר נקודת ההתחלה הוא "+DateFormats.display(firstDueAtOrAfterStart.toString())+".";
        String entry=category+" · תיאור: "+description+
                " · "+String.format(java.util.Locale.US,"%.2f",amount/100.0)+" ₪"+
                " · תדירות "+recurringFrequencyLabel(frequency)+" · דולגו "+skippedCount+" מועדים"+
                " (הראשון "+DateFormats.display(skippedFrom.toString())+")."+status;
        if(details==null||details.trim().isEmpty())
            putSetting(database,"runtime_recurring_data_start_review_details",entry);
        else
            putSetting(database,"runtime_recurring_data_start_review_details",details+"\n"+entry);
        putSetting(database,"runtime_recurring_data_start_review_markers",
                markers==null||markers.trim().isEmpty()?marker:markers+"\n"+marker);
        putSetting(database,"runtime_recurring_data_start_review_pending","1");
    }

    /**
     * A same-day payment is linked automatically only when exactly one manual
     * transaction matches the due date, amount, category/type and non-empty rule
     * description. Similar payments and ambiguous matches remain explicit reviews.
     */
    private boolean linkUnambiguousSameDayManualPayment(SQLiteDatabase database,long recurringId,
            String type,long amount,long categoryId,LocalDate due,LocalDate today,String expectedNote,
            List<ContentValues> matches) {
        if(!due.equals(today)||matches.size()!=1||expectedNote==null||expectedNote.trim().isEmpty())
            return false;
        ContentValues match=matches.get(0);
        LocalDate paid;
        try { paid=LocalDate.parse(match.getAsString("date")); }
        catch(Exception invalid) { return false; }
        if(!paid.equals(due)||match.getAsLong("amount")!=amount||
                !expectedNote.trim().equalsIgnoreCase(
                        match.getAsString("note")==null?"":match.getAsString("note").trim()))
            return false;
        // If another active rule has the same exact occurrence identity, this one
        // manual payment cannot safely be assigned automatically to either rule.
        long tolerance=manualOccurrenceAmountTolerance(amount);
        long minAmount=Math.max(1,amount-tolerance),maxAmount=amount+tolerance;
        // Check both a rule's current due date and any due date already waiting for
        // review. The first rule may have advanced next_due after queuing this same
        // manual transaction, so checking next_due alone is not sufficient.
        String competitorSql="SELECT 1 FROM recurring r WHERE r._id<>? AND r.type=? "+
                "AND r.category_id=? AND (r.next_due=? OR EXISTS ("+
                "SELECT 1 FROM recurring_pending_reviews p WHERE p.recurring_id=r._id AND p.due_date=?)) "+
                "AND ((r.amount>=? AND r.amount<=?) OR "+
                "LOWER(TRIM(COALESCE(r.note,'')))=LOWER(TRIM(?))) LIMIT 1";
        try(Cursor competitor=database.rawQuery(competitorSql,new String[]{
                String.valueOf(recurringId),type,String.valueOf(categoryId),due.toString(),
                due.toString(),String.valueOf(minAmount),String.valueOf(maxAmount),expectedNote.trim()})) {
            if(competitor.moveToFirst())return false;
        }
        ContentValues link=new ContentValues();
        link.put("recurring_id",recurringId);
        link.put("recurring_due",due.toString());
        return database.update("transactions",link,"_id=? AND recurring_id=0",
                new String[]{String.valueOf(match.getAsLong("_id"))})==1;
    }

    public boolean processRecurring() {
        SQLiteDatabase db = getWritableDatabase();
        LocalDate today = LocalDate.now();
        if(pauseForSuspiciousDeviceDate(db,today))return false;
        String savedDataStart=getSetting("data_start_date","");
        boolean hasHistory=hasAnyTransaction(db);
        LocalDate dataStart=(savedDataStart==null||savedDataStart.trim().isEmpty())&&!hasHistory
                ?LocalDate.MIN:LocalDate.parse(dataStartDate());
        List<Long> ruleIds=new ArrayList<>();
        try(Cursor ids=db.rawQuery("SELECT _id FROM recurring WHERE active=1 ORDER BY _id",null)) {
            while(ids.moveToNext())ruleIds.add(ids.getLong(0));
        }
        boolean anyChanged=false;
        for(long id:ruleIds) {
            db.beginTransaction();
            boolean changedThisRule=false;
            try {
                try(Cursor c=db.rawQuery("SELECT * FROM recurring WHERE _id=? AND active=1",
                        new String[]{String.valueOf(id)})) {
                    if(!c.moveToFirst()) {
                        db.setTransactionSuccessful();
                        continue;
                    }
                    String type=c.getString(c.getColumnIndexOrThrow("type"));
                    long amount=c.getLong(c.getColumnIndexOrThrow("amount"));
                    long categoryId=c.getLong(c.getColumnIndexOrThrow("category_id"));
                    String categoryName=c.getString(c.getColumnIndexOrThrow("category_name"));
                    String categoryIcon=c.getString(c.getColumnIndexOrThrow("category_icon"));
                    String note=c.getString(c.getColumnIndexOrThrow("note"));
                    String payment=normalizeRecurringPayment(c.getString(c.getColumnIndexOrThrow("payment")));
                    String frequency=c.getString(c.getColumnIndexOrThrow("frequency"));
                    String next=c.getString(c.getColumnIndexOrThrow("next_due"));
                    String end=c.getString(c.getColumnIndexOrThrow("end_date"));
                    String savedAnchor=c.getString(c.getColumnIndexOrThrow("anchor_date"));
                    LocalDate due=LocalDate.parse(next);
                    LocalDate anchor=RecurringDates.alignAnchorToCurrentDue(due,frequency,
                            parseAnchor(savedAnchor,next));
                    LocalDate configuredEnd=end==null||end.trim().isEmpty()
                            ?null:LocalDate.parse(end);
                    LocalDate firstSkippedDue=due;
                    int advances=0;
                    while(due.isBefore(dataStart)&&
                            (configuredEnd==null||!due.isAfter(configuredEnd))) {
                        if(++advances>MAX_RECURRENCE_ADVANCES_PER_RULE)
                            throw new IllegalStateException("Recurring schedule exceeds its safety limit before data start");
                        LocalDate following=nextDate(due,frequency,anchor);
                        if(!following.isAfter(due))throw new IllegalStateException("Recurring schedule did not advance");
                        due=following;
                    }
                    if(advances>0) {
                        boolean endedBeforeStart=configuredEnd!=null&&due.isAfter(configuredEnd);
                        recordRecurringDataStartReview(db,id,categoryName,note,amount,frequency,
                                firstSkippedDue,due,advances,dataStart,endedBeforeStart);
                        changedThisRule=true;
                    }
                    // Process overdue entries in bounded batches; next_due keeps the
                    // first unprocessed slot so later passes can continue without loss.
                    int generated=0;
                    while(!due.isAfter(today) &&
                            (end==null||end.isEmpty()||!due.isAfter(LocalDate.parse(end))) &&
                            generated<MAX_RECURRING_CATCH_UP_PER_RULE) {
                        if(!hasRecurringChargeInPeriod(db,id,due,frequency,-1)) {
                            List<ContentValues> manualMatches=findManualTransactionsForDue(
                                    db,type,amount,categoryId,categoryName,due,frequency,anchor,note,payment);
                            if(hasPendingRecurringReview(db,id,due)) {
                                changedThisRule=true;
                            } else if(!manualMatches.isEmpty()) {
                                if(linkUnambiguousSameDayManualPayment(db,id,type,amount,categoryId,
                                        due,today,note,manualMatches)) {
                                    changedThisRule=true;
                                } else {
                                    List<ContentValues> meaningful=meaningfulManualCandidates(
                                            manualMatches,amount,note);
                                    if(!meaningful.isEmpty()) {
                                        // A strong possible payment remains a decision and
                                        // the planned charge is withheld until the user resolves it.
                                        addPendingRecurringReview(db,id,due,meaningful.size());
                                        changedThisRule=true;
                                    } else {
                                        // Same-category purchases with a distant amount and
                                        // a different description are not bill matches.
                                        long inserted=addTransaction(type,amount,categoryId,categoryName,categoryIcon,
                                                note,due.toString(),payment,id,due.toString());
                                        if(inserted>0)changedThisRule=true;
                                    }
                                }
                            } else {
                                long inserted=addTransaction(type,amount,categoryId,categoryName,categoryIcon,
                                        note,due.toString(),payment,id,due.toString());
                                if(inserted>0)changedThisRule=true;
                            }
                        }
                        LocalDate following=nextDate(due,frequency,anchor);
                        if(!following.isAfter(due))throw new IllegalStateException("Recurring schedule did not advance");
                        due=following;
                        generated++;
                    }
                    ContentValues v=new ContentValues();
                    if(!due.toString().equals(next)) {
                        v.put("next_due",due.toString());
                        changedThisRule=true;
                    }
                    if(savedAnchor==null||!anchor.toString().equals(savedAnchor)) {
                        v.put("anchor_date",anchor.toString());
                        changedThisRule=true;
                    }
                    if(end!=null&&!end.isEmpty()&&due.isAfter(LocalDate.parse(end))) {
                        v.put("active",0);v.put("pause_reason","ENDED");
                        changedThisRule=true;
                    }
                    if(v.size()>0)db.update("recurring",v,"_id=?",new String[]{String.valueOf(id)});
                }
                db.setTransactionSuccessful();
                anyChanged|=changedThisRule;
            } catch(Exception error) {
                Log.e("BudgetDb","Failed to process recurring instruction "+id+"; other instructions will continue",error);
            } finally {
                db.endTransaction();
            }
        }
        setSetting("runtime_last_device_date",today.toString());
        return anyChanged;
    }

    private static long requireValidAmount(long amount) {
        if(amount<=0||amount>MoneyParser.MAX_AMOUNT_CENTS)
            throw new IllegalArgumentException("הסכום חייב להיות גדול מאפס ולא לעלות על 100,000,000 ש״ח");
        return amount;
    }

    private static long requireValidBudget(long amount) {
        if(amount<0||amount>MoneyParser.MAX_AMOUNT_CENTS)
            throw new IllegalArgumentException("התקציב חייב להיות בין אפס ל־100,000,000 ש״ח");
        return amount;
    }

    private static String normalizeRecurringPayment(String payment) {
        if(payment==null||payment.trim().isEmpty())return "הוראת קבע";
        return "הוראה קבועה".equals(payment)?"הוראת קבע":payment;
    }

    private String normalizeEndMode(String mode,String endDate,int durationMonths) {
        if("DURATION".equals(mode)&&durationMonths>=1&&durationMonths<=600)return "DURATION";
        if("NONE".equals(mode))return "NONE";
        if(endDate==null||endDate.trim().isEmpty())return "NONE";
        return "DATE";
    }

    private void validateRecurringEndDate(LocalDate firstDue,String endDate,
                                            String endMode,int durationMonths) {
        if(firstDue==null)throw new IllegalArgumentException("מועד החיוב הראשון חסר");
        if("DURATION".equals(endMode)) {
            if(durationMonths<1||durationMonths>600)
                throw new IllegalArgumentException("משך הוראה חייב להיות בין חודש אחד ל־600 חודשים");
            return;
        }
        if("NONE".equals(endMode)||endDate==null||endDate.trim().isEmpty())return;
        LocalDate parsed=LocalDate.parse(endDate);
        if(parsed.isBefore(firstDue))
            throw new IllegalArgumentException("תאריך הסיום אינו יכול להיות לפני מועד החיוב הראשון");
    }

    private String resolvedEndDate(LocalDate anchor,String endDate,String mode,int durationMonths) {
        if("DURATION".equals(mode))
            return RecurringDates.durationEndDate(anchor,durationMonths).toString();
        if("NONE".equals(mode)||endDate==null||endDate.trim().isEmpty())return "";
        return endDate;
    }

    /**
     * Keeps only installments not already represented by a recorded transaction.
     * Excluding the edited row avoids treating a moved transaction as payment of a
     * different old schedule slot.
     */
    private String preservedCalendarDurationEndDate(RecurringRule existing) {
        LocalDate oldNext=LocalDate.parse(existing.nextDue);
        LocalDate oldAnchor=RecurringDates.alignAnchorToCurrentDue(oldNext,existing.frequency,
                parseAnchor(existing.anchorDate,existing.nextDue));
        LocalDate storedEnd=existing.endDate==null||existing.endDate.trim().isEmpty()
                ?null:LocalDate.parse(existing.endDate);
        return RecurringDates.preservedDurationEndDate(
                storedEnd,oldAnchor,existing.durationMonths).toString();
    }

    private String durationEndDateKeepingRemaining(SQLiteDatabase database,long recurringId,
            RecurringRule existing,String newFrequency,LocalDate newNext,LocalDate newAnchor,
            long excludedTransactionId) {
        if(existing==null)
            return RecurringDates.endDateAfterOccurrences(newNext,newFrequency,newAnchor,0).toString();
        LocalDate oldNext=LocalDate.parse(existing.nextDue);
        LocalDate oldAnchor=RecurringDates.alignAnchorToCurrentDue(oldNext,existing.frequency,
                parseAnchor(existing.anchorDate,existing.nextDue));
        LocalDate oldEnd;
        if(existing.endDate==null||existing.endDate.trim().isEmpty()) {
            if(existing.durationMonths<1||existing.durationMonths>600)
                return RecurringDates.endDateAfterOccurrences(newNext,newFrequency,newAnchor,0).toString();
            oldEnd=RecurringDates.durationEndDate(oldAnchor,existing.durationMonths);
        } else {
            oldEnd=LocalDate.parse(existing.endDate);
        }
        int remaining=0;
        for(LocalDate due=oldNext;!due.isAfter(oldEnd);due=nextDate(due,existing.frequency,oldAnchor)) {
            if(!hasRecurringChargeInPeriod(database,recurringId,due,existing.frequency,
                    excludedTransactionId))remaining++;
        }
        return RecurringDates.endDateAfterOccurrences(newNext,newFrequency,newAnchor,remaining).toString();
    }

    /**
     * When the user changes a rule to a bimonthly or yearly schedule, old monthly
     * charges from earlier months must not push the requested due date into the
     * next two-month/year window. Only a charge in the selected due month blocks it.
     */
    /**
     * Existing future occurrences from the old frequency are retained. Rows that
     * land in a due month of the new cadence remain attached to that new slot;
     * other rows become standalone future-entered transactions instead of being
     * deleted or incorrectly suppressing a later recurring occurrence.
     */
    private void reconcileFutureTransactionsForNewFrequency(SQLiteDatabase database,long recurringId,
            LocalDate firstDue,String frequency,LocalDate anchor) {
        List<ContentValues> rows=new ArrayList<>();
        try(Cursor c=database.rawQuery(
                "SELECT _id,COALESCE(NULLIF(recurring_due,''),date) AS slot " +
                        "FROM transactions WHERE recurring_id=? AND COALESCE(NULLIF(recurring_due,''),date)>? " +
                        "ORDER BY slot,_id",
                new String[]{String.valueOf(recurringId),LocalDate.now().toString()})) {
            while(c.moveToNext()) {
                ContentValues row=new ContentValues();
                row.put("_id",c.getLong(0));row.put("slot",c.getString(1));rows.add(row);
            }
        }
        Set<String> claimedSlots=new java.util.HashSet<>();
        int cycleStartDay=budgetCycleStartDay(database);
        for(ContentValues row:rows) {
            LocalDate recordedSlot=LocalDate.parse(row.getAsString("slot"));
            LocalDate due=firstDue;
            String matchedDue=null;
            for(int attempts=0;attempts<MAX_RECURRENCE_ADVANCES_PER_RULE;attempts++) {
                LocalDate periodStart,periodEnd;
                if("BIMONTHLY".equals(frequency)||"YEARLY".equals(frequency)) {
                    periodStart=due.withDayOfMonth(1);
                    periodEnd=periodStart.plusMonths(1);
                } else {
                    periodStart=RecurringDates.recurringPeriodStart(due,frequency,cycleStartDay);
                    periodEnd=RecurringDates.recurringPeriodEnd(due,frequency,cycleStartDay);
                }
                if(!recordedSlot.isBefore(periodStart)&&recordedSlot.isBefore(periodEnd)) {
                    matchedDue=due.toString();
                    break;
                }
                if(recordedSlot.isBefore(periodStart))break;
                LocalDate following=nextDate(due,frequency,anchor);
                if(!following.isAfter(due))
                    throw new IllegalStateException("Recurring schedule did not advance while preserving future rows");
                due=following;
            }
            long rowId=row.getAsLong("_id");
            ContentValues change=new ContentValues();
            if(matchedDue!=null&&claimedSlots.add(matchedDue)) {
                change.put("recurring_due",matchedDue);
            } else {
                change.put("recurring_id",0);
                change.putNull("recurring_due");
            }
            database.update("transactions",change,"_id=? AND recurring_id=?",
                    new String[]{String.valueOf(rowId),String.valueOf(recurringId)});
        }
    }

    private LocalDate nextUnoccupiedRecurringDueForNewFrequency(SQLiteDatabase database,long recurringId,
            LocalDate candidate,String frequency,LocalDate anchor) {
        for(int attempts=0;attempts<100000;attempts++) {
            if(!hasChargeInSelectedMonth(database,recurringId,candidate))return candidate;
            LocalDate following=nextDate(candidate,frequency,anchor);
            if(!following.isAfter(candidate))
                throw new IllegalStateException("Recurring schedule did not advance");
            candidate=following;
        }
        throw new IllegalStateException("Recurring schedule search exceeded its safety limit");
    }

    private boolean hasChargeInSelectedMonth(SQLiteDatabase database,long recurringId,LocalDate due) {
        LocalDate start=due.withDayOfMonth(1),end=start.plusMonths(1);
        String dueExpression="COALESCE(NULLIF(recurring_due,''),date)";
        try(Cursor c=database.rawQuery(
                "SELECT 1 FROM transactions WHERE recurring_id=? AND "+dueExpression+">=? AND "+
                        dueExpression+"<? LIMIT 1",
                new String[]{String.valueOf(recurringId),start.toString(),end.toString()})) {
            return c.moveToFirst();
        }
    }

    private static boolean sameNullableText(String first,String second) {
        String a=first==null?"":first.trim(),b=second==null?"":second.trim();
        return a.equals(b);
    }

    /**
     * Finds the next slot for a newly selected frequency using the original schedule
     * anchor, after the latest occurrence already recorded as of today. This is used
     * only when the user leaves the prefilled next-due date unchanged while changing
     * frequency; an explicitly edited date remains authoritative.
     */
    private LocalDate nextDueAfterLatestRecordedOccurrence(SQLiteDatabase database,long recurringId,String frequency,LocalDate anchor,LocalDate fallback){
        String expr="COALESCE(NULLIF(recurring_due,''),date)",latest=null;
        try(Cursor c=database.rawQuery("SELECT MAX("+expr+") FROM transactions WHERE recurring_id=? AND "+expr+"<=?",new String[]{String.valueOf(recurringId),LocalDate.now().toString()})){if(c.moveToFirst()&&!c.isNull(0))latest=c.getString(0);}
        LocalDate candidate=fallback;
        if(latest!=null&&!latest.trim().isEmpty()){LocalDate last=LocalDate.parse(latest);candidate=anchor;int count=0;while(!candidate.isAfter(last)){if(++count>MAX_RECURRENCE_ADVANCES_PER_RULE)throw new IllegalStateException("Recurring schedule exceeds its safety limit while changing frequency");LocalDate following=nextDate(candidate,frequency,anchor);if(!following.isAfter(candidate))throw new IllegalStateException("Recurring schedule did not advance while changing frequency");candidate=following;}}
        return RecurringDates.advanceToOnOrAfter(candidate,LocalDate.now(),frequency,anchor,MAX_RECURRENCE_ADVANCES_PER_RULE);
    }

    /** Finds the first recurrence slot not already occupied by another charge from this rule. */
    private LocalDate nextUnoccupiedRecurringDue(SQLiteDatabase database,long recurringId,
            LocalDate candidate,String frequency,LocalDate anchor) {
        for(int attempts=0;attempts<100000;attempts++) {
            if(!hasRecurringChargeInPeriod(database,recurringId,candidate,frequency,-1))return candidate;
            LocalDate following=nextDate(candidate,frequency,anchor);
            if(!following.isAfter(candidate))
                throw new IllegalStateException("Recurring schedule did not advance");
            candidate=following;
        }
        throw new IllegalStateException("Recurring schedule search exceeded its safety limit");
    }

    /**
     * A month-based instruction can have one charge per calendar month.
     * Daily and weekly schedules use their own recurrence interval.
     */
    private boolean hasRecurringChargeInPeriod(SQLiteDatabase database,long recurringId,
            LocalDate due,String frequency,long excludedTransactionId) {
        boolean monthBased="MONTHLY".equals(frequency)||"BIMONTHLY".equals(frequency)||
                "YEARLY".equals(frequency);
        LocalDate start=monthBased?due.withDayOfMonth(1):
                RecurringDates.recurringPeriodStart(due,frequency);
        LocalDate end=monthBased?start.plusMonths(1):
                RecurringDates.recurringPeriodEnd(due,frequency);
        String expr="COALESCE(NULLIF(recurring_due,''),date)";
        try(Cursor c=database.rawQuery(
                "SELECT 1 FROM transactions WHERE recurring_id=? AND "+expr+">=? AND "+
                        expr+"<? AND _id<>? LIMIT 1",
                new String[]{String.valueOf(recurringId),start.toString(),end.toString(),
                        String.valueOf(excludedTransactionId)})) {
            return c.moveToFirst();
        }
    }

    /** Reads the same cycle boundary used by budgets and statistics; invalid values fall back to day 1. */
    private int budgetCycleStartDay(SQLiteDatabase database) {
        try(Cursor c=database.rawQuery(
                "SELECT value FROM settings WHERE key='budget_cycle_start_day'",null)) {
            if(c.moveToFirst()) {
                int day=Integer.parseInt(c.getString(0));
                if(day>=1&&day<=31)return day;
            }
        } catch(Exception error) {
            Log.w("BudgetDb","Invalid budget cycle start day; using calendar months",error);
        }
        return 1;
    }

    private LocalDate parseAnchor(String anchorDate,String fallbackDate) {
        try {
            if(anchorDate!=null&&!anchorDate.trim().isEmpty())return LocalDate.parse(anchorDate);
        } catch(Exception ignored) { }
        return LocalDate.parse(fallbackDate);
    }

    private boolean hasAnyTransaction(SQLiteDatabase database) {
        try(Cursor c=database.rawQuery("SELECT 1 FROM transactions LIMIT 1",null)) {
            return c.moveToFirst();
        }
    }

    private LocalDate nextDate(LocalDate date, String frequency) {
        return nextDate(date,frequency,date);
    }

    private LocalDate nextDate(LocalDate date,String frequency,LocalDate anchorDate){return RecurringDates.next(date,frequency,anchorDate);}

    public String exportJson() throws Exception {
        SQLiteDatabase database=getWritableDatabase();
        database.beginTransaction();
        try {
        JSONObject root = new JSONObject();
        // Versioned format marker makes older apps (which only accept v1) reject
        // this file before replacing their data with an incomplete interpretation.
        root.put("format", "budget-manager-backup-v4");
        root.put("backup_version",4);
        JSONObject iconImages=new JSONObject();
        Map<String,String> iconReferences=new LinkedHashMap<>();
        JSONArray cats = new JSONArray();
        try (Cursor c = database.rawQuery("SELECT * FROM categories", null)) {
            while (c.moveToNext()) { JSONObject o = new JSONObject(); o.put("id", c.getLong(0)); o.put("name", c.getString(1)); o.put("icon", compactBackupIcon(resolveCategoryIcon(database,c.getString(2)),iconReferences,iconImages)); o.put("type", c.getString(3)); o.put("monthly_budget", c.getLong(4)); o.put("yearly_budget", c.getLong(5)); o.put("weekly_budget", c.getLong(6)); cats.put(o); }
        }
        JSONArray txs = new JSONArray();
        try (Cursor c = database.rawQuery("SELECT * FROM transactions", null)) {
            while (c.moveToNext()) { JSONObject o = new JSONObject(); o.put("id", c.getLong(0)); o.put("type", c.getString(1)); o.put("amount", c.getLong(2)); o.put("category_id", c.getLong(3)); o.put("category_name", c.getString(4)); o.put("category_icon", compactBackupIcon(resolveCategoryIcon(database,c.getString(5)),iconReferences,iconImages)); o.put("note", c.getString(6)); o.put("date", c.getString(7)); o.put("payment", c.getString(8)); o.put("recurring_id", c.getLong(9)); o.put("recurring_due", c.isNull(10) ? JSONObject.NULL : c.getString(10)); txs.put(o); }
        }
        JSONArray rules = new JSONArray();
        try (Cursor c = database.rawQuery("SELECT * FROM recurring", null)) {
            while (c.moveToNext()) { JSONObject o = new JSONObject(); o.put("id", c.getLong(0)); o.put("type", c.getString(1)); o.put("amount", c.getLong(2)); o.put("category_id", c.getLong(3)); o.put("category_name", c.getString(4)); o.put("category_icon", compactBackupIcon(resolveCategoryIcon(database,c.getString(5)),iconReferences,iconImages)); o.put("note", c.getString(6)); o.put("frequency", c.getString(7)); o.put("next_due", c.getString(8)); o.put("end_date", c.isNull(9) ? JSONObject.NULL : c.getString(9)); o.put("active", c.getInt(10)); o.put("pause_reason",c.getString(c.getColumnIndexOrThrow("pause_reason"))); o.put("anchor_date",c.getString(c.getColumnIndexOrThrow("anchor_date"))); o.put("start_date",c.getString(c.getColumnIndexOrThrow("start_date"))); o.put("end_mode",c.getString(c.getColumnIndexOrThrow("end_mode"))); o.put("duration_months",c.getInt(c.getColumnIndexOrThrow("duration_months"))); o.put("payment",c.getString(c.getColumnIndexOrThrow("payment"))); o.put("schedule_start_date",c.getString(c.getColumnIndexOrThrow("schedule_start_date"))); rules.put(o); }
        }
        JSONObject settings = new JSONObject();
        try (Cursor c = database.rawQuery("SELECT key,value FROM settings", null)) { while(c.moveToNext()){String key=c.getString(0);if(!key.startsWith("runtime_"))settings.put(key,c.getString(1));} }
        root.put("categories", cats); root.put("transactions", txs); root.put("recurring", rules);
        JSONArray pendingReviews=new JSONArray();
        try(Cursor c=database.rawQuery("SELECT recurring_id,due_date,candidate_count FROM recurring_pending_reviews ORDER BY due_date,recurring_id",null)) {
            while(c.moveToNext()) {
                JSONObject item=new JSONObject();
                item.put("recurring_id",c.getLong(0));
                item.put("due_date",c.getString(1));
                // Negative values identify a restore-review decision. Preserve this
                // state across another backup instead of converting it to a normal charge review.
                item.put("candidate_count",c.getInt(2));
                pendingReviews.put(item);
            }
        }
        root.put("settings", settings);root.put("icon_images",iconImages);root.put("recurring_pending_reviews",pendingReviews);
        // Keep backups compact; custom images are stored once in icon_images and
        // transaction/rule rows carry short references instead of repeated Base64.
        String json=root.toString();
        database.setTransactionSuccessful();
        return json;
        } finally {
            database.endTransaction();
        }
    }

    private static String compactBackupIcon(String icon,Map<String,String> references,
            JSONObject images) throws Exception {
        if(icon==null||!icon.startsWith("IMG:"))return icon==null?"":icon;
        String key=references.get(icon);
        if(key==null) {
            key="image"+(references.size()+1);
            references.put(icon,key);
            images.put(key,icon);
        }
        return "IMGREF:"+key;
    }

    private static String restoreBackupIcon(String icon,JSONObject images) throws Exception {
        if(icon==null)return "";
        if(!icon.startsWith("IMGREF:"))return icon;
        String key=icon.substring("IMGREF:".length());
        if(images==null||key.trim().isEmpty())
            throw new Exception("הפניה לתמונת קטגוריה חסרה בקובץ הגיבוי");
        Object value=images.opt(key);
        if(!(value instanceof String)||!((String)value).startsWith("IMG:"))
            throw new Exception("תמונת קטגוריה חסרה או פגומה בקובץ הגיבוי");
        return (String)value;
    }

    private static void validateBackupIcon(JSONObject row,String field,JSONObject images)
            throws Exception {
        String icon=backupText(row,field);
        if(icon.startsWith("IMGREF:")) {
            String key=icon.substring("IMGREF:".length());
            Object value=images==null?null:images.opt(key);
            if(key.trim().isEmpty()||!(value instanceof String)||
                    !((String)value).startsWith("IMG:"))
                throw new Exception("הפניה לתמונת קטגוריה אינה תקינה בקובץ הגיבוי");
        }
    }

    public String previewBackup(String json)throws Exception{
        JSONObject root;
        try { root=new JSONObject(json); }
        catch(org.json.JSONException malformed) {
            throw new Exception("קובץ הגיבוי פגום או חלקי. לא בוצעו שינויים בנתונים.");
        }
        try { validateBackup(root); }
        catch(org.json.JSONException malformed) {
            throw new Exception("קובץ הגיבוי פגום או חלקי. לא בוצעו שינויים בנתונים.");
        }
        JSONArray cats=root.getJSONArray("categories"),txs=root.getJSONArray("transactions"),rules=root.optJSONArray("recurring");String first=null,last=null;
        for(int i=0;i<txs.length();i++){String date=txs.getJSONObject(i).getString("date");if(first==null||date.compareTo(first)<0)first=date;if(last==null||date.compareTo(last)>0)last=date;}
        StringBuilder out=new StringBuilder();out.append("קטגוריות: ").append(cats.length()).append("\nתנועות: ").append(txs.length()).append("\nהוראות מחזוריות: ").append(rules==null?0:rules.length());if(first!=null)out.append("\nטווח תנועות: ").append(first).append(" עד ").append(last);if(cats.length()==0||txs.length()==0)out.append("\n\nאזהרה: הגיבוי מכיל רשימה ריקה. שחזור כזה עלול להחליף מידע קיים בנתונים חסרים.");return out.toString();
    }

    public void importJson(String json) throws Exception {
        JSONObject root;
        try { root=new JSONObject(json); }
        catch(org.json.JSONException malformed) {
            throw new Exception("קובץ הגיבוי פגום או חלקי. לא בוצעו שינויים בנתונים.");
        }
        try { validateBackup(root); }
        catch(org.json.JSONException malformed) {
            throw new Exception("קובץ הגיבוי פגום או חלקי. לא בוצעו שינויים בנתונים.");
        }
        JSONArray cats=root.getJSONArray("categories");
        JSONArray txs=root.getJSONArray("transactions");
        JSONArray rules=root.getJSONArray("recurring");
        JSONObject settings=root.getJSONObject("settings");
        JSONObject iconImages=root.optJSONObject("icon_images");
        int backupVersion=root.optInt("backup_version",2);
        SQLiteDatabase database=getWritableDatabase();
        database.beginTransaction();
        try {
            database.delete("transactions",null,null);
            database.delete("categories",null,null);
            database.delete("recurring",null,null);
            database.delete("settings",null,null);
            database.delete("category_images",null,null);
            database.delete("recurring_pending_reviews",null,null);
            for(int i=0;i<cats.length();i++) {
                JSONObject o=cats.getJSONObject(i);
                ContentValues v=new ContentValues();
                v.put("_id",backupLong(o,"id"));v.put("name",o.getString("name"));
                v.put("icon",storeCategoryIcon(database,restoreBackupIcon(o.getString("icon"),iconImages)));v.put("type",o.getString("type"));
                v.put("monthly_budget",requireValidBudget(backupNonNegative(o,"monthly_budget")));
                v.put("yearly_budget",requireValidBudget(backupNonNegative(o,"yearly_budget")));
                v.put("weekly_budget",requireValidBudget(backupNonNegative(o,"weekly_budget")));
                database.insertOrThrow("categories",null,v);
            }
            for(int i=0;i<txs.length();i++) {
                JSONObject o=txs.getJSONObject(i);
                ContentValues v=new ContentValues();
                v.put("_id",backupLong(o,"id"));v.put("type",o.getString("type"));
                v.put("amount",backupNonNegative(o,"amount"));
                long transactionCategoryId=backupNonNegative(o,"category_id");
                if(transactionCategoryId<=0)v.putNull("category_id");
                else v.put("category_id",transactionCategoryId);
                v.put("category_name",o.getString("category_name"));v.put("category_icon",storeCategoryIcon(database,restoreBackupIcon(o.getString("category_icon"),iconImages)));
                v.put("note",o.optString("note",""));v.put("date",o.getString("date"));
                String payment=o.optString("payment","");
                if("הוראה קבועה".equals(payment))payment="הוראת קבע";
                v.put("payment",payment);v.put("recurring_id",backupNonNegative(o,"recurring_id"));
                String due=o.isNull("recurring_due")?null:o.optString("recurring_due","");
                if(due==null||due.trim().isEmpty())v.putNull("recurring_due");else v.put("recurring_due",due);
                database.insertOrThrow("transactions",null,v);
            }
            if(rules!=null)for(int i=0;i<rules.length();i++) {
                JSONObject o=rules.getJSONObject(i);
                ContentValues v=new ContentValues();
                String next=o.getString("next_due");
                String anchor=o.optString("anchor_date","");
                if(anchor.trim().isEmpty())anchor=next;
                String originalStart=o.optString("start_date","");
                if(originalStart.trim().isEmpty())originalStart=anchor;
                String scheduleStart=o.optString("schedule_start_date","");
                if(scheduleStart.trim().isEmpty())scheduleStart=next;
                if(LocalDate.parse(next).isBefore(LocalDate.parse(originalStart)))
                    originalStart=next;
                String end=o.isNull("end_date")?null:o.optString("end_date","");
                String mode=o.optString("end_mode","");
                int months=(int)backupNonNegative(o,"duration_months");
                String safeMode=normalizeEndMode(mode,end,months);
                v.put("_id",backupLong(o,"id"));v.put("type",o.getString("type"));
                v.put("amount",backupNonNegative(o,"amount"));
                long recurringCategoryId=backupNonNegative(o,"category_id");
                if(recurringCategoryId<=0)v.putNull("category_id");
                else v.put("category_id",recurringCategoryId);
                v.put("category_name",o.getString("category_name"));v.put("category_icon",storeCategoryIcon(database,restoreBackupIcon(o.getString("category_icon"),iconImages)));
                v.put("note",o.optString("note",""));v.put("frequency",o.getString("frequency"));
                v.put("next_due",next);v.put("anchor_date",anchor);v.put("start_date",originalStart);
                v.put("schedule_start_date",scheduleStart);
                if(end==null)v.putNull("end_date");else v.put("end_date",end);
                v.put("end_mode",safeMode);v.put("duration_months",safeMode.equals("DURATION")?months:0);
                String rulePayment=o.isNull("payment")?"הוראת קבע":o.optString("payment","הוראת קבע");
                v.put("payment",normalizeRecurringPayment(rulePayment));
                int restoredActive=o.has("active")&&!o.isNull("active")?(int)backupLong(o,"active"):1;
                boolean nextDueBeyondEnd=end!=null&&!end.trim().isEmpty()&&
                        LocalDate.parse(next).isAfter(LocalDate.parse(end));
                boolean legacyPauseUnknown=!o.has("pause_reason")&&restoredActive==0&&!nextDueBeyondEnd;
                boolean legacyPauseAlreadyEnded=!o.has("pause_reason")&&restoredActive==0&&nextDueBeyondEnd;
                // Ask for restore review only when next_due is still on/before end_date.
                // If no valid installment remains, mark the old instruction as ended.
                v.put("active",restoredActive);
                v.put("pause_reason",legacyPauseUnknown?"RESTORE_REVIEW":
                        (legacyPauseAlreadyEnded?"ENDED":
                                o.optString("pause_reason",restoredActive==1?"NONE":"USER")));
                database.insertOrThrow("recurring",null,v);
                if(legacyPauseUnknown) {
                    // Older backup formats did not preserve why a rule was paused.
                    // Keep it paused and require an explicit user decision.
                    addPendingRecurringReview(database,backupLong(o,"id"),LocalDate.parse(next),-1);
                }
            }
            JSONArray pendingReviews=root.optJSONArray("recurring_pending_reviews");
            if(pendingReviews!=null)for(int i=0;i<pendingReviews.length();i++) {
                JSONObject item=pendingReviews.getJSONObject(i);ContentValues pending=new ContentValues();
                long pendingRuleId=backupLong(item,"recurring_id");
                String pendingDue=item.getString("due_date");
                boolean pendingBeyondEnd=false;
                try(Cursor ruleCursor=database.rawQuery(
                        "SELECT end_date FROM recurring WHERE _id=?",
                        new String[]{String.valueOf(pendingRuleId)})) {
                    if(ruleCursor.moveToFirst()&&!ruleCursor.isNull(0)) {
                        String pendingEnd=ruleCursor.getString(0);
                        if(pendingEnd!=null&&!pendingEnd.trim().isEmpty())
                            pendingBeyondEnd=LocalDate.parse(pendingDue).isAfter(LocalDate.parse(pendingEnd));
                    }
                }
                if(pendingBeyondEnd)continue;
                pending.put("recurring_id",pendingRuleId);pending.put("due_date",pendingDue);
                pending.put("created_at",LocalDate.now().toString());
                int restoredCandidateCount=item.has("candidate_count")
                        ?item.optInt("candidate_count",0):0;
                // A legacy rule whose pause reason is unknown must remain a restore
                // decision after a backup/restore cycle. Never turn it into an ordinary
                // "register separate charge" prompt.
                try(Cursor ruleCursor=database.rawQuery(
                        "SELECT pause_reason FROM recurring WHERE _id=?",
                        new String[]{String.valueOf(pendingRuleId)})) {
                    if(ruleCursor.moveToFirst()&&"RESTORE_REVIEW".equals(ruleCursor.getString(0)))
                        restoredCandidateCount=-1;
                }
                // An outstanding decision remains valid after the instruction's end date.
                pending.put("candidate_count",restoredCandidateCount);
                database.insertWithOnConflict("recurring_pending_reviews",null,pending,
                        SQLiteDatabase.CONFLICT_REPLACE);
            }
            JSONArray keys=settings.names();
            if(keys!=null)for(int i=0;i<keys.length();i++) {
                String key=keys.getString(i);
                String setting=BackupSettingParser.normalize(key,settings.getString(key));
                putSetting(database,key,setting);
            }
            // All backups receive safe baseline/duplicate checks. Schedule migrations
            // run only for legacy backups created before backup_version was introduced.
            repairFutureDataStartDate(database);
            if(backupVersion<2) {
                repairLegacyMonthlyToYearlyTransitions(database);
                repairLegacyRecurringFrequencyTransitions(database);
            }
            repairLinkedPendingReviews(database);
            if(backupVersion<4)repairLegacyRestoredPausedReviews(database);
            repairRestoredEndedRecurringRules(database);
            refreshInactiveOverdueRecurringReviewNotice(database);
            pauseAmbiguousOverdueRecurringRules(database);
            reserveAutoincrementSequence(database,"transactions",
                    "SELECT _id AS i FROM transactions");
            reserveAutoincrementSequence(database,"recurring",
                    "SELECT _id AS i FROM recurring UNION ALL SELECT recurring_id AS i FROM transactions WHERE recurring_id>0");
            reserveAutoincrementSequence(database,"categories",
                    "SELECT _id AS i FROM categories UNION ALL SELECT category_id AS i FROM transactions UNION ALL SELECT category_id AS i FROM recurring");
            pruneUnusedCategoryImages(database);
            database.setTransactionSuccessful();
        } finally {
            database.endTransaction();
        }
    }

    private void reserveAutoincrementSequence(SQLiteDatabase database,String table,String idsSql) {
        long max=0;
        String sql="SELECT COALESCE(MAX(i),0) FROM ("+idsSql+
                " UNION ALL SELECT seq AS i FROM sqlite_sequence WHERE name=?)";
        try(Cursor c=database.rawQuery(sql,new String[]{table})) {
            if(c.moveToFirst())max=c.getLong(0);
        }
        database.execSQL("DELETE FROM sqlite_sequence WHERE name=?",new Object[]{table});
        database.execSQL("INSERT INTO sqlite_sequence(name,seq) VALUES(?,?)",
                new Object[]{table,max});
    }

    private void validateBackup(JSONObject root) throws Exception {
        String backupFormat=root.optString("format");
        boolean legacyFormat="budget-manager-backup-v1".equals(backupFormat);
        boolean currentFormat="budget-manager-backup-v4".equals(backupFormat);
        if(!legacyFormat&&!currentFormat)
            throw new Exception("קובץ הגיבוי אינו מזוהה או אינו נתמך בגרסה זו");
        JSONArray cats=root.optJSONArray("categories"),txs=root.optJSONArray("transactions");
        JSONArray rules=root.optJSONArray("recurring");
        JSONObject settings=root.optJSONObject("settings");
        if(root.has("backup_version")) {
            Object versionValue=root.opt("backup_version");
            if(!(versionValue instanceof Number)||
                    ((Number)versionValue).intValue()<1||
                    ((Number)versionValue).intValue()>4)
                throw new Exception("גרסת קובץ הגיבוי אינה נתמכת");
            int version=((Number)versionValue).intValue();
            if(currentFormat&&version!=4)
                throw new Exception("גרסת קובץ הגיבוי אינה תואמת לסוג הקובץ");
            if(legacyFormat&&version>3)
                throw new Exception("גרסת קובץ הגיבוי אינה נתמכת בגרסה זו");
        } else if(currentFormat) {
            throw new Exception("קובץ גיבוי חדש חסר מספר גרסה");
        }
        if(cats==null||txs==null||rules==null||settings==null)
            throw new Exception("הגיבוי חסר רשימת קטגוריות, תנועות, הוראות מחזוריות או הגדרות");
        JSONObject iconImages=root.optJSONObject("icon_images");
        if(root.has("icon_images")&&iconImages==null)
            throw new Exception("רשימת תמונות הקטגוריות בגיבוי אינה תקינה");
        if(iconImages!=null) {
            JSONArray imageKeys=iconImages.names();
            if(imageKeys!=null)for(int i=0;i<imageKeys.length();i++) {
                String key=imageKeys.getString(i);
                Object value=iconImages.opt(key);
                if(!(value instanceof String)||!((String)value).startsWith("IMG:")||
                        ((String)value).length()>170000)
                    throw new Exception("תמונת קטגוריה בגיבוי חסרה או גדולה מדי");
            }
        }
        JSONArray pendingReviews=root.optJSONArray("recurring_pending_reviews");
        if(root.has("recurring_pending_reviews")&&pendingReviews==null)throw new Exception("רשימת ההחלטות להוראות מחזוריות בגיבוי אינה תקינה");
        Set<Long> recurringIdsForPending=new HashSet<>();
        if(rules!=null)for(int i=0;i<rules.length();i++)recurringIdsForPending.add(backupLong(rules.getJSONObject(i),"id"));
        Set<String> pendingKeys=new HashSet<>();
        if(pendingReviews!=null)for(int i=0;i<pendingReviews.length();i++) {
            JSONObject item=pendingReviews.getJSONObject(i);long rid=backupLong(item,"recurring_id");String due=backupText(item,"due_date");
            try{LocalDate.parse(due);}catch(Exception invalid){throw new Exception("תאריך מועד לבדיקה בגיבוי אינו תקין");}
            if(!recurringIdsForPending.contains(rid)||!pendingKeys.add(rid+"|"+due))throw new Exception("מועד לבדיקה בגיבוי מצביע על הוראה חסרה או כפולה");
        }
        Set<Long> categoryIds=new HashSet<>();
        for(int i=0;i<cats.length();i++) {
            JSONObject o=cats.getJSONObject(i);
            long id=backupLong(o,"id");
            if(id<=0||!categoryIds.add(id))throw new Exception("מזהה קטגוריה לא תקין או כפול");
            backupText(o,"name");
            String categoryType=backupText(o,"type");backupType(categoryType);
            validateBackupIcon(o,"icon",iconImages);
            backupBudget(o,"monthly_budget");backupBudget(o,"weekly_budget");backupBudget(o,"yearly_budget");
        }
        Set<Long> transactionIds=new HashSet<>();
        Set<String> recurringSlots=new HashSet<>();
        for(int i=0;i<txs.length();i++) {
            JSONObject o=txs.getJSONObject(i);
            long id=backupLong(o,"id");
            if(id<=0||!transactionIds.add(id))throw new Exception("מזהה תנועה לא תקין או כפול");
            backupType(backupText(o,"type"));
            long amount=backupLong(o,"amount");
            if(amount<0)throw new Exception("סכום תנועה לא יכול להיות שלילי");
            if(backupNonNegative(o,"category_id")<0)throw new Exception("מזהה קטגוריה בתנועה אינו תקין");
            backupText(o,"category_name");validateBackupIcon(o,"category_icon",iconImages);
            backupOptionalText(o,"note");backupOptionalText(o,"payment");
            backupDate(backupText(o,"date"),"תאריך תנועה");
            long recurringId=backupNonNegative(o,"recurring_id");
            String due=backupOptionalText(o,"recurring_due");
            if(due!=null&&!due.trim().isEmpty()) {
                backupDate(due,"תאריך חיוב מחזורי");
                if(recurringId>0&&!recurringSlots.add(recurringId+"|"+due))
                    throw new Exception("נמצא חיוב מחזורי כפול לאותו מועד");
            }
        }
        if(rules!=null) {
            Set<Long> recurringIds=new HashSet<>();
            for(int i=0;i<rules.length();i++) {
                JSONObject o=rules.getJSONObject(i);
                long id=backupLong(o,"id");
                if(id<=0||!recurringIds.add(id))throw new Exception("מזהה הוראה מחזורית לא תקין או כפול");
                backupType(backupText(o,"type"));
                long amount=backupLong(o,"amount");
                if(amount<0)throw new Exception("סכום הוראה מחזורית לא יכול להיות שלילי");
                if(backupNonNegative(o,"category_id")<0)throw new Exception("מזהה קטגוריה בהוראה אינו תקין");
                backupText(o,"category_name");validateBackupIcon(o,"category_icon",iconImages);backupOptionalText(o,"note");
                backupOptionalText(o,"payment");
                String frequency=backupText(o,"frequency");
                if(!"MONTHLY".equals(frequency)&&!"WEEKLY".equals(frequency)&&
                        !"BIMONTHLY".equals(frequency)&&!"YEARLY".equals(frequency)&&
                        !"DAILY".equals(frequency))throw new Exception("תדירות הוראה מחזורית אינה תקינה");
                String next=backupText(o,"next_due");backupDate(next,"מועד החיוב הבא");
                String anchor=backupOptionalText(o,"anchor_date");
                if(anchor==null||anchor.trim().isEmpty())anchor=next;
                backupDate(anchor,"תאריך עוגן");
                String start=backupOptionalText(o,"start_date");
                if(start==null||start.trim().isEmpty())start=anchor;
                backupDate(start,"תאריך תחילת הוראה");
                long active=o.has("active")&&!o.isNull("active")?backupLong(o,"active"):1;
                if(active!=0&&active!=1)throw new Exception("מצב הוראה מחזורית אינו תקין");
                String end=backupOptionalText(o,"end_date");
                if(end!=null&&!end.trim().isEmpty()) {
                    backupDate(end,"תאריך סיום הוראה");
                    if(active==1&&LocalDate.parse(end).isBefore(LocalDate.parse(start))&&
                            LocalDate.parse(next).isAfter(LocalDate.parse(end)))
                        throw new Exception("תאריך הסיום קודם גם למועד החיוב הבא בהוראה פעילה");
                }
                String mode=backupOptionalText(o,"end_mode");
                if(mode!=null&&!mode.trim().isEmpty()&&!"NONE".equals(mode)&&!"DATE".equals(mode)&&!"DURATION".equals(mode))
                    throw new Exception("אופן סיום הוראה אינו תקין");
                long months=backupNonNegative(o,"duration_months");
                if("DURATION".equals(mode)&&(months<1||months>600))
                    throw new Exception("משך הוראה חייב להיות בין חודש אחד ל־600 חודשים");
            }
        }
        JSONArray settingKeys=settings.names();
        if(settingKeys!=null)for(int i=0;i<settingKeys.length();i++) {
            String key=settingKeys.getString(i);
            Object value=settings.get(key);
            if(!allowedBackupSetting(key))
                throw new Exception("מפתח הגדרה אינו מוכר בגיבוי: "+key);
            if(!(value instanceof String))
                throw new Exception("ערך הגדרה אינו טקסט תקין: "+key);
            String setting=(String)value;
            if("data_start_date".equals(key)&&!setting.trim().isEmpty()) {
                backupDate(setting,"תאריך תחילת הנתונים");
            }
            if("budget_cycle_start_day".equals(key)&&!setting.trim().isEmpty()) {
                long day=backupSettingLong(setting,key,false);
                if(day<1||day>31)throw new Exception("יום תחילת מחזור התקציב חייב להיות בין 1 ל־31");
            }
            if("opening_balance".equals(key)&&!setting.trim().isEmpty())
                backupSettingLong(setting,key,false);
            if(("monthly_budget".equals(key)||"yearly_budget".equals(key)||
                    "savings_goal_amount".equals(key)||"savings_goal_saved".equals(key))&&
                    !setting.trim().isEmpty()) {
                long budget=backupSettingLong(setting,key,true);
                if(budget>MoneyParser.MAX_AMOUNT_CENTS)
                    throw new Exception("התקציב או יעד החיסכון גדול מהמותר: "+key);
            }
        }
    }

    private static boolean allowedBackupSetting(String key) {
        if(key==null)return false;
        if("data_start_date".equals(key)||"budget_cycle_start_day".equals(key)||
                "opening_balance".equals(key)||"monthly_budget".equals(key)||
                "yearly_budget".equals(key)||"savings_goal_amount".equals(key)||
                "savings_goal_saved".equals(key)||"savings_goal_name".equals(key))return true;
        return key.matches("read_alert_[A-Za-z0-9_-]+");
    }

    private static void backupBudget(JSONObject row,String key) throws Exception {
        long value=backupNonNegative(row,key);
        if(value>MoneyParser.MAX_AMOUNT_CENTS)
            throw new Exception("התקציב גדול מהמותר: "+key);
    }

    private static long backupSettingLong(String value,String key,boolean nonNegative) throws Exception {
        try {
            long parsed=new java.math.BigDecimal(value).longValueExact();
            if(nonNegative&&parsed<0)throw new IllegalArgumentException("negative");
            return parsed;
        } catch(Exception error) {
            throw new Exception("ערך מספרי אינו תקין בהגדרה: "+key,error);
        }
    }

    private static long backupLong(JSONObject o,String key) throws Exception {
        Object value=o.get(key);
        try {
            return BackupNumberParser.toLongExact(value);
        } catch(IllegalArgumentException error) {
            throw new Exception("שדה מספרי חסר או לא תקין: "+key,error);
        }
    }
    private static long backupNonNegative(JSONObject o,String key) throws Exception {
        if(!o.has(key)||o.isNull(key))return 0;
        long value=backupLong(o,key);
        if(value<0)throw new Exception("ערך שלילי אינו תקין בשדה: "+key);
        return value;
    }
    private static String backupText(JSONObject o,String key) throws Exception {
        Object value=o.get(key);
        if(!(value instanceof String)||((String)value).trim().isEmpty())
            throw new Exception("שדה טקסט חסר או לא תקין: "+key);
        return (String)value;
    }
    private static String backupOptionalText(JSONObject o,String key) throws Exception {
        if(!o.has(key)||o.isNull(key))return null;
        Object value=o.get(key);
        if(!(value instanceof String))throw new Exception("שדה טקסט אופציונלי אינו תקין: "+key);
        return (String)value;
    }
    private static void backupType(String value) throws Exception {
        if(!"INCOME".equals(value)&&!"EXPENSE".equals(value))
            throw new Exception("סוג הכנסה או הוצאה אינו תקין");
    }
    private static void backupDate(String value,String label) throws Exception {
        try{LocalDate.parse(value);}
        catch(Exception e){throw new Exception(label+" אינו תאריך תקין (YYYY-MM-DD)");}
    }

    public String exportCsv() {
        StringBuilder out = new StringBuilder("\uFEFFתאריך,סוג,סכום בשקלים,קטגוריה,תיאור,אמצעי תשלום\n");
        try (Cursor c = getReadableDatabase().rawQuery("SELECT date,type,amount,category_name,note,payment FROM transactions ORDER BY date,_id", null)) {
            while (c.moveToNext()) {
                out.append(csv(c.getString(0))).append(',').append(csv("INCOME".equals(c.getString(1)) ? "הכנסה" : "הוצאה")).append(',');
                out.append(String.format(java.util.Locale.US, "%.2f", c.getLong(2) / 100.0)).append(',');
                out.append(csv(c.getString(3))).append(',').append(csv(c.getString(4))).append(',').append(csv(c.getString(5))).append('\n');
            }
        }
        return out.toString();
    }

    private String csv(String s) { return CsvSafety.escape(s); }

    public static class Category {
        public long id, monthlyBudget, weeklyBudget, yearlyBudget; public String name, icon, type;
        public Category(long id,String name,String icon,String type,long monthly,long weekly,long yearly){
            this.id=id;this.name=name;this.icon=icon;this.type=type;
            this.monthlyBudget=monthly;this.weeklyBudget=weekly;this.yearlyBudget=yearly;
        }
        public Category(long id,String name,String icon,String type,long monthly,long yearly){
            this(id,name,icon,type,monthly,0,yearly);
        }
        @Override public String toString(){return (icon!=null&&icon.startsWith("IMG:")?"🖼️":icon)+" "+name;}
    }
    public static class TransactionRecord {
        public long id, amount, categoryId, recurringId; public String type, categoryName, categoryIcon, note, date, payment;
        public TransactionRecord(long id,String type,long amount,long categoryId,String name,String icon,String note,String date,String payment,long recurringId){this.id=id;this.type=type;this.amount=amount;this.categoryId=categoryId;this.categoryName=name;this.categoryIcon=icon;this.note=note;this.date=date;this.payment=payment;this.recurringId=recurringId;}
    }
    public static class TransactionListSummary {
        public final long count,incomeTotal,expenseTotal;
        public TransactionListSummary(long count,long incomeTotal,long expenseTotal) {
            this.count=count;this.incomeTotal=incomeTotal;this.expenseTotal=expenseTotal;
        }
    }
    public static class CategoryTotal {
        public long categoryId,total;
        public String name,icon;
        public CategoryTotal(String n,String i,long t){this(0,n,i,t);}
        public CategoryTotal(long id,String n,String i,long t){categoryId=id;name=n;icon=i;total=t;}
    }
    public static class RecurringForecastItem {
        public final RecurringRule rule;
        public final String dueDate;
        public RecurringForecastItem(RecurringRule rule,String dueDate) {
            this.rule=rule;
            this.dueDate=dueDate;
        }
    }
    public static class ManualOccurrenceMatch {
        public final long transactionId,amount,existingTransactionId,existingAmount;
        public final String date,note,matchedDue,existingDate,existingNote,existingPayment,manualPayment;
        public final boolean occupied,amountExact;
        public final long amountDifference;
        public final int existingTransactionCount;
        public ManualOccurrenceMatch(long transactionId,String date,long amount,String note,String matchedDue) {
            this(transactionId,date,amount,note,matchedDue,false,0,"","",0,0,"","",true,0);
        }
        public ManualOccurrenceMatch(long transactionId,String date,long amount,String note,String matchedDue,
                boolean occupied,long existingTransactionId,String existingDate,String existingNote,
                int existingTransactionCount,long existingAmount,String existingPayment,String manualPayment) {
            this(transactionId,date,amount,note,matchedDue,occupied,existingTransactionId,existingDate,existingNote,
                    existingTransactionCount,existingAmount,existingPayment,manualPayment,true,0);
        }
        public ManualOccurrenceMatch(long transactionId,String date,long amount,String note,String matchedDue,
                boolean occupied,long existingTransactionId,String existingDate,String existingNote,
                int existingTransactionCount,long existingAmount,String existingPayment,String manualPayment,
                boolean amountExact,long amountDifference) {
            this.transactionId=transactionId;this.date=date;this.amount=amount;
            this.note=note==null?"":note;this.matchedDue=matchedDue;
            this.occupied=occupied;this.existingTransactionId=existingTransactionId;
            this.existingDate=existingDate==null?"":existingDate;
            this.existingNote=existingNote==null?"":existingNote;
            this.existingTransactionCount=existingTransactionCount;
            this.existingAmount=existingAmount;
            this.existingPayment=existingPayment==null?"":existingPayment;
            this.manualPayment=manualPayment==null?"":manualPayment;
            this.amountExact=amountExact;this.amountDifference=amountDifference;
        }
    }
    public static class RecurringPendingReview {
        public final long recurringId,amount;
        public final String dueDate,categoryName,note,frequency;
        public final boolean ruleActive,restoreReview,chargeAlreadyRegistered;
        public RecurringPendingReview(long id,String due,long amount,String category,String note,String frequency,boolean active) {
            this(id,due,amount,category,note,frequency,active,false,false);
        }
        public RecurringPendingReview(long id,String due,long amount,String category,String note,String frequency,
                boolean active,boolean restoreReview) {
            this(id,due,amount,category,note,frequency,active,restoreReview,false);
        }
        public RecurringPendingReview(long id,String due,long amount,String category,String note,String frequency,
                boolean active,boolean restoreReview,boolean chargeAlreadyRegistered) {
            recurringId=id;dueDate=due;this.amount=amount;categoryName=category;this.note=note;
            this.frequency=frequency;ruleActive=active;this.restoreReview=restoreReview;
            this.chargeAlreadyRegistered=chargeAlreadyRegistered;
        }
    }

    public static class RecurringActivationPreview {
        public final int overdueOccurrences,missingOccurrences,alreadyRecordedOccurrences;
        public final int manualReviewDueCount;
        public final long missingTotalAmount;
        public final List<ManualOccurrenceMatch> manualMatches;
        public final String nextDueAfterCatchUp;
        public RecurringActivationPreview(int overdue,int missing,int recorded,
                List<ManualOccurrenceMatch> manualMatches,long missingTotalAmount,String nextDue) {
            this(overdue,missing,recorded,manualMatches==null?0:manualMatches.size(),
                    manualMatches,missingTotalAmount,nextDue);
        }
        public RecurringActivationPreview(int overdue,int missing,int recorded,int manualReviewDueCount,
                List<ManualOccurrenceMatch> manualMatches,long missingTotalAmount,String nextDue) {
            this.overdueOccurrences=overdue;this.missingOccurrences=missing;
            this.alreadyRecordedOccurrences=recorded;this.manualReviewDueCount=manualReviewDueCount;
            this.missingTotalAmount=missingTotalAmount;
            this.manualMatches=new ArrayList<>(manualMatches);
            this.nextDueAfterCatchUp=nextDue;
        }
    }

    public static class RecurringActivationResult {
        public final int overdueOccurrences,createdOccurrences,manualMatches,alreadyRecordedOccurrences,skippedOccurrences;
        public final boolean ended;
        public final String nextDue;
        public RecurringActivationResult(int overdue,int created,int manualMatches,int recorded,
                int skipped,boolean ended,String nextDue) {
            this.overdueOccurrences=overdue;this.createdOccurrences=created;
            this.manualMatches=manualMatches;this.alreadyRecordedOccurrences=recorded;
            this.skippedOccurrences=skipped;this.ended=ended;this.nextDue=nextDue;
        }
    }
    public static class PaymentTotal {
        public String method;
        public long total;
        public PaymentTotal(String method,long total){this.method=method;this.total=total;}
    }
    public static class RecurringRule {
        public long id,amount,categoryId;
        public String type,categoryName,categoryIcon,note,payment,frequency,nextDue,endDate,anchorDate,startDate,endMode;
        public int durationMonths;
        public boolean active;
        public String pauseReason="NONE";
        public RecurringRule(long id,String type,long amount,long categoryId,String name,String icon,String note,
                             String payment,String frequency,String nextDue,String endDate,String anchorDate,
                             String endMode,int durationMonths,boolean active) {
            this.id=id;this.type=type;this.amount=amount;this.categoryId=categoryId;
            this.categoryName=name;this.categoryIcon=icon;this.note=note;
            this.payment=normalizeRecurringPayment(payment);this.frequency=frequency;
            this.nextDue=nextDue;this.endDate=endDate;
            this.anchorDate=anchorDate==null||anchorDate.trim().isEmpty()?nextDue:anchorDate;
            this.startDate=this.anchorDate;
            this.endMode=endMode==null||endMode.trim().isEmpty()
                    ?((endDate==null||endDate.trim().isEmpty())?"NONE":"DATE"):endMode;
            this.durationMonths=durationMonths;
            this.active=active;
        }
        public RecurringRule(long id,String type,long amount,long categoryId,String name,String icon,String note,
                             String frequency,String nextDue,String endDate,String anchorDate,
                             String endMode,int durationMonths,boolean active) {
            this(id,type,amount,categoryId,name,icon,note,"הוראת קבע",frequency,nextDue,endDate,
                    anchorDate,endMode,durationMonths,active);
        }
        public RecurringRule(long id,String type,long amount,long categoryId,String name,String icon,String note,
                             String frequency,String nextDue,String endDate,String anchorDate,boolean active) {
            this(id,type,amount,categoryId,name,icon,note,"הוראת קבע",frequency,nextDue,endDate,
                    anchorDate,(endDate==null||endDate.trim().isEmpty())?"NONE":"DATE",0,active);
        }
        public RecurringRule(long id,String type,long amount,long categoryId,String name,String icon,String note,
                             String frequency,String nextDue,String endDate,boolean active) {
            this(id,type,amount,categoryId,name,icon,note,frequency,nextDue,endDate,nextDue,active);
        }
    }
}
