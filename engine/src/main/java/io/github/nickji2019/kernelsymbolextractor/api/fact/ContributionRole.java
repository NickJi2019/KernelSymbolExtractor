/*
 * Identifies whether a provider report is a primary contribution or an augmentation.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

/** Role of a provider report in a primary result or its augmentation. */
public enum ContributionRole {
    /** The provider report contributes the base result for its query set. */
    BASE,
    /** The provider report augments an existing result with additional evidence. */
    OVERLAY
}
