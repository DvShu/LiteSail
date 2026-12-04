# ZXing Core is invoked directly from scan/decoder/QrDecoder.kt (QRCodeReader,
# PlanarYUVLuminanceSource, HybridBinarizer, BinaryBitmap). Keep the decode path
# explicitly so release shrinking can never remove or merge away a piece that the
# reader stack resolves through its ReaderException hierarchy.
-keep class com.google.zxing.qrcode.QRCodeReader { *; }
-keep class com.google.zxing.common.HybridBinarizer { *; }
-keep class com.google.zxing.PlanarYUVLuminanceSource { *; }
-keep class com.google.zxing.BinaryBitmap { *; }
-dontwarn com.google.zxing.**
