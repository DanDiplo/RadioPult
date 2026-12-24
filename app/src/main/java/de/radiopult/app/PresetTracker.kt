package de.radiopult.app

/**
 * Merkt sich, ob die Favoritenliste der aktuellen Quelle verlässlich geladen ist.
 *
 * Direkt nach einem Quellenwechsel liefert das Radio oft noch die Liste der alten Quelle,
 * eine unvollständige Liste oder gar keine. Deshalb gilt eine Liste erst als fertig, wenn sie
 * zweimal hintereinander gleich ankommt; bis dahin wird bei jeder Abfrage neu geladen.
 */
class PresetTracker(private val maxAttempts: Int = 5, private val maxBusy: Int = 20) {

    private var mode: Int? = null
    private var candidate: List<Preset>? = null
    private var previous: List<Preset>? = null // Liste der vorigen Quelle
    private var attempts = 0
    private var done = false
    private var waiting = false // the radio is still building the menu we asked for
    private var busy = 0

    /** The radio stayed busy for too long, so it is unknown whether there are favorites. */
    var unread = false
        private set

    /** The list arrived twice the same, so it is not left over from another source or incomplete. */
    var confirmed = false
        private set
    private var rebuild = false // Liste im Radio vor dem nächsten Lesen neu aufbauen lassen

    /** Muss die Favoritenliste für [mode] (erneut) geladen werden? */
    fun needsLoad(mode: Int) = mode != this.mode || !done

    /** Noch keine brauchbare Liste für [mode]: dann die Liste im Radio neu aufbauen lassen. */
    fun needsReset(mode: Int) = !isWaiting(mode) && (mode != this.mode || candidate == null || rebuild)

    /** The menu was already restarted for [mode]. Restarting it again would discard the radio's progress. */
    fun isWaiting(mode: Int) = waiting && mode == this.mode

    /** The radio is still preparing its menu. This is not a failed attempt, but does not go on forever. */
    fun onBusy(mode: Int) {
        switchTo(mode)
        waiting = true
        if (++busy >= maxBusy) {
            waiting = false
            done = true
            unread = candidate == null
        }
    }

    private fun switchTo(mode: Int) {
        if (mode == this.mode) return
        if (this.mode != null) previous = candidate
        this.mode = mode
        candidate = null
        attempts = 0
        done = false
        confirmed = false
        waiting = false
        busy = 0
        unread = false
    }

    /**
     * Ergebnis eines Ladeversuchs für [mode]; [loaded] ist null, wenn das Radio die Liste nicht geliefert hat.
     * Gibt die bisher beste Liste zurück oder null, wenn es für diese Quelle noch keine gibt.
     */
    fun onLoaded(mode: Int, loaded: List<Preset>?): List<Preset>? {
        switchTo(mode)
        waiting = false
        busy = 0
        unread = false
        attempts++
        // noch die Favoriten der vorigen Quelle: das Radio hat noch nicht umgeschaltet
        val result = loaded?.takeUnless { candidate == null && it == previous && it.any { p -> !p.empty } }
        if (result != null && result == candidate) {
            done = true
            confirmed = true
        }
        if (result != null) candidate = result
        if (attempts >= maxAttempts) {
            done = true // z. B. Quellen ohne Favoriten: nicht endlos fragen
            // teilen sich die Quellen wirklich dieselben Favoriten, sie am Ende doch zeigen
            if (candidate == null) candidate = loaded
        }
        // erst wenn die Liste steht: zwischendurch liefert manches Radio ohne Neuaufbau wieder die alte Liste
        if (done) rebuild = false
        return candidate
    }

    /**
     * Nach einer Änderung an den Favoriten neu laden. Ohne [rebuild] bleibt die Liste im Radio, wo sie ist
     * (wichtig, wenn gerade die Senderliste offen ist); mit [rebuild] baut das Radio sie vor jedem
     * Lesen neu auf, bis die Liste steht – manche Radios liefern sonst noch die Favoriten von vor der Änderung.
     */
    fun invalidate(rebuild: Boolean = false) {
        attempts = 0
        done = false
        confirmed = false
        busy = 0
        unread = false
        if (rebuild) {
            this.rebuild = true
            waiting = false
        }
    }

    /** Neues Radio: alles vergessen. */
    fun reset() {
        mode = null
        candidate = null
        previous = null
        attempts = 0
        done = false
        confirmed = false
        rebuild = false
        waiting = false
        busy = 0
        unread = false
    }
}
