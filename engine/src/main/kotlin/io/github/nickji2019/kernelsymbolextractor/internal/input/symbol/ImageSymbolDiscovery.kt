package io.github.nickji2019.kernelsymbolextractor.internal.input.symbol

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image
import io.github.nickji2019.kernelsymbolextractor.api.resource.EmbeddedKallsymsTable
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResources
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResourcesAccess
import io.github.nickji2019.kernelsymbolextractor.internal.session.InputFailed
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint
import io.github.nickji2019.kernelsymbolextractor.internal.session.SourceReader

/** Discover under a temporary borrow. The owner remains unpublished until all children exist. */
internal fun discoverImageSymbols(
    owner: PreparedResources,
    image: Arm64Image,
    checkpoint: OperationCheckpoint,
    exactNames: Set<String>? = null
) {
    PreparedResourcesAccess.borrow(listOf(image)).use { borrow ->
        val origin = image.origin()
        val embedded = EmbeddedImage(
            SourceReader.fromPrepared(borrow, image, checkpoint),
            image.size(),
            image.declaredImageSize().toBits(),
            image.endianness(),
            origin.format(),
            origin.steps())
        val index = try {
            EmbeddedKallsymsParser.locate(embedded, origin.sourceKind(), checkpoint, exactNames)
        } catch (_: SymbolAllocationFailure) {
            throw InputFailed(StableCode("resource.allocation_failed"))
        }
        PreparedResourcesAccess.setEmbeddedKallsymsIndex(image, index)
        index.locations.forEachIndexed { ordinal, location ->
            check(location.ordinal == ordinal)
            PreparedResourcesAccess.addEmbeddedKallsymsTable(
                owner, image, location.symbolCount, location.encoding, location.regions, location)
        }
    }
}

// Keep the historical JVM bridge casts at the resource boundary.
internal fun Arm64Image.symbolIndex(): PreparedKallsymsIndex? =
    PreparedResourcesAccess.embeddedKallsymsIndex(this) as? PreparedKallsymsIndex

internal fun EmbeddedKallsymsTable.symbolLocation(): LocatedKallsyms =
    PreparedResourcesAccess.embeddedKallsymsMetadata(this) as LocatedKallsyms
