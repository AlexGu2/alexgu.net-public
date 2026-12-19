"use strict";

/*
 * The rules for uploading from the website, kept apart from the page so they can be tested: which files to send, what to
 * tell the server about each, how to cut a file into pieces, and what to say about progress.
 */
const UploadPlan = {
  PIECE_BYTES: 8 * 1024 * 1024,
  FALLBACK_FOLDER: "Uploaded from the website/",

  /** The kinds of file a browser may not name, by the ending of the file's name. */
  TYPES_BY_ENDING: {
    jpg: "image/jpeg",
    jpeg: "image/jpeg",
    png: "image/png",
    gif: "image/gif",
    webp: "image/webp",
    heic: "image/heic",
    heif: "image/heif",
    mp4: "video/mp4",
    m4v: "video/mp4",
    mov: "video/quicktime",
    "3gp": "video/3gpp",
    webm: "video/webm",
    mkv: "video/x-matroska",
  },

  typeOf(file) {
    if (file.type) return file.type;
    const ending = file.name.includes(".") ? file.name.split(".").pop().toLowerCase() : "";
    return UploadPlan.TYPES_BY_ENDING[ending] || "";
  },

  /** True for a picture or video that is not empty. */
  isUploadable(file) {
    const type = UploadPlan.typeOf(file);
    return file.size > 0 && (type.startsWith("image/") || type.startsWith("video/"));
  },

  /** What the server needs to know before it takes a file: { name, size, takenAt, mimeType }. */
  metaFor(file) {
    return {
      name: file.name,
      size: file.size,
      takenAt: file.lastModified > 0 ? file.lastModified : Date.now(),
      mimeType: UploadPlan.typeOf(file),
    };
  },

  /** The pieces to send, in order: [{ offset, length }]. */
  pieces(size, pieceBytes = UploadPlan.PIECE_BYTES) {
    const pieces = [];
    for (let offset = 0; offset < size; offset += pieceBytes) {
      pieces.push({ offset, length: Math.min(pieceBytes, size - offset) });
    }
    return pieces;
  },

  /** Whole percent done, never above 100. */
  percent(sentBytes, totalBytes) {
    if (totalBytes <= 0) return 0;
    return Math.min(100, Math.floor((sentBytes * 100) / totalBytes));
  },

  /** The sentence shown while sending. */
  progressText(position, total, name, percent) {
    return `Sending ${position} of ${total}: ${name} (${percent}%)`;
  },

  /** The sentence shown when everything has been sent. */
  summary(uploaded, alreadyThere, failed, skipped) {
    const parts = [];
    if (uploaded === 0 && alreadyThere > 0 && failed === 0) {
      parts.push(`All ${alreadyThere} were already on the server.`);
    } else if (uploaded === 0 && alreadyThere === 0 && failed === 0) {
      parts.push("Nothing was uploaded.");
    } else {
      let text = `${uploaded} uploaded`;
      if (alreadyThere > 0) text += `, ${alreadyThere} already on the server`;
      if (failed > 0) text += `, ${failed} could not be sent. Try again`;
      parts.push(`${text}.`);
    }
    if (skipped > 0) {
      parts.push(
        skipped === 1
          ? "1 was skipped because it is not a picture or video."
          : `${skipped} were skipped because they are not pictures or videos.`,
      );
    }
    return parts.join(" ");
  },
};
