/**
 * Java input, query, evidence, and result contracts for blocking kernel analysis.
 *
 * <p>{@link io.github.nickji2019.kernelsymbolextractor.api.AnalysisRequest} groups
 * typed {@link io.github.nickji2019.kernelsymbolextractor.api.FactQuery} values.
 * {@link io.github.nickji2019.kernelsymbolextractor.api.FactReport} retains each
 * query's candidates, attempts, and supporting evidence. A completed call can
 * contain incomplete or unavailable facts; callers check
 * {@link io.github.nickji2019.kernelsymbolextractor.api.FactResult#usable()}
 * separately before consuming a value.
 *
 * <p>Reports and query values are immutable Java objects. Prepared resource views
 * borrow bytes from a caller-owned
 * {@link io.github.nickji2019.kernelsymbolextractor.api.PreparedResources} owner,
 * which must remain open through calls using those views. Callers own selection,
 * serialization, persistence, and application policy. The engine's internal
 * implementation bridges are not consumer extension contracts.
 */
package io.github.nickji2019.kernelsymbolextractor.api;
