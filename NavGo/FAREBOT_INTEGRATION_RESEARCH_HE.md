# מחקר שילוב FareBot לרב־קו — Nav&Go

תאריך בדיקה: 18 בדצמבר 2026

## ממצאים
- FareBot העדכני מצהיר על תמיכה ב-RavKav באמצעות ISO 7816 (Calypso) גם ב-Android.
- מימוש RavKav נמצא במודול `transit/calypso`, תחת `.../ravkav/`.
- `RavKavTransitFactory` מזהה את Ticket Environment לפי Network ID `0x37602` או `0x37603`.
- המימוש מפענח Ticket Environment, חוזים ועסקאות באמצעות `Calypso1545TransitData`, `En1545Parser`, שכבות `ISO7816Application` ו-`ISO7816TLV`.
- זיהוי הכרטיס לבדו אינו מספיק. `CalypsoTransitFactory` מאתר אפליקציית Calypso וקובץ SFI של Ticket Environment; לאחר מכן נדרשת קריאת קבצים ורשומות.

## תלותים ארכיטקטוניים
קבצי RavKav מסתמכים על מודלי כרטיס ISO7816, שכבת Calypso, TLV, EN1545, מודלי Transit/Trip/Subscription/Transaction, משאבי מחרוזות ו-registry של factories. לכן העתקה של קבצי RavKav בלבד אינה שילוב תקין.

## רישוי
FareBot מסומן GPL-3.0-or-later. לא הועתק בפרויקט Nav&Go קוד FareBot בסבב זה. שילוב עתידי של קוד מהפרויקט מחייב בדיקה משפטית/רישויית של ההפצה והעמידה בתנאי GPL. ניתן לשמור על ייחוס וזכויות יוצרים בקוד המקורי של Nav&Go, אך אין בכך פטור מחובות הרישיון לגבי רכיבים נגזרים/משולבים.

## מקורות ראשוניים
- https://github.com/codebutler/farebot
- https://github.com/codebutler/farebot/blob/master/transit/calypso/src/commonMain/kotlin/com/codebutler/farebot/transit/calypso/ravkav/RavKavTransitInfo.kt
- https://github.com/codebutler/farebot/blob/master/transit/calypso/src/commonMain/kotlin/com/codebutler/farebot/transit/calypso/ravkav/RavKavLookup.kt
- https://github.com/codebutler/farebot/blob/master/transit/calypso/src/commonMain/kotlin/com/codebutler/farebot/transit/calypso/ravkav/RavKavSubscription.kt
- https://github.com/codebutler/farebot/blob/master/transit/calypso/src/commonMain/kotlin/com/codebutler/farebot/transit/calypso/ravkav/RavKavTransaction.kt
