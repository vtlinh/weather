@file:Suppress("PackageDirectoryMismatch")

package java.io

import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.writeToFile
import platform.posix.rename

open class IOException(
    message: String?,
    cause: Throwable? = null,
) : Exception(message, cause)

class StringReader(
    internal val text: String,
)

data class File(
    val path: String,
) {
    constructor(parent: File, child: String) : this("${parent.path}/$child")

    private val files get() = NSFileManager.defaultManager
    val name get() = path.substringAfterLast('/')
    val extension get() = name.substringAfterLast('.', "")

    fun exists(): Boolean = files.fileExistsAtPath(path)

    fun mkdirs(): Boolean = files.createDirectoryAtPath(path, true, null, null)

    fun delete(): Boolean = files.removeItemAtPath(path, null)

    fun renameTo(other: File): Boolean = rename(path, other.path) == 0

    fun listFiles(filter: (File) -> Boolean): List<File>? =
        files.contentsOfDirectoryAtPath(path, null)?.map { File(this, it as String) }?.filter(filter)

    /** In milliseconds since 1970, and 0 when there is no such file. */
    fun lastModified(): Long {
        val date = files.attributesOfItemAtPath(path, null)?.get(NSFileModificationDate) as? NSDate ?: return 0
        return (date.timeIntervalSince1970 * 1000).toLong()
    }

    fun readData(): NSData = NSData.dataWithContentsOfFile(path) ?: throw IOException("Could not read $name")

    fun readText(): String = NSString.create(readData(), NSUTF8StringEncoding)?.toString().orEmpty()

    @Suppress("CAST_NEVER_SUCCEEDS")
    fun writeText(text: String) {
        val data = (text as NSString).dataUsingEncoding(NSUTF8StringEncoding)
        // In one go, so that the widget never reads half of what the app writes.
        if (data?.writeToFile(path, atomically = true) != true) throw IOException("Could not write $name")
    }
}
