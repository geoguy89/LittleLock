package com.littlelock.app

import java.util.TimeZone

/**
 * The optional Discord remote: the parent posts a command in a private channel (from their phone, anywhere) and the tablet obeys
 * it. Only messages from the users (id or name) the parent listed are acted on; bots, strangers, ordinary chat and anything older than a few
 * minutes are ignored. This file only decides what a batch of messages means - fetching and replying live in
 * [DiscordWebhookService].
 */
object DiscordRemote {

    /** A message as fetched from the channel. [id] is Discord's numeric message id (later = bigger). */
    class Msg(val id: String, val authorId: String, val isBot: Boolean, val content: String, val timestampMs: Long, val authorNames: Set<String> = emptySet())

    class Outcome(val settings: TimeLimit.Settings, val replies: List<String>, val lastId: String, val actions: List<RemoteCommands.Action> = emptyList())

    /** A command older than this is stale (the tablet was off, or a message was left lying around) and is not run. */
    const val MAX_AGE_MS = 10 * 60_000L

    /** The newest message id: where to start from, so commands already in the channel are never replayed. */
    fun newest(messages: List<Msg>, current: String = ""): String =
        (messages.map { it.id } + listOfNotNull(current.takeIf { it.isNotEmpty() })).maxByOrNull { it.toLongOrNull() ?: 0L } ?: current

    /** Who may give commands: numeric Discord user ids, or user names (without the @, any capitals). */
    fun users(text: String): Set<String> =
        text.split(',', ' ', ';', '\n').map { it.trim().removePrefix("@") }.filter { it.isNotEmpty() }.map { if (it.all(Char::isDigit)) it else it.lowercase() }.toSet()

    /** Words that mean every tablet listening in the channel. */
    private val EVERY_TABLET = listOf("all", "both", "everyone")

    /** [name] as a tablet name: letters, digits, spaces and simple marks, at most 24. */
    fun cleanName(name: String): String =
        name.filter { it.isLetterOrDigit() || it in " -_'" }.trim().replace(Regex("\\s+"), " ").take(24).trim()

    /** A name that reads as a command ("Lock") or as every tablet ("All") would never be understood. */
    fun isUsableName(name: String): Boolean =
        name.isEmpty() || (RemoteCommands.parse(name) == null && name.substringBefore(' ').lowercase() !in EVERY_TABLET)

    /** "max lock now" / "all lock now" -> "lock now" on the tablet called Max; null when the message names neither. */
    fun addressed(content: String, tablet: String): String? {
        val text = content.trim()
        val mark = text.takeWhile { it == '!' || it == '/' }
        val body = text.removePrefix(mark).trim()
        for (n in listOf(tablet) + EVERY_TABLET) {
            if (n.isEmpty() || !body.startsWith(n, ignoreCase = true)) continue
            val rest = body.substring(n.length)
            if (rest.isNotEmpty() && rest[0] in " :,") return mark.take(1) + rest.trimStart(' ', ':', ',')
        }
        return null
    }

    /** Runs the commands in [messages] (oldest first) for the [allowed] users, returning the new settings and what to answer. */
    fun handle(
        messages: List<Msg>,
        allowed: Set<String>,
        lastId: String,
        settings: TimeLimit.Settings,
        now: Long,
        tz: TimeZone = TimeZone.getDefault(),
        launches: Int = 0,
        apps: String = "",
        volumeNow: Int = VolumeLock.OFF,
        tablet: String = "",
        tools: RemoteCommands.Tablet? = null
    ): Outcome {
        var s = settings
        val replies = ArrayList<String>()
        val actions = ArrayList<RemoteCommands.Action>()
        val last = lastId.toLongOrNull() ?: 0L
        for (m in messages.sortedBy { it.id.toLongOrNull() ?: 0L }) {
            if ((m.id.toLongOrNull() ?: 0L) <= last) continue
            if (m.isBot || (m.authorId !in allowed && m.authorNames.none { it in allowed })) continue
            if (now - m.timestampMs > MAX_AGE_MS) continue
            val mine = addressed(m.content, tablet)
            val cmd = RemoteCommands.parse(mine ?: m.content) ?: continue
            val sign = if (tablet.isEmpty()) "" else "**$tablet**: "
            if (tablet.isNotEmpty() && mine == null && !RemoteCommands.isQuestion(cmd)) {
                // several tablets read this channel: a change has to say which one (a mistake may well be meant for another tablet)
                if (cmd !is RemoteCommands.Command.Invalid) {
                    val said = m.content.trim().trimStart('!', '/').take(60)
                    replies.add("${sign}🤔 Nothing changed - say which tablet:  ${tablet.lowercase()} $said  (or  all $said  for every tablet)")
                }
                continue
            }
            val r = RemoteCommands.apply(s, cmd, now, tz, launches, apps, volumeNow, tools)
            s = r.settings
            replies.add(sign + r.reply)
            r.action?.let { actions.add(it) }
        }
        return Outcome(s, replies, newest(messages, lastId), actions)
    }
}
