package com.ramesh.care.core.i18n

/**
 * Languages of the app and of dictation. The user picks one (EN | DE); it sets the interface
 * text, the language speech models listen for, and the language reports are written in.
 *
 * @property code ISO 639-1 code, as speech models and locales expect it.
 */
enum class Language(val code: String) {
    EN("en"),
    DE("de");

    companion object {
        val DEFAULT = EN

        fun fromCode(code: String?): Language = entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: DEFAULT
    }
}
