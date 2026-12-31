package com.avicp2023.budgetmanager;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.DatePickerDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Build;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.Window;
import android.util.Base64;
import android.widget.*;

import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.time.temporal.ChronoUnit;

public class MainActivity extends Activity {
    private BudgetDb db;
    private PinSecurity pinSecurity;
    private LinearLayout root, pageHost, bottomBar;
    private int currentTab = 0;
    private int statisticsPeriod = 2;
    private boolean activityReady = false;
    private boolean lockOnResume = false;
    private boolean locked = false;
    private boolean categoryTransactionsOpen = false;
    private boolean recurringManagementOpen = false;
    private boolean upcomingRecurringOpen = false;
    private boolean categoryManagementOpen = false;
    private String categorySearchText = "";
    private String recurringSearchText = "";
    private long categoryDetailId = -1;
    private String categoryDetailName = "";
    private String categoryDetailIcon = "📦";
    private String categoryDetailType = "EXPENSE";
    private int categoryDetailPeriod = 2;
    private String detailPaymentMethod = null;
    private boolean detailAggregateTypeMode = false;
    private static final int REQ_BACKUP = 7101, REQ_CSV = 7102, REQ_RESTORE = 7103, REQ_CATEGORY_ICON = 7104, REQ_EXCEL = 7105;
    private LocalDate[] pendingExcelMonthRange;
    private LocalDate[] pendingExcelYearRange;
    private Uri pendingFileUri;
    private int pendingFileRequestCode=-1;
    private int pendingFileGrantFlags=0;
    private boolean fileIoRunning=false;
    private Dialog fileIoProgressDialog;
    private String pendingFileOperationError;
    private boolean pendingRenderAfterFileRestore=false;
    private String pendingImportedCategoryIcon;
    private String[] pendingCategoryIcon;
    private FrameLayout pendingCategoryIconPreview;
    private final String[] emojiOptions = {"🛒","🧺","🍽️","🍎","🥦","🍞","🥩","☕","🏠","🏢","🛋️","🛏️","🚿","🚰","🧹","💡","🔌","🚗","🚕","🚌","🚆","⛽","🚲","🅿️","✈️","🏨","🧳","🩺","💊","🦷","🏥","👕","👟","🧸","🐶","🐱","🐾","📚","🎓","💼","📱","💻","🌐","📞","🎧","🎮","🎨","🎵","⚽","🏋️","🏊","🎬","🎁","💐","🏦","💳","💸","📈","🛡️","📦","🛠️","🧰","📶"};
    private final String[] paymentOptions = {"מזומן","כרטיס אשראי","העברה בנקאית","הוראת קבע","אחר"};
    private final String[] frequencyLabels = {"חודשי","שבועי","אחת לחודשיים","שנתי","יומי"};
    private final String[] frequencyCodes = {"MONTHLY","WEEKLY","BIMONTHLY","YEARLY","DAILY"};
    private interface FormSaveAction { boolean save(); }
    private interface AsyncFormSaveCompletion { void complete(boolean success); }
    private interface AsyncFormSaveAction { void save(AsyncFormSaveCompletion completion); }
    private interface FileIoTask<T> { T run() throws Exception; }
    private interface FileIoCompletion<T> { void complete(T result); }
    private final List<Dialog> trackedDialogs = new ArrayList<>();
    private boolean restoreTrackedDialogsAfterUnlock = false;
    private final AtomicBoolean recurringProcessing = new AtomicBoolean(false);
    private final Map<Long,BudgetDb.RecurringRule> recurringRuleCache = new LinkedHashMap<>();
    private String transactionSearchText="";
    private int transactionFilterPosition=0;
    private int transactionPeriodPosition=0;
    private int transactionListScrollY=0;
    private static final int TRANSACTION_PAGE_SIZE=50;
    private int transactionVisibleLimit=TRANSACTION_PAGE_SIZE;
    private ScrollView transactionListScroll;

    private void processRecurringInBackground() {
        if(db==null||!recurringProcessing.compareAndSet(false,true))return;
        Thread worker=new Thread(()->{
            try { db.processRecurring(); }
            catch(Exception error) { android.util.Log.e("BudgetManager","Background recurring processing failed",error); }
            finally {
                recurringProcessing.set(false);
                final boolean reviewPending=db!=null&&db.shouldPromptRecurringClockReview();
                final boolean repairReviewPending=db!=null&&db.shouldPromptRecurringRepairReview();
                final boolean dataStartReviewPending=db!=null&&db.shouldPromptRecurringDataStartReview();
                final boolean legacyInactiveReviewPending=db!=null&&db.shouldPromptInactiveOverdueRecurringReview();
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed()||locked)return;
                    if(root!=null)render();
                    if(reviewPending)showRecurringClockReviewDialog();
                    else if(repairReviewPending)showRecurringRepairReviewDialog();
                    else if(dataStartReviewPending)showRecurringDataStartReviewDialog();
                    else if(legacyInactiveReviewPending)showLegacyInactiveOverdueRulesReviewDialog();
                });
            }
        },"budget-recurring-processing");
        worker.start();
    }

    private boolean clockReviewDialogVisible=false;
    private void showRecurringClockReviewDialog() {
        if(clockReviewDialogVisible||locked||isFinishing()||isDestroyed()||db==null||
                !db.shouldPromptRecurringClockReview())return;
        clockReviewDialogVisible=true;
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("בדיקת תאריך המכשיר")
                .setMessage(db.recurringClockReviewMessage())
                .setNegativeButton("לא עכשיו",(d,w)->db.dismissRecurringClockReviewForToday())
                .setPositiveButton("התאריך נכון — המשך",(d,w)->{
                    db.confirmRecurringClockReview();processRecurringInBackground();
                }).create();
        trackDialog(dialog,()->{
            clockReviewDialogVisible=false;
            if(isFinishing()||isDestroyed()||locked||db==null)return;
            if(db.shouldPromptRecurringRepairReview())showRecurringRepairReviewDialog();
            else if(db.shouldPromptRecurringDataStartReview())showRecurringDataStartReviewDialog();
            else if(db.shouldPromptInactiveOverdueRecurringReview())showLegacyInactiveOverdueRulesReviewDialog();
        });
        dialog.show();
    }

    private boolean recurringRepairReviewDialogVisible=false;
    private void showRecurringRepairReviewDialog() {
        if(recurringRepairReviewDialogVisible||locked||isFinishing()||isDestroyed()||db==null||
                !db.shouldPromptRecurringRepairReview())return;
        recurringRepairReviewDialogVisible=true;
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("נדרשת בדיקת הוראה מחזורית")
                .setMessage(db.recurringRepairReviewMessage())
                .setPositiveButton("הבנתי",(d,w)->db.acknowledgeRecurringRepairReview())
                .create();
        trackDialog(dialog,()->{
            recurringRepairReviewDialogVisible=false;
            if(isFinishing()||isDestroyed()||locked||db==null)return;
            if(db.shouldPromptRecurringDataStartReview())showRecurringDataStartReviewDialog();
            else if(db.shouldPromptInactiveOverdueRecurringReview())showLegacyInactiveOverdueRulesReviewDialog();
        });
        dialog.show();
    }


    private boolean recurringDataStartReviewDialogVisible=false;
    private void showRecurringDataStartReviewDialog() {
        if(recurringDataStartReviewDialogVisible||locked||isFinishing()||isDestroyed()||db==null||
                !db.shouldPromptRecurringDataStartReview())return;
        recurringDataStartReviewDialogVisible=true;
        AlertDialog dialog=new AlertDialog.Builder(this)
                .setTitle("מועדי חיוב לפני תחילת הנתונים")
                .setMessage(db.recurringDataStartReviewMessage())
                .setCancelable(false)
                .setPositiveButton("הבנתי",(d,w)->db.acknowledgeRecurringDataStartReview())
                .create();
        trackDialog(dialog,()->{
            recurringDataStartReviewDialogVisible=false;
            if(isFinishing()||isDestroyed()||locked||db==null)return;
            if(db.shouldPromptInactiveOverdueRecurringReview())showLegacyInactiveOverdueRulesReviewDialog();
        });
        dialog.show();
    }

    private boolean legacyInactiveOverdueReviewDialogVisible=false;
    private void showLegacyInactiveOverdueRulesReviewDialog() {
        if(legacyInactiveOverdueReviewDialogVisible||locked||isFinishing()||isDestroyed()||db==null||
                !db.shouldPromptInactiveOverdueRecurringReview())return;
        legacyInactiveOverdueReviewDialogVisible=true;
        AlertDialog dialog=new AlertDialog.Builder(this)
                .setTitle("בדיקת הוראות מחזוריות מושהות")
                .setMessage(db.inactiveOverdueRecurringReviewMessage())
                .setCancelable(false)
                .setPositiveButton("הבנתי",(d,w)->db.acknowledgeInactiveOverdueRecurringReview())
                .create();
        trackDialog(dialog,()->legacyInactiveOverdueReviewDialogVisible=false);
        dialog.show();
    }

    private void trackDialog(Dialog dialog) { trackDialog(dialog,null); }
    private void trackDialog(Dialog dialog,Runnable afterDismiss) {
        if(pinSecurity!=null&&pinSecurity.isEnabled()&&dialog.getWindow()!=null)
            dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if(!trackedDialogs.contains(dialog))trackedDialogs.add(dialog);
        dialog.setOnDismissListener(ignored->{
            trackedDialogs.remove(dialog);
            if(afterDismiss!=null)afterDismiss.run();
        });
    }

    private void showTrackedAlert(AlertDialog dialog) {
        trackDialog(dialog);
        dialog.show();
    }

    private void hideTrackedDialogsForLock() {
        restoreTrackedDialogsAfterUnlock=false;
        for(Dialog dialog:new ArrayList<>(trackedDialogs)) {
            if(dialog.isShowing()) {
                dialog.hide();
                restoreTrackedDialogsAfterUnlock=true;
            }
        }
    }

    private void restoreTrackedDialogsAfterUnlock() {
        if(isFinishing()||isDestroyed()||!restoreTrackedDialogsAfterUnlock)return;
        restoreTrackedDialogsAfterUnlock=false;
        // Dialog.isShowing() may remain true after hide() on Android 8–9.
        // Calling show() restores the hidden decor view on these versions.
        for(Dialog dialog:new ArrayList<>(trackedDialogs)) {
            if(isFinishing()||isDestroyed())return;
            if(dialog.getWindow()!=null) {
                try { dialog.show(); } catch(RuntimeException invalidWindow) {
                    trackedDialogs.remove(dialog);
                }
            }
        }
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if(state!=null) {
            pendingFileUri=state.getParcelable("pending_file_uri");
            pendingFileRequestCode=state.getInt("pending_file_request_code",-1);
            pendingFileGrantFlags=state.getInt("pending_file_grant_flags",0);
            String monthStart=state.getString("pending_excel_month_start");
            String monthEnd=state.getString("pending_excel_month_end");
            String yearStart=state.getString("pending_excel_year_start");
            String yearEnd=state.getString("pending_excel_year_end");
            try {
                if(monthStart!=null&&monthEnd!=null)
                    pendingExcelMonthRange=new LocalDate[]{LocalDate.parse(monthStart),LocalDate.parse(monthEnd)};
                if(yearStart!=null&&yearEnd!=null)
                    pendingExcelYearRange=new LocalDate[]{LocalDate.parse(yearStart),LocalDate.parse(yearEnd)};
            } catch(Exception invalidSavedRange) {
                pendingExcelMonthRange=null;pendingExcelYearRange=null;
            }
            pendingImportedCategoryIcon=state.getString("pending_imported_category_icon");
        }
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        getWindow().setStatusBarColor(Color.rgb(18,45,86));
        getWindow().setNavigationBarColor(Color.rgb(255,255,255));
        getWindow().getDecorView().setSystemUiVisibility(Build.VERSION.SDK_INT>=35
                ?View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
                :View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        db = new BudgetDb(this);
        pinSecurity = new PinSecurity(this);
        activityReady = true;
        if (pinSecurity.isEnabled() && (pendingFileUri!=null||
                pinSecurity.shouldLockNow(android.os.SystemClock.elapsedRealtime()))) {
            showPinLockScreen();
        } else {
            openMainApp();
        }
        processRecurringInBackground();
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        if(pendingFileUri!=null&&pendingFileRequestCode>=0) {
            outState.putParcelable("pending_file_uri",pendingFileUri);
            outState.putInt("pending_file_request_code",pendingFileRequestCode);
            outState.putInt("pending_file_grant_flags",pendingFileGrantFlags);
        }
        if(pendingExcelMonthRange!=null&&pendingExcelMonthRange.length==2) {
            outState.putString("pending_excel_month_start",pendingExcelMonthRange[0].toString());
            outState.putString("pending_excel_month_end",pendingExcelMonthRange[1].toString());
        }
        if(pendingExcelYearRange!=null&&pendingExcelYearRange.length==2) {
            outState.putString("pending_excel_year_start",pendingExcelYearRange[0].toString());
            outState.putString("pending_excel_year_end",pendingExcelYearRange[1].toString());
        }
        if(pendingImportedCategoryIcon!=null)
            outState.putString("pending_imported_category_icon",pendingImportedCategoryIcon);
        super.onSaveInstanceState(outState);
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // Keep the current screen and any open input dialog intact. Calling render()
        // here would discard unsaved values entered in transaction/category forms.
        if(root!=null)root.requestLayout();
        if(pageHost!=null)pageHost.requestLayout();
        if(bottomBar!=null)bottomBar.requestLayout();
        if(transactionListScroll!=null)transactionListScroll.requestLayout();
    }

    @Override protected void onPause() {
        if (activityReady && pinSecurity != null && pinSecurity.isEnabled() && !locked) {
            lockOnResume = true;
            pinSecurity.recordBackgroundedAt(android.os.SystemClock.elapsedRealtime());
        }
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        if(activityReady && db!=null)processRecurringInBackground();
        if (activityReady && lockOnResume && pinSecurity != null && pinSecurity.isEnabled()) {
            lockOnResume = false;
            if (pinSecurity.shouldLockNow(android.os.SystemClock.elapsedRealtime())) {
                showPinLockScreen();
            } else {
                pinSecurity.clearBackgroundedAt();
            }
        }
        if(activityReady&&!locked&&pendingRenderAfterFileRestore) {
            pendingRenderAfterFileRestore=false;
            render();
        }
        if(activityReady&&!locked&&pendingFileOperationError!=null) {
            String message=pendingFileOperationError;
            pendingFileOperationError=null;
            showFileOperationError(message);
        }
    }

    @Override public void onBackPressed() {
        if (locked) return;
        if (categoryTransactionsOpen) {
            categoryTransactionsOpen = false;
            detailPaymentMethod=null;
            detailAggregateTypeMode=false;
            render();
            return;
        }
        if (categoryManagementOpen) {
            categoryManagementOpen = false;
            categorySearchText = "";
            currentTab = 3;
            render();
            return;
        }
        if (upcomingRecurringOpen) {
            upcomingRecurringOpen = false;
            currentTab = 3;
            render();
            return;
        }
        if (recurringManagementOpen) {
            recurringManagementOpen = false;
            recurringSearchText = "";
            currentTab = 3;
            render();
            return;
        }
        super.onBackPressed();
    }

    private void openMainApp() {
        locked = false;
        if (pinSecurity != null) pinSecurity.clearBackgroundedAt();
        if (pinSecurity != null && pinSecurity.isEnabled()) {
            getWindow().setFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE,
                    android.view.WindowManager.LayoutParams.FLAG_SECURE);
        } else {
            getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        }
        buildShell();
        render();
        pendingRenderAfterFileRestore=false;
        restoreTrackedDialogsAfterUnlock();
        completePendingFileOperation();
        if(pendingFileOperationError!=null) {
            String message=pendingFileOperationError;
            pendingFileOperationError=null;
            showFileOperationError(message);
        }
    }

    private void showPinLockScreen() {
        hideTrackedDialogsForLock();
        locked = true;
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE,WindowManager.LayoutParams.FLAG_SECURE);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE |
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setBackgroundColor(Color.rgb(245,247,251));

        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setGravity(Gravity.CENTER_HORIZONTAL);
        screen.setPadding(dp(16),dp(12),dp(16),dp(16));
        screen.setClipToPadding(false);

        LinearLayout panel = card();
        int panelPadding = screenWidthDp() < 360 ? 16 : 22;
        panel.setPadding(dp(panelPadding),dp(panelPadding),dp(panelPadding),dp(panelPadding));
        panel.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView logo = text("₪",27,Color.WHITE,true);
        logo.setGravity(Gravity.CENTER);
        logo.setBackground(rounded(Color.rgb(37,99,235),18));
        panel.addView(logo,params(54,54,0,0,0,10));

        TextView title = text("האפליקציה נעולה",20,Color.rgb(20,48,91),true);
        title.setGravity(Gravity.CENTER);
        panel.addView(title,params(-1,-2,0,0,0,4));

        TextView subtitle = text("הזן את קוד ה-PIN כדי להמשיך",12,Color.rgb(103,122,148),false);
        subtitle.setGravity(Gravity.CENTER);
        panel.addView(subtitle,params(-1,-2,0,0,0,12));

        EditText pinField = pinEdit("קוד PIN – 4 עד 8 ספרות");
        pinField.setTextSize(19);
        pinField.setLetterSpacing(0.18f);
        panel.addView(pinField,params(-1,50,0,0,0,7));

        CheckBox reveal = new CheckBox(this);
        reveal.setText("הצג ספרות בזמן ההקלדה");
        reveal.setTextSize(12);
        reveal.setTextColor(Color.rgb(45,92,158));
        reveal.setButtonTintList(android.content.res.ColorStateList.valueOf(Color.rgb(37,99,235)));
        reveal.setOnCheckedChangeListener((button,checked)->setPinFieldVisible(pinField,checked));
        panel.addView(reveal,params(-1,-2,0,0,0,8));

        TextView unlock = (TextView)actionButton("פתיחת האפליקציה",Color.rgb(37,99,235),()->unlockWithPin(pinField));
        panel.addView(unlock,params(-1,46,0,0,0,0));
        pinField.setOnEditorActionListener((v,actionId,event)->{unlockWithPin(pinField);return true;});

        screen.addView(panel,new LinearLayout.LayoutParams(-1,-2));
        scroll.addView(screen,new ScrollView.LayoutParams(-1,-2));
        setContentView(scroll);
        applySystemBarInsets(scroll);

        pinField.setOnFocusChangeListener((view,hasFocus)->{
            if(hasFocus) scroll.post(()->scrollFocusedField(scroll,pinField));
        });
        scroll.addOnLayoutChangeListener((view,left,top,right,bottom,oldLeft,oldTop,oldRight,oldBottom)->{
            if(pinField.hasFocus()) scroll.post(()->scrollFocusedField(scroll,pinField));
        });
    }

    private EditText pinEdit(String hint) {
        EditText field=edit(hint,InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        field.setTextDirection(View.TEXT_DIRECTION_LTR);
        field.setGravity(Gravity.CENTER);
        return field;
    }

    private void setPinFieldVisible(EditText field,boolean visible) {
        int cursor=field.getSelectionStart();
        field.setInputType(InputType.TYPE_CLASS_NUMBER|
                (visible?InputType.TYPE_NUMBER_VARIATION_NORMAL:InputType.TYPE_NUMBER_VARIATION_PASSWORD));
        field.setTypeface(Typeface.DEFAULT);
        if(cursor>=0)field.setSelection(Math.min(cursor,field.length()));
    }

    private void unlockWithPin(EditText field) {
        if(field==null||!field.isEnabled())return;
        String supplied=field.getText().toString();field.setEnabled(false);
        new Thread(()->{
            boolean verified=pinSecurity.verifyPin(supplied);
            String issue=pinSecurity.getLastVerificationIssue();
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed())return;
                if(verified)openMainApp();
                else {
                    field.setEnabled(true);
                    field.setError(issue==null||issue.isEmpty()?"הקוד אינו תואם. בדוק את הספרות או הצג אותן לפני שליחה.":issue);
                    field.requestFocus();
                }
            });
        },"pin-unlock").start();
    }

    private void showPinSetupDialog() {
        boolean alreadyEnabled=pinSecurity.isEnabled();
        LinearLayout form=formBox();
        EditText current=null;
        if(alreadyEnabled) {
            current=pinEdit("קוד PIN נוכחי");form.addView(fieldLabel("אימות הקוד הנוכחי"));form.addView(current);
        }
        EditText newPin=pinEdit("קוד חדש – 4 עד 8 ספרות");
        EditText confirm=pinEdit("הקלד שוב את הקוד החדש");
        form.addView(fieldLabel("קוד חדש"));form.addView(newPin);
        form.addView(fieldLabel("אימות הקוד החדש"));form.addView(confirm);
        EditText currentField=current;
        CheckBox reveal=new CheckBox(this);
        reveal.setText("הצג ספרות בזמן ההקלדה");reveal.setTextSize(12);
        reveal.setTextColor(Color.rgb(45,92,158));
        reveal.setButtonTintList(android.content.res.ColorStateList.valueOf(Color.rgb(31,103,210)));
        reveal.setOnCheckedChangeListener((button,checked)->{
            if(currentField!=null)setPinFieldVisible(currentField,checked);
            setPinFieldVisible(newPin,checked);setPinFieldVisible(confirm,checked);
        });
        form.addView(reveal,params(-1,-2,0,8,0,0));
        addText(form,"הזן את אותו הקוד בשני השדות. אפשר להציג את הספרות כדי לוודא שהן זהות.",11,Color.rgb(103,122,148),false,4,4);
        addText(form,"חשוב: אין אפשרות לאפס קוד PIN שנשכח. אם תאבד את הקוד לא תוכל לפתוח את הנתונים במכשיר. לפני הפעלת הנעילה מומלץ ליצור גיבוי מלא ולשמור אותו במקום בטוח.",
                11,Color.rgb(158,91,24),false,8,4);
        showAsyncFormDialog(alreadyEnabled?"שינוי קוד PIN":"הפעלת נעילה עם PIN",form,"שמירה",completion->{
            String one=PinSecurity.normalizeDigits(newPin.getText().toString());
            String two=PinSecurity.normalizeDigits(confirm.getText().toString());
            if(!PinSecurity.isValidPin(one)){newPin.setError("הקוד חייב להכיל 4 עד 8 ספרות");completion.complete(false);return;}
            if(!one.equals(two)){confirm.setError("הקודים אינם זהים. הצג את הספרות ובדוק שוב.");completion.complete(false);return;}
            String old=currentField==null?null:currentField.getText().toString();
            new Thread(()->{
                try {
                    if(alreadyEnabled&&!pinSecurity.verifyPin(old)) {
                        String issue=pinSecurity.getLastVerificationIssue();
                        runOnUiThread(()->{
                            if(isFinishing()||isDestroyed())return;
                            currentField.setError(issue==null||issue.isEmpty()?"קוד PIN נוכחי אינו תואם":issue);
                            completion.complete(false);
                        });
                        return;
                    }
                    pinSecurity.savePin(one);
                    runOnUiThread(()->{
                        if(isFinishing()||isDestroyed())return;
                        getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE,WindowManager.LayoutParams.FLAG_SECURE);
                        toast("נעילת PIN נשמרה");render();completion.complete(true);
                    });
                } catch(Exception e) {
                    runOnUiThread(()->{
                        if(isFinishing()||isDestroyed())return;
                        showTrackedAlert(new AlertDialog.Builder(this).setTitle("לא ניתן לשמור PIN")
                                .setMessage(e.getMessage()==null?"שגיאה בשמירת קוד ה-PIN":e.getMessage())
                                .setPositiveButton("אישור",null).create());
                        completion.complete(false);
                    });
                }
            },"pin-save").start();
        });
    }

    private void showDisablePinDialog() {
        LinearLayout form=formBox();
        EditText current=pinEdit("קוד PIN נוכחי");
        form.addView(fieldLabel("לאימות זהותך, הזן את הקוד הנוכחי"));form.addView(current);
        CheckBox reveal=new CheckBox(this);
        reveal.setText("הצג ספרות בזמן ההקלדה");reveal.setTextSize(12);
        reveal.setOnCheckedChangeListener((button,checked)->setPinFieldVisible(current,checked));form.addView(reveal);
        showAsyncFormDialog("ביטול נעילת PIN",form,"ביטול נעילה",completion->{
            String supplied=current.getText().toString();
            new Thread(()->{
                if(!pinSecurity.verifyPin(supplied)) {
                    String issue=pinSecurity.getLastVerificationIssue();
                    runOnUiThread(()->{
                        if(isFinishing()||isDestroyed())return;
                        current.setError(issue==null||issue.isEmpty()?"קוד PIN אינו תואם":issue);
                        completion.complete(false);
                    });
                    return;
                }
                pinSecurity.clearPin();pinSecurity.clearBackgroundedAt();
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed())return;
                    lockOnResume=false;getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
                    toast("נעילת PIN בוטלה");render();completion.complete(true);
                });
            },"pin-disable").start();
        });
    }

    private void buildShell() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setBackgroundColor(Color.rgb(245,247,251));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        int compactWidth = screenWidthDp();
        int headerSide = compactWidth < 360 ? 12 : compactWidth < 400 ? 15 : 18;
        header.setPadding(dp(headerSide),dp(13),dp(headerSide),dp(12));
        GradientDrawable headerBackground = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.rgb(20,48,91),Color.rgb(37,99,235)});
        header.setBackground(headerBackground);

        TextView mark = text("₪",23,Color.rgb(37,99,235),true);
        mark.setGravity(Gravity.CENTER);
        mark.setBackground(rounded(Color.WHITE,14));
        mark.setPadding(dp(11),dp(7),dp(11),dp(7));
        header.addView(mark);

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setPadding(dp(compactWidth < 360 ? 8 : 12),0,0,0);
        titleBox.addView(text("ניהול תקציב",compactWidth < 360 ? 18 : 20,Color.WHITE,true));
        TextView tagline = text("הכסף שלך, בשליטה שלך",11,Color.rgb(224,235,252),false);
        if(compactWidth < 360) tagline.setVisibility(View.GONE);
        titleBox.addView(tagline);
        header.addView(titleBox,new LinearLayout.LayoutParams(0,-2,1));

        TextView date = text(LocalDate.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy")),
                12,Color.rgb(224,235,252),false);
        if(compactWidth < 380) date.setVisibility(View.GONE);
        header.addView(date);
        root.addView(header);

        pageHost = new LinearLayout(this);
        pageHost.setOrientation(LinearLayout.VERTICAL);
        root.addView(pageHost,new LinearLayout.LayoutParams(-1,0,1));

        bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setPadding(dp(compactWidth < 360 ? 3 : 6),dp(6),dp(compactWidth < 360 ? 3 : 6),dp(6));
        bottomBar.setBackgroundColor(Color.WHITE);
        bottomBar.setElevation(dp(9));

        String[] labels = {"ראשי","תנועות","סטטיסטיקה","הגדרות"};
        int[] icons = {R.drawable.ic_nav_home,R.drawable.ic_nav_transactions,
                R.drawable.ic_nav_stats,R.drawable.ic_nav_settings};
        for(int i=0;i<labels.length;i++){
            final int tab=i;
            LinearLayout item=new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(2),dp(6),dp(2),dp(5));
            ImageView icon=new ImageView(this);
            icon.setImageResource(icons[i]);
            icon.setColorFilter(Color.rgb(135,148,169));
            icon.setContentDescription(labels[i]);
            TextView label=text(labels[i],compactWidth<360?9:10,Color.rgb(135,148,169),false);
            label.setGravity(Gravity.CENTER);
            item.addView(icon,new LinearLayout.LayoutParams(dp(23),dp(23)));
            item.addView(label,params(-1,-2,0,3,0,0));
            item.setOnClickListener(v->{categoryTransactionsOpen=false;categoryManagementOpen=false;categorySearchText="";recurringManagementOpen=false;recurringSearchText="";detailPaymentMethod=null;detailAggregateTypeMode=false;currentTab=tab;render();});
            bottomBar.addView(item,new LinearLayout.LayoutParams(0,-2,1));
        }
        root.addView(bottomBar);
        setContentView(root);
        applySystemBarInsets(root);
    }

    private void render() {
        pageHost.removeAllViews();
        recurringRuleCache.clear();
        if(db!=null)for(BudgetDb.RecurringRule rule:db.recurringRules())
            recurringRuleCache.put(rule.id,rule);
        if (upcomingRecurringOpen) renderUpcomingRecurringPage();
        else if (recurringManagementOpen) renderRecurringManagementPage();
        else if (categoryManagementOpen) renderCategoryManagementPage();
        else if (categoryTransactionsOpen) renderCategoryTransactionsPage();
        else if (currentTab == 0) renderHome();
        else if (currentTab == 1) renderTransactions();
        else if (currentTab == 2) renderStatistics();
        else renderSettings();
        updateNavColors();
    }

    private void updateNavColors() {
        for(int i=0;i<bottomBar.getChildCount();i++){
            LinearLayout item=(LinearLayout)bottomBar.getChildAt(i);
            int color=i==currentTab?Color.rgb(31,103,210):Color.rgb(103,122,148);
            item.setBackground(i==currentTab ? rounded(Color.rgb(226,238,253),12) : null);
            ((ImageView)item.getChildAt(0)).setColorFilter(color);
            ((TextView)item.getChildAt(1)).setTextColor(color);
        }
    }

    private LinearLayout body() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int width = screenWidthDp();
        int horizontal = width < 360 ? 12 : width < 400 ? 15 : 18;
        body.setPadding(dp(horizontal),dp(width < 360 ? 14 : 18),dp(horizontal),dp(24));
        body.setClipToPadding(false);
        body.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        scroll.addView(body);
        if(currentTab==1&&!categoryTransactionsOpen) {
            transactionListScroll=scroll;
            scroll.setOnScrollChangeListener((View v,int sx,int sy,int oldSx,int oldSy)->{
                transactionListScrollY=sy;
            });
        }
        pageHost.addView(scroll,new LinearLayout.LayoutParams(-1,-1));
        return body;
    }

    static String buildRecurringReviewSummaryText(List<BudgetDb.RecurringPendingReview> pending) {
        int registered=0,notRegistered=0,paused=0,restore=0;
        for(BudgetDb.RecurringPendingReview item:pending) {
            if(item.chargeAlreadyRegistered)registered++;else notRegistered++;
            if(!item.ruleActive)paused++;
            if(item.restoreReview)restore++;
        }
        StringBuilder summary=new StringBuilder();
        summary.append("החלטות שממתינות: ").append(pending.size())
                .append(". חיובים שכבר נרשמו: ").append(registered)
                .append(". חיובים שעדיין לא נרשמו: ").append(notRegistered).append('.');
        if(paused>0)summary.append(" הוראות מושהות: ").append(paused).append('.');
        if(restore>0)summary.append(" החלטות שחזור מגיבוי ישן: ").append(restore).append('.');
        return summary.toString();
    }

    static String pendingRecurringDecisionStatusText(BudgetDb.RecurringPendingReview review) {
        return pendingRecurringDecisionStatusText(review,false);
    }

    static String pendingRecurringDecisionStatusText(BudgetDb.RecurringPendingReview review,
            boolean ruleEnded) {
        if(ruleEnded) {
            String chargeStatus=review.chargeAlreadyRegistered
                    ?"החיוב המחזורי למועד האחרון כבר נרשם."
                    :"החיוב למועד האחרון טרם נרשם.";
            String nextStep=review.chargeAlreadyRegistered
                    ?" אפשר לקשר תנועה מתאימה או להשאיר את שתי התנועות."
                    :" בחר כיצד לטפל בתנועה הידנית; אין צורך להפעיל מחדש את ההוראה.";
            return "ההוראה הסתיימה. "+chargeStatus+
                    " ההחלטה לגבי המועד האחרון עדיין פתוחה."+nextStep;
        }
        if(review.chargeAlreadyRegistered)
            return "החיוב המחזורי כבר נרשם. "+
                    (review.ruleActive?"ההוראה ממשיכה לפעול.":"ההוראה מושהית.")+
                    " אפשר לקשר תנועה מתאימה או להשאיר את שתי התנועות.";
        return review.ruleActive
                ?"ההוראה ממשיכה לפעול, אך החיוב למועד הזה טרם נרשם. בחר כיצד לטפל בתנועה הידנית."
                :"ההוראה מושהית והחיוב למועד הזה טרם נרשם. אפשר להפעיל את ההוראה; ההחלטה על התנועה הידנית תישאר פתוחה לטיפול בנפרד.";
    }

    static String buildRecurringReplacementConfirmationText(String existingAmountText) {
        return "\n\nכבר נרשם חיוב מחזורי של "+existingAmountText+
                " למועד הזה. רק לאחר אישורך החיוב הקיים יוסר והתנועה הידנית תישמר במקומו.";
    }

    static String buildManualRecurringLinkAmountsText(long scheduledAmount,long manualAmount,
            boolean meaningfulCandidate) {
        long difference=Math.abs(manualAmount-scheduledAmount);
        String message="סכום ההוראה: "+String.format(Locale.US,"%,.2f ₪",scheduledAmount/100.0)+
                "\nסכום התנועה הידנית: "+String.format(Locale.US,"%,.2f ₪",manualAmount/100.0)+
                "\nהפרש: "+String.format(Locale.US,"%,.2f ₪",difference/100.0)+".";
        if(!meaningfulCandidate)
            message+="\n\nזו התאמה חלשה (הסכום רחוק או התיאור שונה). יש לאשר רק אם שתי התנועות מתעדות את אותו חיוב. התנועה הידנית תישמר בסכומה המקורי.";
        else if(difference>0)
            message+="\nהתנועה הידנית תישמר בסכומה המקורי ולא תשונה לסכום ההוראה.";
        return message;
    }

    static String restoredPausedReviewManualDueCountText(BudgetDb.RecurringActivationPreview preview) {
        return "מועדים עם תנועה ידנית אפשרית: "+preview.manualReviewDueCount;
    }

    static String manualCandidateStrengthLabel(boolean meaningfulCandidate) {
        return meaningfulCandidate?"התאמה אפשרית":"התאמה חלשה — נדרש אישור מפורש";
    }

    static String transactionSummaryTitle(String filter) {
        if("INCOME".equals(filter))return "סך ההכנסות: ";
        if("EXPENSE".equals(filter))return "סך ההוצאות: ";
        return "סך התנועות (הכנסות + הוצאות): ";
    }

    static long transactionSummaryTotal(String filter,BudgetDb.TransactionListSummary summary) {
        if(summary==null)return 0;
        if("INCOME".equals(filter))return summary.incomeTotal;
        if("EXPENSE".equals(filter))return summary.expenseTotal;
        return summary.incomeTotal+summary.expenseTotal;
    }

    private void renderHome() {
        LinearLayout b=body();
        LocalDate today=LocalDate.now();
        LocalDate[] cycle=BudgetCycle.range(today,budgetCycleStartDay());
        LocalDate cycleStart=cycle[0],cycleEnd=cycle[1];
        String yearStart=today.withDayOfYear(1).toString(), yearEnd=today.withDayOfYear(today.lengthOfYear()).toString();
        long income=db.sumIncludingRecurringForecast("INCOME",cycleStart.toString(),cycleEnd.toString());
        long expense=db.sumIncludingRecurringForecast("EXPENSE",cycleStart.toString(),cycleEnd.toString());
        long monthlyBudgetUse=expense;
        long balance=db.balance();
        long mBudget=settingLong("monthly_budget"), yBudget=settingLong("yearly_budget");
        addText(b,"שלום! הנה תמונת המצב שלך",16,Color.rgb(18,45,86),true,0,10);
        List<BudgetDb.RecurringPendingReview> pendingRecurring=db.pendingRecurringReviews();
        if(!pendingRecurring.isEmpty()) {
            LinearLayout reviewCard=card();
            reviewCard.addView(text("נדרשת בדיקה של הוראות מחזוריות",15,Color.rgb(18,45,86),true));
            String reviewText=buildRecurringReviewSummaryText(pendingRecurring);
            reviewCard.addView(text(reviewText,11,Color.rgb(103,122,148),false));
            BudgetDb.RecurringPendingReview first=pendingRecurring.get(0);
            reviewCard.addView(text("לדוגמה: "+(first.categoryName==null?"הוראה":first.categoryName)+
                    " · "+money(first.amount)+" · מועד "+DateFormats.display(first.dueDate),
                    11,Color.rgb(45,92,158),true));
            reviewCard.addView(actionButton("בדיקה והחלטה",Color.rgb(31,103,210),()->showPendingRecurringReviewDialog()));
            reviewCard.setOnClickListener(v->showPendingRecurringReviewDialog());
            b.addView(reviewCard,params(-1,-2,0,0,0,12));
        }
        LinearLayout balanceCard=card();
        boolean negativeBalance=balance<0;
        GradientDrawable balanceGradient = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                negativeBalance?new int[]{Color.rgb(150,35,55),Color.rgb(205,55,75)}
                        :new int[]{Color.rgb(18,45,86),Color.rgb(31,103,210)});
        balanceGradient.setCornerRadius(dp(18));
        balanceCard.setBackground(balanceGradient);
        balanceCard.addView(text(negativeBalance?"יתרה כוללת · יתרה שלילית":"יתרה כוללת",13,Color.rgb(255,235,238),false));
        balanceCard.addView(text((negativeBalance?"−":"")+money(Math.abs(balance)),30,Color.WHITE,true));
        balanceCard.addView(text("כולל יתרת פתיחה וכל התנועות מתאריך תחילת השימוש · לחיצה לפירוט",11,Color.rgb(222,235,252),false));
        balanceCard.setOnClickListener(v->showAggregateDetailsForPeriod("ALL",StatisticsPeriods.ALL));
        b.addView(balanceCard,params(-1,-2,0,0,0,14));
        View cycleIncomeCard=summaryCard("הכנסות במחזור",income,"↗",Color.rgb(53,130,111));
        View cycleExpenseCard=summaryCard("הוצאות במחזור",expense,"↘",Color.rgb(177,91,103));
        cycleIncomeCard.setOnClickListener(v->showAggregateDetailsForPeriod("INCOME",StatisticsPeriods.MONTH));
        cycleExpenseCard.setOnClickListener(v->showAggregateDetailsForPeriod("EXPENSE",StatisticsPeriods.MONTH));
        addSummaryPair(b,cycleIncomeCard,cycleExpenseCard,14);
        addText(b,"הסכומים במחזור כוללים שלושה חלקים: תנועות עד היום, תנועות שכבר הוזנו עם תאריך עתידי והוראות מחזוריות שטרם נרשמו. לחץ על הסכום כדי לראות פירוט נפרד ולוודא שהכול מסתכם.",10,Color.rgb(103,122,148),false,0,8);
        renderFinanceInsights(b,today,balance,income,expense,mBudget,cycleStart,cycleEnd);
        addText(b,"תקציבים",16,Color.rgb(18,45,86),true,0,8);
        String cycleLabel=DateFormats.display(cycleStart.toString())+" – "+DateFormats.display(cycleEnd.toString());
        View monthlyBudgetCard=budgetCard("תקציב חודשי · "+cycleLabel,mBudget,monthlyBudgetUse);
        monthlyBudgetCard.setOnClickListener(v->showAggregateDetailsForPeriod("EXPENSE",StatisticsPeriods.MONTH));
        b.addView(monthlyBudgetCard,params(-1,-2,0,0,0,4));
        addText(b,"מחזור התקציב מתאפס בכל יום "+budgetCycleStartDay()+" בחודש. החישוב כולל תנועות שנרשמו והוראות מחזוריות הצפויות במחזור הנוכחי.",10,Color.rgb(103,122,148),false,0,10);
        addText(b,"היתרה הכוללת כוללת תנועות מתאריך תחילת השימוש ("+DateFormats.display(db.dataStartDate())+"); התקציב החודשי מתייחס למחזור התאריכים שמופיע למעלה.",10,Color.rgb(103,122,148),false,0,2);
        FinanceInsights.PeriodBreakdown annualBreakdown=db.periodBreakdown(
                "EXPENSE",yearStart,yearEnd);
        View yearlyBudgetCard=annualBudgetCard(
                "תקציב שנתי · "+today.getYear()+" (ינואר–דצמבר)",yBudget,annualBreakdown);
        yearlyBudgetCard.setOnClickListener(v->showAggregateDetailsForPeriod("EXPENSE",StatisticsPeriods.YEAR));
        b.addView(yearlyBudgetCard,params(-1,-2,0,0,0,15));
        renderCategoryBudgetTracking(b,today);
        addText(b,"תנועות אחרונות",16,Color.rgb(18,45,86),true,0,8);
        List<BudgetDb.TransactionRecord> recent=db.recentTransactions(5);
        if(recent.isEmpty()) b.addView(emptyMessage("עדיין אין תנועות. הוסף הכנסה או הוצאה כדי להתחיל."));
        for(BudgetDb.TransactionRecord t:recent) b.addView(transactionCard(t),params(-1,-2,0,0,0,8));
        LinearLayout quick=row();
        quick.addView(actionButton("＋ הוצאה",Color.rgb(177,91,103),()->showTransactionDialog("EXPENSE",null)),new LinearLayout.LayoutParams(0,dp(48),1));
        quick.addView(actionButton("＋ הכנסה",Color.rgb(31,103,210),()->showTransactionDialog("INCOME",null)),new LinearLayout.LayoutParams(0,dp(48),1));
        b.addView(quick,params(-1,-2,0,0,0,14));
    }

    private void renderFinanceInsights(LinearLayout parent,LocalDate today,long balance,
                                       long projectedIncome,long projectedExpense,long monthlyBudget,
                                       LocalDate cycleStart,LocalDate cycleEnd) {
        LocalDate tomorrow=today.plusDays(1);
        long futureRecurringExpenses=tomorrow.isAfter(cycleEnd)?0:
                db.sumFutureRecurring("EXPENSE",tomorrow.toString(),cycleEnd.toString());
        long futureEnteredExpenses=tomorrow.isAfter(cycleEnd)?0:
                db.sum("EXPENSE",tomorrow.toString(),cycleEnd.toString());
        long futureEnteredIncome=tomorrow.isAfter(cycleEnd)?0:
                db.sum("INCOME",tomorrow.toString(),cycleEnd.toString());
        long freeToSpend=FinanceInsights.freeToSpend(balance,
                futureRecurringExpenses+futureEnteredExpenses,monthlyBudget,projectedExpense);

        LinearLayout freeCard=card();
        freeCard.addView(text("כמה באמת נשאר לי להוציא?",15,Color.rgb(20,48,91),true));
        freeCard.addView(text(money(freeToSpend),27,freeToSpend>0?Color.rgb(35,145,112):Color.rgb(190,74,91),true));
        freeCard.addView(text("לאחר התחשבות בחיובים מחזוריים ובתנועות עתידיות שכבר הוזנו"+
                (monthlyBudget>0?" ובהתחשב בתקציב המחזור.":"."),10,Color.rgb(103,122,148),false));
        freeCard.setOnClickListener(v->showAggregateDetailsForPeriod("EXPENSE",StatisticsPeriods.MONTH));
        parent.addView(freeCard,params(-1,-2,0,0,0,9));

        LocalDate dataStart=LocalDate.parse(db.dataStartDate());
        LocalDate effectiveCycleStart=cycleStart.isAfter(dataStart)?cycleStart:dataStart;
        int elapsedDays=FinanceInsights.elapsedCycleDays(cycleStart,dataStart,today);
        int remainingDays=(int)Math.max(0,ChronoUnit.DAYS.between(today,cycleEnd));
        long actualCycleIncome=db.sum("INCOME",cycleStart.toString(),today.toString());
        long actualCycleExpenses=db.sum("EXPENSE",cycleStart.toString(),today.toString());
        long cycleOpeningBalance=balance-actualCycleIncome+actualCycleExpenses;
        long nonRecurringExpensesToDate=effectiveCycleStart.isAfter(today)?0:
                db.sumNonRecurring("EXPENSE",effectiveCycleStart.toString(),today.toString());
        long futureRecurringIncome=tomorrow.isAfter(cycleEnd)?0:
                db.sumFutureRecurring("INCOME",tomorrow.toString(),cycleEnd.toString());
        long remainingVariableExpenses=FinanceInsights.projectedVariableExpenses(
                nonRecurringExpensesToDate,elapsedDays,remainingDays);
        long committedForecastBalance=FinanceInsights.projectedBalanceFromCycle(
                cycleOpeningBalance,actualCycleIncome,actualCycleExpenses,
                futureRecurringIncome,futureRecurringExpenses,futureEnteredIncome,futureEnteredExpenses);
        long forecastEndBalance=FinanceInsights.projectedEndBalanceWithVariableExpenses(
                committedForecastBalance,0,0,remainingVariableExpenses);

        LinearLayout committedForecastCard=card();
        committedForecastCard.addView(text("תחזית יתרה לסוף המחזור · לפי נתונים ידועים",15,Color.rgb(20,48,91),true));
        committedForecastCard.addView(text(money(committedForecastBalance),23,
                committedForecastBalance>=0?Color.rgb(35,145,112):Color.rgb(190,74,91),true));
        committedForecastCard.addView(text("לא היתרה הנוכחית: חישוב של מה שצפוי להיכנס ולצאת עד סוף המחזור, ללא אומדן הוצאות משתנות.",11,Color.rgb(45,92,158),true));
        committedForecastCard.addView(text("יתרה בתחילת המחזור: "+money(cycleOpeningBalance),
                11,Color.rgb(45,92,158),true));
        committedForecastCard.addView(text("הכנסות שנרשמו עד היום: +"+money(actualCycleIncome),
                11,Color.rgb(35,145,112),true));
        committedForecastCard.addView(text("הוצאות שנרשמו עד היום: −"+money(actualCycleExpenses),
                11,Color.rgb(190,74,91),true));
        committedForecastCard.addView(text("יתרה נוכחית: "+money(balance)+" · כבר כוללת את התנועות בפועל",
                10,Color.rgb(45,92,158),false));
        committedForecastCard.addView(text("הכנסות מהוראות מחזוריות שטרם נרשמו: +"+money(futureRecurringIncome),
                11,Color.rgb(35,145,112),true));
        committedForecastCard.addView(text("הוצאות מהוראות מחזוריות שטרם נרשמו: −"+money(futureRecurringExpenses),
                11,Color.rgb(190,74,91),true));
        committedForecastCard.addView(text("הכנסות שהוזנו עם תאריך עתידי: +"+money(futureEnteredIncome),
                11,Color.rgb(35,145,112),true));
        committedForecastCard.addView(text("הוצאות שהוזנו עם תאריך עתידי: −"+money(futureEnteredExpenses),
                11,Color.rgb(190,74,91),true));
        committedForecastCard.addView(text("הסכום מחושב מיתרת הפתיחה, מהתנועות שנרשמו עד היום, מתנועות שהוזנו לתאריך עתידי ומהוראות מחזוריות שטרם נרשמו. אומדן ההוצאות המשתנות מוצג בנפרד.",
                10,Color.rgb(103,122,148),false));
        committedForecastCard.addView(text("תקופה: "+DateFormats.display(cycleStart.toString())+" – "+
                DateFormats.display(cycleEnd.toString())+" · "+remainingDays+" ימים נותרו",
                10,Color.rgb(103,122,148),false));
        committedForecastCard.setOnClickListener(v->showAggregateDetailsForPeriod("ALL",StatisticsPeriods.MONTH));
        parent.addView(committedForecastCard,params(-1,-2,0,0,0,9));

        LinearLayout variableEstimateCard=card();
        variableEstimateCard.addView(text("אומדן הוצאות משתנות · הערכה בלבד",15,Color.rgb(125,78,20),true));
        variableEstimateCard.addView(text("−"+money(remainingVariableExpenses),23,Color.rgb(177,91,103),true));
        variableEstimateCard.addView(text("זהו חישוב משוער, לא חיוב מתוזמן ולא התחייבות ודאית.",11,
                Color.rgb(125,78,20),true));
        variableEstimateCard.addView(text("האומדן מבוסס על ממוצע ההוצאות שאינן מחזוריות שנרשמו עד היום, כפול "+remainingDays+" הימים שנותרו.",
                10,Color.rgb(103,122,148),false));
        parent.addView(variableEstimateCard,params(-1,-2,0,0,0,7));

        LinearLayout combinedForecastCard=card();
        combinedForecastCard.addView(text("תרחיש משוער · כולל הוצאות משתנות",14,Color.rgb(103,122,148),true));
        combinedForecastCard.addView(text(money(forecastEndBalance),21,
                forecastEndBalance>=0?Color.rgb(35,145,112):Color.rgb(190,74,91),true));
        combinedForecastCard.addView(text("תחזית לפי הוראות קיימות פחות אומדן ההוצאות המשתנות. הסכום עשוי להשתנות בפועל.",
                10,Color.rgb(103,122,148),false));
        parent.addView(combinedForecastCard,params(-1,-2,0,0,0,7));

        renderBudgetAlerts(parent,today,cycleStart,cycleEnd,projectedExpense,monthlyBudget);
        renderSavingsGoal(parent);
        renderWeeklySummary(parent,today);
        renderSuspiciousTransactions(parent,today);
    }


    private boolean isAlertRead(String key) {
        return "1".equals(db.getSetting("read_alert_"+key,"0"));
    }

    private boolean addDismissibleAlert(LinearLayout parent,String key,String message) {
        if(isAlertRead(key))return false;
        LinearLayout line=row();
        TextView label=text("⚠ "+message,12,Color.rgb(165,91,30),true);
        label.setMaxLines(4);
        label.setPadding(0,dp(5),dp(8),dp(5));
        line.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        TextView read=text("נקראה",11,Color.rgb(37,99,235),true);
        read.setGravity(Gravity.CENTER);
        read.setPadding(dp(10),dp(7),dp(10),dp(7));
        read.setBackground(rounded(Color.rgb(232,241,255),10));
        read.setOnClickListener(v->{
            db.setSetting("read_alert_"+key,"1");
            render();
        });
        line.addView(read,params(-2,-2,5,0,0,0));
        line.setPadding(0,dp(3),0,dp(3));
        parent.addView(line,params(-1,-2,0,0,0,0));
        return true;
    }

    private void renderBudgetAlerts(LinearLayout parent,LocalDate today,LocalDate cycleStart,LocalDate cycleEnd,
                                    long cycleExpense,long monthlyBudget) {
        List<String[]> alerts=new ArrayList<>();
        LocalDate[] weekRange=StatisticsPeriods.range(today,StatisticsPeriods.WEEK,budgetCycleStartDay());
        LocalDate weekStart=weekRange[0],weekEnd=weekRange[1];
        String weekKey=weekStart.toString();
        Map<Long,Long> weeklyCategoryAmounts=new LinkedHashMap<>();
        for(BudgetDb.CategoryTotal item:db.categoryTotalsIncludingRecurringForecast(weekStart.toString(),weekEnd.toString(),"EXPENSE"))
            weeklyCategoryAmounts.put(item.categoryId,item.total);
        for(BudgetDb.Category category:db.categories("EXPENSE")){
            if(category.weeklyBudget<=0)continue;
            long used=weeklyCategoryAmounts.containsKey(category.id)?weeklyCategoryAmounts.get(category.id):0;
            if(FinanceInsights.isOverBudget(used,category.weeklyBudget))
                alerts.add(new String[]{"budget_week_"+weekKey+"_category_"+category.id+"_over",
                        categoryIconLabel(category.icon)+" "+category.name+": חריגה צפויה מהתקציב השבועי של "+money(used-category.weeklyBudget)+"."});
            else if(FinanceInsights.isExactlyAtBudget(used,category.weeklyBudget))
                alerts.add(new String[]{"budget_week_"+weekKey+"_category_"+category.id+"_at",
                        categoryIconLabel(category.icon)+" "+category.name+": התקציב השבועי נוצל במלואו."});
            else if(FinanceInsights.hasReachedBudgetPercent(used,category.weeklyBudget,80)){
                int pct=FinanceInsights.budgetUsagePercent(used,category.weeklyBudget);
                alerts.add(new String[]{"budget_week_"+weekKey+"_category_"+category.id+"_80",
                        categoryIconLabel(category.icon)+" "+category.name+": נוצלו או מתוזמנים "+pct+"% מהתקציב השבועי."});
            }
        }
        String cycleKey=cycleStart.toString();
        if(monthlyBudget>0){
            int pct=FinanceInsights.budgetUsagePercent(cycleExpense,monthlyBudget);
            if(FinanceInsights.isOverBudget(cycleExpense,monthlyBudget))
                alerts.add(new String[]{"budget_"+cycleKey+"_overall_over","חריגה מהתקציב הכללי במחזור: "+pct+"% ("+money(cycleExpense-monthlyBudget)+" מעל התקציב)."});
            else if(FinanceInsights.isExactlyAtBudget(cycleExpense,monthlyBudget))
                alerts.add(new String[]{"budget_"+cycleKey+"_overall_at","התקציב הכללי במחזור הנוכחי נוצל במלואו (100%)."});
            else if(FinanceInsights.hasReachedBudgetPercent(cycleExpense,monthlyBudget,80))
                alerts.add(new String[]{"budget_"+cycleKey+"_overall_80","נוצלו "+pct+"% מהתקציב במחזור הנוכחי. כדאי לעקוב אחרי ההוצאות שנותרו."});
        }
        Map<Long,Long> categoryAmounts=new LinkedHashMap<>();
        for(BudgetDb.CategoryTotal item:db.categoryTotalsIncludingRecurringForecast(cycleStart.toString(),cycleEnd.toString(),"EXPENSE"))
            categoryAmounts.put(item.categoryId,item.total);
        for(BudgetDb.Category category:db.categories("EXPENSE")){
            if(category.monthlyBudget<=0)continue;
            long used=categoryAmounts.containsKey(category.id)?categoryAmounts.get(category.id):0;
            int pct=FinanceInsights.budgetUsagePercent(used,category.monthlyBudget);
            if(FinanceInsights.isOverBudget(used,category.monthlyBudget))
                alerts.add(new String[]{"budget_"+cycleKey+"_category_"+category.id+"_over",categoryIconLabel(category.icon)+" "+category.name+": חריגה של "+money(used-category.monthlyBudget)+" ("+pct+"%)."});
            else if(FinanceInsights.isExactlyAtBudget(used,category.monthlyBudget))
                alerts.add(new String[]{"budget_"+cycleKey+"_category_"+category.id+"_at",categoryIconLabel(category.icon)+" "+category.name+": התקציב החודשי נוצל במלואו."});
            else if(FinanceInsights.hasReachedBudgetPercent(used,category.monthlyBudget,80))
                alerts.add(new String[]{"budget_"+cycleKey+"_category_"+category.id+"_80",categoryIconLabel(category.icon)+" "+category.name+": נוצלו "+pct+"% מהתקציב."});
        }
        LocalDate yearStart=today.withDayOfYear(1);
        LocalDate yearEnd=today.withDayOfYear(today.lengthOfYear());
        String yearKey="budget_year_"+today.getYear();
        FinanceInsights.PeriodBreakdown annual=db.periodBreakdown(
                "EXPENSE",yearStart.toString(),yearEnd.toString());
        addAnnualBudgetAlerts(alerts,yearKey+"_overall","התקציב הכללי",
                settingLong("yearly_budget"),annual.recordedThroughToday,annual.total);
        for(BudgetDb.Category category:db.categories("EXPENSE")) {
            if(category.yearlyBudget<=0)continue;
            FinanceInsights.PeriodBreakdown categoryAnnual=db.categoryPeriodBreakdown(
                    category.id,"EXPENSE",yearStart.toString(),yearEnd.toString());
            addAnnualBudgetAlerts(alerts,yearKey+"_category_"+category.id,
                    categoryIconLabel(category.icon)+" "+category.name,
                    category.yearlyBudget,categoryAnnual.recordedThroughToday,categoryAnnual.total);
        }
        boolean hasUnread=false;
        for(String[] alert:alerts)if(!isAlertRead(alert[0])){hasUnread=true;break;}
        if(!hasUnread)return;
        LinearLayout c=card();
        c.addView(text("התראות תקציב",15,Color.rgb(20,48,91),true));
        for(String[] alert:alerts)addDismissibleAlert(c,alert[0],alert[1]);
        parent.addView(c,params(-1,-2,0,0,0,9));
    }


    private void renderSavingsGoal(LinearLayout parent) {
        long target=settingLong("savings_goal_amount");
        if(target<=0)return;
        long saved=settingLong("savings_goal_saved");
        String name=db.getSetting("savings_goal_name","יעד החיסכון");
        if(name==null||name.trim().isEmpty())name="יעד החיסכון";
        int pct=(int)Math.min(100,Math.round(Math.max(0,saved)*100.0/target));
        LinearLayout c=card();
        c.addView(text("יעד חיסכון · "+name,15,Color.rgb(20,48,91),true));
        c.addView(text(money(saved)+" מתוך "+money(target),14,Color.rgb(45,92,158),true));
        ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);bar.setProgress(pct);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(Color.rgb(37,99,235)));
        bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(232,238,247)));
        c.addView(bar,params(-1,8,0,8,0,5));
        long remaining=Math.max(0,target-saved);
        c.addView(text(pct+"% הושלמו · נותרו "+money(remaining),11,
                pct>=100?Color.rgb(35,145,112):Color.rgb(103,122,148),true));
        parent.addView(c,params(-1,-2,0,0,0,9));
    }

    private void renderWeeklySummary(LinearLayout parent,LocalDate today) {
        LocalDate[] week=StatisticsPeriods.range(today,StatisticsPeriods.WEEK,budgetCycleStartDay());
        LocalDate weekStart=week[0],weekEnd=week[1];
        FinanceInsights.PeriodBreakdown incomeBreakdown=db.periodBreakdown(
                "INCOME",weekStart.toString(),weekEnd.toString());
        FinanceInsights.PeriodBreakdown expenseBreakdown=db.periodBreakdown(
                "EXPENSE",weekStart.toString(),weekEnd.toString());
        long income=incomeBreakdown.total;
        long expense=expenseBreakdown.total;
        List<BudgetDb.CategoryTotal> categories=db.categoryTotalsIncludingRecurringForecast(
                weekStart.toString(),weekEnd.toString(),"EXPENSE");
        LinearLayout c=card();
        c.addView(text("הסיכום השבועי שלך · כולל תחזית",15,Color.rgb(20,48,91),true));
        c.addView(text(DateFormats.display(weekStart.toString())+" – "+DateFormats.display(weekEnd.toString()),
                10,Color.rgb(103,122,148),false));
        View weeklyIncomeCard=summaryCard("הכנסות השבוע",income,"↗",Color.rgb(35,145,112));
        View weeklyExpenseCard=summaryCard("הוצאות השבוע",expense,"↘",Color.rgb(190,74,91));
        weeklyIncomeCard.setOnClickListener(v->showAggregateDetailsForPeriod("INCOME",StatisticsPeriods.WEEK));
        weeklyExpenseCard.setOnClickListener(v->showAggregateDetailsForPeriod("EXPENSE",StatisticsPeriods.WEEK));
        addSummaryPair(c,weeklyIncomeCard,weeklyExpenseCard,5);
        long net=income-expense;
        TextView weeklyNet=text("מאזן השבוע: "+money(net)+" · לחיצה לפירוט",12,
                net>=0?Color.rgb(35,145,112):Color.rgb(190,74,91),true);
        weeklyNet.setOnClickListener(v->showAggregateDetailsForPeriod("ALL",StatisticsPeriods.WEEK));
        c.addView(weeklyNet);
        c.addView(text("הסכומים כוללים תנועות שנרשמו, תנועות עתידיות שהוזנו מראש והוראות מחזוריות שטרם נרשמו.",
                10,Color.rgb(103,122,148),false),params(-1,-2,0,5,0,0));
        if(!categories.isEmpty()){
            BudgetDb.CategoryTotal top=categories.get(0);
            c.addView(text("הקטגוריה המובילה בהוצאות: "+categoryIconLabel(top.icon)+" "+top.name+" · "+money(top.total),
                    11,Color.rgb(45,92,158),false));
        }
        parent.addView(c,params(-1,-2,0,0,0,9));
    }

    private void renderSuspiciousTransactions(LinearLayout parent,LocalDate today) {
        LocalDate since=today.minusDays(30);
        List<BudgetDb.TransactionRecord> duplicates=db.potentialDuplicateExpenses(since.toString(),3);
        List<BudgetDb.TransactionRecord> unusual=db.unusualExpenses(today.minusDays(90).toString(),3);
        List<String[]> alerts=new ArrayList<>();
        for(BudgetDb.TransactionRecord t:duplicates)
            alerts.add(new String[]{"duplicate_tx_"+t.id,"תנועה חשודה ככפולה: "+t.categoryName+" · "+
                    money(t.amount)+" · "+DateFormats.display(t.date)});
        for(BudgetDb.TransactionRecord t:unusual) {
            boolean hasHistory=db.hasComparableExpenseHistory(
                    t.categoryId,t.date,today.minusDays(90).toString());
            String description=hasHistory?"הוצאה גבוהה מהרגיל: ":"הוצאה בסכום גבוה (אין מספיק היסטוריה להשוואה): ";
            alerts.add(new String[]{"unusual_tx_"+t.id,description+t.categoryName+" · "+
                    money(t.amount)+" · "+DateFormats.display(t.date)});
        }
        boolean hasUnread=false;
        for(String[] alert:alerts)if(!isAlertRead(alert[0])){hasUnread=true;break;}
        if(!hasUnread)return;
        LinearLayout c=card();
        c.addView(text("תנועות שכדאי לבדוק",15,Color.rgb(20,48,91),true));
        for(String[] alert:alerts)addDismissibleAlert(c,alert[0],alert[1]);
        c.addView(text("לאחר סימון התראה כנקראה, היא לא תוצג שוב. הסימונים הם הצעות לבדיקה בלבד ואינם משנים תנועות.",
                10,Color.rgb(103,122,148),false),params(-1,-2,0,8,0,0));
        parent.addView(c,params(-1,-2,0,0,0,9));
    }


    private void addSummaryPair(LinearLayout parent,View first,View second,int bottomMargin) {
        if (screenWidthDp() < 350) {
            parent.addView(first,params(-1,-2,0,0,0,8));
            parent.addView(second,params(-1,-2,0,0,0,bottomMargin));
            return;
        }
        LinearLayout line=row();
        LinearLayout.LayoutParams firstParams=new LinearLayout.LayoutParams(0,-2,1);
        firstParams.setMargins(0,0,dp(6),0);
        LinearLayout.LayoutParams secondParams=new LinearLayout.LayoutParams(0,-2,1);
        secondParams.setMargins(dp(6),0,0,0);
        line.addView(first,firstParams);
        line.addView(second,secondParams);
        parent.addView(line,params(-1,-2,0,0,0,bottomMargin));
    }

    private View summaryCard(String label,long amount,String symbol,int color) {
        LinearLayout c=card();
        c.addView(text(symbol,18,color,true));
        TextView labelView=text(label,11,Color.rgb(103,122,148),false);
        labelView.setMaxLines(2);
        c.addView(labelView);
        TextView amountView=text(money(amount),18,Color.rgb(18,45,86),true);
        amountView.setMaxLines(1);
        amountView.setAutoSizeTextTypeUniformWithConfiguration(12,18,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        c.addView(amountView);
        return c;
    }

    private void renderCategoryBudgetTracking(LinearLayout parent,LocalDate today) {
        List<BudgetDb.Category> categories=db.categories("EXPENSE");
        boolean hasBudgets=false;
        for(BudgetDb.Category category:categories) {
            if(category.weeklyBudget>0||category.monthlyBudget>0||category.yearlyBudget>0){hasBudgets=true;break;}
        }

        addText(parent,"מעקב תקציבי קטגוריות",16,Color.rgb(18,45,86),true,0,8);
        addText(parent,"כאן רואים ניצול בפועל ותחזית לפי תקציב שבועי, מחזור חודשי או שנה קלנדרית.",
                10,Color.rgb(103,122,148),false,0,7);
        if(!hasBudgets) {
            parent.addView(emptyMessage("עדיין לא הוגדרו תקציבים לקטגוריות. היכנס להגדרות ← קטגוריות והגדר תקציב שבועי, חודשי או שנתי."));
            return;
        }

        LocalDate[] week=StatisticsPeriods.range(today,StatisticsPeriods.WEEK,budgetCycleStartDay());
        LocalDate weekStart=week[0],weekEnd=week[1];
        LocalDate[] month=BudgetCycle.range(today,budgetCycleStartDay());
        LocalDate cycleStart=month[0],cycleEnd=month[1];

        for(BudgetDb.Category category:categories) {
            if(category.weeklyBudget<=0&&category.monthlyBudget<=0&&category.yearlyBudget<=0)continue;
            LinearLayout categoryCard=card();
            categoryCard.addView(text(categoryIconLabel(category.icon)+" "+category.name,
                    14,Color.rgb(20,48,91),true));
            if(category.weeklyBudget>0) {
                String label="שבוע · "+DateFormats.display(weekStart.toString())+" – "+DateFormats.display(weekEnd.toString());
                addCategoryBudgetMeter(categoryCard,category,label,category.weeklyBudget,
                        weekStart,weekEnd,StatisticsPeriods.WEEK);
            }
            if(category.monthlyBudget>0) {
                String label="מחזור חודשי · "+DateFormats.display(cycleStart.toString())+" – "+DateFormats.display(cycleEnd.toString());
                addCategoryBudgetMeter(categoryCard,category,label,category.monthlyBudget,
                        cycleStart,cycleEnd,StatisticsPeriods.MONTH);
            }
            if(category.yearlyBudget>0) {
                LocalDate yearStart=today.withDayOfYear(1);
                LocalDate yearEnd=today.withDayOfYear(today.lengthOfYear());
                addAnnualCategoryBudgetMeter(categoryCard,category,category.yearlyBudget,
                        yearStart,yearEnd);
            }
            parent.addView(categoryCard,params(-1,-2,0,0,0,7));
        }
    }

    private void addAnnualCategoryBudgetMeter(LinearLayout parent,BudgetDb.Category category,
                                               long budget,LocalDate start,LocalDate end) {
        FinanceInsights.PeriodBreakdown breakdown=db.categoryPeriodBreakdown(
                category.id,"EXPENSE",start.toString(),end.toString());
        long actual=breakdown.recordedThroughToday;
        long projected=breakdown.total;
        int pct=FinanceInsights.budgetUsagePercent(projected,budget);
        LinearLayout meter=new LinearLayout(this);
        meter.setOrientation(LinearLayout.VERTICAL);
        meter.setPadding(dp(9),dp(8),dp(9),dp(8));
        meter.setBackground(rounded(Color.rgb(246,249,253),12));
        LinearLayout heading=row();
        heading.addView(text("תקציב שנתי · "+start.getYear(),11,Color.rgb(45,92,158),true),
                new LinearLayout.LayoutParams(0,-2,1));
        heading.addView(text("תקציב: "+money(budget),11,Color.rgb(20,48,91),true));
        meter.addView(heading);
        ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);bar.setProgress(Math.min(100,pct));
        int status=pct>=100?Color.rgb(177,91,103):
                pct>=80?Color.rgb(202,137,45):Color.rgb(53,130,111);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(status));
        bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(222,235,252)));
        meter.addView(bar,params(-1,7,0,6,0,5));
        meter.addView(text("נוצל בפועל: "+money(actual)+" · תחזית שנתית: "+money(projected),
                10,Color.rgb(103,122,148),false));
        meter.addView(text("בתוך התחזית: "+money(breakdown.enteredForFutureDates)+
                " תנועות עתידיות שכבר הוזנו ו־"+money(breakdown.unpostedRecurring)+
                " הוראות מחזוריות שטרם נרשמו.",
                10,Color.rgb(103,122,148),false));
        String message=actual>budget?"חריגה בפועל של "+money(actual-budget):
                projected>budget?"צפויה חריגה של "+money(projected-budget):
                "נותרו לפי התחזית "+money(budget-projected);
        meter.addView(text(pct+"% · "+message,10,status,true),params(-1,-2,0,4,0,0));
        meter.setOnClickListener(v->showCategoryDetailsForPeriod(
                new BudgetDb.CategoryTotal(category.id,category.name,category.icon,actual),
                "EXPENSE",StatisticsPeriods.YEAR));
        parent.addView(meter,params(-1,-2,0,7,0,0));
    }

    private void addCategoryBudgetMeter(LinearLayout parent,BudgetDb.Category category,String periodLabel,
                                        long budget,LocalDate start,LocalDate end,int statisticsPeriod) {
        FinanceInsights.PeriodBreakdown breakdown=db.categoryPeriodBreakdown(
                category.id,"EXPENSE",start.toString(),end.toString());
        long recorded=breakdown.recordedThroughToday;
        long futureEntered=breakdown.enteredForFutureDates;
        long futureRecurring=breakdown.unpostedRecurring;
        long planned=breakdown.total;
        int exactPercent=budget<=0?0:(int)Math.max(0,Math.round(planned*100.0/budget));
        int progress=Math.max(0,Math.min(100,exactPercent));

        LinearLayout meter=new LinearLayout(this);
        meter.setOrientation(LinearLayout.VERTICAL);
        meter.setPadding(dp(9),dp(8),dp(9),dp(8));
        meter.setBackground(rounded(Color.rgb(246,249,253),12));

        LinearLayout heading=row();
        heading.addView(text(periodLabel,11,Color.rgb(45,92,158),true),
                new LinearLayout.LayoutParams(0,-2,1));
        heading.addView(text("תקציב: "+money(budget),11,Color.rgb(20,48,91),true));
        meter.addView(heading);

        ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgress(progress);
        int statusColor=planned>budget?Color.rgb(177,91,103):
                exactPercent>=80?Color.rgb(202,137,45):Color.rgb(53,130,111);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(statusColor));
        bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(222,235,252)));
        meter.addView(bar,params(-1,7,0,6,0,5));

        meter.addView(text("תנועות עד היום: "+money(recorded)+
                "   ·   תנועות עתידיות שהוזנו: "+money(futureEntered)+
                "   ·   חיובים מחזוריים שטרם נרשמו: "+money(futureRecurring),
                10,Color.rgb(103,122,148),false));
        String status;
        if(recorded>budget)status="חריגה בפועל: "+money(recorded-budget);
        else if(planned>budget)status="צפויה חריגה של "+money(planned-budget)+" כולל התנועות והחיובים העתידיים";
        else if(planned==budget)status="התקציב נוצל במלואו לפי התכנון";
        else status="נותרו לפי התכנון "+money(budget-planned);
        String percentLabel=String.format(Locale.US,"%.2f%%",planned*100.0/budget);
        meter.addView(text("שימוש צפוי: "+money(planned)+" מתוך "+money(budget)+
                " · "+percentLabel+" · "+status,10,statusColor,true),params(-1,-2,0,4,0,0));

        meter.setOnClickListener(v->showCategoryDetailsForPeriod(
                new BudgetDb.CategoryTotal(category.id,category.name,category.icon,recorded),
                "EXPENSE",statisticsPeriod));
        parent.addView(meter,params(-1,-2,0,7,0,0));
    }

    private View annualBudgetCard(String label,long budget,
                                  FinanceInsights.PeriodBreakdown breakdown) {
        LinearLayout c=card();
        c.addView(text(label,14,Color.rgb(18,45,86),true));
        if(budget<=0) {
            c.addView(text("לא הוגדר תקציב שנתי. ניתן להגדיר אותו במסך ההגדרות.",
                    11,Color.rgb(103,122,148),false));
        }
        addAnnualBudgetUsageLine(c,"נוצל בפועל עד היום",
                breakdown.recordedThroughToday,budget);
        addAnnualBudgetUsageLine(c,"תחזית עד סוף השנה",
                breakdown.total,budget);
        c.addView(text("התחזית כוללת "+money(breakdown.enteredForFutureDates)+
                " בתנועות עתידיות שכבר הוזנו ו־"+money(breakdown.unpostedRecurring)+
                " בהוראות מחזוריות שטרם נרשמו. אלה אינם נחשבים להוצאות שבוצעו.",
                10,Color.rgb(103,122,148),false),params(-1,-2,0,6,0,0));
        return c;
    }

    private void addAnnualBudgetUsageLine(LinearLayout parent,String label,long used,long budget) {
        LinearLayout line=row();
        line.addView(text(label,11,Color.rgb(45,92,158),true),
                new LinearLayout.LayoutParams(0,-2,1));
        String amount=money(used)+(budget>0?" מתוך "+money(budget):"");
        line.addView(text(amount,11,Color.rgb(20,48,91),true));
        parent.addView(line,params(-1,-2,0,8,0,2));
        if(budget<=0)return;
        int pct=FinanceInsights.budgetUsagePercent(used,budget);
        ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);bar.setProgress(Math.min(100,pct));
        int status=pct>=100?Color.rgb(177,91,103):
                pct>=80?Color.rgb(202,137,45):Color.rgb(53,130,111);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(status));
        bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(222,235,252)));
        parent.addView(bar,params(-1,7,0,3,0,2));
        String statusText=used>budget?"חריגה של "+money(used-budget):
                "נותרו "+money(budget-used);
        parent.addView(text(pct+"% · "+statusText,10,status,true));
    }

    private void addAnnualBudgetAlerts(List<String[]> alerts,String key,String label,
                                       long budget,long actual,long projected) {
        if(budget<=0)return;
        int actualPct=FinanceInsights.budgetUsagePercent(actual,budget);
        if(actual>budget)
            alerts.add(new String[]{key+"_actual_over",label+": חריגה בפועל מהתקציב השנתי של "+
                    money(actual-budget)+" ("+actualPct+"%)."});
        else if(actual==budget)
            alerts.add(new String[]{key+"_actual_at",label+": התקציב השנתי נוצל בפועל במלואו."});
        else if(FinanceInsights.hasReachedBudgetPercent(actual,budget,80))
            alerts.add(new String[]{key+"_actual_80",label+": נוצלו בפועל "+actualPct+
                    "% מהתקציב השנתי."});

        int projectedPct=FinanceInsights.budgetUsagePercent(projected,budget);
        if(projected>budget)
            alerts.add(new String[]{key+"_forecast_over",label+": צפויה חריגה שנתית של "+
                    money(projected-budget)+" לפי התנועות העתידיות וההוראות המחזוריות."});
        else if(projected>=budget&&actual<budget)
            alerts.add(new String[]{key+"_forecast_at",label+": התחזית מצביעה על ניצול מלא של התקציב השנתי."});
        else if(FinanceInsights.hasReachedBudgetPercent(projected,budget,80)&&actual<budget)
            alerts.add(new String[]{key+"_forecast_80",label+": צפוי ניצול של "+projectedPct+
                    "% מהתקציב השנתי."});
    }

    private View budgetCard(String label,long budget,long used) {
        LinearLayout c=card();
        LinearLayout line=row();
        line.addView(text(label,14,Color.rgb(18,45,86),true),new LinearLayout.LayoutParams(0,-2,1));
        line.addView(text(budget<=0?"לא הוגדר":money(budget),13,Color.rgb(45,92,158),true));
        c.addView(line);
        if(budget<=0){c.addView(text("אפשר להגדיר תקציב במסך ההגדרות",11,Color.rgb(103,122,148),false));return c;}
        int displayPercent=FinanceInsights.budgetUsagePercent(used,budget);
        int progressPercent=Math.min(100,displayPercent);
        ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);bar.setProgress(progressPercent);bar.setProgressTintList(android.content.res.ColorStateList.valueOf(displayPercent>=100?Color.rgb(177,91,103):Color.rgb(53,130,111)));
        bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(222,235,252)));
        c.addView(bar,params(-1,8,0,8,0,3));
        LinearLayout bottom=row();
        bottom.addView(text("נוצלו "+money(used),11,Color.rgb(103,122,148),false),new LinearLayout.LayoutParams(0,-2,1));
        bottom.addView(text(displayPercent+"%",11,displayPercent>=100?Color.rgb(177,91,103):Color.rgb(53,130,111),true));
        c.addView(bottom);
        long remain=budget-used;
        c.addView(text(remain>=0?"נותרו "+money(remain):"חריגה של "+money(-remain),12,remain>=0?Color.rgb(53,130,111):Color.rgb(177,91,103),true));
        return c;
    }

    private void renderTransactions() {
        LinearLayout b=body();
        addText(b,"תנועות",22,Color.rgb(18,45,86),true,0,4);
        addText(b,"כל ההכנסות וההוצאות שלך במקום אחד",12,Color.rgb(103,122,148),false,0,12);
        LinearLayout actions=row();
        actions.addView(actionButton("＋ הוצאה",Color.rgb(177,91,103),()->showTransactionDialog("EXPENSE",null)),new LinearLayout.LayoutParams(0,dp(46),1));
        actions.addView(actionButton("＋ הכנסה",Color.rgb(31,103,210),()->showTransactionDialog("INCOME",null)),new LinearLayout.LayoutParams(0,dp(46),1));
        b.addView(actions,params(-1,-2,0,0,0,12));
        EditText search=edit("חיפוש לפי תיאור, קטגוריה, תאריך או סכום",InputType.TYPE_CLASS_TEXT);
        search.setText(transactionSearchText);
        b.addView(search,params(-1,48,0,0,0,4));
        addText(b,"מספר כמו 10.05 מחפש גם תאריך וגם סכום. לסכום בלבד כתוב ₪10.05; לתאריך בלבד כתוב תאריך:10.05.",
                10,Color.rgb(103,122,148),false,0,8);
        Spinner filter=spinner(new String[]{"הכל","הכנסות בלבד","הוצאות בלבד"});
        filter.setSelection(Math.max(0,Math.min(2,transactionFilterPosition)));
        b.addView(filter,params(-1,46,0,0,0,7));
        Spinner period=spinner(new String[]{"כל התקופות","שבועי","חודשי","שנתי"});
        period.setSelection(Math.max(0,Math.min(3,transactionPeriodPosition)));
        b.addView(period,params(-1,46,0,0,0,10));
        LinearLayout summary=new LinearLayout(this);
        summary.setOrientation(LinearLayout.VERTICAL);
        b.addView(summary,params(-1,-2,0,0,0,8));
        LinearLayout list=new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        b.addView(list);
        Runnable[] refreshAction={null};
        refreshAction[0]=()->{
            list.removeAllViews();
            summary.removeAllViews();
            String f=filter.getSelectedItemPosition()==1?"INCOME":
                    filter.getSelectedItemPosition()==2?"EXPENSE":"ALL";
            LocalDate[] range=transactionSearchDateRange(period.getSelectedItemPosition());
            String start=range==null?null:range[0].toString();
            String end=range==null?null:range[1].toString();
            String query=search.getText().toString();
            BudgetDb.TransactionListSummary allMatches=db.transactionListSummary(query,f,start,end);
            List<BudgetDb.TransactionRecord> items=db.transactions(
                    query,f,start,end,transactionVisibleLimit,0);
            LinearLayout totals=card();
            totals.addView(text("נמצאו "+allMatches.count+" תנועות",13,Color.rgb(20,48,91),true));
            totals.addView(text(transactionSummaryTitle(f)+money(transactionSummaryTotal(f,allMatches)),
                    19,Color.rgb(37,99,235),true));
            if("ALL".equals(f)) {
                String summaryDetails="הכנסות: "+money(allMatches.incomeTotal)+"  ·  הוצאות: "+
                        money(allMatches.expenseTotal)+"  ·  מאזן: "+
                        money(allMatches.incomeTotal-allMatches.expenseTotal);
                totals.addView(text(summaryDetails,11,Color.rgb(103,122,148),false));
            }
            if(range!=null)totals.addView(text("טווח: "+DateFormats.display(start)+" – "+
                    DateFormats.display(end),10,Color.rgb(103,122,148),false));
            summary.addView(totals);
            if(items.isEmpty())list.addView(emptyMessage("לא נמצאו תנועות מתאימות."));
            for(BudgetDb.TransactionRecord t:items)
                list.addView(transactionCard(t),params(-1,-2,0,0,0,8));
            if(allMatches.count>items.size()) {
                long remaining=allMatches.count-items.size();
                long nextPage=Math.min((long)TRANSACTION_PAGE_SIZE,remaining);
                list.addView(actionButton("טען עוד "+nextPage+" תנועות",Color.rgb(31,103,210),()->{
                    transactionVisibleLimit+=TRANSACTION_PAGE_SIZE;
                    refreshAction[0].run();
                    if(transactionListScroll!=null)
                        transactionListScroll.post(()->transactionListScroll.fullScroll(View.FOCUS_DOWN));
                }),params(-1,44,0,6,0,10));
                list.addView(text("הוצגו "+items.size()+" מתוך "+allMatches.count+" תנועות",
                        10,Color.rgb(103,122,148),false),params(-1,-2,0,0,0,8));
            }
        };
        android.os.Handler searchHandler=new android.os.Handler(android.os.Looper.getMainLooper());
        Runnable debouncedRefresh=()->{
            if(search.isAttachedToWindow())refreshAction[0].run();
        };
        search.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int st,int c,int a){}
            public void onTextChanged(CharSequence s,int st,int before,int count){
                transactionSearchText=s.toString();
                transactionListScrollY=0;
                transactionVisibleLimit=TRANSACTION_PAGE_SIZE;
                searchHandler.removeCallbacks(debouncedRefresh);
                searchHandler.postDelayed(debouncedRefresh,250L);
            }
            public void afterTextChanged(android.text.Editable e){}
        });
        android.widget.AdapterView.OnItemSelectedListener refreshListener=
                new android.widget.AdapterView.OnItemSelectedListener(){
                    public void onItemSelected(android.widget.AdapterView<?> p,View v,int pos,long id){
                        if(p==filter)transactionFilterPosition=pos;
                        if(p==period)transactionPeriodPosition=pos;
                        transactionListScrollY=0;
                        transactionVisibleLimit=TRANSACTION_PAGE_SIZE;
                        refreshAction[0].run();
                    }
                    public void onNothingSelected(android.widget.AdapterView<?> p){}
                };
        filter.setOnItemSelectedListener(refreshListener);
        period.setOnItemSelectedListener(refreshListener);
        refreshAction[0].run();
        if(transactionListScroll!=null) {
            int restoreY=transactionListScrollY;
            transactionListScroll.post(()->transactionListScroll.scrollTo(0,restoreY));
        }
    }

    private LocalDate[] transactionSearchDateRange(int period) {
        LocalDate today=LocalDate.now();
        if(period==0)return null;
        if(period==1){
            return StatisticsPeriods.range(today,StatisticsPeriods.WEEK,budgetCycleStartDay());
        }
        if(period==2)return BudgetCycle.range(today,budgetCycleStartDay());
        LocalDate start=today.withDayOfYear(1);
        return new LocalDate[]{start,start.withDayOfYear(start.lengthOfYear())};
    }

    private View transactionCard(BudgetDb.TransactionRecord t) {
        LinearLayout c=card();
        c.setOnClickListener(v->showTransactionActions(t));
        LinearLayout line=row();

        line.addView(categoryIconView(t.categoryIcon,48,softCategoryColor(t.categoryId)),
                params(48,48,0,0,0,0));

        LinearLayout details=new LinearLayout(this);
        details.setOrientation(LinearLayout.VERTICAL);
        details.setPadding(dp(10),0,0,0);
        details.addView(text(t.categoryName,14,Color.rgb(29,67,119),true));
        String shownDate=DateFormats.display(t.date);
        String description=(t.note==null||t.note.trim().isEmpty())?shownDate:t.note+"  ·  "+shownDate;
        TextView descriptionView=text(description,11,Color.rgb(103,122,148),false);
        descriptionView.setMaxLines(2);
        descriptionView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        details.addView(descriptionView);
        String paymentName=(t.payment==null||t.payment.trim().isEmpty())?"לא צוין":t.payment;
        details.addView(text(paymentSymbol(paymentName)+" "+paymentName,10,Color.rgb(105,120,143),false));
        if(t.recurringId>0){
            BudgetDb.RecurringRule rule=recurringRuleCache.get(t.recurringId);
            String end=rule==null?"לא זמין":displayEndDate(rule.endDate);
            details.addView(text("↻ מחזורי · מסתיים: "+end,10,Color.rgb(37,99,235),true));
        }
        line.addView(details,new LinearLayout.LayoutParams(0,-2,1));

        boolean inc="INCOME".equals(t.type);
        TextView transactionAmount=text((inc?"+":"−")+money(t.amount),15,
                inc?Color.rgb(35,145,112):Color.rgb(190,74,91),true);
        transactionAmount.setMaxLines(1);
        transactionAmount.setAutoSizeTextTypeUniformWithConfiguration(10,15,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        line.addView(transactionAmount);
        c.addView(line);
        return c;
    }

    private void showTransactionActions(BudgetDb.TransactionRecord t) {
        boolean recurring=t.recurringId>0;
        String[] actions=recurring
                ?new String[]{"עריכת תנועה זו בלבד","עריכת תנועה זו ועדכון ההוראה להמשך",
                        "עריכת ההוראה המחזורית","מחיקת תנועה"}
                :new String[]{"עריכת תנועה","מחיקת תנועה"};
        showTrackedAlert(new AlertDialog.Builder(this).setTitle(categoryIconLabel(t.categoryIcon)+" "+t.categoryName)
            .setItems(actions,(d,w)->{
                if(w==0)showTransactionDialog(t.type,t,false);
                else if(recurring&&w==1)showTransactionDialog(t.type,t,true);
                else if(recurring&&w==2) {
                    BudgetDb.RecurringRule rule=db.recurringRule(t.recurringId);
                    if(rule==null)toast("ההוראה המחזורית כבר אינה קיימת");
                    else showRecurringDialog(rule.type,rule);
                } else if(recurring) {
                    showTrackedAlert(new AlertDialog.Builder(this).setTitle("מחיקת תנועה מחזורית")
                            .setMessage("אפשר למחוק רק את התנועה הזאת ולהשאיר את ההוראה פעילה, או למחוק את ההוראה מההגדרות. במקרה השני כל התנועות שכבר נרשמו יישארו בהיסטוריה כתנועות רגילות.")
                            .setNegativeButton("אפשרויות נוספות", (x,y)->confirmDeleteRecurringRule(t))
                            .setNeutralButton("ביטול",null)
                            .setPositiveButton("רק תנועה זו",(x,y)->{
                                db.deleteTransaction(t.id);
                                toast("התנועה נמחקה; ההוראה המחזורית נשארה פעילה");
                                render();
                            }).create());                } else showTrackedAlert(new AlertDialog.Builder(this).setTitle("מחיקת תנועה")
                    .setMessage("למחוק את התנועה של "+money(t.amount)+"? לא ניתן לבטל את המחיקה.")
                    .setNegativeButton("ביטול",null).setPositiveButton("מחיקה",(x,y)->{db.deleteTransaction(t.id);toast("התנועה נמחקה");render();}).create());
            }).create());
    }

    private void confirmDeleteRecurringRule(BudgetDb.TransactionRecord transaction) {
        showTrackedAlert(new AlertDialog.Builder(this)
                .setTitle("מחיקת ההוראה המחזורית")
                .setMessage("הפעולה תעצור את כל החיובים העתידיים של ההוראה. התנועות שכבר נרשמו יישארו בהיסטוריה כתנועות רגילות. האם למחוק את ההוראה?")
                .setNegativeButton("ביטול",null)
                .setPositiveButton("כן, למחוק את ההוראה",(dialog,which)->{
                    db.deleteRecurringAndTransactions(transaction.recurringId);
                    toast("ההוראה נמחקה; התנועות שכבר נרשמו נשמרו");
                    render();
                }).create());
    }

    private void showTransactionDialog(String type,BudgetDb.TransactionRecord existing) {
        showTransactionDialog(type,existing,false);
    }

    private void showTransactionDialog(String type,BudgetDb.TransactionRecord existing,boolean applyToFuture) {
        List<BudgetDb.Category> cats=db.categories(type);
        if(existing!=null) {
            boolean found=false;
            for(BudgetDb.Category category:cats)if(category.id==existing.categoryId){found=true;break;}
            if(!found)cats.add(new BudgetDb.Category(existing.categoryId,existing.categoryName,
                    existing.categoryIcon,type,0,0,0));
        }
        if(cats.isEmpty()){toast("אין קטגוריות לסוג זה. הוסף קטגוריה בהגדרות.");return;}
        LinearLayout form=formBox();
        EditText amount=edit("סכום בשקלים",InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        amount.setTextDirection(View.TEXT_DIRECTION_LTR);
        amount.setGravity(Gravity.CENTER_VERTICAL|Gravity.LEFT);
        EditText note=edit("תיאור / הערות (לא חובה)",InputType.TYPE_CLASS_TEXT);
        EditText date=edit("תאריך DD/MM/YY או DD/MM (ללא שנה = השנה הנוכחית)",InputType.TYPE_CLASS_TEXT);
        date.setText(DateFormats.display(LocalDate.now().toString()));date.setTextDirection(View.TEXT_DIRECTION_LTR);
        Spinner cat=spinner(cats.toArray(new BudgetDb.Category[0]));
        if(existing==null){
            String preferredCategory="EXPENSE".equals(type)?"מזון וקניות":"הכנסה נוספת";
            for(int i=0;i<cats.size();i++){
                if(preferredCategory.equals(cats.get(i).name)){cat.setSelection(i);break;}
            }
        }
        Spinner payment=paymentSpinner(existing==null?null:existing.payment,
                "EXPENSE".equals(type)?1:0);
        form.addView(fieldLabel("סכום"));form.addView(amount);
        form.addView(fieldLabel("קטגוריה"));form.addView(cat);
        form.addView(fieldLabel("תיאור"));form.addView(note);
        form.addView(fieldLabel("תאריך"));form.addView(date);
        form.addView(fieldLabel("אמצעי תשלום"));form.addView(payment);

        CheckBox recurringCheck=null;
        Spinner repeatFrequency=null;
        RecurrenceEndControls endControls=null;
        CheckBox linkMatchingManual=null;
        TextView linkMatchingPreview=null;
        LinearLayout recurrenceOptionsPanel=null;
        if(existing==null||existing.recurringId==0) {
            recurringCheck=new CheckBox(this);
            recurringCheck.setText("הפוך את התנועה הזו למחזורית");
            recurringCheck.setTextSize(13);
            recurringCheck.setTextColor(Color.rgb(29,67,119));
            recurringCheck.setButtonTintList(android.content.res.ColorStateList.valueOf(Color.rgb(31,103,210)));
            form.addView(recurringCheck,params(-1,-2,0,8,0,0));
            LinearLayout recurrenceOptions=new LinearLayout(this);
            recurrenceOptionsPanel=recurrenceOptions;
            recurrenceOptions.setOrientation(LinearLayout.VERTICAL);
            recurrenceOptions.setVisibility(View.GONE);
            recurrenceOptions.setPadding(dp(8),dp(4),dp(8),dp(4));
            repeatFrequency=spinner(frequencyLabels);
            recurrenceOptions.addView(fieldLabel("תדירות"));
            recurrenceOptions.addView(repeatFrequency);
            endControls=addRecurringEndControls(recurrenceOptions,date);
            if(existing==null||existing.recurringId==0) {
                linkMatchingManual=new CheckBox(this);
                linkMatchingManual.setText(existing==null
                        ?"לבדוק תנועה ידנית קיימת למועד הראשון"
                        :"לשייך תנועות ידניות קיימות שמתאימות להוראה");
                linkMatchingManual.setTextSize(12);
                linkMatchingManual.setTextColor(Color.rgb(29,67,119));
                linkMatchingManual.setButtonTintList(android.content.res.ColorStateList.valueOf(Color.rgb(31,103,210)));
                linkMatchingManual.setChecked(true);
                recurrenceOptions.addView(linkMatchingManual,params(-1,-2,0,7,0,0));
                recurrenceOptions.addView(text(existing==null
                        ?"אם כבר קיימת תנועה ידנית באותו סוג, קטגוריה וסכום בתקופת החיוב הראשונה, תוצג אפשרות לקשר אותה במקום ליצור תנועה כפולה. אפשר לבחור במפורש ליצור חיוב נוסף אם מדובר בהוצאה נפרדת."
                        :"כברירת מחדל יישויכו תנועות ידניות עם אותו סוג, קטגוריה וסכום בתקופות החיוב המתאימות, גם אם התיאור שונה. בדוק את מספר התנועות לפני השמירה; אפשר לבטל סימון אם הן אינן חלק מאותה סדרה.",
                        10,Color.rgb(103,122,148),false),params(-1,-2,0,1,0,0));
                linkMatchingPreview=text("מחשב כמה תנועות קיימות ניתן לשייך...",10,
                        Color.rgb(45,92,158),true);
                recurrenceOptions.addView(linkMatchingPreview,params(-1,-2,0,5,0,0));
            }
            form.addView(recurrenceOptions);
            CheckBox toggle=recurringCheck;
            toggle.setOnCheckedChangeListener((button,checked)->
                    recurrenceOptions.setVisibility(checked?View.VISIBLE:View.GONE));
        } else {
            String scopeMessage=applyToFuture
                    ?"↻ התנועה הזו וההוראה יעודכנו. חיובים עתידיים שטרם נרשמו יתעדכנו; היסטוריה שכבר נרשמה לא תשוכתב. יום החיוב הבא נשאר כפי שהיה."
                    :"↻ השינוי יחול רק על התנועה הזו. ההוראה והחיובים הבאים לא ישתנו.";
            TextView notice=text(scopeMessage,11,Color.rgb(37,99,235),true);
            form.addView(notice,params(-1,-2,0,8,0,0));
            if(applyToFuture)
                form.addView(text("לשינוי יום החיוב הבא, יש לערוך את ההוראה המחזורית בנפרד.",
                        10,Color.rgb(103,122,148),false),params(-1,-2,0,3,0,0));
        }

        if(existing!=null) {
            amount.setText(String.format(Locale.US,"%.2f",existing.amount/100.0));
            note.setText(existing.note==null?"":existing.note);
            date.setText(DateFormats.display(existing.date));
            for(int i=0;i<cats.size();i++)if(cats.get(i).id==existing.categoryId){cat.setSelection(i);break;}

        }
        CheckBox recurringToggle=recurringCheck;
        Spinner frequencyChoice=repeatFrequency;
        RecurrenceEndControls selectedEndControls=endControls;
        CheckBox linkMatchingManualToggle=linkMatchingManual;
        TextView manualLinkPreview=linkMatchingPreview;
        LinearLayout recurringOptionsView=recurrenceOptionsPanel;
        boolean[] linkConfirmationAccepted={false};
        boolean[] futureDateConfirmed={false};
        int[] retroactiveRecurringChoice={0};
        java.util.Set<Long> selectedManualTransactionIds=new java.util.LinkedHashSet<>();
        date.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){
                futureDateConfirmed[0]=false;
                retroactiveRecurringChoice[0]=0;
            }
            public void afterTextChanged(android.text.Editable s){}
        });
        if(manualLinkPreview!=null) {
            Runnable refreshLinkPreview=()->{
                linkConfirmationAccepted[0]=false;
                selectedManualTransactionIds.clear();
                refreshManualRecurringLinkPreview(manualLinkPreview,
                    amount,note,cat,date,frequencyChoice,selectedEndControls,
                    linkMatchingManualToggle,recurringToggle,existing==null?0:existing.id,type);
            };
            android.text.TextWatcher previewWatcher=new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence s,int start,int count,int after){}
                public void onTextChanged(CharSequence s,int start,int before,int count){
                    retroactiveRecurringChoice[0]=0;
                    refreshLinkPreview.run();
                }
                public void afterTextChanged(android.text.Editable s){}
            };
            amount.addTextChangedListener(previewWatcher);
            note.addTextChangedListener(previewWatcher);
            date.addTextChangedListener(previewWatcher);
            if(selectedEndControls!=null) {
                selectedEndControls.endDate.addTextChangedListener(previewWatcher);
                selectedEndControls.months.addTextChangedListener(previewWatcher);
                // Keep the original listener that reveals/hides the end-date fields.
                // The link-preview callback must be composed, not installed as a replacement.
                selectedEndControls.modeChanged=refreshLinkPreview;
            }
            cat.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
                public void onItemSelected(AdapterView<?> parent,View view,int position,long id){
                    refreshLinkPreview.run();
                }
                public void onNothingSelected(AdapterView<?> parent){}
            });
            if(frequencyChoice!=null)frequencyChoice.setOnItemSelectedListener(
                    new AdapterView.OnItemSelectedListener(){
                        public void onItemSelected(AdapterView<?> parent,View view,int position,long id){
                            retroactiveRecurringChoice[0]=0;
                            refreshDurationPreview(selectedEndControls,date,null,null);
                            refreshLinkPreview.run();
                        }
                        public void onNothingSelected(AdapterView<?> parent){}
                    });
            if(linkMatchingManualToggle!=null)
                linkMatchingManualToggle.setOnCheckedChangeListener((button,checked)->refreshLinkPreview.run());
            if(recurringToggle!=null)recurringToggle.setOnCheckedChangeListener((button,checked)->{
                retroactiveRecurringChoice[0]=0;
                if(recurringOptionsView!=null)
                    recurringOptionsView.setVisibility(checked?View.VISIBLE:View.GONE);
                refreshLinkPreview.run();
            });
            refreshLinkPreview.run();
        }
        showFormDialog(existing==null?("הוספת "+("INCOME".equals(type)?"הכנסה":"הוצאה")):"עריכת תנועה",
                form,existing==null?"שמירה":"עדכון",()->{
            long value=parseMoney(amount.getText().toString());
            String rawDate=date.getText().toString().trim();
            String dt=DateFormats.toIsoNearest(rawDate,LocalDate.now());
            if(value<=0){amount.setError("הזן סכום תקין");return false;}
            if(dt==null){date.setError("הזן תאריך תקין בפורמט DD/MM או DD/MM/YY");return false;}
            LocalDate parsedTransactionDate=LocalDate.parse(dt);
            long distanceFromToday=Math.abs(java.time.temporal.ChronoUnit.DAYS.between(
                    LocalDate.now(),parsedTransactionDate));
            boolean yearlessFuture=!DateFormats.hasExplicitYear(rawDate)&&
                    parsedTransactionDate.isAfter(LocalDate.now());
            boolean distantDate=distanceFromToday>180;
            if(!futureDateConfirmed[0]&&(yearlessFuture||distantDate)) {
                String interpretation=!DateFormats.hasExplicitYear(rawDate)
                        ?"לא הוזנה שנה, ולכן נבחרה השנה הקרובה ביותר לתאריך של היום."
                        :"הוזנה שנה מפורשת.";
                String reason=distantDate
                        ?"התאריך רחוק ביותר משישה חודשים מהיום."
                        :"התאריך נמצא בעתיד.";
                showTrackedAlert(new AlertDialog.Builder(this)
                        .setTitle("בדיקת התאריך והשנה")
                        .setMessage(interpretation+"\n"+reason+"\nהתאריך שיישמר: "+
                                DateFormats.display(dt)+".\nבדוק שהשנה והתאריך נכונים לפני השמירה.")
                        .setNegativeButton("חזרה לתיקון",null)
                        .setPositiveButton("כן, התאריך נכון",(dialog,which)->{
                            futureDateConfirmed[0]=true;
                            toast("התאריך אושר. לחץ שוב על שמירה להשלמת הפעולה.");
                        }).create());
                return false;
            }
            if(rejectDateBeforeDataStart(dt,existing==null?null:existing.date,date))return false;
            BudgetDb.Category selected=(BudgetDb.Category)cat.getSelectedItem();
            if(selected==null){toast("בחר קטגוריה");return false;}
            String description=note.getText().toString().trim();
            String pay=selectedPayment(payment,existing==null?null:existing.payment);
            boolean makeRecurring=recurringToggle!=null&&recurringToggle.isChecked();
            boolean linkManualTransactions=linkMatchingManualToggle!=null&&linkMatchingManualToggle.isChecked();
            if(makeRecurring&&(existing==null||existing.recurringId==0)&&retroactiveRecurringChoice[0]==0) {
                String frequency=frequencyCodes[frequencyChoice.getSelectedItemPosition()];
                String catchUpEnd=resolveRecurringEndDate(selectedEndControls,dt,LocalDate.parse(dt));
                if(catchUpEnd==null)return false;
                try {
                    List<LocalDate> missed=previewPastDueRecurringDates(
                            LocalDate.parse(dt),frequency,catchUpEnd,true);
                    if(!missed.isEmpty()) {
                        promptPastDueRecurringChoice(missed,value,true,retroactiveRecurringChoice);
                        return false;
                    }
                } catch(Exception error) {
                    toast(error.getMessage()==null?"לא ניתן לחשב את מועדי החיוב שהוחמצו":error.getMessage());
                    return false;
                }
            }
            if((existing==null||existing.recurringId==0)&&makeRecurring&&
                    linkManualTransactions&&!linkConfirmationAccepted[0]) {
                String frequency=frequencyCodes[frequencyChoice.getSelectedItemPosition()];
                String endDate=resolveRecurringEndDate(selectedEndControls,dt,LocalDate.parse(dt));
                if(endDate==null)return false;
                List<BudgetDb.ManualOccurrenceMatch> matches=existing==null
                        ?db.previewManualTransactionsForNewRecurring(type,value,selected,dt,frequency,description,pay)
                        :db.previewMatchingManualOccurrenceDetails(
                                existing.id,type,value,selected.id,dt,frequency,description,endDate);
                if(!matches.isEmpty()) {
                    String[] labels=new String[matches.size()];
                    boolean[] selectedChoices=new boolean[matches.size()];
                    java.util.Set<String> preselectedDueDates=new java.util.HashSet<>();
                    for(int i=0;i<matches.size();i++) {
                        BudgetDb.ManualOccurrenceMatch match=matches.get(i);
                        String noteText=match.note==null||match.note.trim().isEmpty()
                                ?"ללא תיאור":match.note.trim();
                        String paymentText=match.manualPayment==null||match.manualPayment.trim().isEmpty()
                                ?"לא צוין":match.manualPayment.trim();
                        labels[i]=DateFormats.display(match.date)+" · "+
                                String.format(Locale.US,"%.2f ₪",match.amount/100.0)+
                                " · "+paymentText+" · "+noteText+" · חיוב "+DateFormats.display(match.matchedDue);
                        // Preselect no more than one exact-amount transaction per
                        // due date. Other candidates remain visible for an explicit choice.
                        selectedChoices[i]=match.amount==value&&preselectedDueDates.add(match.matchedDue);
                    }
                    showTrackedAlert(new AlertDialog.Builder(this)
                            .setTitle(existing==null
                                    ?"האם לקשר תנועה קיימת למועד הראשון?"
                                    :"בחירת תנועות לשיוך — אחת לכל מועד חיוב")
                            .setMultiChoiceItems(labels,selectedChoices,(dialog,which,isChecked)->{
                                if(isChecked) {
                                    String selectedDue=matches.get(which).matchedDue;
                                    AlertDialog choiceDialog=(AlertDialog)dialog;
                                    for(int i=0;i<matches.size();i++) {
                                        if(i!=which&&selectedDue.equals(matches.get(i).matchedDue)) {
                                            selectedChoices[i]=false;
                                            choiceDialog.getListView().setItemChecked(i,false);
                                        }
                                    }
                                }
                                selectedChoices[which]=isChecked;
                            })
                            .setNegativeButton("ביטול",null)
                            .setPositiveButton(existing==null?"אישור":"אישור בחירה",(dialog,which)->{
                                selectedManualTransactionIds.clear();
                                for(int i=0;i<matches.size();i++)
                                    if(selectedChoices[i])selectedManualTransactionIds.add(matches.get(i).transactionId);
                                if(existing==null&&selectedManualTransactionIds.isEmpty()) {
                                    showTrackedAlert(new AlertDialog.Builder(this)
                                            .setTitle("לא נבחרה תנועה לקישור")
                                            .setMessage("שמירת ההוראה תיצור תנועה מחזורית חדשה בנוסף לתנועות הידניות שנמצאו. האם מדובר בתשלום נפרד ולא באותה הוצאה?")
                                            .setNegativeButton("חזרה לבחירה",null)
                                            .setPositiveButton("כן, ליצור חיוב נוסף",(confirm,choice)->{
                                                linkConfirmationAccepted[0]=true;
                                                toast("אושר ליצור תנועה נוספת. לחץ שוב על שמירה.");
                                            }).create());
                                } else {
                                    linkConfirmationAccepted[0]=true;
                                    if(existing==null) {
                                        toast("התנועה הקיימת נבחרה לקישור. לחץ שוב על שמירה כדי להשתמש בה כמועד הראשון.");
                                    } else {
                                        toast("נבחרו "+selectedManualTransactionIds.size()+
                                                " תנועות לשיוך. לחץ שוב על שמירה להשלמת הפעולה.");
                                    }
                                }
                            })
                            .create());
                    return false;
                }
            }
            if(existing!=null&&existing.recurringId>0&&applyToFuture) {
                BudgetDb.RecurringRule rule=db.recurringRule(existing.recurringId);
                if(rule==null){toast("ההוראה המחזורית כבר אינה קיימת");return false;}
                try {
                    db.updateRecurringFromTransaction(existing.recurringId,existing.id,type,value,selected,
                            description,dt,pay,rule.frequency,rule.endDate);
                } catch(android.database.sqlite.SQLiteConstraintException duplicate) {
                    date.setError("כבר קיים חיוב של ההוראה בתאריך הזה");
                    return false;
                } catch(IllegalStateException blocked) {
                    toast(blocked.getMessage()==null?"יש לפתור מועדים שממתינים להחלטה לפני העריכה":blocked.getMessage());
                    return false;
                } catch(IllegalArgumentException invalid) {
                    String message=invalid.getMessage();
                    date.setError(message==null||message.trim().isEmpty()
                            ?"נתוני ההוראה אינם תקינים":message);
                    return false;
                }
                processRecurringInBackground();
            } else if(makeRecurring) {
                String frequency=frequencyCodes[frequencyChoice.getSelectedItemPosition()];
                LocalDate next=nextOccurrence(LocalDate.parse(dt),frequency);
                String endDate=resolveRecurringEndDate(selectedEndControls,dt,LocalDate.parse(dt));
                if(endDate==null)return false;
                String endMode=recurringEndMode(selectedEndControls);
                int durationMonths=recurringDurationMonths(selectedEndControls);
                if(existing==null) {
                    long existingManualId=0;
                    if(linkManualTransactions&&!selectedManualTransactionIds.isEmpty()) {
                        if(selectedManualTransactionIds.size()!=1) {
                            toast("אפשר לבחור תנועה ידנית אחת בלבד עבור המועד הראשון.");
                            return false;
                        }
                        existingManualId=selectedManualTransactionIds.iterator().next();
                    }
                    db.addTransactionWithRecurring(type,value,selected,description,dt,pay,
                            frequency,endDate,endMode,durationMonths,existingManualId,
                            retroactiveRecurringChoice[0]==2);
                } else db.updateTransactionWithRecurring(existing.id,type,value,selected,description,dt,pay,
                        frequency,endDate,endMode,durationMonths,
                        linkManualTransactions?selectedManualTransactionIds:java.util.Collections.emptySet());
                processRecurringInBackground();
            } else if(existing==null)db.addTransaction(type,value,selected,description,dt,pay);
            else db.updateTransaction(existing.id,type,value,selected,description,dt,pay);
            toast(existing!=null&&existing.recurringId>0&&applyToFuture
                    ?"התנועה והחיובים הבאים עודכנו"
                    :makeRecurring&&existing==null&&!selectedManualTransactionIds.isEmpty()
                            ?"ההוראה נשמרה והתנועה הידנית הקיימת קושרה אליה"
                            :makeRecurring?"התנועה נשמרה כהוראה מחזורית"
                            :(existing==null?"התנועה נשמרה":"התנועה עודכנה"));
            render();
            return true;
        });
    }

    private void refreshManualRecurringLinkPreview(TextView preview,EditText amount,EditText note,
            Spinner category,EditText date,Spinner frequency,RecurrenceEndControls endControls,
            CheckBox linkMatchingManual,CheckBox recurringToggle,long firstTransactionId,String transactionType) {
        if(preview==null)return;
        if(recurringToggle!=null&&!recurringToggle.isChecked()){preview.setText("הפעל את האפשרות המחזורית כדי לראות כמה תנועות ניתן לשייך.");return;}
        if(linkMatchingManual==null||!linkMatchingManual.isChecked()){preview.setText("לא ישויכו תנועות ידניות קיימות.");return;}
        BudgetDb.Category selected=(BudgetDb.Category)category.getSelectedItem();
        if(selected==null||frequency==null||frequency.getSelectedItemPosition()<0){preview.setText("בחר קטגוריה ותדירות כדי לחשב את השיוך.");return;}
        Long cents=MoneyParser.parseCents(amount.getText().toString());
        String isoDate=DateFormats.toIsoNearest(date.getText().toString().trim(),LocalDate.now());
        if(cents==null||cents<=0||isoDate==null){preview.setText("הזן סכום ותאריך תקינים כדי לחשב את השיוך.");return;}
        try{
            String frequencyCode=frequencyCodes[frequency.getSelectedItemPosition()];
            String resolvedEnd=resolveRecurringEndDate(endControls,isoDate,LocalDate.parse(isoDate));
            if(resolvedEnd==null){preview.setText("בדוק את תאריך הסיום או את משך ההוראה.");return;}
            List<BudgetDb.ManualOccurrenceMatch> matches=firstTransactionId>0
                    ?db.previewMatchingManualOccurrenceDetails(firstTransactionId,transactionType,cents,
                            selected.id,isoDate,frequencyCode,note.getText().toString().trim(),resolvedEnd)
                    :db.previewManualTransactionsForNewRecurring(transactionType,cents,selected,
                            isoDate,frequencyCode);
            if(matches.isEmpty()) {
                preview.setText(firstTransactionId>0
                        ?"לא נמצאו תנועות ידניות נוספות בתקופות החיוב המתאימות."
                        :"לא נמצאה תנועה ידנית קיימת שמתאימה למועד הראשון.");
            } else {
                StringBuilder details=new StringBuilder("נמצאו ").append(matches.size())
                        .append(" תנועות מועמדות. לפני השמירה תוכל לבחור כל תנועה בנפרד:");
                int shown=Math.min(3,matches.size());
                for(int i=0;i<shown;i++) {
                    BudgetDb.ManualOccurrenceMatch match=matches.get(i);
                    String paymentText=match.manualPayment==null||match.manualPayment.trim().isEmpty()
                            ?"לא צוין":match.manualPayment.trim();
                    details.append("\n").append(DateFormats.display(match.date)).append(" · ")
                            .append(String.format(Locale.US,"%.2f ₪",match.amount/100.0))
                            .append(" · ").append(paymentText).append(" · ")
                            .append(match.note==null||match.note.trim().isEmpty()
                                    ?"ללא תיאור":match.note.trim());
                }
                if(matches.size()>shown)details.append("\nועוד ").append(matches.size()-shown).append(" תנועות...");
                preview.setText(details.toString());
            }
        }catch(Exception error){preview.setText("לא ניתן לחשב כרגע את מספר התנועות המתאימות. הנתונים לא שונו.");}
    }

    private class RecurrenceEndControls {
        Spinner mode;
        Runnable modeChanged;
        Runnable frequencyChanged;
        EditText endDate;
        EditText months;
        TextView endDateLabel;
        TextView monthsLabel;
        TextView preview;
    }

    private RecurrenceEndControls addRecurringEndControls(LinearLayout form,EditText anchorDate) {
        return addRecurringEndControls(form,anchorDate,null,null);
    }

    private RecurrenceEndControls addRecurringEndControls(LinearLayout form,EditText anchorDate,
            BudgetDb.RecurringRule existing,Spinner frequencySpinner) {
        RecurrenceEndControls controls=new RecurrenceEndControls();
        controls.mode=spinner(new String[]{"ללא תאריך סיום","בחירת תאריך סיום","משך בחודשים"});
        controls.endDate=edit("תאריך סיום DD/MM/YY או DD/MM (התאריך הקרוב ביותר)",InputType.TYPE_CLASS_TEXT);
        controls.endDate.setTextDirection(View.TEXT_DIRECTION_LTR);
        controls.months=edit("משך כולל מתחילת ההוראה (למשל 6)",InputType.TYPE_CLASS_NUMBER);
        controls.months.setTextDirection(View.TEXT_DIRECTION_LTR);
        controls.endDateLabel=fieldLabel("תאריך סיום");
        controls.monthsLabel=fieldLabel("משך כולל בחודשים");
        controls.preview=text("",11,Color.rgb(31,103,210),true);
        form.addView(fieldLabel("אופן סיום ההוראה"));
        form.addView(controls.mode);
        form.addView(controls.endDateLabel);
        form.addView(controls.endDate);
        form.addView(controls.monthsLabel);
        form.addView(controls.months);
        form.addView(controls.preview);
        controls.endDateLabel.setVisibility(View.GONE);
        controls.endDate.setVisibility(View.GONE);
        controls.monthsLabel.setVisibility(View.GONE);
        controls.months.setVisibility(View.GONE);
        controls.preview.setVisibility(View.GONE);
        controls.mode.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onItemSelected(android.widget.AdapterView<?> p,View v,int position,long id){
                controls.endDateLabel.setVisibility(position==1?View.VISIBLE:View.GONE);
                controls.endDate.setVisibility(position==1?View.VISIBLE:View.GONE);
                controls.monthsLabel.setVisibility(position==2?View.VISIBLE:View.GONE);
                controls.months.setVisibility(position==2?View.VISIBLE:View.GONE);
                controls.preview.setVisibility(position==2?View.VISIBLE:View.GONE);
                refreshDurationPreview(controls,anchorDate,existing,frequencySpinner);
                if(controls.modeChanged!=null)controls.modeChanged.run();
            }
            public void onNothingSelected(android.widget.AdapterView<?> p){}
        });
        android.text.TextWatcher previewWatcher=new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int st,int count,int after){}
            public void onTextChanged(CharSequence s,int st,int before,int count){
                refreshDurationPreview(controls,anchorDate,existing,frequencySpinner);
            }
            public void afterTextChanged(android.text.Editable e){}
        };
        controls.months.addTextChangedListener(previewWatcher);
        anchorDate.addTextChangedListener(previewWatcher);
        if(frequencySpinner!=null) {
            frequencySpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
                public void onItemSelected(android.widget.AdapterView<?> p,View v,int position,long id){
                    refreshDurationPreview(controls,anchorDate,existing,frequencySpinner);
                    if(controls.frequencyChanged!=null)controls.frequencyChanged.run();
                }
                public void onNothingSelected(android.widget.AdapterView<?> p){}
            });
        }
        return controls;
    }

    private void refreshDurationPreview(RecurrenceEndControls controls,EditText anchorDate) {
        refreshDurationPreview(controls,anchorDate,null,null);
    }

    private void refreshDurationPreview(RecurrenceEndControls controls,EditText anchorDate,
            BudgetDb.RecurringRule existing,Spinner frequencySpinner) {
        if(controls==null||controls.mode.getSelectedItemPosition()!=2)return;
        try {
            int months=Integer.parseInt(controls.months.getText().toString().trim());
            if(months<1||months>600){controls.preview.setText("יש להזין משך בין חודש אחד ל־600 חודשים");return;}
            String startIso=DateFormats.toIso(anchorDate.getText().toString().trim());
            if(startIso==null)throw new IllegalArgumentException("invalid anchor date");
            LocalDate start=LocalDate.parse(startIso);
            LocalDate calculated;
            if(existing!=null) {
                String frequency=existing.frequency;
                if(frequencySpinner!=null) {
                    int selected=frequencySpinner.getSelectedItemPosition();
                    if(selected>=0&&selected<frequencyCodes.length)frequency=frequencyCodes[selected];
                }
                calculated=LocalDate.parse(db.previewRecurringDurationEndDate(
                        existing.id,frequency,startIso,months));
            } else {
                calculated=RecurringDates.endDateForTotalDuration(start,months);
            }
            if(calculated.isBefore(start))
                controls.preview.setText("לא נותרו חיובים מתוכננים לפי ההוראה הנוכחית");
            else
                controls.preview.setText("תאריך הסיום המחושב למשך הכולל: "+DateFormats.display(calculated.toString()));
        } catch(Exception e) {
            controls.preview.setText("הזן תאריך ראשון ומספר חודשים כדי לחשב תאריך סיום");
        }
    }

    private String recurringEndMode(RecurrenceEndControls controls) {
        if(controls==null)return "NONE";
        switch(controls.mode.getSelectedItemPosition()) {
            case 2:return "DURATION";
            case 1:return "DATE";
            default:return "NONE";
        }
    }

    private int recurringDurationMonths(RecurrenceEndControls controls) {
        if(controls==null||controls.mode.getSelectedItemPosition()!=2)return 0;
        try{return Integer.parseInt(controls.months.getText().toString().trim());}
        catch(Exception ignored){return 0;}
    }

    private String resolveRecurringEndDate(RecurrenceEndControls controls,String anchorDate,LocalDate firstDue) {
        return resolveRecurringEndDate(controls,anchorDate,firstDue,false);
    }

    private String resolveRecurringEndDate(RecurrenceEndControls controls,String anchorDate,
            LocalDate firstDue,boolean allowAlreadyEndedRule) {
        if(controls==null)return "";
        int mode=controls.mode.getSelectedItemPosition();
        if(mode==0)return "";
        if(mode==1){
            String value=DateFormats.toIsoForward(
                    controls.endDate.getText().toString().trim(),firstDue);
            if(value==null){controls.endDate.setError("הזן תאריך סיום תקין בפורמט DD/MM/YY");return null;}
            if(!allowAlreadyEndedRule&&LocalDate.parse(value).isBefore(firstDue)){
                controls.endDate.setError("תאריך הסיום חייב להיות ביום החיוב הראשון או אחריו");return null;
            }
            return value;
        }
        String raw=controls.months.getText().toString().trim();
        int months;
        try{months=Integer.parseInt(raw);}catch(Exception e){controls.months.setError("הזן מספר חודשים");return null;}
        if(months<1||months>600){controls.months.setError("אפשר להגדיר בין חודש אחד ל־600 חודשים");return null;}
        LocalDate calculated;
        try{
            String anchorIso=DateFormats.toIso(anchorDate);
            if(anchorIso==null)throw new IllegalArgumentException("invalid anchor date");
            calculated=RecurringDates.durationEndDate(LocalDate.parse(anchorIso),months);
        }catch(Exception e){controls.months.setError("תאריך ההתחלה או משך ההוראה אינם תקינים");return null;}
        return calculated.toString();
    }

    private void showAsyncFormDialog(String title,LinearLayout form,String saveLabel,AsyncFormSaveAction saveAction) {
        Dialog dialog=new Dialog(this);
        LinearLayout shell=new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);shell.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        shell.setBackground(rounded(Color.WHITE,20));
        int compact=screenWidthDp()<360?1:0;
        shell.setPadding(dp(compact==1?7:10),dp(8),dp(compact==1?7:10),dp(8));
        TextView heading=text(title,compact==1?18:20,Color.rgb(18,45,86),true);
        heading.setPadding(dp(8),dp(7),dp(8),dp(7));shell.addView(heading,new LinearLayout.LayoutParams(-1,-2));
        View separator=new View(this);separator.setBackgroundColor(Color.rgb(215,229,248));
        shell.addView(separator,new LinearLayout.LayoutParams(-1,dp(1)));
        ScrollView scroll=new ScrollView(this);
        scroll.setFillViewport(true);scroll.setSmoothScrollingEnabled(true);scroll.setVerticalScrollBarEnabled(true);
        scroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        scroll.addView(form,new ScrollView.LayoutParams(-1,-2));
        shell.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout actions=row();
        TextView cancel=(TextView)actionButton("ביטול",Color.rgb(103,122,148),dialog::dismiss);
        TextView[] ref=new TextView[1];
        TextView save=(TextView)actionButton(saveLabel,Color.rgb(31,103,210),()->{
            TextView button=ref[0];if(button==null||!button.isEnabled())return;
            button.setEnabled(false);button.setText("בודק...");
            dialog.setCancelable(false);
            cancel.setEnabled(false);
            saveAction.save(success->runOnUiThread(()->{
                if(isFinishing()||isDestroyed()||!dialog.isShowing())return;
                if(success)dialog.dismiss();
                else {
                    dialog.setCancelable(true);
                    cancel.setEnabled(true);
                    button.setEnabled(true);
                    button.setText(saveLabel);
                }
            }));
        });
        ref[0]=save;
        actions.addView(cancel,new LinearLayout.LayoutParams(0,dp(compact==1?44:48),1));
        actions.addView(save,new LinearLayout.LayoutParams(0,dp(compact==1?44:48),1));
        shell.addView(actions,new LinearLayout.LayoutParams(-1,dp(compact==1?50:56)));
        dialog.setContentView(shell);dialog.setCancelable(true);dialog.setCanceledOnTouchOutside(false);
        trackDialog(dialog);dialog.show();
        Window window=dialog.getWindow();
        if(window!=null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams attr=window.getAttributes();attr.dimAmount=0.48f;window.setAttributes(attr);
            int margin=screenWidthDp()<360?16:24;
            int available=getResources().getDisplayMetrics().widthPixels-dp(margin);
            window.setLayout(Math.min(dp(screenWidthDp()<360?480:560),available),ViewGroup.LayoutParams.MATCH_PARENT);
            window.setGravity(getResources().getConfiguration().screenHeightDp<680?Gravity.BOTTOM:Gravity.CENTER);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
        form.getViewTreeObserver().addOnGlobalFocusChangeListener((oldFocus,newFocus)->{
            if(newFocus==null||!isDescendantOf(newFocus,form))return;
            scroll.post(()->scrollFocusedField(scroll,newFocus));
        });
        scroll.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            Window dialogWindow=dialog.getWindow();
            View focused=dialogWindow==null?null:dialogWindow.getCurrentFocus();
            if(focused!=null&&isDescendantOf(focused,form))scroll.post(()->scrollFocusedField(scroll,focused));
        });
    }

    private void showFormDialog(String title,LinearLayout form,String saveLabel,FormSaveAction saveAction) {
        showFormDialog(title,form,saveLabel,saveAction,null);
    }
    private void showFormDialog(String title,LinearLayout form,String saveLabel,
            FormSaveAction saveAction,Runnable afterDismiss) {
        Dialog dialog=new Dialog(this);
        LinearLayout shell=new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        shell.setBackground(rounded(Color.WHITE,20));
        int compact = screenWidthDp() < 360 ? 1 : 0;
        shell.setPadding(dp(compact==1?7:10),dp(8),dp(compact==1?7:10),dp(8));
        TextView heading=text(title,compact==1?18:20,Color.rgb(18,45,86),true);
        heading.setPadding(dp(8),dp(7),dp(8),dp(7));
        shell.addView(heading,new LinearLayout.LayoutParams(-1,-2));
        View separator=new View(this);
        separator.setBackgroundColor(Color.rgb(215,229,248));
        shell.addView(separator,new LinearLayout.LayoutParams(-1,dp(1)));

        ScrollView scroll=new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setSmoothScrollingEnabled(true);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        scroll.addView(form,new ScrollView.LayoutParams(-1,-2));
        shell.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));

        LinearLayout actions=row();
        TextView cancel=(TextView)actionButton("ביטול",Color.rgb(103,122,148),dialog::dismiss);
        TextView save=(TextView)actionButton(saveLabel,Color.rgb(31,103,210),()->{
            try {
                if(saveAction.save())dialog.dismiss();
            } catch(RuntimeException error) {
                android.util.Log.e("BudgetManager","Form save failed",error);
                String message=error.getMessage();
                showTrackedAlert(new AlertDialog.Builder(this)
                        .setTitle("לא ניתן לשמור את השינויים")
                        .setMessage(message==null||message.trim().isEmpty()
                                ?"בדוק את הנתונים ונסה שוב.":message)
                        .setPositiveButton("אישור",null).create());
            }
        });
        actions.addView(cancel,new LinearLayout.LayoutParams(0,dp(compact==1?44:48),1));
        actions.addView(save,new LinearLayout.LayoutParams(0,dp(compact==1?44:48),1));
        shell.addView(actions,new LinearLayout.LayoutParams(-1,dp(compact==1?50:56)));

        dialog.setContentView(shell);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(false);
        trackDialog(dialog,afterDismiss);
        dialog.show();
        Window window=dialog.getWindow();
        if(window!=null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams attributes=window.getAttributes();
            attributes.dimAmount=0.48f;
            window.setAttributes(attributes);
            int margin=screenWidthDp()<360?16:24;
            int available=getResources().getDisplayMetrics().widthPixels-dp(margin);
            window.setLayout(Math.min(dp(screenWidthDp()<360?480:560),available),ViewGroup.LayoutParams.MATCH_PARENT);
            window.setGravity(getResources().getConfiguration().screenHeightDp<680?Gravity.BOTTOM:Gravity.CENTER);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }

        form.getViewTreeObserver().addOnGlobalFocusChangeListener((oldFocus,newFocus)->{
            if(newFocus==null||!isDescendantOf(newFocus,form))return;
            scroll.post(()->scrollFocusedField(scroll,newFocus));
        });
        scroll.addOnLayoutChangeListener((v,left,top,right,bottom,oldLeft,oldTop,oldRight,oldBottom)->{
            Window dialogWindow=dialog.getWindow();
            View focused=dialogWindow==null?null:dialogWindow.getCurrentFocus();
            if(focused!=null&&isDescendantOf(focused,form))scroll.post(()->scrollFocusedField(scroll,focused));
        });
    }

    private boolean isDescendantOf(View child,ViewGroup parent) {
        View current=child;
        while(current!=null) {
            if(current==parent)return true;
            android.view.ViewParent p=current.getParent();
            current=p instanceof View?(View)p:null;
        }
        return false;
    }

    private void scrollFocusedField(ScrollView scroll,View focused) {
        if(!focused.isShown()||scroll.getHeight()<=0)return;
        android.graphics.Rect rect=new android.graphics.Rect();
        focused.getDrawingRect(rect);
        scroll.offsetDescendantRectToMyCoords(focused,rect);
        int top=scroll.getScrollY()+dp(12);
        int bottom=scroll.getScrollY()+scroll.getHeight()-dp(18);
        if(rect.bottom>bottom)scroll.smoothScrollTo(0,rect.bottom-scroll.getHeight()+dp(30));
        else if(rect.top<top)scroll.smoothScrollTo(0,Math.max(0,rect.top-dp(20)));
    }

    private List<LocalDate> previewPastDueRecurringDates(LocalDate firstDue,String frequency,
            String endDate,boolean firstOccurrenceAlreadyRecorded) {
        LocalDate today=LocalDate.now();
        LocalDate anchor=firstDue;
        LocalDate due=firstOccurrenceAlreadyRecorded
                ?RecurringDates.next(firstDue,frequency,anchor):firstDue;
        LocalDate end=endDate==null||endDate.trim().isEmpty()?null:LocalDate.parse(endDate);
        List<LocalDate> dates=new ArrayList<>();
        while(!due.isAfter(today)&&(end==null||!due.isAfter(end))) {
            if(dates.size()>=5000)
                throw new IllegalStateException("נמצאו יותר מדי מועדי חיוב שהוחמצו. יש לבדוק את ההוראה לפני שמירה.");
            dates.add(due);
            LocalDate following=RecurringDates.next(due,frequency,anchor);
            if(!following.isAfter(due))
                throw new IllegalStateException("לוח החיובים אינו מתקדם. לא בוצעו שינויים.");
            due=following;
        }
        return dates;
    }

    private void promptPastDueRecurringChoice(List<LocalDate> dates,long amount,
            boolean firstOccurrenceAlreadyRecorded,int[] choice) {
        long total;
        try { total=Math.multiplyExact(amount,(long)dates.size()); }
        catch(ArithmeticException overflow) {
            toast("סכום החיובים שהוחמצו חורג מהמגבלה. לא בוצעו שינויים.");
            return;
        }
        StringBuilder message=new StringBuilder("נמצאו ").append(dates.size())
                .append(" מועדי חיוב שכבר עברו. אם לא תימצא תנועה ידנית מתאימה, יירשמו חיובים בסך כולל של ")
                .append(money(total)).append(".\n");
        int shown=Math.min(6,dates.size());
        for(int i=0;i<shown;i++)
            message.append("\n").append(DateFormats.display(dates.get(i).toString()));
        if(dates.size()>shown)message.append("\nועוד ").append(dates.size()-shown).append(" מועדים.");
        message.append("\n\nאפשר לרשום את המועדים שהוחמצו, או להתחיל רק מהחיוב הבא. תנועות ידניות קיימות לא יוכפלו; התאמות שדורשות בדיקה יועברו להחלטה.");
        if(firstOccurrenceAlreadyRecorded)
            message.append("\nהתנועה שהוזנה כעת תישאר רשומה גם אם תבחר לדלג על המועדים שהוחמצו.");
        showTrackedAlert(new AlertDialog.Builder(this)
                .setTitle("נמצאו חיובים שמועדיהם עברו")
                .setMessage(message.toString())
                .setNeutralButton("ביטול",null)
                .setNegativeButton("להתחיל מהמועד הבא",(dialog,which)->{
                    choice[0]=2;
                    toast("נבחר להתחיל מהמועד הבא. לחץ שוב על שמירה.");
                })
                .setPositiveButton("לרשום את המועדים שהוחמצו",(dialog,which)->{
                    choice[0]=1;
                    toast("נבחר לרשום את המועדים שהוחמצו. לחץ שוב על שמירה.");
                }).create());
    }

    private LocalDate nextOccurrence(LocalDate date,String frequency) {
        switch(frequency){
            case "DAILY": return date.plusDays(1);
            case "WEEKLY": return date.plusWeeks(1);
            case "BIMONTHLY": return date.plusMonths(2);
            case "YEARLY": return date.plusYears(1);
            default: return date.plusMonths(1);
        }
    }

    private void renderStatistics() {
        LinearLayout b=body();
        LocalDate today=LocalDate.now();
        addText(b,"סטטיסטיקה",22,Color.rgb(20,48,91),true,0,3);
        addText(b,"בחר תקופה כדי לראות את הסיכום והקטגוריות",12,Color.rgb(103,122,148),false,0,10);

        String[] periodLabels={"יום","שבוע","חודש","שנה"};
        LinearLayout tabs=row();
        for(int i=0;i<periodLabels.length;i++){
            final int selected=i;
            TextView tab=text(periodLabels[i],13,statisticsPeriod==i?Color.WHITE:Color.rgb(45,92,158),true);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(dp(7),dp(10),dp(7),dp(10));
            tab.setBackground(rounded(statisticsPeriod==i?Color.rgb(37,99,235):Color.WHITE,13));
            tab.setOnClickListener(v->{statisticsPeriod=selected;render();});
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(44),1);
            if(i>0)lp.setMargins(dp(4),0,0,0);
            tabs.addView(tab,lp);
        }
        b.addView(tabs,params(-1,-2,0,0,0,12));

        LocalDate[] selectedRange=statisticsDateRange(statisticsPeriod);
        LocalDate periodStart=selectedRange[0],periodEnd=selectedRange[1];
        addText(b,periodLabels[statisticsPeriod]+" · "+DateFormats.display(periodStart.toString())+
                " – "+DateFormats.display(periodEnd.toString()),13,Color.rgb(45,92,158),true,0,8);
        if(statisticsPeriod==StatisticsPeriods.MONTH && budgetCycleStartDay()!=1) {
            addText(b,"החודש מחושב לפי מחזור התקציב שמתחיל ביום "+
                    budgetCycleStartDay()+" בכל חודש.",10,Color.rgb(103,122,148),false,0,8);
        }

        long periodIncome=db.sumIncludingRecurringForecast("INCOME",periodStart.toString(),periodEnd.toString());
        long periodExpense=db.sumIncludingRecurringForecast("EXPENSE",periodStart.toString(),periodEnd.toString());
        View incomeSummary=summaryCard("הכנסות",periodIncome,"↗",Color.rgb(35,145,112));
        View expenseSummary=summaryCard("הוצאות",periodExpense,"↘",Color.rgb(190,74,91));
        incomeSummary.setOnClickListener(v->showAggregateDetails("INCOME"));
        expenseSummary.setOnClickListener(v->showAggregateDetails("EXPENSE"));
        addSummaryPair(b,incomeSummary,expenseSummary,8);
        long net=periodIncome-periodExpense;
        View netSummary=infoCard("מאזן התקופה הנבחרת · "+periodLabels[statisticsPeriod],money(net),
                net>=0?Color.rgb(35,145,112):Color.rgb(190,74,91));
        netSummary.setOnClickListener(v->showAggregateDetails("ALL"));
        b.addView(netSummary,params(-1,-2,0,0,0,5));
        addText(b,"זהו ההפרש בין ההכנסות להוצאות בתקופה שבחרת בלבד. הוא כולל הוראות מחזוריות צפויות, ואינו כולל יתרת פתיחה או תקופות קודמות.",
                10,Color.rgb(103,122,148),false,0,10);
        long overallBalance=db.balance();
        View overallBalanceCard=infoCard("יתרה כוללת · זהה למסך הראשי · לחיצה לפירוט",money(overallBalance),
                overallBalance>=0?Color.rgb(35,145,112):Color.rgb(190,74,91));
        overallBalanceCard.setOnClickListener(v->showAggregateDetailsForPeriod("ALL",StatisticsPeriods.ALL));
        b.addView(overallBalanceCard,params(-1,-2,0,0,0,12));

        List<BudgetDb.CategoryTotal> expenseCategories=db.categoryTotalsIncludingRecurringForecast(
                periodStart.toString(),periodEnd.toString(),"EXPENSE");
        List<BudgetDb.CategoryTotal> incomeCategories=db.categoryTotalsIncludingRecurringForecast(
                periodStart.toString(),periodEnd.toString(),"INCOME");
        addText(b,"חלוקת הוצאות לפי קטגוריה · "+periodLabels[statisticsPeriod],
                16,Color.rgb(20,48,91),true,0,6);
        addDonutSection(b,expenseCategories,StatisticsPeriods.periodCaption(statisticsPeriod));

        addText(b,"הוצאות שנרשמו לפי אמצעי תשלום",15,Color.rgb(20,48,91),true,0,4);
        addPaymentBreakdown(b,db.paymentTotals(periodStart.toString(),periodEnd.toString(),"EXPENSE"));
        addText(b,"הפירוט מציג תנועות שנרשמו בלבד. הוראות מחזוריות שטרם נרשמו נכללות בסיכום ההוצאות של התקופה, אך לא בפירוט הזה.",
                10,Color.rgb(103,122,148),false,0,2);

        addText(b,"פירוט הוצאות לפי קטגוריה",16,Color.rgb(20,48,91),true,0,7);
        addBreakdown(b,expenseCategories,"EXPENSE");
        addText(b,"פירוט הכנסות לפי קטגוריה",16,Color.rgb(20,48,91),true,0,7);
        addBreakdown(b,incomeCategories,"INCOME");
        addText(b,"לחץ על כל קטגוריה או אמצעי תשלום כדי לראות תנועות ולערוך או למחוק אותן.",
                10,Color.rgb(103,122,148),false,0,12);

        LocalDate[] comparisonCurrent=StatisticsPeriods.range(today,statisticsPeriod,budgetCycleStartDay());
        LocalDate[] comparisonPrevious=StatisticsPeriods.previousRange(today,statisticsPeriod,budgetCycleStartDay());
        LocalDate currentStart=comparisonCurrent[0],currentEnd=comparisonCurrent[1];
        LocalDate previousStart=comparisonPrevious[0],previousEnd=comparisonPrevious[1];
        List<BudgetDb.CategoryTotal> currentExpenses=db.categoryTotalsIncludingRecurringForecast(
                currentStart.toString(),currentEnd.toString(),"EXPENSE");
        List<BudgetDb.CategoryTotal> previousExpenses=db.categoryTotalsIncludingRecurringForecast(
                previousStart.toString(),previousEnd.toString(),"EXPENSE");
        List<BudgetDb.CategoryTotal> currentIncomes=db.categoryTotalsIncludingRecurringForecast(
                currentStart.toString(),currentEnd.toString(),"INCOME");
        List<BudgetDb.CategoryTotal> previousIncomes=db.categoryTotalsIncludingRecurringForecast(
                previousStart.toString(),previousEnd.toString(),"INCOME");

        addText(b,StatisticsPeriods.comparisonTitle(statisticsPeriod),18,Color.rgb(20,48,91),true,0,4);
        addText(b,periodLabels[statisticsPeriod]+": "+DateFormats.display(currentStart.toString())+
                " – "+DateFormats.display(currentEnd.toString())+" לעומת "+
                DateFormats.display(previousStart.toString())+" – "+DateFormats.display(previousEnd.toString()),
                11,Color.rgb(103,122,148),false,0,10);
        addText(b,"הוצאות לפי קטגוריה",15,Color.rgb(20,48,91),true,0,6);
        addPeriodCategoryComparison(b,currentExpenses,previousExpenses,"EXPENSE",statisticsPeriod);
        addText(b,"הכנסות לפי קטגוריה",15,Color.rgb(20,48,91),true,0,10);
        addPeriodCategoryComparison(b,currentIncomes,previousIncomes,"INCOME",statisticsPeriod);
    }

    private LocalDate[] statisticsDateRange(int period) {
        return StatisticsPeriods.range(LocalDate.now(),period,budgetCycleStartDay(),
                LocalDate.parse(db.dataStartDate()));
    }

    private void addPaymentBreakdown(LinearLayout parent,List<BudgetDb.PaymentTotal> totals) {
        if(totals.isEmpty()){
            parent.addView(emptyMessage("עדיין אין הוצאות מתועדות בתקופה הנוכחית."));
            return;
        }
        long total=0;
        for(BudgetDb.PaymentTotal item:totals) total+=item.total;
        LinearLayout container=card();
        for(int i=0;i<totals.size();i++){
            BudgetDb.PaymentTotal item=totals.get(i);
            LinearLayout line=row();
            TextView symbol=text(paymentSymbol(item.method),20,Color.rgb(37,99,235),false);
            symbol.setGravity(Gravity.CENTER);
            symbol.setBackground(rounded(Color.rgb(239,245,255),12));
            line.addView(symbol,params(40,40,0,0,0,0));
            TextView name=text(item.method,13,Color.rgb(29,67,119),true);
            name.setPadding(dp(9),0,0,0);
            line.addView(name,new LinearLayout.LayoutParams(0,-2,1));
            line.addView(text(money(item.total),13,Color.rgb(20,48,91),true));
            line.addView(text("›",18,Color.rgb(103,122,148),true),params(20,-2,4,0,0,0));
            line.setOnClickListener(v->showPaymentDetails(item.method));
            line.setBackground(rounded(Color.rgb(250,252,255),10));
            container.addView(line);
            int percent=total<=0?0:(int)Math.round(item.total*100.0/total);
            ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
            bar.setMax(100);bar.setProgress(percent);
            bar.setProgressTintList(android.content.res.ColorStateList.valueOf(CategoryColorPalette.colorForIndex(i+2)));
            bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(232,238,247)));
            container.addView(bar,params(-1,7,0,8,0,3));
            TextView share=text(percent+"% מההוצאות",10,Color.rgb(103,122,148),false);
            share.setGravity(Gravity.LEFT);
            container.addView(share,params(-1,-2,0,0,0,10));
        }
        parent.addView(container,params(-1,-2,0,0,0,12));
    }

    private String paymentSymbol(String method) {
        if("כרטיס אשראי".equals(method)) return "💳";
        if("מזומן".equals(method)) return "💵";
        if("העברה בנקאית".equals(method)) return "🏦";
        if("הוראת קבע".equals(method)) return "🔁";
        if("לא צוין".equals(method)) return "❔";
        return "💰";
    }

    private int softCategoryColor(long categoryId) {
        int index=categoryId>0?(int)((categoryId-1)%250):0;
        int color=CategoryColorPalette.colorForIndex(index);
        return Color.rgb((Color.red(color)+255*4)/5,
                (Color.green(color)+255*4)/5,(Color.blue(color)+255*4)/5);
    }

    private int donutColor(int index) {
        return CategoryColorPalette.colorForIndex(index);
    }

    private void addDonutSection(LinearLayout parent,List<BudgetDb.CategoryTotal> totals,
                                 String periodCaption) {
        if(totals.isEmpty()) {
            parent.addView(emptyMessage("אין הוצאות להצגה בתקופה זו."));
            return;
        }
        long total=0;
        for(BudgetDb.CategoryTotal item:totals) total+=item.total;
        LinearLayout c=card();
        c.addView(new DonutChartView(this,totals,total,periodCaption),
                params(-1,screenWidthDp()<360?190:214,0,0,0,8));
        for(int i=0;i<totals.size();i++) {
            BudgetDb.CategoryTotal item=totals.get(i);
            LinearLayout line=row();
            View dot=new View(this);
            GradientDrawable marker=new GradientDrawable();
            marker.setShape(GradientDrawable.OVAL);
            marker.setColor(donutColor(i));
            dot.setBackground(marker);
            line.addView(dot,params(11,11,0,0,0,0));
            LinearLayout categoryLabel=row();
            categoryLabel.addView(categoryIconView(item.icon,28,softCategoryColor(item.categoryId)),
                    params(28,28,0,0,0,0));
            TextView categoryName=text(item.name,12,Color.rgb(29,67,119),true);
            categoryName.setMaxLines(1);
            categoryName.setEllipsize(android.text.TextUtils.TruncateAt.END);
            categoryLabel.addView(categoryName,new LinearLayout.LayoutParams(0,-2,1));
            line.addView(categoryLabel,new LinearLayout.LayoutParams(0,-2,1));
            double pct=total<=0?0:(item.total*100.0/total);
            TextView categoryValue=text(String.format(Locale.US,"%.1f%%",pct)+" · "+money(item.total),
                    11,Color.rgb(45,92,158),true);
            categoryValue.setMaxLines(1);
            categoryValue.setAutoSizeTextTypeUniformWithConfiguration(
                    9,11,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            line.addView(categoryValue);
            line.setOnClickListener(v->showCategoryDetails(item,"EXPENSE"));
            line.setBackground(rounded(Color.rgb(250,252,255),10));
            c.addView(line,params(-1,-2,0,6,0,0));
        }
        parent.addView(c,params(-1,-2,0,0,0,12));
    }

    private static class CategoryComparison {
        long categoryId;
        String name,icon;
        long current,previous;
        CategoryComparison(long id,String name,String icon){
            this.categoryId=id;this.name=name;this.icon=icon;
        }
    }

    private List<CategoryComparison> mergeCategoryComparisons(
            List<BudgetDb.CategoryTotal> current,
            List<BudgetDb.CategoryTotal> previous,
            String type) {
        Map<String,CategoryComparison> merged=new LinkedHashMap<>();
        for(BudgetDb.Category category:db.categories(type)){
            String key=CategoryIdentity.key(category.id,category.name,category.icon);
            merged.put(key,new CategoryComparison(category.id,category.name,category.icon));
        }
        for(BudgetDb.CategoryTotal item:previous){
            String key=CategoryIdentity.key(item.categoryId,item.name,item.icon);
            CategoryComparison value=merged.get(key);
            if(value==null){
                value=new CategoryComparison(item.categoryId,item.name,item.icon);
                merged.put(key,value);
            }
            value.previous=item.total;
        }
        for(BudgetDb.CategoryTotal item:current){
            String key=CategoryIdentity.key(item.categoryId,item.name,item.icon);
            CategoryComparison value=merged.get(key);
            if(value==null){
                value=new CategoryComparison(item.categoryId,item.name,item.icon);
                merged.put(key,value);
            }
            value.current=item.total;
        }
        List<CategoryComparison> result=new ArrayList<>(merged.values());
        result.sort((a,b)->{
            int byCurrent=Long.compare(b.current,a.current);
            return byCurrent!=0?byCurrent:Long.compare(b.previous,a.previous);
        });
        return result;
    }

    private void addPeriodCategoryComparison(LinearLayout parent,
            List<BudgetDb.CategoryTotal> current,
            List<BudgetDb.CategoryTotal> previous,
            String type,int period) {
        List<CategoryComparison> items=mergeCategoryComparisons(current,previous,type);
        if(items.isEmpty()) {
            parent.addView(emptyMessage("אין קטגוריות להצגה."));
            return;
        }
        LinearLayout container=card();
        boolean income="INCOME".equals(type);
        String currentPeriodLabel=period==0?"היום":period==1?"השבוע":
                period==2?"במחזור הנוכחי":period==3?"בשנה הנוכחית":"בתקופה הנוכחית";
        for(int i=0;i<items.size();i++) {
            CategoryComparison item=items.get(i);
            LinearLayout entry=new LinearLayout(this);
            entry.setOrientation(LinearLayout.VERTICAL);
            LinearLayout titleLine=row();
            TextView name=text(item.name,13,Color.rgb(29,67,119),true);
            titleLine.addView(categoryIconView(item.icon,30,softCategoryColor(item.categoryId)),
                    params(30,30,0,0,0,5));
            name.setMaxLines(1);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            titleLine.addView(name,new LinearLayout.LayoutParams(0,-2,1));
            TextView currentAmount=text(money(item.current),14,Color.rgb(18,45,86),true);
            currentAmount.setMaxLines(1);
            titleLine.addView(currentAmount);
            entry.addView(titleLine);

            LinearLayout details=row();
            TextView previousAmount=text("בתקופה הקודמת: "+money(item.previous),11,Color.rgb(103,122,148),false);
            details.addView(previousAmount,new LinearLayout.LayoutParams(0,-2,1));
            long difference=item.current-item.previous;
            int changeColor=Color.rgb(103,122,148);
            String changeText;
            if(item.previous==0 && item.current==0) {
                changeText="ללא פעילות בשתי התקופות";
            } else if(item.previous==0) {
                changeText="חדש "+currentPeriodLabel;
                changeColor=income?Color.rgb(53,130,111):Color.rgb(177,91,103);
            } else {
                double percent=difference*100.0/item.previous;
                String direction=difference>0?"עלייה":difference<0?"ירידה":"ללא שינוי";
                changeText=difference==0?"ללא שינוי (0%)":
                        direction+" "+money(Math.abs(difference))+" ("+
                        String.format(Locale.US,"%+.1f%%",percent)+")";
                if(difference>0)changeColor=income?Color.rgb(53,130,111):Color.rgb(177,91,103);
                else if(difference<0)changeColor=income?Color.rgb(177,91,103):Color.rgb(53,130,111);
            }
            TextView change=text(changeText,11,changeColor,true);
            change.setGravity(Gravity.CENTER_VERTICAL|Gravity.LEFT);
            change.setMaxLines(2);
            details.addView(change);
            entry.addView(details,params(-1,-2,0,3,0,0));
            entry.setOnClickListener(v->showCategoryDetailsForPeriod(
                    new BudgetDb.CategoryTotal(item.categoryId,item.name,item.icon,item.current),type,period));
            entry.setBackground(rounded(Color.rgb(250,252,255),10));
            container.addView(entry,params(-1,-2,0,4,0,4));
            if(i<items.size()-1)addDivider(container);
        }
        parent.addView(container,params(-1,-2,0,0,0,10));
    }

    private void addBreakdown(LinearLayout parent,List<BudgetDb.CategoryTotal> totals,String type) {
        if(totals.isEmpty()){parent.addView(emptyMessage("אין נתונים להצגה בתקופה זו."));return;}
        long max=1;for(BudgetDb.CategoryTotal t:totals)max=Math.max(max,t.total);
        LinearLayout c=card();
        for(BudgetDb.CategoryTotal t:totals){
            LinearLayout line=row();
            line.addView(categoryIconView(t.icon,30,softCategoryColor(t.categoryId)),
                    params(30,30,0,0,0,5));
            line.addView(text(t.name,13,Color.rgb(29,67,119),true),
                    new LinearLayout.LayoutParams(0,-2,1));
            line.addView(text(money(t.total),12,Color.rgb(45,92,158),true));
            line.addView(text("›",20,Color.rgb(103,122,148),true),params(20,-2,5,0,0,0));
            line.setPadding(dp(3),dp(6),dp(3),dp(6));
            line.setOnClickListener(v->showCategoryDetails(t,type));
            c.addView(line);
            ProgressBar p=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
            p.setMax(100);p.setProgress((int)(t.total*100/max));
            p.setProgressTintList(android.content.res.ColorStateList.valueOf("INCOME".equals(type)?Color.rgb(53,130,111):Color.rgb(90,146,219)));
            p.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(215,229,248)));
            c.addView(p,params(-1,6,0,5,0,8));
        }
        parent.addView(c);
    }

    private void showCategoryDetails(BudgetDb.CategoryTotal category,String type) {
        showCategoryDetailsForPeriod(category,type,statisticsPeriod);
    }

    private void showCategoryDetailsForPeriod(BudgetDb.CategoryTotal category,String type,int period) {
        detailPaymentMethod=null;
        detailAggregateTypeMode=false;
        categoryDetailId=category.categoryId;
        categoryDetailName=category.name;
        categoryDetailIcon=category.icon==null?"📦":category.icon;
        categoryDetailType=type;
        categoryDetailPeriod=period;
        categoryTransactionsOpen=true;
        render();
    }

    private void showPaymentDetails(String paymentMethod) {
        detailPaymentMethod=paymentMethod;
        detailAggregateTypeMode=false;
        categoryDetailId=-1;
        categoryDetailName=paymentMethod;
        categoryDetailIcon=paymentSymbol(paymentMethod);
        categoryDetailType="EXPENSE";
        categoryDetailPeriod=statisticsPeriod;
        categoryTransactionsOpen=true;
        render();
    }

    private void showAggregateDetails(String type) {
        showAggregateDetailsForPeriod(type,statisticsPeriod);
    }

    private void showAggregateDetailsForPeriod(String type,int period) {
        detailPaymentMethod=null;
        detailAggregateTypeMode=true;
        categoryDetailId=-1;
        categoryDetailType=type;
        categoryDetailName="INCOME".equals(type)?"כל ההכנסות":
                "EXPENSE".equals(type)?"כל ההוצאות":"כל התנועות";
        categoryDetailIcon="📄";
        categoryDetailPeriod=period;
        categoryTransactionsOpen=true;
        render();
    }

    private void renderCategoryTransactionsPage() {
        LinearLayout b=body();
        LinearLayout heading=row();
        TextView back=text("‹ חזרה",12,Color.rgb(37,99,235),true);
        back.setGravity(Gravity.CENTER);
        back.setPadding(dp(12),dp(8),dp(12),dp(8));
        back.setBackground(rounded(Color.rgb(232,241,255),12));
        back.setOnClickListener(v->{categoryTransactionsOpen=false;detailPaymentMethod=null;detailAggregateTypeMode=false;render();});
        heading.addView(back,params(-2,40,0,0,0,0));
        int headingColor=(detailPaymentMethod!=null||detailAggregateTypeMode)?
                Color.rgb(239,245,255):softCategoryColor(categoryDetailId);
        heading.addView(categoryIconView(categoryDetailIcon,36,headingColor),
                params(36,36,0,0,0,6));
        TextView title=text(categoryDetailName,19,Color.rgb(18,45,86),true);
        title.setMaxLines(1);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        heading.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        b.addView(heading,params(-1,-2,0,0,0,7));
        String detailSubtitle=detailPaymentMethod!=null?"פירוט התנועות שנרשמו לפי אמצעי תשלום":
                detailAggregateTypeMode?"פירוט כל התנועות בסוג שנבחר":"פירוט התנועות בקטגוריה";
        addText(b,detailSubtitle,11,Color.rgb(103,122,148),false,0,10);

        LinearLayout tabs=row();
        String[] labels={"יום","שבוע","חודש","שנה","הכול"};
        TextView[] tabViews=new TextView[5];
        for(int i=0;i<labels.length;i++){
            final int index=i;
            TextView tab=text(labels[i],12,Color.rgb(45,92,158),true);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(dp(6),dp(9),dp(6),dp(9));
            tab.setOnClickListener(v->{categoryDetailPeriod=index;render();});
            tabViews[i]=tab;
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(42),1);
            if(i>0)lp.setMargins(dp(5),0,0,0);
            tabs.addView(tab,lp);
        }
        b.addView(tabs,params(-1,-2,0,0,0,9));
        for(int i=0;i<tabViews.length;i++){
            tabViews[i].setTextColor(categoryDetailPeriod==i?Color.WHITE:Color.rgb(45,92,158));
            tabViews[i].setBackground(rounded(categoryDetailPeriod==i?Color.rgb(37,99,235):Color.WHITE,12));
        }

        LocalDate[] range=statisticsDateRange(categoryDetailPeriod);
        String start=range[0].toString(),end=range[1].toString();
        addText(b,labels[categoryDetailPeriod]+" · "+DateFormats.display(start)+" – "+DateFormats.display(end),
                12,Color.rgb(45,92,158),true,0,8);

        List<BudgetDb.TransactionRecord> transactions;
        if(detailPaymentMethod!=null){
            transactions=db.paymentTransactions(detailPaymentMethod,"EXPENSE",start,end);
        }else if(detailAggregateTypeMode){
            transactions=db.transactions("",categoryDetailType,start,end);
        }else{
            transactions=db.categoryTransactions(categoryDetailId,categoryDetailType,start,end);
        }
        long entered=0;
        for(BudgetDb.TransactionRecord transaction:transactions)entered=Math.addExact(entered,transaction.amount);

        FinanceInsights.PeriodBreakdown breakdown=FinanceInsights.periodBreakdown(entered,0,0);
        FinanceInsights.PeriodBreakdown incomeBreakdown=null;
        FinanceInsights.PeriodBreakdown expenseBreakdown=null;
        long totalIncludingForecast=entered;
        if(detailPaymentMethod==null){
            if(detailAggregateTypeMode){
                if("ALL".equals(categoryDetailType)){
                    incomeBreakdown=db.periodBreakdown("INCOME",start,end);
                    expenseBreakdown=db.periodBreakdown("EXPENSE",start,end);
                    breakdown=FinanceInsights.combinePeriodBreakdowns(incomeBreakdown,expenseBreakdown);
                }else{
                    breakdown=db.periodBreakdown(categoryDetailType,start,end);
                }
            }else{
                breakdown=db.categoryPeriodBreakdown(categoryDetailId,categoryDetailType,start,end);
            }
            totalIncludingForecast=breakdown.total;
        }
        boolean income="INCOME".equals(categoryDetailType);
        boolean allAggregate=detailAggregateTypeMode&&"ALL".equals(categoryDetailType);
        long headlineTotal=totalIncludingForecast;
        String totalLabel=detailPaymentMethod!=null?"סה״כ לפי אמצעי תשלום":
                allAggregate?(categoryDetailPeriod==4?"יתרה כוללת · כולל יתרת פתיחה":"מאזן התקופה"):
                detailAggregateTypeMode?"סה״כ בתקופה":"סה״כ בקטגוריה";
        if(allAggregate) {
            headlineTotal=categoryDetailPeriod==4?db.balance():
                    incomeBreakdown.total-expenseBreakdown.total;
        }
        int headlineColor=(income||((allAggregate)&&headlineTotal>=0))?
                Color.rgb(35,145,112):Color.rgb(190,74,91);
        LinearLayout summary=card();
        summary.addView(text(totalLabel,12,Color.rgb(103,122,148),false));
        summary.addView(text(money(headlineTotal),25,headlineColor,true));
        if(detailPaymentMethod==null){
            summary.addView(text("נרשם עד היום: "+money(breakdown.recordedThroughToday),
                    11,Color.rgb(45,92,158),true));
            summary.addView(text("הוזן מראש עם תאריך עתידי: "+money(breakdown.enteredForFutureDates),
                    11,Color.rgb(45,92,158),true));
            summary.addView(text("הוראות מחזוריות שטרם נרשמו: "+money(breakdown.unpostedRecurring),
                    11,Color.rgb(37,99,235),true));
        }else{
            summary.addView(text("סכום התנועות לפי אמצעי התשלום: "+money(entered),
                    11,Color.rgb(45,92,158),true));
        }
        if(allAggregate){
            long periodNet=incomeBreakdown.total-expenseBreakdown.total;
            summary.addView(text("הכנסות: "+money(incomeBreakdown.total)+"  ·  הוצאות: "+
                    money(expenseBreakdown.total),11,Color.rgb(45,92,158),true));
            summary.addView(text("מאזן התנועות בתקופה: "+money(periodNet),12,
                    periodNet>=0?Color.rgb(35,145,112):Color.rgb(190,74,91),true));
            if(categoryDetailPeriod==4)
                summary.addView(text("היתרה כוללת גם את יתרת הפתיחה שהוגדרה בהגדרות.",10,
                        Color.rgb(103,122,148),false));
        }
        b.addView(summary,params(-1,-2,0,0,0,11));

        LocalDate today=LocalDate.now();
        List<BudgetDb.TransactionRecord> recordedTransactions=new ArrayList<>();
        List<BudgetDb.TransactionRecord> futureEnteredTransactions=new ArrayList<>();
        for(BudgetDb.TransactionRecord transaction:transactions){
            if(LocalDate.parse(transaction.date).isAfter(today))futureEnteredTransactions.add(transaction);
            else recordedTransactions.add(transaction);
        }

        if(!recordedTransactions.isEmpty()||detailPaymentMethod!=null){
            addText(b,detailPaymentMethod!=null?"תנועות בתקופה":"תנועות עד היום",16,
                    Color.rgb(20,48,91),true,0,7);
            if(detailPaymentMethod!=null&&transactions.isEmpty())
                b.addView(emptyMessage("אין תנועות מתאימות בתקופה זו."));
            List<BudgetDb.TransactionRecord> rows=detailPaymentMethod!=null?transactions:recordedTransactions;
            for(BudgetDb.TransactionRecord transaction:rows)
                b.addView(transactionCard(transaction),params(-1,-2,0,0,0,8));
        }

        if(detailPaymentMethod==null&&!futureEnteredTransactions.isEmpty()){
            addText(b,"תנועות שהוזנו מראש עם תאריך עתידי",16,
                    Color.rgb(20,48,91),true,8,7);
            addText(b,"אלו תנועות שכבר הכנסת לאפליקציה, אך התאריך שלהן עדיין לא הגיע. הן נכללות בסכום המחזור, ולא נספרות שוב כהוראה מחזורית.",10,
                    Color.rgb(103,122,148),false,0,6);
            for(BudgetDb.TransactionRecord transaction:futureEnteredTransactions)
                b.addView(transactionCard(transaction),params(-1,-2,0,0,0,8));
        }

        List<BudgetDb.RecurringForecastItem> forecastItems=new ArrayList<>();
        if(detailPaymentMethod==null){
            String forecastType=detailAggregateTypeMode?categoryDetailType:categoryDetailType;
            long forecastCategory=detailAggregateTypeMode?0:categoryDetailId;
            forecastItems=db.recurringForecastItems(forecastType,forecastCategory,start,end);
        }
        long listedForecastTotal=0;
        if(!forecastItems.isEmpty()){
            addText(b,"הוראות מחזוריות שטרם נרשמו",16,Color.rgb(20,48,91),true,8,7);
            addText(b,"כל שורה כאן היא מופע עתידי נפרד של הוראה מחזורית. המועדים והסכומים מחושבים באותה דרך שבה מחושב הסכום הכולל למעלה.",10,
                    Color.rgb(103,122,148),false,0,6);
            for(BudgetDb.RecurringForecastItem forecast:forecastItems){
                BudgetDb.RecurringRule rule=forecast.rule;
                listedForecastTotal=Math.addExact(listedForecastTotal,rule.amount);
                boolean isFuture=LocalDate.parse(forecast.dueDate).isAfter(today);
                LinearLayout item=card();
                String typeLabel="INCOME".equals(rule.type)?"הכנסה":"הוצאה";
                String sign="INCOME".equals(rule.type)?"+":"−";
                item.addView(text((isFuture?"צפוי":"מועד שעבר · ממתין לרישום")+" · "+
                        DateFormats.display(forecast.dueDate)+" · "+sign+money(rule.amount)+
                        " · "+typeLabel+" · "+rule.categoryName,
                        13,Color.rgb(37,99,235),true));
                String description=(rule.note==null||rule.note.trim().isEmpty())?
                        "ללא תיאור":rule.note.trim();
                item.addView(text(description,11,Color.rgb(103,122,148),false));
                item.addView(text("תדירות: "+frequencyHeb(rule.frequency)+
                        " · טרם נרשם כתנועה",10,Color.rgb(103,122,148),false));
                item.addView(actionButton("עריכת ההוראה המחזורית",Color.rgb(31,103,210),
                        ()->showRecurringDialog(rule.type,rule)),params(-1,42,0,7,0,0));
                item.setOnClickListener(v->showRecurringDialog(rule.type,rule));
                b.addView(item,params(-1,-2,0,0,0,7));
            }
        }
        if(detailPaymentMethod==null&&listedForecastTotal!=breakdown.unpostedRecurring){
            addText(b,"אזהרה: סכום ההוראות המחזוריות המפורטות ("+
                    money(listedForecastTotal)+") אינו תואם לסכום התחזית ("+
                    money(breakdown.unpostedRecurring)+"). אין להסתמך על הסכום עד לבדיקת הנתונים.",
                    11,Color.rgb(190,55,70),true,8,8);
        }
        if(detailPaymentMethod==null&&transactions.isEmpty()&&forecastItems.isEmpty())
            b.addView(emptyMessage("אין תנועות או הוראות מחזוריות בתקופה זו."));
    }


    private View infoCard(String label,String value,int color) {
        LinearLayout c=card();c.addView(text(label,12,Color.rgb(103,122,148),false));c.addView(text(value,23,color,true));return c;
    }

    private void showDataStartDateDialog() {
        LocalDate current=LocalDate.parse(db.dataStartDate());
        showTrackedAlert(new AlertDialog.Builder(this)
                .setTitle("שינוי תאריך תחילת הנתונים")
                .setMessage("התאריך קובע מאיזה יום ייכללו תנועות בחישובי היתרה, הסטטיסטיקה והתחזיות. שום תנועה לא תימחק. תנועות ישנות יישארו שמורות; שינוי התאריך משנה רק את טווח החישוב.")
                .setNegativeButton("ביטול",null)
                .setPositiveButton("בחירת תאריך",(dialog,which)->{
                    DatePickerDialog picker=new DatePickerDialog(this,(view,year,month,day)->{
                        LocalDate selected=LocalDate.of(year,month+1,day);
                        showTrackedAlert(new AlertDialog.Builder(this)
                                .setTitle("אישור שינוי תאריך")
                                .setMessage("לקבוע את תחילת הנתונים ל־"+DateFormats.display(selected.toString())+"? תנועות שלפני התאריך יישארו שמורות אך לא ייכללו בחישובים.")
                                .setNegativeButton("ביטול",null)
                                .setPositiveButton("אישור ושמירה",(confirm,choice)->{
                                    try {
                                        db.setDataStartDate(selected.toString());
                                        toast("תאריך תחילת הנתונים עודכן. שום תנועה לא נמחקה.");
                                        render();
                                        processRecurringInBackground();
                                    } catch(Exception e) {
                                        showTrackedAlert(new AlertDialog.Builder(this).setTitle("לא ניתן לשמור את התאריך")
                                                .setMessage(e.getMessage()==null?"תאריך לא תקין":e.getMessage())
                                                .setPositiveButton("אישור",null).create());
                                    }
                                }).create());
                    },current.getYear(),current.getMonthValue()-1,current.getDayOfMonth());
                    picker.getDatePicker().setMaxDate(System.currentTimeMillis());
                    trackDialog(picker);picker.show();
                }).create());
    }

    private void renderSettings() {
        LinearLayout b=body();
        addText(b,"הגדרות",22,Color.rgb(18,45,86),true,0,4);
        addText(b,"התאמה אישית, קטגוריות וגיבוי הנתונים",12,Color.rgb(103,122,148),false,0,13);

        LinearLayout moneySettings=card();
        moneySettings.addView(text("הגדרות תקציב",16,Color.rgb(18,45,86),true));
        EditText opening=edit("יתרת פתיחה בשקלים",InputType.TYPE_CLASS_NUMBER|
                InputType.TYPE_NUMBER_FLAG_DECIMAL|InputType.TYPE_NUMBER_FLAG_SIGNED);
        EditText monthly=edit("תקציב חודשי בשקלים",InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        EditText yearly=edit("תקציב שנתי בשקלים",InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        String[] cycleDayOptions=new String[31];
        for(int i=0;i<31;i++)cycleDayOptions[i]=(i+1)+" בחודש";
        Spinner cycleDay=spinner(cycleDayOptions);
        cycleDay.setSelection(budgetCycleStartDay()-1);
        EditText savingsName=edit("שם יעד החיסכון (למשל חופשה או רכב)",InputType.TYPE_CLASS_TEXT);
        EditText savingsTarget=edit("סכום יעד החיסכון בשקלים",InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        EditText savingsSaved=edit("כמה כבר נחסך בשקלים",InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        opening.setText(formatInput(settingLong("opening_balance")));monthly.setText(formatInput(settingLong("monthly_budget")));yearly.setText(formatInput(settingLong("yearly_budget")));
        savingsName.setText(db.getSetting("savings_goal_name",""));
        savingsTarget.setText(formatInput(settingLong("savings_goal_amount")));
        savingsSaved.setText(formatInput(settingLong("savings_goal_saved")));
        moneySettings.addView(fieldLabel("יתרת פתיחה"));
        LinearLayout openingRow=row();
        openingRow.addView(opening,new LinearLayout.LayoutParams(0,dp(48),1));
        openingRow.addView(actionButton("±",Color.rgb(31,103,210),()->toggleMoneySign(opening)),
                params(54,48,8,0,0,0));
        moneySettings.addView(openingRow,params(-1,-2,0,0,0,0));
        moneySettings.addView(text("הקלד סכום ולחץ על ± כדי להפוך אותו לחיובי או לשלילי, גם כשהמקלדת אינה כוללת מקש מינוס.",
                10,Color.rgb(103,122,148),false),params(-1,-2,0,4,0,8));
        moneySettings.addView(fieldLabel("תקציב חודשי"));moneySettings.addView(monthly);
        moneySettings.addView(fieldLabel("תקציב שנתי"));moneySettings.addView(yearly);
        moneySettings.addView(fieldLabel("תחילת מחזור התקציב החודשי"));
        moneySettings.addView(cycleDay);
        moneySettings.addView(text("לדוגמה: בחירה ביום 15 תחשב את התקציב מה־15 בחודש עד ה־14 בחודש הבא.",
                10,Color.rgb(103,122,148),false));
        moneySettings.addView(fieldLabel("יעד חיסכון"));
        moneySettings.addView(savingsName);
        moneySettings.addView(fieldLabel("סכום היעד"));
        moneySettings.addView(savingsTarget);
        moneySettings.addView(fieldLabel("סכום שנחסך עד היום"));
        moneySettings.addView(savingsSaved);
        moneySettings.addView(actionButton("שמירת הגדרות תקציב ויעד חיסכון",Color.rgb(31,103,210),()->{
            Long openingValue=MoneyParser.parseCents(opening.getText().toString());
            Long monthlyValue=MoneyParser.parseCents(monthly.getText().toString());
            Long yearlyValue=MoneyParser.parseCents(yearly.getText().toString());
            Long savingsTargetValue=MoneyParser.parseCents(savingsTarget.getText().toString());
            Long savingsSavedValue=MoneyParser.parseCents(savingsSaved.getText().toString());
            if(openingValue==null){opening.setError("הזן יתרת פתיחה תקינה");return;}
            if(monthlyValue==null||monthlyValue<0){monthly.setError("התקציב חייב להיות מספר תקין שאינו שלילי");return;}
            if(yearlyValue==null||yearlyValue<0){yearly.setError("התקציב חייב להיות מספר תקין שאינו שלילי");return;}
            if(savingsTargetValue==null||savingsTargetValue<0){savingsTarget.setError("הסכום חייב להיות מספר תקין שאינו שלילי");return;}
            if(savingsSavedValue==null||savingsSavedValue<0){savingsSaved.setError("הסכום חייב להיות מספר תקין שאינו שלילי");return;}
            db.setSetting("opening_balance",String.valueOf(openingValue));
            db.setSetting("monthly_budget",String.valueOf(monthlyValue));
            db.setSetting("yearly_budget",String.valueOf(yearlyValue));
            db.setSetting("budget_cycle_start_day",String.valueOf(cycleDay.getSelectedItemPosition()+1));
            db.setSetting("savings_goal_name",savingsName.getText().toString().trim());
            db.setSetting("savings_goal_amount",String.valueOf(savingsTargetValue));
            db.setSetting("savings_goal_saved",String.valueOf(savingsSavedValue));
            toast("ההגדרות נשמרו");render();
        }),params(-1,46,0,10,0,0));
        b.addView(moneySettings,params(-1,-2,0,0,0,12));

        LinearLayout dataStartSection=card();
        dataStartSection.addView(text("תאריך תחילת הנתונים",16,Color.rgb(18,45,86),true));
        dataStartSection.addView(text("תאריך זה קובע מאיזה יום התנועות נכללות ביתרה, בסטטיסטיקה ובחישובים. שינוי התאריך לא מוחק שום תנועה.",11,Color.rgb(103,122,148),false),params(-1,-2,0,5,0,8));
        dataStartSection.addView(text("מוגדר כרגע: "+DateFormats.display(db.dataStartDate()),12,Color.rgb(45,92,158),true));
        dataStartSection.addView(actionButton("שינוי תאריך תחילת הנתונים",Color.rgb(31,103,210),()->showDataStartDateDialog()),params(-1,44,0,8,0,0));
        b.addView(dataStartSection,params(-1,-2,0,0,0,12));

        LinearLayout security = card();
        security.addView(text("אבטחה ונעילה",16,Color.rgb(18,45,86),true));
        security.addView(text(pinSecurity.isEnabled()
                ? "האפליקציה מוגנת בקוד PIN. היא תינעל כשיוצאים ממנה וחוזרים אליה."
                : "אפשר להגן על המידע הכספי באמצעות קוד PIN אישי.",
                11, Color.rgb(103,122,148), false));
        if (!pinSecurity.isEnabled()) {
            security.addView(text("לאחר הפעלת PIN ניתן לבחור נעילה מיידית או השהיה של 5 או 10 דקות.",
                    11,Color.rgb(103,122,148),false));
        }
        if (pinSecurity.isEnabled()) {
            security.addView(text("מתי לנעול מחדש אחרי יציאה מהאפליקציה?",12,Color.rgb(45,92,158),true),
                    params(-1,-2,0,10,0,4));
            Spinner pinDelay = spinner(new String[]{"מיד עם היציאה","לא לנעול במשך 5 דקות","לא לנעול במשך 10 דקות"});
            int savedDelay = pinSecurity.getLockDelayMinutes();
            pinDelay.setSelection(savedDelay == 5 ? 1 : savedDelay == 10 ? 2 : 0);
            security.addView(pinDelay,params(-1,48,0,0,0,4));
            security.addView(actionButton("שמירת זמן ההמתנה",Color.rgb(31,103,210),()->{
                int selected = pinDelay.getSelectedItemPosition()==1 ? 5 :
                        pinDelay.getSelectedItemPosition()==2 ? 10 : 0;
                if (pinSecurity.setLockDelayMinutes(selected)) {
                    pinSecurity.clearBackgroundedAt();
                    toast(selected==0 ? "האפליקציה תנעל מיד ביציאה" :
                            "האפליקציה תנעל רק לאחר "+selected+" דקות מחוץ לאפליקציה");
                } else {
                    toast("לא ניתן לשמור את זמן ההמתנה");
                }
            }),params(-1,44,0,5,0,8));
            security.addView(actionButton("שינוי קוד PIN",Color.rgb(26,83,166),()->showPinSetupDialog()),
                    params(-1,45,0,10,0,0));
            security.addView(actionButton("ביטול נעילת PIN",Color.rgb(177,91,103),()->showDisablePinDialog()),
                    params(-1,45,0,8,0,0));
        } else {
            security.addView(actionButton("הפעלת נעילה עם PIN",Color.rgb(31,103,210),()->showPinSetupDialog()),
                    params(-1,45,0,10,0,0));
        }
        b.addView(security,params(-1,-2,0,0,0,12));

        List<BudgetDb.Category> settingsCategories=db.categories("ALL");
        LinearLayout categoryShortcut=card();
        LinearLayout categoryHeader=row();
        categoryHeader.addView(text("קטגוריות",16,Color.rgb(18,45,86),true),
                new LinearLayout.LayoutParams(0,-2,1));
        categoryShortcut.addView(categoryHeader);
        categoryShortcut.addView(text(settingsCategories.size()+" קטגוריות במערכת",
                11,Color.rgb(103,122,148),false),params(-1,-2,0,5,0,6));
        categoryShortcut.addView(text("פתיחת הרשימה המלאה מאפשרת חיפוש, הוספה, עריכה ומחיקה של קטגוריות.",
                11,Color.rgb(45,92,158),false),params(-1,-2,0,0,0,8));
        categoryShortcut.addView(actionButton("פתיחת רשימת הקטגוריות",Color.rgb(31,103,210),()->{
            categoryManagementOpen=true;
            categorySearchText="";
            recurringManagementOpen=false;
            currentTab=3;
            render();
        }),params(-1,45,0,0,0,0));
        categoryShortcut.setOnClickListener(v->{
            categoryManagementOpen=true;
            categorySearchText="";
            recurringManagementOpen=false;
            currentTab=3;
            render();
        });
        b.addView(categoryShortcut,params(-1,-2,0,0,0,12));

        LinearLayout recurringShortcut=card();
        recurringShortcut.addView(text("הוראות מחזוריות",16,Color.rgb(18,45,86),true));
        List<BudgetDb.RecurringRule> recurringSummary=db.recurringRules();
        int activeRecurringCount=0;
        for(BudgetDb.RecurringRule rule:recurringSummary)if(rule.active)activeRecurringCount++;
        recurringShortcut.addView(text(recurringSummary.size()+" הוראות בסך הכול · "+
                activeRecurringCount+" פעילות · "+(recurringSummary.size()-activeRecurringCount)+" מושהות",
                11,Color.rgb(103,122,148),false),params(-1,-2,0,5,0,6));
        recurringShortcut.addView(text("לחץ לפתיחת הרשימה המלאה, חיפוש לפי סכום או תיאור, עריכה וקישור תנועות ידניות.",
                11,Color.rgb(45,92,158),false),params(-1,-2,0,0,0,8));
        recurringShortcut.addView(actionButton("פתיחת הוראות מחזוריות",Color.rgb(31,103,210),()->{
            recurringManagementOpen=true;
            recurringSearchText="";
            categoryManagementOpen=false;
            categorySearchText="";
            currentTab=3;
            render();
        }),params(-1,45,0,8,0,0));
        recurringShortcut.addView(actionButton("הצגת החיובים הבאים",Color.rgb(37,99,235),()->{
            upcomingRecurringOpen=true;
            recurringManagementOpen=false;
            categoryManagementOpen=false;
            categorySearchText="";
            recurringSearchText="";
            currentTab=3;
            render();
        }),params(-1,45,0,8,0,0));
        recurringShortcut.setOnClickListener(v->{
            recurringManagementOpen=true;
            recurringSearchText="";
            categoryManagementOpen=false;
            categorySearchText="";
            currentTab=3;
            render();
        });
        b.addView(recurringShortcut,params(-1,-2,0,0,0,12));

        LinearLayout backup=card();
        backup.addView(text("גיבוי וייצוא",16,Color.rgb(18,45,86),true));
        backup.addView(text("המידע נשמר במכשיר. מומלץ ליצור גיבוי לפני החלפת מכשיר או התקנה מחדש.",11,Color.rgb(103,122,148),false));
        backup.addView(actionButton("יצירת גיבוי מלא (JSON)",Color.rgb(31,103,210),()->backupIntent()),params(-1,45,0,10,0,0));
        backup.addView(actionButton("ייצוא דוח Excel חודשי ושנתי עם תרשימים",Color.rgb(37,99,235),()->excelIntent()),params(-1,45,0,8,0,0));
        backup.addView(actionButton("ייצוא תנועות ל־CSV",Color.rgb(26,83,166),()->csvIntent()),params(-1,45,0,8,0,0));
        backup.addView(actionButton("שחזור מגיבוי",Color.rgb(103,122,148),()->restoreIntent()),params(-1,45,0,8,0,0));
        backup.addView(actionButton("בחירת עותק בטיחות לשחזור",Color.rgb(37,99,235),()->restoreLatestSafetyBackup()),params(-1,45,0,8,0,0));
        backup.addView(text("לפני כל שחזור נשמר עותק בטיחות פנימי. אפשר לבחור אחד משלושת העותקים האחרונים לפי תאריך, שעה ומספר התנועות.",
                10,Color.rgb(103,122,148),false),params(-1,-2,0,4,0,0));
        backup.addView(text("חשוב: גיבוי שנוצר בגרסה 2.8.33 ומעלה משתמש בפורמט חדש שאינו נתמך בגרסאות קודמות. לפני שחזור במכשיר אחר, יש לעדכן גם בו את האפליקציה לגרסה 2.8.33 ומעלה. גיבויים מגרסאות קודמות עדיין נתמכים בגרסה זו.",
                10,Color.rgb(158,91,24),false),params(-1,-2,0,6,0,0));
        b.addView(backup,params(-1,-2,0,0,0,12));
        b.addView(infoCard("גרסה","ניהול תקציב "+BuildConfig.VERSION_NAME,Color.rgb(31,103,210)),params(-1,-2,0,0,0,10));
        addText(b,"הנתונים נשמרים מקומית בלבד. האפליקציה אינה דורשת הרשאת אינטרנט.",11,Color.rgb(103,122,148),false,0,10);
    }

    private void renderCategoryManagementPage() {
        LinearLayout b=body();
        LinearLayout header=row();
        header.addView(text("קטגוריות",21,Color.rgb(18,45,86),true),
                new LinearLayout.LayoutParams(0,-2,1));
        header.addView(actionButton("חזרה להגדרות",Color.rgb(103,122,148),()->{
            categoryManagementOpen=false;
            categorySearchText="";
            currentTab=3;
            render();
        }));
        b.addView(header,params(-1,-2,0,0,0,8));
        b.addView(text("כאן אפשר לראות ולנהל את כל הקטגוריות. לחץ על קטגוריה לעריכה או למחיקה.",
                11,Color.rgb(103,122,148),false),params(-1,-2,0,0,0,10));
        b.addView(actionButton("＋ הוספת קטגוריה",Color.rgb(31,103,210),()->showCategoryDialog(null)),
                params(-1,44,0,0,0,10));

        EditText search=edit("חיפוש לפי שם קטגוריה או סוג",InputType.TYPE_CLASS_TEXT);
        search.setSingleLine(true);
        search.setText(categorySearchText);
        b.addView(search,params(-1,48,0,0,0,6));
        TextView countLabel=text("",11,Color.rgb(103,122,148),true);
        b.addView(countLabel,params(-1,-2,0,2,0,6));
        LinearLayout results=new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        b.addView(results,params(-1,-2,0,0,0,0));

        Runnable refresh=()->{
            if(!search.isAttachedToWindow())return;
            String query=search.getText().toString().trim().toLowerCase(Locale.ROOT);
            List<BudgetDb.Category> all=db.categories("ALL");
            results.removeAllViews();
            int visible=0;
            for(BudgetDb.Category category:all) {
                boolean income="INCOME".equals(category.type);
                String typeLabel=income?"הכנסה":"הוצאה";
                String searchable=(category.name+" "+typeLabel+" "+
                        (income?"income הכנסות":"expense הוצאות")).toLowerCase(Locale.ROOT);
                if(!query.isEmpty()&&!searchable.contains(query))continue;
                visible++;

                LinearLayout item=card();
                LinearLayout top=row();
                top.addView(categoryIconView(category.icon,38,softCategoryColor(category.id)),
                        params(38,38,0,0,0,0));
                LinearLayout labels=new LinearLayout(this);
                labels.setOrientation(LinearLayout.VERTICAL);
                labels.setPadding(dp(8),0,dp(4),0);
                labels.addView(text(category.name,14,Color.rgb(29,67,119),true));
                labels.addView(text(typeLabel,10,Color.rgb(103,122,148),false));
                top.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
                item.addView(top);
                item.setOnClickListener(v->showCategoryActions(category));
                results.addView(item,params(-1,-2,0,0,0,8));
            }
            countLabel.setText("מציג "+visible+" מתוך "+all.size()+" קטגוריות");
            if(visible==0)results.addView(emptyMessage(query.isEmpty()
                    ?"עדיין לא הוגדרו קטגוריות. אפשר להוסיף קטגוריה חדשה."
                    :"לא נמצאו קטגוריות שמתאימות לחיפוש."));
        };
        search.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){
                categorySearchText=s.toString();
                refresh.run();
            }
            public void afterTextChanged(android.text.Editable s){}
        });
        refresh.run();
    }

    private void showPendingRecurringReviewDialog() {
        if(db==null)return;
        List<BudgetDb.RecurringPendingReview> pending=db.pendingRecurringReviews();
        if(pending.isEmpty()){toast("אין כרגע מועדים שממתינים להחלטה.");render();return;}
        String[] labels=new String[pending.size()];
        for(int i=0;i<pending.size();i++) {
            BudgetDb.RecurringPendingReview item=pending.get(i);
            labels[i]=DateFormats.display(item.dueDate)+" · "+
                    (item.categoryName==null?"הוראה מחזורית":item.categoryName)+" · "+money(item.amount)+
                    (item.restoreReview?" · בדיקת הוראה מהגיבוי":
                            (item.ruleActive?" · ההוראה פעילה":" · ההוראה מושהית"));
        }
        showTrackedAlert(new AlertDialog.Builder(this).setTitle("מועדים שממתינים להחלטה")
                .setItems(labels,(dialog,which)->showPendingRecurringReviewChoices(pending.get(which)))
                .setNegativeButton("סגירה",null).create());
    }

    private void showPendingRecurringReviewChoices(BudgetDb.RecurringPendingReview review) {
        if(review.restoreReview) {
            showRestoredPausedReviewChoices(review);
            return;
        }
        try {
            List<BudgetDb.ManualOccurrenceMatch> matches=db.previewManualTransactionsForDue(
                    review.recurringId,review.dueDate);
            String title=(review.categoryName==null?"הוראה מחזורית":review.categoryName)+
                    " · "+money(review.amount)+" · "+DateFormats.display(review.dueDate);
            StringBuilder message=new StringBuilder();
            message.append("נמצאו ").append(matches.size()).append(" תנועות ידניות אפשריות למועד הזה.\n");
            BudgetDb.RecurringRule currentRule=db.recurringRule(review.recurringId);
            boolean ruleEnded=currentRule!=null&&"ENDED".equals(currentRule.pauseReason);
            message.append(pendingRecurringDecisionStatusText(review,ruleEnded));
            if(matches.isEmpty()) {
                if(review.chargeAlreadyRegistered) {
                    message.append("\n\nלא נמצאה כרגע תנועה ידנית מתאימה. החיוב המחזורי שכבר נרשם יישאר.");
                    showTrackedAlert(new AlertDialog.Builder(this).setTitle(title).setMessage(message.toString())
                            .setNegativeButton("לא עכשיו",null)
                            .setPositiveButton("השאר את החיוב שנרשם",
                                    (d,w)->resolvePendingRecurringAsSeparate(review)).create());
                } else {
                    message.append("\n\nלא נמצאה כרגע תנועה ידנית מתאימה. אפשר לרשום את החיוב המתוכנן בנפרד או לדלג על המועד.");
                    showTrackedAlert(new AlertDialog.Builder(this).setTitle(title).setMessage(message.toString())
                            .setNeutralButton("לא עכשיו",null)
                            .setNegativeButton("דלג על המועד הזה",(d,w)->confirmSkipPendingRecurringReview(review))
                            .setPositiveButton("רשום חיוב נפרד",(d,w)->resolvePendingRecurringAsSeparate(review)).create());
                }
                return;
            }
            showTrackedAlert(new AlertDialog.Builder(this).setTitle(title).setMessage(message.toString())
                    .setNegativeButton("קישור לתנועה קיימת",
                            (d,w)->chooseManualRecurringCandidate(review,matches))
                    .setNeutralButton("לא עכשיו",null)
                    .setPositiveButton(review.chargeAlreadyRegistered?"השאר את שתי התנועות":"אפשרויות נוספות",
                            (d,w)->{
                                if(review.chargeAlreadyRegistered)confirmPendingRecurringAsSeparate(review);
                                else showPendingRecurringActions(review,matches);
                            }).create());
        } catch(Exception error) {
            toast(error.getMessage()==null?"לא ניתן לבדוק את המועד":error.getMessage());
        }
    }

    private void showRestoredPausedReviewChoices(BudgetDb.RecurringPendingReview review) {
        try {
            BudgetDb.RecurringRule rule=db.recurringRule(review.recurringId);
            if(rule==null)throw new IllegalStateException("ההוראה המחזורית לא נמצאה.");
            BudgetDb.RecurringActivationPreview preview=db.previewRecurringActivation(review.recurringId);
            StringBuilder message=new StringBuilder();
            message.append("הגיבוי נוצר בגרסה ישנה שלא שמרה אם ההוראה הושהתה על ידך או באופן אוטומטי. ")
                    .append("כדי למנוע חיוב לא מתוכנן, ההוראה נשארת מושהית עד לבחירתך.\n\n")
                    .append("מועדים שהגיעו או עברו: ").append(preview.overdueOccurrences).append("\n")
                    .append("חיובים חסרים ללא תנועה תואמת: ").append(preview.missingOccurrences).append("\n")
                    .append("סכום החיובים החסרים: ").append(money(preview.missingTotalAmount)).append("\n")
                    .append(restoredPausedReviewManualDueCountText(preview)).append("\n")
                    .append("מועדים שכבר רשומים: ").append(preview.alreadyRecordedOccurrences)
                    .append("\n\nבחר אם להשאיר את ההוראה מושהית או להפעיל אותה.");
            if(!preview.manualMatches.isEmpty()) {
                int shown=Math.min(5,preview.manualMatches.size());
                message.append("\n\nתנועות ידניות אפשריות:");
                for(int i=0;i<shown;i++) {
                    BudgetDb.ManualOccurrenceMatch match=preview.manualMatches.get(i);
                    message.append("\n").append(DateFormats.display(match.date)).append(" · ")
                            .append(money(match.amount)).append(" · מועד ")
                            .append(DateFormats.display(match.matchedDue));
                }
            }
            showTrackedAlert(new AlertDialog.Builder(this)
                    .setTitle("בדיקת הוראה מושהית מהגיבוי")
                    .setMessage(message.toString())
                    .setNegativeButton("השאר מושהית",(d,w)->{
                        try {
                            db.dismissRestoredPausedReview(review.recurringId);
                            toast("ההוראה נשארה מושהית.");
                            render();
                            if(db.pendingRecurringReviewCount()>0)showPendingRecurringReviewDialog();
                        } catch(Exception error) {
                            toast(error.getMessage()==null?"לא ניתן לעדכן את ההוראה":error.getMessage());
                        }
                    })
                    .setNeutralButton("הפעל ודלג על המועדים",(d,w)->resolveRestoredPausedReview(review,false))
                    .setPositiveButton("הפעל ורשום רק חיובים חסרים",(d,w)->resolveRestoredPausedReview(review,true))
                    .create());
        } catch(Exception error) {
            toast(error.getMessage()==null?"לא ניתן לבדוק את ההוראה ששוחזרה":error.getMessage());
        }
    }

    private void resolveRestoredPausedReview(BudgetDb.RecurringPendingReview review,boolean registerMissing) {
        try {
            BudgetDb.RecurringActivationResult result=db.reactivateRecurring(review.recurringId,registerMissing);
            String message=result.ended?"ההוראה הסתיימה לפי תאריך הסיום. ":"ההוראה הופעלה. ";
            if(registerMissing)message+="נרשמו "+result.createdOccurrences+" חיובים חסרים.";
            else message+="דולגו "+result.skippedOccurrences+" מועדים.";
            if(result.manualMatches>0)
                message+=" נמצאו "+result.manualMatches+" מועדים עם תנועות ידניות; הם ממתינים להחלטה.";
            toast(message);
            processRecurringInBackground();
            render();
            if(db.pendingRecurringReviewCount()>0)showPendingRecurringReviewDialog();
        } catch(Exception error) {
            toast(error.getMessage()==null?"לא ניתן להפעיל את ההוראה":error.getMessage());
        }
    }

    private void showPendingRecurringActions(BudgetDb.RecurringPendingReview review,
            List<BudgetDb.ManualOccurrenceMatch> matches) {
        showTrackedAlert(new AlertDialog.Builder(this)
                .setTitle("פעולות למועד החיוב")
                .setMessage("בחר כיצד לטפל במועד "+DateFormats.display(review.dueDate)+".")
                .setNegativeButton("תשלום נפרד — רשום גם חיוב",(d,w)->confirmPendingRecurringAsSeparate(review))
                .setNeutralButton("לא עכשיו",null)
                .setPositiveButton("דלג על המועד הזה",(d,w)->confirmSkipPendingRecurringReview(review))
                .create());
    }

    private void confirmSkipPendingRecurringReview(BudgetDb.RecurringPendingReview review) {
        showTrackedAlert(new AlertDialog.Builder(this)
                .setTitle("אישור דילוג על מועד")
                .setMessage("האם לדלג לצמיתות על מועד החיוב של "+
                        money(review.amount)+" בתאריך "+DateFormats.display(review.dueDate)+
                        "? לא תירשם תנועה עבור מועד זה.")
                .setNegativeButton("חזרה",null)
                .setPositiveButton("כן, דלג על המועד",(d,w)->skipPendingRecurringReview(review))
                .create());
    }

    private void skipPendingRecurringReview(BudgetDb.RecurringPendingReview review) {
        try {
            db.skipPendingRecurringReview(review.recurringId,review.dueDate);
            toast("המועד דולג. לא נוצרה תנועה חדשה.");
            render();
            if(db.pendingRecurringReviewCount()>0)showPendingRecurringReviewDialog();
        } catch(Exception error) {
            toast(error.getMessage()==null?"לא ניתן לדלג על המועד":error.getMessage());
        }
    }

    private void chooseManualRecurringCandidate(BudgetDb.RecurringPendingReview review,
            List<BudgetDb.ManualOccurrenceMatch> matches) {
        String[] labels=new String[matches.size()];
        for(int i=0;i<matches.size();i++) {
            BudgetDb.ManualOccurrenceMatch match=matches.get(i);
            String note=match.note==null||match.note.trim().isEmpty()?"ללא תיאור":match.note.trim();
            String payment=match.manualPayment==null||match.manualPayment.trim().isEmpty()?"לא צוין":match.manualPayment;
            boolean meaningful=db.isMeaningfulManualCandidate(review.recurringId,match.transactionId);
            labels[i]=DateFormats.display(match.date)+" · "+money(match.amount)+" · "+payment+
                    " · "+(match.amountExact?"סכום זהה":"סכום שונה")+" · "+note+
                    (meaningful?" · התאמה אפשרית":" · התאמה חלשה — נדרש אישור מפורש");
        }
        showTrackedAlert(new AlertDialog.Builder(this).setTitle("בחר את התנועה ששילמה את החיוב")
                .setItems(labels,(dialog,which)->{
                    BudgetDb.ManualOccurrenceMatch selected=matches.get(which);
                    confirmPendingRecurringLink(review,selected);
                })
                .setNegativeButton("ביטול",null).create());
    }

    private void confirmPendingRecurringLink(BudgetDb.RecurringPendingReview review,
            BudgetDb.ManualOccurrenceMatch match) {
        String note=match.note==null||match.note.trim().isEmpty()?"ללא תיאור":match.note.trim();
        long replaceId=review.chargeAlreadyRegistered
                ?db.recurringOccurrenceIdForDue(review.recurringId,review.dueDate):0;
        BudgetDb.RecurringRule currentRule=db.recurringRule(review.recurringId);
        long scheduledAmount=currentRule==null?review.amount:currentRule.amount;
        boolean meaningful=db.isMeaningfulManualCandidate(review.recurringId,match.transactionId);
        String message="לשייך את התנועה מ־"+DateFormats.display(match.date)+" ("+note+") למועד ההוראה "+
                DateFormats.display(review.dueDate)+"?\n\n"+
                buildManualRecurringLinkAmountsText(scheduledAmount,match.amount,meaningful);
        if(replaceId>0) {
            long replacedTransactionAmount=db.transactionAmountById(replaceId);
            message+=buildRecurringReplacementConfirmationText(money(replacedTransactionAmount));
        }
        showTrackedAlert(new AlertDialog.Builder(this).setTitle("אישור קישור תנועה").setMessage(message)
                .setNegativeButton("ביטול",null)
                .setPositiveButton("כן, זו אותה הוצאה",(d,w)->{
                    try {
                        BudgetDb.RecurringRule rule=db.recurringRule(review.recurringId);
                        boolean autoPaused=rule!=null&&!rule.active&&"REVIEW".equals(rule.pauseReason);
                        boolean userPaused=rule!=null&&!rule.active&&!autoPaused&&!"ENDED".equals(rule.pauseReason);
                        db.linkManualTransactionToRecurring(review.recurringId,match.transactionId,
                                review.dueDate,replaceId,true);
                        String status=autoPaused?" ההוראה שהושהתה אוטומטית חזרה לפעול."
                                :(userPaused?" ההוראה נשארה מושהית, כי היא הושהתה ידנית.":"");
                        toast("התנועה קושרה למועד החיוב."+status);
                        processRecurringInBackground();render();
                        if(db.pendingRecurringReviewCount()>0)showPendingRecurringReviewDialog();
                    } catch(Exception error) {
                        toast(error.getMessage()==null?"לא ניתן לקשר את התנועה":error.getMessage());
                    }
                }).create());
    }

    private void confirmPendingRecurringAsSeparate(BudgetDb.RecurringPendingReview review) {
        String message=review.chargeAlreadyRegistered
                ?"החיוב המחזורי של "+money(review.amount)+" בתאריך "+DateFormats.display(review.dueDate)+
                        " כבר נרשם. התנועה הידנית תישאר בנפרד ושתי התנועות יישמרו."
                :"האם לרשום גם את החיוב המתוכנן של "+money(review.amount)+
                        " בתאריך "+DateFormats.display(review.dueDate)+
                        "? התנועה הידנית הקיימת תישאר, והחיוב המחזורי יירשם בנוסף.";
        showTrackedAlert(new AlertDialog.Builder(this).setTitle("אישור תשלום נפרד")
                .setMessage(message)
                .setNegativeButton("ביטול",null)
                .setPositiveButton(review.chargeAlreadyRegistered?"השאר את שתי התנועות":"כן, זה תשלום נפרד",
                        (d,w)->resolvePendingRecurringAsSeparate(review)).create());
    }

    private void resolvePendingRecurringAsSeparate(BudgetDb.RecurringPendingReview review) {
        try {
            db.resolvePendingRecurringReviewAsSeparate(review.recurringId,review.dueDate);
            toast(review.chargeAlreadyRegistered
                    ?"החיוב המחזורי נשאר והתנועה הידנית נשמרה בנפרד."
                    :"החיוב המתוכנן נרשם בנפרד. התנועה הידנית הקיימת נשמרה.");
            processRecurringInBackground();render();
            if(db.pendingRecurringReviewCount()>0)showPendingRecurringReviewDialog();
        } catch(Exception error) { toast(error.getMessage()==null?"לא ניתן לרשום את החיוב הנפרד":error.getMessage()); }
    }


    private void renderUpcomingRecurringPage() {
        LinearLayout b=body();
        LinearLayout header=row();
        header.addView(text("החיובים הבאים",21,Color.rgb(18,45,86),true),
                new LinearLayout.LayoutParams(0,-2,1));
        header.addView(actionButton("חזרה להגדרות",Color.rgb(103,122,148),()->{
            upcomingRecurringOpen=false;
            currentTab=3;
            render();
        }));
        b.addView(header,params(-1,-2,0,0,0,8));
        b.addView(text("רשימה מאוחדת של החיובים העתידיים מכל ההוראות הפעילות, לפי תאריך.",
                11,Color.rgb(103,122,148),false),params(-1,-2,0,0,0,5));
        b.addView(text("מוצגים רק חיובים שטרם נרשמו. תנועה שכבר הוזנה מראש נשארת ברשימת התנועות ולא תופיע כאן שוב.",
                10,Color.rgb(45,92,158),false),params(-1,-2,0,0,0,10));

        List<BudgetDb.RecurringRule> rules=db.recurringRules();
        LocalDate today=LocalDate.now();
        LocalDate oneYearEnd=today.plusMonths(12);
        LocalDate forecastEnd=oneYearEnd;
        int activeRules=0,pausedRules=0;
        for(BudgetDb.RecurringRule rule:rules) {
            if(!rule.active) {
                pausedRules++;
                continue;
            }
            activeRules++;
            if(rule.endDate!=null&&!rule.endDate.trim().isEmpty()) {
                try {
                    LocalDate ruleEnd=LocalDate.parse(rule.endDate);
                    if(ruleEnd.isAfter(forecastEnd))forecastEnd=ruleEnd;
                } catch(Exception invalidEndDate) {
                    android.util.Log.w("BudgetManager","Invalid recurring end date for rule "+rule.id);
                }
            }
        }

        List<BudgetDb.RecurringForecastItem> allForecast=
                db.recurringForecastItems("ALL",0,today.toString(),forecastEnd.toString());
        List<BudgetDb.RecurringForecastItem> forecast=new ArrayList<>();
        Map<Long,Integer> remainingByRule=new LinkedHashMap<>();
        Map<Long,String> lastDueByRule=new LinkedHashMap<>();
        for(BudgetDb.RecurringForecastItem occurrence:allForecast) {
            BudgetDb.RecurringRule rule=occurrence.rule;
            // An instruction without an end date has an infinite schedule. Show
            // a useful 12-month window for it, while finite rules show every
            // remaining unposted occurrence through their stored end boundary.
            if((rule.endDate==null||rule.endDate.trim().isEmpty()) &&
                    LocalDate.parse(occurrence.dueDate).isAfter(oneYearEnd))continue;
            forecast.add(occurrence);
            Integer count=remainingByRule.get(rule.id);
            remainingByRule.put(rule.id,count==null?1:count+1);
            lastDueByRule.put(rule.id,occurrence.dueDate);
        }

        LinearLayout overview=card();
        overview.addView(text("מצב כל ההוראות",15,Color.rgb(18,45,86),true));
        overview.addView(text(rules.size()+" הוראות בסך הכול · "+activeRules+
                " פעילות · "+pausedRules+" מושהות",11,Color.rgb(103,122,148),false),
                params(-1,-2,0,5,0,7));
        overview.addView(text("בהוראות עם תאריך סיום מוצגים כל המועדים שנותרו. בהוראות ללא תאריך סיום מוצגים 12 החודשים הקרובים.",
                10,Color.rgb(103,122,148),false));
        b.addView(overview,params(-1,-2,0,0,0,10));

        if(!rules.isEmpty()) {
            LinearLayout ruleStatus=card();
            ruleStatus.addView(text("פירוט לפי הוראה",15,Color.rgb(18,45,86),true));
            for(BudgetDb.RecurringRule rule:rules) {
                LinearLayout item=row();
                item.setPadding(0,dp(7),0,dp(7));
                item.addView(categoryIconView(rule.categoryIcon,34,softCategoryColor(rule.categoryId)),
                        params(34,34,0,0,0,0));
                LinearLayout labels=new LinearLayout(this);
                labels.setOrientation(LinearLayout.VERTICAL);
                labels.setPadding(dp(8),0,dp(4),0);
                labels.addView(text(("INCOME".equals(rule.type)?"הכנסה":"הוצאה")+" · "+
                        rule.categoryName+" · "+money(rule.amount),12,Color.rgb(29,67,119),true));
                String description=rule.note==null||rule.note.trim().isEmpty()
                        ?"ללא תיאור":rule.note.trim();
                labels.addView(text(description+" · "+frequencyHeb(rule.frequency),
                        10,Color.rgb(103,122,148),false));
                if(!rule.active) {
                    String pausedLabel="מושהית על ידך";
                    if("ENDED".equals(rule.pauseReason))pausedLabel="ההוראה הסתיימה";
                    else if("REVIEW".equals(rule.pauseReason))pausedLabel="מושהית לצורך בדיקה";
                    labels.addView(text(pausedLabel+" · לא נכללת בחיובים הצפויים",
                            10,Color.rgb(145,105,69),true));
                } else {
                    int remaining=remainingByRule.containsKey(rule.id)?remainingByRule.get(rule.id):0;
                    String status=remaining>0
                            ?"נותרו "+remaining+" חיובים שטרם נרשמו"
                            :"אין חיובים נוספים שטרם נרשמו בטווח המוצג";
                    String last=lastDueByRule.get(rule.id);
                    if(last!=null)status+=" · האחרון בטווח: "+DateFormats.display(last);
                    labels.addView(text(status,10,Color.rgb(35,120,98),true));
                    labels.addView(text(rule.endDate==null||rule.endDate.trim().isEmpty()
                            ?"ללא תאריך סיום · מוצגים 12 חודשים קדימה"
                            :"תוקף ההוראה עד: "+displayEndDate(rule.endDate),
                            10,Color.rgb(103,122,148),false));
                }
                item.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
                item.setOnClickListener(v->showRecurringDialog(rule.type,rule));
                ruleStatus.addView(item,params(-1,-2,0,0,0,0));
                addDivider(ruleStatus);
            }
            b.addView(ruleStatus,params(-1,-2,0,0,0,10));
        }

        LinearLayout filters=row();
        Spinner typeFilter=spinner(new String[]{"כל החיובים","הוצאות בלבד","הכנסות בלבד"});
        filters.addView(typeFilter,new LinearLayout.LayoutParams(0,dp(48),1));
        b.addView(filters,params(-1,-2,0,0,0,6));
        EditText search=edit("חיפוש לפי קטגוריה, תיאור או סכום",InputType.TYPE_CLASS_TEXT);
        search.setSingleLine(true);
        b.addView(search,params(-1,48,0,0,0,6));
        TextView totalsLabel=text("",11,Color.rgb(45,92,158),true);
        b.addView(totalsLabel,params(-1,-2,0,2,0,4));
        TextView countLabel=text("",11,Color.rgb(103,122,148),true);
        b.addView(countLabel,params(-1,-2,0,2,0,6));
        LinearLayout results=new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        b.addView(results,params(-1,-2,0,0,0,0));

        Runnable refresh=()->{
            if(!search.isAttachedToWindow())return;
            String query=search.getText().toString().trim().toLowerCase(Locale.ROOT);
            String queryDigits=query.replaceAll("[^0-9]","");
            int selectedType=typeFilter.getSelectedItemPosition();
            results.removeAllViews();
            int visible=0;
            long visibleIncome=0,visibleExpenses=0;
            for(BudgetDb.RecurringForecastItem occurrence:forecast) {
                BudgetDb.RecurringRule rule=occurrence.rule;
                boolean income="INCOME".equals(rule.type);
                if(selectedType==1&&income)continue;
                if(selectedType==2&&!income)continue;
                String note=rule.note==null||rule.note.trim().isEmpty()
                        ?"ללא תיאור":rule.note.trim();
                String amountText=String.format(Locale.US,"%.2f",rule.amount/100.0);
                String dateText=DateFormats.display(occurrence.dueDate);
                String searchable=(rule.categoryName+" "+note+" "+amountText+" "+
                        dateText+" "+frequencyHeb(rule.frequency)).toLowerCase(Locale.ROOT);
                String amountDigits=amountText.replaceAll("[^0-9]","");
                if(!query.isEmpty()&&!searchable.contains(query)&&
                        (queryDigits.isEmpty()||!amountDigits.contains(queryDigits)))continue;

                visible++;
                if(income)visibleIncome+=rule.amount;else visibleExpenses+=rule.amount;
                LinearLayout item=card();
                LinearLayout line=row();
                line.addView(categoryIconView(rule.categoryIcon,38,softCategoryColor(rule.categoryId)),
                        params(38,38,0,0,0,0));
                LinearLayout details=new LinearLayout(this);
                details.setOrientation(LinearLayout.VERTICAL);
                details.setPadding(dp(8),0,dp(4),0);
                details.addView(text(dateText+" · "+rule.categoryName,13,
                        Color.rgb(29,67,119),true));
                details.addView(text(note,11,Color.rgb(55,78,108),false));
                String payment=(rule.payment==null||rule.payment.trim().isEmpty())
                        ?"לא צוין":rule.payment.trim();
                details.addView(text(frequencyHeb(rule.frequency)+" · "+payment,
                        10,Color.rgb(103,122,148),false));
                line.addView(details,new LinearLayout.LayoutParams(0,-2,1));
                TextView amount=text((income?"+":"−")+money(rule.amount),14,
                        income?Color.rgb(35,145,112):Color.rgb(190,74,91),true);
                amount.setMaxLines(1);
                line.addView(amount);
                item.addView(line);
                results.addView(item,params(-1,-2,0,0,0,7));
            }
            totalsLabel.setText("סך החיובים בתצוגה: הכנסות +"+money(visibleIncome)+
                    " · הוצאות −"+money(visibleExpenses));
            countLabel.setText("מוצגים "+visible+" חיובים עתידיים שטרם נרשמו");
            if(visible==0)results.addView(emptyMessage(query.isEmpty()
                    ?"אין חיובים עתידיים שטרם נרשמו בטווח המוצג."
                    :"לא נמצאו חיובים שמתאימים לחיפוש או לסינון."));
        };
        search.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){refresh.run();}
            public void afterTextChanged(android.text.Editable s){}
        });
        typeFilter.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> parent,View view,int position,long id){refresh.run();}
            public void onNothingSelected(AdapterView<?> parent){}
        });
        refresh.run();
    }

    private void renderRecurringManagementPage() {
        LinearLayout b=body();
        LinearLayout header=row();
        header.addView(text("הוראות מחזוריות",21,Color.rgb(18,45,86),true),
                new LinearLayout.LayoutParams(0,-2,1));
        header.addView(actionButton("חזרה להגדרות",Color.rgb(103,122,148),()->{
            recurringManagementOpen=false;
            recurringSearchText="";
            currentTab=3;
            render();
        }));
        b.addView(header,params(-1,-2,0,0,0,8));
        b.addView(text("כאן אפשר לחפש, לערוך הוראה, לקשר תנועה ידנית ולשנות את מצב ההוראה.",
                11,Color.rgb(103,122,148),false),params(-1,-2,0,0,0,10));
        b.addView(actionButton("＋ הוספת הוראה מחזורית",Color.rgb(31,103,210),()->chooseRecurringType()),
                params(-1,44,0,0,0,10));

        EditText search=edit("חיפוש לפי סכום, קטגוריה או תיאור",InputType.TYPE_CLASS_TEXT);
        search.setSingleLine(true);
        search.setText(recurringSearchText);
        b.addView(search,params(-1,48,0,0,0,6));
        TextView countLabel=text("",11,Color.rgb(103,122,148),true);
        b.addView(countLabel,params(-1,-2,0,2,0,6));
        LinearLayout results=new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        b.addView(results,params(-1,-2,0,0,0,0));

        Runnable refresh=()->{
            if(!search.isAttachedToWindow())return;
            String query=search.getText().toString().trim().toLowerCase(Locale.ROOT);
            String queryDigits=query.replaceAll("[^0-9]","");
            List<BudgetDb.RecurringRule> all=db.recurringRules();
            results.removeAllViews();
            int visible=0;
            for(BudgetDb.RecurringRule rule:all) {
                String amountText=String.format(Locale.US,"%.2f",rule.amount/100.0);
                String noteText=rule.note==null?"":rule.note;
                String searchable=(rule.categoryName+" "+noteText+" "+amountText).toLowerCase(Locale.ROOT);
                String amountDigits=amountText.replaceAll("[^0-9]","");
                boolean matches=query.isEmpty()||searchable.contains(query)||
                        (!queryDigits.isEmpty()&&amountDigits.contains(queryDigits));
                if(!matches)continue;
                visible++;

                LinearLayout item=card();
                LinearLayout top=row();
                top.addView(categoryIconView(rule.categoryIcon,38,softCategoryColor(rule.categoryId)),
                        params(38,38,0,0,0,0));
                LinearLayout labels=new LinearLayout(this);
                labels.setOrientation(LinearLayout.VERTICAL);
                labels.setPadding(dp(8),0,dp(4),0);
                labels.addView(text(("INCOME".equals(rule.type)?"הכנסה קבועה":"הוצאה קבועה")+
                        " · "+rule.categoryName,13,Color.rgb(29,67,119),true));
                labels.addView(text(money(rule.amount)+" · "+frequencyHeb(rule.frequency)+
                        " · החיוב הבא: "+displayEndDate(rule.nextDue),
                        11,Color.rgb(45,92,158),true));
                String description=noteText.trim().isEmpty()?"ללא תיאור":noteText.trim();
                TextView descriptionView=text(description+" · "+(rule.active?"פעילה":"מושהית"),
                        10,Color.rgb(103,122,148),false);
                descriptionView.setMaxLines(2);
                descriptionView.setEllipsize(android.text.TextUtils.TruncateAt.END);
                labels.addView(descriptionView);
                top.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
                item.addView(top);
                top.setOnClickListener(v->showRecurringDialog(rule.type,rule));

                LinearLayout actions=row();
                actions.addView(actionButton("עריכת הוראה",Color.rgb(31,103,210),
                        ()->showRecurringDialog(rule.type,rule)),
                        new LinearLayout.LayoutParams(0,dp(40),1));
                actions.addView(actionButton("קישור תנועה ידנית",Color.rgb(37,99,235),
                        ()->showManualRecurringLinkDialog(rule)),
                        new LinearLayout.LayoutParams(0,dp(40),1));
                item.addView(actions,params(-1,-2,0,8,0,0));

                LinearLayout stateRow=row();
                String pauseLabel="ההוראה מושהית על ידך";
                if("REVIEW".equals(rule.pauseReason))pauseLabel="ההוראה הושהתה אוטומטית לבדיקה";
                else if("ENDED".equals(rule.pauseReason))pauseLabel="ההוראה הסתיימה";
                TextView state=text(rule.active?"ההוראה פעילה":pauseLabel,10,
                        rule.active?Color.rgb(35,145,112):Color.rgb(135,148,169),true);
                stateRow.addView(state,new LinearLayout.LayoutParams(0,-2,1));
                Switch activeSwitch=new Switch(this);
                activeSwitch.setChecked(rule.active);
                activeSwitch.setShowText(false);
                activeSwitch.setOnCheckedChangeListener((button,checked)->
                        handleRecurringActivationSwitch(rule,activeSwitch,checked));
                stateRow.addView(activeSwitch);
                item.addView(stateRow,params(-1,-2,0,4,0,0));
                item.setOnLongClickListener(v->{
                    showTrackedAlert(new AlertDialog.Builder(this)
                            .setTitle("מחיקת הוראה מחזורית")
                            .setMessage("למחוק את ההוראה? כל התנועות שכבר נרשמו יישארו בהיסטוריה כתנועות רגילות.")
                            .setNegativeButton("ביטול",null)
                            .setPositiveButton("מחיקה",(dialog,which)->{
                                db.deleteRecurring(rule.id);
                                toast("ההוראה נמחקה");
                                render();
                            }).create());
                    return true;
                });
                results.addView(item,params(-1,-2,0,0,0,9));
            }
            countLabel.setText("מציג "+visible+" מתוך "+all.size()+" הוראות מחזוריות");
            if(visible==0)results.addView(emptyMessage(query.isEmpty()
                    ?"אין הוראות מחזוריות. אפשר להוסיף הוראה חדשה."
                    :"לא נמצאו הוראות שמתאימות לחיפוש."));
        };
        search.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){
                recurringSearchText=s.toString();
                refresh.run();
            }
            public void afterTextChanged(android.text.Editable s){}
        });
        refresh.run();
    }

    private void showManualRecurringLinkDialog(BudgetDb.RecurringRule rule) {
        try {
            List<BudgetDb.ManualOccurrenceMatch> matches=
                    db.previewManualTransactionsForRecurring(rule.id);
            if(matches.isEmpty()) {
                toast("לא נמצאו תנועות רגילות תואמות למועדי החיוב של ההוראה.");
                return;
            }
            String[] labels=new String[matches.size()];
            for(int i=0;i<matches.size();i++) {
                BudgetDb.ManualOccurrenceMatch match=matches.get(i);
                String description=match.note==null||match.note.trim().isEmpty()
                        ?"ללא תיאור":match.note.trim();
                String occupancy=match.occupied
                        ?" · כבר רשומה תנועה להוראה במועד הזה"
                        :"";
                String payment=match.manualPayment==null||match.manualPayment.trim().isEmpty()
                        ?"לא צוין":match.manualPayment.trim();
                boolean meaningful=db.isMeaningfulManualCandidate(rule.id,match.transactionId);
                labels[i]=DateFormats.display(match.date)+" · "+money(match.amount)+" · "+payment+" · "+description+
                        " · "+(match.amountExact?"סכום זהה":"סכום שונה")+" · "+
                        manualCandidateStrengthLabel(meaningful)+" · סכום ההוראה "+money(rule.amount)+
                        " · חיוב "+DateFormats.display(match.matchedDue)+occupancy;
            }
            showTrackedAlert(new AlertDialog.Builder(this)
                    .setTitle("בחירת תנועה לקישור להוראה")
                    .setItems(labels,(dialog,which)->{
                        BudgetDb.ManualOccurrenceMatch selected=matches.get(which);
                        String description=selected.note==null||selected.note.trim().isEmpty()
                                ?"ללא תיאור":selected.note.trim();
                        if(selected.occupied&&selected.existingTransactionId<=0) {
                            toast("נמצאו כמה תנועות המשויכות למועד הזה. לא ניתן לבצע החלפה אוטומטית.");
                            return;
                        }
                        boolean replacing=selected.existingTransactionId>0;
                        String selectedPayment=selected.manualPayment==null||
                                selected.manualPayment.trim().isEmpty()
                                ?"לא צוין":selected.manualPayment.trim();
                        boolean meaningful=db.isMeaningfulManualCandidate(rule.id,selected.transactionId);
                        String message="התנועה הידנית מ־"+DateFormats.display(selected.date)+
                                " ("+description+"; "+selectedPayment+") תשויך למועד "+
                                DateFormats.display(selected.matchedDue)+" של ההוראה.\n\n"+
                                buildManualRecurringLinkAmountsText(rule.amount,selected.amount,meaningful);
                        if(replacing) {
                            String oldDescription=selected.existingNote==null||
                                    selected.existingNote.trim().isEmpty()
                                    ?"ללא תיאור":selected.existingNote.trim();
                            String oldPayment=selected.existingPayment==null||
                                    selected.existingPayment.trim().isEmpty()
                                    ?"לא צוין":selected.existingPayment.trim();
                            String manualPayment=selected.manualPayment==null||
                                    selected.manualPayment.trim().isEmpty()
                                    ?"לא צוין":selected.manualPayment.trim();
                            message+="\n\nהתנועה המחזורית הקיימת שתוסר:\n"+
                                    DateFormats.display(selected.existingDate)+" · "+
                                    money(selected.existingAmount)+" · "+oldPayment+" · "+oldDescription+
                                    "\n\nהתנועה הידנית שתישמר:\n"+
                                    DateFormats.display(selected.date)+" · "+money(selected.amount)+
                                    " · "+manualPayment+" · "+description+
                                    "\n\nאישור ההחלפה יסיר את התנועה הקיימת וישמור את התנועה הידנית במקומה. "+
                                    "יש לאשר זאת רק כאשר שתי התנועות מתעדות את אותו חיוב.";
                        }
                        showTrackedAlert(new AlertDialog.Builder(this)
                                .setTitle(replacing?"אישור החלפת תנועה וקישור":"אישור קישור")
                                .setMessage(message)
                                .setNegativeButton("ביטול",null)
                                .setPositiveButton(replacing?"החלפה וקישור":"קישור",(confirm,choice)->{
                                    try {
                                        db.linkManualTransactionToRecurring(rule.id,
                                                selected.transactionId,selected.matchedDue,
                                                selected.existingTransactionId,true);
                                        toast(replacing
                                                ?"התנועה הידנית נשמרה במקום התנועה המחזורית הקודמת."
                                                :(!rule.active&&"REVIEW".equals(rule.pauseReason)
                                                        ?"התנועה קושרה וההוראה שהושהתה אוטומטית חזרה לפעול."
                                                        :(!rule.active&&!"ENDED".equals(rule.pauseReason)
                                                                ?"התנועה קושרה. ההוראה נשארה מושהית כי הושהתה ידנית."
                                                                :"התנועה קושרה להוראה. לא ייווצר חיוב כפול לאותו מועד.")));
                                        processRecurringInBackground();
                                        render();
                                    } catch(Exception error) {
                                        toast(error.getMessage()==null?"לא ניתן לקשר את התנועה":error.getMessage());
                                    }
                                }).create());
                    }).create());
        } catch(Exception error) {
            toast(error.getMessage()==null?"לא ניתן לבדוק תנועות לקישור":error.getMessage());
        }
    }

    private void showCategoryActions(BudgetDb.Category c) {
        showTrackedAlert(new AlertDialog.Builder(this).setTitle(categoryIconLabel(c.icon)+" "+c.name)
                .setItems(new String[]{"עריכת קטגוריה","מחיקת קטגוריה"},(d,w)->{
                    if(w==0)showCategoryDialog(c);
                    else if(db.categoryHasRecurringUsage(c.id)) {
                        showTrackedAlert(new AlertDialog.Builder(this).setTitle("לא ניתן למחוק את הקטגוריה")
                                .setMessage("הקטגוריה משמשת הוראה מחזורית. כדי למחוק אותה, יש לערוך או למחוק תחילה את ההוראה.")
                                .setPositiveButton("אישור",null).create());
                    } else showTrackedAlert(new AlertDialog.Builder(this).setTitle("מחיקת קטגוריה")
                            .setMessage("מחיקת הקטגוריה תסיר אותה מהרשימה בלבד. תנועות העבר ישמרו את השם והאייקון שהיו בהן; שינוי שם הקטגוריה מעדכן גם את התנועות הקודמות.")
                            .setNegativeButton("ביטול",null)
                            .setPositiveButton("מחיקה",(x,y)->{db.deleteCategory(c.id);render();})
                            .create());
                }).create());
    }

    private void showCategoryDialog(BudgetDb.Category existing) {
        LinearLayout form=formBox();
        EditText name=edit("שם הקטגוריה",InputType.TYPE_CLASS_TEXT);
        Spinner type=spinner(new String[]{"EXPENSE","INCOME"});
        type.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_item,new String[]{"הוצאה","הכנסה"}){{
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        }});
        String[] selectedIcon={pendingImportedCategoryIcon!=null?pendingImportedCategoryIcon:
                existing==null?"🛒":existing.icon};
        FrameLayout iconPreview=new FrameLayout(this);
        iconPreview.setBackground(rounded(Color.rgb(239,245,255),15));
        updateCategoryIconPreview(iconPreview,selectedIcon[0]);
        LinearLayout iconField=row();
        iconField.addView(iconPreview,params(54,54,0,0,0,0));
        TextView iconHint=text("בחירת אייקון לקטגוריה",13,Color.rgb(45,92,158),true);
        iconHint.setPadding(dp(10),0,0,0);
        iconField.addView(iconHint,new LinearLayout.LayoutParams(0,-2,1));
        iconField.setOnClickListener(v->showEmojiPicker(selectedIcon,iconPreview));
        pendingCategoryIcon=selectedIcon;
        pendingCategoryIconPreview=iconPreview;

        EditText mb=edit("תקציב חודשי לקטגוריה (אופציונלי)",InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        EditText wb=edit("תקציב שבועי לקטגוריית הוצאה (אופציונלי)",InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        EditText yb=edit("תקציב שנתי לקטגוריה (אופציונלי)",InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        boolean categoryTypeLocked=existing!=null&&db.categoryHasUsage(existing.id);
        if(existing!=null){
            name.setText(existing.name);
            type.setSelection("INCOME".equals(existing.type)?1:0);
            mb.setText(formatInput(existing.monthlyBudget));
            wb.setText(formatInput(existing.weeklyBudget));
            yb.setText(formatInput(existing.yearlyBudget));
        }
        if(categoryTypeLocked)type.setEnabled(false);
        form.addView(fieldLabel("שם"));form.addView(name);
        form.addView(fieldLabel("סוג"));form.addView(type);
        if(categoryTypeLocked)form.addView(text(
                "לא ניתן לשנות סוג של קטגוריה שכבר משויכת לתנועות או להוראות. אפשר ליצור קטגוריה חדשה.",
                10,Color.rgb(103,122,148),false),params(-1,-2,0,3,0,5));
        form.addView(fieldLabel("אייקון"));form.addView(iconField,params(-1,56,0,0,0,0));
        form.addView(actionButton("ייבוא תמונה מהמכשיר",Color.rgb(31,103,210),()->chooseCategoryImage()),
                params(-1,42,0,6,0,0));
        form.addView(text("התמונה תיחתך לריבוע, תוקטן ל־96×96 ותישמר כ־PNG בתוך האפליקציה.",
                10,Color.rgb(103,122,148),false),params(-1,-2,0,3,0,5));
        form.addView(fieldLabel("תקציב חודשי"));form.addView(mb);
        form.addView(fieldLabel("תקציב שבועי · שבוע מיום ראשון עד שבת"));form.addView(wb);
        form.addView(text("התקציב השבועי והחודשי לקטגוריות מוצג במסך הראשי במעקב תקציבי קטגוריות.",
                10,Color.rgb(103,122,148),false),params(-1,-2,0,3,0,5));
        form.addView(fieldLabel("תקציב שנתי"));form.addView(yb);

        showFormDialog(existing==null?"הוספת קטגוריה":"עריכת קטגוריה",form,"שמירה",()->{
            String n=name.getText().toString().trim();
            if(n.isEmpty()){name.setError("נדרש שם");return false;}
            String t=type.getSelectedItemPosition()==1?"INCOME":"EXPENSE";
            String ic=selectedIcon[0];
            long m=parseMoney(mb.getText().toString()),w=parseMoney(wb.getText().toString()),y=parseMoney(yb.getText().toString());
            if(m<0){mb.setError("סכום לא תקין");return false;}
            if(w<0){wb.setError("סכום לא תקין");return false;}
            if(y<0){yb.setError("סכום לא תקין");return false;}
            if(existing==null)db.addCategory(n,ic,t,m,w,y);else db.updateCategory(existing.id,n,ic,t,m,w,y);
            pendingImportedCategoryIcon=null;
            toast("הקטגוריה נשמרה");render();return true;
        },()->{
            pendingImportedCategoryIcon=null;
            pendingCategoryIcon=null;
            pendingCategoryIconPreview=null;
        });
    }

    private void showEmojiPicker(String[] selectedIcon,FrameLayout preview) {
        GridView grid=new GridView(this);
        grid.setNumColumns(5);
        grid.setHorizontalSpacing(dp(7));
        grid.setVerticalSpacing(dp(7));
        grid.setPadding(dp(8),dp(8),dp(8),dp(8));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setLayoutParams(new ViewGroup.LayoutParams(-1,dp(320)));
        grid.setAdapter(new BaseAdapter(){
            @Override public int getCount(){return emojiOptions.length;}
            @Override public Object getItem(int position){return emojiOptions[position];}
            @Override public long getItemId(int position){return position;}
            @Override public View getView(int position,View convertView,ViewGroup parent){
                TextView cell=convertView instanceof TextView?(TextView)convertView:text(emojiOptions[position],25,Color.BLACK,false);
                cell.setText(emojiOptions[position]);
                cell.setGravity(Gravity.CENTER);
                cell.setBackground(rounded(emojiOptions[position].equals(selectedIcon[0])?
                        Color.rgb(224,237,255):Color.rgb(246,248,252),13));
                cell.setLayoutParams(new AbsListView.LayoutParams(-1,dp(50)));
                return cell;
            }
        });
        AlertDialog picker=new AlertDialog.Builder(this).setTitle("בחר אייקון לקטגוריה")
                .setView(grid).setNegativeButton("סגירה",null).create();
        grid.setOnItemClickListener((parent,view,position,id)->{
            selectedIcon[0]=emojiOptions[position];
            updateCategoryIconPreview(preview,selectedIcon[0]);
            picker.dismiss();
        });
        showTrackedAlert(picker);
    }

    private void updateCategoryIconPreview(FrameLayout preview,String icon) {
        preview.removeAllViews();
        View image=categoryIconView(icon,48,Color.rgb(239,245,255));
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(dp(48),dp(48),Gravity.CENTER);
        preview.addView(image,lp);
    }

    private void chooseCategoryImage() {
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivityForResult(intent,REQ_CATEGORY_ICON);
    }

    private String importCategoryIcon(Uri uri) throws Exception {
        BitmapFactory.Options bounds=new BitmapFactory.Options();
        bounds.inJustDecodeBounds=true;
        try(InputStream in=getContentResolver().openInputStream(uri)) {
            if(in==null)throw new IllegalArgumentException("לא ניתן לפתוח את קובץ התמונה");
            BitmapFactory.decodeStream(in,null,bounds);
        }
        if(bounds.outWidth<=0||bounds.outHeight<=0)
            throw new IllegalArgumentException("הקובץ אינו תמונה נתמכת. נסה PNG, JPG או WebP.");
        int sample=1;
        while(Math.max(bounds.outWidth/sample,bounds.outHeight/sample)>512)sample*=2;
        BitmapFactory.Options options=new BitmapFactory.Options();
        options.inSampleSize=sample;
        Bitmap decoded;
        try(InputStream in=getContentResolver().openInputStream(uri)) {
            if(in==null)throw new IllegalArgumentException("לא ניתן לקרוא את התמונה");
            decoded=BitmapFactory.decodeStream(in,null,options);
        }
        if(decoded==null)throw new IllegalArgumentException("לא ניתן לפענח את התמונה");
        int side=Math.min(decoded.getWidth(),decoded.getHeight());
        int left=(decoded.getWidth()-side)/2;
        int top=(decoded.getHeight()-side)/2;
        Bitmap square=Bitmap.createBitmap(decoded,left,top,side,side);
        Bitmap scaled=Bitmap.createScaledBitmap(square,96,96,true);
        ByteArrayOutputStream output=new ByteArrayOutputStream();
        boolean compressed=scaled.compress(Bitmap.CompressFormat.PNG,100,output);
        byte[] bytes=output.toByteArray();
        // Recycle each distinct bitmap only after compression (createBitmap/createScaledBitmap
        // may return the same object when the source already has the requested dimensions).
        if(decoded!=scaled)decoded.recycle();
        if(square!=decoded&&square!=scaled)square.recycle();
        scaled.recycle();
        if(!compressed)throw new IllegalStateException("לא ניתן להמיר את התמונה ל־PNG");
        if(bytes.length>120000)throw new IllegalArgumentException("התמונה גדולה מדי לאחר ההמרה");
        return "IMG:"+Base64.encodeToString(bytes,Base64.NO_WRAP);
    }

    private boolean isCustomCategoryIcon(String icon) {
        return icon!=null&&icon.startsWith("IMG:");
    }

    private String categoryIconLabel(String icon) {
        if(isCustomCategoryIcon(icon))return "🖼️";
        return icon==null||icon.trim().isEmpty()?"📦":icon;
    }

    private View categoryIconView(String icon,int size,int backgroundColor) {
        if(isCustomCategoryIcon(icon)) {
            try {
                byte[] bytes=Base64.decode(icon.substring(4),Base64.DEFAULT);
                Bitmap bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.length);
                if(bitmap!=null) {
                    ImageView image=new ImageView(this);
                    image.setImageBitmap(bitmap);
                    image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    image.setBackground(rounded(backgroundColor,12));
                    image.setClipToOutline(true);
                    return image;
                }
            } catch(Exception ignored) { }
        }
        TextView fallback=text(categoryIconLabel(icon),Math.max(18,Math.min(26,size/2)),
                Color.BLACK,true);
        fallback.setGravity(Gravity.CENTER);
        fallback.setBackground(rounded(backgroundColor,12));
        return fallback;
    }

    private void handleRecurringActivationSwitch(BudgetDb.RecurringRule rule,Switch control,
            boolean checked) {
        if(!checked) {
            try {
                db.toggleRecurring(rule.id,false);
                toast("ההוראה הושהתה");
            } catch(Exception error) {
                toast(error.getMessage()==null?"לא ניתן לשנות את מצב ההוראה":error.getMessage());
            }
            render();
            return;
        }
        try {
            BudgetDb.RecurringActivationPreview preview=db.previewRecurringActivation(rule.id);
            if(preview.overdueOccurrences<=0) {
                BudgetDb.RecurringActivationResult result=db.reactivateRecurring(rule.id,true);
                toast(result.ended?"ההוראה הסתיימה לפי תאריך הסיום":"ההוראה הופעלה");
                processRecurringInBackground();
                render();
                return;
            }
            // Keep the switch visually paused until the user explicitly chooses how
            // to handle the missed dates. Cancel leaves the database untouched.
            control.setOnCheckedChangeListener(null);
            control.setChecked(false);
            control.setOnCheckedChangeListener((button,value)->
                    handleRecurringActivationSwitch(rule,control,value));
            StringBuilder message=new StringBuilder();
            message.append("נמצאו ").append(preview.overdueOccurrences)
                    .append(" מועדי חיוב שהגיעו או עברו.\n")
                    .append("חיובים חסרים ללא תנועה תואמת: ").append(preview.missingOccurrences).append(".\n")
                    .append("מועדים עם התאמה משמעותית: ").append(preview.manualReviewDueCount)
                    .append(" (ממתינים להחלטה ולא יחויבו פעמיים).\n")
                    .append("מועדים שכבר רשומים בהוראה: ")
                    .append(preview.alreadyRecordedOccurrences).append('.');
            if(!preview.manualMatches.isEmpty()) {
                message.append("\n\nתנועות ידניות שנמצאו:");
                int shown=Math.min(6,preview.manualMatches.size());
                for(int i=0;i<shown;i++) {
                    BudgetDb.ManualOccurrenceMatch match=preview.manualMatches.get(i);
                    message.append("\n").append(DateFormats.display(match.date)).append(" · ")
                            .append(String.format(Locale.US,"%.2f ₪",match.amount/100.0))
                            .append(" · ").append(match.note==null||match.note.trim().isEmpty()
                                    ?"ללא תיאור":match.note.trim())
                            .append(" · מועד הוראה ").append(DateFormats.display(match.matchedDue));
                }
                if(preview.manualMatches.size()>shown)
                    message.append("\nועוד ").append(preview.manualMatches.size()-shown).append(" תנועות.");
            }
            if(preview.missingOccurrences>0)
                message.append("\nסך החיובים החסרים (אם יירשמו): ")
                        .append(money(preview.missingTotalAmount)).append('.');
            if(preview.manualReviewDueCount>0)
                message.append("\nמועדים עם התאמה משמעותית יישארו לבדיקה נפרדת ולא ייכללו בחיובים האוטומטיים.");
            message.append("\n\nבחר כיצד להמשיך.");
            showTrackedAlert(new AlertDialog.Builder(this)
                    .setTitle("הוראה מושהית — מועדים שהוחמצו")
                    .setMessage(message.toString())
                    .setNegativeButton("ביטול",null)
                    .setNeutralButton("דלג על כל המועדים", (dialog,which)->
                            completeRecurringReactivation(rule,false))
                    .setPositiveButton("רשום רק חיובים חסרים", (dialog,which)->
                            completeRecurringReactivation(rule,true))
                    .create());
        } catch(Exception error) {
            control.setOnCheckedChangeListener(null);
            control.setChecked(false);
            control.setOnCheckedChangeListener((button,value)->
                    handleRecurringActivationSwitch(rule,control,value));
            toast(error.getMessage()==null?"לא ניתן להפעיל את ההוראה":error.getMessage());
        }
    }

    private void completeRecurringReactivation(BudgetDb.RecurringRule rule,boolean registerMissing) {
        try {
            BudgetDb.RecurringActivationResult result=db.reactivateRecurring(rule.id,registerMissing);
            String message=result.ended?"ההוראה הסתיימה. ":"ההוראה הופעלה. ";
            if(registerMissing) {
                message+="נרשמו "+result.createdOccurrences+" חיובים חסרים.";
            } else {
                message+="דולגו "+result.skippedOccurrences+" מועדים שהוחמצו.";
            }
            if(result.manualMatches>0)
                message+=" נמצאו "+result.manualMatches+
                        " מועדים עם תנועות ידניות דומות; לא נוצר עבורם חיוב נוסף.";
            toast(message);
            processRecurringInBackground();
        } catch(Exception error) {
            toast(error.getMessage()==null?"לא ניתן להפעיל את ההוראה":error.getMessage());
        }
        render();
    }

    private void chooseRecurringType() {
        showTrackedAlert(new AlertDialog.Builder(this).setTitle("סוג ההוראה")
                .setItems(new String[]{"הוצאה קבועה","הכנסה קבועה"},(d,w)->showRecurringDialog(w==1?"INCOME":"EXPENSE"))
                .create());
    }

    private void showRecurringDialog(String type) {
        showRecurringDialog(type,null);
    }

    private void showRecurringDialog(String type,BudgetDb.RecurringRule existing) {
        if(existing!=null&&db.hasPendingRecurringReviews(existing.id)) {
            toast("יש מועדי חיוב שממתינים להחלטה. יש לפתור אותם לפני שינוי ההוראה.");
            showPendingRecurringReviewDialog();
            return;
        }
        List<BudgetDb.Category> cats=db.categories(type);
        if(existing!=null) {
            boolean found=false;
            for(BudgetDb.Category category:cats)if(category.id==existing.categoryId){found=true;break;}
            if(!found)cats.add(new BudgetDb.Category(existing.categoryId,existing.categoryName,
                    existing.categoryIcon,type,0,0,0));
        }
        if(cats.isEmpty()){toast("אין קטגוריות מתאימות");return;}
        LinearLayout form=formBox();
        EditText amount=edit("סכום בשקלים",InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        Spinner cat=spinner(cats.toArray(new BudgetDb.Category[0]));
        EditText note=edit("תיאור",InputType.TYPE_CLASS_TEXT);
        Spinner payment=paymentSpinner(existing==null?null:existing.payment,3);
        Spinner freq=spinner(frequencyLabels);
        EditText next=edit("תאריך החיוב הבא DD/MM/YY או DD/MM",InputType.TYPE_CLASS_TEXT);
        next.setText(DateFormats.display(LocalDate.now().toString()));next.setTextDirection(View.TEXT_DIRECTION_LTR);
        form.addView(fieldLabel("סכום"));form.addView(amount);
        form.addView(fieldLabel("קטגוריה"));form.addView(cat);
        form.addView(fieldLabel("תיאור"));form.addView(note);
        form.addView(fieldLabel("אמצעי תשלום"));form.addView(payment);
        form.addView(fieldLabel("תדירות"));form.addView(freq);
        form.addView(fieldLabel(existing==null?"תאריך חיוב ראשון":"תאריך החיוב הבא"));form.addView(next);
        TextView nextDuePreview=text("",11,Color.rgb(45,92,158),false);
        nextDuePreview.setVisibility(existing==null?View.GONE:View.VISIBLE);
        if(existing!=null)form.addView(nextDuePreview,params(-1,-2,0,3,0,4));
        RecurrenceEndControls endControls=addRecurringEndControls(form,next,existing,freq);
        boolean[] endBeforeNextConfirmed={false};
        boolean[] nextDuePreviewConfirmed={false};
        int[] retroactiveRecurringChoice={0};
        if(existing==null) {
            amount.addTextChangedListener(new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence s,int start,int count,int after){}
                public void onTextChanged(CharSequence s,int start,int before,int count){retroactiveRecurringChoice[0]=0;}
                public void afterTextChanged(android.text.Editable s){}
            });
            next.addTextChangedListener(new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence s,int start,int count,int after){}
                public void onTextChanged(CharSequence s,int start,int before,int count){retroactiveRecurringChoice[0]=0;}
                public void afterTextChanged(android.text.Editable s){}
            });
            endControls.frequencyChanged=()->retroactiveRecurringChoice[0]=0;
            endControls.modeChanged=()->retroactiveRecurringChoice[0]=0;
            endControls.endDate.addTextChangedListener(new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence s,int start,int count,int after){}
                public void onTextChanged(CharSequence s,int start,int before,int count){retroactiveRecurringChoice[0]=0;}
                public void afterTextChanged(android.text.Editable s){}
            });
        }
        if(existing!=null){
            amount.setText(formatInput(existing.amount));
            note.setText(existing.note==null?"":existing.note);

            next.setText(DateFormats.display(existing.nextDue));
            for(int i=0;i<cats.size();i++)if(cats.get(i).id==existing.categoryId){cat.setSelection(i);break;}
            for(int i=0;i<frequencyCodes.length;i++)if(frequencyCodes[i].equals(existing.frequency)){freq.setSelection(i);break;}
            if("DURATION".equals(existing.endMode)&&existing.durationMonths>0) {
                endControls.mode.setSelection(2);
                endControls.months.setText(String.valueOf(existing.durationMonths));
            } else if(existing.endDate!=null&&!existing.endDate.trim().isEmpty()) {
                endControls.mode.setSelection(1);
                endControls.endDate.setText(DateFormats.display(existing.endDate));
            } else {
                endControls.mode.setSelection(0);
            }
        }
        Runnable refreshNextDuePreview=()->{
            if(existing==null)return;
            String selectedFrequency=frequencyCodes[freq.getSelectedItemPosition()];
            String enteredDate=DateFormats.toIsoForward(
                    next.getText().toString().trim(),LocalDate.now());
            if(enteredDate==null||
                    (selectedFrequency.equals(existing.frequency)&&enteredDate.equals(existing.nextDue))) {
                nextDuePreview.setVisibility(View.GONE);
                return;
            }
            try {
                String savedDate=db.previewRecurringNextDue(existing.id,selectedFrequency,enteredDate);
                String message=savedDate.equals(enteredDate)
                        ?"מועד החיוב הבא שיישמר: "+displayEndDate(savedDate)+"."
                        :"שים לב: לפי לוח ההוראה והחיובים שכבר קיימים, מועד החיוב הבא שיישמר הוא "+
                                displayEndDate(savedDate)+" ולא "+displayEndDate(enteredDate)+
                                ". בדוק ואשר לפני השמירה.";
                nextDuePreview.setText(message);
                nextDuePreview.setTextColor(savedDate.equals(enteredDate)
                        ?Color.rgb(45,92,158):Color.rgb(158,91,24));
                nextDuePreview.setVisibility(View.VISIBLE);
            } catch(Exception error) {
                nextDuePreview.setText("לא ניתן לחשב כעת את מועד החיוב הבא. בדוק את ההוראה לפני השמירה.");
                nextDuePreview.setTextColor(Color.rgb(176,64,64));
                nextDuePreview.setVisibility(View.VISIBLE);
            }
        };
        if(existing!=null) {
            next.addTextChangedListener(new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence s,int start,int count,int after){}
                public void onTextChanged(CharSequence s,int start,int before,int count){
                    nextDuePreviewConfirmed[0]=false;
                    refreshNextDuePreview.run();
                }
                public void afterTextChanged(android.text.Editable s){}
            });
            if(endControls!=null)endControls.frequencyChanged=()->{
                nextDuePreviewConfirmed[0]=false;
                refreshNextDuePreview.run();
            };
            refreshNextDuePreview.run();
        }
        if(endControls!=null)endControls.endDate.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){
                endBeforeNextConfirmed[0]=false;
            }
            public void afterTextChanged(android.text.Editable s){}
        });
        refreshDurationPreview(endControls,next,existing,freq);
        showFormDialog(existing==null?"הוספת הוראה מחזורית":"עריכת הוראה מחזורית",
                form,existing==null?"שמירה":"שמירת שינויים",()->{
            long value=parseMoney(amount.getText().toString());
            String n=DateFormats.toIsoForward(next.getText().toString().trim(),LocalDate.now());
            if(value<=0){amount.setError("הזן סכום תקין");return false;}
            if(n==null){next.setError("הזן תאריך תקין בפורמט DD/MM או DD/MM/YY");return false;}
            if(rejectDateBeforeDataStart(n,existing==null?null:existing.nextDue,next))return false;
            String frequency=frequencyCodes[freq.getSelectedItemPosition()];
            if(existing!=null&&(!frequency.equals(existing.frequency)||!n.equals(existing.nextDue))) {
                String savedDatePreview=db.previewRecurringNextDue(existing.id,frequency,n);
                if(!savedDatePreview.equals(n)&&!nextDuePreviewConfirmed[0]) {
                    showTrackedAlert(new AlertDialog.Builder(this)
                            .setTitle("אישור מועד החיוב הבא")
                            .setMessage("לפי לוח ההוראה והחיובים שכבר נרשמו, מועד החיוב הבא שיישמר הוא "+
                                    displayEndDate(savedDatePreview)+" ולא "+
                                    displayEndDate(n)+". האם לשמור לפי המועד המחושב?")
                            .setNegativeButton("חזרה לעריכה",null)
                            .setPositiveButton("אישור המועד",(dialog,which)->{
                                nextDuePreviewConfirmed[0]=true;
                                toast("המועד המחושב אושר. לחץ שוב על שמירת שינויים.");
                            }).create());
                    return false;
                }
            }
            String endDate=resolveRecurringEndDate(endControls,n,LocalDate.parse(n),existing!=null);
            if(endDate==null)return false;
            boolean recurringScheduleChanged=existing==null||
                    !n.equals(existing.nextDue)||
                    !frequencyCodes[freq.getSelectedItemPosition()].equals(existing.frequency)||
                    !endDate.equals(existing.endDate==null?"":existing.endDate);
            if(endDate!=null&&!endDate.trim().isEmpty()&&recurringScheduleChanged&&
                    LocalDate.parse(endDate).isBefore(LocalDate.parse(n))&&
                    !endBeforeNextConfirmed[0]) {
                showTrackedAlert(new AlertDialog.Builder(this)
                        .setTitle("אישור סיום ההוראה")
                        .setMessage("תאריך הסיום "+DateFormats.display(endDate)+
                                " קודם למועד החיוב הבא "+DateFormats.display(n)+
                                ". ההוראה תסתיים ולא ייווצרו ממנה חיובים נוספים. האם זה מכוון?")
                        .setNegativeButton("חזרה לעריכה",null)
                        .setPositiveButton("כן, לסיים את ההוראה",(dialog,which)->{
                            endBeforeNextConfirmed[0]=true;
                            toast("תאריך הסיום אושר. לחץ שוב על שמירת שינויים.");
                        }).create());
                return false;
            }
            BudgetDb.Category selected=(BudgetDb.Category)cat.getSelectedItem();
            if(selected==null){toast("בחר קטגוריה");return false;}
            String description=note.getText().toString().trim();
            String paymentMethod=selectedPayment(payment,existing==null?null:existing.payment);
            String endMode=recurringEndMode(endControls);
            int durationMonths=recurringDurationMonths(endControls);
            if(existing==null&&retroactiveRecurringChoice[0]==0) {
                try {
                    List<LocalDate> missed=previewPastDueRecurringDates(
                            LocalDate.parse(n),frequency,endDate,false);
                    if(!missed.isEmpty()) {
                        promptPastDueRecurringChoice(missed,value,false,retroactiveRecurringChoice);
                        return false;
                    }
                } catch(Exception error) {
                    toast(error.getMessage()==null?"לא ניתן לחשב את מועדי החיוב שהוחמצו":error.getMessage());
                    return false;
                }
            }
            String savedNextDue=n;
            if(existing==null)db.addRecurring(type,value,selected,description,paymentMethod,
                    frequency,n,endDate,endMode,durationMonths,retroactiveRecurringChoice[0]==2);
            else {
                db.updateRecurring(existing.id,type,value,selected,description,paymentMethod,
                        frequency,n,endDate,endMode,durationMonths);
                BudgetDb.RecurringRule savedRule=db.recurringRule(existing.id);
                if(savedRule!=null)savedNextDue=savedRule.nextDue;
            }
            processRecurringInBackground();
            toast(existing==null
                    ?"ההוראה נשמרה. מועד החיוב הראשון: "+displayEndDate(savedNextDue)
                    :"ההוראה נשמרה. מועד החיוב הבא שנשמר: "+displayEndDate(savedNextDue)+
                            ". שינויים ידניים בתנועות עתידיות נשמרו.");
            render();return true;
        });
    }

    private boolean rejectDateBeforeDataStart(String isoDate,String unchangedDate,EditText field) {
        String first=db.getSetting("data_start_date","");
        if(first==null||first.trim().isEmpty()) {
            db.dataStartDate();
            first=db.getSetting("data_start_date","");
        } else {
            // Normalize an already-saved future baseline before validating the form.
            first=db.dataStartDate();
        }
        if(first!=null&&!first.trim().isEmpty()&&isoDate.compareTo(first)<0&&
                (unchangedDate==null||!isoDate.equals(unchangedDate))) {
            field.setError("התאריך קודם לתחילת הנתונים.");
            showTrackedAlert(new AlertDialog.Builder(this)
                    .setTitle("התאריך קודם לתחילת הנתונים")
                    .setMessage("תחילת הנתונים הנוכחית היא "+DateFormats.display(first)+
                            ". כדי לרשום תנועה מתאריך "+DateFormats.display(isoDate)+
                            " צריך להקדים את תחילת הנתונים. הפעולה תשפיע גם על טווחי היתרות והסטטיסטיקה.")
                    .setNegativeButton("ביטול",null)
                    .setPositiveButton("הקדמת תחילת הנתונים",(dialog,which)->{
                        try {
                            db.setDataStartDate(isoDate);
                            toast("תחילת הנתונים הוקדמה. לחץ שוב על שמירה כדי לרשום את התנועה.");
                        } catch(Exception error) {
                            toast(error.getMessage()==null?"לא ניתן לשנות את תחילת הנתונים":error.getMessage());
                        }
                    }).create());
            return true;
        }
        return false;
    }

    private int budgetCycleStartDay() {
        long value=settingLong("budget_cycle_start_day");
        return value<1||value>31?1:(int)value;
    }

    private String displayEndDate(String isoDate) {
        if (isoDate == null || isoDate.trim().isEmpty()) return "ללא תאריך סיום";
        try {
            return DateFormats.display(isoDate);
        } catch (DateTimeParseException e) {
            return isoDate;
        }
    }

    private String frequencyHeb(String code) {
        for(int i=0;i<frequencyCodes.length;i++)if(frequencyCodes[i].equals(code))return frequencyLabels[i];
        return "חודשי";
    }

    private void backupIntent() {
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/json");i.putExtra(Intent.EXTRA_TITLE,"nihul-taktziv-backup-"+LocalDate.now()+".json");startActivityForResult(i,REQ_BACKUP);
    }
    private void csvIntent() {
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("text/csv");i.putExtra(Intent.EXTRA_TITLE,"nihul-taktziv-transactions-"+LocalDate.now()+".csv");startActivityForResult(i,REQ_CSV);
    }
    private void excelIntent() {
        pendingExcelMonthRange=statisticsDateRange(StatisticsPeriods.MONTH);
        pendingExcelYearRange=statisticsDateRange(StatisticsPeriods.YEAR);
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        i.putExtra(Intent.EXTRA_TITLE,"דוח-ניהול-תקציב-חודשי-ושנתי-"+LocalDate.now()+".xlsx");
        startActivityForResult(i,REQ_EXCEL);
    }

    private ExcelReportWriter.ReportData buildExcelReportData(String period,LocalDate[] range) {
        String start=range[0].toString(),end=range[1].toString();
        long income=db.sumIncludingRecurringForecast("INCOME",start,end);
        long expense=db.sumIncludingRecurringForecast("EXPENSE",start,end);
        long actualIncome=db.sum("INCOME",start,end);
        long actualExpense=db.sum("EXPENSE",start,end);
        List<BudgetDb.CategoryTotal> expenses=db.categoryTotalsIncludingRecurringForecast(start,end,"EXPENSE");
        List<BudgetDb.CategoryTotal> incomes=db.categoryTotalsIncludingRecurringForecast(start,end,"INCOME");
        List<BudgetDb.TransactionRecord> transactions=db.transactions("","ALL",start,end);
        return new ExcelReportWriter.ReportData(period,start,end,income,expense,
                actualIncome,actualExpense,expenses,incomes,transactions);
    }

    private void restoreIntent() {
        showTrackedAlert(new AlertDialog.Builder(this).setTitle("שחזור גיבוי")
                .setMessage("השחזור יחליף את כל הנתונים הקיימים באפליקציה בנתונים מהקובץ. מומלץ ליצור גיבוי לפני ההמשך.\n\nחשוב: גיבוי שנוצר בגרסה 2.8.33 ומעלה משתמש בפורמט חדש שאינו נתמך בגרסאות קודמות. יש לעדכן את המכשיר לגרסה 2.8.33 ומעלה לפני שחזור גיבוי חדש. גיבויים מגרסאות קודמות נתמכים בגרסה זו.")
                .setNegativeButton("ביטול",null)
                .setPositiveButton("בחירת קובץ",(d,w)->{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/json");startActivityForResult(i,REQ_RESTORE);})
                .create());
    }

    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data) {
        super.onActivityResult(requestCode,resultCode,data);
        if(resultCode!=RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();
        int persistableFlags=data.getFlags()&
                (Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        if((data.getFlags()&Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)!=0) {
            try { getContentResolver().takePersistableUriPermission(uri,persistableFlags); }
            catch(SecurityException ignored) { /* The temporary picker grant remains valid for this Activity. */ }
        }
        boolean mustUnlock=pinSecurity!=null&&pinSecurity.isEnabled()&&
                (locked||(lockOnResume&&pinSecurity.shouldLockNow(android.os.SystemClock.elapsedRealtime())));
        if(mustUnlock) {
            pendingFileUri=uri;
            pendingFileRequestCode=requestCode;
            pendingFileGrantFlags=data.getFlags();
            lockOnResume=false;
            if(!locked)showPinLockScreen();
            toast("האפליקציה ננעלה. לאחר פתיחת הנעילה הפעולה תמשיך עם הקובץ שכבר נבחר.");
            return;
        }
        processSelectedFile(requestCode,uri);
    }

    private void completePendingFileOperation() {
        if(pendingFileUri==null||pendingFileRequestCode<0)return;
        Uri uri=pendingFileUri;
        int requestCode=pendingFileRequestCode;
        pendingFileUri=null;
        pendingFileRequestCode=-1;
        pendingFileGrantFlags=0;
        processSelectedFile(requestCode,uri);
    }

    private <T> void runFileIoOperation(String progressMessage,String memoryFailureMessage,
            FileIoTask<T> task,FileIoCompletion<T> completion) {
        if(fileIoRunning) {
            toast("כבר מתבצעת פעולת קובץ. המתן לסיומה.");
            return;
        }
        fileIoRunning=true;
        LinearLayout progressContent=new LinearLayout(this);
        progressContent.setOrientation(LinearLayout.HORIZONTAL);
        progressContent.setGravity(Gravity.CENTER_VERTICAL);
        progressContent.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        progressContent.setPadding(dp(18),dp(12),dp(18),dp(12));
        ProgressBar progress=new ProgressBar(this);
        progress.setIndeterminate(true);
        progressContent.addView(progress,new LinearLayout.LayoutParams(dp(34),dp(34)));
        TextView label=text(progressMessage,13,Color.rgb(45,92,158),false);
        LinearLayout.LayoutParams labelParams=new LinearLayout.LayoutParams(0,-2,1);
        labelParams.setMargins(dp(14),0,0,0);
        progressContent.addView(label,labelParams);
        AlertDialog progressDialog=new AlertDialog.Builder(this)
                .setTitle("מבצע פעולה")
                .setView(progressContent)
                .setCancelable(false)
                .create();
        fileIoProgressDialog=progressDialog;
        showTrackedAlert(progressDialog);

        Thread worker=new Thread(()->{
            T result=null;
            Exception failure=null;
            try {
                result=task.run();
            } catch(OutOfMemoryError memoryFailure) {
                System.gc();
                failure=new IllegalStateException(memoryFailureMessage,memoryFailure);
            } catch(Exception error) {
                failure=error;
            }
            final T completedResult=result;
            final Exception completedFailure=failure;
            runOnUiThread(()->{
                fileIoRunning=false;
                if(fileIoProgressDialog==progressDialog)fileIoProgressDialog=null;
                try { progressDialog.dismiss(); } catch(RuntimeException ignored) { }
                if(isFinishing()||isDestroyed())return;
                if(completedFailure!=null) {
                    String errorText=completedFailure.getMessage();
                    if(errorText==null||errorText.trim().isEmpty())
                        errorText="אירעה שגיאה במהלך פעולת הקובץ.";
                    if(locked||lockOnResume)pendingFileOperationError=errorText;
                    else showFileOperationError(errorText);
                } else if(completion!=null) {
                    completion.complete(completedResult);
                }
            });
        },"budget-file-operation");
        worker.start();
    }

    private void deleteIncompleteBackupDocument(Uri uri) {
        if(uri==null)return;
        boolean deleted=false;
        try {
            deleted=android.provider.DocumentsContract.deleteDocument(getContentResolver(),uri);
        } catch(Exception ignored) { }
        if(!deleted) {
            try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")) {
                if(out!=null)out.flush();
            } catch(Exception ignored) { }
        }
    }

    private void showFileOperationError(String message) {
        showTrackedAlert(new AlertDialog.Builder(this).setTitle("לא ניתן להשלים את הפעולה")
                .setMessage(message)
                .setPositiveButton("אישור",null).create());
    }

    private static class RestorePreviewData {
        final String json;
        final String summary;
        final String sourceName;
        final String displayLabel;
        RestorePreviewData(String json,String summary) {
            this(json,summary,"","");
        }
        RestorePreviewData(String json,String summary,String sourceName,String displayLabel) {
            this.json=json;
            this.summary=summary;
            this.sourceName=sourceName==null?"":sourceName;
            this.displayLabel=displayLabel==null?"":displayLabel;
        }
    }

    private static class BackupWriteResult {
        final String summary;
        BackupWriteResult(String summary) { this.summary=summary; }
    }

    private void processSelectedFile(int requestCode,Uri uri) {
        if(requestCode==REQ_CATEGORY_ICON) {
            try {
                String customIcon=importCategoryIcon(uri);
                if(pendingCategoryIcon!=null&&pendingCategoryIconPreview!=null) {
                    pendingCategoryIcon[0]=customIcon;
                    updateCategoryIconPreview(pendingCategoryIconPreview,customIcon);
                    toast("האייקון יובא והומר ל־PNG");
                } else {
                    pendingImportedCategoryIcon=customIcon;
                    toast("האייקון יובא. פתח עריכת קטגוריה כדי לשמור אותו.");
                }
            } catch(Exception error) {
                showFileOperationError(error.getMessage()==null?"לא ניתן לייבא את האייקון.":error.getMessage());
            }
            return;
        }

        if(requestCode==REQ_BACKUP) {
            runFileIoOperation("יוצר ובודק גיבוי מלא...",
                    "אין די זיכרון ליצירת הגיבוי. סגור יישומים אחרים ונסה שוב.",()->{
                try {
                    String backupJson=db.exportJson();
                    db.previewBackup(backupJson);
                    try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")) {
                        if(out==null)throw new IllegalStateException("לא ניתן לפתוח את קובץ הגיבוי לכתיבה");
                        out.write(backupJson.getBytes(StandardCharsets.UTF_8));
                        out.flush();
                    }
                    String savedJson;
                    try(InputStream in=getContentResolver().openInputStream(uri)) {
                        if(in==null)throw new IllegalStateException("לא ניתן לקרוא חזרה את קובץ הגיבוי שנשמר");
                        savedJson=BackupJsonReader.readUtf8(in);
                    }
                    if(!backupJson.equals(savedJson))
                        throw new IllegalStateException("הקובץ שנשמר אינו זהה לגיבוי המקורי. הקובץ יוסר ולא יוצג כגיבוי תקין.");
                    String verifiedSummary=db.previewBackup(savedJson);
                    return new BackupWriteResult(verifiedSummary);
                } catch(OutOfMemoryError memoryFailure) {
                    deleteIncompleteBackupDocument(uri);
                    throw memoryFailure;
                } catch(Exception error) {
                    deleteIncompleteBackupDocument(uri);
                    throw error;
                }
            },result->{
                if(!locked&&!lockOnResume)
                    toast("הגיבוי נוצר ואומת בהצלחה: "+result.summary.replace("\n"," · "));
            });
            return;
        }

        if(requestCode==REQ_CSV) {
            runFileIoOperation("מייצא את התנועות לקובץ CSV...",
                    "אין די זיכרון לייצוא התנועות לקובץ CSV. סגור יישומים אחרים ונסה שוב.",()->{
                String csv=db.exportCsv();
                try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")) {
                    if(out==null)throw new IllegalStateException("לא ניתן לפתוח את קובץ CSV לכתיבה");
                    out.write(csv.getBytes(StandardCharsets.UTF_8));
                    out.flush();
                }
                return Boolean.TRUE;
            },ignored->{
                if(!locked&&!lockOnResume)toast("קובץ CSV נשמר");
            });
            return;
        }

        if(requestCode==REQ_EXCEL) {
            final LocalDate[] monthRange=pendingExcelMonthRange==null?null:
                    new LocalDate[]{pendingExcelMonthRange[0],pendingExcelMonthRange[1]};
            final LocalDate[] yearRange=pendingExcelYearRange==null?null:
                    new LocalDate[]{pendingExcelYearRange[0],pendingExcelYearRange[1]};
            runFileIoOperation("מכין את דוחות החודש והשנה...",
                    "אין די זיכרון להכנת דוחות Excel. סגור יישומים אחרים ונסה שוב.",()->{
                if(monthRange==null||yearRange==null)
                    throw new IllegalStateException("לא ניתן להכין את דוחות החודש והשנה");
                ExcelReportWriter.ReportData monthly=buildExcelReportData("חודשי",monthRange);
                ExcelReportWriter.ReportData yearly=buildExcelReportData("שנתי",yearRange);
                try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")) {
                    if(out==null)throw new IllegalStateException("לא ניתן לפתוח את קובץ היעד");
                    ExcelReportWriter.write(out,monthly,yearly);
                    out.flush();
                }
                return Boolean.TRUE;
            },ignored->{
                pendingExcelMonthRange=null;
                pendingExcelYearRange=null;
                if(!locked&&!lockOnResume)toast("דוח Excel חודשי ושנתי נשמר בהצלחה");
            });
            return;
        }

        if(requestCode==REQ_RESTORE) {
            runFileIoOperation("קורא ובודק את קובץ הגיבוי...",
                    "אין די זיכרון לקריאה ולבדיקה של קובץ הגיבוי. השחזור טרם התחיל; סגור יישומים אחרים ונסה שוב.",()->{
                String backupJson;
                try(InputStream in=getContentResolver().openInputStream(uri)) {
                    if(in==null)throw new IllegalStateException("לא ניתן לפתוח את קובץ הגיבוי לקריאה");
                    backupJson=BackupJsonReader.readUtf8(in);
                }
                String summary=db.previewBackup(backupJson);
                return new RestorePreviewData(backupJson,summary);
            },preview->{
                if(locked||lockOnResume) {
                    pendingFileUri=uri;
                    pendingFileRequestCode=requestCode;
                    pendingFileGrantFlags=Intent.FLAG_GRANT_READ_URI_PERMISSION;
                    return;
                }
                showRestorePreview(preview);
            });
        }
    }

    private void showRestorePreview(RestorePreviewData preview) {
        String source=preview.sourceName.isEmpty()?"":"\nעותק בטיחות שנבחר: "+preview.sourceName;
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("בדיקת הגיבוי לפני שחזור")
                .setMessage("הקובץ עבר בדיקת תקינות:\n"+preview.summary+source+
                        "\n\nהשחזור יחליף את הנתונים הקיימים. לפני השחזור יישמר עותק בטיחות פנימי.")
                .setNegativeButton("ביטול",null)
                .setPositiveButton("שחזור",(d,w)->restoreBackupInBackground(preview.json))
                .create();
        showTrackedAlert(dialog);
    }

    private void pruneRestoreSafetyBackups() {
        List<String> backups=new ArrayList<>();
        for(String name:fileList())if(name.startsWith("before-restore-")&&name.endsWith(".json"))backups.add(name);
        java.util.Collections.sort(backups);
        while(backups.size()>3)deleteFile(backups.remove(0));
    }

    private void restoreLatestSafetyBackup() {
        runFileIoOperation("בודק את עותקי הבטיחות...",
                    "אין די זיכרון לבדיקה של עותקי הבטיחות. לא בוצע שחזור; סגור יישומים אחרים ונסה שוב.",()->{
            List<String> backups=new ArrayList<>();
            for(String name:fileList())
                if(name.startsWith("before-restore-")&&name.endsWith(".json"))backups.add(name);
            java.util.Collections.sort(backups,java.util.Collections.reverseOrder());
            if(backups.isEmpty())throw new IllegalStateException("לא נמצא עותק בטיחות פנימי לשחזור.");
            List<RestorePreviewData> validCopies=new ArrayList<>();
            int invalidCopies=0;
            for(String candidate:backups) {
                try(InputStream in=openFileInput(candidate)) {
                    String json=BackupJsonReader.readUtf8(in);
                    String summary=db.previewBackup(json);
                    int transactionCount=new org.json.JSONObject(json)
                            .getJSONArray("transactions").length();
                    String timestampText=candidate.substring("before-restore-".length(),
                            candidate.length()-".json".length());
                    long timestamp=Long.parseLong(timestampText);
                    String dateText=new java.text.SimpleDateFormat("dd/MM/yy HH:mm",
                            Locale.getDefault()).format(new java.util.Date(timestamp));
                    String label=dateText+" · "+transactionCount+" תנועות";
                    validCopies.add(new RestorePreviewData(json,summary,candidate,label));
                } catch(Exception invalidCopy) {
                    invalidCopies++;
                }
            }
            if(validCopies.isEmpty())
                throw new IllegalStateException("לא נמצא עותק בטיחות תקין מבין העותקים השמורים.");
            return new Object[]{validCopies,invalidCopies};
        },result->{
            @SuppressWarnings("unchecked")
            List<RestorePreviewData> copies=(List<RestorePreviewData>)result[0];
            int invalidCount=(Integer)result[1];
            String[] labels=new String[copies.size()];
            for(int i=0;i<copies.size();i++)labels[i]=copies.get(i).displayLabel;
            AlertDialog.Builder chooser=new AlertDialog.Builder(this)
                    .setTitle("בחר עותק בטיחות לשחזור")
                    .setItems(labels,(dialog,which)->showRestorePreview(copies.get(which)))
                    .setNegativeButton("ביטול",null);
            if(invalidCount>0)
                chooser.setMessage("נמצאו "+copies.size()+" עותקים תקינים ו-"+invalidCount+
                        " עותקים פגומים שלא יוצגו לבחירה.");
            showTrackedAlert(chooser.create());
        });
    }

    private void restoreBackupInBackground(String backupJson) {
        runFileIoOperation("שומר עותק בטיחות ומשחזר את הנתונים...",
                    "אין די זיכרון להשלמת השחזור. בדוק את הנתונים באפליקציה לפני ניסיון נוסף; אם יש ספק, שחזר את עותק הבטיחות.",()->{
            String safetyBackup=db.exportJson();
            db.previewBackup(safetyBackup);
            String safetyName="before-restore-"+System.currentTimeMillis()+".json";
            String temporaryName=safetyName+".tmp";
            try(OutputStream out=openFileOutput(temporaryName,MODE_PRIVATE)) {
                out.write(safetyBackup.getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
            java.io.File temporaryFile=new java.io.File(getFilesDir(),temporaryName);
            java.io.File safetyFile=new java.io.File(getFilesDir(),safetyName);
            if(!temporaryFile.renameTo(safetyFile)) {
                temporaryFile.delete();
                throw new IllegalStateException("לא ניתן לשמור את עותק הבטיחות לפני השחזור.");
            }
            pruneRestoreSafetyBackups();
            db.importJson(backupJson);
            return Boolean.TRUE;
        },ignored->{
            if(locked||lockOnResume) {
                pendingRenderAfterFileRestore=true;
            } else {
                toast("הגיבוי שוחזר בהצלחה ונשמר עותק בטיחות פנימי");
                render();
            }
            processRecurringInBackground();
        });
    }

    private LinearLayout card() {
        LinearLayout c=new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        int pad=screenWidthDp()<360?12:15;
        c.setPadding(dp(pad),dp(pad),dp(pad),dp(pad));
        c.setBackground(rounded(Color.rgb(255,255,255),19));
        c.setElevation(dp(2));
        return c;
    }
    private GradientDrawable rounded(int color,int radius) {
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));d.setStroke(dp(1),Color.rgb(230,236,245));return d;
    }
    private LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);l.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);return l;}
    private LinearLayout formBox(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);l.setPadding(dp(16),dp(10),dp(16),dp(8));l.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);return l;}
    private TextView text(String s,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);t.setGravity(Gravity.CENTER_VERTICAL);t.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);return t;}
    private void addText(LinearLayout p,String s,int size,int color,boolean bold,int top,int bottom){TextView t=text(s,size,color,bold);p.addView(t,params(-1,-2,0,top,0,bottom));}
    private TextView fieldLabel(String s){TextView t=text(s,12,Color.rgb(45,92,158),true);t.setPadding(0,dp(9),0,dp(4));return t;}
    private EditText edit(String hint,int inputType){
        EditText e=new EditText(this);
        e.setSingleLine(true);
        e.setTextSize(15);
        e.setMinHeight(dp(48));
        e.setHint(hint);
        e.setInputType(inputType);
        e.setPadding(dp(12),dp(4),dp(12),dp(4));
        e.setTextColor(Color.rgb(18,45,86));
        e.setHintTextColor(Color.rgb(103,122,148));
        e.setBackground(rounded(Color.rgb(248,250,253),13));
        e.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        return e;
    }
    private Spinner spinner(String[] values){Spinner s=new Spinner(this);ArrayAdapter<String>a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,values);a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);s.setAdapter(a);return s;}
    private Spinner spinner(Object[] values){Spinner s=new Spinner(this);ArrayAdapter<Object>a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,values);a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);s.setAdapter(a);return s;}

    private Spinner paymentSpinner(String savedPayment,int defaultSelection) {
        List<String> options=new ArrayList<>();
        for(String option:paymentOptions)options.add(option);
        String marker="לא צוין (ערך קודם נשמר)";
        if(savedPayment!=null&&savedPayment.trim().isEmpty()) {
            options.add(marker);
        } else if(savedPayment!=null&&!options.contains(savedPayment)) {
            // Preserve older/custom payment labels instead of silently replacing them.
            options.add(savedPayment);
        }
        Spinner result=spinner(options.toArray(new String[0]));
        if(savedPayment==null) {
            result.setSelection(Math.max(0,Math.min(defaultSelection,options.size()-1)));
        } else if(savedPayment.trim().isEmpty()) {
            result.setSelection(options.size()-1);
        } else {
            result.setSelection(options.indexOf(savedPayment));
        }
        return result;
    }

    private String selectedPayment(Spinner spinner,String savedPayment) {
        Object selected=spinner.getSelectedItem();
        if(selected==null)return savedPayment;
        String value=String.valueOf(selected);
        if("לא צוין (ערך קודם נשמר)".equals(value))return savedPayment;
        return value;
    }
    private View actionButton(String label,int color,Runnable action){
        TextView v=text(label,13,Color.WHITE,true);v.setGravity(Gravity.CENTER);v.setMinHeight(dp(42));v.setPadding(dp(14),dp(7),dp(14),dp(7));v.setBackground(rounded(color,13));v.setElevation(dp(1));v.setOnClickListener(w->action.run());return v;
    }
    private View emptyMessage(String msg){LinearLayout c=card();TextView t=text(msg,12,Color.rgb(103,122,148),false);t.setGravity(Gravity.CENTER);t.setPadding(dp(8),dp(10),dp(8),dp(10));c.addView(t);return c;}
    private void addDivider(LinearLayout p){View v=new View(this);v.setBackgroundColor(Color.rgb(215,229,248));p.addView(v,params(-1,1,0,8,0,0));}
    private void applySystemBarInsets(View target) {
        if(target==null||Build.VERSION.SDK_INT<35)return;
        final int left=target.getPaddingLeft(),top=target.getPaddingTop();
        final int right=target.getPaddingRight(),bottom=target.getPaddingBottom();
        target.setOnApplyWindowInsetsListener((view,insets)->{
            android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            view.setPadding(left+bars.left,top+bars.top,right+bars.right,bottom+bars.bottom);
            return insets;
        });
        target.requestApplyInsets();
    }

    private LinearLayout.LayoutParams params(int w,int h,int left,int top,int right,int bottom){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(w<0?w:dp(w),h<0?h:dp(h));p.setMargins(dp(left),dp(top),dp(right),dp(bottom));return p;}
    private int screenWidthDp(){
        return (int)(getResources().getDisplayMetrics().widthPixels/getResources().getDisplayMetrics().density);
    }
    private int dp(float v){return (int)(v*getResources().getDisplayMetrics().density+0.5f);}
    private long settingLong(String key){try{return Long.parseLong(db.getSetting(key,"0"));}catch(Exception e){return 0;}}
    private void toggleMoneySign(EditText field){
        String value=field.getText().toString().trim().replace('−','-');
        if(value.isEmpty()){
            toast("הזן תחילה סכום, ואז לחץ על ± כדי לשנות את הסימן.");
            field.requestFocus();
            return;
        }
        try{
            new java.math.BigDecimal(value);
            String changed=value.startsWith("-")?value.substring(1):"-"+value;
            field.setText(changed);
            field.setSelection(changed.length());
        }catch(Exception ignored){
            toast("אפשר לשנות סימן רק לאחר הזנת סכום תקין.");
            field.requestFocus();
        }
    }
    private long parseMoney(String value){
        Long parsed=MoneyParser.parseCents(value);
        return parsed==null?-1:parsed;
    }
    private String money(long cents){return "₪"+String.format(Locale.US,"%,.2f",cents/100.0);}
    private String formatInput(long cents){return String.format(Locale.US,"%.2f",cents/100.0);}
    private boolean validDate(String d){try{LocalDate.parse(d);return true;}catch(DateTimeParseException e){return false;}}
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
}
