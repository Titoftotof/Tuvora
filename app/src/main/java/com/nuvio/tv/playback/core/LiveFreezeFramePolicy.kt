package com.nuvio.tv.playback.core

/**
 * Owner rule (2026-10-03): live TV never shows a black screen.
 *
 * A reconnect or handoff tears the engine and its surface down, mpv blanks its output when a stream
 * ends, and Amlogic can blank the video plane when a decoder is released — so keeping the surface
 * alone cannot guarantee a picture. The host copies the outgoing frame at an interruption boundary
 * and holds it until a new frame is drawn. Periodic surface readback can stall hardware decoders.
 */
object LiveFreezeFramePolicy {
    enum class Overlay {
        /** Real video is on screen. */
        HIDDEN,

        /** The picture is interrupted: hold the last frame. */
        FROZEN,

        /** Terminal failure: keep the frame, dimmed under the error. */
        DIMMED,

        /** Nothing has played in this session: drop any frame. */
        CLEARED,
    }

    /** Why the engine is tearing the picture down, as only the engine knows it at its boundary. */
    enum class Interruption {
        /** Reconnect, recovery, engine handoff, suspend or a full release: the same channel returns. */
        SAME_CHANNEL,

        /** The source is replaced by another channel (the session's REPLACE_REQUEST release). */
        CHANNEL_CHANGE,
    }

    /**
     * A channel change must never capture or hold the outgoing channel's picture onto the new
     * channel; every same-channel interruption captures and holds as before.
     */
    fun holdsFrameAcross(interruption: Interruption): Boolean = interruption == Interruption.SAME_CHANNEL

    fun overlay(snapshot: PlaybackSnapshot): Overlay = when {
        // STOPPED is also a suspend (Home, then back): hold the frame for the resume. Really leaving
        // disposes the host, which removes the frame with it.
        snapshot.state == PlaybackState.IDLE -> Overlay.CLEARED
        snapshot.state == PlaybackState.FAILED -> Overlay.DIMMED
        showsRealVideo(snapshot) -> Overlay.HIDDEN
        else -> Overlay.FROZEN
    }

    /** Only capture a picture that is actually moving: never a stalled, recovering or blank surface. */
    fun mayCapture(snapshot: PlaybackSnapshot): Boolean =
        showsRealVideo(snapshot) && snapshot.isPlaying && !snapshot.isBuffering && !snapshot.isReconnecting

    // In-place buffering (replay seek or brief network rebuffer) keeps the decoder and surface
    // intact with the current stream's last frame; never cover it with a stale transition frame.
    private fun showsRealVideo(snapshot: PlaybackSnapshot): Boolean =
        snapshot.state in VIDEO_STATES && snapshot.progress.renderedVideoFrame

    private val VIDEO_STATES = setOf(PlaybackState.PLAYING, PlaybackState.DEGRADED)
}
