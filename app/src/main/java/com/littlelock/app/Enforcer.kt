package com.littlelock.app

/**
 * Decides whether an app that just came to the front must be sent back to the LittleLock home screen.
 */
object Enforcer {

    /** Parts of the system the child always needs (status bar, dialogs) - never blocked. */
    val ALWAYS_ALLOWED = setOf("android", "com.android.systemui")

    /**
     * Windows an allowed app opens on purpose and the child has to answer before it can go on: Android's permission questions
     * ("Allow this game to send notifications?"), Google sign-in and Google Play Games. Let through only while one of the child's
     * allowed apps is in use - from the home screen they are still sent back. (Not the Play Store: that is a whole shop.)
     */
    val COMPANIONS = setOf(
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.google.android.gms",
        "com.google.android.play.games",
        "com.google.android.as"                 // Android's smart-text helper: suggestions and copy / paste while typing
    )

    /**
     * Is this an app's own screen (or a window Android doesn't list - then it is judged as before)? System windows of other apps -
     * a launcher's taskbar, a floating overlay - are not "an app the child opened".
     */
    fun isAppWindow(type: Int?, className: String? = null): Boolean = when (type) {
        null -> !isPlainView(className)          // not listed (under LittleLock's bar, say): a bare layout redrawn is no app opened
        else -> type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION
    }

    /** A bare layout piece (FrameLayout, LinearLayout...) - what a taskbar or bar redraw reports - rather than an app's screen. */
    fun isPlainView(className: String?): Boolean = className != null && (className.startsWith("android.widget.") || className.startsWith("android.view."))

    const val PLAY_STORE = "com.android.vending"

    /**
     * A window event from LittleLock itself that means one of its screens is in front (an Activity: the home screen, the PIN pad...) -
     * not one of its overlays or toasts, which are drawn over whatever the child is using.
     */
    fun isOwnScreen(className: String?, ownPackage: String): Boolean = className == null || className.startsWith(ownPackage)

    /**
     * A Play Store pop-up a game opens as it starts (an "update" or "get this app" sheet): it comes up as a plain view - a dialog or a
     * sheet over the game. The shop itself, and its screens for paying, are whole screens of their own ("...Activity"), and are
     * still sent home - so a game can't be used as a way into the store, or to spend money there.
     */
    fun isPopUp(className: String?): Boolean = className != null && !className.endsWith("Activity")

    /** Windows that are part of using the app in front, not an app of their own: they never become "the app being used". */
    fun isCompanion(packageName: String): Boolean = packageName in COMPANIONS || packageName == PLAY_STORE

    fun shouldSendHome(
        packageName: String?,
        ownPackage: String,
        allowed: Set<String>,
        exempt: Set<String>,
        kidMode: Boolean,
        parentUnlocked: Boolean,
        inAllowedApp: Boolean = false,
        className: String? = null
    ): Boolean {
        if (!kidMode || parentUnlocked || packageName.isNullOrEmpty()) return false
        if (packageName == ownPackage || packageName in ALWAYS_ALLOWED) return false
        if (inAllowedApp && packageName in COMPANIONS) return false
        if (inAllowedApp && packageName == PLAY_STORE && isPopUp(className)) return false
        return packageName !in allowed && packageName !in exempt
    }
}
