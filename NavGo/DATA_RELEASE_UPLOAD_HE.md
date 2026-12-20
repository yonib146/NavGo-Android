# העלאת מסד התחבורה החדש ל-GitHub Release

גרסת Nav&Go 1.8.0-dev מצפה לשני נכסים באותו Release של המאגר `yonib146/NavGo-Offline-Data`:

1. `navgo-offline-data.zip` — הנכס הקיים שמכיל את `israel-map.mbtiles`. אין צורך להחליף אותו.
2. `navgo-transit-db.zip` — מסד התחבורה המעודכן. בתוך ה-ZIP, בשורש, חייב להופיע `offline_transit_db.db`.

## יצירת הקובץ לאחר הורדת החלקים
1. הורד את כל 10 חלקי מסד הנתונים ואת `Join-NavGo-Database.bat`.
2. שמור את כל הקבצים באותה תיקייה.
3. הפעל את `Join-NavGo-Database.bat`. ייווצר קובץ בשם `navgo-transit-db.zip`.
4. ודא שה-SHA-256 של הקובץ הוא:
   `2026badbf3f53b2da1606990bb924e86745a39624133749e12ddbeb8b31f7180`

## העלאה
1. פתח את ה-Release: https://github.com/yonib146/NavGo-Offline-Data/releases/tag/v1.0.0
2. בחר Edit release.
3. הוסף את `navgo-transit-db.zip` באזור Attach binaries.
4. שמור את ה-Release. אל תמחק את `navgo-offline-data.zip` או את קובצי RD5 הקיימים.

## פרטי מסד הנתונים
- גודל ZIP: כ-467 MiB.
- גודל SQLite לאחר חילוץ: 2,008,866,816 בתים.
- SHA-256: `2026badbf3f53b2da1606990bb924e86745a39624133749e12ddbeb8b31f7180`
- תוכן ZIP: `offline_transit_db.db` בלבד.
- כולל 7,271,157 נקודות GTFS shapes.
- בדיקת ZIP עברה; `PRAGMA quick_check` עבר; בדיקות orphan/invalid stop_times עברו.

לאחר העלאת הנכס, האפליקציה תוכל לאתר אותו דרך GitHub Releases ולבדוק את הגודל ואת חתימת SHA-256 לפני חילוץ והתקנה.
