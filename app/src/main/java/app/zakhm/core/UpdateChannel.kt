package app.zakhm.core

/**
 * Which builds the app updates to: the public releases, or the owner's private debug build. Both are the
 * same app with the same key, so either installs over the other. The debug channel answers only with a key.
 */
enum class UpdateChannel {
    STABLE,
    DEBUG,
    ;

    /** Where the server describes this channel's newest build. */
    val latestPath: String get() = if (this == DEBUG) "/debug/latest" else "/latest"

    fun apkPath(versionCode: Int): String = if (this == DEBUG) "/debug/apk/$versionCode" else "/apk/$versionCode"

    companion object {
        fun of(name: String?): UpdateChannel? = entries.firstOrNull { it.name == name }

        /**
         * On the channel this build came from, an update must be newer. After switching channel the other
         * channel's build of the same version is offered too, so the phone can move either way. Android
         * refuses an older version, so that is never offered.
         */
        fun offered(updateCode: Int, channel: UpdateChannel, built: UpdateChannel, installedCode: Int): Boolean =
            if (channel == built) updateCode > installedCode else updateCode >= installedCode
    }
}
