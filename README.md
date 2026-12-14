# נקודות עניין בישראל

מדריך עסקים ומקומות לאנדרואיד שעובד גם ללא חיבור לרשת. החיפוש, הטלפונים, המפה ומסנני האזור שמורים במכשיר. האפליקציה אינה מבקשת הרשאת אינטרנט. פתיחת קישור או ניווט מעבירה את הפעולה לאפליקציה חיצונית.

## קרדיט

האפליקציה המקורית **נקודות עניין** פותחה על ידי [שלמה רביב](https://mitmachim.top/user/%D7%A9%D7%9C%D7%9E%D7%94-%D7%A8%D7%91%D7%99%D7%91) מפורום **מתמחים טופ**. תודה על הפיתוח ועל האישור לפרסם את הגרסה המורחבת. [לפוסט המקורי של שלמה רביב עם האפליקציה](https://mitmachim.top/post/1307342).

הגרסה הארצית מרחיבה את העבודה המקורית. תודה ל־jcool-j, מפתח [PocketIL](https://github.com/jcool-j/PocketIL), על הרעיון לשלב מאגרי מקומות נוספים ועל פרסום רשימת המקורות.

תודה גם למפתחי [Mapsi](https://github.com/MeiriZon/mapsi-data) על הנגשת המידע והמקורות.

## גרסה 1.1.1

[הורדת קובץ APK](https://github.com/Zvi-Dorsz-Zion/nekudot-iniyan/releases/download/v1.1.1/nekudot-iniyan-1.1.1.apk) · [המהדורה האחרונה](https://github.com/Zvi-Dorsz-Zion/nekudot-iniyan/releases/latest) · [דוח נתונים לפי יישוב וקטגוריה](reports/1.1.1.json)

קובץ APK אחד מתאים לאנדרואיד 4.4 ומעלה. בגרסה 1.1.1 נשמרו כל המקומות, מספרי הטלפון ומזהי המועדפים מגרסה 1.1.0. במכשירים ותיקים יש אייקונים חלופיים ומשוב לחיצה פשוט. במכשירים חדשים נשמרים האייקונים הווקטוריים ואפקט הלחיצה.

בהפעלה הראשונה אחרי העדכון האפליקציה מעתיקה למכשיר מסד נתונים בגודל כ־147 מ״ב. החיפוש עובד ללא חיבור לרשת. במכשירים מתחת לאנדרואיד 6 הרשאות המיקום מוצגות בזמן ההתקנה.

| נתון | בגרסה המקורית | בגרסה הארצית |
|---|---:|---:|
| מקומות | 40,797 | 220,442 |
| יישובים | 20 | 1,031 |
| מקומות עם טלפון | 26,506 | 147,695 |

שורת הבית שומרת על 20 היישובים המקוריים. דרך **כל הערים** אפשר לחפש יישוב ברשימה הארצית. אפשר גם להקליד חיפוש כמו „מסעדות בתל אביב” או „מאפיות בבאר שבע”. כששם עסק הוא גם שם יישוב, בחירה מפורשת של העיר יכולה לעזור.

הכיסוי משתנה מיישוב ליישוב. עסקים עשויים להיסגר, לעבור מקום או לשנות מספר טלפון. הנתונים אינם אישור לכשרות, לרישיון עסק או לשעות פתיחה. המפה מציגה נקודות ללא שכבת רחובות.

## כיצד הורחב המאגר

| מקור | רשומות שנוספו |
|---|---:|
| [Mapsi v1](https://github.com/MeiriZon/mapsi-data/releases/tag/v1) מחוץ ליישובים המקוריים | 152,671 |
| [PocketIL, דצמבר 2026](https://github.com/jcool-j/PocketIL/releases/tag/data-2026-12) | 26,746 |
| [סניפי בנקים פיזיים, בנק ישראל](https://data.gov.il/he/datasets/bank_israel/branches) | 178 |
| [מוסכים ומכוני רישוי, משרד התחבורה](https://data.gov.il/he/datasets/ministry_of_transport/musachim) | 42 |
| [תחנות דלק ציבוריות, משרד האנרגיה](https://data.gov.il/he/datasets/energy_and_water/gas-station) | 12 |

המספרים מתארים תוספת אחרי סינון לפי סדר הייבוא. הסינון דחה 156,690 מועמדים כחופפים. אחרי המיזוג נמצאו 11 זוגות עם שם, יישוב וכתובת זהים ללא התאמה ודאית בטלפון. הם נשמרו מהגרסה המקורית. מתוך המאגר המקורי אוחדו ארבע רשומות עודפות עם שם, יישוב, כתובת ומספר טלפון ראשי זהים. המזהים של הרשומות הנותרות נשמרו. מועדף שמצביע אל אחד מארבעת המזהים שאוחדו עלול לא להיפתח.

* השיוך נעזר ב[קובץ היישובים של הלמ״ס לשנת 2023](https://data.gov.il/he/datasets/lamas/localities-in-israel/d47a54ff-87f0-44b3-b33a-f284c0c38e5a). נבדקים כתיב השם והמרחק ממרכז היישוב. כשחסר שם, נדרשת הסכמה של לפחות 80% משלוש נקודות סמוכות או יותר ברדיוס 125 מטר. זו הערכה גאוגרפית.
* התאמות נבדקות לפי מזהה, שם מנורמל, כתובת, טלפון וקרבה גאוגרפית. מספר שירות משותף לבדו אינו עילה לאיחוד סניפים. הבדיקה שמרנית וייתכנו כפילויות או מקומות שלא נכנסו.
* רשומות המוסכים מאוחדות לפי מספר מוסך ונוספות רק כשנמצאה התאמת כתובת הכוללת מספר וניתן לקבוע מיקום. לא מיובאים שמות מנהלים או מספרי חברה משדות הרישום.
* מנגנון הסינון המקורי של קטגוריות ושמות נשמר. המאגר כולל גם מוסדות ושירותים ציבוריים.

## מקורות וזכויות

המאגר המשולב מופץ לפי [ODbL 1.0](https://opendatacommons.org/licenses/odbl/1-0/). זכויות במידע ממקורות חיצוניים נשמרות לבעליהן. קובץ הנתונים ניתן לחילוץ מתוך ה־APK בנתיב `assets/poi.db`. נוסחי הרישיונות מצורפים ב[תיקיית הרישיונות](app/assets/licenses).

* [© OpenStreetMap contributors](https://www.openstreetmap.org/copyright) · ODbL 1.0.
* [Overture Maps Foundation](https://docs.overturemaps.org/guides/places/) וספקיה, לרבות Meta ו־BrightQuery, לפי CDLA Permissive 2.0 ו־[Foursquare OS Places](https://opensource.foursquare.com/os-places/) לפי Apache 2.0. הפרטים עובדו, סוננו ואוחדו. [פירוט הייחוס של Overture](https://docs.overturemaps.org/attribution/).
* [Wikidata](https://www.wikidata.org/) ו־[AllThePlaces](https://www.alltheplaces.xyz/) לפי CC0, דרך מאגרי המקור.
* [data.gov.il](https://data.gov.il/) והגופים המצוינים בטבלה. נתוני משרד התחבורה זמינים ב[ייחוס Creative Commons](https://creativecommons.org/licenses/by/4.0/). שמות וכתובות נורמלו, רשומות כפולות סוננו ומיקומים הותאמו לכתובות.
* הגופן Rubik מופץ עם [רישיון OFL](app/assets/fonts/OFL.txt).

הפרסום נעשה באישור מפתח היישום המקורי. בקובצי המקור שהתקבלו לא צורף רישיון כללי לקוד. רישיונות הנתונים והגופן חלים על הרכיבים המתאימים. לא הועתק קוד מהיישום PocketIL.

## בנייה ובדיקות

נדרשים Python 3.10 ומעלה עם SQLite התומך ב־FTS4, ‏JDK 17 וכלי Android ו־Kotlin. הסקריפטים במאגר מכוונים ל־Linux. הפקודות הבאות מיועדות לעותק נקי. הטבלאות הממשלתיות משתנות עם הזמן, והדוח כולל ערכי SHA-256 של הקבצים ששימשו לגרסה.

```bash
mkdir -p build
python3 pipeline/download.py data
python3 pipeline/build_db.py --mapsi data/mapsi.db --out build/original.db --report build/original.json
python3 pipeline/national.py --base build/original.db --data data --mapsi --out build/national
python3 pipeline/kitkat_index.py build/national/poi.db app/assets/poi.db
python3 tests/test_kitkat.py
chmod +x tools/kotlinc.sh
python3 tests/test_directory.py
sh tests/run_all.sh
sh tools/build.sh
```

ניתן להשתמש גם ב־`poi.db` המקורי כקלט לשלב הארצי. כדי להשתמש במאגר המוכן, אפשר לחלץ את `assets/poi.db` ואת `assets/db_version.txt` מה־APK ל־`app/assets` ולעבור ישירות לבדיקות.

יש לכוון את `UPLOADS` לתיקיית כלי הבנייה המפורטים בראש [סקריפט הבנייה](tools/build.sh), כולל `android.jar` ו־Kotlin, ואת `ANNOTATIONS_JAR` לקובץ המתאים. יש להתקין גם `apksigner` ו־`zipalign`. לחתימה מקומית הגדירו `KEYSTORE`, ‏`STORE_PASS` ו־`KEY_PASS` בסביבה המקומית. אין לשמור מפתחות וסיסמאות במאגר.

גרסת ההפצה נבנתה ב־Windows עם Kotlin 2.0.21. דרישת המינימום היא Android 4.4 (API 19). עברו 46 בדיקות מנוע, 5 בדיקות סינון כפילויות ובדיקות חיפוש ארציות. נרמול 294,274 מחרוזות נבדק ללא פערים בין Kotlin ל־Python. בדיקות מנוע החיפוש הורצו גם מול SQLite 3.7.11 שנבנה מ[קוד המקור של Android 4.4.4](https://android.googlesource.com/platform/external/sqlite/+/android-4.4.4_r2/dist/). החתימות v1, v2 ו־v3 אומתו. הממשק וההתקנה לא נבדקו במכשיר או באמולטור.

האינדקס החדש משתמש ב־FTS4 עם simple במקום unicode61. נרמול התווים מתבצע בהכנת המסד ובצד החיפוש. אפשר לבדוק את שימור הנתונים ואת תוצאות החיפוש מול גרסה 1.1.0 באמצעות `python3 tests/test_kitkat.py path/to/old/poi.db`.
