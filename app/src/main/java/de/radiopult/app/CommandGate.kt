package de.radiopult.app

/**
 * Decides whether values read from the radio may still be shown. The app shows a change before the radio confirms it,
 * so a read that overlaps a command may carry the old value. Only used on the main thread.
 */
internal class CommandGate {
    class Token internal constructor(internal val session: Int, internal val number: Long)

    private var session = 0
    private var number = 0L
    private var running = 0

    /** Changes with every event that makes earlier reads outdated. */
    var version = 0L
        private set

    /** Another radio, or none: commands still on their way no longer count. */
    fun reset() {
        session++
        running = 0
        version++
    }

    fun begin(): Token {
        running++
        version++
        return Token(session, ++number)
    }

    /** True if no other command is running, so that the state can be read again. */
    fun end(token: Token): Boolean {
        if (token.session != session) return false
        running--
        version++
        return running == 0
    }

    /** An earlier command should not report an error over a later one. */
    fun isLatest(token: Token) = token.session == session && token.number == number

    fun invalidate() {
        version++
    }

    /** May the result of a read that started at [version] be shown? */
    fun accepts(version: Long) = version == this.version && running == 0
}
