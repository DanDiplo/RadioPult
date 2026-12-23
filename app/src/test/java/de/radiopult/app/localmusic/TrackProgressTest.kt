package de.radiopult.app.localmusic

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackProgressTest {
    private fun TrackProgress.play(from: Long, to: Long) = (from..to step 2_000).forEach { update("PLAYING", it) }

    @Test fun aStopInTheMiddleIsNotTheEndOfTheTrack() {
        val track = TrackProgress(200_000)
        assertFalse(track.seen)
        track.update("TRANSITIONING", 0)
        assertTrue(track.seen)
        track.play(2_000, 60_000)
        track.update("STOPPED", 62_000)
        assertFalse(track.finished())
    }

    @Test fun aTrackPlayedToItsEndIsFinished() {
        val track = TrackProgress(200_000)
        track.play(2_000, 198_000)
        track.update("STOPPED", 200_000)
        assertTrue(track.finished())
    }

    @Test fun pausesDoNotCountButMissedReadsDo() {
        val paused = TrackProgress(200_000)
        paused.play(0, 20_000)
        paused.update("PAUSED_PLAYBACK", 22_000)
        paused.update("STOPPED", 300_000)
        assertFalse(paused.finished())

        val missed = TrackProgress(200_000)
        missed.play(0, 20_000)
        missed.update(null, 100_000)
        missed.update("STOPPED", 200_000)
        assertTrue(missed.finished())
    }

    @Test fun seekingCounts() {
        val track = TrackProgress(200_000)
        track.play(0, 20_000)
        track.seek(180_000, 21_000)
        track.play(22_000, 40_000)
        track.update("STOPPED", 41_000)
        assertTrue(track.finished())
        val back = TrackProgress(200_000)
        back.play(0, 190_000)
        back.seek(0, 191_000)
        back.update("STOPPED", 200_000)
        assertFalse(back.finished())
    }

    @Test fun tracksThatCannotBeJudgedGoOn() {
        assertTrue(TrackProgress(0).apply { play(0, 4_000) }.finished())
        assertTrue(TrackProgress(5_000).apply { play(0, 2_000) }.finished())
        assertTrue(TrackProgress(200_000).apply { update("TRANSITIONING", 0) }.finished())
    }
}
