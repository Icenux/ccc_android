package io.github.icenux.ccc.data

import android.content.Context

/**
 * Where ccc is and the token: in the app's private preferences, which no
 * other app can read (and which aren't backed up, see the manifest).
 */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("ccc", Context.MODE_PRIVATE)

    val server: String get() = prefs.getString(SERVER, "").orEmpty()
    val token: String get() = prefs.getString(TOKEN, "").orEmpty()
    val configured: Boolean get() = server.isNotBlank() && token.isNotBlank()

    /** Notifications while the app is closed (the watch service). */
    var notifications: Boolean
        get() = prefs.getBoolean(NOTIFICATIONS, false)
        set(value) = prefs.edit().putBoolean(NOTIFICATIONS, value).apply()

    /** Which kinds of notification to get (AlertKind keys); all by default. */
    var alertKinds: Set<String>
        get() = prefs.getStringSet(ALERT_KINDS, null)?.toSet() ?: AlertKind.DEFAULT
        set(value) = prefs.edit().putStringSet(ALERT_KINDS, value).apply()

    /** A lasting notification with the usage, the number of conversations and those that need you. */
    var persistent: Boolean
        get() = prefs.getBoolean(PERSISTENT, false)
        set(value) = prefs.edit().putBoolean(PERSISTENT, value).apply()

    /** Whether the system notification-permission dialog was already shown after sign-in (asked once). */
    var notificationsAsked: Boolean
        get() = prefs.getBoolean(NOTIFICATIONS_ASKED, false)
        set(value) = prefs.edit().putBoolean(NOTIFICATIONS_ASKED, value).apply()

    /** Glow and endless animations of the HUD look (the side menu's switch); on by default. */
    var effects: Boolean
        get() = prefs.getBoolean(EFFECTS, true)
        set(value) = prefs.edit().putBoolean(EFFECTS, value).apply()

    /** Whether Enter sends the message in the chat (otherwise it starts a new line and only the button sends). */
    var enterSends: Boolean
        get() = prefs.getBoolean(ENTER_SENDS, false)
        set(value) = prefs.edit().putBoolean(ENTER_SENDS, value).apply()

    /** A swipe left / right over a place of the bottom bar goes to the next / previous one (#81); off by default. */
    var swipeTabs: Boolean
        get() = prefs.getBoolean(SWIPE_TABS, false)
        set(value) = prefs.edit().putBoolean(SWIPE_TABS, value).apply()

    /** The app's own language: "" = follow the phone, otherwise a language tag ("en", "cs"); not the computer's or ccc's. */
    var language: String
        get() = prefs.getString(LANGUAGE, "").orEmpty()
        set(value) = prefs.edit().putString(LANGUAGE, value).apply()

    /** What the conversation list shows besides the name and state (ListDetail keys). */
    var listDetails: Set<String>
        get() = prefs.getStringSet(LIST_DETAILS, null) ?: ListDetail.DEFAULT
        set(value) = prefs.edit().putStringSet(LIST_DETAILS, value).apply()

    /** Keys of the alerts shown (see Alerts), so a restart doesn't show them again. */
    var shownAlerts: Set<String>
        get() = prefs.getStringSet(SHOWN, emptySet()).orEmpty().toSet()
        set(value) = prefs.edit().putStringSet(SHOWN, value).apply()

    fun save(server: String, token: String) {
        prefs.edit().putString(SERVER, server.trim()).putString(TOKEN, token.trim()).apply()
    }

    fun clear() {
        // The language is the app's own choice, not part of the connection: it stays.
        val language = language
        val effects = effects
        val enterSends = enterSends
        val swipeTabs = swipeTabs
        prefs.edit().clear().putString(LANGUAGE, language).putBoolean(EFFECTS, effects).putBoolean(ENTER_SENDS, enterSends)
            .putBoolean(SWIPE_TABS, swipeTabs).apply()
    }

    private companion object {
        const val SERVER = "server"
        const val TOKEN = "token"
        const val NOTIFICATIONS = "notifications"
        const val NOTIFICATIONS_ASKED = "notifications_asked"
        const val ALERT_KINDS = "alert_kinds"
        const val PERSISTENT = "persistent"
        const val SHOWN = "shown_alerts"
        const val LIST_DETAILS = "list_details"
        const val LANGUAGE = "language"
        const val EFFECTS = "effects"
        const val ENTER_SENDS = "enter_sends"
        const val SWIPE_TABS = "swipe_tabs"
    }
}

/** The things a conversation's row can show besides its name and state: on the phone, as chosen. */
object ListDetail {
    const val PENDING = "pending"
    const val GIT = "git"
    const val PATH = "path"

    val ALL = listOf(PENDING, GIT, PATH)
    val DEFAULT: Set<String> = setOf(PENDING, GIT)
}
