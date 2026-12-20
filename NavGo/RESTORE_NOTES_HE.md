# NavGo – שחזור פרויקט

## מה נמצא בארכיון המקורי
- פרויקט Android Studio מלא במבנה Gradle.
- מסך ראשי: `MainActivity.kt`.
- מימוש ניווט ו-NFC: `NavigationAndNfc.kt`.
- מסד נתוני תחבורה: `TransitDatabase.kt`.
- מסד נתונים מקומי: `app/src/main/assets/databases/offline_transit_db.db`.
- מפות MBTiles: `app/src/main/assets/Maps/osm-2020-02-10-v3.11_asia_israel-and-palestine.mbtiles`.

## ניקוי שבוצע בשחזור
- הוסרו שלושה קובצי Kotlin ריקים שהכילו רק הצהרת package. המימושים עצמם קיימים בקבצים האחרים.
- סומנה הרשאת הרצה ל-`gradlew`.
- לא שונו נתוני התחבורה או קובץ המפה.

## בדיקת בנייה
ניסיון `assembleDebug` לא הגיע לשלב קומפילציית Android: סביבת השחזור אינה יכולה להוריד את Gradle 9.6.0 משום שאין לה גישה לרשת (`UnknownHostException: services.gradle.org`). לכן אין עדיין אישור שהפרויקט מתקמפל, ויש לבצע Build ב-Android Studio לאחר פתיחת הפרויקט.

## פתיחה
פתחו ב-Android Studio את תיקיית `NavGo` (זו שמכילה `settings.gradle.kts`).
