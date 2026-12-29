package vu.linh.weather

import android.graphics.Bitmap
import platform.CoreFoundation.CFDataCreateMutable
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringRef
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.ImageIO.CGImageDestinationAddImage
import platform.ImageIO.CGImageDestinationCreateWithData
import platform.ImageIO.CGImageDestinationFinalize

/** This picture in PNG format. */
internal fun Bitmap.toPng(): NSData {
    val png = checkNotNull(CFDataCreateMutable(null, 0))

    @Suppress("UNCHECKED_CAST")
    val type = CFBridgingRetain("public.png") as CFStringRef?
    val file = CGImageDestinationCreateWithData(png, type, 1u, null)
    withImage { CGImageDestinationAddImage(file, it, null) }
    check(CGImageDestinationFinalize(file)) { "Could not write the picture" }
    CFRelease(file)
    CFRelease(type)
    return CFBridgingRelease(png) as NSData
}
