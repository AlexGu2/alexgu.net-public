package com.alexgu.alexphotos

/** Plays the pictures one after another in the viewer. Videos are skipped, since they play for as long as they are. */
object Slideshow {
    const val SECONDS_PER_PICTURE = 3L

    /**
     * The page to show after [currentPage]: the next photo, wrapping round to the start, or null when there is no
     * other photo to go to. [isVideo] says for each page whether it is a video.
     */
    fun nextPage(currentPage: Int, isVideo: List<Boolean>): Int? {
        val count = isVideo.size
        for (step in 1 until count) {
            val page = (currentPage + step) % count
            if (!isVideo[page]) return page
        }
        return null
    }
}
