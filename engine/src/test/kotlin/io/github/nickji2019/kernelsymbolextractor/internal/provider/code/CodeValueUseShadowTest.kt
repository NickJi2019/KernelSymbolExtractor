package io.github.nickji2019.kernelsymbolextractor.internal.provider.code

import io.github.nickji2019.kernelsymbolextractor.api.CancellationReason
import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.code.Aarch64Instruction
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationStop
import java.util.Optional
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class CodeValueUseShadowTest {
    @Test fun zeroSourcesAndSinksAreBoundedLocalUnknowns() {
        val sink = ret(68)
        val graph = graph(load(64, 1), sink, edges = mapOf(64L to listOf(68L)))
        val noSinks = CodeValueUseShadow.analyze(graph, 64, emptyList(), emptySet(), emptySet())
        assertTrue(noSinks.observations.isEmpty())

        val result = CodeValueUseShadow.analyze(graph, 64, emptyList(), emptySet(), setOf(68))
        assertEquals(CodeValueUseValue.Unknown(setOf(CodeValueUseUnknownReason.NOT_REACHABLE)),
            result.observations.single().value)
    }

    @Test fun oneQualifiedSourceReachesBlInputAndRetInputThroughXMoves() {
        val sourceNode = load(64, 21, imageOffset = 1_064)
        val nodes = listOf(sourceNode, mov(68, 1, 21), bl(72), mov(76, 0, 19), ret(80))
        val graph = graph(*nodes.toTypedArray(), edges = mapOf(
            64L to listOf(68L), 68L to listOf(72L), 72L to listOf(76L), 76L to listOf(80L)))
        val result = CodeValueUseShadow.analyze(graph, 64,
            listOf(source(sourceNode, displacement = 2_080, origin = 40)), setOf(72), setOf(80))
        val blToken = assertInstanceOf(CodeValueUseValue.Token::class.java,
            result.observations[0].value).token
        assertEquals(CodeValueUseToken(1_064, 64, 40, 2_080, listOf(64, 68)), blToken)
        assertEquals(CodeValueUseSinkKind.BL_X1, result.observations[0].kind)
        assertTrue(result.observations[1].value is CodeValueUseValue.Unknown)
        assertTrue(result.complete)
        assertFalse(CodeValueUseResult::class.java.declaredFields.any { it.name == "usable" })
    }

    @Test fun entryX0W32LoadSubtractImmediateReachesOnlyRetW0() {
        val sourceNode = loadW(64, 8, 0, 0x84)
        val subtract = subWImmediate(68, 0, 8, 1)
        val sink = ret(72)
        val cfg = graph(sourceNode, subtract, sink, edges = mapOf(
            64L to listOf(68L), 68L to listOf(72L)))
        val access = CodeFixedObservation(sourceNode, 0x84, 4, MemoryDirection.READ, 64,
            listOf(64), CodeTaskBaseSourceKind.ENTRY_X0)
        val result = CodeValueUseShadow.analyze(cfg, 64, listOf(access), emptySet(), emptySet(),
            retW0SinkPcs = setOf(72))
        assertTrue(result.complete, result.frontiers.toString())
        val token = assertInstanceOf(CodeValueUseValue.Token::class.java,
            result.observations.single().value).token
        assertEquals(CodeTaskBaseSourceKind.ENTRY_X0, token.taskBaseSourceKind)
        assertEquals(Aarch64Instruction.Width.W32, token.valueWidth)
        assertEquals(1L, token.subtractedImmediate)
        assertEquals(listOf(64L, 68L), token.producerPcs)
        assertEquals(CodeValueUseSinkKind.RET_W0, result.observations.single().kind)
    }

    @Test fun sourceKindIsPartOfPhysicalTokenIdentityAndHiddenFrontiersStillFailComplete() {
        val sourceNode = loadW(64, 0, 0, 4)
        val sink = ret(68)
        val cfg = graph(sourceNode, sink, edges = mapOf(64L to listOf(68L)))
        val entry = CodeFixedObservation(sourceNode, 4, 4, MemoryDirection.READ, 64,
            emptyList(), CodeTaskBaseSourceKind.ENTRY_X0)
        val sp = entry.copy(taskBaseSourceKind = CodeTaskBaseSourceKind.SP_EL0)
        val conflict = CodeValueUseShadow.analyze(cfg, 64, listOf(entry, sp), emptySet(),
            emptySet(), retW0SinkPcs = setOf(68))
        assertFalse(conflict.complete)
        assertTrue(conflict.frontiers.any { it.reason == CodeValueUseFrontierReason.SOURCE_CONFLICT })

        val graphFrontiers = (0 until 33).map { index ->
            CodeFixedFrontier(CodeFixedFrontierReason.UNKNOWN_EFFECT, 1_000L + index * 4L, index)
        }
        val incompleteGraph = cfg.copy(frontiers = graphFrontiers, complete = false)
        val hidden = CodeValueUseShadow.analyze(incompleteGraph, 64, listOf(entry), emptySet(),
            emptySet(), retW0SinkPcs = setOf(68))
        assertEquals(CodeFixedBudgets.DIAGNOSTIC_LIMIT, hidden.frontiers.size)
        assertFalse(hidden.complete)
    }

    @Test fun unrelatedJoinConflictDoesNotInvalidateW0SliceButRelevantConflictDoes() {
        val split = preserve(64)
        val leftW9 = loadW(68, 9, 0, 8)
        val rightW9 = loadW(72, 9, 0, 12)
        val sourceW8 = loadW(76, 8, 0, 0x84)
        val subtract = subWImmediate(80, 0, 8, 100)
        val sink = ret(84)
        val cfg = graph(split, leftW9, rightW9, sourceW8, subtract, sink, edges = mapOf(
            64L to listOf(68L, 72L), 68L to listOf(76L), 72L to listOf(76L),
            76L to listOf(80L), 80L to listOf(84L)))
        fun access(node: CodeFixedNode, displacement: Long) = CodeFixedObservation(node,
            displacement, 4, MemoryDirection.READ, 64, emptyList(),
            CodeTaskBaseSourceKind.ENTRY_X0)
        val unrelated = CodeValueUseShadow.analyze(cfg, 64,
            listOf(access(leftW9, 8), access(rightW9, 12), access(sourceW8, 0x84)),
            emptySet(), emptySet(), retW0SinkPcs = setOf(84))
        assertTrue(unrelated.frontiers.any { it.reason == CodeValueUseFrontierReason.JOIN_CONFLICT })
        assertTrue(unrelated.complete, unrelated.frontiers.toString())
        assertTrue(unrelated.observations.single().value is CodeValueUseValue.Token)

        val leftW0 = loadW(68, 0, 0, 8)
        val rightW0 = loadW(72, 0, 0, 12)
        val relevantCfg = graph(split, leftW0, rightW0, sink, edges = mapOf(
            64L to listOf(68L, 72L), 68L to listOf(84L), 72L to listOf(84L)))
        val relevant = CodeValueUseShadow.analyze(relevantCfg, 64,
            listOf(access(leftW0, 8), access(rightW0, 12)), emptySet(), emptySet(),
            retW0SinkPcs = setOf(84))
        assertFalse(relevant.complete)
        assertTrue(relevant.observations.single().value is CodeValueUseValue.Unknown)
    }

    @Test fun w32SourceAndReturnOverwritesCannotProducePrioWitnesses() {
        fun analyze(nodes: List<CodeFixedNode>, sourceNode: CodeFixedNode,
            sinkPc: Long): CodeValueUseResult {
            val edges = nodes.zipWithNext().associate { (left, right) ->
                left.record.textRelativePc().toBits() to
                    listOf(right.record.textRelativePc().toBits())
            }
            val access = CodeFixedObservation(sourceNode, 0x84, 4, MemoryDirection.READ, 64,
                emptyList(), CodeTaskBaseSourceKind.ENTRY_X0)
            return CodeValueUseShadow.analyze(graph(*nodes.toTypedArray(), edges = edges), 64,
                listOf(access), emptySet(), emptySet(), retW0SinkPcs = setOf(sinkPc))
        }
        val source = loadW(64, 8, 0, 0x84)
        val sourceOverwritten = analyze(listOf(source, movWZero(68, 8),
            subWImmediate(72, 0, 8, 100), ret(76)), source, 76)
        assertFalse(sourceOverwritten.complete)
        assertTrue(sourceOverwritten.observations.single().value is CodeValueUseValue.Unknown)

        val returnOverwritten = analyze(listOf(source, subWImmediate(68, 0, 8, 100),
            movWZero(72, 0), ret(76)), source, 76)
        assertFalse(returnOverwritten.complete)
        assertTrue(returnOverwritten.observations.single().value is CodeValueUseValue.Unknown)
    }

    @Test fun sourceBoundariesAcceptSixteenButNeverWitnessSeventeenth() {
        fun run(count: Int): CodeValueUseResult {
            val loads = (0 until count).map { load(64L + it * 4L, 1) }
            val sink = bl(64L + count * 4L)
            val all = loads + sink
            val edges = all.zipWithNext().associate { (left, right) ->
                left.record.textRelativePc().toBits() to listOf(right.record.textRelativePc().toBits())
            }
            return CodeValueUseShadow.analyze(graph(*all.toTypedArray(), edges = edges), 64,
                loads.mapIndexed { index, node -> source(node, index.toLong()) }, setOf(
                    sink.record.textRelativePc().toBits()), emptySet())
        }
        assertTrue(run(16).observations.single().value is CodeValueUseValue.Token)
        val over = run(17)
        assertTrue(over.frontiers.any { it.reason == CodeValueUseFrontierReason.SOURCE_LIMIT })
        assertTrue(over.observations.single().value is CodeValueUseValue.Unknown)
    }

    @Test fun seventeenthConflictingSourceCannotHideBehindTheLimit() {
        val sourceNode = load(64, 0, imageOffset = 1_600)
        val unrelated = (0 until 15).map { index ->
            load(100L + index * 4L, 2, imageOffset = 1_000L + index * 4L)
        }
        val sink = ret(68)
        val graph = graph(*((listOf(sourceNode, sink) + unrelated).toTypedArray()),
            edges = mapOf(64L to listOf(68L)))
        val supplied = (unrelated.map { source(it) } + source(sourceNode)).toMutableList()
        supplied += CodeFixedObservation(CodeFixedNode(record(64, 1_600, 9,
            insn(64, Aarch64Instruction.Mnemonic.LDR, reg(1), memory(reg(20), 0))),
            emptyList()), 8, 8, MemoryDirection.READ, 4, emptyList())
        val result = CodeValueUseShadow.analyze(graph, 64, supplied, emptySet(), setOf(68))
        assertTrue(result.frontiers.any { it.reason == CodeValueUseFrontierReason.SOURCE_LIMIT })
        assertTrue(result.observations.single().value is CodeValueUseValue.Unknown)
    }

    @Test fun sinkBoundariesReturnAtMostSixteenAndNameSeventeenth() {
        fun run(count: Int): CodeValueUseResult {
            val sourceNode = load(64, 0)
            val sinks = (0 until count).map { ret(68L + it * 4L) }
            val all = listOf(sourceNode) + sinks
            val edges = all.zipWithNext().associate { (left, right) ->
                left.record.textRelativePc().toBits() to listOf(right.record.textRelativePc().toBits())
            }
            return CodeValueUseShadow.analyze(graph(*all.toTypedArray(), edges = edges), 64,
                listOf(source(sourceNode)), emptySet(), sinks.map {
                    it.record.textRelativePc().toBits()
                }.toSet())
        }
        assertEquals(16, run(16).observations.size)
        val over = run(17)
        assertEquals(16, over.observations.size)
        assertTrue(over.frontiers.any { it.reason == CodeValueUseFrontierReason.SINK_LIMIT })
    }

    @Test fun duplicateAndConflictingPhysicalSourcesProduceNoChosenToken() {
        val node = load(64, 0, imageOffset = 1_024)
        val sink = ret(68)
        val graph = graph(node, sink, edges = mapOf(64L to listOf(68L)))
        val duplicate = CodeValueUseShadow.analyze(graph, 64,
            listOf(source(node), source(node)), emptySet(), setOf(68))
        assertTrue(duplicate.frontiers.any {
            it.reason == CodeValueUseFrontierReason.DUPLICATE_SOURCE
        })
        assertTrue(duplicate.observations.single().value is CodeValueUseValue.Unknown)

        val baseInstruction = (node.record.decode() as CodeWordRecord.Decode.Recognized).instruction()
        val rawOnly = CodeFixedObservation(CodeFixedNode(record(64, 1_024, 7,
            baseInstruction), emptyList()), 0, 8, MemoryDirection.READ, 4, emptyList())
        val typedOnly = CodeFixedObservation(CodeFixedNode(record(64, 1_024, 1, insn(64,
            Aarch64Instruction.Mnemonic.LDR, reg(1), memory(reg(20), 0))), emptyList()),
            0, 8, MemoryDirection.READ, 4, emptyList())
        for (conflicting in listOf(rawOnly, typedOnly)) {
            val conflict = CodeValueUseShadow.analyze(graph, 64,
                listOf(source(node), conflicting), emptySet(), setOf(68))
            assertTrue(conflict.frontiers.any {
                it.reason == CodeValueUseFrontierReason.SOURCE_CONFLICT
            })
            assertTrue(conflict.observations.single().value is CodeValueUseValue.Unknown)
        }
    }

    @Test fun sourceMustMatchGraphIdentityAndBeX64LdrRead() {
        val node = load(64, 0)
        val sink = ret(68)
        val graph = graph(node, sink, edges = mapOf(64L to listOf(68L)))
        val wrongWidth = source(node).copy(widthBytes = 4)
        val result = CodeValueUseShadow.analyze(graph, 64, listOf(wrongWidth), emptySet(), setOf(68))
        assertTrue(result.frontiers.any { it.reason == CodeValueUseFrontierReason.INVALID_SOURCE })
        assertTrue(result.observations.single().value is CodeValueUseValue.Unknown)
    }

    @Test fun graphPhysicalKeyConflictCannotBeBypassedByOneMatchingNode() {
        val node = load(64, 0, imageOffset = 1_024)
        val conflictingGraphNode = load(68, 1, imageOffset = 1_024)
        val sink = ret(72)
        val graph = graph(node, conflictingGraphNode, sink, edges = mapOf(
            64L to listOf(72L)))
        val result = CodeValueUseShadow.analyze(graph, 64, listOf(source(node)),
            emptySet(), setOf(72))
        assertTrue(result.frontiers.any { it.reason == CodeValueUseFrontierReason.SOURCE_CONFLICT })
        assertTrue(result.observations.single().value is CodeValueUseValue.Unknown)
    }

    @Test fun branchJoinUnionsSameTokenProducersButRejectsDifferentTokens() {
        val sourceA = load(64, 2, imageOffset = 1_064)
        val split = preserve(68)
        val left = mov(72, 0, 2)
        val right = mov(76, 0, 2)
        val sink = ret(80)
        val graph = graph(sourceA, split, left, right, sink, edges = mapOf(
            64L to listOf(68L), 68L to listOf(72L, 76L), 72L to listOf(80L),
            76L to listOf(80L)))
        val same = CodeValueUseShadow.analyze(graph, 64, listOf(source(sourceA)), emptySet(), setOf(80))
        val token = assertInstanceOf(CodeValueUseValue.Token::class.java,
            same.observations.single().value).token
        assertEquals(listOf(64L, 72L, 76L), token.producerPcs)

        val sourceB = load(76, 0, imageOffset = 2_076)
        val conflictGraph = graph(sourceA, split, left, sourceB, sink, edges = mapOf(
            64L to listOf(68L), 68L to listOf(72L, 76L), 72L to listOf(80L),
            76L to listOf(80L)))
        val different = CodeValueUseShadow.analyze(conflictGraph, 64,
            listOf(source(sourceA), source(sourceB, 8)), emptySet(), setOf(80))
        assertTrue(different.observations.single().value is CodeValueUseValue.Unknown)
        assertTrue(different.frontiers.any { it.reason == CodeValueUseFrontierReason.JOIN_CONFLICT })
    }

    @Test fun producerLimitZeroOneSixteenAndSeventeenFailClosed() {
        fun run(copyCount: Int, limit: Int): CodeValueUseResult {
            val sourceNode = load(64, 0)
            val copies = (0 until copyCount).map { index ->
                mov(68L + index * 4L, if (index % 2 == 0) 1 else 0, if (index % 2 == 0) 0 else 1)
            }
            val sink = ret(68L + copyCount * 4L)
            val all = listOf(sourceNode) + copies + sink
            val edges = all.zipWithNext().associate { (left, right) ->
                left.record.textRelativePc().toBits() to listOf(right.record.textRelativePc().toBits())
            }
            return CodeValueUseShadow.analyze(graph(*all.toTypedArray(), edges = edges), 64,
                listOf(source(sourceNode)), emptySet(), setOf(sink.record.textRelativePc().toBits()),
                CodeFixedBudgetLedger(provenanceLimit = limit))
        }
        assertTrue(run(0, 0).observations.single().value is CodeValueUseValue.Unknown)
        assertTrue(run(0, 1).observations.single().value is CodeValueUseValue.Token)
        assertTrue(run(15, 16).observations.single().value is CodeValueUseValue.Token)
        val over = run(16, 17)
        assertTrue(over.observations.single().value is CodeValueUseValue.Unknown)
        assertTrue(over.frontiers.any { it.reason == CodeValueUseFrontierReason.PRODUCER_BUDGET })
        assertFalse(over.complete)
    }

    @Test fun narrowLoadPairAndWritebackOverwriteTokens() {
        fun observed(nodes: List<CodeFixedNode>, sourceNode: CodeFixedNode,
            sinkPc: Long): CodeValueUseValue {
            val edges = nodes.zipWithNext().associate { (left, right) ->
                left.record.textRelativePc().toBits() to listOf(right.record.textRelativePc().toBits())
            }
            return CodeValueUseShadow.analyze(graph(*nodes.toTypedArray(), edges = edges), 64,
                listOf(source(sourceNode)), emptySet(), setOf(sinkPc)).observations.single().value
        }
        val sourceX1 = load(64, 1)
        assertTrue(observed(listOf(sourceX1, movWZero(68, 1), mov(72, 0, 1), ret(76)),
            sourceX1, 76) is CodeValueUseValue.Unknown)
        assertTrue(observed(listOf(sourceX1, load(68, 1), mov(72, 0, 1), ret(76)),
            sourceX1, 76) is CodeValueUseValue.Unknown)
        assertTrue(observed(listOf(sourceX1, loadPair(68, 1, 2, 3), mov(72, 0, 1), ret(76)),
            sourceX1, 76) is CodeValueUseValue.Unknown)

        val sourceX2 = load(64, 2)
        assertTrue(observed(listOf(sourceX2, strPreIndex(68, 0, 2, -16),
            mov(72, 0, 2), ret(76)), sourceX2, 76) is CodeValueUseValue.Unknown)
    }

    @Test fun callObservesX1BeforeClobberAndPreservesX19AcrossReturnEdge() {
        val x1Source = load(64, 1)
        val call = bl(68)
        val after = mov(72, 0, 1)
        val ret = ret(76)
        val firstGraph = graph(x1Source, call, after, ret, edges = mapOf(
            64L to listOf(68L), 68L to listOf(72L), 72L to listOf(76L)))
        val first = CodeValueUseShadow.analyze(firstGraph, 64, listOf(source(x1Source)),
            setOf(68), setOf(76))
        assertTrue(first.observations[0].value is CodeValueUseValue.Token)
        assertEquals(CodeValueUseValue.Unknown(setOf(CodeValueUseUnknownReason.CALL_CLOBBER)),
            first.observations[1].value)

        val x19Source = load(64, 19)
        val secondGraph = graph(x19Source, call, mov(72, 0, 19), ret, edges = mapOf(
            64L to listOf(68L), 68L to listOf(72L), 72L to listOf(76L)))
        val second = CodeValueUseShadow.analyze(secondGraph, 64, listOf(source(x19Source)),
            emptySet(), setOf(76))
        assertTrue(second.observations.single().value is CodeValueUseValue.Token)
    }

    @Test fun unknownEffectsAndMissingEdgesRemainNamedUnknownFrontiers() {
        val sourceNode = load(64, 0)
        val other = CodeFixedNode(CodeWordRecord(UInt64.fromBits(68), UInt64.fromBits(68), 0,
            CodeWordRecord.Decode.Other()), listOf(CodeFixedEdge(500, CodeFixedEdgeKind.UNKNOWN_FALLTHROUGH)))
        val sink = ret(72)
        val graph = graph(sourceNode, other, sink, edges = mapOf(
            64L to listOf(68L), 68L to listOf(72L, 500L)))
        val result = CodeValueUseShadow.analyze(graph, 64, listOf(source(sourceNode)),
            emptySet(), setOf(72))
        assertTrue(result.observations.single().value is CodeValueUseValue.Unknown)
        assertTrue(result.frontiers.any { it.reason == CodeValueUseFrontierReason.UNKNOWN_EFFECT })
        assertTrue(result.frontiers.any {
            it.reason == CodeValueUseFrontierReason.SUCCESSOR_NOT_IN_GRAPH
        })
    }

    @Test fun invalidAndUnreachableSinksAreUnknownRatherThanPositiveWitnesses() {
        val sourceNode = load(64, 0)
        val wrongSink = preserve(68)
        val unreachable = ret(72)
        val graph = graph(sourceNode, wrongSink, unreachable, edges = mapOf(64L to listOf(68L)))
        val result = CodeValueUseShadow.analyze(graph, 64, listOf(source(sourceNode)),
            setOf(68), setOf(72))
        assertEquals(CodeValueUseValue.Unknown(setOf(CodeValueUseUnknownReason.INVALID_SINK)),
            result.observations[0].value)
        assertEquals(CodeValueUseValue.Unknown(setOf(CodeValueUseUnknownReason.NOT_REACHABLE)),
            result.observations[1].value)
    }

    @Test fun loopConvergesAndStateAndObservationBudgetsFailClosed() {
        val sourceNode = load(64, 0)
        val loop = preserve(68)
        val sink = ret(72)
        val graph = graph(sourceNode, loop, sink, edges = mapOf(
            64L to listOf(68L), 68L to listOf(68L, 72L)))
        val sharedLedger = CodeFixedBudgetLedger()
        assertTrue(sharedLedger.takeNode())
        assertTrue(sharedLedger.takeEdge())
        val normal = CodeValueUseShadow.analyze(graph, 64, listOf(source(sourceNode)),
            emptySet(), setOf(72), sharedLedger)
        assertTrue(normal.observations.single().value is CodeValueUseValue.Token)
        assertEquals(1, sharedLedger.nodes)
        assertEquals(1, sharedLedger.edges)

        val stateLimited = CodeValueUseShadow.analyze(graph, 64, listOf(source(sourceNode)),
            emptySet(), setOf(72), CodeFixedBudgetLedger(stateChangeLimit = 1))
        assertEquals(CodeValueUseValue.Unknown(setOf(CodeValueUseUnknownReason.STATE_BUDGET)),
            stateLimited.observations.single().value)
        val observationLimited = CodeValueUseShadow.analyze(graph, 64, listOf(source(sourceNode)),
            emptySet(), setOf(72), CodeFixedBudgetLedger(observationLimit = 0))
        assertEquals(CodeValueUseValue.Unknown(setOf(CodeValueUseUnknownReason.OBSERVATION_BUDGET)),
            observationLimited.observations.single().value)
    }

    @Test fun cancellationPropagatesWithoutReturningPartialWitnesses() {
        val sourceNode = load(64, 0)
        val graph = graph(sourceNode, ret(68), edges = mapOf(64L to listOf(68L)))
        var checks = 0
        assertThrows(OperationStop::class.java) {
            CodeValueUseShadow.analyze(graph, 64, listOf(source(sourceNode)), emptySet(), setOf(68),
                checkpoint = {
                    if (++checks == 2) throw OperationStop(CancellationReason.CALLER_REQUEST)
                })
        }
    }

    @Test fun g8bPackedModeClassifiesDistinctSignedAndZeroExtendedSourcesAndConstantReturn() {
        val mrs = mrsSp(64, 8)
        val split = preserve(68)
        val low = loadW(72, 9, 8, 1564)
        val high = loadSignedW(76, 8, 8, 1560)
        val pack = orrLsl32(80, 0, 8, 9)
        val packedRet = ret(84)
        val constant = movn(88, 0, 21)
        val constantRet = ret(92)
        val cfg = graph(mrs, split, low, high, pack, packedRet, constant, constantRet,
            edges = mapOf(64L to listOf(68L), 68L to listOf(72L, 88L),
                72L to listOf(76L), 76L to listOf(80L), 80L to listOf(84L),
                88L to listOf(92L)))
        val result = CodeValueUseShadow.analyzePackedWitness(cfg, 64)

        assertTrue(result.graphComplete)
        assertTrue(result.taskFlowComplete)
        assertTrue(result.valueFlowComplete, result.frontiers.toString())
        assertTrue(result.complete)
        assertEquals(listOf(84L, 92L), result.observations.map { it.pc })
        val packed = assertInstanceOf(CodeValueUseValue.PackedTwoSources::class.java,
            result.observations[0].value).packed
        assertEquals(CodeValueExtension.SIGN_EXTEND_32, packed.unshiftedSigned.extension)
        assertEquals(CodeValueExtension.ZERO_EXTEND_32, packed.shiftedZeroExtended.extension)
        assertEquals(1560, packed.unshiftedSigned.effectiveDisplacement)
        assertEquals(1564, packed.shiftedZeroExtended.effectiveDisplacement)
        assertNotEquals(packed.unshiftedSigned.imageOffset,
            packed.shiftedZeroExtended.imageOffset)
        assertEquals(8, packed.unshiftedInputRegister)
        assertEquals(9, packed.shiftedInputRegister)
        assertEquals(80, packed.orrPc)
        assertEquals(32, packed.shift)
        assertEquals(CodeValueUseValue.KnownConstant(-22), result.observations[1].value)
    }

    @Test fun g8bPackedModeRejectsZeroReturnsAndAllConstantReturns() {
        val noRetGraph = graph(preserve(64), edges = emptyMap())
        val noRet = CodeValueUseShadow.analyzePackedWitness(noRetGraph, 64)
        assertTrue(noRet.observations.isEmpty())
        assertFalse(noRet.valueFlowComplete)
        assertFalse(noRet.complete)

        val constant = movn(64, 0, 21)
        val ret = ret(68)
        val constantGraph = graph(constant, ret, edges = mapOf(64L to listOf(68L)))
        val allConstant = CodeValueUseShadow.analyzePackedWitness(constantGraph, 64)
        assertEquals(CodeValueUseValue.KnownConstant(-22),
            allConstant.observations.single().value)
        assertFalse(allConstant.valueFlowComplete)
        assertFalse(allConstant.complete)
    }

    @Test fun g8bPackedModeRejectsSourceOverwriteAndSamePhysicalInputs() {
        val mrs = mrsSp(64, 8)
        val low = loadW(68, 9, 8, 1564)
        val high = loadSignedW(72, 8, 8, 1560)
        val overwrite = movn(76, 9, 0)
        val pack = orrLsl32(80, 0, 8, 9)
        val ret = ret(84)
        val nodes = listOf(mrs, low, high, overwrite, pack, ret)
        val edges = nodes.zipWithNext().associate { (left, right) ->
            left.record.textRelativePc().toBits() to
                listOf(right.record.textRelativePc().toBits())
        }
        val cfg = graph(*nodes.toTypedArray(), edges = edges)
        val overwritten = CodeValueUseShadow.analyzePackedWitness(cfg, 64)
        assertTrue(overwritten.observations.single().value is CodeValueUseValue.Unknown)
        assertFalse(overwritten.complete)

        val signed = loadSignedW(68, 8, 8, 1560, imageOffset = 1_000)
        val zero = loadW(72, 9, 8, 1564).let { node ->
            node.copy(record = CodeWordRecord(node.record.textRelativePc(),
                UInt64.fromBits(1_000), node.record.encodedWordLeBits(), node.record.decode()))
        }
        val physicalNodes = listOf(mrs, signed, zero, pack, ret)
        val physicalEdges = physicalNodes.zipWithNext().associate { (left, right) ->
            left.record.textRelativePc().toBits() to
                listOf(right.record.textRelativePc().toBits())
        }
        val physicalCfg = graph(*physicalNodes.toTypedArray(), edges = physicalEdges)
        val samePhysical = CodeValueUseShadow.analyzePackedWitness(physicalCfg, 64)
        assertTrue(samePhysical.observations.single().value is CodeValueUseValue.Unknown)
        assertFalse(samePhysical.complete)
    }

    @Test fun g8bPackedWrapperSharesGraphTaskAndValueObservationBudget() {
        fun run(observationLimit: Int): CodePackedReturnResult {
            val nodes = listOf(mrsSp(64, 8), loadW(68, 9, 8, 1564),
                loadSignedW(72, 8, 8, 1560), orrLsl32(76, 0, 8, 9), ret(80))
            val ledger = CodeFixedBudgetLedger(observationLimit = observationLimit)
            val cfg = CodeControlFlow.buildFixedPoint(64, 84, 64, ledger) { pc, _ ->
                nodes.single { it.record.textRelativePc().toBits() == pc }.record
            }
            return CodeValueUseShadow.analyzePackedWitness(cfg, 64, ledger)
        }

        val exact = run(3)
        assertTrue(exact.complete, exact.frontiers.toString())
        val maxPlusOne = run(2)
        assertFalse(maxPlusOne.valueFlowComplete)
        assertFalse(maxPlusOne.complete)
        assertTrue(maxPlusOne.frontiers.any {
            it.reason == CodeValueUseFrontierReason.OBSERVATION_BUDGET
        })
        assertEquals(CodeValueUseValue.Unknown(
            setOf(CodeValueUseUnknownReason.OBSERVATION_BUDGET)),
            maxPlusOne.observations.single().value)
    }

    @Test fun g8bPackedModeEnumeratesThirdReturnAndRejectsUnknownKind() {
        val mrs = mrsSp(64, 8)
        val split = preserve(68)
        val low = loadW(72, 9, 8, 1564)
        val high = loadSignedW(76, 8, 8, 1560)
        val pack = orrLsl32(80, 0, 8, 9)
        val packedRet = ret(84)
        val constant = movn(88, 0, 21)
        val constantRet = ret(92)
        val unknownPath = preserve(96)
        val thirdRet = ret(100)
        val cfg = graph(mrs, split, low, high, pack, packedRet, constant, constantRet,
            unknownPath, thirdRet, edges = mapOf(64L to listOf(68L),
                68L to listOf(72L, 88L, 96L), 72L to listOf(76L), 76L to listOf(80L),
                80L to listOf(84L), 88L to listOf(92L), 96L to listOf(100L)))
        val result = CodeValueUseShadow.analyzePackedWitness(cfg, 64)
        assertEquals(listOf(84L, 92L, 100L), result.observations.map { it.pc })
        assertTrue(result.observations[0].value is CodeValueUseValue.PackedTwoSources)
        assertTrue(result.observations[1].value is CodeValueUseValue.KnownConstant)
        assertTrue(result.observations[2].value is CodeValueUseValue.Unknown)
        assertFalse(result.valueFlowComplete)
        assertFalse(result.complete)
    }

    @Test fun g8bLocalPackedValueCannotOverrideIncompleteTaskAndHiddenGraphFrontier() {
        val nodes = listOf(mrsSp(64, 8), loadW(68, 9, 8, 1564),
            loadSignedW(72, 8, 8, 1560), orrLsl32(76, 0, 8, 9), ret(80))
        val edges = nodes.zipWithNext().associate { (left, right) ->
            left.record.textRelativePc().toBits() to
                listOf(right.record.textRelativePc().toBits())
        }
        val hidden = (0 until 33).map { index -> CodeFixedFrontier(
            CodeFixedFrontierReason.UNKNOWN_EFFECT, 1_000L + index * 4L, index)
        }
        val cfg = graph(*nodes.toTypedArray(), edges = edges).copy(frontiers = hidden,
            complete = false)
        val result = CodeValueUseShadow.analyzePackedWitness(cfg, 64)
        assertTrue(result.observations.single().value is CodeValueUseValue.PackedTwoSources)
        assertFalse(result.graphComplete)
        assertFalse(result.taskFlowComplete)
        assertTrue(result.valueFlowComplete)
        assertFalse(result.complete)
        assertEquals(CodeFixedBudgets.DIAGNOSTIC_LIMIT, result.frontiers.size)
    }

    private fun graph(vararg nodes: CodeFixedNode, edges: Map<Long, List<Long>>):
        CodeFixedControlFlowGraph {
        val byPc = nodes.associateBy { it.record.textRelativePc().toBits() }.mapValues { (pc, node) ->
            val explicit = edges[pc]
            if (explicit == null) node else node.copy(successors = explicit.map {
                CodeFixedEdge(it, CodeFixedEdgeKind.PROVEN)
            })
        }
        return CodeFixedControlFlowGraph(byPc, emptyList(), true)
    }

    private fun source(node: CodeFixedNode, displacement: Long = 0, origin: Long = 4) =
        CodeFixedObservation(node, displacement, 8, MemoryDirection.READ, origin, emptyList())

    private fun load(pc: Long, destination: Int, imageOffset: Long = pc): CodeFixedNode =
        CodeFixedNode(record(pc, imageOffset, 1, insn(pc, Aarch64Instruction.Mnemonic.LDR,
            reg(destination), memory(reg(20), 0))), emptyList())

    private fun loadW(pc: Long, destination: Int, base: Int, displacement: Int): CodeFixedNode {
        require(displacement % 4 == 0 && displacement / 4 in 0..0xfff)
        val word = (0xb9400000L or ((displacement / 4).toLong() shl 10) or
            (base.toLong() shl 5) or destination.toLong()).toInt()
        return CodeFixedNode(record(pc, pc, word, insn(pc, Aarch64Instruction.Mnemonic.LDR,
            reg(destination, Aarch64Instruction.Width.W32), memory(reg(base), displacement.toLong()))),
            emptyList())
    }

    private fun loadSignedW(pc: Long, destination: Int, base: Int, displacement: Int,
        imageOffset: Long = pc): CodeFixedNode {
        require(displacement % 4 == 0 && displacement / 4 in 0..0xfff)
        val word = (0xb9800000L or ((displacement / 4).toLong() shl 10) or
            (base.toLong() shl 5) or destination.toLong()).toInt()
        return CodeFixedNode(record(pc, imageOffset, word,
            insn(pc, Aarch64Instruction.Mnemonic.LDRSW, reg(destination),
                memory(reg(base), displacement.toLong()))), emptyList())
    }

    private fun mrsSp(pc: Long, destination: Int): CodeFixedNode = CodeFixedNode(record(pc, pc,
        0xd5384100.toInt() or destination, insn(pc, Aarch64Instruction.Mnemonic.MRS,
            reg(destination), Aarch64Instruction.SystemRegister(
                Aarch64Instruction.SystemRegisterName.SP_EL0))), emptyList())

    private fun orrLsl32(pc: Long, destination: Int, left: Int, right: Int): CodeFixedNode {
        val shifted = Aarch64Instruction.Register(right, Aarch64Instruction.Width.X64,
            Aarch64Instruction.Role.GENERAL,
            Aarch64Instruction.Shift(Aarch64Instruction.ShiftKind.LSL, 32),
            Aarch64Instruction.Extend.none())
        val word = (0xaa008000L or (right.toLong() shl 16) or
            (left.toLong() shl 5) or destination.toLong()).toInt()
        return CodeFixedNode(record(pc, pc, word, insn(pc, Aarch64Instruction.Mnemonic.ORR,
            reg(destination), reg(left), shifted)), emptyList())
    }

    private fun movn(pc: Long, destination: Int, immediate: Int): CodeFixedNode {
        val word = (0x92800000L or (immediate.toLong() shl 5) or destination.toLong()).toInt()
        return CodeFixedNode(record(pc, pc, word, insn(pc, Aarch64Instruction.Mnemonic.MOVN,
            reg(destination), Aarch64Instruction.MoveWideImmediate(immediate, 0))), emptyList())
    }

    private fun subWImmediate(pc: Long, destination: Int, source: Int, immediate: Int,
        shifted: Boolean = false): CodeFixedNode {
        require(immediate in 0..0xfff)
        val word = (0x51000000L or (if (shifted) 1L shl 22 else 0L) or
            (immediate.toLong() shl 10) or (source.toLong() shl 5) or destination.toLong()).toInt()
        return CodeFixedNode(record(pc, pc, word, insn(pc, Aarch64Instruction.Mnemonic.SUB,
            reg(destination, Aarch64Instruction.Width.W32),
            reg(source, Aarch64Instruction.Width.W32), Aarch64Instruction.Immediate(immediate.toLong()))),
            emptyList())
    }

    private fun mov(pc: Long, destination: Int, source: Int): CodeFixedNode = CodeFixedNode(
        record(pc, pc, 1, insn(pc, Aarch64Instruction.Mnemonic.MOV,
            reg(destination), reg(source))), emptyList())

    private fun movWZero(pc: Long, destination: Int): CodeFixedNode = CodeFixedNode(
        record(pc, pc, 0x2a1f03e0 or destination, insn(pc, Aarch64Instruction.Mnemonic.MOV,
            reg(destination, Aarch64Instruction.Width.W32), zero(Aarch64Instruction.Width.W32))),
        emptyList())

    private fun preserve(pc: Long): CodeFixedNode = CodeFixedNode(record(pc, pc,
        0xd5033bbf.toInt(), insn(pc, Aarch64Instruction.Mnemonic.DMB,
            Aarch64Instruction.Immediate(11))), emptyList())

    private fun bl(pc: Long): CodeFixedNode {
        val target = 1_000L
        val delta = target - pc
        require(delta % 4L == 0L && delta / 4L in -0x0200_0000L..0x01ff_ffffL)
        val word = (0x9400_0000L or (delta / 4L and 0x03ff_ffffL)).toInt()
        return CodeFixedNode(record(pc, pc, word, insn(pc, Aarch64Instruction.Mnemonic.BL,
            Aarch64Instruction.PcTarget(UInt64.fromBits(target)))), emptyList())
    }

    private fun ret(pc: Long): CodeFixedNode = CodeFixedNode(record(pc, pc, 0xd65f03c0.toInt(),
        insn(pc, Aarch64Instruction.Mnemonic.RET, reg(30))), emptyList())

    private fun loadPair(pc: Long, first: Int, second: Int, base: Int): CodeFixedNode {
        val word = (0xa9400000L or (second.toLong() shl 10) or
            (base.toLong() shl 5) or first.toLong()).toInt()
        return CodeFixedNode(record(pc, pc, word, insn(pc, Aarch64Instruction.Mnemonic.LDP,
            reg(first), reg(second), memory(reg(base), 0))), emptyList())
    }

    private fun strPreIndex(pc: Long, value: Int, base: Int, displacement: Int): CodeFixedNode {
        val word = (0xb8000c00L or ((displacement and 0x1ff).toLong() shl 12) or
            (base.toLong() shl 5) or value.toLong()).toInt()
        return CodeFixedNode(record(pc, pc, word, insn(pc, Aarch64Instruction.Mnemonic.STR,
            reg(value, Aarch64Instruction.Width.W32), memory(reg(base), displacement.toLong(),
                Aarch64Instruction.Addressing.PRE_INDEX, true))), emptyList())
    }

    private fun record(pc: Long, imageOffset: Long, word: Int,
        instruction: Aarch64Instruction) = CodeWordRecord(UInt64.fromBits(pc),
        UInt64.fromBits(imageOffset), word, CodeWordRecord.Decode.Recognized(instruction))

    private fun insn(pc: Long, mnemonic: Aarch64Instruction.Mnemonic,
        vararg operands: Aarch64Instruction.Operand) = Aarch64Instruction(
        UInt64.fromBits(pc), mnemonic, operands.toList())

    private fun reg(number: Int, width: Aarch64Instruction.Width = Aarch64Instruction.Width.X64) =
        Aarch64Instruction.Register(number, width, Aarch64Instruction.Role.GENERAL,
            Aarch64Instruction.Shift.none(), Aarch64Instruction.Extend.none())

    private fun zero(width: Aarch64Instruction.Width) = Aarch64Instruction.Register(31, width,
        Aarch64Instruction.Role.ZERO, Aarch64Instruction.Shift.none(),
        Aarch64Instruction.Extend.none())

    private fun memory(base: Aarch64Instruction.Register, displacement: Long,
        addressing: Aarch64Instruction.Addressing = Aarch64Instruction.Addressing.OFFSET,
        writeback: Boolean = false) = Aarch64Instruction.Memory(base, Optional.empty(),
        displacement, addressing, writeback)
}
