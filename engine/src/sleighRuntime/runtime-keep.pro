# These are input-independent runtime roots, not a constant probe main.
-dontobfuscate
-keepattributes Exceptions,InnerClasses,EnclosingMethod,Signature
-keep class io.github.nickji2019.kernelsymbolextractor.internal.sleigh.runtime.RawSleighRuntime { *; }
-keep class io.github.nickji2019.kernelsymbolextractor.internal.sleigh.runtime.RuntimeFault { *; }
-keep enum io.github.nickji2019.kernelsymbolextractor.internal.sleigh.runtime.RuntimeFault$Code { *; }
-keep class io.github.nickji2019.kernelsymbolextractor.internal.sleigh.runtime.LanguageIdentityException { *; }
-keepclassmembers class ghidra.program.model.pcode.PcodeOp {
    public static final int *;
    public int getOpcode();
    public int getNumInputs();
    public ghidra.program.model.pcode.Varnode getInput(int);
    public ghidra.program.model.pcode.Varnode getOutput();
}
-keepclassmembers class ghidra.program.model.pcode.Varnode {
    public int getSize();
    public long getOffset();
    public ghidra.program.model.address.Address getAddress();
}
-keepclassmembers class ghidra.program.model.lang.Register {
    public ghidra.program.model.address.Address getAddress();
    public int getMinimumByteSize();
}
-keepclassmembers interface ghidra.program.model.address.Address {
    public long getOffset();
    public ghidra.program.model.address.AddressSpace getAddressSpace();
}
-keepclassmembers interface ghidra.program.model.address.AddressSpace {
    public static final int *;
    public int getType();
    public int getSpaceID();
}
