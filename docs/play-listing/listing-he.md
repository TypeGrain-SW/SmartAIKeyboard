# Store listing text: Hebrew (iw-IL)

> **Draft for review (#63).** Add it in Play Console as a translation of the main store listing (Play Console lists Hebrew as `iw-IL`). Limits: name 30, short description 80, full description 4000 characters.

It says the same as [the English text](listing-en.md), written for Hebrew readers rather than translated word for word. Its build-dependent lines are the same; see [Lines that depend on the build](listing-en.md#lines-that-depend-on-the-build). Tool names are the ones the app shows: Hebrew where `values-iw/strings.xml` has them (תיקון שגיאות, פיסוק), English otherwise.

**Right to left.** Every line and bullet starts with a Hebrew word, so a viewer that picks the direction from the first letter shows it right to left. Latin names (Typegrain, Google ML Kit, AMOLED) sit inside Hebrew sentences, never at the start of a line. The name starts with "Typegrain", like other apps' Hebrew titles; in Play's right-to-left layout it reads "Typegrain – מקלדת". Check the preview in Play Console before publishing.

## App name (17 / 30)

<div dir="rtl">

```text
Typegrain – מקלדת
```

</div>

## Short description (59 / 80)

<div dir="rtl">

```text
מקלדת שמתקנת ולומדת על הטלפון עצמו. בלי חשבון ובלי פרסומות.
```

</div>

## Full description (3,461 / 4,000)

<div dir="rtl">

```text
מקלדת Typegrain לאנדרואיד מתקנת את ההקלדה ולומדת איך אתם מקלידים, על הטלפון עצמו. היא נבנתה להקלדה בכל שפה. אנגלית, רוסית ועברית הן הראשונות שיש להן מקשים, מילונים ותיקון אוטומטי משלהן, ושפות נוספות מתוכננות.

הקלדה
• תיקון אוטומטי בארבע רמות: Off, Gentle, Normal ו-Strong. התיקון מתחשב במילים שמסביב לשגיאה, מחזיר מקפים חסרים וכותב קיצורים מוכרים בצורה המקובלת.
• לחיצה על Delete מיד אחרי תיקון מחזירה את מה שהקלדתם, ומאותו רגע המקלדת שומרת את המילה שלכם.
• הצעות מעל המקשים, כולל ביטויים שלמים ואימוג'י שמתאים למילה שאתם מקלידים.
• החלקה על מקש הרווח מחליפה שפה, והחזקה וגרירה שלו מזיזות את הסמן.
• החלקה שמאלה על מקש המחיקה מוחקת מילים שלמות, ו-Shift + Delete מוחק קדימה.
• בכל אפליקציה המקלדת נפתחת בשפה שבה השתמשתם בה בפעם האחרונה.
• בשדות של מספר, טלפון ותאריך נפתח לוח ספרות. שדות של סיסמה, אימייל וכתובת אתר אף פעם לא מתוקנים.

למידה על הטלפון
• המקלדת לומדת את המילים שלכם, את שגיאות ההקלדה הקבועות שלכם ואת המקום שבו האצבע נוחתת על כל מקש.
• בדף Learned words רואים כל מילה שנלמדה ומאיפה היא הגיעה. אפשר לערוך, לשמור או למחוק מילה, או להוסיף מילה משלכם.
• בשדות סיסמה ובשדות פרטיים, וכשמצב Incognito פועל, לא נלמד כלום.

כלים מעל המקשים
• היסטוריית לוח ההעתקה: הקשה מדביקה, ואת מה שרוצים לשמור מצמידים. העתקות שלא הוצמדו נמחקות אחרי שעה, אלא אם בוחרים אחרת. העתקות שמסומנות כרגישות, כמו סיסמאות ממנהל סיסמאות, לא נשמרות בכלל.
• התרגום רץ על הטלפון עם חבילות השפה של Google ML Kit, בעשרות שפות, וחבילה יורדת רק כשמבקשים. בשביל הכיף יש גם קוד מורס, ברייל, רונות, טקסט הפוך ובאנרים של ASCII art.
• הכלים Fix & style, תיקון שגיאות ופיסוק מתקנים איות ופיסוק, או כותבים את הטקסט מחדש בטון אחר, למשל רשמי או יומיומי. הם רצים על מודל AI אופציונלי שפועל על הטלפון. מורידים אותו פעם אחת בהגדרות; מודל ברירת המחדל שוקל כ-5 ג'יגה-בייט.
• הכלי Draw me הופך מילה לציור שעשוי מתווים, בעזרת אותו מודל, והכלי Picture to art הופך תמונה לאמנות טקסט.
• לוח אימוג'י עם קטגוריות, אימוג'י אחרונים וגווני עור, לוח עריכת טקסט עם חצים, בחירה, העתקה, הדבקה, ביטול וביצוע מחדש, ומצב יד אחת.

מראה
• יותר מ-80 ערכות נושא ב-14 אוספים, ועוד Material You שמתאימה את עצמה לצבעי הטפט, במצב בהיר, כהה או AMOLED.
• רקע מאחורי המקשים: עץ, מתכת, עור, אווירות, או תמונה משלכם.
• כיסויי מקשים מכניים ב-17 צורות, מארזים למקלדת, 25 גופנים לאותיות, ומחוונים לגובה המקשים, לרוחב, לעיגול הפינות ולמרווחים.
• תאורה אחורית, 14 אפקטי תאורה, השתקפויות בין המקשים וצבע למקש הלחוץ.
• צלילי מקשים ורטט שאפשר לכוונן, עם עוצמה נפרדת למקש הרווח.

פרטיות, במילים פשוטות
• ההקלדה, התיקון האוטומטי והלמידה עובדים בלי אינטרנט. מה שאתם מקלידים לא נשלח אלינו ולא לאף אחד אחר. החריג היחיד הוא שליחת המילים שתוקנו (בהמשך), שאתם מפעילים בעצמכם.
• אין חשבון, אין פרסומות ואין אנליטיקה משלנו.
• מה שהמקלדת לומדת נשמר באחסון הפרטי של האפליקציה, לא נכנס לגיבויים ונמחק בלחיצה אחת.
• האפליקציה מתחברת לאינטרנט רק בשביל מה שאתם מפעילים: הורדת מודל ה-AI, חבילת שפה או גופן, או שליחת דוח קריסה או הודעה למפתח. אחרי שפותחים את התרגום, Google ML Kit שולחת ל-Google נתוני שימוש טכניים, אבל אף פעם לא את הטקסט שלכם.
• סטטיסטיקת הקלדה אנונימית, שעוזרת לשפר את התיקון האוטומטי, כבויה עד שמפעילים אותה. אין בה מילים, אלא אם מאשרים בנפרד לשלוח מילים נפוצות שתוקנו.
• כשמפעילים מקלדת כלשהי, אנדרואיד מזהיר שהיא יכולה לאסוף את מה שמקלידים. במדיניות הפרטיות של Typegrain מפורט כל מה שהאפליקציה שומרת ושולחת.

שפת הממשק
ההגדרות עדיין באנגלית. ההפעלה הראשונה, טופס המשוב וחלק מהכלים כבר מתורגמים לעברית.

קוד המקור
האפליקציה חינמית. קוד המקור שלה מפורסם ב-GitHub תחת הרישיון PolyForm Noncommercial, כך שכל אחד יכול לבדוק מה המקלדת עושה.
```

</div>

## Notes for the reviewer

- **"שפת הממשק"** is there because most of Settings is still English (`values-iw` translates the same parts as `values-ru`). Delete it once Settings is translated.
- The text addresses the reader in the plural (אתם), as `README.he.md` does, so it reads the same for everyone.
- A native Hebrew reader should check the wording before publishing.
