package com.avicp2023.budgetmanager;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONArray;
import org.json.JSONObject;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.time.LocalDate;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class BudgetDbInvariantTest {
    private Context context;
    private BudgetDb db;

    @Before public void setUp() {
        context=RuntimeEnvironment.getApplication();
        context.deleteDatabase("budget_manager.db");
        db=new BudgetDb(context);
        db.getWritableDatabase();
    }

    @After public void tearDown() {
        if(db!=null)db.close();
        if(context!=null)context.deleteDatabase("budget_manager.db");
    }

    @Test public void recurringForecastForRuleReturnsOnlyThatInstruction() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate today=LocalDate.now();
        long firstRule=db.addRecurring("EXPENSE",10000,category,"הוראה ראשונה",
                "כרטיס אשראי","YEARLY",today.plusDays(10).toString(),"","NONE",0);
        db.addRecurring("EXPENSE",20000,category,"הוראה שנייה",
                "כרטיס אשראי","YEARLY",today.plusDays(20).toString(),"","NONE",0);

        List<BudgetDb.RecurringForecastItem> selected=
                db.recurringForecastItemsForRule(firstRule,today.toString(),today.plusMonths(12).toString());

        assertEquals(1,selected.size());
        assertEquals(firstRule,selected.get(0).rule.id);
        assertEquals(today.plusDays(10).toString(),selected.get(0).dueDate);
    }

    @Test public void standaloneRecurringCanStartAtNextFutureDueWithoutChangingItsOriginalAnchor() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate originalStart=LocalDate.now().minusMonths(3);
        long ruleId=db.addRecurring("EXPENSE",12500,category,"הוראה עם התחלה בעבר",
                "כרטיס אשראי","MONTHLY",originalStart.toString(),"","NONE",0,true);

        BudgetDb.RecurringRule rule=db.recurringRule(ruleId);
        assertEquals(originalStart.toString(),rule.anchorDate);
        assertEquals(originalStart.toString(),rule.startDate);
        assertTrue(LocalDate.parse(rule.nextDue).isAfter(LocalDate.now()));
        db.processRecurring();

        try(Cursor rows=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(ruleId)})) {
            assertTrue(rows.moveToFirst());
            assertEquals(0,rows.getInt(0));
        }
    }

    @Test public void transactionBasedRecurringCanSkipMissedSlotsButKeepTheFirstTransaction() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate originalStart=LocalDate.now().minusMonths(3);
        long transactionId=db.addTransactionWithRecurring("EXPENSE",12500,category,
                "תנועה ראשונה בסדרה",originalStart.toString(),"כרטיס אשראי",
                "MONTHLY","","NONE",0,0,true);
        assertTrue(transactionId>0);
        long ruleId=0;
        try(Cursor row=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id FROM transactions WHERE _id=?",
                new String[]{String.valueOf(transactionId)})) {
            assertTrue(row.moveToFirst());
            ruleId=row.getLong(0);
        }
        assertTrue(ruleId>0);
        BudgetDb.RecurringRule rule=db.recurringRule(ruleId);
        assertEquals(originalStart.toString(),rule.anchorDate);
        assertTrue(LocalDate.parse(rule.nextDue).isAfter(LocalDate.now()));
        db.processRecurring();

        try(Cursor rows=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(ruleId)})) {
            assertTrue(rows.moveToFirst());
            assertEquals(1,rows.getInt(0));
        }
    }

    @Test public void explicitEarlierDataStartCanBeSavedWithoutChangingTransactions() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate today=LocalDate.now();
        db.addTransaction("EXPENSE",10000,category,"תנועה ראשונה",today.toString(),"מזומן");
        LocalDate earlier=today.minusDays(12);
        db.setDataStartDate(earlier.toString());
        assertEquals(earlier.toString(),db.dataStartDate());
        assertEquals(1,db.transactions("","ALL",today.toString(),today.toString()).size());
    }

    @Test public void ambiguousManualPaymentQueuesOnlyOneDueAndDoesNotPauseRecurringRule() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now();
        db.addTransaction("EXPENSE",5000,category,"תשלום שהוזן ידנית",due.toString(),"מזומן");
        long ruleId=db.addRecurring("EXPENSE",5000,category,"תרומה קבועה",
                "כרטיס אשראי","MONTHLY",due.toString(),"","NONE",0);

        db.processRecurring();

        BudgetDb.RecurringRule rule=db.recurringRule(ruleId);
        assertTrue("the instruction remains active while the meaningful match awaits a decision",rule.active);
        assertEquals(due.plusMonths(1).toString(),rule.nextDue);
        assertEquals(1,db.pendingRecurringReviewCount());
        assertFalse(db.pendingRecurringReviews().get(0).chargeAlreadyRegistered);
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(ruleId)})) {
            assertTrue(c.moveToFirst());
            assertEquals("the meaningful manual match must hold the planned charge",0,c.getInt(0));
        }
    }


    @Test public void pendingReviewCanResolveAsSeparatePaymentAndPreserveManualTransaction() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now();
        long manualId=db.addTransaction("EXPENSE",5000,category,"תרומה נפרדת",due.toString(),"מזומן");
        long ruleId=db.addRecurring("EXPENSE",5000,category,"הוראת תרומה",
                "כרטיס אשראי","MONTHLY",due.toString(),"","NONE",0);
        db.processRecurring();
        assertEquals(1,db.pendingRecurringReviewCount());

        db.resolvePendingRecurringReviewAsSeparate(ruleId,due.toString());

        assertEquals(0,db.pendingRecurringReviewCount());
        assertTrue(db.recurringRule(ruleId).active);
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*),SUM(CASE WHEN recurring_id=0 THEN 1 ELSE 0 END),SUM(CASE WHEN recurring_id=? THEN 1 ELSE 0 END) " +
                        "FROM transactions WHERE type='EXPENSE' AND category_id=? AND amount=5000 AND date=?",
                new String[]{String.valueOf(ruleId),String.valueOf(category.id),due.toString()})) {
            assertTrue(c.moveToFirst());
            assertEquals(2,c.getInt(0));
            assertEquals(1,c.getInt(1));
            assertEquals(1,c.getInt(2));
        }
        try(Cursor c=db.getReadableDatabase().rawQuery("SELECT recurring_id FROM transactions WHERE _id=?",
                new String[]{String.valueOf(manualId)})) {
            assertTrue(c.moveToFirst());
            assertEquals(0,c.getLong(0));
        }
    }

    @Test public void pendingReviewCanLinkManualPaymentAndAvoidDuplicate() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now();
        long manualId=db.addTransaction("EXPENSE",5000,category,"התשלום שכבר בוצע",due.toString(),"מזומן");
        long ruleId=db.addRecurring("EXPENSE",5000,category,"תרומה קבועה",
                "כרטיס אשראי","MONTHLY",due.toString(),"","NONE",0);
        db.processRecurring();
        assertEquals(1,db.pendingRecurringReviewCount());
        List<BudgetDb.ManualOccurrenceMatch> matches=db.previewManualTransactionsForDue(ruleId,due.toString());
        assertEquals(1,matches.size());
        assertEquals(manualId,matches.get(0).transactionId);

        db.linkManualTransactionToRecurring(ruleId,manualId,due.toString(),
                db.recurringOccurrenceIdForDue(ruleId,due.toString()));

        assertEquals(0,db.pendingRecurringReviewCount());
        assertTrue(db.recurringRule(ruleId).active);
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id,recurring_due FROM transactions WHERE _id=?",
                new String[]{String.valueOf(manualId)})) {
            assertTrue(c.moveToFirst());
            assertEquals(ruleId,c.getLong(0));
            assertEquals(due.toString(),c.getString(1));
        }
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",new String[]{String.valueOf(ruleId)})) {
            assertTrue(c.moveToFirst());
            assertEquals(1,c.getInt(0));
        }
    }

    @Test public void closeAmountPaidBeforeDueIsReviewedButNotOfferedForManualLink() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now().minusDays(2);
        LocalDate earlyPayment=due.minusDays(1);
        long manualId=db.addTransaction("EXPENSE",41230,category,"תשלום מוקדם בסכום משתנה",
                earlyPayment.toString(),"מזומן");
        long ruleId=db.addRecurring("EXPENSE",35000,category,"חיוב קבוע",
                "כרטיס אשראי","MONTHLY",due.toString(),"","NONE",0);

        db.processRecurring();

        List<BudgetDb.RecurringPendingReview> pending=db.pendingRecurringReviews();
        assertEquals(1,pending.size());
        assertEquals(due.toString(),pending.get(0).dueDate);
        assertTrue("a close but different amount is reviewed by duplicate prevention, not offered for linking",
                db.previewManualTransactionsForDue(ruleId,due.toString()).isEmpty());
        assertTrue("the monthly instruction remains active",db.recurringRule(ruleId).active);
        try(Cursor rows=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id,amount FROM transactions WHERE _id=?",
                new String[]{String.valueOf(manualId)})) {
            assertTrue(rows.moveToFirst());
            assertEquals(0L,rows.getLong(0));
            assertEquals(41230L,rows.getLong(1));
        }
    }

    @Test public void linkResumesOnlyLegacySystemPausedRuleAndDoesNotResumeUserPausedRule() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now();
        long systemRule=db.addRecurring("EXPENSE",7000,category,"הוראה מערכתית",
                "כרטיס אשראי","MONTHLY",due.toString(),"","NONE",0);
        long systemManual=db.addTransaction("EXPENSE",7000,category,"תשלום ידני",due.toString(),"מזומן");
        ContentValues systemPause=new ContentValues();
        systemPause.put("active",0);systemPause.put("pause_reason","REVIEW");
        db.getWritableDatabase().update("recurring",systemPause,"_id=?",new String[]{String.valueOf(systemRule)});
        ContentValues pending=new ContentValues();
        pending.put("recurring_id",systemRule);pending.put("due_date",due.toString());
        db.getWritableDatabase().insertOrThrow("recurring_pending_reviews",null,pending);

        db.linkManualTransactionToRecurring(systemRule,systemManual,due.toString());

        assertTrue("linking resolves an automatic review pause",db.recurringRule(systemRule).active);
        assertEquals("NONE",db.recurringRule(systemRule).pauseReason);

        long userRule=db.addRecurring("EXPENSE",8000,category,"הוראה שהושהתה ידנית",
                "כרטיס אשראי","MONTHLY",due.toString(),"","NONE",0);
        long userManual=db.addTransaction("EXPENSE",8000,category,"תשלום ידני נפרד",due.toString(),"מזומן");
        db.toggleRecurring(userRule,false);
        ContentValues userPending=new ContentValues();
        userPending.put("recurring_id",userRule);userPending.put("due_date",due.toString());
        db.getWritableDatabase().insertOrThrow("recurring_pending_reviews",null,userPending);

        db.linkManualTransactionToRecurring(userRule,userManual,due.toString());

        assertFalse("linking must not override a deliberate user pause",db.recurringRule(userRule).active);
        assertEquals("USER",db.recurringRule(userRule).pauseReason);
    }

    @Test public void recurringPendingDecisionAndPauseReasonSurviveBackupRestore() throws Exception {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now();
        long ruleId=db.addRecurring("EXPENSE",9000,category,"חיוב לבדיקה",
                "כרטיס אשראי","MONTHLY",due.toString(),"","NONE",0);
        insertRecurringTransaction(ruleId,9000,category,"חיוב מחזורי שכבר נרשם",
                due.toString(),due.toString());
        ContentValues pending=new ContentValues();
        pending.put("recurring_id",ruleId);pending.put("due_date",due.toString());
        pending.put("candidate_count",1);
        db.getWritableDatabase().insertOrThrow("recurring_pending_reviews",null,pending);

        String backup=db.exportJson();
        JSONObject root=new JSONObject(backup);
        assertEquals(4,root.getInt("backup_version"));
        assertEquals("budget-manager-backup-v4",root.getString("format"));
        assertEquals(1,root.getJSONArray("recurring_pending_reviews").length());
        db.importJson(backup);

        assertEquals(1,db.pendingRecurringReviewCount());
        assertTrue("an unresolved warning must survive restore alongside its scheduled charge",
                db.pendingRecurringReviews().get(0).chargeAlreadyRegistered);
        assertEquals("NONE",db.recurringRule(ruleId).pauseReason);
    }


    @Test public void recurringRuleCannotBeEditedWhileAChargeDecisionIsPending() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now();
        db.addTransaction("EXPENSE",5000,category,"תשלום ידני",due.toString(),"מזומן");
        long id=db.addRecurring("EXPENSE",5000,category,"הוראה מקורית",
                "כרטיס אשראי","MONTHLY",due.toString(),"","NONE",0);
        db.processRecurring();
        assertTrue(db.hasPendingRecurringReviews(id));
        try {
            db.updateRecurring(id,"EXPENSE",6500,category,"הוראה ששונתה",
                    "כרטיס אשראי","MONTHLY",db.recurringRule(id).nextDue,"","NONE",0);
        } catch(IllegalStateException expected) {
            assertEquals("יש מועדי חיוב שטרם נרשמו וממתינים להחלטה. יש לפתור אותם לפני שינוי ההוראה.",
                    expected.getMessage());
            assertEquals(5000L,db.recurringRule(id).amount);
            return;
        }
        throw new AssertionError("a recurring rule with unresolved due dates must not be edited");
    }

    @Test public void upgradeRecognizesLegacyAutomaticPauseUsingInstructionNoteAndLinkResumesIt() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now().minusDays(1);
        long manualId=db.addTransaction("EXPENSE",350000,category,"שכירות ששולמה ידנית",
                due.toString(),"מזומן");
        long ruleId=db.addRecurring("EXPENSE",350000,category,"שכירות קבועה",
                "כרטיס אשראי","MONTHLY",due.toString(),"","NONE",0);
        db.toggleRecurring(ruleId,false);
        db.setSetting("runtime_recurring_repair_review_pending","1");
        db.setSetting("runtime_recurring_repair_review_details",
                "שכירות קבועה — 3500.00 ₪ — מועד לבדיקה: "+due+" — ההוראה הושהתה כדי למנוע חיוב כפול.");

        db.onUpgrade(db.getWritableDatabase(),13,14);

        assertFalse(db.recurringRule(ruleId).active);
        assertEquals("REVIEW",db.recurringRule(ruleId).pauseReason);
        assertEquals(1,db.pendingRecurringReviewCount());

        db.linkManualTransactionToRecurring(ruleId,manualId,due.toString());

        assertTrue("linking the matching manual payment resumes an automatically paused rule",
                db.recurringRule(ruleId).active);
        assertEquals("NONE",db.recurringRule(ruleId).pauseReason);
        assertEquals(0,db.pendingRecurringReviewCount());
        assertEquals(due.plusMonths(1).toString(),db.recurringRule(ruleId).nextDue);
    }

    @Test public void upgradeRecognizesExactLegacyFrequencyRepairPauseWithoutDetails() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now().minusDays(1);
        LocalDate originalStart=due.minusYears(1);
        long ruleId=db.addRecurring("EXPENSE",12000,category,"הוראה שנתית ישנה",
                "כרטיס אשראי","YEARLY",due.toString(),"","NONE",0);
        insertRecurringTransaction(ruleId,12000,category,"חיוב קודם",
                originalStart.toString(),originalStart.toString());
        ContentValues legacy=new ContentValues();
        legacy.put("start_date",originalStart.toString());
        legacy.put("anchor_date",due.toString());
        legacy.put("next_due",due.toString());
        legacy.put("schedule_start_date",due.toString());
        legacy.put("active",0);
        legacy.put("pause_reason","USER");
        db.getWritableDatabase().update("recurring",legacy,"_id=?",new String[]{String.valueOf(ruleId)});
        db.setSetting("runtime_recurring_repair_review_pending","1");
        db.setSetting("runtime_recurring_repair_review_details","");

        db.onUpgrade(db.getWritableDatabase(),13,14);

        assertEquals("REVIEW",db.recurringRule(ruleId).pauseReason);
        assertEquals(1,db.pendingRecurringReviewCount());

        long manualId=db.addTransaction("EXPENSE",12000,category,"תשלום שכבר בוצע",
                due.toString(),"מזומן");
        db.linkManualTransactionToRecurring(ruleId,manualId,due.toString());

        assertTrue(db.recurringRule(ruleId).active);
        assertEquals("NONE",db.recurringRule(ruleId).pauseReason);
        assertEquals(due.plusYears(1).toString(),db.recurringRule(ruleId).nextDue);
        assertEquals(0,db.pendingRecurringReviewCount());
    }

    @Test public void creatingRecurringRuleLinksExistingFirstManualEntryWithoutAddingDuplicate() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate firstDue=LocalDate.now();
        long manualId=db.addTransaction("EXPENSE",123,category,"תשלום שכבר הוזן",
                firstDue.toString(),"כרטיס אשראי");

        List<BudgetDb.ManualOccurrenceMatch> matches=
                db.previewManualTransactionsForNewRecurring("EXPENSE",123,category,
                        firstDue.toString(),"MONTHLY");
        assertEquals("the same-day manual payment must be offered for the first due date",
                1,matches.size());
        assertEquals(manualId,matches.get(0).transactionId);
        assertEquals(firstDue.toString(),matches.get(0).matchedDue);

        long returnedTransactionId=db.addTransactionWithRecurring("EXPENSE",123,category,
                "תשלום חודשי",firstDue.toString(),"כרטיס אשראי","MONTHLY","","NONE",0,manualId);
        assertEquals("linking should reuse the existing transaction ID",manualId,returnedTransactionId);

        long ruleId;
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id,recurring_due FROM transactions WHERE _id=?",
                new String[]{String.valueOf(manualId)})) {
            assertTrue(c.moveToFirst());
            ruleId=c.getLong(0);
            assertTrue("the existing manual row must now belong to the new rule",ruleId>0);
            assertEquals(firstDue.toString(),c.getString(1));
        }
        assertEquals("the next date should be the next monthly occurrence",
                firstDue.plusMonths(1).toString(),db.recurringRule(ruleId).nextDue);
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE type='EXPENSE' AND amount=123 AND category_id=? AND date=?",
                new String[]{String.valueOf(category.id),firstDue.toString()})) {
            assertTrue(c.moveToFirst());
            assertEquals("creating the rule must not add a second row for the same payment",
                    1,c.getInt(0));
        }

        db.processRecurring();
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(ruleId)})) {
            assertTrue(c.moveToFirst());
            assertEquals("processing after creation must not duplicate the linked first occurrence",
                    1,c.getInt(0));
        }
    }

    @Test public void creatingRecurringRuleRejectsManualTransactionOutsideFirstPeriodAtomically() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate firstDue=LocalDate.now();
        long manualId=db.addTransaction("EXPENSE",123,category,"תשלום ישן",
                firstDue.minusMonths(2).toString(),"כרטיס אשראי");
        try {
            db.addTransactionWithRecurring("EXPENSE",123,category,"תשלום חודשי",
                    firstDue.toString(),"כרטיס אשראי","MONTHLY","","NONE",0,manualId);
        } catch(IllegalStateException expected) {
            try(Cursor c=db.getReadableDatabase().rawQuery(
                    "SELECT COUNT(*) FROM recurring",null)) {
                assertTrue(c.moveToFirst());
                assertEquals("the invalid link must not leave a new recurring rule",0,c.getInt(0));
            }
            try(Cursor c=db.getReadableDatabase().rawQuery(
                    "SELECT recurring_id FROM transactions WHERE _id=?",
                    new String[]{String.valueOf(manualId)})) {
                assertTrue(c.moveToFirst());
                assertEquals("the existing transaction must remain unchanged",0,c.getLong(0));
            }
            return;
        }
        throw new AssertionError("a manual transaction outside the first period must be rejected");
    }

    @Test public void linksManualTransactionToExistingWeeklyRecurringInstructionWithoutDuplicate() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now().minusDays(1);
        long ruleId=db.addRecurring("EXPENSE",137,category,"בדיקת קישור",
                "כרטיס אשראי","WEEKLY",due.toString(),"","NONE",0);
        LocalDate manualDate=due.minusDays(2);
        long transactionId=db.addTransaction("EXPENSE",137,category,
                "תנועה ידנית לבדיקה",manualDate.toString(),"כרטיס אשראי");

        List<BudgetDb.ManualOccurrenceMatch> matches=
                db.previewManualTransactionsForRecurring(ruleId);
        assertEquals("the manual payment before the due date must be offered",1,matches.size());
        assertEquals(transactionId,matches.get(0).transactionId);
        assertEquals(due.toString(),matches.get(0).matchedDue);

        db.linkManualTransactionToRecurring(ruleId,transactionId,due.toString());
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id,recurring_due FROM transactions WHERE _id=?",
                new String[]{String.valueOf(transactionId)})) {
            assertTrue(c.moveToFirst());
            assertEquals(ruleId,c.getLong(0));
            assertEquals(due.toString(),c.getString(1));
        }

        // Processing the now-due rule must see the linked row and not insert a duplicate.
        db.processRecurring();
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(ruleId)})) {
            assertTrue(c.moveToFirst());
            assertEquals(1,c.getInt(0));
        }
    }

    @Test public void replacesRecordedWeeklyOccurrenceWithMatchingManualTransaction() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now().minusDays(6);
        long ruleId=db.addRecurring("EXPENSE",137,category,"בדיקת החלפה",
                "כרטיס אשראי","WEEKLY",due.toString(),"","NONE",0);
        // The regular processor creates the recurring row and advances next_due.
        // Only after that do we add the manual entry, to model an already-posted
        // recurring charge that is subsequently reconciled with a manually entered payment.
        db.processRecurring();
        assertEquals(due.plusWeeks(1).toString(),db.recurringRule(ruleId).nextDue);

        LocalDate manualDate=due.minusDays(3);
        long manualId=db.addTransaction("EXPENSE",137,category,
                "התנועה הידנית לבדיקה",manualDate.toString(),"כרטיס אשראי");

        List<BudgetDb.ManualOccurrenceMatch> matches=
                db.previewManualTransactionsForRecurring(ruleId);
        BudgetDb.ManualOccurrenceMatch found=null;
        for(BudgetDb.ManualOccurrenceMatch match:matches) {
            if(match.transactionId==manualId)found=match;
        }
        assertTrue("the earlier manual transaction must be offered",found!=null);
        assertEquals(due.toString(),found.matchedDue);
        assertTrue("the previous occurrence is already occupied",found.occupied);
        assertTrue("exactly one existing recurring row can be replaced",
                found.existingTransactionId>0);

        long generatedId=found.existingTransactionId;
        db.linkManualTransactionToRecurring(ruleId,manualId,due.toString(),generatedId);

        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id,recurring_due FROM transactions WHERE _id=?",
                new String[]{String.valueOf(manualId)})) {
            assertTrue(c.moveToFirst());
            assertEquals(ruleId,c.getLong(0));
            assertEquals(due.toString(),c.getString(1));
        }
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE _id=?",
                new String[]{String.valueOf(generatedId)})) {
            assertTrue(c.moveToFirst());
            assertEquals("the replaced generated row must be removed",0,c.getInt(0));
        }
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(ruleId)})) {
            assertTrue(c.moveToFirst());
            assertEquals("only the selected manual row remains for the rule",1,c.getInt(0));
        }

        db.processRecurring();
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(ruleId)})) {
            assertTrue(c.moveToFirst());
            assertEquals("processing again must not recreate the replaced occurrence",1,c.getInt(0));
        }
    }

    @Test public void recurringProcessingQueuesManualMatchWithoutPausingInstruction() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now();
        long manualId=db.addTransaction("EXPENSE",137,category,
                "תשלום שהוזן ידנית",due.toString(),"כרטיס אשראי");
        long ruleId=db.addRecurring("EXPENSE",137,category,"תשלום קבוע",
                "כרטיס אשראי","MONTHLY",due.toString(),"","NONE",0);

        db.processRecurring();

        assertTrue(db.recurringRule(ruleId).active);
        assertEquals(due.plusMonths(1).toString(),db.recurringRule(ruleId).nextDue);
        assertEquals(1,db.pendingRecurringReviewCount());
        assertFalse(db.pendingRecurringReviews().get(0).chargeAlreadyRegistered);
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(ruleId)})) {
            assertTrue(c.moveToFirst());
            assertEquals("the manual match holds back the scheduled charge",0,c.getInt(0));
        }
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE _id=?",
                new String[]{String.valueOf(manualId)})) {
            assertTrue(c.moveToFirst());assertEquals(1,c.getInt(0));
        }
        List<BudgetDb.ManualOccurrenceMatch> candidates=db.previewManualTransactionsForRecurring(ruleId);
        assertEquals(1,candidates.size());
        assertEquals(manualId,candidates.get(0).transactionId);
    }


    @Test public void backupStoresRepeatedCustomCategoryImageOnlyOnceAndRestoresIt() throws Exception {
        String image="IMG:"+new String(new char[8000]).replace('\0','A');
        long categoryId=db.addCategory("קטגוריה עם תמונה",image,"EXPENSE",0,0,0);
        BudgetDb.Category category=findCategory(categoryId);
        for(int i=0;i<80;i++)
            db.addTransaction("EXPENSE",100+i,category,"תנועה "+i,
                    LocalDate.now().minusDays(i%20).toString(),"כרטיס אשראי");

        String backup=db.exportJson();
        int first=backup.indexOf(image);
        assertTrue("the image must be included in the backup",first>=0);
        assertEquals("the same image should be serialized only once",-1,
                backup.indexOf(image,first+image.length()));
        assertTrue("transaction rows should refer to the shared image",
                backup.contains("IMGREF:image1"));
        db.previewBackup(backup);
        db.importJson(backup);

        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*),COUNT(DISTINCT category_icon),MIN(category_icon) "+
                        "FROM transactions WHERE category_id=?",
                new String[]{String.valueOf(categoryId)})) {
            assertTrue(c.moveToFirst());
            assertEquals("all historical transaction icons must be restored",80,c.getInt(0));
            assertEquals("all historical rows should point to one shared image",1,c.getInt(1));
            assertTrue(c.getString(2).startsWith("IMGREF:"));
        }
        assertEquals("the category image itself must also be restored",image,
                findCategory(categoryId).icon);
        List<BudgetDb.TransactionRecord> restoredRows=db.transactions("תנועה 0","ALL");
        assertEquals(1,restoredRows.size());
        assertEquals(image,restoredRows.get(0).categoryIcon);
        try(Cursor c=db.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM category_images",null)) {
            assertTrue(c.moveToFirst());
            assertEquals(1,c.getInt(0));
        }
    }

    @Test public void versionedCurrentBackupDoesNotRunLegacyYearlyScheduleRepair() throws Exception {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate lastRecorded=LocalDate.now().withDayOfMonth(10);
        LocalDate originalStart=lastRecorded.minusMonths(2);
        LocalDate legacyLookingNext=lastRecorded.plusMonths(1);
        long ruleId=db.addRecurring("EXPENSE",12000,category,"בדיקת שחזור שנתית",
                "כרטיס אשראי","YEARLY",originalStart.toString(),"","NONE",0);
        long transactionId=db.addTransaction("EXPENSE",12000,category,"חיוב קודם",
                lastRecorded.toString(),"כרטיס אשראי");
        ContentValues linked=new ContentValues();
        linked.put("recurring_id",ruleId);
        linked.put("recurring_due",lastRecorded.toString());
        db.getWritableDatabase().update("transactions",linked,"_id=?",
                new String[]{String.valueOf(transactionId)});
        ContentValues schedule=new ContentValues();
        schedule.put("start_date",originalStart.toString());
        schedule.put("anchor_date",legacyLookingNext.toString());
        schedule.put("next_due",legacyLookingNext.toString());
        schedule.put("schedule_start_date",legacyLookingNext.toString());
        db.getWritableDatabase().update("recurring",schedule,"_id=?",
                new String[]{String.valueOf(ruleId)});

        String backup=db.exportJson();
        assertTrue(new JSONObject(backup).getInt("backup_version")>=2);
        db.importJson(backup);

        assertEquals("a current-version backup must preserve the exact next due date",
                legacyLookingNext.toString(),db.recurringRule(ruleId).nextDue);

        // A 2.8.23 backup has no backup_version marker. It must also be restored
        // without guessing that its valid yearly date is an old monthly-to-yearly bug.
        JSONObject unversioned=new JSONObject(backup);
        unversioned.put("format","budget-manager-backup-v1");
        unversioned.remove("backup_version");
        db.importJson(unversioned.toString());
        assertEquals("unversioned existing backups must not silently move annual charges",
                legacyLookingNext.toString(),db.recurringRule(ruleId).nextDue);
    }

    @Test public void backupWithoutRecurringListIsRejectedBeforeRestore() throws Exception {
        JSONObject backup=new JSONObject(db.exportJson());
        backup.remove("recurring");
        try {
            db.previewBackup(backup.toString());
        } catch(Exception expected) {
            assertTrue(expected.getMessage().contains("הוראות מחזוריות"));
            return;
        }
        throw new AssertionError("backup missing recurring list must be rejected");
    }

    @Test public void restoreDoesNotReuseIdsReferencedByHistoricalRows() throws Exception {
        BudgetDb.Category base=db.categories("EXPENSE").get(0);
        long oldCategoryId=db.addCategory("קטגוריה זמנית","📦","EXPENSE",0,0,0);
        BudgetDb.Category oldCategory=findCategory(oldCategoryId);
        String yesterday=LocalDate.now().minusDays(1).toString();
        db.addTransaction("EXPENSE",10000,oldCategory,"היסטוריה",yesterday,"מזומן");
        db.deleteCategory(oldCategoryId);

        long recurringTransactionId=db.addTransactionWithRecurring(
                "EXPENSE",25000,base,"חיוב קודם",yesterday,"כרטיס אשראי",
                "MONTHLY","", "NONE",0);
        long oldRecurringId;
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id FROM transactions WHERE _id=?",
                new String[]{String.valueOf(recurringTransactionId)})) {
            assertTrue(c.moveToFirst());
            oldRecurringId=c.getLong(0);
        }
        // Simulate a backup created by an older app version, where deleting a rule
        // left its ID on historical transactions. Restore must still reserve that ID.
        db.getWritableDatabase().delete("recurring","_id=?",
                new String[]{String.valueOf(oldRecurringId)});
        String backup=db.exportJson();

        db.close();
        context.deleteDatabase("budget_manager.db");
        db=new BudgetDb(context);
        db.getWritableDatabase();
        db.importJson(backup);

        long newCategoryId=db.addCategory("קטגוריה חדשה","🧾","EXPENSE",0,0,0);
        long newRecurringId=db.addRecurring("EXPENSE",50000,base,"חדש",
                "כרטיס אשראי","MONTHLY",LocalDate.now().plusDays(60).toString(),
                "","NONE",0);

        assertTrue("new category ID must not collide with a historical category reference",
                newCategoryId>oldCategoryId);
        assertTrue("new recurring ID must not collide with an orphaned historical reference",
                newRecurringId>oldRecurringId);

        db.deleteRecurringAndTransactions(newRecurringId);
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(oldRecurringId)})) {
            assertTrue(c.moveToFirst());
            assertEquals(1,c.getInt(0));
        }
    }


    @Test public void deletingRecurringRuleKeepsOccurrencesAndAllowsRecreation() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate firstDate=LocalDate.now().minusMonths(2);
        long firstId=db.addTransactionWithRecurring("EXPENSE",20000,category,"חיוב ראשון",
                firstDate.toString(),"כרטיס אשראי","MONTHLY","","NONE",0);
        LocalDate secondDate=firstDate.plusMonths(1);
        db.addTransaction("EXPENSE",20000,category,"חיוב שני",
                secondDate.toString(),"כרטיס אשראי");

        long oldRuleId;
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id FROM transactions WHERE _id=?",
                new String[]{String.valueOf(firstId)})) {
            assertTrue(c.moveToFirst());
            oldRuleId=c.getLong(0);
        }

        db.deleteRecurring(oldRuleId);

        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id,recurring_due FROM transactions WHERE _id=?",
                new String[]{String.valueOf(firstId)})) {
            assertTrue(c.moveToFirst());
            assertEquals("deleted rule occurrences should become ordinary transactions",0L,c.getLong(0));
            assertTrue("recurring due marker should be cleared",c.isNull(1));
        }
        assertEquals("both financial records must remain",2,db.transactions("","EXPENSE").size());
        assertTrue("the deleted instruction must no longer exist",db.recurringRules().isEmpty());

        long newRuleId=db.updateTransactionWithRecurring(firstId,"EXPENSE",20000,category,
                "חיוב שנתי חדש",firstDate.toString(),"כרטיס אשראי","MONTHLY","","NONE",0,true);
        assertTrue(newRuleId>0);
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(newRuleId)})) {
            assertTrue(c.moveToFirst());
            assertEquals("the other occurrence is linked even when its description differs",
                    2,c.getInt(0));
        }
    }

    @Test public void firstOverdueRecurringChargeIsRecordedWithoutTransactionHistory() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate firstDue=LocalDate.now().minusDays(2);
        long recurringId=db.addRecurring("EXPENSE",12000,category,"חיוב ראשון",
                "כרטיס אשראי","DAILY",firstDue.toString(),"","NONE",0);

        assertTrue(db.processRecurring());

        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=? AND recurring_due<=?",
                new String[]{String.valueOf(recurringId),LocalDate.now().toString()})) {
            assertTrue(c.moveToFirst());
            assertTrue("the first overdue due date must be recorded",c.getInt(0)>=1);
        }
        assertFalse(db.getSetting("data_start_date","").trim().isEmpty());
        assertFalse("a second pass with no work should not request a screen refresh",db.processRecurring());
    }

    @Test public void databaseRejectsAmountsAndBudgetsAboveSafeLimit() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        long tooLarge=MoneyParser.MAX_AMOUNT_CENTS+1;
        try {
            db.addTransaction("EXPENSE",tooLarge,category,"גבוה מדי",
                    LocalDate.now().toString(),"מזומן");
        } catch(IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("100,000,000"));
        }
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE note='גבוה מדי'",null)) {
            assertTrue(c.moveToFirst());
            assertEquals(0,c.getInt(0));
        }
        try {
            db.addCategory("תקציב גדול מדי","📦","EXPENSE",tooLarge,0,0);
        } catch(IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("100,000,000"));
            return;
        }
        throw new AssertionError("an oversized category budget must be rejected");
    }

    @Test public void versionNineMigrationInitializesRecurringScheduleEpoch() {
        android.database.sqlite.SQLiteDatabase legacy=context.openOrCreateDatabase("legacy_v8.db",0,null);
        try {
            legacy.execSQL("CREATE TABLE recurring (_id INTEGER PRIMARY KEY AUTOINCREMENT, next_due TEXT NOT NULL, start_date TEXT NOT NULL DEFAULT '', anchor_date TEXT NOT NULL DEFAULT '')");
            ContentValues row=new ContentValues();
            row.put("_id",7);row.put("next_due","2027-01-10");
            row.put("start_date","2026-01-10");row.put("anchor_date","2026-01-10");
            legacy.insertOrThrow("recurring",null,row);

            db.onUpgrade(legacy,8,9);

            try(Cursor c=legacy.rawQuery(
                    "SELECT schedule_start_date FROM recurring WHERE _id=7",null)) {
                assertTrue(c.moveToFirst());
                assertEquals("2027-01-10",c.getString(0));
            }
        } finally {
            legacy.close();
            context.deleteDatabase("legacy_v8.db");
        }
    }

    @Test public void movingNextDueEarlierKeepsBackupRestorable() throws Exception {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        long id=db.addRecurring("EXPENSE",20000,category,"בדיקת גיבוי",
                "כרטיס אשראי","MONTHLY","2027-01-15","2027-02-10","DATE",0);

        db.updateRecurring(id,"EXPENSE",20000,category,"בדיקת גיבוי",
                "כרטיס אשראי","MONTHLY","2026-12-28","2027-01-10","DATE",0);
        String backup=db.exportJson();

        db.close();
        context.deleteDatabase("budget_manager.db");
        db=new BudgetDb(context);
        db.getWritableDatabase();
        db.importJson(backup);

        BudgetDb.RecurringRule restored=db.recurringRule(id);
        assertTrue(restored!=null);
        assertEquals("2026-12-28",restored.startDate);
        assertEquals("2027-01-10",restored.endDate);
    }

    @Test public void settingsEditUpdatesOnlyFutureFieldsThatStillMatchOldRule() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate today=LocalDate.now();
        String firstFuture=today.plusDays(35).toString();
        String secondFuture=today.plusDays(65).toString();
        long id=db.addRecurring("EXPENSE",10000,category,"ישן",
                "כרטיס אשראי","MONTHLY",today.plusDays(100).toString(),
                "","NONE",0);

        insertRecurringTransaction(id,10000,category,"ישן",firstFuture,firstFuture);
        insertRecurringTransaction(id,15000,category,"ישן",secondFuture,secondFuture);

        db.updateRecurring(id,"EXPENSE",20000,category,"חדש",
                "כרטיס אשראי","MONTHLY",today.plusDays(100).toString(),
                "","NONE",0);

        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT amount,note FROM transactions WHERE recurring_id=? ORDER BY recurring_due",
                new String[]{String.valueOf(id)})) {
            assertTrue(c.moveToFirst());
            assertEquals(20000,c.getLong(0));
            assertEquals("חדש",c.getString(1));
            assertTrue(c.moveToNext());
            assertEquals("manual amount should be preserved",15000,c.getLong(0));
            assertEquals("חדש",c.getString(1));
        }
    }

    @Test public void deletingCategoryUsedByRecurringRuleIsRejected() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        db.addRecurring("EXPENSE",10000,category,"פעיל",
                "כרטיס אשראי","MONTHLY",LocalDate.now().plusDays(40).toString(),
                "","NONE",0);
        assertTrue(db.categoryHasRecurringUsage(category.id));
        try {
            db.deleteCategory(category.id);
        } catch(IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("הוראה מחזורית"));
            return;
        }
        throw new AssertionError("category deletion should be rejected while a recurring rule uses it");
    }


    @Test public void transactionSearchTreatsSqlWildcardsLiterallyAndSearchesPayment() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        db.addTransaction("EXPENSE",10000,category,"literal 100% value",
                LocalDate.now().toString(),"כרטיס אשראי");
        db.addTransaction("EXPENSE",10000,category,"literal 1000 value",
                LocalDate.now().toString(),"מזומן");

        assertEquals(1,db.transactions("%","ALL").size());
        assertEquals("literal 100% value",db.transactions("%","ALL").get(0).note);
        assertEquals(1,db.transactions("אשראי","ALL").size());
        assertEquals("כרטיס אשראי",db.transactions("אשראי","ALL").get(0).payment);
    }

    @Test public void unusualExpensesUsesOneHistoryAggregateAndKeepsThreshold() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate today=LocalDate.now();
        db.addTransaction("EXPENSE",10000,category,"ישן 1",
                today.minusDays(10).toString(),"כרטיס אשראי");
        db.addTransaction("EXPENSE",10000,category,"ישן 2",
                today.minusDays(9).toString(),"כרטיס אשראי");
        db.addTransaction("EXPENSE",26000,category,"חריג",
                today.minusDays(1).toString(),"כרטיס אשראי");

        List<BudgetDb.TransactionRecord> unusual=db.unusualExpenses(
                today.minusDays(30).toString(),10);
        assertEquals(1,unusual.size());
        assertEquals("חריג",unusual.get(0).note);
    }

    @Test public void recurringInstructionRejectsEndDateBeforeFirstDue() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate firstDue=LocalDate.now().plusDays(30);
        try {
            db.addRecurring("EXPENSE",10000,category,"תאריך סיום שגוי",
                    "כרטיס אשראי","MONTHLY",firstDue.toString(),
                    firstDue.minusDays(1).toString(),"DATE",0);
        } catch(IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("תאריך הסיום"));
            assertTrue(db.recurringRules().isEmpty());
            return;
        }
        throw new AssertionError("an end date before the first due must be rejected");
    }

    @Test public void makingRecurringFromMissingTransactionDoesNotCreateOrphanRule() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        try {
            db.updateTransactionWithRecurring(987654,"EXPENSE",10000,category,"תנועה חסרה",
                    LocalDate.now().toString(),"כרטיס אשראי","MONTHLY","",
                    "NONE",0);
        } catch(IllegalArgumentException expected) {
            assertTrue(db.recurringRules().isEmpty());
            return;
        }
        throw new AssertionError("a missing transaction must not create a recurring rule");
    }

    @Test public void jsonBackupRoundTripsTransactionsWithNullCategoryId() throws Exception {
        ContentValues values=new ContentValues();
        values.put("type","EXPENSE");
        values.put("amount",12345);
        values.putNull("category_id");
        values.put("category_name","קטגוריה היסטורית");
        values.put("category_icon","📦");
        values.put("note","בלי שיוך לקטגוריה");
        values.put("date",LocalDate.now().toString());
        values.put("payment","כרטיס אשראי");
        values.put("recurring_id",0);
        db.getWritableDatabase().insertOrThrow("transactions",null,values);
        String backup=db.exportJson();

        db.close();
        context.deleteDatabase("budget_manager.db");
        db=new BudgetDb(context);
        db.getWritableDatabase();
        db.importJson(backup);

        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT category_id,category_name FROM transactions WHERE note=?",
                new String[]{"בלי שיוך לקטגוריה"})) {
            assertTrue(c.moveToFirst());
            assertTrue(c.isNull(0));
            assertEquals("קטגוריה היסטורית",c.getString(1));
        }
    }

    @Test public void annualBreakdownSeparatesActualFutureAndUnpostedRecurring() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate today=LocalDate.now();
        String yearStart=today.minusDays(1).toString();
        String yearEnd=today.plusDays(3).toString();
        db.addTransaction("EXPENSE",10000,category,"בפועל",today.toString(),"כרטיס אשראי");
        db.addTransaction("EXPENSE",20000,category,"הוזן לעתיד",
                today.plusDays(1).toString(),"כרטיס אשראי");
        db.addRecurring("EXPENSE",30000,category,"טרם נרשם",
                "כרטיס אשראי","YEARLY",today.plusDays(2).toString(),"","NONE",0);

        FinanceInsights.PeriodBreakdown categoryBreakdown=db.categoryPeriodBreakdown(
                category.id,"EXPENSE",yearStart,yearEnd);
        assertEquals(10000L,categoryBreakdown.recordedThroughToday);
        assertEquals(20000L,categoryBreakdown.enteredForFutureDates);
        assertEquals(30000L,categoryBreakdown.unpostedRecurring);
        assertEquals(60000L,categoryBreakdown.total);

        FinanceInsights.PeriodBreakdown overall=db.periodBreakdown(
                "EXPENSE",yearStart,yearEnd);
        assertEquals(10000L,overall.recordedThroughToday);
        assertEquals(20000L,overall.enteredForFutureDates);
        assertEquals(30000L,overall.unpostedRecurring);
        assertEquals(60000L,overall.total);
    }

    @Test public void editingHistoricalRecurringOccurrenceKeepsScheduleAndPastRows() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate today=LocalDate.now();
        LocalDate firstDue=today.minusDays(60);
        LocalDate middleDue=today.minusDays(30);
        LocalDate futureDue=today.plusDays(30);
        long recurringId=db.addRecurring("EXPENSE",10000,category,"",
                "כרטיס אשראי","MONTHLY",firstDue.toString(),"","NONE",0);
        ContentValues ruleUpdate=new ContentValues();
        ruleUpdate.put("next_due",futureDue.toString());
        ruleUpdate.put("anchor_date",firstDue.toString());
        ruleUpdate.put("start_date",firstDue.toString());
        db.getWritableDatabase().update("recurring",ruleUpdate,"_id=?",
                new String[]{String.valueOf(recurringId)});

        insertRecurringTransaction(recurringId,10000,category,"",
                firstDue.toString(),firstDue.toString());
        long editedId;
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT _id FROM transactions WHERE recurring_id=? AND recurring_due=?",
                new String[]{String.valueOf(recurringId),firstDue.toString()})) {
            assertTrue(c.moveToFirst());
            editedId=c.getLong(0);
        }
        insertRecurringTransaction(recurringId,10000,category,"",
                middleDue.toString(),middleDue.toString());
        insertRecurringTransaction(recurringId,10000,category,null,
                futureDue.toString(),futureDue.toString());

        db.updateRecurringFromTransaction(recurringId,editedId,"EXPENSE",15000,category,
                "עודכן",firstDue.plusDays(1).toString(),"כרטיס אשראי","MONTHLY","");

        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT date,recurring_due,amount FROM transactions WHERE _id=?",
                new String[]{String.valueOf(editedId)})) {
            assertTrue(c.moveToFirst());
            assertEquals(firstDue.plusDays(1).toString(),c.getString(0));
            assertEquals(firstDue.toString(),c.getString(1));
            assertEquals(15000L,c.getLong(2));
        }
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT amount,note FROM transactions WHERE recurring_id=? AND recurring_due=?",
                new String[]{String.valueOf(recurringId),middleDue.toString()})) {
            assertTrue(c.moveToFirst());
            assertEquals(10000L,c.getLong(0));
            assertEquals("",c.getString(1));
        }
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT amount,note FROM transactions WHERE recurring_id=? AND recurring_due=?",
                new String[]{String.valueOf(recurringId),futureDue.toString()})) {
            assertTrue(c.moveToFirst());
            assertEquals(15000L,c.getLong(0));
            assertEquals("עודכן",c.getString(1));
        }
        BudgetDb.RecurringRule rule=db.recurringRule(recurringId);
        assertEquals(futureDue.toString(),rule.nextDue);
        assertEquals(firstDue.toString(),rule.anchorDate);
        assertEquals(firstDue.toString(),rule.startDate);
    }

    @Test public void allTransactionsListHonorsConfiguredDataStartDate() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate today=LocalDate.now();
        db.setSetting("data_start_date",today.toString());
        db.addTransaction("EXPENSE",10000,category,"ישן",
                today.minusDays(2).toString(),"מזומן");
        db.addTransaction("EXPENSE",20000,category,"בתוך התקופה",
                today.toString(),"מזומן");

        List<BudgetDb.TransactionRecord> rows=db.transactions("","ALL");
        assertEquals(1,rows.size());
        assertEquals("בתוך התקופה",rows.get(0).note);
    }

    @Test public void categoryNamesMustBeUniqueWithinTheSameType() {
        long first=db.addCategory("קטגוריה לבדיקה","📦","EXPENSE",0,0,0);
        try {
            db.addCategory(" קטגוריה לבדיקה ","🧾","EXPENSE",0,0,0);
        } catch(IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("כבר קיימת"));
            return;
        }
        throw new AssertionError("duplicate category name of the same type must be rejected");
    }

    @Test public void categoryRenameCannotDuplicateAnotherCategoryOfSameType() {
        long first=db.addCategory("קטגוריה ראשונה","📦","EXPENSE",0,0,0);
        BudgetDb.Category second=db.categories("EXPENSE").stream()
                .filter(item->item.id!=first).filter(item->"מזון וקניות".equals(item.name))
                .findFirst().orElseThrow(()->new AssertionError("seed category missing"));
        try {
            db.updateCategory(first,"מזון וקניות","📦","EXPENSE",0,0,0);
        } catch(IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("כבר קיימת"));
            return;
        }
        throw new AssertionError("renaming a category to an existing name must be rejected");
    }



    @Test public void versionTenMigrationRepairsLegacyAnnualDateDriftAndPreservesTransactions() {
        android.database.sqlite.SQLiteDatabase legacy=context.openOrCreateDatabase("legacy_v9_annual.db",0,null);
        try {
            legacy.execSQL("CREATE TABLE recurring (_id INTEGER PRIMARY KEY, frequency TEXT NOT NULL, " +
                    "start_date TEXT NOT NULL, anchor_date TEXT NOT NULL, next_due TEXT NOT NULL, " +
                    "schedule_start_date TEXT NOT NULL, end_date TEXT, active INTEGER NOT NULL)");
            legacy.execSQL("CREATE TABLE transactions (_id INTEGER PRIMARY KEY, recurring_id INTEGER NOT NULL, " +
                    "recurring_due TEXT, date TEXT NOT NULL)");
            legacy.execSQL("CREATE TABLE settings (key TEXT PRIMARY KEY, value TEXT NOT NULL)");
            ContentValues setting=new ContentValues();
            setting.put("key","budget_cycle_start_day");setting.put("value","15");
            legacy.insertOrThrow("settings",null,setting);

            LocalDate originalDue=LocalDate.now();
            LocalDate oldMonthlyNext=RecurringDates.nextInBudgetCycle(
                    originalDue,"MONTHLY",originalDue,15);
            LocalDate expectedAnnualNext=originalDue.plusYears(1);
            ContentValues rule=new ContentValues();
            rule.put("_id",41);rule.put("frequency","YEARLY");
            rule.put("start_date",originalDue.toString());
            rule.put("anchor_date",oldMonthlyNext.toString());
            rule.put("next_due",oldMonthlyNext.toString());
            rule.put("schedule_start_date",oldMonthlyNext.toString());
            rule.put("end_date","");rule.put("active",1);
            legacy.insertOrThrow("recurring",null,rule);

            ContentValues recorded=new ContentValues();
            recorded.put("_id",1);recorded.put("recurring_id",41);
            recorded.put("recurring_due",originalDue.toString());
            recorded.put("date",originalDue.toString());
            legacy.insertOrThrow("transactions",null,recorded);
            ContentValues oldFutureMonthly=new ContentValues();
            oldFutureMonthly.put("_id",2);oldFutureMonthly.put("recurring_id",41);
            oldFutureMonthly.put("recurring_due",oldMonthlyNext.toString());
            oldFutureMonthly.put("date",oldMonthlyNext.toString());
            legacy.insertOrThrow("transactions",null,oldFutureMonthly);

            db.onUpgrade(legacy,9,10);

            try(Cursor c=legacy.rawQuery(
                    "SELECT anchor_date,next_due,schedule_start_date FROM recurring WHERE _id=41",null)) {
                assertTrue(c.moveToFirst());
                assertEquals(originalDue.toString(),c.getString(0));
                assertEquals(expectedAnnualNext.toString(),c.getString(1));
                assertEquals(expectedAnnualNext.toString(),c.getString(2));
            }
            try(Cursor c=legacy.rawQuery(
                    "SELECT recurring_id,recurring_due FROM transactions WHERE _id=2",null)) {
                assertTrue(c.moveToFirst());
                assertEquals("the old monthly row must remain as an ordinary future transaction",
                        0L,c.getLong(0));
                assertTrue(c.isNull(1));
            }
            try(Cursor c=legacy.rawQuery("SELECT COUNT(*) FROM transactions",null)) {
                assertTrue(c.moveToFirst());
                assertEquals("migration must preserve both transaction records",2,c.getInt(0));
            }
        } finally {
            legacy.close();
            context.deleteDatabase("legacy_v9_annual.db");
        }
    }

    @Test public void changingMonthlyRuleToYearlyWithoutEditingNextDateKeepsOriginalAnniversary() {
        db.setSetting("budget_cycle_start_day","1");
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate firstRecorded=LocalDate.now().minusDays(1);
        long transactionId=db.addTransactionWithRecurring("EXPENSE",20000,category,"תשלום שנתי",
                firstRecorded.toString(),"כרטיס אשראי","MONTHLY","","NONE",0);
        long recurringId;
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id FROM transactions WHERE _id=?",
                new String[]{String.valueOf(transactionId)})) {
            assertTrue(c.moveToFirst());
            recurringId=c.getLong(0);
        }
        BudgetDb.RecurringRule monthly=db.recurringRule(recurringId);
        assertEquals(firstRecorded.plusMonths(1).toString(),monthly.nextDue);

        db.updateRecurring(recurringId,"EXPENSE",20000,category,"תשלום שנתי",
                "כרטיס אשראי","YEARLY",monthly.nextDue,"","NONE",0);

        BudgetDb.RecurringRule yearly=db.recurringRule(recurringId);
        assertEquals("YEARLY",yearly.frequency);
        assertEquals("the new annual due should use the original transaction anniversary",
                firstRecorded.plusYears(1).toString(),yearly.nextDue);
    }

    @Test public void changingMonthlyRuleToYearlyIgnoresOldHistoryWhenProcessingSelectedDue() {
        db.setSetting("budget_cycle_start_day","1");
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate requestedDue=LocalDate.now().minusDays(1);
        LocalDate oldMonthlyDue=requestedDue.minusMonths(1);
        LocalDate oldFutureMonthlyDue=requestedDue.plusMonths(1);
        long id=db.addRecurring("EXPENSE",10000,category,"שכירות",
                "כרטיס אשראי","MONTHLY",oldMonthlyDue.toString(),"","NONE",0);
        insertRecurringTransaction(id,10000,category,"חיוב חודשי ישן",
                oldMonthlyDue.toString(),oldMonthlyDue.toString());
        insertRecurringTransaction(id,10000,category,"חיוב חודשי עתידי",
                oldFutureMonthlyDue.toString(),oldFutureMonthlyDue.toString());
        LocalDate nextYearDue=requestedDue.plusYears(1);
        insertRecurringTransaction(id,10000,category,"חיוב שנתי עתידי",
                nextYearDue.toString(),nextYearDue.toString());

        db.updateRecurring(id,"EXPENSE",10000,category,"שכירות",
                "כרטיס אשראי","YEARLY",requestedDue.toString(),"","NONE",0);

        assertEquals(requestedDue.toString(),db.recurringRule(id).nextDue);
        assertEquals("YEARLY",db.recurringRule(id).frequency);
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id,recurring_due FROM transactions WHERE note=?",
                new String[]{"חיוב חודשי עתידי"})) {
            assertTrue(c.moveToFirst());
            assertEquals("old future installment should remain as a standalone future transaction",
                    0L,c.getLong(0));
            assertTrue(c.isNull(1));
        }

        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id,recurring_due FROM transactions WHERE note=?",
                new String[]{"חיוב שנתי עתידי"})) {
            assertTrue(c.moveToFirst());
            assertEquals("an existing row in the next yearly due month remains attached",
                    id,c.getLong(0));
            assertEquals(nextYearDue.toString(),c.getString(1));
        }

        assertTrue(db.processRecurring());
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=? AND recurring_due=?",
                new String[]{String.valueOf(id),requestedDue.toString()})) {
            assertTrue(c.moveToFirst());
            assertEquals("a monthly occurrence from the old schedule must not suppress the new yearly due",
                    1,c.getInt(0));
        }
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=? AND recurring_due=?",
                new String[]{String.valueOf(id),nextYearDue.toString()})) {
            assertTrue(c.moveToFirst());
            assertEquals("the already-entered annual occurrence must not be duplicated",
                    1,c.getInt(0));
        }
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE note=?",
                new String[]{"חיוב חודשי ישן"})) {
            assertTrue(c.moveToFirst());
            assertEquals("historical transaction must be preserved",1,c.getInt(0));
        }
    }

    @Test public void changingMonthlyRuleToBimonthlyDoesNotSkipTheFirstDueDuringProcessing() {
        db.setSetting("budget_cycle_start_day","1");
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate requestedDue=LocalDate.now().minusDays(1);
        LocalDate oldMonthlyDue=requestedDue.minusMonths(1);
        long id=db.addRecurring("EXPENSE",10000,category,"חיוב",
                "כרטיס אשראי","MONTHLY",oldMonthlyDue.toString(),"","NONE",0);
        insertRecurringTransaction(id,10000,category,"חיוב חודשי קודם",
                oldMonthlyDue.toString(),oldMonthlyDue.toString());

        db.updateRecurring(id,"EXPENSE",10000,category,"חיוב",
                "כרטיס אשראי","BIMONTHLY",requestedDue.toString(),"","NONE",0);

        assertEquals(requestedDue.toString(),db.recurringRule(id).nextDue);
        assertEquals("BIMONTHLY",db.recurringRule(id).frequency);
        assertTrue(db.processRecurring());
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=? AND recurring_due=?",
                new String[]{String.valueOf(id),requestedDue.toString()})) {
            assertTrue(c.moveToFirst());
            assertEquals("a prior monthly occurrence must not suppress the new bimonthly due",
                    1,c.getInt(0));
        }
    }

    @Test public void editingEndedRecurringRuleDetailsDoesNotRequireChangingItsEndDate() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate firstDue=LocalDate.now().minusMonths(2);
        LocalDate end=firstDue.plusDays(1);
        long id=db.addRecurring("EXPENSE",10000,category,"ישן",
                "כרטיס אשראי","DAILY",firstDue.toString(),end.toString(),"DATE",0);
        db.setSetting("runtime_last_device_date",LocalDate.now().minusDays(1).toString());
        db.processRecurring();

        BudgetDb.RecurringRule ended=db.recurringRule(id);
        assertFalse(ended.active);
        assertTrue(LocalDate.parse(ended.nextDue).isAfter(end));

        db.updateRecurring(id,"EXPENSE",12000,category,"תיאור מעודכן",
                "כרטיס אשראי",ended.frequency,ended.nextDue,end.toString(),"DATE",0);

        BudgetDb.RecurringRule updated=db.recurringRule(id);
        assertFalse(updated.active);
        assertEquals(ended.nextDue,updated.nextDue);
        assertEquals(end.toString(),updated.endDate);
        assertEquals("תיאור מעודכן",updated.note);
        assertEquals(12000L,updated.amount);
    }

    @Test public void recurringTransactionMayEndOnItsInitialRecordedDate() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate firstDate=LocalDate.now().minusDays(1);
        long transactionId=db.addTransactionWithRecurring("EXPENSE",10000,category,"חיוב יחיד",
                firstDate.toString(),"כרטיס אשראי","MONTHLY",firstDate.toString(),"DATE",0);
        assertTrue(transactionId>0);
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT end_date,next_due FROM recurring WHERE _id=(SELECT recurring_id FROM transactions WHERE _id=?)",
                new String[]{String.valueOf(transactionId)})) {
            assertTrue(c.moveToFirst());
            assertEquals(firstDate.toString(),c.getString(0));
            assertTrue(LocalDate.parse(c.getString(1)).isAfter(firstDate));
        }
    }

    @Test public void convertingManualRecurringHistoryCanLinkExistingMatchingRows() {
        db.setSetting("budget_cycle_start_day","1");
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate firstDate=LocalDate.now().minusMonths(4).withDayOfMonth(1);
        long firstId=db.addTransaction("EXPENSE",10000,category,"שכירות",
                firstDate.toString(),"כרטיס אשראי");
        List<String> dates=new java.util.ArrayList<>();
        for(int month=1;month<=4;month++) {
            LocalDate date=firstDate.plusMonths(month);
            dates.add(date.toString());
            db.addTransaction("EXPENSE",10000,category,"שכירות",
                    date.toString(),"כרטיס אשראי");
        }

        assertEquals("preview should count all four matching manual months without changing them",
                4,db.previewMatchingManualOccurrences(firstId,"EXPENSE",10000,category.id,
                        firstDate.toString(),"MONTHLY"));
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=0 AND date>?",
                new String[]{firstDate.toString()})) {
            assertTrue(c.moveToFirst());
            assertEquals("preview must not modify existing transactions",4,c.getInt(0));
        }

        long ruleId=db.updateTransactionWithRecurring(firstId,"EXPENSE",10000,category,"שכירות",
                firstDate.toString(),"כרטיס אשראי","MONTHLY","","NONE",0,true);

        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(ruleId)})) {
            assertTrue(c.moveToFirst());
            assertEquals(5,c.getInt(0));
        }
        for(String date:dates) {
            try(Cursor c=db.getReadableDatabase().rawQuery(
                    "SELECT recurring_due FROM transactions WHERE recurring_id=? AND date=?",
                    new String[]{String.valueOf(ruleId),date})) {
                assertTrue(c.moveToFirst());
                assertEquals(date,c.getString(0));
            }
        }

        db.processRecurring();
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(ruleId)})) {
            assertTrue(c.moveToFirst());
            assertEquals("already-entered matching months must not be duplicated",5,c.getInt(0));
        }
    }

    @Test public void convertingManualHistoryToYearlyDoesNotLinkOtherMonthlyMonths() {
        db.setSetting("budget_cycle_start_day","1");
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate firstDate=LocalDate.now().minusMonths(4).withDayOfMonth(5);
        long firstId=db.addTransaction("EXPENSE",10000,category,"שנתי",
                firstDate.toString(),"כרטיס אשראי");
        List<String> monthlyDates=new java.util.ArrayList<>();
        for(int month=1;month<=3;month++) {
            LocalDate date=firstDate.plusMonths(month);
            monthlyDates.add(date.toString());
            db.addTransaction("EXPENSE",10000,category,"חודשי",
                    date.toString(),"כרטיס אשראי");
        }
        LocalDate yearlyDue=firstDate.plusYears(1);
        LocalDate dueMonthRecord=yearlyDue.plusDays(2);
        db.addTransaction("EXPENSE",10000,category,"שנתי",
                dueMonthRecord.toString(),"כרטיס אשראי");

        long ruleId=db.updateTransactionWithRecurring(firstId,"EXPENSE",10000,category,"שנתי",
                firstDate.toString(),"כרטיס אשראי","YEARLY","","NONE",0,true);

        for(String date:monthlyDates) {
            try(Cursor c=db.getReadableDatabase().rawQuery(
                    "SELECT recurring_id FROM transactions WHERE date=? AND note='חודשי'",
                    new String[]{date})) {
                assertTrue(c.moveToFirst());
                assertEquals("monthly manual entry must not be linked to a yearly rule",
                        0L,c.getLong(0));
            }
        }
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id FROM transactions WHERE date=? AND note='שנתי'",
                new String[]{dueMonthRecord.toString()})) {
            assertTrue(c.moveToFirst());
            assertEquals(ruleId,c.getLong(0));
        }
    }

    @Test public void singleRecurringTransactionCanCorrectPostingDateWithoutMovingItsScheduleSlot() {
        db.setSetting("budget_cycle_start_day","1");
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        long id=db.addRecurring("EXPENSE",10000,category,"חיוב",
                "כרטיס אשראי","MONTHLY","2027-01-10","","NONE",0);
        insertRecurringTransaction(id,10000,category,"ראשון","2027-01-10","2027-01-10");
        insertRecurringTransaction(id,10000,category,"שני","2027-02-10","2027-02-10");
        long firstId;
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT _id FROM transactions WHERE recurring_id=? AND recurring_due=?",
                new String[]{String.valueOf(id),"2027-01-10"})) {
            assertTrue(c.moveToFirst());firstId=c.getLong(0);
        }
        db.updateTransaction(firstId,"EXPENSE",10000,category,"תאריך הפקדה מתוקן",
                "2027-02-15","כרטיס אשראי");
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT date,recurring_due FROM transactions WHERE _id=?",
                new String[]{String.valueOf(firstId)})) {
            assertTrue(c.moveToFirst());
            assertEquals("2027-02-15",c.getString(0));
            assertEquals("2027-01-10",c.getString(1));
        }
    }

    @Test public void changingFrequencyDoesNotBackfillOldDueDates() {
        LocalDate today=LocalDate.now(),oldDue=today.minusMonths(2);
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        long id=db.addRecurring("EXPENSE",10000,category,"תשלום","כרטיס אשראי",
                "MONTHLY",oldDue.toString(),"","NONE",0);
        db.updateRecurring(id,"EXPENSE",10000,category,"תשלום","כרטיס אשראי",
                "DAILY",oldDue.toString(),"","NONE",0);
        assertFalse(LocalDate.parse(db.recurringRule(id).nextDue).isBefore(today));
        db.setSetting("runtime_last_device_date",today.minusDays(1).toString());
        db.processRecurring();
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=? AND recurring_due<?",
                new String[]{String.valueOf(id),today.toString()})) {
            assertTrue(c.moveToFirst());assertEquals(0,c.getInt(0));
        }
    }

    @Test public void sameCalendarMonthChargeSuppressesDuplicateAfterScheduleStartMoves() {
        LocalDate today=LocalDate.now(),earlier=today.withDayOfMonth(1);
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        long id=db.addRecurring("EXPENSE",10000,category,"חיוב חודשי","כרטיס אשראי",
                "MONTHLY",today.toString(),"","NONE",0);
        insertRecurringTransaction(id,10000,category,"כבר חויב",earlier.toString(),earlier.toString());
        db.setSetting("runtime_last_device_date",today.minusDays(1).toString());
        db.processRecurring();
        try(Cursor c=db.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(id)})) {
            assertTrue(c.moveToFirst());assertEquals(1,c.getInt(0));
        }
    }

    @Test public void previewRecurringNextDueMatchesTheDateActuallySavedWhenChangingFrequency() {
        LocalDate today=LocalDate.now();
        LocalDate anchor=today.minusMonths(3).withDayOfMonth(10);
        LocalDate oldNext=anchor.plusMonths(1);
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        long id=db.addRecurring("EXPENSE",10000,category,"חיוב חודשי","כרטיס אשראי",
                "MONTHLY",oldNext.toString(),"","NONE",0);
        ContentValues schedule=new ContentValues();
        schedule.put("anchor_date",anchor.toString());
        schedule.put("start_date",anchor.toString());
        schedule.put("schedule_start_date",oldNext.toString());
        db.getWritableDatabase().update("recurring",schedule,"_id=?",
                new String[]{String.valueOf(id)});
        insertRecurringTransaction(id,10000,category,"חיוב קודם",anchor.toString(),anchor.toString());

        String preview=db.previewRecurringNextDue(id,"YEARLY",oldNext.toString());
        assertEquals("preview must preserve the original yearly anniversary",
                anchor.plusYears(1).toString(),preview);
        assertEquals("preview must not modify the stored rule",oldNext.toString(),db.recurringRule(id).nextDue);

        db.updateRecurring(id,"EXPENSE",10000,category,"חיוב חודשי","כרטיס אשראי",
                "YEARLY",oldNext.toString(),"","NONE",0);
        assertEquals("the date shown by preview must be the date actually saved",
                preview,db.recurringRule(id).nextDue);

        LocalDate manuallyChosen=today.plusMonths(2).withDayOfMonth(15);
        long secondId=db.addRecurring("EXPENSE",10000,category,"חיוב עם תאריך ידני","כרטיס אשראי",
                "MONTHLY",oldNext.toString(),"","NONE",0);
        ContentValues secondSchedule=new ContentValues();
        secondSchedule.put("anchor_date",anchor.toString());
        secondSchedule.put("start_date",anchor.toString());
        secondSchedule.put("schedule_start_date",oldNext.toString());
        db.getWritableDatabase().update("recurring",secondSchedule,"_id=?",
                new String[]{String.valueOf(secondId)});
        insertRecurringTransaction(secondId,10000,category,"חיוב קודם",anchor.toString(),anchor.toString());

        String manualPreview=db.previewRecurringNextDue(secondId,"YEARLY",manuallyChosen.toString());
        assertEquals("an explicitly changed date remains authoritative",manuallyChosen.toString(),manualPreview);
        db.updateRecurring(secondId,"EXPENSE",10000,category,"חיוב עם תאריך ידני","כרטיס אשראי",
                "YEARLY",manuallyChosen.toString(),"","NONE",0);
        assertEquals(manualPreview,db.recurringRule(secondId).nextDue);
    }

    @Test public void monthlyRecurrenceIgnoresBudgetCycleDaysTwentyNineThroughThirtyOne() {
        LocalDate today=LocalDate.now(),baseline=today.minusMonths(3).withDayOfMonth(1);
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        db.addTransaction("EXPENSE",1000,category,"תחילת נתונים",baseline.toString(),"מזומן");
        long[] ids=new long[3];LocalDate[] firstDue=new LocalDate[3];
        for(int day=29;day<=31;day++) {
            db.setSetting("budget_cycle_start_day",String.valueOf(day));
            firstDue[day-29]=today.minusMonths(2).withDayOfMonth(day);
            ids[day-29]=db.addRecurring("EXPENSE",10000,category,"חיוב ביום "+day,
                    "כרטיס אשראי","MONTHLY",firstDue[day-29].toString(),"","NONE",0);
        }
        db.setSetting("runtime_last_device_date",today.minusDays(1).toString());
        db.processRecurring();
        for(int i=0;i<3;i++) {
            // A due date equal to today is processed today, so next_due must advance
            // beyond today rather than remain on the date that has just been charged.
            LocalDate expectedNext=firstDue[i];
            while(!expectedNext.isAfter(today))
                expectedNext=RecurringDates.next(expectedNext,"MONTHLY",firstDue[i]);
            assertEquals("monthly day must remain anchored at "+(i+29),
                    expectedNext.toString(),db.recurringRule(ids[i]).nextDue);
        }
    }

    /** Regression for January 28 -> February 28 -> March 28 with cycle day 29. */
    @Test public void monthlyDay28DoesNotShiftTo29WhenBudgetCycleStartsOn29() {
        LocalDate today=LocalDate.now();
        LocalDate firstDue=today.minusMonths(3).withDayOfMonth(28);
        db.setSetting("budget_cycle_start_day","29");
        db.setSetting("runtime_last_device_date",today.minusDays(1).toString());

        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        long recurringId=db.addRecurring("EXPENSE",10000,category,"חיוב ביום 28",
                "כרטיס אשראי","MONTHLY",firstDue.toString(),"","NONE",0);

        assertTrue("the overdue monthly occurrences should be processed",db.processRecurring());

        List<String> expected=new java.util.ArrayList<>();
        LocalDate expectedNext=firstDue;
        while(!expectedNext.isAfter(today)) {
            expected.add(expectedNext.toString());
            expectedNext=expectedNext.plusMonths(1).withDayOfMonth(28);
        }

        List<String> actual=new java.util.ArrayList<>();
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT recurring_due FROM transactions WHERE recurring_id=? ORDER BY recurring_due",
                new String[]{String.valueOf(recurringId)})) {
            while(c.moveToNext())actual.add(c.getString(0));
        }

        assertEquals("the monthly schedule must stay on the 28th across February",
                expected,actual);
        assertEquals("the next scheduled date must also remain on the 28th",
                expectedNext.toString(),db.recurringRule(recurringId).nextDue);
    }

    @Test public void deletingRecurringInstructionPreservesLinkedManualTransactions() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate first=LocalDate.now().minusMonths(2);
        long transactionId=db.addTransaction("EXPENSE",15000,category,"תשלום ידני",
                first.toString(),"כרטיס אשראי");
        long ruleId=db.updateTransactionWithRecurring(transactionId,"EXPENSE",15000,category,
                "תשלום ידני",first.toString(),"כרטיס אשראי","MONTHLY","","NONE",0,false);
        db.deleteRecurringAndTransactions(ruleId);
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id,amount FROM transactions WHERE _id=?",
                new String[]{String.valueOf(transactionId)})) {
            assertTrue(c.moveToFirst());assertEquals(0L,c.getLong(0));assertEquals(15000L,c.getLong(1));
        }
    }

    @Test public void manualLinkIgnoresDescriptionAndHonorsEndDate() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate first=LocalDate.now().minusMonths(4).withDayOfMonth(1);
        long firstId=db.addTransaction("EXPENSE",10000,category,"שכירות",first.toString(),"כרטיס אשראי");
        LocalDate matchDate=first.plusMonths(1),wrongDescriptionDate=matchDate.plusDays(3),afterEnd=first.plusMonths(2);
        db.addTransaction("EXPENSE",10000,category,"שכירות חודש שני",matchDate.toString(),"כרטיס אשראי");
        db.addTransaction("EXPENSE",10000,category,"קנייה אחרת",wrongDescriptionDate.toString(),"כרטיס אשראי");
        db.addTransaction("EXPENSE",10000,category,"שכירות",afterEnd.toString(),"כרטיס אשראי");
        assertEquals(1,db.previewMatchingManualOccurrences(firstId,"EXPENSE",10000,category.id,
                first.toString(),"MONTHLY","שכירות",matchDate.toString()));
        List<BudgetDb.ManualOccurrenceMatch> allCandidates=db.previewMatchingManualOccurrenceDetails(
                firstId,"EXPENSE",10000,category.id,first.toString(),"MONTHLY",
                "שכירות",matchDate.toString());
        assertEquals("all candidate rows in the same billing month must be visible for user review",
                2,allCandidates.size());
        assertEquals(allCandidates.get(0).matchedDue,allCandidates.get(1).matchedDue);
        long ruleId=db.updateTransactionWithRecurring(firstId,"EXPENSE",10000,category,"שכירות",
                first.toString(),"כרטיס אשראי","MONTHLY",matchDate.toString(),"DATE",0,true);
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id FROM transactions WHERE date=? AND note='שכירות חודש שני'",
                new String[]{matchDate.toString()})) {
            assertTrue(c.moveToFirst());assertEquals(ruleId,c.getLong(0));
        }
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=0 AND date IN (?,?)",
                new String[]{wrongDescriptionDate.toString(),afterEnd.toString()})) {
            assertTrue(c.moveToFirst());assertEquals(2,c.getInt(0));
        }
    }

    @Test public void backupAndRestoreAllowLegacyDuplicateCategoryNames() throws Exception {
        BudgetDb.Category original=db.categories("EXPENSE").get(0);
        ContentValues duplicate=new ContentValues();
        duplicate.put("name",original.name);
        duplicate.put("icon",original.icon);
        duplicate.put("type",original.type);
        duplicate.put("monthly_budget",original.monthlyBudget);
        duplicate.put("weekly_budget",original.weeklyBudget);
        duplicate.put("yearly_budget",original.yearlyBudget);
        db.getWritableDatabase().insertOrThrow("categories",null,duplicate);

        String backup=db.exportJson();
        assertTrue(db.previewBackup(backup).contains("קטגוריות"));
        db.importJson(backup);
        try(Cursor rows=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM categories WHERE name=? AND type=?",
                new String[]{original.name,original.type})) {
            assertTrue(rows.moveToFirst());
            assertEquals(2,rows.getInt(0));
        }
    }

    @Test public void backupAcceptsCancelledInactiveRecurringRuleWithEarlierEndDate() throws Exception {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate future=LocalDate.now().plusDays(10);
        long id=db.addRecurring("EXPENSE",12000,category,"בוטל לפני החיוב",
                "כרטיס אשראי","MONTHLY",future.toString(),"","NONE",0);
        JSONObject root=new JSONObject(db.exportJson());
        JSONArray rules=root.getJSONArray("recurring");
        JSONObject rule=null;
        for(int i=0;i<rules.length();i++)if(rules.getJSONObject(i).getLong("id")==id)rule=rules.getJSONObject(i);
        assertTrue(rule!=null);
        rule.put("end_date",LocalDate.now().toString());
        rule.put("active",0);
        String cancelledBackup=root.toString();

        db.previewBackup(cancelledBackup);
        db.importJson(cancelledBackup);
        assertFalse(db.recurringRule(id).active);
    }

    @Test public void malformedBackupErrorDoesNotExposeInputContents() {
        String secretMarker="PRIVATE_BACKUP_CONTENT_MARKER";
        try {
            db.previewBackup("{\"broken\":\""+secretMarker);
        } catch(Exception expected) {
            assertTrue(expected.getMessage().contains("פגום או חלקי"));
            assertFalse(expected.getMessage().contains(secretMarker));
            return;
        }
        throw new AssertionError("malformed backup must be rejected");
    }

    @Test public void reactivatingYearlyRuleSkipsTodayWhenMatchingManualChargeExists() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate today=LocalDate.now();
        long id=db.addRecurring("EXPENSE",19000,category,"תשלום שנתי",
                "כרטיס אשראי","YEARLY",today.toString(),"","NONE",0);
        db.toggleRecurring(id,false);
        db.addTransaction("EXPENSE",19000,category,"תשלום ידני לאותו חודש",
                today.toString(),"כרטיס אשראי");

        boolean skipped=db.toggleRecurring(id,true);

        assertTrue("the existing manual payment should cause the due-today slot to be skipped",skipped);
        assertEquals(today.plusYears(1).toString(),db.recurringRule(id).nextDue);
        db.processRecurring();
        try(Cursor rows=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(id)})) {
            assertTrue(rows.moveToFirst());
            assertEquals(0,rows.getInt(0));
        }
    }

    @Test public void restoringLegacyAnnualDriftRepairsScheduleAndPausesOverdueRule() throws Exception {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate today=LocalDate.now();
        LocalDate originalStart=today.minusYears(1).minusDays(1);
        LocalDate oldMonthlyNext=RecurringDates.nextInBudgetCycle(
                originalStart,"MONTHLY",originalStart,1);
        long id=db.addRecurring("EXPENSE",15000,category,"הוראה שנתית ישנה",
                "כרטיס אשראי","YEARLY",oldMonthlyNext.toString(),"","NONE",0);
        ContentValues corrupt=new ContentValues();
        corrupt.put("start_date",originalStart.toString());
        corrupt.put("anchor_date",oldMonthlyNext.toString());
        corrupt.put("next_due",oldMonthlyNext.toString());
        corrupt.put("schedule_start_date",oldMonthlyNext.toString());
        db.getWritableDatabase().update("recurring",corrupt,"_id=?",new String[]{String.valueOf(id)});
        insertRecurringTransaction(id,15000,category,"חיוב קודם",originalStart.toString(),originalStart.toString());

        JSONObject legacyBackup=new JSONObject(db.exportJson());
        legacyBackup.put("format","budget-manager-backup-v1");
        legacyBackup.put("backup_version",1);
        db.importJson(legacyBackup.toString());

        BudgetDb.RecurringRule repaired=db.recurringRule(id);
        assertEquals(originalStart.plusYears(1).toString(),repaired.nextDue);
        assertFalse("overdue repaired rule must wait for manual review",repaired.active);
        assertTrue(db.shouldPromptRecurringRepairReview());
        db.processRecurring();
        try(Cursor rows=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(id)})) {
            assertTrue(rows.moveToFirst());
            assertEquals(1,rows.getInt(0));
        }
    }

    @Test public void firstFutureTransactionDoesNotMoveDataStartIntoFuture() {
        LocalDate today=LocalDate.now();
        BudgetDb.Category category=db.categories("INCOME").get(0);
        db.addTransaction("INCOME",250000,category,"תנועה ראשונה עתידית",
                today.plusDays(20).toString(),"העברה בנקאית");
        assertEquals(today.toString(),db.dataStartDate());

        long todayId=db.addTransaction("INCOME",100000,category,"הכנסה של היום",
                today.toString(),"העברה בנקאית");
        assertTrue(todayId>0);
        assertEquals(today.toString(),db.dataStartDate());
    }

    @Test public void suspiciousDeviceDateWithoutActiveRecurringRulesDoesNotPrompt() {
        LocalDate today=LocalDate.now();
        db.setSetting("runtime_last_device_date",today.minusDays(20).toString());
        db.setSetting("runtime_recurring_clock_review_pending","1");
        db.processRecurring();
        assertFalse(db.isRecurringClockReviewPending());
        assertEquals(today.toString(),db.getSetting("runtime_last_device_date",""));
    }


    @Test public void versionTwelveMigrationRepairsLegacyFutureDataStartDate() {
        LocalDate today=LocalDate.now();
        BudgetDb.Category category=db.categories("INCOME").get(0);
        String future=today.plusDays(20).toString();
        db.addTransaction("INCOME",10000,category,"תנועה ראשונה עתידית",
                future,"העברה בנקאית");
        db.setSetting("data_start_date",future);

        db.onUpgrade(db.getWritableDatabase(),11,12);

        assertEquals(today.toString(),db.dataStartDate());
    }

    @Test public void openingVersionElevenDatabaseUpgradesWithoutReopeningDuringMigration() {
        LocalDate today=LocalDate.now();
        String future=today.plusDays(20).toString();
        db.setSetting("data_start_date",future);
        db.close();

        SQLiteDatabase legacy=context.openOrCreateDatabase("budget_manager.db",0,null);
        try {
            // Keep the current complete schema, but mark it as an installed v2.8.18
            // database so opening BudgetDb must execute the v11 -> v13 upgrades.
            legacy.setVersion(11);
        } finally {
            legacy.close();
        }

        db=new BudgetDb(context);
        SQLiteDatabase upgraded=db.getWritableDatabase();

        assertEquals("the real SQLiteOpenHelper upgrade must finish at schema v17",
                17,upgraded.getVersion());
        assertEquals("the migration must clamp the stored future data baseline",
                today.toString(),db.getSetting("data_start_date",""));
    }

    @Test public void restoringBackupRepairsLegacyFutureDataStartDate() throws Exception {
        LocalDate today=LocalDate.now();
        BudgetDb.Category category=db.categories("INCOME").get(0);
        String future=today.plusDays(20).toString();
        db.addTransaction("INCOME",10000,category,"תנועה ראשונה עתידית",
                future,"העברה בנקאית");
        db.setSetting("data_start_date",future);

        String backup=db.exportJson();
        db.setSetting("data_start_date",today.minusDays(10).toString());
        db.importJson(backup);

        assertEquals(today.toString(),db.dataStartDate());
    }

    @Test public void dataStartDateReadDoesNotClampToTheDeviceClock() {
        String saved=LocalDate.now().plusDays(10).toString();
        db.setSetting("data_start_date",saved);
        assertEquals(saved,db.dataStartDate());
    }

    @Test public void versionElevenMigrationRepairsAnnualAndBimonthlyActualPattern() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate today=LocalDate.now(),anchor=today.withDayOfMonth(10);
        if(!anchor.isAfter(today))anchor=anchor.plusMonths(1);
        LocalDate originalStart=anchor.minusMonths(3),latest=anchor.minusMonths(1);
        SQLiteDatabase database=db.getWritableDatabase();
        for(String frequency:new String[]{"YEARLY","BIMONTHLY"}) {
            long id=db.addRecurring("EXPENSE",10000,category,"הוראה "+frequency,
                    "כרטיס אשראי",frequency,anchor.toString(),"","NONE",0);
            insertRecurringTransaction(id,10000,category,"חיוב קודם",latest.toString(),latest.toString());
            LocalDate tooLate=RecurringDates.next(anchor,frequency,anchor);
            ContentValues corrupt=new ContentValues();
            corrupt.put("start_date",originalStart.toString());corrupt.put("anchor_date",anchor.toString());
            corrupt.put("next_due",tooLate.toString());corrupt.put("schedule_start_date",tooLate.toString());
            database.update("recurring",corrupt,"_id=?",new String[]{String.valueOf(id)});
        }
        db.onUpgrade(database,10,11);
        try(Cursor c=database.rawQuery("SELECT frequency,next_due,anchor_date FROM recurring ORDER BY _id",null)) {
            assertTrue(c.moveToFirst());assertEquals("YEARLY",c.getString(0));
            assertEquals(anchor.toString(),c.getString(1));assertEquals(anchor.toString(),c.getString(2));
            assertTrue(c.moveToNext());assertEquals("BIMONTHLY",c.getString(0));
            assertEquals(anchor.toString(),c.getString(1));assertEquals(anchor.toString(),c.getString(2));
        }
    }

    @Test public void versionTwelveMigrationQueuesOverdueAnnualMatchWithoutPausingFutureRule() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now().minusDays(1);
        long id=db.addRecurring("EXPENSE",17500,category,"תשלום שנתי",
                "כרטיס אשראי","YEARLY",due.toString(),"","NONE",0);
        db.addTransaction("EXPENSE",17500,category,"תשלום שנרשם ידנית",
                due.toString(),"כרטיס אשראי");

        db.onUpgrade(db.getWritableDatabase(),11,12);

        assertTrue("a possible manual match is not a reason to pause the full rule",
                db.recurringRule(id).active);
        assertEquals(1,db.pendingRecurringReviewCount());
        assertTrue(db.shouldPromptRecurringRepairReview());
        db.processRecurring();
        assertEquals("the recurring calendar continues after the pending decision",
                due.plusYears(1).toString(),db.recurringRule(id).nextDue);
        try(Cursor linked=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(id)})) {
            assertTrue(linked.moveToFirst());
            assertEquals("migration must not create a second copy of the manually recorded charge",
                    0,linked.getInt(0));
        }
        try(Cursor manual=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=0 AND date=? AND amount=?",
                new String[]{due.toString(),"17500"})) {
            assertTrue(manual.moveToFirst());assertEquals(1,manual.getInt(0));
        }
    }

    @Test public void versionTwelveMigrationIgnoresUnrelatedSameCategoryPurchaseDuringAnnualRepair() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now().minusDays(1);
        long id=db.addRecurring("EXPENSE",17500,category,"תשלום שנתי",
                "כרטיס אשראי","YEARLY",due.toString(),"","NONE",0);
        db.addTransaction("EXPENSE",3000,category,"קפה",
                due.toString(),"מזומן");

        db.onUpgrade(db.getWritableDatabase(),11,12);

        assertTrue("an unrelated same-category purchase must not pause the yearly rule",
                db.recurringRule(id).active);
        assertEquals(0,db.pendingRecurringReviewCount());
        assertFalse(db.shouldPromptRecurringRepairReview());
        assertTrue("the overdue yearly charge should be processed normally",
                db.processRecurring());
        assertEquals(0,db.pendingRecurringReviewCount());
        try(Cursor rows=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(id)})) {
            assertTrue(rows.moveToFirst());
            assertEquals(1,rows.getInt(0));
        }
    }

    @Test public void versionTwelveMigrationDoesNotPauseFutureRuleForHistoricManualDuplicate() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now().minusDays(1);
        long id=db.addRecurring("EXPENSE",18500,category,"תשלום שנתי",
                "כרטיס אשראי","YEARLY",due.toString(),"","NONE",0);
        assertTrue("2.8.18 would have generated the overdue recurring occurrence",
                db.processRecurring());
        BudgetDb.RecurringRule afterCatchUp=db.recurringRule(id);
        assertTrue(afterCatchUp.active);
        assertTrue(LocalDate.parse(afterCatchUp.nextDue).isAfter(LocalDate.now()));

        // A manual transaction matching a completed, historic slot must not pause
        // the next annual charge, which is still in the future.
        db.addTransaction("EXPENSE",18500,category,"תשלום שנתי שהוזן ידנית",
                due.toString(),"כרטיס אשראי");
        db.onUpgrade(db.getWritableDatabase(),11,12);

        assertTrue("a duplicate in an old period must not pause a future occurrence",
                db.recurringRule(id).active);
        assertTrue(LocalDate.parse(db.recurringRule(id).nextDue).isAfter(LocalDate.now()));
        assertTrue("an already-created duplicate must be reported for review",
                db.shouldPromptRecurringRepairReview());
        assertTrue(db.getSetting("runtime_recurring_repair_review_details","")
                .contains("נמצאה התאמה לחיוב שכבר נרשם"));
        try(Cursor linked=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(id)})) {
            assertTrue(linked.moveToFirst());
            assertEquals(1,linked.getInt(0));
        }
        try(Cursor manual=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=0 AND date=? AND amount=?",
                new String[]{due.toString(),"18500"})) {
            assertTrue(manual.moveToFirst());
            assertEquals(1,manual.getInt(0));
        }
    }

    @Test public void versionTwelveMigrationReportsHistoricalBimonthlyDuplicateWithoutPausingFutureRule() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now().minusDays(1);
        long id=db.addRecurring("EXPENSE",18500,category,"תשלום דו חודשי",
                "כרטיס אשראי","BIMONTHLY",due.toString(),"","NONE",0);
        assertTrue(db.processRecurring());
        assertTrue(LocalDate.parse(db.recurringRule(id).nextDue).isAfter(LocalDate.now()));

        db.addTransaction("EXPENSE",18500,category,"תשלום דו חודשי ידני",
                due.toString(),"כרטיס אשראי");
        db.onUpgrade(db.getWritableDatabase(),11,12);

        assertTrue("a completed historical duplicate must not pause the future bimonthly instruction",
                db.recurringRule(id).active);
        assertTrue(db.shouldPromptRecurringRepairReview());
        assertTrue(db.getSetting("runtime_recurring_repair_review_details","")
                .contains("נמצאה התאמה לחיוב שכבר נרשם"));
        assertTrue(LocalDate.parse(db.recurringRule(id).nextDue).isAfter(LocalDate.now()));
    }

    @Test public void reactivationPreviewShowsMissedSlotsAndRegistersOnlyUncoveredOnes() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate today=LocalDate.now();
        LocalDate firstDue=today.minusMonths(2).withDayOfMonth(1);
        long id=db.addRecurring("EXPENSE",23000,category,"חיוב חודשי",
                "כרטיס אשראי","MONTHLY",firstDue.toString(),"","NONE",0);
        db.addTransaction("EXPENSE",23000,category,"חיוב ידני קיים",
                firstDue.toString(),"כרטיס אשראי");
        db.toggleRecurring(id,false);

        BudgetDb.RecurringActivationPreview preview=db.previewRecurringActivation(id);
        assertEquals(3,preview.overdueOccurrences);
        assertEquals(2,preview.missingOccurrences);
        assertEquals(1,preview.manualMatches.size());
        assertEquals(1,preview.manualReviewDueCount);
        assertEquals(46000L,preview.missingTotalAmount);

        BudgetDb.RecurringActivationResult result=db.reactivateRecurring(id,true);
        assertEquals(3,result.overdueOccurrences);
        assertEquals(2,result.createdOccurrences);
        assertEquals(1,result.manualMatches);
        assertEquals("manual candidate remains individually reviewable",1,db.pendingRecurringReviewCount());
        assertTrue(db.recurringRule(id).active);
        assertTrue(LocalDate.parse(db.recurringRule(id).nextDue).isAfter(today));
        try(Cursor rows=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(id)})) {
            assertTrue(rows.moveToFirst());
            assertEquals("only the two missing occurrences should be generated",2,rows.getInt(0));
        }
        try(Cursor manual=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id FROM transactions WHERE note='חיוב ידני קיים'",
                null)) {
            assertTrue(manual.moveToFirst());
            assertEquals("the existing manual transaction must remain intact",0L,manual.getLong(0));
        }
    }

    @Test public void reactivationCanExplicitlySkipAllMissedDates() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate today=LocalDate.now();
        LocalDate firstDue=today.minusDays(3);
        long id=db.addRecurring("EXPENSE",12000,category,"חיוב יומי",
                "כרטיס אשראי","DAILY",firstDue.toString(),"","NONE",0);
        db.toggleRecurring(id,false);

        BudgetDb.RecurringActivationPreview preview=db.previewRecurringActivation(id);
        assertEquals(4,preview.overdueOccurrences);
        BudgetDb.RecurringActivationResult result=db.reactivateRecurring(id,false);

        assertEquals(4,result.overdueOccurrences);
        assertEquals(4,result.skippedOccurrences);
        assertEquals(0,result.createdOccurrences);
        assertEquals(today.plusDays(1).toString(),db.recurringRule(id).nextDue);
        assertTrue(db.recurringRule(id).active);
        try(Cursor rows=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(id)})) {
            assertTrue(rows.moveToFirst());
            assertEquals(0,rows.getInt(0));
        }
    }

    @Test public void weeklyManualLinkOffersOnlyExactAmountsAndAllowsPerRowSelection() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate firstDate=LocalDate.now().minusDays(24);
        long firstId=db.addTransaction("EXPENSE",500000,category,"שכירות",
                firstDate.toString(),"כרטיס אשראי");
        LocalDate firstManualDate=firstDate.plusDays(6);
        LocalDate mismatchedManualDate=firstDate.plusDays(13);
        LocalDate secondManualDate=firstDate.plusDays(20);
        long firstManualId=db.addTransaction("EXPENSE",500000,category,"שכירות",
                firstManualDate.toString(),"כרטיס אשראי");
        long mismatchedManualId=db.addTransaction("EXPENSE",510000,category,"שכירות מעודכנת",
                mismatchedManualDate.toString(),"כרטיס אשראי");
        long secondManualId=db.addTransaction("EXPENSE",500000,category,"שכירות",
                secondManualDate.toString(),"כרטיס אשראי");

        List<BudgetDb.ManualOccurrenceMatch> matches=db.previewMatchingManualOccurrenceDetails(
                firstId,"EXPENSE",500000,category.id,firstDate.toString(),"WEEKLY","","");
        assertEquals(2,matches.size());
        assertEquals(firstDate.plusWeeks(1).toString(),matches.get(0).matchedDue);
        assertEquals(firstDate.plusWeeks(3).toString(),matches.get(1).matchedDue);
        assertEquals(500000,matches.get(1).amount);
        assertEquals(secondManualDate.toString(),matches.get(1).date);
        assertFalse(matches.stream().anyMatch(match->match.transactionId==mismatchedManualId));

        java.util.Set<Long> selected=new java.util.LinkedHashSet<>();
        selected.add(secondManualId);
        long ruleId=db.updateTransactionWithRecurring(firstId,"EXPENSE",500000,category,
                "שכירות",firstDate.toString(),"כרטיס אשראי","WEEKLY","","NONE",0,selected);

        try(Cursor linked=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id,recurring_due,amount FROM transactions WHERE _id=?",
                new String[]{String.valueOf(secondManualId)})) {
            assertTrue(linked.moveToFirst());
            assertEquals(ruleId,linked.getLong(0));
            assertEquals(firstDate.plusWeeks(3).toString(),linked.getString(1));
            assertEquals("the exact historical amount must be preserved",500000L,linked.getLong(2));
        }
        try(Cursor unlinked=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id FROM transactions WHERE _id=?",
                new String[]{String.valueOf(firstManualId)})) {
            assertTrue(unlinked.moveToFirst());
            assertEquals("unselected exact candidate must remain a manual transaction",0L,unlinked.getLong(0));
        }
        try(Cursor unlinked=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id FROM transactions WHERE _id=?",
                new String[]{String.valueOf(mismatchedManualId)})) {
            assertTrue(unlinked.moveToFirst());
            assertEquals("a different-amount transaction must remain manual",0L,unlinked.getLong(0));
        }
    }

    @Test public void restoreAcceptsOlderAmountsOutsideCurrentEntryLimit() throws Exception {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        long zeroId=db.addTransaction("EXPENSE",10000,category,"אפס",
                LocalDate.now().minusDays(2).toString(),"מזומן");
        long largeId=db.addTransaction("EXPENSE",10000,category,"היסטוריה ישנה",
                LocalDate.now().minusDays(1).toString(),"מזומן");
        db.getWritableDatabase().execSQL("UPDATE transactions SET amount=0 WHERE _id=?",new Object[]{zeroId});
        db.getWritableDatabase().execSQL("UPDATE transactions SET amount=150000000 WHERE _id=?",new Object[]{largeId});
        String backup=db.exportJson();db.importJson(backup);
        try(Cursor c=db.getReadableDatabase().rawQuery("SELECT amount FROM transactions WHERE _id=?",
                new String[]{String.valueOf(zeroId)})) {assertTrue(c.moveToFirst());assertEquals(0L,c.getLong(0));}
        try(Cursor c=db.getReadableDatabase().rawQuery("SELECT amount FROM transactions WHERE _id=?",
                new String[]{String.valueOf(largeId)})) {assertTrue(c.moveToFirst());assertEquals(150000000L,c.getLong(0));}
    }

    @Test public void suspiciousClockJumpPausesRecurringGenerationUntilConfirmed() {
        LocalDate today=LocalDate.now();
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        db.setSetting("runtime_last_device_date",today.minusDays(30).toString());
        long id=db.addRecurring("EXPENSE",10000,category,"חיוב ישן","כרטיס אשראי",
                "MONTHLY",today.minusDays(10).toString(),"","NONE",0);
        assertFalse(db.processRecurring());
        assertTrue(db.isRecurringClockReviewPending());
        db.confirmRecurringClockReview();
        db.processRecurring();
        assertFalse(db.isRecurringClockReviewPending());
        try(Cursor c=db.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(id)})){assertTrue(c.moveToFirst());assertTrue(c.getInt(0)>0);}
    }

    @Test public void endingDateBeforeNextDueEndsTheRuleWithoutCreatingAnotherCharge() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate next=LocalDate.now().plusMonths(1).withDayOfMonth(15);
        long id=db.addRecurring("EXPENSE",10000,category,"הוראה מסתיימת","כרטיס אשראי",
                "MONTHLY",next.toString(),"","NONE",0);
        String end=LocalDate.now().withDayOfMonth(28).toString();
        db.updateRecurring(id,"EXPENSE",10000,category,"הוראה מסתיימת","כרטיס אשראי",
                "MONTHLY",next.toString(),end,"DATE",0);
        assertFalse(db.recurringRule(id).active);
        assertEquals(next.toString(),db.recurringRule(id).nextDue);
    }

    @Test public void categoryRenameTrimsTheNameInAllHistoricalRows() {
        long id=db.addCategory("קטגוריה זמנית","🧾","EXPENSE",0,0,0);
        BudgetDb.Category original=findCategory(id);
        db.addTransaction("EXPENSE",2500,original,"בדיקת שם",
                LocalDate.now().toString(),"מזומן");
        db.updateCategory(id,"  שם חדש  ",original.icon,"EXPENSE",0,0,0);
        assertEquals("שם חדש",findCategory(id).name);
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT category_name FROM transactions WHERE category_id=?",
                new String[]{String.valueOf(id)})) {
            assertTrue(c.moveToFirst());
            assertEquals("שם חדש",c.getString(0));
        }
    }


    @Test public void recurringChargesBeforeDataStartAreSkippedWithAnExplicitReview() {
        LocalDate today=LocalDate.now();
        LocalDate firstDue=today.minusMonths(6).withDayOfMonth(2);
        LocalDate dataStart=today.minusMonths(3).withDayOfMonth(15);
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        db.setDataStartDate(dataStart.toString());
        long ruleId=db.addRecurring("EXPENSE",12500,category,"בדיקת גבול נתונים",
                "כרטיס אשראי","MONTHLY",firstDue.toString(),"","NONE",0);

        int expectedSkipped=RecurringDates.countOccurrencesThrough(firstDue,
                dataStart.minusDays(1),"MONTHLY",firstDue);
        // A first overdue rule intentionally triggers the device-clock guard.
        // Confirm the clock so this test exercises the data-start boundary itself.
        db.confirmRecurringClockReview();
        LocalDate expectedFirstEligible=firstDue;
        while(expectedFirstEligible.isBefore(dataStart))
            expectedFirstEligible=RecurringDates.next(expectedFirstEligible,"MONTHLY",firstDue);

        db.processRecurring();

        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*),COALESCE(SUM(CASE WHEN date<? THEN 1 ELSE 0 END),0) "+
                        "FROM transactions WHERE recurring_id=?",
                new String[]{dataStart.toString(),String.valueOf(ruleId)})) {
            assertTrue(c.moveToFirst());
            assertEquals(0,c.getInt(1));
            assertEquals("only due dates on or after the data-start boundary should be generated",
                    RecurringDates.countOccurrencesThrough(expectedFirstEligible,today,
                            "MONTHLY",firstDue),c.getInt(0));
        }
        assertTrue("the data-start boundary must be explained to the user",
                db.shouldPromptRecurringDataStartReview());
        String message=db.recurringDataStartReviewMessage();
        assertTrue(message.contains("דולגו "+expectedSkipped+" מועדים"));
        assertTrue(message.contains(DateFormats.display(firstDue.toString())));
        assertTrue(message.contains(DateFormats.display(expectedFirstEligible.toString())));
        assertTrue(message.contains("תיאור: בדיקת גבול נתונים"));
        assertTrue(message.contains("תדירות חודשי"));
        assertFalse("internal recurring IDs must not be shown",message.contains("הוראה #"));
        assertFalse("frequency codes must be translated",message.contains("MONTHLY"));
        db.acknowledgeRecurringDataStartReview();
        assertFalse(db.shouldPromptRecurringDataStartReview());
        assertEquals("acknowledging the message should clear its old details","",
                db.getSetting("runtime_recurring_data_start_review_details",""));
        assertEquals("acknowledging the message should clear its deduplication markers","",
                db.getSetting("runtime_recurring_data_start_review_markers",""));
        assertEquals(expectedFirstEligible.plusMonths(
                RecurringDates.countOccurrencesThrough(expectedFirstEligible,today,"MONTHLY",firstDue)),
                LocalDate.parse(db.recurringRule(ruleId).nextDue));

        // Simulate acknowledged details left behind by an older app version.
        db.setSetting("runtime_recurring_data_start_review_pending","0");
        db.setSetting("runtime_recurring_data_start_review_details","פרטים ישנים שאסור להציג שוב");
        db.setSetting("runtime_recurring_data_start_review_markers","סמנים ישנים");
        LocalDate secondFirstDue=dataStart.minusMonths(2).withDayOfMonth(3);
        db.addRecurring("EXPENSE",9900,category,"בדיקה חדשה","כרטיס אשראי",
                "MONTHLY",secondFirstDue.toString(),"","NONE",0);
        db.processRecurring();
        String nextMessage=db.recurringDataStartReviewMessage();
        assertTrue(nextMessage.contains("תיאור: בדיקה חדשה"));
        assertFalse("details acknowledged in an older version must not reappear",
                nextMessage.contains("פרטים ישנים שאסור להציג שוב"));
    }

    @Test public void customCategoryImagesAreStoredOnceAndBackupRoundTrips() throws Exception {
        String image="IMG:"+android.util.Base64.encodeToString(
                new byte[]{1,2,3,4,5,6,7,8},android.util.Base64.NO_WRAP);
        long categoryId=db.addCategory("קטגוריית תמונה",""+image,"EXPENSE",0,0,0);
        BudgetDb.Category category=findCategory(categoryId);
        db.addTransaction("EXPENSE",1000,category,"תנועה ראשונה",
                LocalDate.now().toString(),"כרטיס אשראי");
        db.addTransaction("EXPENSE",2000,category,"תנועה שנייה",
                LocalDate.now().plusDays(1).toString(),"כרטיס אשראי");
        long ruleId=db.addRecurring("EXPENSE",3000,category,"הוראה עם תמונה",
                "כרטיס אשראי","MONTHLY",LocalDate.now().plusMonths(1).toString(),"","NONE",0);

        String reference;
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT icon FROM categories WHERE _id=?",
                new String[]{String.valueOf(categoryId)})) {
            assertTrue(c.moveToFirst());
            reference=c.getString(0);
        }
        assertTrue(reference.startsWith("IMGREF:"));
        assertFalse(reference.startsWith("IMG:"));
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*),COUNT(DISTINCT category_icon),MIN(category_icon) "+
                        "FROM transactions WHERE category_id=?",
                new String[]{String.valueOf(categoryId)})) {
            assertTrue(c.moveToFirst());
            assertEquals(2,c.getInt(0));
            assertEquals(1,c.getInt(1));
            assertEquals(reference,c.getString(2));
        }
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT category_icon FROM recurring WHERE _id=?",
                new String[]{String.valueOf(ruleId)})) {
            assertTrue(c.moveToFirst());
            assertEquals(reference,c.getString(0));
        }
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM category_images",null)) {
            assertTrue(c.moveToFirst());
            assertEquals("the category and all its rows should share one image blob",1,c.getInt(0));
        }
        assertEquals(image,findCategory(categoryId).icon);
        assertEquals(image,db.transactions("תנועה ראשונה","ALL").get(0).categoryIcon);
        assertEquals(image,db.recurringRule(ruleId).categoryIcon);

        String backup=db.exportJson();
        assertEquals("backup keeps a single copy of each unique image",1,
                new JSONObject(backup).getJSONObject("icon_images").length());
        db.importJson(backup);
        assertEquals(image,findCategory(categoryId).icon);
        assertEquals(image,db.transactions("תנועה ראשונה","ALL").get(0).categoryIcon);
        assertEquals(image,db.recurringRule(ruleId).categoryIcon);
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM category_images",null)) {
            assertTrue(c.moveToFirst());
            assertEquals(1,c.getInt(0));
        }
    }


    @Test public void deletingUnusedCustomImageCategoryRemovesItsUnreferencedBlob() {
        String image="IMG:"+android.util.Base64.encodeToString(
                new byte[]{9,8,7,6},android.util.Base64.NO_WRAP);
        long id=db.addCategory("קטגוריה למחיקת תמונה",image,"EXPENSE",0,0,0);
        try(Cursor c=db.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM category_images",null)) {
            assertTrue(c.moveToFirst());
            assertEquals(1,c.getInt(0));
        }
        db.deleteCategory(id);
        try(Cursor c=db.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM category_images",null)) {
            assertTrue(c.moveToFirst());
            assertEquals(0,c.getInt(0));
        }
    }

    @Test public void upgradingVersion12MigratesManyRepeatedImagesWithoutPerRowHeapGrowth() {
        db.close();
        db=null;
        context.deleteDatabase("budget_manager.db");
        String image="IMG:"+android.util.Base64.encodeToString(
                new byte[]{11,12,13,14,15},android.util.Base64.NO_WRAP);
        String secondImage="IMG:"+android.util.Base64.encodeToString(
                new byte[]{21,22,23,24,25},android.util.Base64.NO_WRAP);
        LocalDate today=LocalDate.now();
        LegacyV12Database legacy=new LegacyV12Database(context);
        SQLiteDatabase old=legacy.getWritableDatabase();
        ContentValues category=new ContentValues();
        category.put("_id",77);category.put("name","קטגוריה ישנה");
        category.put("icon",image);category.put("type","EXPENSE");
        category.put("monthly_budget",0);category.put("weekly_budget",0);category.put("yearly_budget",0);
        old.insertOrThrow("categories",null,category);

        old.beginTransaction();
        try {
            for(int i=0;i<12000;i++) {
                ContentValues transaction=new ContentValues();
                transaction.put("_id",88+i);transaction.put("type","EXPENSE");
                transaction.put("amount",1000);transaction.put("category_id",77);
                transaction.put("category_name","קטגוריה ישנה");
                transaction.put("category_icon",i%2==0?image:secondImage);
                transaction.put("note","legacy image transaction "+i);
                transaction.put("date",today.toString());
                transaction.put("payment","כרטיס אשראי");transaction.put("recurring_id",99);
                transaction.put("recurring_due",today.toString());
                old.insertOrThrow("transactions",null,transaction);
            }
            old.setTransactionSuccessful();
        } finally {
            old.endTransaction();
        }

        ContentValues recurring=new ContentValues();
        recurring.put("_id",99);recurring.put("type","EXPENSE");recurring.put("amount",1000);
        recurring.put("category_id",77);recurring.put("category_name","קטגוריה ישנה");
        recurring.put("category_icon",image);recurring.put("note","legacy image rule");
        recurring.put("frequency","MONTHLY");recurring.put("next_due",today.plusMonths(1).toString());
        recurring.putNull("end_date");recurring.put("active",1);
        recurring.put("anchor_date",today.toString());recurring.put("end_mode","NONE");
        recurring.put("duration_months",0);recurring.put("start_date",today.toString());
        recurring.put("payment","כרטיס אשראי");
        recurring.put("schedule_start_date",today.plusMonths(1).toString());
        old.insertOrThrow("recurring",null,recurring);
        ContentValues setting=new ContentValues();
        setting.put("key","data_start_date");setting.put("value",today.minusYears(1).toString());
        old.insertOrThrow("settings",null,setting);
        legacy.close();

        db=new BudgetDb(context);
        db.getWritableDatabase();

        assertEquals(image,findCategory(77).icon);
        assertEquals(image,db.recurringRule(99).categoryIcon);
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*),COUNT(DISTINCT category_icon),"+
                        "SUM(CASE WHEN category_icon LIKE 'IMG:%' THEN 1 ELSE 0 END) "+
                        "FROM transactions",null)) {
            assertTrue(c.moveToFirst());
            assertEquals(12000,c.getInt(0));
            assertEquals("every distinct legacy image should be converted exactly once",2,c.getInt(1));
            assertEquals("no legacy image payload should remain in transaction rows",0,c.getInt(2));
        }
        try(Cursor c=db.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM category_images",null)) {
            assertTrue(c.moveToFirst());
            assertEquals("the three tables should share only their two distinct image blobs",2,c.getInt(0));
        }
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT icon FROM categories WHERE _id=77",null)) {
            assertTrue(c.moveToFirst());
            assertTrue(c.getString(0).startsWith("IMGREF:"));
        }
    }

    private static final class LegacyV12Database extends SQLiteOpenHelper {
        LegacyV12Database(Context context) {
            super(context,"budget_manager.db",null,12);
        }
        @Override public void onCreate(SQLiteDatabase database) {
            database.execSQL("CREATE TABLE categories (_id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, icon TEXT NOT NULL, type TEXT NOT NULL, monthly_budget INTEGER NOT NULL DEFAULT 0, yearly_budget INTEGER NOT NULL DEFAULT 0, weekly_budget INTEGER NOT NULL DEFAULT 0)");
            database.execSQL("CREATE TABLE transactions (_id INTEGER PRIMARY KEY AUTOINCREMENT, type TEXT NOT NULL, amount INTEGER NOT NULL, category_id INTEGER, category_name TEXT NOT NULL, category_icon TEXT NOT NULL, note TEXT, date TEXT NOT NULL, payment TEXT, recurring_id INTEGER NOT NULL DEFAULT 0, recurring_due TEXT)");
            database.execSQL("CREATE TABLE recurring (_id INTEGER PRIMARY KEY AUTOINCREMENT, type TEXT NOT NULL, amount INTEGER NOT NULL, category_id INTEGER, category_name TEXT NOT NULL, category_icon TEXT NOT NULL, note TEXT, frequency TEXT NOT NULL, next_due TEXT NOT NULL, end_date TEXT, active INTEGER NOT NULL DEFAULT 1, anchor_date TEXT NOT NULL DEFAULT '', end_mode TEXT NOT NULL DEFAULT 'NONE', duration_months INTEGER NOT NULL DEFAULT 0, start_date TEXT NOT NULL DEFAULT '', payment TEXT NOT NULL DEFAULT 'הוראת קבע', schedule_start_date TEXT NOT NULL DEFAULT '')");
            database.execSQL("CREATE TABLE settings (key TEXT PRIMARY KEY, value TEXT NOT NULL)");
        }
        @Override public void onUpgrade(SQLiteDatabase database,int oldVersion,int newVersion) {
            throw new AssertionError("The legacy database fixture must remain at version 12");
        }
    }

    private BudgetDb.Category findCategory(long id) {
        for(BudgetDb.Category category:db.categories("ALL"))
            if(category.id==id)return category;
        throw new AssertionError("category not found: "+id);
    }

    private void insertRecurringTransaction(long recurringId,long amount,BudgetDb.Category category,
            String note,String date,String due) {
        ContentValues values=new ContentValues();
        values.put("type","EXPENSE");
        values.put("amount",amount);
        values.put("category_id",category.id);
        values.put("category_name",category.name);
        values.put("category_icon",category.icon);
        values.put("note",note);
        values.put("date",date);
        values.put("payment","כרטיס אשראי");
        values.put("recurring_id",recurringId);
        values.put("recurring_due",due);
        db.getWritableDatabase().insertOrThrow("transactions",null,values);
    }

    @Test public void lateManualPaymentIsMatchedToItsNearestMonthlyDueOnlyOnce() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now().minusDays(3);
        LocalDate paid=due.plusDays(3);
        db.addTransaction("EXPENSE",350000,category,"שכירות ששולמה באיחור",
                paid.toString(),"העברה בנקאית");
        db.setSetting("data_start_date",due.minusDays(1).toString());
        long ruleId=db.addRecurring("EXPENSE",350000,category,"שכר דירה",
                "העברה בנקאית","MONTHLY",due.toString(),"","NONE",0);

        db.processRecurring();

        List<BudgetDb.RecurringPendingReview> pending=db.pendingRecurringReviews();
        assertEquals("the late manual payment should create one review for its nearest due slot",1,pending.size());
        assertEquals(due.toString(),pending.get(0).dueDate);
        List<BudgetDb.ManualOccurrenceMatch> candidates=db.previewManualTransactionsForDue(ruleId,due.toString());
        assertEquals(1,candidates.size());
        assertEquals(paid.toString(),candidates.get(0).date);

        db.linkManualTransactionToRecurring(ruleId,candidates.get(0).transactionId,due.toString(),
                db.recurringOccurrenceIdForDue(ruleId,due.toString()));

        assertEquals("the same late payment must not be offered for the following month",0,
                db.previewManualTransactionsForDue(ruleId,due.plusMonths(1).toString()).stream()
                        .filter(m->m.transactionId==candidates.get(0).transactionId).count());
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=? AND recurring_due=?",
                new String[]{String.valueOf(ruleId),due.toString()})) {
            assertTrue(c.moveToFirst());
            assertEquals("one existing payment occupies the due slot; no duplicate is inserted",1,c.getInt(0));
        }
    }

    @Test public void manualMatchingShowsSevenAndEightDayPaymentsInsideHalfMonthlyCycle() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now().minusDays(20);
        long sevenDaysEarly=db.addTransaction("EXPENSE",25000,category,"תשלום שבעה ימים לפני",
                due.minusDays(7).toString(),"כרטיס אשראי");
        long eightDaysEarly=db.addTransaction("EXPENSE",25000,category,"תשלום שמונה ימים לפני",
                due.minusDays(8).toString(),"כרטיס אשראי");
        long oldPurchase=db.addTransaction("EXPENSE",25000,category,"קנייה ישנה",
                due.minusDays(21).toString(),"כרטיס אשראי");

        List<BudgetDb.ManualOccurrenceMatch> matches=
                db.previewManualTransactionsForNewRecurring("EXPENSE",25000,category,due.toString(),"MONTHLY");

        assertEquals("both same-category/type payments within half a monthly cycle should be offered",2,matches.size());
        assertTrue(matches.stream().anyMatch(m->m.transactionId==sevenDaysEarly));
        assertTrue(matches.stream().anyMatch(m->m.transactionId==eightDaysEarly));
        assertFalse(matches.stream().anyMatch(m->m.transactionId==oldPurchase));
    }

    @Test public void editFromTransactionIsBlockedWhenRecurringDueDecisionIsPending() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate firstDue=LocalDate.now().minusMonths(1);
        long ruleId=db.addRecurring("EXPENSE",5000,category,"הוראה לבדיקה",
                "כרטיס אשראי","MONTHLY",firstDue.toString(),"","NONE",0);
        insertRecurringTransaction(ruleId,5000,category,"חיוב קודם",
                firstDue.toString(),firstDue.toString());
        LocalDate currentDue=firstDue.plusMonths(1);
        db.addTransaction("EXPENSE",5000,category,"תשלום ידני שממתין להחלטה",
                currentDue.toString(),"כרטיס אשראי");
        db.setSetting("data_start_date",firstDue.minusDays(1).toString());
        db.confirmRecurringClockReview();
        db.processRecurring();
        assertTrue(db.hasPendingRecurringReviews(ruleId));

        long linkedTransactionId;
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT _id FROM transactions WHERE recurring_id=? ORDER BY date LIMIT 1",
                new String[]{String.valueOf(ruleId)})) {
            assertTrue(c.moveToFirst());
            linkedTransactionId=c.getLong(0);
        }
        try {
            db.updateRecurringFromTransaction(ruleId,linkedTransactionId,"EXPENSE",7000,category,
                    "שינוי לא אמור להישמר",firstDue.toString(),"כרטיס אשראי","MONTHLY","");
        } catch(IllegalStateException expected) {
            assertEquals("יש מועדי חיוב שטרם נרשמו וממתינים להחלטה. יש לפתור אותם לפני שינוי ההוראה.",
                    expected.getMessage());
            assertEquals(5000L,db.recurringRule(ruleId).amount);
            return;
        }
        throw new AssertionError("editing the recurring rule through a transaction must also be blocked");
    }

    @Test public void postedChargeCannotBeSkippedAndCanBeKeptWithManualCandidate() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now().minusDays(1);
        long manualId=db.addTransaction("EXPENSE",9900,category,"תנועה שלא היתה חיוב ההוראה",
                due.toString(),"מזומן");
        long ruleId=db.addRecurring("EXPENSE",9900,category,"הוראה עם אפשרות החלטה",
                "כרטיס אשראי","MONTHLY",due.toString(),"","NONE",0);
        insertRecurringTransaction(ruleId,9900,category,"חיוב מחזורי שכבר נרשם",
                due.toString(),due.toString());
        ContentValues pending=new ContentValues();
        pending.put("recurring_id",ruleId);pending.put("due_date",due.toString());
        pending.put("candidate_count",1);
        db.getWritableDatabase().insertOrThrow("recurring_pending_reviews",null,pending);

        assertEquals(1,db.pendingRecurringReviewCount());
        assertTrue(db.pendingRecurringReviews().get(0).chargeAlreadyRegistered);
        try {
            db.skipPendingRecurringReview(ruleId,due.toString());
            throw new AssertionError("a posted recurring charge must not be discarded by skip");
        } catch(IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("כבר נרשם חיוב"));
        }
        assertEquals(1,db.pendingRecurringReviewCount());

        db.resolvePendingRecurringReviewAsSeparate(ruleId,due.toString());
        assertEquals(0,db.pendingRecurringReviewCount());
        assertTrue(db.recurringRule(ruleId).active);
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=? AND recurring_due=?",
                new String[]{String.valueOf(ruleId),due.toString()})) {
            assertTrue(c.moveToFirst());
            assertEquals("keep-both clears only the warning and does not duplicate the charge",1,c.getInt(0));
        }
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id FROM transactions WHERE _id=?",
                new String[]{String.valueOf(manualId)})) {
            assertTrue(c.moveToFirst());
            assertEquals("the manual transaction remains independent",0,c.getLong(0));
        }
    }


    @Test public void restoringLegacyBackupKeepsUnknownPausedRulePausedUntilExplicitChoice() throws Exception {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        long ruleId=db.addRecurring("EXPENSE",4500,category,"הוראה מגיבוי ישן",
                "כרטיס אשראי","MONTHLY",LocalDate.now().plusMonths(1).toString(),"","NONE",0);
        ContentValues pause=new ContentValues();
        pause.put("active",0);pause.put("pause_reason","USER");
        db.getWritableDatabase().update("recurring",pause,"_id=?",new String[]{String.valueOf(ruleId)});

        JSONObject backup=new JSONObject(db.exportJson());
        backup.put("format","budget-manager-backup-v1");
        backup.put("backup_version",2);
        backup.getJSONArray("recurring").getJSONObject(0).remove("pause_reason");
        db.importJson(backup.toString());

        List<BudgetDb.RecurringPendingReview> pending=db.pendingRecurringReviews();
        assertEquals(1,pending.size());
        assertTrue(pending.get(0).restoreReview);
        assertFalse(db.recurringRule(ruleId).active);
        assertEquals("RESTORE_REVIEW",db.recurringRule(ruleId).pauseReason);

        db.dismissRestoredPausedReview(ruleId);

        assertEquals(0,db.pendingRecurringReviewCount());
        assertFalse("keeping the instruction paused must not create or schedule payments",db.recurringRule(ruleId).active);
        assertEquals("USER",db.recurringRule(ruleId).pauseReason);
    }

    @Test public void upgradeRemovesLegacyPendingMarkerWhenPaymentIsAlreadyLinked() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now().minusDays(1);
        long ruleId=db.addRecurring("EXPENSE",36000,category,"הוראה שכבר שולמה",
                "כרטיס אשראי","MONTHLY",due.toString(),"","NONE",0);
        insertRecurringTransaction(ruleId,36000,category,"תשלום שכבר קושר",
                due.toString(),due.toString());
        ContentValues paused=new ContentValues();
        paused.put("active",0);paused.put("pause_reason","REVIEW");
        db.getWritableDatabase().update("recurring",paused,"_id=?",new String[]{String.valueOf(ruleId)});
        ContentValues pending=new ContentValues();
        pending.put("recurring_id",ruleId);pending.put("due_date",due.toString());pending.put("candidate_count",0);
        db.getWritableDatabase().insertOrThrow("recurring_pending_reviews",null,pending);

        db.onUpgrade(db.getWritableDatabase(),14,15);

        assertEquals(0,db.pendingRecurringReviewCount());
        assertTrue("a system-paused rule with an already-linked payment should resume",
                db.recurringRule(ruleId).active);
        assertEquals("NONE",db.recurringRule(ruleId).pauseReason);
        assertEquals(due.plusMonths(1).toString(),db.recurringRule(ruleId).nextDue);
    }

    @Test public void editingUserPausedRuleDoesNotClearPauseReasonWithoutReactivation() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now().plusDays(10);
        long ruleId=db.addRecurring("EXPENSE",12000,category,"הוראה מושהית ידנית",
                "כרטיס אשראי","MONTHLY",due.toString(),"","NONE",0);
        db.toggleRecurring(ruleId,false);
        BudgetDb.RecurringRule before=db.recurringRule(ruleId);
        db.updateRecurring(ruleId,"EXPENSE",13000,category,"הוראה מושהית ידנית",
                "כרטיס אשראי","MONTHLY",before.nextDue,"","NONE",0);

        BudgetDb.RecurringRule after=db.recurringRule(ruleId);
        assertFalse(after.active);
        assertEquals("USER",after.pauseReason);
    }

    @Test public void processingFindsExactPaymentMethodNineDaysBeforeDueAndDoesNotDuplicate() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now().minusDays(10);
        LocalDate paid=due.minusDays(9);
        long manualId=db.addTransaction("EXPENSE",350000,category,"שכירות ששולמה מוקדם",
                paid.toString(),"העברה בנקאית");
        db.setSetting("data_start_date",paid.toString());
        long ruleId=db.addRecurring("EXPENSE",350000,category,"שכר דירה",
                "העברה בנקאית","MONTHLY",due.toString(),"","NONE",0);

        db.processRecurring();

        assertEquals(1,db.pendingRecurringReviewCount());
        assertFalse(db.pendingRecurringReviews().get(0).chargeAlreadyRegistered);
        List<BudgetDb.ManualOccurrenceMatch> matches=
                db.previewManualTransactionsForDue(ruleId,due.toString());
        assertEquals(1,matches.size());
        assertEquals(manualId,matches.get(0).transactionId);
        assertTrue(matches.get(0).amountExact);
        assertTrue(db.isMeaningfulManualCandidate(ruleId,manualId));
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=? AND recurring_due=?",
                new String[]{String.valueOf(ruleId),due.toString()})) {
            assertTrue(c.moveToFirst());
            assertEquals("the planned charge waits for the nine-day-early payment decision",0,c.getInt(0));
        }
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id FROM transactions WHERE _id=?",
                new String[]{String.valueOf(manualId)})) {
            assertTrue(c.moveToFirst());
            assertEquals(0,c.getLong(0));
        }
    }


    @Test public void resolvingMigratedReviewQueuesAllLaterOverdueSlotsBeforeResuming() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now().minusMonths(3);
        long manualId=db.addTransaction("EXPENSE",24000,category,"תשלום ראשון",
                due.toString(),"כרטיס אשראי");
        long ruleId=db.addRecurring("EXPENSE",24000,category,"חיוב חודשי לבדיקה",
                "כרטיס אשראי","MONTHLY",due.toString(),"","NONE",0);
        ContentValues paused=new ContentValues();
        paused.put("active",0);paused.put("pause_reason","REVIEW");
        db.getWritableDatabase().update("recurring",paused,"_id=?",
                new String[]{String.valueOf(ruleId)});
        ContentValues pending=new ContentValues();
        pending.put("recurring_id",ruleId);pending.put("due_date",due.toString());
        pending.put("candidate_count",1);
        db.getWritableDatabase().insertOrThrow("recurring_pending_reviews",null,pending);

        db.linkManualTransactionToRecurring(ruleId,manualId,due.toString());

        BudgetDb.RecurringRule after=db.recurringRule(ruleId);
        assertFalse("the rule must stay paused while later missed slots await a decision",after.active);
        assertEquals("REVIEW",after.pauseReason);
        List<BudgetDb.RecurringPendingReview> reviews=db.pendingRecurringReviews();
        assertEquals("three later monthly slots are now explicit decisions",3,reviews.size());
        assertEquals(due.plusMonths(1).toString(),reviews.get(0).dueDate);
        assertEquals(due.plusMonths(2).toString(),reviews.get(1).dueDate);
        assertEquals(due.plusMonths(3).toString(),reviews.get(2).dueDate);
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(ruleId)})) {
            assertTrue(c.moveToFirst());
            assertEquals("no later overdue charge may be silently generated",1,c.getInt(0));
        }
    }

    @Test public void restoreReviewSemanticsSurviveRepeatedBackupRestore() throws Exception {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        long ruleId=db.addRecurring("EXPENSE",4500,category,"הוראה מגיבוי ישן",
                "כרטיס אשראי","MONTHLY",LocalDate.now().plusMonths(1).toString(),"","NONE",0);
        ContentValues pause=new ContentValues();
        pause.put("active",0);pause.put("pause_reason","USER");
        db.getWritableDatabase().update("recurring",pause,"_id=?",
                new String[]{String.valueOf(ruleId)});
        JSONObject legacy=new JSONObject(db.exportJson());
        legacy.put("format","budget-manager-backup-v1");
        legacy.put("backup_version",2);
        legacy.getJSONArray("recurring").getJSONObject(0).remove("pause_reason");

        db.importJson(legacy.toString());
        assertTrue(db.pendingRecurringReviews().get(0).restoreReview);
        String firstBackup=db.exportJson();
        JSONObject firstRoot=new JSONObject(firstBackup);
        assertEquals(4,firstRoot.getInt("backup_version"));
        assertEquals(-1,firstRoot.getJSONArray("recurring_pending_reviews")
                .getJSONObject(0).getInt("candidate_count"));

        db.importJson(firstBackup);
        List<BudgetDb.RecurringPendingReview> afterSecondRestore=db.pendingRecurringReviews();
        assertEquals(1,afterSecondRestore.size());
        assertTrue("the second restore must still display the restore decision",
                afterSecondRestore.get(0).restoreReview);
        assertFalse(db.recurringRule(ruleId).active);
        assertEquals("RESTORE_REVIEW",db.recurringRule(ruleId).pauseReason);
    }

    @Test public void restoringExpiredRulePreservesPendingPromptAndQueuesOtherMissedDates() throws Exception {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate firstDue=LocalDate.now().minusMonths(3);
        LocalDate end=LocalDate.now().minusMonths(1);
        db.setSetting("data_start_date",firstDue.toString());
        long ruleId=db.addRecurring("EXPENSE",4500,category,"הוראה שהסתיימה",
                "כרטיס אשראי","MONTHLY",firstDue.toString(),end.toString(),"DATE",0);
        ContentValues pause=new ContentValues();
        pause.put("active",0);pause.put("pause_reason","USER");
        db.getWritableDatabase().update("recurring",pause,"_id=?",
                new String[]{String.valueOf(ruleId)});
        JSONObject backup=new JSONObject(db.exportJson());
        JSONArray pending=new JSONArray();
        JSONObject item=new JSONObject();
        item.put("recurring_id",ruleId);
        item.put("due_date",firstDue.toString());
        item.put("candidate_count",0);
        pending.put(item);
        backup.put("recurring_pending_reviews",pending);

        db.importJson(backup.toString());

        assertFalse(db.recurringRule(ruleId).active);
        assertEquals("REVIEW",db.recurringRule(ruleId).pauseReason);
        List<BudgetDb.RecurringPendingReview> restored=db.pendingRecurringReviews();
        assertEquals("the original pending decision and all later missed installments must remain",
                3,restored.size());
        assertTrue(restored.stream().anyMatch(reviewItem->reviewItem.dueDate.equals(firstDue.toString())));
        assertTrue(restored.stream().anyMatch(reviewItem->reviewItem.dueDate.equals(end.toString())));
        assertTrue(LocalDate.parse(db.recurringRule(ruleId).nextDue).isAfter(end));
    }

    @Test public void dateOnlyChangePreviewMatchesDateActuallySavedWhenPeriodAlreadyHasCharge() {
        LocalDate today=LocalDate.now();
        LocalDate original=today.plusDays(2);
        LocalDate requested=original.plusDays(3);
        LocalDate alreadyCharged=requested.withDayOfMonth(1);
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        long ruleId=db.addRecurring("EXPENSE",10000,category,"חיוב חודשי",
                "כרטיס אשראי","MONTHLY",original.toString(),"","NONE",0);
        insertRecurringTransaction(ruleId,10000,category,"חיוב שכבר נרשם",
                alreadyCharged.toString(),alreadyCharged.toString());

        String preview=db.previewRecurringNextDue(ruleId,"MONTHLY",requested.toString());

        assertTrue("the occupied period should move the scheduled date forward",
                !preview.equals(requested.toString()));
        assertEquals("preview must not change the live rule",original.toString(),
                db.recurringRule(ruleId).nextDue);
        db.updateRecurring(ruleId,"EXPENSE",10000,category,"חיוב חודשי",
                "כרטיס אשראי","MONTHLY",requested.toString(),"","NONE",0);
        assertEquals("the confirmed preview is the date stored in the database",
                preview,db.recurringRule(ruleId).nextDue);
    }

    @Test public void upgradedLegacyInstallShowsOneTimeNoticeWithoutReactivatingPausedRules() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        long ruleId=db.addRecurring("EXPENSE",4500,category,"הוראה מושהית ישנה",
                "כרטיס אשראי","MONTHLY",LocalDate.now().minusMonths(1).toString(),"","NONE",0);
        db.toggleRecurring(ruleId,false);

        db.onUpgrade(db.getWritableDatabase(),15,16);

        assertTrue(db.shouldPromptInactiveOverdueRecurringReview());
        String message=db.inactiveOverdueRecurringReviewMessage();
        assertTrue(message.contains("לא הפעלנו אותן"));
        assertTrue(message.contains("הוראה מושהית ישנה"));
        assertFalse("the notice must never reactivate a deliberately paused rule",
                db.recurringRule(ruleId).active);
        db.acknowledgeInactiveOverdueRecurringReview();
        assertFalse(db.shouldPromptInactiveOverdueRecurringReview());
    }

    @Test public void currentBackupUsesNewFormatAndLegacyFormatStillRestores() throws Exception {
        JSONObject current=new JSONObject(db.exportJson());
        assertEquals("budget-manager-backup-v4",current.getString("format"));
        assertEquals(4,current.getInt("backup_version"));
        current.put("format","budget-manager-backup-v1");
        current.put("backup_version",3);
        db.importJson(current.toString());
        assertTrue("the current app must continue accepting older v1 backup format",
                db.categories("EXPENSE").size()>0);
    }

    @Test public void sameCategoryTransactionsInsideHalfCycleOfferOnlyExactAmounts() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now().minusDays(10);
        long exactNote=db.addTransaction("EXPENSE",25000,category,"ארנונה",
                due.minusDays(9).toString(),"מזומן");
        long wrongDetails=db.addTransaction("EXPENSE",25000,category,"קנייה אחרת",
                due.plusDays(9).toString(),"מזומן");
        long wrongAmount=db.addTransaction("EXPENSE",25100,category,"ארנונה",
                due.plusDays(8).toString(),"מזומן");
        long ruleId=db.addRecurring("EXPENSE",25000,category,"ארנונה",
                "כרטיס אשראי","MONTHLY",due.toString(),"","NONE",0);

        List<BudgetDb.ManualOccurrenceMatch> matches=
                db.previewManualTransactionsForDue(ruleId,due.toString());

        assertEquals("only exact-amount same-category/type transactions are link candidates",2,matches.size());
        assertTrue(matches.stream().anyMatch(m->m.transactionId==exactNote));
        assertTrue(matches.stream().anyMatch(m->m.transactionId==wrongDetails));
        assertFalse("a different amount is not offered, even with an identical description",
                matches.stream().anyMatch(m->m.transactionId==wrongAmount));
        assertTrue(matches.stream().allMatch(m->m.amountExact));
    }

    @Test public void unsupportedBackupFormatIsRejectedBeforeExistingDataIsReplaced() throws Exception {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        long existingId=db.addTransaction("EXPENSE",12345,category,"נתון קיים",
                LocalDate.now().toString(),"מזומן");
        JSONObject unsupported=new JSONObject(db.exportJson());
        unsupported.put("format","budget-manager-backup-v5");
        try {
            db.importJson(unsupported.toString());
        } catch(Exception expected) {
            try(Cursor c=db.getReadableDatabase().rawQuery(
                    "SELECT COUNT(*) FROM transactions WHERE _id=?",
                    new String[]{String.valueOf(existingId)})) {
                assertTrue(c.moveToFirst());
                assertEquals("unsupported files must be rejected before clearing local data",
                        1,c.getInt(0));
                return;
            }
        }
        throw new AssertionError("unsupported backup format must be rejected");
    }

    @Test public void upgradeLinkedPaymentQueuesOtherMissedSlotsBeforeResumingRule() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now().withDayOfMonth(10).minusMonths(3);
        long ruleId=db.addRecurring("EXPENSE",36000,category,"הוראה עם חודשי פער",
                "כרטיס אשראי","MONTHLY",due.toString(),"","NONE",0);
        insertRecurringTransaction(ruleId,36000,category,"תשלום שכבר קושר",
                due.toString(),due.toString());
        ContentValues state=new ContentValues();
        state.put("active",0);
        state.put("pause_reason","REVIEW");
        state.put("next_due",due.plusMonths(1).toString());
        state.put("anchor_date",due.toString());
        db.getWritableDatabase().update("recurring",state,"_id=?",
                new String[]{String.valueOf(ruleId)});
        ContentValues pending=new ContentValues();
        pending.put("recurring_id",ruleId);
        pending.put("due_date",due.toString());
        pending.put("candidate_count",0);
        db.getWritableDatabase().insertOrThrow("recurring_pending_reviews",null,pending);

        db.onUpgrade(db.getWritableDatabase(),14,15);

        BudgetDb.RecurringRule upgraded=db.recurringRule(ruleId);
        assertFalse("the rule must not automatically resume while missed slots remain",upgraded.active);
        assertEquals("REVIEW",upgraded.pauseReason);
        List<BudgetDb.RecurringPendingReview> reviews=db.pendingRecurringReviews();
        assertEquals(3,reviews.size());
        assertEquals(due.plusMonths(1).toString(),reviews.get(0).dueDate);
        assertEquals(due.plusMonths(2).toString(),reviews.get(1).dueDate);
        assertEquals(due.plusMonths(3).toString(),reviews.get(2).dueDate);
        assertEquals("the next date advances beyond the queued review slots",
                due.plusMonths(4).toString(),upgraded.nextDue);
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(ruleId)})) {
            assertTrue(c.moveToFirst());
            assertEquals("migration must not create charges for unreviewed dates",1,c.getInt(0));
        }
    }


    @Test public void restoringExpiredActiveRuleQueuesEveryMissingPaymentForReview() throws Exception {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate firstDue=LocalDate.now().minusMonths(2).withDayOfMonth(10);
        LocalDate end=firstDue.plusMonths(2);
        db.setSetting("data_start_date",firstDue.toString());
        long ruleId=db.addRecurring("EXPENSE",50000,category,"שלושה תשלומים שהוחמצו",
                "הוראת קבע","MONTHLY",firstDue.toString(),end.toString(),"DATE",0);
        String backup=db.exportJson();
        db.importJson(backup);
        BudgetDb.RecurringRule restored=db.recurringRule(ruleId);
        assertFalse(restored.active);
        assertEquals("REVIEW",restored.pauseReason);
        assertEquals(end.plusMonths(1).toString(),restored.nextDue);
        List<BudgetDb.RecurringPendingReview> pending=db.pendingRecurringReviews();
        assertEquals(3,pending.size());
        assertEquals(firstDue.toString(),pending.get(0).dueDate);
        assertEquals(firstDue.plusMonths(1).toString(),pending.get(1).dueDate);
        assertEquals(end.toString(),pending.get(2).dueDate);
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(ruleId)})) {
            assertTrue(c.moveToFirst());assertEquals(0,c.getInt(0));
        }
        JSONObject legacy=new JSONObject(backup);
        legacy.put("format","budget-manager-backup-v1");legacy.put("backup_version",3);
        db.importJson(legacy.toString());
        assertEquals("older 2.8.32-style backups must recover the same missed installments",
                3,db.pendingRecurringReviewCount());
    }

    @Test public void expiredRestoreReviewMarkerSurvivesAndPreviewUsesItsDueDate() throws Exception {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate firstDue=LocalDate.now().minusMonths(2).withDayOfMonth(10);
        LocalDate finalDue=firstDue.plusMonths(2),end=finalDue;
        db.setSetting("data_start_date",firstDue.toString());
        long ruleId=db.addRecurring("EXPENSE",50000,category,"מועד אחרון לבדיקה",
                "הוראת קבע","MONTHLY",end.toString(),end.toString(),"DATE",0);
        ContentValues advanced=new ContentValues();
        advanced.put("next_due",end.plusMonths(1).toString());
        db.getWritableDatabase().update("recurring",advanced,"_id=?",
                new String[]{String.valueOf(ruleId)});
        insertRecurringTransaction(ruleId,50000,category,"תשלום ראשון",firstDue.toString(),firstDue.toString());
        insertRecurringTransaction(ruleId,50000,category,"תשלום שני",
                firstDue.plusMonths(1).toString(),firstDue.plusMonths(1).toString());
        ContentValues paused=new ContentValues();paused.put("active",0);paused.put("pause_reason","RESTORE_REVIEW");
        db.getWritableDatabase().update("recurring",paused,"_id=?",new String[]{String.valueOf(ruleId)});
        ContentValues pending=new ContentValues();pending.put("recurring_id",ruleId);
        pending.put("due_date",finalDue.toString());pending.put("candidate_count",-1);
        db.getWritableDatabase().insertOrThrow("recurring_pending_reviews",null,pending);
        String backup=db.exportJson();db.importJson(backup);
        List<BudgetDb.RecurringPendingReview> reviews=db.pendingRecurringReviews();
        assertEquals(1,reviews.size());assertTrue(reviews.get(0).restoreReview);
        BudgetDb.RecurringActivationPreview preview=db.previewRecurringActivation(ruleId);
        assertEquals(1,preview.overdueOccurrences);assertEquals(0,preview.alreadyRecordedOccurrences);
        BudgetDb.RecurringActivationResult result=db.reactivateRecurring(ruleId,true);
        assertEquals(1,result.createdOccurrences);assertTrue(result.ended);
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=? AND recurring_due=?",
                new String[]{String.valueOf(ruleId),finalDue.toString()})) {
            assertTrue(c.moveToFirst());assertEquals(1,c.getInt(0));
        }
    }

    @Test public void upgradeRepairsLegacyRestoreReviewPendingMarkerFrom232() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now().minusDays(12);
        LocalDate end=due.plusMonths(2);
        long ruleId=db.addRecurring("EXPENSE",15700,category,"מצב שחזור 2.8.32",
                "הוראת קבע","MONTHLY",due.toString(),end.toString(),"DATE",0);
        ContentValues pause=new ContentValues();
        pause.put("active",0);pause.put("pause_reason","RESTORE_REVIEW");
        db.getWritableDatabase().update("recurring",pause,"_id=?",
                new String[]{String.valueOf(ruleId)});
        ContentValues pending=new ContentValues();
        pending.put("recurring_id",ruleId);pending.put("due_date",due.toString());
        pending.put("candidate_count",0);
        db.getWritableDatabase().insertOrThrow("recurring_pending_reviews",null,pending);

        db.onUpgrade(db.getWritableDatabase(),16,17);

        List<BudgetDb.RecurringPendingReview> reviews=db.pendingRecurringReviews();
        assertEquals(1,reviews.size());
        assertTrue("the actual 2.8.32 RESTORE_REVIEW state must become a persistent restore decision",
                reviews.get(0).restoreReview);
        assertEquals("RESTORE_REVIEW",db.recurringRule(ruleId).pauseReason);
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(ruleId)})) {
            assertTrue(c.moveToFirst());
            assertEquals("migration must not create a charge",0,c.getInt(0));
        }
    }

    @Test public void legacyRestoreOfRuleWithNextDueAfterEndDoesNotCreatePhantomQuestion() throws Exception {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate firstDue=LocalDate.now().minusMonths(4).withDayOfMonth(8);
        LocalDate end=firstDue.plusMonths(1);
        LocalDate nextAfterEnd=end.plusMonths(1);
        long ruleId=db.addRecurring("EXPENSE",18500,category,"הוראה שפג תוקפה",
                "הוראת קבע","MONTHLY",firstDue.toString(),end.toString(),"DATE",0);
        ContentValues stale=new ContentValues();
        stale.put("active",0);stale.put("pause_reason","USER");
        stale.put("next_due",nextAfterEnd.toString());
        db.getWritableDatabase().update("recurring",stale,"_id=?",
                new String[]{String.valueOf(ruleId)});
        JSONObject backup=new JSONObject(db.exportJson());
        backup.put("format","budget-manager-backup-v1");
        backup.put("backup_version",3);
        backup.getJSONArray("recurring").getJSONObject(0).remove("pause_reason");

        db.importJson(backup.toString());

        assertEquals("an instruction with next_due beyond end_date must be terminal",
                "ENDED",db.recurringRule(ruleId).pauseReason);
        assertEquals("no stale restore decision should be created",0,db.pendingRecurringReviewCount());
        assertFalse(db.shouldPromptInactiveOverdueRecurringReview());
    }

    @Test public void linkedOccurrenceDoesNotResolveRestoreReviewMarkerOrResumeRule() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now().minusMonths(6);
        long ruleId=db.addRecurring("EXPENSE",19900,category,"הוראה שנתית שכבר שולמה",
                "הוראת קבע","YEARLY",due.toString(),"","NONE",0);
        insertRecurringTransaction(ruleId,19900,category,"תשלום שכבר קושר",
                due.toString(),due.toString());
        ContentValues pause=new ContentValues();
        pause.put("active",0);pause.put("pause_reason","RESTORE_REVIEW");
        db.getWritableDatabase().update("recurring",pause,"_id=?",
                new String[]{String.valueOf(ruleId)});
        ContentValues pending=new ContentValues();
        pending.put("recurring_id",ruleId);pending.put("due_date",due.toString());
        pending.put("candidate_count",-1);
        db.getWritableDatabase().insertOrThrow("recurring_pending_reviews",null,pending);

        db.onUpgrade(db.getWritableDatabase(),14,15);

        BudgetDb.RecurringRule repaired=db.recurringRule(ruleId);
        assertFalse("an already-linked payment must never resume a restore-review instruction",
                repaired.active);
        assertEquals("RESTORE_REVIEW",repaired.pauseReason);
        assertEquals("the unresolved restore date must remain unchanged",due.toString(),repaired.nextDue);
        List<BudgetDb.RecurringPendingReview> reviews=db.pendingRecurringReviews();
        assertEquals("the restore marker must remain for an explicit user decision",1,reviews.size());
        assertTrue(reviews.get(0).restoreReview);
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(ruleId)})) {
            assertTrue(c.moveToFirst());
            assertEquals("reconciliation must not create another payment",1,c.getInt(0));
        }
    }

    @Test public void restoreFromLegacyBackupShowsNoticeForQuietlyPausedOverdueRule() throws Exception {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now().minusMonths(1).withDayOfMonth(10);
        db.setSetting("data_start_date",due.toString());
        long ruleId=db.addRecurring("EXPENSE",24000,category,"הוראה ישנה מושהית",
                "הוראת קבע","MONTHLY",due.toString(),"","NONE",0);
        db.toggleRecurring(ruleId,false);
        JSONObject backup=new JSONObject(db.exportJson());
        backup.put("format","budget-manager-backup-v1");backup.put("backup_version",3);
        db.importJson(backup.toString());
        assertTrue(db.shouldPromptInactiveOverdueRecurringReview());
        assertTrue(db.inactiveOverdueRecurringReviewMessage().contains("הוראה ישנה מושהית"));
        assertFalse(db.recurringRule(ruleId).active);
    }

    @Test public void upgradeRepairsLegacyPausedPendingReviewWithoutRegisteringCharge() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now().minusDays(10);
        long ruleId=db.addRecurring("EXPENSE",12300,category,"בדיקת שדרוג ישנה",
                "הוראת קבע","MONTHLY",due.toString(),"","NONE",0);
        ContentValues pause=new ContentValues();pause.put("active",0);pause.put("pause_reason","USER");
        db.getWritableDatabase().update("recurring",pause,"_id=?",new String[]{String.valueOf(ruleId)});
        ContentValues pending=new ContentValues();pending.put("recurring_id",ruleId);
        pending.put("due_date",due.toString());pending.put("candidate_count",0);
        db.getWritableDatabase().insertOrThrow("recurring_pending_reviews",null,pending);
        db.onUpgrade(db.getWritableDatabase(),16,17);
        List<BudgetDb.RecurringPendingReview> reviews=db.pendingRecurringReviews();
        assertEquals(1,reviews.size());assertTrue(reviews.get(0).restoreReview);
        assertEquals("RESTORE_REVIEW",db.recurringRule(ruleId).pauseReason);
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(ruleId)})) {
            assertTrue(c.moveToFirst());assertEquals(0,c.getInt(0));
        }
    }


    @Test public void finalDueOnUpdateDayLinksOnlyOneExactManualPaymentAndEndsRule() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now();
        long manualId=db.addTransaction("EXPENSE",50000,category,"חשבון חשמל",
                due.toString(),"הוראת קבע");
        long ruleId=db.addRecurring("EXPENSE",50000,category,"חשבון חשמל",
                "הוראת קבע","MONTHLY",due.toString(),due.toString(),"DATE",0);

        db.processRecurring();

        BudgetDb.RecurringRule rule=db.recurringRule(ruleId);
        assertFalse("a rule whose final due date is today must end after processing",rule.active);
        assertEquals("ENDED",rule.pauseReason);
        assertEquals(due.plusMonths(1).toString(),rule.nextDue);
        assertEquals("an exact, unique same-day payment is linked rather than duplicated or left for review",
                0,db.pendingRecurringReviewCount());
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*),SUM(CASE WHEN recurring_id=? AND recurring_due=? THEN 1 ELSE 0 END),"+
                        "SUM(CASE WHEN recurring_id=0 THEN 1 ELSE 0 END) "+
                        "FROM transactions WHERE _id=?",
                new String[]{String.valueOf(ruleId),due.toString(),String.valueOf(manualId)})) {
            assertTrue(c.moveToFirst());
            assertEquals(1,c.getInt(0));
            assertEquals(1,c.getInt(1));
            assertEquals(0,c.getInt(2));
        }
    }

    @Test public void exactInstructionDescriptionTriggersReviewButDoesNotOfferChangedManualAmount() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now().minusDays(3);
        LocalDate paid=due.minusDays(3);
        long manualId=db.addTransaction("EXPENSE",80000,category,"חשבון חשמל",
                paid.toString(),"העברה בנקאית");
        long ruleId=db.addRecurring("EXPENSE",50000,category,"חשבון חשמל",
                "הוראת קבע","MONTHLY",due.toString(),"","NONE",0);

        db.processRecurring();

        List<BudgetDb.RecurringPendingReview> pending=db.pendingRecurringReviews();
        assertEquals(1,pending.size());
        assertFalse("same description holds the planned charge for review",
                pending.get(0).chargeAlreadyRegistered);
        assertEquals(due.toString(),pending.get(0).dueDate);
        assertTrue("same-description, different-amount transaction is not offered for linking",
                db.previewManualTransactionsForDue(ruleId,due.toString()).isEmpty());
        assertTrue("same description may still trigger duplicate-prevention review",
                db.isMeaningfulManualCandidate(ruleId,manualId));
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(ruleId)})) {
            assertTrue(c.moveToFirst());
            assertEquals("the planned charge remains withheld for the pending review",0,c.getInt(0));
        }
        try(Cursor rows=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id,amount FROM transactions WHERE _id=?",
                new String[]{String.valueOf(manualId)})) {
            assertTrue(rows.moveToFirst());
            assertEquals(0L,rows.getLong(0));
            assertEquals(80000L,rows.getLong(1));
        }
    }


        @Test public void weakManualMatchDoesNotBlockRecurringChargeAndCannotBeLinkedEvenWithOverride() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now();
        long manualId=db.addTransaction("EXPENSE",99100,category,"קנייה מזדמנת",
                due.toString(),"מזומן");
        long ruleId=db.addRecurring("EXPENSE",50000,category,"חשבון שירות",
                "כרטיס אשראי","MONTHLY",due.toString(),"","NONE",0);

        assertTrue(db.processRecurring());
        assertTrue(db.recurringRule(ruleId).active);
        assertEquals(0,db.pendingRecurringReviewCount());
        assertFalse(db.hasUnpostedPendingRecurringReviews(ruleId));

        assertTrue("a different-amount transaction is not shown as a link candidate",
                db.previewManualTransactionsForDue(ruleId,due.toString()).isEmpty());
        assertFalse(db.isMeaningfulManualCandidate(ruleId,manualId));

        long generatedId=db.recurringOccurrenceIdForDue(ruleId,due.toString());
        assertTrue(generatedId>0);
        for(boolean allowWeakCandidate:new boolean[]{false,true}) {
            try {
                db.linkManualTransactionToRecurring(ruleId,manualId,due.toString(),
                        generatedId,allowWeakCandidate);
                throw new AssertionError("a different amount must never be linkable");
            } catch(IllegalStateException expected) {
                assertTrue(expected.getMessage().contains("התנועה אינה מתאימה עוד"));
            }
            assertEquals(generatedId,db.recurringOccurrenceIdForDue(ruleId,due.toString()));
        }
        try(Cursor rows=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id,amount FROM transactions WHERE _id=?",
                new String[]{String.valueOf(manualId)})) {
            assertTrue(rows.moveToFirst());
            assertEquals(0L,rows.getLong(0));
            assertEquals(99100L,rows.getLong(1));
        }
        try(Cursor rows=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*),MAX(recurring_id),MAX(amount) FROM transactions "+
                        "WHERE recurring_id=? AND recurring_due=?",
                new String[]{String.valueOf(ruleId),due.toString()})) {
            assertTrue(rows.moveToFirst());
            assertEquals(1,rows.getInt(0));
            assertEquals(ruleId,rows.getLong(1));
            assertEquals(50000L,rows.getLong(2));
        }
    }


    @Test public void nonBlockingWarningCanBeResolvedByKeepingBothTransactions() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now();
        long manualId=db.addTransaction("EXPENSE",99000,category,"חשבון מים",
                due.toString(),"מזומן");
        long ruleId=db.addRecurring("EXPENSE",50000,category,"חשבון מים",
                "כרטיס אשראי","MONTHLY",due.toString(),"","NONE",0);
        db.processRecurring();

        assertFalse(db.pendingRecurringReviews().get(0).chargeAlreadyRegistered);
        db.resolvePendingRecurringReviewAsSeparate(ruleId,due.toString());
        assertEquals(0,db.pendingRecurringReviewCount());
        assertTrue(db.recurringOccurrenceIdForDue(ruleId,due.toString())>0);
        try(Cursor manual=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id FROM transactions WHERE _id=?",
                new String[]{String.valueOf(manualId)})) {
            assertTrue(manual.moveToFirst());
            assertEquals(0L,manual.getLong(0));
        }
    }

    @Test public void skippingCatchUpStillLeavesManualCandidatesForIndividualReview() {
        BudgetDb.Category expense=db.categories("EXPENSE").get(0);
        BudgetDb.Category income=db.categories("INCOME").get(0);
        LocalDate today=LocalDate.now();
        LocalDate firstDue=today.minusDays(3);
        db.addTransaction("INCOME",10000,income,"קו בסיס",
                firstDue.minusDays(1).toString(),"מזומן");
        long manualId=db.addTransaction("EXPENSE",13000,expense,"תשלום ידני",
                firstDue.toString(),"מזומן");
        long ruleId=db.addRecurring("EXPENSE",12000,expense,"חיוב יומי",
                "כרטיס אשראי","DAILY",firstDue.toString(),"","NONE",0);
        db.toggleRecurring(ruleId,false);

        BudgetDb.RecurringActivationPreview preview=db.previewRecurringActivation(ruleId);
        assertEquals(4,preview.overdueOccurrences);
        assertEquals(1,preview.manualMatches.size());
        BudgetDb.RecurringActivationResult result=db.reactivateRecurring(ruleId,false);

        assertEquals(1,result.manualMatches);
        assertEquals(3,result.skippedOccurrences);
        assertEquals(1,db.pendingRecurringReviewCount());
        assertTrue(db.recurringRule(ruleId).active);
        assertEquals(today.plusDays(1).toString(),db.recurringRule(ruleId).nextDue);
        try(Cursor manual=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id FROM transactions WHERE _id=?",
                new String[]{String.valueOf(manualId)})) {
            assertTrue(manual.moveToFirst());
            assertEquals(0L,manual.getLong(0));
        }
        try(Cursor rows=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(ruleId)})) {
            assertTrue(rows.moveToFirst());
            assertEquals(0,rows.getInt(0));
        }
    }

    @Test public void recurringCatchUpBatchRollsBackCompletelyWhenAnInsertFails() {
        BudgetDb.Category expense=db.categories("EXPENSE").get(0);
        BudgetDb.Category income=db.categories("INCOME").get(0);
        LocalDate today=LocalDate.now();
        LocalDate firstDue=today.minusDays(2);
        LocalDate failingDue=firstDue.plusDays(1);
        db.addTransaction("INCOME",10000,income,"קו בסיס",
                firstDue.minusDays(1).toString(),"מזומן");
        long ruleId=db.addRecurring("EXPENSE",12000,expense,"חיוב יומי",
                "כרטיס אשראי","DAILY",firstDue.toString(),"","NONE",0);
        db.toggleRecurring(ruleId,false);
        db.getWritableDatabase().execSQL(
                "CREATE TRIGGER force_recurring_batch_failure BEFORE INSERT ON transactions "+
                "WHEN NEW.recurring_id="+ruleId+" AND NEW.date='"+failingDue+"' "+
                "BEGIN SELECT RAISE(ABORT,'forced batch failure'); END");

        boolean failed=false;
        try {
            db.reactivateRecurring(ruleId,true);
        } catch(RuntimeException expected) {
            failed=true;
        }
        assertTrue("the injected database failure must be surfaced",failed);
        assertFalse(db.recurringRule(ruleId).active);
        assertEquals(firstDue.toString(),db.recurringRule(ruleId).nextDue);
        try(Cursor rows=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=?",
                new String[]{String.valueOf(ruleId)})) {
            assertTrue(rows.moveToFirst());
            assertEquals("all earlier inserts in the failed batch must roll back",0,rows.getInt(0));
        }
    }

    @Test public void sameAmountAndDescriptionPaidOneDayEarlyWaitsWithoutPostingAgain() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now();
        long manualId=db.addTransaction("EXPENSE",350000,category,"שכירות",
                due.minusDays(1).toString(),"העברה בנקאית");
        long ruleId=db.addRecurring("EXPENSE",350000,category,"שכירות",
                "העברה בנקאית","MONTHLY",due.toString(),"","NONE",0);

        db.processRecurring();

        assertEquals(1,db.pendingRecurringReviewCount());
        assertFalse(db.pendingRecurringReviews().get(0).chargeAlreadyRegistered);
        assertEquals(due.plusMonths(1).toString(),db.recurringRule(ruleId).nextDue);
        assertTrue(db.recurringRule(ruleId).active);
        assertEquals(0,db.recurringOccurrenceIdForDue(ruleId,due.toString()));
        assertTrue(db.isMeaningfulManualCandidate(ruleId,manualId));

        db.linkManualTransactionToRecurring(ruleId,manualId,due.toString(),0);
        assertEquals(0,db.pendingRecurringReviewCount());
        assertEquals(manualId,db.recurringOccurrenceIdForDue(ruleId,due.toString()));
        try(Cursor rows=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=? AND recurring_due=?",
                new String[]{String.valueOf(ruleId),due.toString()})) {
            assertTrue(rows.moveToFirst());
            assertEquals(1,rows.getInt(0));
        }
    }

    @Test public void paymentOnDueDateProcessedTheNextDayDoesNotCreateSecondCharge() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now().minusDays(1);
        long manualId=db.addTransaction("EXPENSE",350000,category,"שכירות",
                due.toString(),"העברה בנקאית");
        long ruleId=db.addRecurring("EXPENSE",350000,category,"שכירות",
                "העברה בנקאית","MONTHLY",due.toString(),"","NONE",0);

        db.processRecurring();

        assertEquals(1,db.pendingRecurringReviewCount());
        assertFalse(db.pendingRecurringReviews().get(0).chargeAlreadyRegistered);
        assertEquals(0,db.recurringOccurrenceIdForDue(ruleId,due.toString()));
        assertEquals(1,db.previewManualTransactionsForDue(ruleId,due.toString()).stream()
                .filter(m->m.transactionId==manualId).count());
    }

    @Test public void unrelatedSameCategoryPurchaseDoesNotCreateWarningOrBlockEdit() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now();
        db.addTransaction("EXPENSE",4000,category,"קפה",
                due.minusDays(10).toString(),"מזומן");
        long ruleId=db.addRecurring("EXPENSE",350000,category,"שכירות",
                "העברה בנקאית","MONTHLY",due.toString(),"","NONE",0);

        db.processRecurring();

        assertEquals(0,db.pendingRecurringReviewCount());
        assertFalse(db.hasUnpostedPendingRecurringReviews(ruleId));
        try(Cursor rows=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=? AND recurring_due=?",
                new String[]{String.valueOf(ruleId),due.toString()})) {
            assertTrue(rows.moveToFirst());
            assertEquals(1,rows.getInt(0));
        }
        db.updateRecurring(ruleId,"EXPENSE",355000,category,"שכירות מעודכנת",
                "העברה בנקאית","MONTHLY",db.recurringRule(ruleId).nextDue,"","NONE",0);
        assertEquals(355000L,db.recurringRule(ruleId).amount);
    }

    @Test public void weakManualTransactionsDoNotBlockCatchUpAndDoNotInflateReviewDueCount() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate today=LocalDate.now();
        LocalDate firstDue=today.minusMonths(5).withDayOfMonth(1);
        long ruleId=db.addRecurring("EXPENSE",10000,category,"חיוב חודשי",
                "כרטיס אשראי","MONTHLY",firstDue.toString(),"","NONE",0);
        db.toggleRecurring(ruleId,false);

        for(int month=0;month<6;month++) {
            LocalDate due=firstDue.plusMonths(month);
            int count=month==5?3:4;
            for(int day=1;day<=count;day++)
                db.addTransaction("EXPENSE",300,category,"קפה "+month+"-"+day,
                        due.minusDays(day).toString(),"מזומן");
        }

        BudgetDb.RecurringActivationPreview preview=db.previewRecurringActivation(ruleId);
        assertEquals(6,preview.overdueOccurrences);
        assertEquals(6,preview.missingOccurrences);
        assertEquals(0,preview.manualReviewDueCount);
        assertTrue(preview.manualMatches.isEmpty());
        assertEquals(60000L,preview.missingTotalAmount);

        BudgetDb.RecurringActivationResult result=db.reactivateRecurring(ruleId,true);
        assertEquals(6,result.createdOccurrences);
        assertEquals(0,result.manualMatches);
        assertEquals(0,db.pendingRecurringReviewCount());
    }

    @Test public void activationCountsDistinctDueDatesWhenSeveralManualCandidatesExistForEach() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate today=LocalDate.now();
        LocalDate firstDue=today.minusMonths(5).withDayOfMonth(1);
        long ruleId=db.addRecurring("EXPENSE",10000,category,"חיוב חודשי",
                "כרטיס אשראי","MONTHLY",firstDue.toString(),"","NONE",0);
        db.toggleRecurring(ruleId,false);
        for(int month=0;month<6;month++) {
            LocalDate due=firstDue.plusMonths(month);
            for(int day=1;day<=3;day++)
                db.addTransaction("EXPENSE",10000,category,"תשלום ידני "+month+"-"+day,
                        due.minusDays(day).toString(),"מזומן");
        }

        BudgetDb.RecurringActivationPreview preview=db.previewRecurringActivation(ruleId);
        assertEquals(6,preview.overdueOccurrences);
        assertEquals(6,preview.manualReviewDueCount);
        assertEquals(18,preview.manualMatches.size());
        assertEquals(0,preview.missingOccurrences);
        assertEquals(0L,preview.missingTotalAmount);
    }

    @Test public void editingRuleIsAllowedWhenOnlyPostedReviewWarningsRemain() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now().minusDays(1);
        long ruleId=db.addRecurring("EXPENSE",10000,category,"הוראה עם חיוב קיים",
                "כרטיס אשראי","MONTHLY",due.toString(),"","NONE",0);
        insertRecurringTransaction(ruleId,10000,category,"חיוב שכבר נרשם",
                due.toString(),due.toString());
        ContentValues pending=new ContentValues();
        pending.put("recurring_id",ruleId);pending.put("due_date",due.toString());
        pending.put("candidate_count",1);
        db.getWritableDatabase().insertOrThrow("recurring_pending_reviews",null,pending);

        assertTrue(db.hasPendingRecurringReviews(ruleId));
        assertFalse(db.hasUnpostedPendingRecurringReviews(ruleId));
        db.updateRecurring(ruleId,"EXPENSE",11000,category,"עדכון מותר",
                "כרטיס אשראי","MONTHLY",db.recurringRule(ruleId).nextDue,"","NONE",0);
        assertEquals(11000L,db.recurringRule(ruleId).amount);
        assertEquals(1,db.pendingRecurringReviewCount());
    }

    @Test public void finalOccurrenceOnEndDateTodayIsProcessedBeforeRuleEnds() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate today=LocalDate.now();
        long ruleId=db.addRecurring("EXPENSE",7500,category,"חיוב אחרון היום",
                "כרטיס אשראי","DAILY",today.toString(),today.toString(),"DATE",0);

        db.close();
        db=new BudgetDb(context);
        db.getWritableDatabase();

        assertTrue(db.recurringRule(ruleId).active);
        assertTrue(db.processRecurring());
        assertFalse(db.recurringRule(ruleId).active);
        assertEquals("ENDED",db.recurringRule(ruleId).pauseReason);
        try(Cursor rows=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=? AND recurring_due=?",
                new String[]{String.valueOf(ruleId),today.toString()})) {
            assertTrue(rows.moveToFirst());
            assertEquals(1,rows.getInt(0));
        }
    }

    @Test public void pendingReviewStatusTextReflectsPausedInstruction() {
        BudgetDb.RecurringPendingReview paused=new BudgetDb.RecurringPendingReview(
                1,LocalDate.now().toString(),10000,"דיור","שכירות","MONTHLY",false,false,false);
        String message=MainActivity.pendingRecurringDecisionStatusText(paused);
        assertTrue(message.contains("ההוראה מושהית"));
        assertTrue(message.contains("אפשר להפעיל את ההוראה"));
        assertTrue(message.contains("ההחלטה על התנועה הידנית תישאר פתוחה"));
        assertFalse(message.contains("לפני חידושה"));
        assertFalse(message.contains("ההוראה ממשיכה לפעול"));
    }

    @Test public void mixedHomeSummarySeparatesPostedAndUnpostedRecurringCharges() {
        LocalDate due=LocalDate.now();
        List<BudgetDb.RecurringPendingReview> items=java.util.Arrays.asList(
                new BudgetDb.RecurringPendingReview(1,due.toString(),10000,"דיור","שכירות","MONTHLY",true,false,true),
                new BudgetDb.RecurringPendingReview(2,due.toString(),2000,"מים","מים","MONTHLY",false,false,false),
                new BudgetDb.RecurringPendingReview(3,due.toString(),3000,"חשמל","חשמל","MONTHLY",true,false,false),
                new BudgetDb.RecurringPendingReview(4,due.toString(),4000,"ארנונה","ארנונה","MONTHLY",false,false,false),
                new BudgetDb.RecurringPendingReview(5,due.toString(),5000,"גן","גן","MONTHLY",true,false,false),
                new BudgetDb.RecurringPendingReview(6,due.toString(),6000,"ביטוח","ביטוח","MONTHLY",true,false,false),
                new BudgetDb.RecurringPendingReview(7,due.toString(),7000,"רכב","רכב","MONTHLY",false,false,false));
        String summary=MainActivity.buildRecurringReviewSummaryText(items);
        assertTrue(summary.contains("החלטות שממתינות: 7"));
        assertTrue(summary.contains("חיובים שכבר נרשמו: 1"));
        assertTrue(summary.contains("חיובים שעדיין לא נרשמו: 6"));
        assertTrue(summary.contains("הוראות מושהות: 3"));
    }

    @Test public void variableRent3700Against3500IsNotOfferedOrLinkable() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now();
        long manualId=db.addTransaction("EXPENSE",370000,category,"שכר דירה ששולם",
                due.minusDays(2).toString(),"העברה בנקאית");
        long ruleId=db.addRecurring("EXPENSE",350000,category,"rent",
                "כרטיס אשראי","MONTHLY",due.toString(),"","NONE",0);

        db.processRecurring();

        assertEquals(0,db.pendingRecurringReviewCount());
        long generatedId=db.recurringOccurrenceIdForDue(ruleId,due.toString());
        assertTrue(generatedId>0);
        assertFalse(db.isMeaningfulManualCandidate(ruleId,manualId));
        assertTrue("different-amount rows must not appear as manual link candidates",
                db.previewManualTransactionsForDue(ruleId,due.toString()).isEmpty());
        try {
            db.linkManualTransactionToRecurring(ruleId,manualId,due.toString(),generatedId,true);
            throw new AssertionError("even explicit weak-match confirmation must not link a different amount");
        } catch(IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("התנועה אינה מתאימה עוד"));
        }
        assertEquals(generatedId,db.recurringOccurrenceIdForDue(ruleId,due.toString()));
        try(Cursor rows=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id,amount FROM transactions WHERE _id=?",
                new String[]{String.valueOf(manualId)})) {
            assertTrue(rows.moveToFirst());
            assertEquals(0L,rows.getLong(0));
            assertEquals(370000L,rows.getLong(1));
        }
    }

    @Test public void variableElectricity420Against300IsNotOfferedOrLinkable() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now();
        long manualId=db.addTransaction("EXPENSE",42000,category,"חשבון חשמל",
                due.minusDays(2).toString(),"הוראת קבע");
        long ruleId=db.addRecurring("EXPENSE",30000,category,"חשמל",
                "כרטיס אשראי","MONTHLY",due.toString(),"","NONE",0);

        db.processRecurring();

        long generatedId=db.recurringOccurrenceIdForDue(ruleId,due.toString());
        assertTrue(generatedId>0);
        assertFalse(db.isMeaningfulManualCandidate(ruleId,manualId));
        assertTrue(db.previewManualTransactionsForDue(ruleId,due.toString()).isEmpty());
        try {
            db.linkManualTransactionToRecurring(ruleId,manualId,due.toString(),generatedId,true);
            throw new AssertionError("a different electricity bill amount must not be linkable");
        } catch(IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("התנועה אינה מתאימה עוד"));
        }
        assertEquals(generatedId,db.recurringOccurrenceIdForDue(ruleId,due.toString()));
        try(Cursor rows=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id,amount FROM transactions WHERE _id=?",
                new String[]{String.valueOf(manualId)})) {
            assertTrue(rows.moveToFirst());
            assertEquals(0L,rows.getLong(0));
            assertEquals(42000L,rows.getLong(1));
        }
    }

    @Test public void manualLinkConfirmationDisplaysBothAmountsAndDifferenceForWeakCandidate() {
        String message=MainActivity.buildManualRecurringLinkAmountsText(350000,370000,false);
        assertTrue(message.contains("3,500.00 ₪"));
        assertTrue(message.contains("3,700.00 ₪"));
        assertTrue(message.contains("200.00 ₪"));
        assertTrue(message.contains("התאמה חלשה"));
        assertEquals("התאמה חלשה — נדרש אישור מפורש",
                MainActivity.manualCandidateStrengthLabel(false));
        assertEquals("התאמה אפשרית",MainActivity.manualCandidateStrengthLabel(true));
    }

    @Test public void endedRecurringInstructionDoesNotSuggestReactivation() {
        BudgetDb.RecurringPendingReview ended=new BudgetDb.RecurringPendingReview(
                1,LocalDate.now().toString(),380000,"דיור","שכירות","MONTHLY",false,false,false);
        String message=MainActivity.pendingRecurringDecisionStatusText(ended,true);
        assertTrue(message.contains("ההוראה הסתיימה"));
        assertTrue(message.contains("ההחלטה לגבי המועד האחרון עדיין פתוחה"));
        assertTrue(message.contains("אין צורך להפעיל מחדש את ההוראה"));
        assertFalse(message.contains("אפשר להפעיל את ההוראה"));
    }

    @Test public void replacementConfirmationUsesTheExistingTransactionAmount() {
        String message=MainActivity.buildRecurringReplacementConfirmationText("₪3,500.00");
        assertTrue(message.contains("₪3,500.00"));
        assertFalse(message.contains("₪3,800.00"));
    }

    @Test public void transactionAmountLookupReadsTheExistingRecurringRowNotTheUpdatedRuleAmount() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now();
        long ruleId=db.addRecurring("EXPENSE",380000,category,"rent",
                "כרטיס אשראי","MONTHLY",due.toString(),"","NONE",0);
        insertRecurringTransaction(ruleId,350000,category,"חיוב קודם בסכום המקורי",
                due.toString(),due.toString());
        long existingId=db.recurringOccurrenceIdForDue(ruleId,due.toString());
        assertTrue(existingId>0);
        assertEquals(350000L,db.transactionAmountById(existingId));
    }

    @Test public void restoredPausedReviewCountsDistinctDueDatesNotCandidateRows() {
        String due=LocalDate.now().toString();
        BudgetDb.ManualOccurrenceMatch row=new BudgetDb.ManualOccurrenceMatch(
                1,due,10000,"תשלום ידני",due);
        BudgetDb.RecurringActivationPreview preview=new BudgetDb.RecurringActivationPreview(
                6,0,0,6,java.util.Collections.nCopies(18,row),0,due);
        String text=MainActivity.restoredPausedReviewManualDueCountText(preview);
        assertTrue(text.contains("6"));
        assertFalse(text.contains("18"));
    }

    @Test public void sameDayManualPaymentIsNotAutoLinkedWhenAnotherRuleCanClaimIt() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now();
        db.addTransaction("EXPENSE",50000,category,"חשבון חשמל",
                due.toString(),"הוראת קבע");
        long firstRule=db.addRecurring("EXPENSE",50000,category,"חשבון חשמל",
                "הוראת קבע","MONTHLY",due.toString(),"","NONE",0);
        long secondRule=db.addRecurring("EXPENSE",50000,category,"חשבון חשמל",
                "הוראת קבע","MONTHLY",due.toString(),"","NONE",0);

        db.processRecurring();

        assertEquals(2,db.pendingRecurringReviewCount());
        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id IN (?,?)",
                new String[]{String.valueOf(firstRule),String.valueOf(secondRule)})) {
            assertTrue(c.moveToFirst());
            assertEquals("one shared manual payment must not generate two scheduled charges",0,c.getInt(0));
        }
        for(BudgetDb.RecurringPendingReview review:db.pendingRecurringReviews())
            assertFalse(review.chargeAlreadyRegistered);
    }

    @Test public void transactionSummaryFiltersMatchTheSelectedTransactionType() {
        LocalDate today=LocalDate.now();
        String start=today.minusDays(5).toString(),end=today.toString();
        db.setDataStartDate(start);
        BudgetDb.Category incomeCategory=db.categories("INCOME").get(0);
        BudgetDb.Category expenseCategory=db.categories("EXPENSE").get(0);
        db.addTransaction("INCOME",120000,incomeCategory,"הכנסה לסיכום",today.toString(),"העברה בנקאית");
        db.addTransaction("EXPENSE",30000,expenseCategory,"הוצאה ראשונה",today.toString(),"מזומן");
        db.addTransaction("EXPENSE",15000,expenseCategory,"הוצאה שנייה",today.minusDays(1).toString(),"מזומן");

        BudgetDb.TransactionListSummary all=db.transactionListSummary("","ALL",start,end);
        BudgetDb.TransactionListSummary income=db.transactionListSummary("","INCOME",start,end);
        BudgetDb.TransactionListSummary expense=db.transactionListSummary("","EXPENSE",start,end);
        assertEquals(3L,all.count);
        assertEquals(120000L,all.incomeTotal);
        assertEquals(45000L,all.expenseTotal);
        assertEquals(1L,income.count);
        assertEquals(120000L,income.incomeTotal);
        assertEquals(0L,income.expenseTotal);
        assertEquals(2L,expense.count);
        assertEquals(0L,expense.incomeTotal);
        assertEquals(45000L,expense.expenseTotal);

        List<BudgetDb.TransactionRecord> incomeRows=db.transactions("","INCOME",start,end,50,0);
        List<BudgetDb.TransactionRecord> expenseRows=db.transactions("","EXPENSE",start,end,50,0);
        assertEquals(1,incomeRows.size());
        assertTrue(incomeRows.stream().allMatch(row->"INCOME".equals(row.type)));
        assertEquals(2,expenseRows.size());
        assertTrue(expenseRows.stream().allMatch(row->"EXPENSE".equals(row.type)));

        assertEquals("סך ההכנסות: ",MainActivity.transactionSummaryTitle("INCOME"));
        assertEquals("סך ההוצאות: ",MainActivity.transactionSummaryTitle("EXPENSE"));
        assertEquals("סך התנועות (הכנסות + הוצאות): ",MainActivity.transactionSummaryTitle("ALL"));
        assertEquals(120000L,MainActivity.transactionSummaryTotal("INCOME",income));
        assertEquals(45000L,MainActivity.transactionSummaryTotal("EXPENSE",expense));
        assertEquals(165000L,MainActivity.transactionSummaryTotal("ALL",all));
    }

    @Test public void manualLinkSuggestionsAndLinkApiRequireAnExactAmount() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate due=LocalDate.now();
        long differentAmountSameDescription=db.addTransaction("EXPENSE",370000,category,"שכירות",
                due.minusDays(1).toString(),"העברה בנקאית");
        long exactAmountDifferentDescription=db.addTransaction("EXPENSE",350000,category,"תשלום בפועל",
                due.minusDays(2).toString(),"העברה בנקאית");
        long ruleId=db.addRecurring("EXPENSE",350000,category,"שכירות",
                "העברה בנקאית","MONTHLY",due.toString(),"","NONE",0);

        List<BudgetDb.ManualOccurrenceMatch> dueCandidates=
                db.previewManualTransactionsForDue(ruleId,due.toString());
        assertEquals(1,dueCandidates.size());
        assertEquals(exactAmountDifferentDescription,dueCandidates.get(0).transactionId);
        assertEquals(350000L,dueCandidates.get(0).amount);
        assertTrue(dueCandidates.get(0).amountExact);

        List<BudgetDb.ManualOccurrenceMatch> newRuleCandidates=
                db.previewManualTransactionsForNewRecurring("EXPENSE",350000,category,
                        due.toString(),"MONTHLY","שכירות","העברה בנקאית");
        assertEquals(1,newRuleCandidates.size());
        assertEquals(exactAmountDifferentDescription,newRuleCandidates.get(0).transactionId);

        try {
            db.linkManualTransactionToRecurring(ruleId,differentAmountSameDescription,due.toString(),0,true);
            throw new AssertionError("a same-description transaction with a different amount must not be linked");
        } catch(IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("התנועה אינה מתאימה עוד"));
        }
        try(Cursor rows=db.getReadableDatabase().rawQuery(
                "SELECT recurring_id,amount FROM transactions WHERE _id=?",
                new String[]{String.valueOf(differentAmountSameDescription)})) {
            assertTrue(rows.moveToFirst());
            assertEquals(0L,rows.getLong(0));
            assertEquals(370000L,rows.getLong(1));
        }

        db.linkManualTransactionToRecurring(ruleId,exactAmountDifferentDescription,due.toString(),0,false);
        assertEquals(exactAmountDifferentDescription,db.recurringOccurrenceIdForDue(ruleId,due.toString()));
    }

    @Test public void transactionPagesAreOrderedAndWholeResultSummaryIncludesEveryMatch() {
        LocalDate today=LocalDate.now();
        String start=today.minusDays(20).toString();
        String end=today.toString();
        db.setDataStartDate(start);
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        for(int i=0;i<6;i++) {
            db.addTransaction("EXPENSE",1000L*(i+1),category,"עמוד "+i,
                    today.minusDays(i).toString(),"מזומן");
        }

        List<BudgetDb.TransactionRecord> firstPage=db.transactions("", "ALL",start,end,2,0);
        List<BudgetDb.TransactionRecord> secondPage=db.transactions("", "ALL",start,end,2,2);
        BudgetDb.TransactionListSummary summary=db.transactionListSummary("", "ALL",start,end);

        assertEquals(2,firstPage.size());
        assertEquals(2,secondPage.size());
        assertEquals("עמוד 0",firstPage.get(0).note);
        assertEquals("עמוד 1",firstPage.get(1).note);
        assertEquals("עמוד 2",secondPage.get(0).note);
        assertEquals(6L,summary.count);
        assertEquals(0L,summary.incomeTotal);
        assertEquals(21000L,summary.expenseTotal);
        assertEquals(1,db.transactions("עמוד 4","ALL",start,end,50,0).size());
    }

    @Test public void deletedAndRecreatedCategoryWithSameNameIsShownAsOneStatisticsCategory() {
        LocalDate today=LocalDate.now();
        String start=today.minusDays(10).toString();
        db.setDataStartDate(start);
        String categoryName="קטגוריה שנמחקה ונוצרה מחדש";
        long deletedId=db.addCategory(categoryName,"📦","EXPENSE",0,0,0);
        BudgetDb.Category deleted=findCategory(deletedId);
        db.addTransaction("EXPENSE",12500,deleted,"הוצאה היסטורית",
                today.minusDays(1).toString(),"מזומן");
        db.deleteCategory(deletedId);

        long recreatedId=db.addCategory(categoryName,"🧾","EXPENSE",0,0,0);
        BudgetDb.Category recreated=findCategory(recreatedId);
        db.addTransaction("EXPENSE",27500,recreated,"הוצאה חדשה",
                today.toString(),"מזומן");

        List<BudgetDb.CategoryTotal> totals=db.categoryTotalsIncludingRecurringForecast(
                start,today.toString(),"EXPENSE");

        assertEquals(1,totals.size());
        assertEquals(categoryName,totals.get(0).name);
        assertEquals(recreatedId,totals.get(0).categoryId);
        assertEquals("🧾",totals.get(0).icon);
        assertEquals(40000L,totals.get(0).total);
    }

}
