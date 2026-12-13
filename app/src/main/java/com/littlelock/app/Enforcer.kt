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
        "com.google.android.play.games"
    )

    fun shouldSendHome(
        packageName: String?,
        ownPackage: String,
        allowed: Set<String>,
        exempt: Set<String>,
        kidMode: Boolean,
        parentUnlocked: Boolean,
        inAllowedApp: Boolean = false
    ): Boolean {
        if (!kidMode || parentUnlocked || packageName.isNullOrEmpty()) return false
        if (packageName == ownPackage || packageName in ALWAYS_ALLOWED) return false
        if (inAllowedApp && packageName in COMPANIONS) return false
        return packageName !in allowed && packageName !in exempt
    }
}
