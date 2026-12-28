# The single engine service is also used on Android; retain its constructor and service entry.
-keep class io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.SleighDecoderFactory {
    public <init>();
    public io.github.nickji2019.kernelsymbolextractor.internal.decoder.Aarch64Decoder$OpenResult open();
}

# R8 9.3.16 can generate an invalid int checkNotZero clone for this generic validator.
# Retain only this method's implementation; API31 release cancellation covers the affected path.
-keepclassmembers,allowobfuscation class io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport {
    public static java.lang.Object require(java.lang.Object, java.lang.String);
}
