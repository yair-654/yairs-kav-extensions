package yair.heroes

import kav.kavapp.api.Kav

/**
 * Every word a rider sees that the extension writes itself, in English and Hebrew; Kav's language decides which.
 * The settings' own labels are in manifest.json, where Kav reads them. Hebrew follows Kav's own (plural, "אתם"),
 * except the stay-awake words, which speak to one soldier, as Yair asked.
 */
internal class Texts(private val he: Boolean) {
    companion object {
        fun of(kav: Kav) = Texts(kav.locale() == "he")

        /** The thank-you banner: Hebrew in every language, on purpose. */
        const val BANNER = "תודה, ותשמור על עצמך! 🇮🇱❤️"
    }

    private fun t(en: String, he: String) = if (this.he) he else en

    val name get() = t("Soldiers", "חיילים")

    // The choger or Tzav 8, wherever it shows
    fun document(tzav8: Boolean) = if (tzav8) t("Tzav 8", "צו 8") else t("Choger", "חוגר")
    /** chosen: whether the rider has picked choger or Tzav 8; until then, both. */
    fun showDocument(tzav8: Boolean, chosen: Boolean = true) = when {
        !chosen -> t("Show choger/Tzav 8", "הצגת החוגר/הצו 8")
        tzav8 -> t("Show Tzav 8", "הצגת הצו 8")
        else -> t("Show choger", "הצגת החוגר")
    }
    fun addDocument(tzav8: Boolean, chosen: Boolean = true) = when {
        !chosen -> t("Add your choger/Tzav 8", "הוספת החוגר/הצו 8")
        tzav8 -> t("Add your Tzav 8", "הוספת הצו 8")
        else -> t("Add your choger", "הוספת החוגר")
    }
    val payInZuzu get() = t("Pay in Zuzu", "תשלום בזוזו")
    val close get() = t("Close", "סגירה")

    // Home card, once after an update
    val updatedTitle get() = t("\"Soldiers\" was updated", "״חיילים״ עודכן")
    val updatedText get() = t(
        "\"Stay awake on rides\" now lets you choose ring, vibrate or both. Tap to turn it on again.",
        "ב״להישאר ער בנסיעה״ אפשר עכשיו לבחור צלצול, רטט או שניהם. הקישו כדי להפעיל מחדש."
    )

    // Settings: the cards under Kav's list
    fun photoTitle(tzav8: Boolean, chosen: Boolean = true) = when {
        !chosen -> t("Your choger/Tzav 8", "החוגר/הצו 8 שלכם")
        tzav8 -> t("Your Tzav 8", "הצו 8 שלכם")
        else -> t("Your choger", "החוגר שלכם")
    }
    val photoKept get() = t("Kept only on this phone", "נשמר רק בטלפון הזה")
    val photoNone get() = t("No photo yet", "עוד אין תמונה")
    val addPhoto get() = t("Add a photo", "הוספת תמונה")
    val replacePhoto get() = t("Replace photo", "החלפת התמונה")
    val removePhoto get() = t("Remove photo", "הסרת התמונה")
    val remove get() = t("Remove", "הסרה")
    val removeTitle get() = t("Remove the photo?", "להסיר את התמונה?")
    val removeText get() = t("You can add it again at any time.", "אפשר להוסיף אותה שוב בכל זמן.")
    val photoFailed get() = t("Couldn't add that photo. Try another one.", "לא הצלחנו להוסיף את התמונה הזו. נסו תמונה אחרת.")
    val pickFailed get() = t("Couldn't open your photos. Try again.", "לא הצלחנו לפתוח את התמונות. נסו שוב.")

    val howHeader get() = t("How it works", "איך זה עובד")
    val howZuzu get() = t("Pay with Zuzu", "תשלום בזוזו")
    val howZuzuText get() = t("Kav's pay buttons open Zuzu.", "כפתורי התשלום ב-Kav פותחים את זוזו.")
    fun howDocument(tzav8: Boolean, chosen: Boolean = true) = photoTitle(tzav8, chosen)
    val howDocumentText get() = t("Opens full screen, at full brightness.", "נפתח במסך מלא, בבהירות מלאה.")
    val howTrips get() = t("During trips", "בנסיעות")
    val howTripsText get() = t(
        "A button over the map that opens your choger or Tzav 8, at train and central stations or on every step.",
        "כפתור על המפה שפותח את החוגר או הצו 8, בתחנות רכבת ובתחנות מרכזיות או בכל שלב."
    )
    val howStayAwake get() = t("Stay awake on rides", "להישאר ער בנסיעה")
    val howStayAwakeText get() = t(
        "A button over the map turns on reminders for the whole trip. They come every few minutes while you wait and ride, not while you walk, until you tap \"I'm awake\". Ring uses your alarm sound, even on silent, at your alarm volume. \"Soldiers\" never changes your volume. Needs \"Follow your trips\".",
        "כפתור על המפה מפעיל תזכורות לכל הנסיעה. הן מגיעות כל כמה דקות בהמתנה ובנסיעה, לא בזמן הליכה, עד שתקיש \"אני ער\". צלצול משתמש בצליל השעון המעורר, גם במצב שקט, בעוצמת השעון המעורר שלך. ״חיילים״ אף פעם לא משנה את העוצמה. צריך את ״מעקב אחרי הנסיעות שלכם״."
    )
    val howWidget get() = t("Widget for your phone", "ווידג׳ט לטלפון")
    val howWidgetText get() = t(
        "Add the \"Soldiers\" widget to your phone's home screen to show your choger or Tzav 8, or open Zuzu, in one tap.",
        "הוסיפו את הווידג׳ט של ״חיילים״ למסך הבית של הטלפון, כדי להציג את החוגר או הצו 8, או לפתוח את זוזו, בנגיעה אחת."
    )
    val howBanner get() = t("Thank-you banner", "באנר תודה")
    val howBannerText get() = t("A small thank-you above your search results.", "תודה קטנה מעל תוצאות החיפוש.")
    // The card about Kav's switches above, while one of them is off. Their names are Kav's own.
    val switchesHeader get() = t("To make everything work", "כדי שהכול יעבוד")
    val followTitle get() = t("Follow your trips", "מעקב אחרי הנסיעות שלכם")
    val followText get() = t(
        "Needed to show your choger or Tzav 8 and the Stay awake button during trips.",
        "נדרש כדי להציג את החוגר או הצו 8 ואת כפתור ״להישאר ער״ בנסיעות."
    )
    // Wake Me Up's own words for these.
    val lowVolumeTitle get() = t("Your alarm volume is low", "עוצמת השעון המעורר נמוכה")
    val lowVolumeText get() = t("Tap to raise it.", "לחצו כדי להגביר.")
    val silentTitle get() = t("Your phone is on silent", "הטלפון במצב שקט")
    /** On silent: with Ring and vibrate the alarm still rings; with Vibrate nonstop there's nothing left. */
    val silentRingText get() = t("So reminders will ring but won't vibrate.", "לכן התזכורות יצלצלו, אבל לא ירטטו.")
    val silentVibrateText get() = t("So reminders won't vibrate, and you won't get any alert.", "לכן התזכורות לא ירטטו, ולא תקבלו שום התראה.")
    val homeCardTitle get() = t("Home card", "כרטיס במסך הבית")
    fun homeCardText(tzav8: Boolean, chosen: Boolean = true) = when {
        !chosen -> t("Needed to show your choger/Tzav 8 on Home.", "נדרש כדי להציג את החוגר/הצו 8 במסך הבית.")
        tzav8 -> t("Needed to show your Tzav 8 on Home.", "נדרש כדי להציג את הצו 8 במסך הבית.")
        else -> t("Needed to show your choger on Home.", "נדרש כדי להציג את החוגר במסך הבית.")
    }

    // Navigation
    val stayAwake get() = t("Stay awake", "להישאר ער")

    // The stay-awake notification. Locked, the phone shows only the public text: nothing about a weapon.
    val notifTitle get() = t("Stay awake: your weapon is with you", "להישאר ער: הנשק עליך")
    val notifText get() = t("Tap \"I'm awake\".", "הקש \"אני ער\".")
    val notifTextPublic get() = t("Tap \"I'm awake\".", "הקש \"אני ער\".")
    val awake get() = t("I'm awake", "אני ער")
    val channel get() = t("Stay awake on rides", "להישאר ער בנסיעה")
    val channelStill get() = t("Stay awake on rides, no vibration", "להישאר ער בנסיעה, בלי רטט")

    // The widget and its screens
    val noPhoto get() = t(
        "No photo yet. Add it in Settings › Extensions › Soldiers.",
        "עוד אין תמונה. מוסיפים אותה בהגדרות › תוספים › חיילים."
    )
    val openingZuzu get() = t("Opening Zuzu…", "פותחים את זוזו…")
    val openZuzu get() = t("Open Zuzu", "פתיחת זוזו")
    val couldntOpenZuzu get() = t("Couldn't open Zuzu", "לא הצלחנו לפתוח את זוזו")
}
