package app.timebox.logic

/** The reminder sound chosen in settings. */
sealed interface SoundChoice {
    /** Never chosen, or "手機預設鬧鐘聲" picked: the same stored value. */
    data object PhoneDefault : SoundChoice

    /** A sound listed by the phone; [category] is alarm, notification or ringtone. */
    data class Phone(val category: String, val uri: String, val title: String) : SoundChoice

    /** A copy of an audio file inside the app; [name] is the original file name. */
    data class Custom(val id: String, val name: String) : SoundChoice
}

/**
 * Names shown for the chosen sound, how it is stored, and the order of the
 * sources tried when time is up: the chosen sound, then the phone's default
 * alarm sound, then the tone bundled with the app.
 */
object SoundRules {
    const val PHONE_DEFAULT_NAME = "手機預設鬧鐘聲"
    const val UNREADABLE_NAME = "原本選的聲音讀不到"
    const val UNREADABLE_HINT = "時間到會用手機預設鬧鐘聲"
    const val NOT_PLAYABLE = "這個檔案播不出來"

    /** A source tried when time is up; [logName] is what the reminder record stores. */
    enum class Source(val logName: String) {
        SELECTED("selected"),
        PHONE_DEFAULT("default_alarm"),
        BUILT_IN("bundled"),
    }

    /** The sources in the order they are tried; the first that starts playing is used. */
    fun attempts(choice: SoundChoice): List<Source> =
        if (choice == SoundChoice.PhoneDefault) listOf(Source.PHONE_DEFAULT, Source.BUILT_IN) else Source.entries

    /**
     * The source the alarm plays: the first in [attempts] order for which
     * [starts] succeeds (it starts playing), or null when none does.
     */
    inline fun firstStarted(choice: SoundChoice, starts: (Source) -> Boolean): Source? =
        attempts(choice).firstOrNull { starts(it) }

    /** The source as the reminder log writes it. */
    fun logName(started: Source?): String = started?.logName ?: "none"

    /** "現在用的" on the sound page: the name, and a grey line under it or null. */
    data class Now(val name: String, val hint: String?)

    /**
     * [readable] is whether the chosen sound can be read, null while it is
     * being checked (no name yet); the phone's default alarm sound is not
     * checked and always shows its name.
     */
    fun now(choice: SoundChoice, readable: Boolean?): Now = when {
        choice == SoundChoice.PhoneDefault -> Now(PHONE_DEFAULT_NAME, null)
        readable == null -> Now("", null)
        !readable -> Now(UNREADABLE_NAME, UNREADABLE_HINT)
        else -> Now(name(choice), null)
    }

    fun name(choice: SoundChoice): String = when (choice) {
        SoundChoice.PhoneDefault -> PHONE_DEFAULT_NAME
        is SoundChoice.Phone -> choice.title
        is SoundChoice.Custom -> choice.name
    }

    /** The kind of choice, for the event log. */
    fun kindOf(choice: SoundChoice): String = when (choice) {
        SoundChoice.PhoneDefault -> "phone_default"
        is SoundChoice.Phone -> "phone_${choice.category}"
        is SoundChoice.Custom -> "custom"
    }

    /** After deleting the custom sound [id]: the phone default if it was the one in use. */
    fun afterDelete(choice: SoundChoice, id: String): SoundChoice =
        if (choice is SoundChoice.Custom && choice.id == id) SoundChoice.PhoneDefault else choice

    // Stored as lines: kind, then its fields. Null is the phone default.

    fun encode(choice: SoundChoice): String? = when (choice) {
        SoundChoice.PhoneDefault -> null
        is SoundChoice.Phone -> listOf("phone", choice.category, choice.uri, choice.title).joinToString("\n")
        is SoundChoice.Custom -> listOf("custom", choice.id, choice.name).joinToString("\n")
    }

    /** Anything that is not a stored choice reads as the phone default. */
    fun decode(stored: String?): SoundChoice {
        val parts = stored?.split("\n") ?: return SoundChoice.PhoneDefault
        return when {
            parts[0] == "phone" && parts.size == 4 -> SoundChoice.Phone(parts[1], parts[2], parts[3])
            parts[0] == "custom" && parts.size == 3 -> SoundChoice.Custom(parts[1], parts[2])
            else -> SoundChoice.PhoneDefault
        }
    }
}
