// TEMPORARY, not to be merged. Usage: mouse click|right|double|scroll x y [amount]
import CoreGraphics
import Foundation
let a = CommandLine.arguments
let at = CGPoint(x: Double(a[2])!, y: Double(a[3])!)
func post(_ t: CGEventType, _ b: CGMouseButton = .left, n: Int64 = 1) {
    let e = CGEvent(mouseEventSource: nil, mouseType: t, mouseCursorPosition: at, mouseButton: b)!
    e.setIntegerValueField(.mouseEventClickState, value: n)
    e.post(tap: .cghidEventTap); usleep(80_000)
}
post(.mouseMoved)
switch a[1] {
case "click": post(.leftMouseDown); post(.leftMouseUp)
case "right": post(.rightMouseDown, .right); post(.rightMouseUp, .right)
case "scroll":
    for _ in 0..<30 {
        CGEvent(scrollWheelEvent2Source: nil, units: .pixel, wheelCount: 1, wheel1: Int32(a[4])!, wheel2: 0, wheel3: 0)!.post(tap: .cghidEventTap)
        usleep(20_000)
    }
case "drag":
    post(.leftMouseDown)
    let to = CGPoint(x: Double(a[4])!, y: Double(a[5])!)
    for i in 1...20 {
        let p = CGPoint(x: at.x + (to.x - at.x) * Double(i) / 20, y: at.y + (to.y - at.y) * Double(i) / 20)
        CGEvent(mouseEventSource: nil, mouseType: .leftMouseDragged, mouseCursorPosition: p, mouseButton: .left)!.post(tap: .cghidEventTap)
        usleep(40_000)
    }
    CGEvent(mouseEventSource: nil, mouseType: .leftMouseUp, mouseCursorPosition: to, mouseButton: .left)!.post(tap: .cghidEventTap)
default: break
}
