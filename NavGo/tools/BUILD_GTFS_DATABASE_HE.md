# בניית מסד התחבורה של Nav&Go

## קלט
- `israel-public-transportation.zip` — קובץ GTFS רשמי.
- `TripIdToDate.zip` — קובץ עזר רשמי למזהי נסיעות, טווחי תאריכים וימי שבוע.

## בנייה
מתיקיית הפרויקט: `python tools/build_gtfs_database.py israel-public-transportation.zip TripIdToDate.zip offline_transit_db.db`

## בדיקה
`python tools/validate_gtfs_database.py offline_transit_db.db`

הכלי יוצר טבלאות `stops`, `routes`, `trips`, `calendar`, `stop_times` ו־`trip_id_to_date`. טבלת `stop_times` שומרת את `tripId` כדי לוודא שמוצא ויעד שייכים לאותה נסיעה.

`TripIdToDate` מחובר רק בהתאמה מדויקת של מזהה הקו המורכב (`route_desc`) ומזהה הנסיעה הבסיסי. בקובץ שסופק נמצאו 259,697 התאמות מדויקות מתוך 999,097 רשומות. אין לבצע התאמה מקורבת על בסיס מספר קו בלבד.

הקובץ שסופק אינו כולל `calendar_dates.txt`. `TripIdToDate` מספק מידע משלים, אך אין לראות בו תחליף מלא לחריגי GTFS לכל המפעילים.
