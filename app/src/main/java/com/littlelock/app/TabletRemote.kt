package com.littlelock.app

import android.content.Context

/** The Discord commands that change the tablet itself rather than its screen time: which apps are open, the web filter and the PIN pad. */
class TabletRemote(private val context: Context) : RemoteCommands.Tablet {

    override fun run(c: RemoteCommands.Command): String = when (c) {
        is RemoteCommands.Command.WebFilter -> filter(c.on)
        is RemoteCommands.Command.Ads -> ads(c.on)
        is RemoteCommands.Command.Block -> change(c.app, open = false)
        is RemoteCommands.Command.Allow -> change(c.app, open = true)
        is RemoteCommands.Command.Pin -> pin(c.reset)
        RemoteCommands.Command.Log -> BlockLog.text(BlockLog.read(context), label = { Preferences.appLabel(context, it) })
        else -> appsText()
    }

    override fun settingsText(): String = "Web filter: ${filterState()}\n${appsText()}"

    private fun pin(reset: Boolean): String {
        val now = System.currentTimeMillis()
        val lock = TimeLimit.state(Preferences.timeSettings(context, now), now)
        if (reset) {
            Preferences.resetFailedPins(context)
            return "🔑 The PIN pad is back on and its lockouts are cleared." + if (lock.locked) " (The tablet itself is still locked - send  extend 30  or  unlock  to open it.)" else ""
        }
        val s = PinGuard.load(context)
        return PinAlert.triesText(s, now, PinGuard.lockoutRemaining(s, PinGuard.Clock.now(context)), PinGuard.isBlocked(s, now, lock))
    }

    private fun filterState(): String = when {
        !WebFilter.isOn(context) -> "off"
        WebFilter.isActive(context) -> if (WebFilter.blocksAds(context)) "on, ads blocked too" else "on (ads not blocked)"
        else -> "on, but the tablet isn't using it right now"
    }

    private fun filter(on: Boolean?): String = when {
        on == null -> "🌐 Web filter: ${filterState()}."
        !WebFilter.canSet(context) -> "⚠️ The web filter can't be changed yet: Android needs a one-time step from a computer. Connect the tablet and run  ${WebFilter.adbCommand(context.packageName)}"
        !WebFilter.set(context, on) -> "⚠️ The tablet refused to change the web filter. Try again when it has internet."
        on -> "🌐 Web filter on: adult sites are blocked, and Google, Bing and YouTube use their safe versions." +
            if (WebFilter.blocksAds(context)) " Ads are blocked too." else ""
        else -> "🌐 Web filter off."
    }

    private fun ads(on: Boolean?): String = when {
        on == null -> "🚫 Ad blocking: " + (if (WebFilter.blocksAds(context)) "on" else "off") +
            if (!WebFilter.isOn(context)) " (it works through the web filter, which is off - send  filter on)" else "."
        !WebFilter.isOn(context) -> { WebFilter.setBlockAds(context, on); "🚫 Ad blocking will be " + (if (on) "on" else "off") + " - it works through the web filter, which is off. Send  filter on  to start it." }
        !WebFilter.canSet(context) -> "⚠️ Ad blocking can't be changed yet: Android needs a one-time step from a computer. Connect the tablet and run  ${WebFilter.adbCommand(context.packageName)}"
        !WebFilter.setBlockAds(context, on) -> "⚠️ The tablet refused the change. Try again when it has internet."
        on -> "🚫 Ads blocked: most ads in games and apps won't load. (Adult sites stay blocked and safe search stays on.)"
        else -> "🚫 Ad blocking off - the web filter still blocks adult sites."
    }

    private fun change(name: String, open: Boolean): String {
        val pm = context.packageManager
        val found = AppFilter.match(AppFilter.choosableApps(AppFilter.launchableApps(pm), context.packageName), name)
        if (found.isEmpty()) return "🤔 I can't find an app called \"$name\" on this tablet."
        if (found.size > 1) return "🤔 Which one? " + found.take(10).joinToString(" · ") { it.label }
        val app = found.single()
        if (open && AppFilter.isSystemControl(app.packageName, AppFilter.systemControls(pm))) return "🚫 ${app.label} can change the tablet, so it can't be opened from here."
        val child = Profiles.timeTarget(context)
        Profiles.update(context, child.id) { it.copy(allowed = if (open) it.allowed + app.packageName else it.allowed - app.packageName) }
        val whose = if (Profiles.isShared(context) && child.name.isNotEmpty()) " for ${child.name}" else ""
        return if (open) "✅ ${app.label} is allowed$whose." else "🚫 ${app.label} is blocked$whose."
    }

    /** Only apps the parent allowed open; everything else, new apps too, stays closed. */
    private fun appsText(): String {
        val names = Profiles.timeTarget(context).allowed.map { Preferences.appLabel(context, it) }.sortedBy { it.lowercase() }
        return if (names.isEmpty()) "Allowed apps: none yet" else "Allowed apps (${names.size}): " + names.joinToString(", ")
    }
}
