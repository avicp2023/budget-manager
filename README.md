# ניהול תקציב | Budget Manager

אפליקציית Android לניהול תקציב אישי, הכנסות והוצאות, עם ממשק בעברית ובכיווניות RTL.

## בעברית

### דרישות
- Android 8.0 (API 26) ומעלה.
- הנתונים נשמרים מקומית במסד SQLite; אין צורך בחיבור לאינטרנט.

### יכולות עיקריות
- רישום הכנסות והוצאות, ניהול קטגוריות ותקציבים.
- הוראות מחזוריות להכנסות ולהוצאות, כולל תאריך סיום או משך בחודשים.
- בחירת יום תחילת מחזור התקציב החודשי, למשל 15 בחודש, והתאמת התקציב והסטטיסטיקה החודשית למחזור זה.
- סטטיסטיקה לפי יום, שבוע, מחזור חודשי ושנה.
- השוואת קטגוריות לתקופה הקודמת, כולל סכומים, הפרשים ואחוזי שינוי.
- פירוט הכנסות, הוצאות, קטגוריות, אמצעי תשלום וחיובים צפויים; ניתן לפתוח תנועות לעריכה או למחיקה.
- חיפוש לפי תיאור, קטגוריה, סכום ותאריך.
- נעילת PIN עם שמירה מאובטחת באמצעות PBKDF2, ואפשרות לנעילה מיידית או לאחר 5 או 10 דקות ברקע.
- גיבוי ושחזור JSON, ייצוא CSV ודוחות Excel חודשיים ושנתיים עם סיכומים ותרשימים.
- ממשק בהיר בגווני כחול, כרטיסי סיכום והתאמה למסכים צרים.


### בטיחות הוראות מחזוריות וקישור תשלומים — גרסה 2.8.28
- תנועה ידנית דומה אינה משהה עוד את ההוראה המחזורית כולה. המערכת מעבירה לבדיקה רק את מועד החיוב המסופק, ממשיכה ללוח הבא, ומציגה החלטה מתמשכת במסך הבית.
- אפשר לבחור בין קישור התנועה הידנית שכבר נרשמה לבין רישום החיוב המתוכנן כתשלום נפרד. בשני המקרים אין שיוך או רישום אוטומטי על סמך דמיון בלבד.
- חיפוש התנועות המועמדות כולל תשלום מוקדם בתוך חלון ההוראה וסכומים קרובים; המסך מציין אם הסכום זהה או קרוב ומבקש אישור מפורש.
- נשמרת סיבת ההשהיה: קישור יכול להחזיר לפעולה הוראה שהושהתה אוטומטית לבדיקה, אך אינו מבטל השהיה שהמשתמש הגדיר בעצמו.
- החלטות ממתינות נשמרות במסד הנתונים ובגיבוי. עריכת הוראה נחסמת עד לפתרון המועדים הפתוחים, כדי למנוע שינוי של פרטי חיוב שבבדיקה.
- נוספו בדיקות נסיגה לקישור, תשלום נפרד, סכום קרוב, תשלום מוקדם, מצב השהיה, מניעת עריכה וגיבוי/שחזור.

### הגנת ייצוא, מועדי חיוב ותמונות קטגוריה — גרסה 2.8.27
- חיזוק הגנת CSV מפני נוסחאות שמוסתרות אחרי רווחי Unicode, סימני כיווניות, תווי BOM ותווי בקרה; שמות ושדות טקסט ממשיכים להישמר תוך שימוש בהגנת גיליונות תקינה.
- כאשר הוראה מחזורית כוללת מועדי חיוב שקודמים לתאריך תחילת הנתונים, האפליקציה מדלגת עליהם במכוון ומציגה הודעה מפורטת: כמה מועדים דולגו ומהו מועד החיוב הראשון שייכלל. הוראה שהסתיימה לפני תחילת הנתונים לא תיצור חיובים חדשים.
- שינוי תאריך תחילת הנתונים מפעיל מיד התאמה של ההוראות המחזוריות ומציג את הודעת הבדיקה בלי להמתין לפתיחה הבאה של האפליקציה.
- תמונות קטגוריה מותאמות אישית נשמרות פעם אחת בטבלת תמונות משותפת; קטגוריות, תנועות והוראות מחזוריות שומרות הפניה קצרה. השדרוג ממסד נתונים 12 ל־13 ממיר את התמונות הקיימות בלי למחוק אותן, וגיבוי/שחזור ממשיכים להשתמש במבנה קובץ תואם.
- נוספו בדיקות נסיגה להגנת CSV, לדילוג על מועדים, לאחסון תמונות משותף, לשדרוג ממסד נתונים קודם ולגיבוי/שחזור.
 
### שיפור קריאות דוח Excel — גרסה 2.8.26
- גיליונות פירוט התנועות מסודרים מהתנועה הישנה ביותר למעלה ועד החדשה ביותר למטה.
- נוסף מקרא צבעים ליד טבלת ההוצאות לפי קטגוריה: הצבע בכל שורה תואם לצבע הפרוסה בתרשים העוגה.
- צבעי התרשים מוגדרים במפורש כדי לשמור על התאמה גם ב־LibreOffice וגם ב־Excel.

### אמינות הוראות מחזוריות וקישור תנועות ידניות — גרסה 2.8.21
- שדרוג ושחזור אינם משהים הוראות שנתיות או דו־חודשיות בגלל תנועה ידנית ישנה מתקופה שכבר הושלמה. השהיה לצורך בדיקה מתבצעת רק כאשר מועד חיוב הגיע, טרם נרשם עבורו חיוב מחזורי, ונמצאה תנועה ידנית תואמת.
- הפעלה מחדש של הוראה מושהית מציגה את המועדים שהוחמצו ומאפשרת לבחור בין רישום החיובים החסרים לבין דילוג מפורש על כל המועדים. תנועות ידניות תואמות אינן נרשמות שוב.
- תיקון שיוך תנועות שבועי: תשלום שנרשם לפני מועד החיוב משויך לחלון שמסתיים במועד הקרוב, ולא לחלון הקודם.
- לפני הפיכת תנועות ידניות להוראה מחזורית מוצגים התאריך, הסכום, התיאור ומועד החיוב המתאים של כל תנועה מועמדת. המשתמש יכול לבחור כל תנועה בנפרד; תנועות בסכום שונה אינן משויכות אוטומטית.
- נוספו בדיקות נסיגה להשהיה שגויה בגלל היסטוריה ישנה, לרישום או דילוג על חיובים שהוחמצו, ולשיוך שבועי עם סכומים משתנים.

### תיקון קריסה בשדרוג מסד הנתונים — גרסה 2.8.20
- תוקן מסלול שדרוג מסד הנתונים מגרסה 2.8.18: קריאת הגדרת תחילת הנתונים בזמן ההגירה נעשית דרך חיבור מסד הנתונים שכבר פתוח, ללא פתיחה חוזרת של SQLiteOpenHelper.
- נוספה בדיקת נסיגה שמסמנת מסד נתונים קיים כגרסה 11, פותחת אותו דרך SQLiteOpenHelper, ומוודאת שהשדרוג לגרסה 12 מסתיים ושערך תחילת הנתונים נשמר כראוי.

### תיקוני שלמות נתונים, גיבוי והוראות מחזוריות — גרסה 2.8.19
- גיבוי ושחזור אינם נחסמים בגלל קטגוריות כפולות ישנות, והוראות שבוטלו עם תאריך סיום מוקדם נשמרות כמצב לא פעיל תקין.
- שחזור גיבוי ישן מפעיל גם את תיקוני לוח החיובים השמורים לשדרוג מסד הנתונים.
- קישור תנועות ידניות להוראה מחזורית מוצע כברירת מחדל לפי סוג, קטגוריה, סכום ותקופת חיוב, גם אם התיאור שונה. לפני השמירה מוצגים מספר ההתאמות ונדרש אישור מפורש; אפשר לבטל את השיוך.
- תאריך תחילת הנתונים בתנועה הראשונה מוגבל להיום לכל היותר, כדי שתנועה ראשונה עתידית לא תחסום רישום של היום.
- תיקון לוח חיובים ישן משהה הוראה אם מועד מתוקן כבר עבר, ובודק גם תנועות ידניות באותו חודש מול חיובים מחזוריים שכבר נוצרו. נדרשת בדיקה לפני הפעלה מחדש כדי למנוע כפילות.
- ניתן לשחזר מתוך ההגדרות את עותק הבטיחות הפנימי האחרון; נשמרים עד שלושה עותקים אחרונים.
- נוסח מחיקת תנועה מחזורית הובהר: מחיקת ההוראה משאירה את התנועות ההיסטוריות.
- הודעת השמירה מציגה את מועד החיוב הבא שנשמר בפועל.
- אזהרת שינוי תאריך מכשיר לא מופיעה כשאין הוראות מחזוריות פעילות.
- שגיאות JSON פגום מוצגות ללא חשיפת תוכן הקובץ, וייצוא קבצים משתמש במצב כתיבה שמוחק תוכן ישן.
- נוספו בדיקות נסיגה למקרי הקטגוריות הכפולות, הוראות שבוטלו, קישור תנועות עם תיאורים שונים, תנועה ראשונה עתידית, שחזור תיקון ישן וקפיצת תאריך ללא הוראות פעילות.

### תיקוני מועדים, קישור תנועות ופעולות קבצים ברקע — גרסה 2.8.18
- שדרוג מסד הנתונים לגרסה 11 ותיקון נתוני מועדים של הוראות שנתיות ודו־חודשיות שנפגעו במעברים בין תדירויות.
- חישוב הוראות חודשיות ותחזיות לפי לוח ההוראה המקורי, ללא תלות ביום תחילת מחזור התקציב. מחזור תקציב שמתחיל ב־15 או ב־29–31 אינו מזיז מועדי חיוב חודשיים.
- תנועות שהוזנו ידנית ניתנות לקישור להוראה מחזורית לאחר תצוגה מקדימה; תנועת המקור אינה נספרת שוב. מצב הקישור כבוי כברירת מחדל.
- בחירת מצב תאריך סיום בהוראה מחזורית מציגה את שדה תאריך הסיום או משך החודשים גם כאשר תצוגת תנועות הקישור מתעדכנת.
- שחזור JSON מאמת את הקובץ ומציג תצוגה מקדימה לפני ההחלפה, ושומר עותק בטיחות פנימי לפני השחזור.
- יצירת גיבוי JSON, קריאת קובץ שחזור, שחזור, ייצוא CSV והפקת דוחות Excel מועברים לעבודה ברקע כדי לשמור על ממשק תגובתי.
- הודעות שגיאה של פעולות קובץ מוצגות גם בחזרה לאפליקציה כאשר לא נדרשת פתיחת PIN.
- בדיקות היחידה ובדיקות מסד הנתונים עברו; קובץ הבדיקה נבנה ונחתם באמצעות מפתח החתימה הקבוע. בדיקת שימוש מלאה במכשיר עדיין נדרשת לפני פרסום רשמי.

### אמינות הוראות, גיבוי ואבטחה — גרסה 2.8.15
- בחירת קובץ לגיבוי, שחזור, CSV, Excel או ייבוא אייקון נשמרת בזמן פתיחת נעילת PIN, והפעולה ממשיכה לאחר פתיחת הנעילה.
- נתוני פעולת הקובץ וטווחי דוחות Excel נשמרים גם כאשר Android יוצר מחדש את מסך האפליקציה.
- תיקון מעבר מתדירות חודשית לדו־חודשית או שנתית, תוך שמירה על יום העוגן המקורי כאשר מועד החיוב לא שונה ידנית. תיקון אוטומטי גם להוראות שנתיות קיימות שנפגעו מהתנהגות הגרסה הישנה. תנועות עתידיות לא מתאימות נשמרות כתנועות עצמאיות.
- עריכת הוראה שהסתיימה מאפשרת שינוי פרטים בלי להאריך אוטומטית את תאריך הסיום.
- לפני הפיכת תנועה ידנית למחזורית מוצג מספר התנועות הקיימות שיקושרו למניעת כפילויות.
- מחיקת הוראה משאירה את התנועות הקודמות כרגילות; אפשר להפוך אותן שוב למחזוריות.
- נוספו הגנות נגד חיובים כפולים, קטגוריות כפולות וסכומים או תקציבים חריגים; נתמכים פסיקים עשרוניים ומפרידי אלפים תקינים.
- תקציבי קטגוריות, סיכום שבועי, מאזן כולל ותוויות סטטיסטיקה מציגים נתונים באופן עקבי יותר.
- שופרו שמירת מצב החיפוש והסינון, התראות על הוצאות גבוהות והגנת צילום מסך כאשר PIN פעיל.
- מסד הנתונים שודרג לגרסה 10, תוך תמיכה בנתונים ובגיבויים קיימים; הוראות שנתיות שנפגעו מהמעבר הישן מתוקנות בעת השדרוג.
- תהליך אימות מפתח החתימה מסיר אוטומטית את מטמון החתימה הישן לפי המפתח המדויק.

### יציבות הוראות, PIN ותקציב שנתי — גרסה 2.8.14
- תיקון שמירת יום העוגן בהוראות מחזוריות במחזורי תקציב שמתחילים ב־29, 30 או 31, כדי למנוע סחיפת מועדים.
- עריכת תנועה מחזורית ישנה אינה מזיזה את לוח ההוראה המקורי; שדות עתידיים מתעדכנים רק אם עדיין לא נערכו ידנית.
- שיפור אימות תאריכי סיום, שיוך תנועות, גיבוי JSON ושחזור נתונים היסטוריים ללא מזהה קטגוריה.
- נעילת PIN משתמשת בשעון מונוטוני ומטפלת גם באתחול המכשיר כאשר מונה האתחולים אינו זמין.
- נוספו במסך הראשי הפרדה בין הוצאות שנתיות בפועל לתחזית עד סוף השנה, ומעקב אחר תקציבים שנתיים של קטגוריות.
- שופר החיפוש לפי אמצעי תשלום ותווים מיוחדים, טיפול בסימני כיווניות, ביצועי הצגת תנועות וחישוב הוצאות חריגות, וקריאות דוחות Excel.

### שלמות נתונים והוראות מחזוריות — גרסה 2.8.13
- שחזור גיבוי משמר את רציפות מוני המזהים, גם כאשר נשארו תנועות היסטוריות שמפנות לקטגוריה או להוראה שנמחקו.
- הוראה שמועד החיוב שלה כבר הגיע מעובדת גם כאשר עדיין לא הוזנו תנועות אחרות באפליקציה.
- מועדי חיוב חודשיים מתואמים למחזור התקציב גם כאשר יום תחילת המחזור הוא 29, 30 או 31; במחזור שמתחיל ב־15 נשמרים תאריכי חיוב רגילים כגון 2 ו־24.
- עריכת הוראה מעדכנת בתנועות עתידיות רק שדות שעדיין תואמים לערכי ההוראה הקודמים. תיקונים ידניים בסכום, קטגוריה, תיאור או אמצעי תשלום נשמרים.
- לא ניתן למחוק קטגוריה שעדיין משמשת הוראה מחזורית, והאפליקציה מסבירה כיצד לשחרר את השימוש בה.
- הפעלה של הוראה שתאריך הסיום שלה עבר מציגה הודעה ומבקשת לערוך אותה במקום להציג הצלחה מטעה.
- שחזור גיבוי מנרמל מועד התחלה כאשר מועד החיוב הבא הוזז מוקדם יותר, ומונע שמירת הוראה עם טווח תאריכים סותר.
- נוספו בדיקות אינטגרציה למסד הנתונים באמצעות Robolectric.

### חיפוש, תחזית ונעילת PIN — גרסה 2.8.12
- חיפוש ערך כמו 10.05 מתאים גם לתאריך וגם לסכום; ניתן לציין ₪ לסכום בלבד או תאריך: לחיפוש תאריך בלבד.
- אומדן הוצאות משתנות מתחיל מתאריך תחילת הנתונים בפועל.
- אחוז ניצול התקציב מציג גם חריגה מעל 100%.
- פירוט אמצעי התשלום מבהיר שהוא כולל תנועות שנרשמו בלבד, בנפרד מסיכומי תקופה הכוללים הוראות שטרם נרשמו.
- נעילת ניסיונות PIN משתמשת בשעון מונוטוני.

### שימור אמצעי תשלום, גיבוי ויציבות — גרסה 2.8.11
- כל הוראה מחזורית שומרת את אמצעי התשלום שנבחר. חיובים אוטומטיים חדשים נוצרים עם אותו אמצעי תשלום, וניתן לשנותו בעריכת ההוראה.
- שדרוג מסד הנתונים לגרסה 8 שומר את הנתונים הקיימים ומנסה לשחזר את אמצעי התשלום של הוראות ישנות מתוך התנועות המשויכות אליהן. אם אין נתון מתאים, נשמרת ברירת המחדל הקודמת — הוראת קבע.
- גיבוי JSON מנרמל ערכים מספריים שלמים לפני שמירתם, לרבות ייצוגים כמו 100.00 או 1e3, כדי שלא ייקראו כאפס לאחר השחזור. גיבויים ישנים שאינם כוללים אמצעי תשלום להוראה נשארים נתמכים.
- עריכת תנועה מחזורית מטפלת בהתנגשות בעת השמירה ומציגה הודעה במקום לקרוס. הפעלת הוראה מחזורית ותיקה מוגבלת במספר ההתקדמויות כדי למנוע חישוב שאינו מסתיים.

### התאמת הוראות חודשיות למחזור התקציב — גרסה 2.8.10
- חיוב מחזורי חודשי נבדק לפי מחזור התקציב שהוגדר, ולא לפי החודש הקלנדרי. במחזור שמתחיל ב־15, תנועה ב־2 בדצמבר אינה חוסמת חיוב ב־24 בדצמבר, משום שהם שייכים למחזורי תקציב שונים.
- אותו כלל משמש את התחזית, הרישום האוטומטי, עריכת הוראות ומניעת חיובים כפולים. הוראות יומיות, שבועיות, דו־חודשיות ושנתיות שומרות על כללי התקופה הקודמים.
- לא נדרש שינוי במבנה מסד הנתונים; ההוראות, התנועות וההגדרות הקיימות נשמרות.

### תיקוני נתונים ויציבות — גרסה 2.8.9
- עריכת תאריך של תנועה מחזורית משאירה מועדי חיוב חסרים בתור להשלמה, במקום לדלג עליהם עד התאריך הנוכחי. שינוי תאריך שמכניס את התנועה לתקופה שכבר כוללת חיוב מאותה הוראה נחסם.
- שינוי פרטים בהוראה מחזורית מעדכן גם את אמצעי התשלום בתנועות העתידיות שכבר נוצרו.
- סיכומי אמצעי תשלום, תנועות אחרונות והתראות על תנועות חריגות או כפולות מתחשבים בתאריך תחילת הנתונים.
- כל הוראה מחזורית מעובדת בעסקה נפרדת; תקלה בהוראה אחת אינה מבטלת את עיבוד האחרות. נוספו מגבלות בטיחות לחישובי מועדים ארוכים, והעיבוד מתבצע ברקע.
- שחזור גיבוי דוחה מספרים עשרוניים בשדות שלמים, תאריכי סיום לא תקינים ומפתחות הגדרה שאינם מוכרים.
- לא ניתן לשנות את סוג הקטגוריה לאחר ששויכו אליה תנועות או הוראות; כך נמנעת סתירה בין סוג הקטגוריה לסוג הנתונים הקיימים.
- שופרה ניגודיות כותרות מסוימות בדוח Excel וסינון תווים שאינם חוקיים ב־XML.

### שיפורי אמינות ואבטחה — גרסה 2.8.8
- שחזור JSON מפענח UTF-8 ברצף ומאמת את הנתונים לפני החלפת מסד הנתונים. אם הייבוא נכשל, העסקה מתבטלת והנתונים הקיימים נשארים.
- ניתן לשנות בהגדרות את תאריך תחילת הנתונים לאחר אזהרה ואישור נוסף. השינוי משפיע על החישובים בלבד ואינו מוחק תנועות ישנות.
- מחיקת קטגוריה מסירה אותה מהרשימה בלבד ומשאירה את פרטי הקטגוריה בתנועות עבר; שינוי שם מעדכן גם את התנועות הקודמות.
- תוקנה המרת dp כפולה, והותאמה התצוגה לשורת המצב והניווט ב־Android 15.
- התחזית בודקת חיובים שנרשמו באותה דרך שבה מנגנון ההוראות בפועל מזהה אותם.
- משך הוראה נשמר מתאריך ההתחלה המקורי גם כאשר משנים את מועד העוגן. מסד הנתונים שודרג לגרסה 7 תוך שמירה על ההוראות הקיימות.
- ייצוא CSV מוגן מפני תאים שעלולים להתפרש כנוסחאות.
- אימות PIN מתבצע ברקע, ולאחר חמישה ניסיונות שגויים מופעלת השהיה מדורגת של 30 שניות עד 15 דקות.

### תיקון עריכת חיובים ומשך הוראה — גרסה 2.8.7
- עריכת סכום, קטגוריה או תיאור של חיוב שתאריך התצוגה שלו הוזז בנפרד שומרת על מועד החיוב המקורי, כדי למנוע דילוג על החיוב החודשי הבא.
- שינוי משך ההוראה בחודשים מחשב את התקופה הכוללת מתאריך תחילת ההוראה. שינוי מ־2 ל־6 חודשים פירושו שישה חודשים בסך הכול מתחילתה, ולא שישה חודשים נוספים מהחיוב הבא.
- תצוגת תאריך הסיום מבהירה שמדובר במשך כולל מתחילת ההוראה.
- התנהגות ההקפאה וההפעלה מחדש נשארה ללא שינוי: מועדים שהוחמצו אינם נוצרים אוטומטית, ותאריך הסיום נשאר כפי שהוגדר אלא אם עורכים אותו.
- לא בוצע שינוי במבנה מסד הנתונים.

### תיקוני הוראות מחזוריות — גרסה 2.8.6
- שינוי תדירות בהוראה לפי משך שומר על תאריך הסיום הקלנדרי המקורי במקום על מספר החיובים שנותרו.
- הארכת הוראה שהסתיימה אוטומטית מפעילה אותה מחדש כאשר מועד החיוב הבא נכלל בטווח החדש, ומאפשרת להשלים חיובים שהוחמצו.
- עריכת פרטים בחיוב היסטורי אינה משנה את יום העוגן או את מועד החיוב הבא; שינוי תאריך החיוב עצמו עדיין מעדכן את העוגן.
- מספר הגרסה בהגדרות נלקח אוטומטית מהבנייה.
- לא בוצע שינוי במבנה מסד הנתונים.

### תיקון נוסף למועדי הוראות מחזוריות — גרסה 2.8.5
- שינוי תאריך רחוק קדימה אינו מדלג על תשלומים עתידיים שטרם נרשמו; מספר החיובים שנותרו נשמר.
- בבחירת החיוב הבא מדלגים רק על תקופת חיוב שכבר תפוסה, ולא על חודשים שאין בהם חיוב.
- יתר תיקוני גרסה 2.8.4 נשמרו: שמירת מספר התשלומים שנותרו, תיקון תצוגת הסיום, מניעת קריסה, אימות סכומים ותיקון הכותרת בחיפוש.

### תיקוני הוראות מחזוריות ואימות סכומים — גרסה 2.8.4
- שינוי תאריך בהוראה שמוגדרת לפי משך בחודשים שומר על מספר החיובים שנותרו, ואינו מתחיל מחדש תקופה מלאה.
- חישוב החיובים שנותרו מדלג על תקופות שכבר כוללות חיוב שנרשם; תאריך הסיום בתצוגה תואם לתוצאה שתישמר.
- מניעת קריסה בעת הזזת חיוב לתאריך שכבר תפוס על ידי אותה הוראה; המשתמש מקבל הודעה ואין עדכון חלקי.
- שדות התקציב, יתרת הפתיחה ויעדי החיסכון נבדקים לפני שמירה, כדי למנוע שמירת סכומים מקלט לא תקין.
- כותרת הסכום הכולל בחיפוש מבהירה שמדובר בסך הכנסות והוצאות יחד, לצד המאזן נטו.

### תיקוני אמינות בהוראות מחזוריות ובשמירת נתונים — גרסה 2.8.3
- תאריך תחילת הנתונים אינו יכול להיקבע לתאריך עתידי, כך שניתן להזין תנועות עד היום גם לאחר שהרשומה הראשונה הוזנה לתאריך עתידי.
- עריכת הוראה מחזורית מדלגת על חודש שכבר כולל חיוב שנרשם, כדי למנוע חיוב כפול באותו חודש.
- חלונות פתוחים חוזרים להופיע לאחר פתיחת נעילת PIN, כולל תיקון התנהגות במכשירי Android 8–9.
- נשמרים סוג סיום ההוראה ומספר חודשי המשך. שינוי תאריך העוגן מחשב מחדש את תאריך הסיום להוראות שהוגדרו לפי משך.
- מסד הנתונים שודרג לגרסה 6. גיבויים קודמים נשארים נתמכים. הוראות ישנות שתאריך הסיום שלהן כבר נשמר כתאריך קבוע אינן מסווגות אוטומטית כמשך, כדי למנוע שינוי שגוי בתאריכים שהוזנו ידנית.

### תיקון מועדי הוראות מחזוריות — גרסה 2.8.1
- תיקון מצב שבו תאריך החיוב הבא ויום העוגן השמור לא תאמו, ועלולים היו ליצור שני חיובים בהפרש קצר, למשל 24/12 ו־2/1.
- כאשר התאריך הבא אינו תואם לעוגן הישן, העוגן מתוקן לפי תאריך החיוב בפועל.
- נשמרת התמיכה בתאריכי סוף חודש ובשנים מעוברות, לרבות הוראות שהוגדרו ל־29, 30 או 31 בחודש.

### תיקוני אמינות בחישובי מחזור ותחזית — גרסה 2.8.0
- סכומי הכנסות והוצאות במחזור מפורקים לשלושה חלקים נפרדים: תנועות שנרשמו עד היום, תנועות שכבר הוזנו עם תאריך עתידי, והוראות מחזוריות שטרם נרשמו.
- מסך הפירוט משתמש באותו מנגנון חישוב מועדים כמו הסכום הכולל והסטטיסטיקה, כולל הוראות בסוף חודש ובשנים מעוברות.
- כל אחד משלושת המרכיבים מוצג בנפרד, ורשימת ההוראות הצפויות נבדקת מול סכום התחזית ומציגה אזהרה אם יש אי-התאמה.
- שופרו הכותרות וההסברים כדי להבהיר שהתחזית היא יתרה צפויה לסוף המחזור, ולא היתרה הנוכחית; אומדן ההוצאות המשתנות ממשיך להיות מוצג בנפרד.

### תחזית, תקציבים ותיקוני הוראות מחזוריות — גרסה 2.7.0
תחזית סוף המחזור מציגה את היתרה בתחילת המחזור, ההכנסות וההוצאות שנרשמו בפועל, את התנועות העתידיות שהוזנו מראש ואת ההכנסות וההוצאות המחזוריות שעדיין צפויות. כל תנועה נספרת פעם אחת בלבד. גם חישוב ״כמה באמת נשאר לי להוציא״ מתחשב בתנועות עתידיות שכבר הוזנו.

נוספה גם אפשרות להגדיר תקציב שבועי לקטגוריות הוצאה, לצד התקציב החודשי הקיים. במסך הראשי מוצג מעקב לפי קטגוריה, עם תנועות שנרשמו, חיובים מחזוריים עתידיים, פס התקדמות ויתרה או חריגה. השבוע נספר מיום ראשון עד שבת. אותה חלוקה משמשת גם את לשונית השבוע בסטטיסטיקה, ההשוואה לשבוע הקודם, הסיכום השבועי וסינון התנועות.

התחזית ממשיכה להפריד בין שלושה נתונים:
1. תחזית לפי הוראות מחזוריות פעילות ותנועות עתידיות שהוזנו מראש.
2. אומדן הוצאות משתנות — הערכה שמוצגת בנפרד.
3. תרחיש משולב — כולל גם את ההוראות המחזוריות וגם את אומדן ההוצאות, ומסומן כמשוער.

### תיקונים ושיפורים בגרסה 2.7.0
- שינוי שם או אייקון של קטגוריה אינו מאפס את הסכומים ההיסטוריים שלה בסטטיסטיקה, בהתראות או בדוחות.
- הוראות חודשיות ושנתיות שומרות על יום העוגן המקורי, כולל חיובים בסוף חודש ובשנים מעוברות.
- משך הוראה בחודשים אינו כולל חיוב נוסף ביום השנה; השהיית הוראה אינה צוברת חיובים, והפעלה מחדש מדלגת על מועדים שהוחמצו.
- שינוי הוראה מחזורית מעדכן גם תנועות עתידיות שכבר נוצרו.
- הוראות מחזוריות מעובדות גם בעת חזרה לאפליקציה.
- התראות התקציב מבחינות בין ניצול מלא לבין חריגה, ומציגות אחוזי ניצול גם מעל 100%.
- תיקון עריכת תנועות מקטגוריה שנמחקה, שימור חלונות הזנה בזמן נעילת PIN, והרחבת עמודות סכומים בדוח Excel.
- נתונים וגיבויים מגרסאות קודמות נשמרים בתהליך השדרוג.

### הורדה ועדכונים
הורידו את קובץ ה־APK העדכני בעמוד [Releases](https://github.com/avicp2023/budget-manager/releases). עדכונים מתפרסמים באותו מאגר ושומרים על תאימות חתימת ה־APK של הגרסאות הקודמות.

---

## English

### Excel report readability — version 2.8.26
- Transaction detail sheets are now ordered chronologically, from the oldest transaction at the top to the newest at the bottom.
- Added a color-key column beside the expense-category table. Each swatch uses the exact color of its matching pie-chart slice.
- Pie-slice colors are explicitly defined to preserve the key across LibreOffice and Excel.

### Recurring schedules, backup and security reliability — version 2.8.15
- File selection for backup, restore, CSV, Excel or category-icon import is retained during PIN unlock, and the operation resumes afterward.
- Pending file-operation data and Excel date ranges survive Android Activity recreation.
- Fixed monthly-to-bimonthly and monthly-to-yearly changes to preserve the original anniversary when the next-due date is not manually edited. An automatic database migration also repairs affected annual rules from the prior behavior. Future rows outside the new cadence remain as standalone transactions.
- Expired recurring instructions can have their details edited without silently extending the end date.
- A preview shows how many matching manual transactions will be linked before converting a transaction to recurring.
- Deleting a recurring instruction now detaches its existing transactions as ordinary ledger entries, so they can be converted into a new recurring instruction.
- Added protection against duplicate recurring charges, duplicate category names and oversized transaction/budget amounts; valid decimal commas and thousands separators are supported.
- Improved category-budget meters, weekly summaries, aggregate balance details and statistics labels.
- Improved transaction search/filter state retention, high-expense notices and screenshot protection while PIN is enabled.
- Database schema version 10 preserves existing data and backups and repairs identifiable annual due-date drift caused by the older monthly-to-yearly transition.
- The signing-key verification workflow automatically removes the retired signing-key cache by its exact key.

### Recurring schedule, PIN and annual budget reliability — version 2.8.14
- Fixed recurring anchor-date drift for budget cycles starting on days 29, 30 or 31.
- Editing an older recurring occurrence no longer moves the instruction's schedule; future generated rows are updated only when their values still match the previous rule.
- Improved recurring end-date validation, transaction association, JSON backup consistency and restore support for historical transactions without a category ID.
- PIN lockout timing now uses a monotonic clock and handles device reboots even when Android's boot counter is unavailable.
- Added separate actual and forecast annual expenses on the home screen, plus annual category-budget tracking and alerts.
- Improved payment-method and special-character search, bidirectional-text handling, transaction-list performance, unusual-expense analysis and Excel report readability.

### Recurring payment, backup and stability fixes — version 2.8.11
- Each recurring instruction now stores its selected payment method. Newly generated transactions use that same method, and the method can be changed when editing the instruction.
- Database schema version 8 preserves existing data and attempts to recover each older rule's payment method from its associated transactions. If no suitable value exists, the previous default, standing order, is retained.
- JSON restore canonicalizes whole-number settings before storing them, including valid forms such as 100.00 or 1e3. Older backups without a recurring payment field remain supported.
- Recurring transaction edits now handle save-time conflicts with a validation message instead of crashing. Re-enabling a very old recurring rule has a bounded date-advance limit.

### Monthly recurring charges follow the configured budget cycle — version 2.8.10
- A monthly recurring charge is checked against the configured budget cycle, not the calendar month. With a cycle starting on the 15th, a December 2 transaction no longer suppresses a December 24 charge because they belong to different budget cycles.
- The same rule is used by forecasts, automatic posting, recurring-instruction edits and duplicate prevention. Daily, weekly, bimonthly and yearly schedules retain their previous period rules.
- No database schema change is required; existing instructions, transactions and settings are preserved.

### Version 2.8.9 — data integrity and stability
- Editing a recurring transaction date keeps missing due dates queued for backfill instead of skipping them up to today. Moving an occurrence into a period already occupied by the same instruction is blocked.
- Updating a recurring instruction also updates the payment method on future transactions that were already created.
- Payment summaries, recent transactions, and duplicate/unusual-expense insights now honor the configured data-start date.
- Each recurring instruction is processed in its own database transaction, so one invalid rule does not cancel the others. Long date calculations are bounded, and recurring processing runs in the background.
- Backup restore rejects fractional values in integer fields, invalid recurring end dates, and unknown settings keys.
- A category's type is locked once transactions or recurring instructions use it, preventing mismatches with existing records.
- Improved selected Excel header contrast and filtering of characters that are not valid in XML 1.0.

### Version 2.8.8 — reliability, backup and security
- JSON restore uses a continuous UTF-8 decoder and validates the backup before replacing the database. Failed inserts roll back, preserving existing data.
- The data-start date can be changed in Settings after a warning and second confirmation. This changes calculations only; it does not delete historical transactions.
- Deleting a category removes it from the category list while retaining its saved name and icon in historical transactions; renaming still updates historical names.
- Fixed double dp conversion and added Android 15 system-bar insets.
- Forecast duplicate checks share the same recurring-charge occupancy logic as actual recurring processing.
- Recurring duration remains measured from the original instruction start date even when the due-date anchor changes. Database schema version 7 migrates existing rules.
- CSV exports neutralize text cells that could be interpreted as spreadsheet formulas.
- PIN hashing and verification run off the UI thread. Five failed attempts trigger a 30-second lockout, escalating to 15 minutes.

### Version 2.8.7 — recurring transaction and duration fixes
- Editing the amount, category or note of a charge whose displayed date was moved separately preserves its original scheduled slot, preventing the next monthly charge from being skipped.
- Changing a duration in months now sets the total duration from the instruction's original start date. Changing 2 to 6 months means 6 months total, not 6 additional months from the next due date.
- The end-date preview now describes the total duration.
- Pause/resume behavior is unchanged: missed dates are not backfilled automatically and the configured end date is not shifted unless edited manually.
- No database schema change.

Budget Manager is an Android personal-finance app for tracking income, expenses and budgets. The interface is in Hebrew and uses right-to-left (RTL) layout.

### Requirements
- Android 8.0 (API 26) or later.
- Data is stored locally in SQLite; an internet connection is not required.

### Main features
- Track income and expenses, manage categories and budgets.
- Recurring income and expense instructions, with an end date or a duration in months.
- Choose the monthly budget-cycle start day (for example, the 15th) and apply it to the monthly budget and statistics.
- Statistics by day, week, budget cycle and year.
- Compare categories with the previous period, including totals, differences and percentage changes.
- Detailed views for income, expenses, categories, payment methods and expected recurring items, with editing and deletion.
- Search by description, category, amount or date.
- PIN lock with PBKDF2-based protection and options to lock immediately or after 5 or 10 minutes in the background.
- JSON backup and restore, CSV export, and monthly/yearly Excel reports with summaries and charts.
- A light blue interface with summary cards and responsive layouts for small screens.

### Additional recurring-date correction — version 2.8.5
- Moving a recurring charge far into the future no longer skips unpaid installments in intervening months; the remaining installment count is preserved.
- The next due date skips only a recurrence period that is actually occupied by another charge, not all periods before the latest recorded date.
- Includes the v2.8.4 fixes for remaining-duration counts, end-date preview, duplicate-date crash prevention, amount validation and search-total wording.

### Recurring schedules and amount validation — version 2.8.4
- Moving a duration-based recurring rule preserves the number of installments still outstanding instead of restarting a full duration.
- Remaining installments exclude periods that already contain a recorded charge, and the edit preview matches the saved end date.
- Moving an occurrence onto a date already used by the same instruction now shows a validation message instead of crashing; the transaction is rolled back.
- Budget, opening-balance and savings amount fields are validated before any setting is saved, preventing malformed input from changing stored values.
- The search total label now clarifies that it combines income and expenses, separately from the net balance.

### Recurring and data-integrity fixes — version 2.8.3
- The data-start date can no longer be set in the future, so transactions through today remain enterable even when the first record was future-dated.
- Editing a recurring instruction skips a month that already contains a recorded charge, preventing a second charge in that same month.
- Open dialogs are restored after PIN unlock, including the Android 8–9 visibility behavior.
- The instruction's end mode and duration in months are now persisted. Changing the schedule anchor recalculates the end date for duration-based instructions.
- Database schema version 6; older JSON backups remain supported. Existing rules whose old end date was stored as a fixed date are not automatically reclassified as duration-based, to avoid changing dates that may have been chosen manually.

### Recurring-date correction — version 2.8.1
- Fixed a mismatch between a recurring instruction's next due date and its stored anchor day that could create two payments too close together, such as December 24 and January 2.
- When the next due date no longer matches the old anchor, the schedule is re-anchored to the actual next due date.
- Month-end and leap-year schedules remain supported, including instructions anchored to the 29th, 30th or 31st.

### Forecast reconciliation and reliability fixes — version 2.8.0
- Cycle income and expense totals are split into three separate components: transactions recorded through today, transactions entered with future dates, and recurring occurrences that have not yet been recorded.
- The detail page uses the same recurrence-date calculation as the aggregate total and statistics, including month-end and leap-year schedules.
- Each component is displayed separately. The listed recurring occurrences are checked against the forecast total, with a warning if they do not reconcile.
- Forecast labels clarify that the figure is an expected end-of-cycle balance, not the current balance; the variable-expense estimate remains separate.

### Forecast, budgets and recurring-payment fixes — version 2.7.0
The end-of-cycle forecast shows the opening balance, income and expenses already recorded, future transactions entered in advance, and recurring income and expenses that are still scheduled. Each transaction is counted only once. The “free to spend” calculation also accounts for future transactions already entered.

Weekly budgets are now available for expense categories alongside monthly budgets. The home screen shows a category-by-category tracker with recorded transactions, future recurring commitments, a progress bar, and the remaining amount or expected overrun. Weeks run Sunday through Saturday throughout weekly category budgets, statistics, previous-week comparisons, the home summary and transaction search.

The forecast keeps three figures separate:
1. **Known commitments:** active recurring instructions and future transactions entered in advance.
2. **Variable-expense estimate:** an estimate shown separately.
3. **Combined scenario:** known commitments plus the variable-expense estimate, clearly marked as estimated.

### Version 2.7.0 fixes and improvements
- Renaming a category or changing its icon no longer separates or loses its historical totals in statistics, alerts or reports.
- Monthly and yearly recurring schedules retain their original anchor day, including month-end dates and leap years.
- Duration-based recurring instructions no longer add an extra anniversary charge. Paused instructions skip missed dates when re-enabled.
- Editing a recurring instruction also updates later occurrences that were already created.
- Recurring instructions are processed when returning to the app.
- Budget alerts distinguish a fully used budget from an actual overrun and can show usage above 100%.
- Fixes for editing records in deleted categories, keeping open forms behind the PIN lock, and displaying amounts in Excel reports.
- Existing local data and older JSON backups remain supported during the database upgrade.

### Download and updates
Download the latest APK from the [Releases page](https://github.com/avicp2023/budget-manager/releases). Updates are published in this repository and retain APK signing compatibility with previous versions.
