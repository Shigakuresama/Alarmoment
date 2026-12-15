// Run 'swift Icon.swift' in ios to regenerate the icon from the Bridge dial geometry.
import AppKit
import ImageIO
let space = CGColorSpaceCreateDeviceRGB()
let context = CGContext(data:nil,width:1024,height:1024,bitsPerComponent:8,bytesPerRow:4096,
    space:space,bitmapInfo:CGImageAlphaInfo.noneSkipLast.rawValue)!
let destination = URL(filePath:"BridgeAlarm/Assets.xcassets/AppIcon.appiconset/Icon.png")
func color(_ rgb:Int)->CGColor {
    CGColor(red:CGFloat(rgb >> 16)/255,green:CGFloat((rgb >> 8) & 255)/255,blue:CGFloat(rgb&255)/255,alpha:1)
}
func fill(_ path:CGPath,_ top:Int,_ bottom:Int,_ y1:CGFloat,_ y2:CGFloat){
    context.saveGState()
    context.addPath(path)
    context.clip()
    let gradient=CGGradient(colorsSpace:space,colors:[color(top),color(bottom)] as CFArray,locations:[0,1])!
    context.drawLinearGradient(gradient,start:CGPoint(x:-4,y:y1),end:CGPoint(x:3,y:y2),
        options:[.drawsBeforeStartLocation,.drawsAfterEndLocation])
    context.restoreGState()
}
context.translateBy(x:512,y:512)
context.scaleBy(x:14.5,y:-14.5)
fill(CGPath(rect:CGRect(x:-36,y:-36,width:72,height:72),transform:nil),0x0B736C,0x031C30,-32,32)
for sign:CGFloat in [-1,1]{
    context.saveGState()
    context.scaleBy(x:sign,y:1)
    let bell=CGMutablePath()
    bell.move(to:.init(x:-25.4,y:-8.7))
    bell.addCurve(to:.init(x:-10,y:-23.8),control1:.init(x:-30,y:-16.7),control2:.init(x:-18.3,y:-28.4))
    bell.addQuadCurve(to:.init(x:-10,y:-20.8),control:.init(x:-8.2,y:-22.3))
    bell.addQuadCurve(to:.init(x:-22.6,y:-8.8),control:.init(x:-18.6,y:-16.4))
    bell.addQuadCurve(to:.init(x:-25.4,y:-8.7),control:.init(x:-24,y:-7.1))
    fill(bell,0xfcfff3,0x92ffe1,-25,-8)
    context.restoreGState()
}
let face=CGPath(ellipseIn:CGRect(x:-22,y:-21,width:44,height:44),transform:nil)
context.addPath(face)
context.clip()
let water=CGMutablePath()
for bounds:(CGFloat,CGFloat) in [(-22,9),(12,17),(20,25)]{
    let (top,bottom)=bounds
    water.move(to:.init(x:-24,y:top))
    water.addCurve(to:.init(x:24,y:top),control1:.init(x:-6,y:top+5),control2:.init(x:8,y:top-5))
    water.addLine(to:.init(x:24,y:bottom))
    water.addCurve(to:.init(x:-24,y:bottom),control1:.init(x:8,y:bottom-5),control2:.init(x:-6,y:bottom+5))
    water.closeSubpath()
}
fill(water,0xffee8a,0xff6846,-20,23)
context.setStrokeColor(color(0x062C3D))
context.setLineWidth(5.2)
context.setLineCap(.round)
context.setLineJoin(.round)
context.move(to:.init(x:-8,y:-6.6))
context.addLine(to:.zero)
context.addLine(to:.init(x:9.8,y:-9))
context.strokePath()
let output=CGImageDestinationCreateWithURL(destination as CFURL,"public.png" as CFString,1,nil)!
CGImageDestinationAddImage(output,context.makeImage()!,nil)
precondition(CGImageDestinationFinalize(output))
