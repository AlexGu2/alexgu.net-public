"use strict";

/** The slideshow's rules, apart from the page so they can be tested. Videos are skipped; the show wraps round. */
const Slideshow = {
  SECONDS_PER_PICTURE: 3,

  /** The position to show after [current], or null when there is no other photo to go to. */
  nextPage(current, isVideo) {
    const count = isVideo.length;
    for (let step = 1; step < count; step++) {
      const page = (current + step) % count;
      if (!isVideo[page]) return page;
    }
    return null;
  },
};
