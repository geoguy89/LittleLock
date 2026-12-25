package com.littlelock.app

import android.content.Context

/** The Discord commands that change the tablet itself rather than its screen time: which apps are open, the web filter and the PIN pad. */
class TabletRemote(private val context: Context) : RemoteCommands.Tablet {

    override fun run(c: RemoteCommands.Command): String = when (c) {
        is RemoteCommands.Command.WebFilter -> filter(c.on)
        is RemoteCommands.Command.Ads -> ads(c.on)
        is RemoteCommands.Command.ParentButton -> parentButton(c.on)
        is RemoteCommands.Command.Say -> say(c.text)
        is RemoteCommands.Command.Penalty -> penalty(c)
        is RemoteCommands.Command.Block -> change(c.app, open = false)
        is RemoteCommands.Command.Allow -> change(c.app, open = true)
        is RemoteCommands.Command.Pin -> pin(c.reset)
        RemoteCommands.Command.Log -> BlockLog.text(BlockLog.read(context), label = { Preferences.appLabel(context, it) }) + ErrorLog.text(ErrorLog.read(context))
        else -> appsText()
    }

    override fun settingsText(): String = "Web filter: ${filterState()}\n" +
        "Self-repair (keeps the accessibility service on): " + (if (A11yGuard.canRepair(context)) "on" else "needs a one-time computer step:  ${A11yGuard.adbCommand(context.packageName)}") + "\n" +
        "Parent button: " + (if (Preferences.isParentButton(context)) "shown" else "hidden (hold the empty corner 10 s to get in)") + "\n" +
        "Wrong-PIN penalty: ${Penalty.statusText(context)}\n${appsText()}"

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

    private fun say(text: String): String {
        Notice.store(context, text)
        val svc = AppClearer.service ?: return "⚠️ The message is saved, but LittleLock's accessibility service is off, so it can't show it."
        svc.showNotice()
        val on = context.getSystemService(android.os.PowerManager::class.java)?.isInteractive != false
        return if (on) "💬 Showing your message on the tablet now. I'll tell you when it's been seen."
        else "💬 The screen is off - your message will be waiting when it's turned on. I'll tell you when it's been seen."
    }

    private fun parentButton(on: Boolean?): String {
        if (on == null) return if (Preferences.isParentButton(context)) "🔑 The parent button (the lock) shows. Send  parent button off  to hide it."
            else "🙈 The parent button is hidden. To get in on the tablet, hold the empty top-right corner for 10 seconds. Send  parent button on  to show it."
        Preferences.setParentButton(context, on)
        return if (on) "🔑 The parent button shows again."
        else "🙈 Parent button hidden - there's no lock button for the child to try. You can still get in on the tablet: hold the empty top-right corner (or the bottom-right one on the bedtime page) for 10 seconds. Holding it 3 seconds still opens visitor Wi-Fi."
    }

    /** What the penalty will really come off with what is set now (the choice, or the other one when the choice isn't set up). */
    private fun targetNote(): String {
        val s = Preferences.timeSettings(context)
        return when {
            Penalty.usesBedtime(context, s.limitOn, s.bedOn) -> " It makes tomorrow's bedtime start that much earlier" +
                (if (Penalty.target(context) == Penalty.Target.LIMIT) " (there's no daily limit, so bedtime it is)." else ".")
            Penalty.usesLimit(context, s.limitOn, s.bedOn) -> " It comes off tomorrow's daily limit" +
                (if (Penalty.target(context) == Penalty.Target.BEDTIME) " (there's no bedtime, so the daily limit it is)." else ".")
            else -> " Note: there's no bedtime and no daily limit, so it won't change anything until you set one (bedtime 8pm to 7am)."
        }
    }

    /** The final message as the child would see it today, if they used every try. */
    private fun finalPreview(): String {
        val tiers = Penalty.tiers(context)
        val total = (1..Penalty.attemptLimit(context)).sumOf { Penalty.minutesFor(it, tiers) }
        return Penalty.finalMessage(context, Penalty.tomorrow(context, System.currentTimeMillis(), total))
    }

    private fun penalty(c: RemoteCommands.Command.Penalty): String = when (c.what) {
        RemoteCommands.PenaltyPart.STATUS -> "⏬ Wrong-PIN penalty: ${Penalty.statusText(context)}.\nThe warning says: \"${Penalty.message(context)}\"" +
            "\nThe final message (after ${Penalty.attemptLimit(context)} tries) would say: \"${finalPreview()}\"" +
            if (Penalty.isOn(context)) "" else "\nSend  penalty on  to start it."
        RemoteCommands.PenaltyPart.ON -> {
            Penalty.setOn(context, true)
            "⏬ Wrong-PIN penalty on. The first wrong parent PIN each day shows the warning; every try after it takes time off tomorrow's daily limit (${Penalty.stepsText(Penalty.tiers(context))})." +
                targetNote() +
                "\nThe warning says: \"${Penalty.message(context)}\""
        }
        RemoteCommands.PenaltyPart.OFF -> { Penalty.setOn(context, false); "⏬ Wrong-PIN penalty off (time already taken off tomorrow stays - send  penalty clear  to let it go)." }
        RemoteCommands.PenaltyPart.CLEAR -> { Penalty.clear(context); "⏬ Forgiven: nothing comes off tomorrow, and today's count starts over." }
        RemoteCommands.PenaltyPart.TIERS -> {
            Penalty.setTiers(context, c.tiers ?: Penalty.DEFAULT_TIERS)
            "⏬ Penalty set: ${Penalty.stepsText(Penalty.tiers(context))}" +
                (if (Penalty.isOn(context)) "." else " - it is off; send  penalty on  to start it.") +
                (if (Penalty.customMessage(context) != null) "\n(Your own warning message is kept - check it still matches:  penalty)" else "")
        }
        RemoteCommands.PenaltyPart.MESSAGE -> {
            Penalty.setMessage(context, c.message)
            "⏬ The warning now says: \"${Penalty.message(context)}\""
        }
        RemoteCommands.PenaltyPart.TODAY_ON -> { Penalty.setTodayOn(context, true); "⏬ Wrong tries while the tablet is open now cost **today** (tonight's bedtime moves earlier - at once if that time has passed); tries while it's locked still cost tomorrow." }
        RemoteCommands.PenaltyPart.TODAY_OFF -> { Penalty.setTodayOn(context, false); "⏬ Every wrong try costs **tomorrow**, even while the tablet is open." }
        RemoteCommands.PenaltyPart.FROM_BEDTIME -> { Penalty.setTarget(context, Penalty.Target.BEDTIME); "⏬ The penalty now comes off tomorrow's **bedtime** - the tablet locks down that much earlier." + targetNote() }
        RemoteCommands.PenaltyPart.FROM_LIMIT -> { Penalty.setTarget(context, Penalty.Target.LIMIT); "⏬ The penalty now comes off tomorrow's **daily limit** (counted as time already used)." + targetNote() }
        RemoteCommands.PenaltyPart.LIMIT -> {
            Penalty.setAttemptLimit(context, c.limit ?: Penalty.DEFAULT_LIMIT)
            "⏬ After ${Penalty.attemptLimit(context)} wrong parent PINs in a day the final message shows and the PIN pad turns off until tomorrow."
        }
        RemoteCommands.PenaltyPart.FINAL -> {
            Penalty.setFinalMessage(context, c.message)
            "⏬ The final message now says (with today's settings filled in):\n\"${finalPreview()}\""
        }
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
