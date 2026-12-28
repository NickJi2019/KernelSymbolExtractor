package io.github.nickji2019.kernelsymbolextractor.api.execution;

import io.github.nickji2019.kernelsymbolextractor.internal.bridge.InternalEngineApi;
import io.github.nickji2019.kernelsymbolextractor.internal.session.ExtractionExecution;

/** Same-version task construction bridge, not a consumer API.
 * @hidden
 * @since 1.1.0
 */
@InternalEngineApi
public final class ExtractionTaskAccess {
    private ExtractionTaskAccess() {}
    /** Creates the library-owned handle.
     * @param execution invocation owner
     * @return task handle
     */
    @InternalEngineApi
    public static ExtractionTask create(ExtractionExecution execution) { return new ExtractionTask(execution); }
}
