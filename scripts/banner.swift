// Draws the TV launcher banner (320x180 px, xhdpi): the app icon's arch and
// the app's name. Run from the repo root:
//   swift scripts/banner.swift app/src/main/res/drawable-xhdpi/banner.png
import AppKit

let out = CommandLine.arguments.count > 1 ? CommandLine.arguments[1] : "banner.png"
let width = 320, height = 180
let rep = NSBitmapImageRep(
    bitmapDataPlanes: nil, pixelsWide: width, pixelsHigh: height, bitsPerSample: 8,
    samplesPerPixel: 4, hasAlpha: true, isPlanar: false, colorSpaceName: .deviceRGB,
    bytesPerRow: 0, bitsPerPixel: 0)!

func rgb(_ hex: Int) -> NSColor {
    NSColor(srgbRed: CGFloat((hex >> 16) & 0xFF) / 255, green: CGFloat((hex >> 8) & 0xFF) / 255,
            blue: CGFloat(hex & 0xFF) / 255, alpha: 1)
}

NSGraphicsContext.saveGraphicsState()
NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: rep)

rgb(0x0B1220).setFill()
NSRect(x: 0, y: 0, width: width, height: height).fill()

// The arch, as in ic_launcher_foreground.xml (108-unit canvas, y down):
// M32,76 V54 A22,22 0 0 1 76,54 V76 H65 V54 A11,11 0 0 0 43,54 V76 Z
let arch = NSBezierPath()
arch.move(to: NSPoint(x: 32, y: 76))
arch.line(to: NSPoint(x: 32, y: 54))
arch.appendArc(withCenter: NSPoint(x: 54, y: 54), radius: 22, startAngle: 180, endAngle: 360, clockwise: false)
arch.line(to: NSPoint(x: 76, y: 76))
arch.line(to: NSPoint(x: 65, y: 76))
arch.line(to: NSPoint(x: 65, y: 54))
arch.appendArc(withCenter: NSPoint(x: 54, y: 54), radius: 11, startAngle: 360, endAngle: 180, clockwise: true)
arch.line(to: NSPoint(x: 43, y: 76))
arch.close()
// To banner pixels, y up: scale 2, the arch's centre (54, 54) at (90, 90).
let scale: CGFloat = 2
let t = NSAffineTransform()
t.translateX(by: 90 - scale * 54, yBy: 90 + scale * 54)
t.scaleX(by: scale, yBy: -scale)
arch.transform(using: t as AffineTransform)
rgb(0x7DD3FC).setFill()
arch.fill()

let name = NSAttributedString(string: "cowarp", attributes: [
    .font: NSFont.systemFont(ofSize: 46, weight: .bold), .foregroundColor: rgb(0xF1F5F9),
])
name.draw(at: NSPoint(x: 150, y: 82))
let detail = NSAttributedString(string: "WARP over MASQUE", attributes: [
    .font: NSFont.systemFont(ofSize: 15, weight: .medium), .foregroundColor: rgb(0x94A3B8),
])
detail.draw(at: NSPoint(x: 152, y: 62))

NSGraphicsContext.restoreGraphicsState()
try! rep.representation(using: .png, properties: [:])!.write(to: URL(fileURLWithPath: out))
print("wrote \(out)")
