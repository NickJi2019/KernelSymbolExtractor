package io.github.nickji2019.kernelsymbolextractor.internal.input

/** Owner-side view of a completed discovery, including a result with no tables. */
internal interface ImageSymbolIndex {
    val locations: List<Location>

    /** Physical order within this Image, independent of other resources in the owner. */
    interface Location {
        val ordinal: Int
    }
}
