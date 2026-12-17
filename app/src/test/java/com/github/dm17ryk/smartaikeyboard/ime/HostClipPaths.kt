package com.github.dm17ryk.smartaikeyboard.ime

import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.io.File

/**
 * AndroidX 1.16 hardcodes '/' between canonical paths in this check. Windows JVM paths use '\\'.
 * Keep FileProvider's real manifest lookup, URI construction, type lookup and grant handling.
 */
@Implements(className = "androidx.core.content.FileProvider\$SimplePathStrategy", isInAndroidSdk = false)
class HostClipPaths {
    @Implementation
    fun belongsToRoot(path: String, root: String): Boolean = path.startsWith(root + File.separator)
}
