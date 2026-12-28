package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.internal.bridge.InternalEngineApi;
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import java.io.IOException;

/** Same-version source access, outside the supported consumer API.
     * @hidden
     */
@InternalEngineApi
public final class KernelSourceAccess {
    private KernelSourceAccess() {}
    /** Opens a lease owned by the current call or preparation.
     * @param source descriptor whose internal source is opened
     * @return lease that the call or preparation must close
     * @throws IOException if opening the source fails
     * @hidden
     */
    public static ArtifactSource.ReadLease open(KernelSource source) throws IOException { return source.input().openRead(); }
    /** Identity used to serialize descriptors backed by the same internal source.
     * @param source descriptor being grouped
     * @return source identity, compared by reference
     * @hidden
     */
    public static Object identity(KernelSource source) { return source.input(); }
    /** Creates an internal adapter descriptor, including test fault injection.
     * @param kind declared source format
     * @param input internal byte source
     * @param target declared BTF target, or null when inapplicable
     * @param space declared address space, or null when inapplicable
     * @return descriptor retaining the supplied source
     * @hidden
     */
    public static KernelSource create(SourceKind kind, ArtifactSource input, BtfTarget target, AddressSpace space) {
        return new KernelSource(kind, input, target, space);
    }
}
