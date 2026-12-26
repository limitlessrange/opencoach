package dev.opencoach.mobile.text

/**
 * #90 (p1-app-rulings): where the Herstel / Slaap & stress / Presteren switcher stands. Exactly one of the two, at every size: the native
 * bar's picker (iPad, normal text) or the app's own `Segmented` at the top of the page (a phone, any accessibility size, the switch
 * "Grote letters en veel contrast"). Without the native shell (Compose's own chrome) the bar draws back and switcher itself.
 * Swift decides [inPage] (`DomainSwitcher.inPage` in `ShellModel.swift`) and tells Kotlin the same answer.
 */
enum class SwitcherPlace {
    /** Compose chrome only: "‹" and the segmented as one bar. */
    OWN_BAR,

    /** Under the native shell, the switcher stands in the page: the segmented alone, no "‹" (the native bar has back). */
    IN_PAGE,

    /** Under the native shell the bar's principal item is the switcher: the page draws none. */
    NATIVE_BAR,
    ;

    companion object {
        fun of(nativeShell: Boolean, inPage: Boolean): SwitcherPlace = when {
            !nativeShell -> OWN_BAR
            inPage -> IN_PAGE
            else -> NATIVE_BAR
        }
    }
}
