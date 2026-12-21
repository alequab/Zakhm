package app.zakhm.core

enum class UpdateChannel {
    STABLE,
    DEBUG,
    ;

    val latestPath: String get() = if (this == DEBUG) "/debug/latest" else "/latest"

    fun apkPath(versionCode: Int): String = if (this == DEBUG) "/debug/apk/$versionCode" else "/apk/$versionCode"

    companion object {
        fun of(name: String?): UpdateChannel? = entries.firstOrNull { it.name == name }

        fun offered(updateCode: Int, channel: UpdateChannel, built: UpdateChannel, installedCode: Int): Boolean =
            if (channel == built) updateCode > installedCode else updateCode >= installedCode
    }
}
