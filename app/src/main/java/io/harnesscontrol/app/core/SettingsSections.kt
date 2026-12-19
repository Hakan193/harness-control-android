package io.harnesscontrol.app.core

/** the sections of the settings page, in the order the page shows them. The title of each is the text `fs_s_set_<key>` (both languages). */
enum class SettingsSection(val key: String) {
    VOICE("voice"), LOCK("lock"), BACKGROUND("background"), DISPLAY("display"), FUNCTIONS("functions"), NOTIFICATIONS("notifications"),
    BACKUP("backup"), SECURITY("security"), TERMINAL("terminal"), ABOUT("about"),
}
