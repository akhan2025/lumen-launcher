package app.lumen.tv.data

import android.os.Trace

/** Optional platform trace sections; never log filenames, metadata or pixels.
 * Called on a single thread around synchronous operations only. */
internal inline fun <T> ambientTrace(section: String, block: () -> T): T {
    if (!Trace.isEnabled()) return block()
    Trace.beginSection(section)
    try {
        return block()
    } finally {
        Trace.endSection()
    }
}
