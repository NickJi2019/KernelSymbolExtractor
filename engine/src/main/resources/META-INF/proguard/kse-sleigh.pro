# The single engine service is also used on Android; retain its constructor and service entry.
-keep class io.github.nickji2019.kernelsymbolextractor.internal.sleigh.SleighDecoderFactory {
    public <init>();
    public io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder$OpenResult open();
}
