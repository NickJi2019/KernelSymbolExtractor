/**
 * Artifact inputs, bounded positional reads, preparation, and owner-backed resource views.
 *
 * <p>A {@link io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResources} owner
 * stays open through all calls borrowing its views. Callers select resources and retain input
 * ownership; a ready preparation does not guarantee any particular view is present.
 */
package io.github.nickji2019.kernelsymbolextractor.api.resource;
