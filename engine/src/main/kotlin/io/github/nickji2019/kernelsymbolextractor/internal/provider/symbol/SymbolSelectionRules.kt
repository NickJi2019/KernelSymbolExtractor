/*
 * Implements shared matching rules for symbol filters and scan selections.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.symbol

import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolFilter
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSelection
import io.github.nickji2019.kernelsymbolextractor.internal.input.symbol.SymbolEntry

/** Centralizes category, raw type, name, and fragment matching for parsed symbol entries. */
internal object SymbolSelectionRules {
    /** Checks the symbol category and raw type restrictions of a filter. */
    fun filter(entry: SymbolEntry, filter: SymbolFilter): Boolean =
        (filter.category().isEmpty || entry.category == filter.category().get()) &&
            (filter.rawLetters().isEmpty ||
                entry.rawType?.singleOrNull() in filter.rawLetters().get())

    /**
     * Matches an entry against an exact-name or all-fragments selection after applying its filter.
     */
    fun matches(entry: SymbolEntry, selection: SymbolSelection): Boolean {
        if (!filter(entry, selection.filter())) return false
        return when (selection) {
            is SymbolSelection.ExactName -> entry.name == selection.name()
            is SymbolSelection.AllFragments ->
                selection.fragments().all { asciiFold(entry.name).contains(asciiFold(it)) }

            is SymbolSelection.Neighbor -> false
        }
    }

    /** Folds ASCII uppercase letters to lowercase without changing other characters. */
    private fun asciiFold(text: String): String =
        buildString(text.length) { for (ch in text) append(if (ch in 'A'..'Z') ch + 32 else ch) }
}
