# PdfBox-Android's JPEG 2000 decoder is optional and is not used by text extraction.
-dontwarn com.gemalto.jp2.JP2Decoder

# Replacement for pdfbox-android 2.0.27.0's consumer rules. SecurityHandlerFactory
# instantiates registered handlers by constructor, including the no-arg read path.
-keep,allowobfuscation class * extends com.tom_roush.pdfbox.pdmodel.encryption.SecurityHandler {
    public <init>(...);
}

# PDNumberTreeNode looks up constructors on the supplied value class. Let R8
# drop unused tagged-PDF editing code, including the value classes when unused.
-keepclassmembers,allowobfuscation class com.tom_roush.pdfbox.pdmodel.documentinterchange.logicalstructure.PDParentTreeValue {
    public <init>(com.tom_roush.pdfbox.cos.COSArray);
    public <init>(com.tom_roush.pdfbox.cos.COSDictionary);
}
-keepclassmembers,allowobfuscation class com.tom_roush.pdfbox.pdmodel.common.PDPageLabelRange {
    public <init>(com.tom_roush.pdfbox.cos.COSDictionary);
}

# Only discard unused plain debug messages in optimized builds. Keep every
# Throwable overload, info-level probes, warnings and errors for diagnostics.
-assumenosideeffects class android.util.Log {
    public static int d(java.lang.String, java.lang.String);
}
