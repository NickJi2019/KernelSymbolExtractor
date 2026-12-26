# The single engine service is also used on Android; retain its constructor and JNI names.
-keep class io.github.nickji2019.kernelsymbolextractor.internal.sleigh.SleighDecoderFactory {
    public <init>();
    public io.github.nickji2019.kernelsymbolextractor.internal.bridge.Aarch64Decoder$OpenResult open();
}
-keep class io.github.nickji2019.kernelsymbolextractor.internal.sleigh.NativeBindings {
    static native <methods>;
}
