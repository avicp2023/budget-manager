package com.avicp2023.budgetmanager;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.time.LocalDate;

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
        db.deleteRecurring(oldRecurringId);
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

    @Test public void firstOverdueRecurringChargeIsRecordedWithoutTransactionHistory() {
        BudgetDb.Category category=db.categories("EXPENSE").get(0);
        LocalDate firstDue=LocalDate.now().minusDays(2);
        long recurringId=db.addRecurring("EXPENSE",12000,category,"חיוב ראשון",
                "כרטיס אשראי","DAILY",firstDue.toString(),"","NONE",0);

        db.processRecurring();

        try(Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM transactions WHERE recurring_id=? AND recurring_due<=?",
                new String[]{String.valueOf(recurringId),LocalDate.now().toString()})) {
            assertTrue(c.moveToFirst());
            assertTrue("the first overdue due date must be recorded",c.getInt(0)>=1);
        }
        assertFalse(db.getSetting("data_start_date","").trim().isEmpty());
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
}
