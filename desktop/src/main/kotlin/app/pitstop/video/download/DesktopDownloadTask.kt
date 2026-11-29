package app.pitstop.video.download

/** The desktop app has no downloads; only the stage names I18n refers to. */
class DownloadTask private constructor() {
    enum class Stage { QUEUED, PREPARING, DOWNLOADING, MERGING, SAVING, UPLOADING, DONE, FAILED, CANCELLED }
}
