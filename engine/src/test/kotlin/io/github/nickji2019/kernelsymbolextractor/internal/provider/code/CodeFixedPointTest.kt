package io.github.nickji2019.kernelsymbolextractor.internal.provider.code

import io.github.nickji2019.kernelsymbolextractor.api.UInt64
import io.github.nickji2019.kernelsymbolextractor.api.code.Aarch64Instruction
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord
import java.util.Optional
import java.util.concurrent.CancellationException
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class CodeFixedPointTest {
    @Test fun censusWordBudgetHasZeroOneMaxAndMaxPlusOneBoundaries() {
        assertFalse(CodeFixedBudgetLedger(censusWordLimit = 0).takeCensusWord())
        val one = CodeFixedBudgetLedger(censusWordLimit = 1)
        assertTrue(one.takeCensusWord())
        assertFalse(one.takeCensusWord())
        val maximum = CodeFixedBudgetLedger()
        repeat(CodeFixedBudgets.CENSUS_WORD_LIMIT) { assertTrue(maximum.takeCensusWord()) }
        assertEquals(CodeFixedBudgets.CENSUS_WORD_LIMIT, maximum.censusWords)
        assertFalse(maximum.takeCensusWord())
    }

    @Test fun entryX0TaskBaseIsExplicitAndDistinctFromSpEl0() {
        val records = mapOf(
            64L to record(64, 0xb9408408.toInt(), insn(64, Aarch64Instruction.Mnemonic.LDR,
                reg(8, Aarch64Instruction.Width.W32), memory(reg(0), 0x84))),
            68L to ret(68))
        val disabledLedger = CodeFixedBudgetLedger()
        val disabled = CodeTaskDataflow.analyzeFixedPoint(graph(64, 72, records, disabledLedger),
            64, disabledLedger)
        assertTrue(disabled.observations.isEmpty())

        val enabledLedger = CodeFixedBudgetLedger()
        val enabled = CodeTaskDataflow.analyzeFixedPoint(graph(64, 72, records, enabledLedger),
            64, enabledLedger, entryX0TaskBase = true)
        val access = enabled.observations.single()
        assertEquals(0x84L, access.displacement)
        assertEquals(CodeTaskBaseSourceKind.ENTRY_X0, access.taskBaseSourceKind)
        assertEquals(64L, access.taskBaseOriginPc)
        assertEquals(listOf(64L), access.producerPcs)
    }

    @Test fun boundedTraceUsesFinalJoinStateWithoutChangingResultsOrLedgerCounts() {
        val x0 = reg(0); val x1 = reg(1); val x2 = reg(2)
        val records = mapOf(
            64L to record(64, 0xd5384100.toInt(), insn(64, Aarch64Instruction.Mnemonic.MRS,
                x0, Aarch64Instruction.SystemRegister(Aarch64Instruction.SystemRegisterName.SP_EL0))),
            68L to record(68, 0xb4000041.toInt(), insn(68, Aarch64Instruction.Mnemonic.CBZ,
                x1, Aarch64Instruction.PcTarget(UInt64.fromBits(76)))),
            72L to record(72, 0x91002000.toInt(), insn(72, Aarch64Instruction.Mnemonic.ADD,
                x0, x0, Aarch64Instruction.Immediate(8))),
            76L to record(76, 0xaa0003e2.toInt(), insn(76, Aarch64Instruction.Mnemonic.MOV,
                x2, x0)),
            80L to ret(80),
        )
        fun run(): Pair<CodeFixedDataflowResult, CodeFixedBudgetLedger> {
            val ledger = CodeFixedBudgetLedger()
            val cfg = graph(64, 84, records, ledger)
            val result = CodeTaskDataflow.analyzeFixedPoint(cfg, 64, ledger)
            return result to ledger
        }
        val (plain, plainLedger) = run()
        val traceLedger = CodeFixedBudgetLedger()
        val traceGraph = graph(64, 84, records, traceLedger)
        val traced = CodeTaskDataflow.analyzeFixedPointWithTrace(traceGraph, 64, traceLedger, {},
            mapOf(76L to setOf(0, 2)))
        val snapshot = traced.snapshots.single()
        assertEquals(CodeFixedTraceNodeStatus.PROCESSED, snapshot.status)
        assertEquals(CodeFixedTraceValue.Unknown(setOf(CodeFixedTraceUnknownReason.JOIN_CONFLICT)),
            snapshot.incoming.getValue(0))
        assertEquals(snapshot.incoming.getValue(0), snapshot.outgoing.getValue(0))
        assertEquals(snapshot.incoming.getValue(0), snapshot.outgoing.getValue(2))
        assertEquals(plain.observations, traced.dataflow.observations)
        assertEquals(plain.frontiers, traced.dataflow.frontiers)
        assertEquals(plain.complete, traced.dataflow.complete)
        assertEquals(listOf(plainLedger.nodes, plainLedger.edges, plainLedger.stateChanges,
            plainLedger.observations), listOf(traceLedger.nodes, traceLedger.edges,
            traceLedger.stateChanges, traceLedger.observations))
    }

    @Test fun traceValidatesBoundsAndDistinguishesMissingUnprocessedAndBudgetAbort() {
        val records = mapOf(64L to ret(64), 68L to ret(68))
        val graph = CodeFixedControlFlowGraph(records.mapValues { CodeFixedNode(it.value, emptyList()) },
            emptyList(), true)
        val normal = CodeTaskDataflow.analyzeFixedPointWithTrace(graph, 64,
            CodeFixedBudgetLedger(), {}, mapOf(64L to setOf(0), 68L to setOf(0),
                72L to setOf(0))).snapshots.associateBy { it.pc }
        assertEquals(CodeFixedTraceNodeStatus.PROCESSED, normal.getValue(64).status)
        assertEquals(CodeFixedTraceNodeStatus.NOT_PROCESSED, normal.getValue(68).status)
        assertEquals(CodeFixedTraceNodeStatus.NOT_IN_CFG, normal.getValue(72).status)

        val aborted = CodeTaskDataflow.analyzeFixedPointWithTrace(graph, 64,
            CodeFixedBudgetLedger(stateChangeLimit = 0), {}, mapOf(64L to setOf(0)))
        assertEquals(CodeFixedTraceNodeStatus.BUDGET_ABORTED, aborted.snapshots.single().status)
        assertTrue(aborted.dataflow.frontiers.any { it.reason == CodeFixedFrontierReason.STATE_BUDGET })

        fun rejected(watch: Map<Long, Set<Int>>) = assertThrows(IllegalArgumentException::class.java) {
            CodeTaskDataflow.analyzeFixedPointWithTrace(graph, 64, CodeFixedBudgetLedger(), {}, watch)
        }
        rejected(mapOf(65L to setOf(0)))
        rejected(mapOf(64L to setOf(31)))
        rejected(mapOf(64L to setOf(0, 1, 2, 3, 4)))
        rejected((0L until 33L).associate { it * 4L to emptySet() })
    }

    @Test fun reachableLoopConvergesAndEnumeratesOnlyTheStableTaskRelativeAccess() {
        val x0 = reg(0); val x1 = reg(1); val x2 = reg(2); val w3 = reg(3, Aarch64Instruction.Width.W32)
        val records = mapOf(
            64L to record(64, 0xd5384100.toInt(), insn(64, Aarch64Instruction.Mnemonic.MRS,
                x0, Aarch64Instruction.SystemRegister(Aarch64Instruction.SystemRegisterName.SP_EL0))),
            68L to record(68, 0x91008001.toInt(), insn(68, Aarch64Instruction.Mnemonic.ADD,
                x1, x0, Aarch64Instruction.Immediate(0x20))),
            72L to record(72, 0xb5ffffe2.toInt(), insn(72, Aarch64Instruction.Mnemonic.CBNZ,
                x2, Aarch64Instruction.PcTarget(UInt64.fromBits(68)))),
            76L to record(76, 0xb9400023.toInt(), insn(76, Aarch64Instruction.Mnemonic.LDR,
                w3, memory(x1, 0))),
            80L to ret(80),
        )
        val ledger = CodeFixedBudgetLedger()
        val graph = graph(64, 84, records, ledger)
        assertTrue(graph.complete, graph.frontiers.toString())
        assertEquals(listOf(68L, 76L), graph.nodes.getValue(72).successors.map { it.to })
        val result = CodeTaskDataflow.analyzeFixedPoint(graph, 64, ledger)
        assertFalse(result.complete)
        assertTrue(result.frontiers.any { it.reason == CodeFixedFrontierReason.JOIN_CONFLICT })
        val access = result.observations.single()
        assertEquals(0x20L, access.displacement)
        assertEquals(4, access.widthBytes)
        assertEquals(MemoryDirection.READ, access.direction)
        assertEquals(64L, access.taskBaseOriginPc)
        assertEquals(listOf(64L, 68L), access.producerPcs)
    }

    @Test fun mayReturnKeepsLocalEvidenceButCannotCompleteProofAndClobbersCallerSaved() {
        val x19 = reg(19); val w0 = reg(0, Aarch64Instruction.Width.W32)
        val records = mapOf(
            64L to record(64, 0xd5384113.toInt(), insn(64, Aarch64Instruction.Mnemonic.MRS,
                x19, Aarch64Instruction.SystemRegister(Aarch64Instruction.SystemRegisterName.SP_EL0))),
            68L to record(68, 0x94000021.toInt(), insn(68, Aarch64Instruction.Mnemonic.BL,
                Aarch64Instruction.PcTarget(UInt64.fromBits(200)))),
            72L to record(72, 0xb9400a60.toInt(), insn(72, Aarch64Instruction.Mnemonic.LDR,
                w0, memory(x19, 8))),
            76L to ret(76),
        )
        val ledger = CodeFixedBudgetLedger()
        val graph = graph(64, 80, records, ledger)
        assertFalse(graph.complete)
        assertEquals(CodeFixedEdgeKind.MAY_RETURN, graph.nodes.getValue(68).successors.single().kind)
        assertEquals(listOf(CodeFixedFrontierReason.MAY_RETURN), graph.frontiers.map { it.reason })
        val result = CodeTaskDataflow.analyzeFixedPoint(graph, 64, ledger)
        assertFalse(result.complete)
        assertEquals(8L, result.observations.single().displacement)
    }

    @Test fun g9aExactPrefixEffectsPreserveSourceKillAndKeepMayReturn() {
        val x1 = reg(1); val x2 = reg(2); val x29 = reg(29); val x30 = reg(30)
        val w3 = reg(3, Aarch64Instruction.Width.W32)
        val sp = special(31, Aarch64Instruction.Width.X64, Aarch64Instruction.Role.STACK_POINTER)
        val records = mapOf(
            64L to record(64, 0xd5384101.toInt(), insn(64, Aarch64Instruction.Mnemonic.MRS,
                x1, Aarch64Instruction.SystemRegister(Aarch64Instruction.SystemRegisterName.SP_EL0))),
            68L to record(68, 0xa9bf7bfd.toInt(), insn(68, Aarch64Instruction.Mnemonic.STP,
                x29, x30, memory(sp, -16, Aarch64Instruction.Addressing.PRE_INDEX, true))),
            72L to record(72, 0x910003fd.toInt(), insn(72, Aarch64Instruction.Mnemonic.MOV,
                x29, sp)),
            76L to record(76, 0x92407c22.toInt(), insn(76, Aarch64Instruction.Mnemonic.AND,
                x2, x1, Aarch64Instruction.Immediate(0xffff_ffffL))),
            80L to record(80, 0xb9400823.toInt(), insn(80, Aarch64Instruction.Mnemonic.LDR,
                w3, memory(x1, 8))),
            84L to record(84, 0x9400001d.toInt(), insn(84, Aarch64Instruction.Mnemonic.BL,
                Aarch64Instruction.PcTarget(UInt64.fromBits(200)))),
            88L to ret(88),
        )
        val ledger = CodeFixedBudgetLedger()
        val graph = graph(64, 92, records, ledger)
        assertEquals(CodeFixedEdgeKind.MAY_RETURN, graph.nodes.getValue(84).successors.single().kind)
        val result = CodeTaskDataflow.analyzeFixedPoint(graph, 64, ledger)
        val observation = result.observations.single()
        assertEquals(8L, observation.displacement)
        assertEquals(64L, observation.taskBaseOriginPc)
        assertEquals(listOf(64L), observation.producerPcs)
        assertFalse(result.complete)
        assertTrue(result.frontiers.any { it.reason == CodeFixedFrontierReason.MAY_RETURN })
    }

    @Test fun g9bTargetStopWitnessesExactIncomingX1AndIgnoresOnlyNonReturningGuardCall() {
        val witness = targetWitness(positiveTargetRecords())
        assertTrue(witness.witnessed, witness.toString())
        assertEquals(CodeTargetCallWitnessReason.WITNESSED, witness.reason)
        assertEquals(0x830L, witness.displacement)
        assertEquals(76L, witness.sourcePc)
        assertEquals(listOf(76L, 84L, 92L), witness.producerPcs)
        assertEquals(CodeTargetCallProducerChain.ViaMove(76, 84, 92), witness.chain)
        assertEquals(96L, witness.targetRecord?.textRelativePc()?.toBits())
        assertTrue(witness.structuralIssues.isEmpty())
        assertTrue(witness.solverIssues.isEmpty())
    }

    @Test fun g11cDirectAddWitnessesExactIncomingX1WithoutInventingMove() {
        val direct = positiveTargetRecords().toMutableMap().apply {
            this[84] = record(84, 0x911e4101.toInt(), insn(84,
                Aarch64Instruction.Mnemonic.ADD, reg(1), reg(8),
                Aarch64Instruction.Immediate(0x790)))
            this[92] = record(92, 0xd503245f.toInt(), insn(92,
                Aarch64Instruction.Mnemonic.BTI))
        }
        val witness = targetWitness(direct)
        assertTrue(witness.witnessed, witness.toString())
        assertEquals(0x790L, witness.displacement)
        assertEquals(listOf(76L, 84L), witness.producerPcs)
        assertEquals(CodeTargetCallProducerChain.DirectAdd(76, 84), witness.chain)
        assertEquals(listOf(76L, 84L, 96L), witness.selectedRecords.map {
            it.textRelativePc().toBits()
        })
        assertEquals(96L, witness.targetRecord?.textRelativePc()?.toBits())

        val alternateImmediate = positiveTargetRecords().toMutableMap().apply {
            this[84] = record(84, 0x9120c101.toInt(), insn(84,
                Aarch64Instruction.Mnemonic.ADD, reg(1), reg(8),
                Aarch64Instruction.Immediate(0x830)))
            this[92] = record(92, 0xd503245f.toInt(), insn(92,
                Aarch64Instruction.Mnemonic.BTI))
        }
        val alternateWitness = targetWitness(alternateImmediate)
        assertTrue(alternateWitness.witnessed, alternateWitness.toString())
        assertEquals(0x830L, alternateWitness.displacement)
        assertEquals(CodeTargetCallProducerChain.DirectAdd(76, 84), alternateWitness.chain)

        val wrongSource = direct.toMutableMap().apply {
            this[84] = record(84, 0x911e4121.toInt(), insn(84,
                Aarch64Instruction.Mnemonic.ADD, reg(1), reg(9),
                Aarch64Instruction.Immediate(0x790)))
        }
        assertFalse(targetWitness(wrongSource).witnessed)
        val overwritten = direct.toMutableMap().apply {
            this[92] = record(92, 0xaa0903e1.toInt(), insn(92,
                Aarch64Instruction.Mnemonic.MOV, reg(1), reg(9)))
        }
        assertFalse(targetWitness(overwritten).witnessed)
    }

    @Test fun g9bGuardReflowAndPriorCallCannotBeHiddenByOneSelectedPath() {
        val conflict = positiveTargetRecords().toMutableMap().apply {
            this[104] = record(104, 0xaa0903e1.toInt(), insn(104,
                Aarch64Instruction.Mnemonic.MOV, reg(1), reg(9)))
            this[108] = record(108, 0x17fffffd, insn(108,
                Aarch64Instruction.Mnemonic.B,
                Aarch64Instruction.PcTarget(UInt64.fromBits(96))))
        }
        val conflictWitness = targetWitness(conflict, end = 112)
        assertFalse(conflictWitness.witnessed)
        assertEquals(CodeTargetCallWitnessReason.SOLVER_INELIGIBLE, conflictWitness.reason)
        assertTrue(conflictWitness.solverIssues.any {
            it.reason == CodeFixedFrontierReason.JOIN_CONFLICT })

        val priorCall = positiveTargetRecords().toMutableMap().apply {
            this[88] = record(88, 0x9400001c.toInt(), insn(88,
                Aarch64Instruction.Mnemonic.BL,
                Aarch64Instruction.PcTarget(UInt64.fromBits(200))))
        }
        val callWitness = targetWitness(priorCall)
        assertFalse(callWitness.witnessed)
        assertEquals(CodeTargetCallWitnessReason.STRUCTURAL_INELIGIBLE, callWitness.reason)
        assertTrue(callWitness.structuralIssues.any {
            it.reason == CodeFixedFrontierReason.MAY_RETURN && it.pc == 88L })
    }

    @Test fun g9bSameNumericValueWithDifferentProducersDoesNotClaimTheApprovedChain() {
        val records = positiveTargetRecords().toMutableMap().apply {
            this[104] = record(104, 0x9120c108.toInt(), insn(104,
                Aarch64Instruction.Mnemonic.ADD, reg(8), reg(8),
                Aarch64Instruction.Immediate(0x830)))
            this[108] = record(108, 0xaa0803e1.toInt(), insn(108,
                Aarch64Instruction.Mnemonic.MOV, reg(1), reg(8)))
            this[112] = record(112, 0x17fffffc, insn(112,
                Aarch64Instruction.Mnemonic.B,
                Aarch64Instruction.PcTarget(UInt64.fromBits(96))))
        }
        val witness = targetWitness(records, end = 116)
        assertFalse(witness.witnessed)
        assertEquals(CodeTargetCallWitnessReason.PRODUCER_CHAIN_UNPROVEN, witness.reason)
        assertEquals(0x830L, witness.displacement)
        assertEquals(76L, witness.sourcePc)
        assertEquals(listOf(76L, 84L, 92L, 104L, 108L), witness.producerPcs)
        assertNull(witness.chain)
    }

    @Test fun g9bRawTypedContradictionsAndUncertainWordsFailClosed() {
        fun rejected(pc: Long, replacement: CodeWordRecord,
            expected: CodeTargetCallWitnessReason) {
            val records = positiveTargetRecords().toMutableMap().apply { this[pc] = replacement }
            val witness = targetWitness(records)
            assertFalse(witness.witnessed, "pc=$pc $witness")
            assertEquals(expected, witness.reason, "pc=$pc $witness")
        }
        rejected(76, record(76, 0xd5384109.toInt(), insn(76,
            Aarch64Instruction.Mnemonic.MRS, reg(8),
            Aarch64Instruction.SystemRegister(Aarch64Instruction.SystemRegisterName.SP_EL0))),
            CodeTargetCallWitnessReason.STRUCTURAL_INELIGIBLE)
        rejected(80, record(80, 0xb40000e8.toInt(), insn(80,
            Aarch64Instruction.Mnemonic.CBZ, reg(8),
            Aarch64Instruction.PcTarget(UInt64.fromBits(104)))),
            CodeTargetCallWitnessReason.STRUCTURAL_INELIGIBLE)
        rejected(92, record(92, 0xaa0903e1.toInt(), insn(92,
            Aarch64Instruction.Mnemonic.MOV, reg(1), reg(8))),
            CodeTargetCallWitnessReason.STRUCTURAL_INELIGIBLE)
        rejected(108, record(108, 0x17fffffb, insn(108,
            Aarch64Instruction.Mnemonic.B,
            Aarch64Instruction.PcTarget(UInt64.fromBits(100)))),
            CodeTargetCallWitnessReason.STRUCTURAL_INELIGIBLE)
        rejected(108, record(108, 0x54ffffc0, insn(108,
            Aarch64Instruction.Mnemonic.B_COND,
            Aarch64Instruction.PcTarget(UInt64.fromBits(100)))),
            CodeTargetCallWitnessReason.STRUCTURAL_INELIGIBLE)
        rejected(100, record(100, 0xd65f0000.toInt(), insn(100,
            Aarch64Instruction.Mnemonic.RET, reg(30))),
            CodeTargetCallWitnessReason.STRUCTURAL_INELIGIBLE)
        rejected(96, record(96, 0x94000019.toInt(), insn(96,
            Aarch64Instruction.Mnemonic.BL,
            Aarch64Instruction.PcTarget(UInt64.fromBits(200)))),
            CodeTargetCallWitnessReason.STRUCTURAL_INELIGIBLE)
        rejected(88, undecoded(88), CodeTargetCallWitnessReason.STRUCTURAL_INELIGIBLE)
        rejected(88, CodeWordRecord(UInt64.fromBits(88), UInt64.fromBits(88), 0,
            CodeWordRecord.Decode.Other()), CodeTargetCallWitnessReason.STRUCTURAL_INELIGIBLE)
    }

    @Test fun g9bRawControlCannotMasqueradeAsTypedFallthroughOrSkipTheMovProducer() {
        val x2 = reg(2); val x8 = reg(8)
        val typedStore = insn(88, Aarch64Instruction.Mnemonic.STLR, x2, memory(x8, 0))
        val disguised = listOf(
            0x14000002 to "B",
            0xb4000048.toInt() to "CBZ",
            0xd65f03c0.toInt() to "RET",
            0x9400001c.toInt() to "BL")
        for ((word, label) in disguised) {
            val records = positiveTargetRecords().toMutableMap().apply {
                this[88] = record(88, word, typedStore)
            }
            val witness = targetWitness(records)
            assertFalse(witness.witnessed, "$label $witness")
            assertEquals(CodeTargetCallWitnessReason.STRUCTURAL_INELIGIBLE,
                witness.reason, "$label $witness")
            assertTrue(witness.structuralIssues.any {
                it.reason == CodeFixedFrontierReason.UNKNOWN_EFFECT && it.pc == 88L
            }, "$label $witness")
        }
    }

    @Test fun g9bUncertifiedTypedEffectsAreRejectedEvenWhenTheyDoNotChangeX1() {
        val x2 = reg(2); val x8 = reg(8)
        val unsupported = listOf(
            0xf9400102.toInt() to insn(88, Aarch64Instruction.Mnemonic.LDR,
                x2, memory(x8, 0)),
            0xc89ffd02.toInt() to insn(88, Aarch64Instruction.Mnemonic.STLR,
                x2, memory(x8, 0)),
            0xf9000102.toInt() to insn(88, Aarch64Instruction.Mnemonic.STR,
                x2, memory(x8, 0)),
            0xd5384102.toInt() to insn(88, Aarch64Instruction.Mnemonic.MRS,
                x2, Aarch64Instruction.SystemRegister(
                    Aarch64Instruction.SystemRegisterName.OTHER)))
        for ((word, instruction) in unsupported) {
            val records = positiveTargetRecords().toMutableMap().apply {
                this[88] = record(88, word, instruction)
            }
            val witness = targetWitness(records)
            assertFalse(witness.witnessed, witness.toString())
            assertTrue(witness.structuralIssues.any {
                it.reason == CodeFixedFrontierReason.UNKNOWN_EFFECT && it.pc == 88L
            }, witness.toString())
        }
    }

    @Test fun g11bTargetMemoryEffectsDoNotCreateTaskObservationsOrUnknownBases() {
        val x1 = reg(1); val x8 = reg(8); val x18 = reg(18); val x19 = reg(19)
        val x29 = reg(29); val x30 = reg(30)
        val sp = special(31, Aarch64Instruction.Width.X64,
            Aarch64Instruction.Role.STACK_POINTER)
        val records = mapOf(
            64L to record(64, 0xd503245f.toInt(), insn(64, Aarch64Instruction.Mnemonic.BTI)),
            68L to record(68, 0xf800865e.toInt(), insn(68, Aarch64Instruction.Mnemonic.STR,
                x30, memory(x18, 8, Aarch64Instruction.Addressing.POST_INDEX, true))),
            72L to record(72, 0xa9be7bfd.toInt(), insn(72, Aarch64Instruction.Mnemonic.STP,
                x29, x30, memory(sp, -32, Aarch64Instruction.Addressing.PRE_INDEX, true))),
            76L to record(76, 0xf9000bf3.toInt(), insn(76, Aarch64Instruction.Mnemonic.STR,
                x19, memory(sp, 16))),
            80L to record(80, 0xd5384108.toInt(), insn(80, Aarch64Instruction.Mnemonic.MRS,
                x8, Aarch64Instruction.SystemRegister(Aarch64Instruction.SystemRegisterName.SP_EL0))),
            84L to record(84, 0xb4000fe8.toInt(), insn(84, Aarch64Instruction.Mnemonic.CBZ,
                x8, Aarch64Instruction.PcTarget(UInt64.fromBits(0x250)))),
            88L to record(88, 0x9120c108.toInt(), insn(88, Aarch64Instruction.Mnemonic.ADD,
                x8, x8, Aarch64Instruction.Immediate(0x830))),
            92L to record(92, 0xaa0803e1.toInt(), insn(92, Aarch64Instruction.Mnemonic.MOV,
                x1, x8)),
            96L to record(96, 0x9400001a.toInt(), insn(96, Aarch64Instruction.Mnemonic.BL,
                Aarch64Instruction.PcTarget(UInt64.fromBits(200)))),
            0x250L to record(0x250, 0xf9400bf3.toInt(), insn(0x250,
                Aarch64Instruction.Mnemonic.LDR, x19, memory(sp, 16))),
            0x254L to record(0x254, 0xf85f8e5e.toInt(), insn(0x254,
                Aarch64Instruction.Mnemonic.LDR, x30,
                memory(x18, -8, Aarch64Instruction.Addressing.PRE_INDEX, true))),
            0x258L to ret(0x258),
        )
        val ledger = CodeFixedBudgetLedger(observationLimit = 0)
        val witness = CodeTaskDataflow.analyzeTargetCallIncomingState(64, 0x25c, 64, 64, 96,
            ledger, {}) { pc, _ -> records.getValue(pc) }
        assertTrue(witness.witnessed, witness.toString())
        assertEquals(0, ledger.observations)
        assertTrue(witness.solverIssues.none {
            it.reason == CodeFixedFrontierReason.UNKNOWN_BASE ||
                it.reason == CodeFixedFrontierReason.OBSERVATION_BUDGET
        }, witness.toString())

        val forged = records.toMutableMap().apply {
            this[0x250] = record(0x250, 0xf9400ff3.toInt(), insn(0x250,
                Aarch64Instruction.Mnemonic.LDR, x19, memory(sp, 16)))
        }
        val rejected = CodeTaskDataflow.analyzeTargetCallIncomingState(64, 0x25c, 64, 64, 96,
            CodeFixedBudgetLedger(), {}) { pc, _ -> forged.getValue(pc) }
        assertFalse(rejected.witnessed)
        assertTrue(rejected.structuralIssues.any {
            it.reason == CodeFixedFrontierReason.UNKNOWN_EFFECT && it.pc == 0x250L
        }, rejected.toString())
    }

    @Test fun g9bUntruncatedEligibilityAndSharedBudgetBoundariesDenyEveryGap() {
        val noisy = LinkedHashMap<Long, CodeWordRecord>()
        repeat(CodeFixedBudgets.DIAGNOSTIC_LIMIT + 1) { index ->
            val pc = 64L + index * 4L
            noisy[pc] = CodeWordRecord(UInt64.fromBits(pc), UInt64.fromBits(pc), 0,
                CodeWordRecord.Decode.Other())
        }
        val targetPc = 64L + (CodeFixedBudgets.DIAGNOSTIC_LIMIT + 1L) * 4L
        noisy[targetPc] = record(targetPc, 0x94000001.toInt(), insn(targetPc,
            Aarch64Instruction.Mnemonic.BL,
            Aarch64Instruction.PcTarget(UInt64.fromBits(targetPc + 4))))
        val noisyWitness = CodeTaskDataflow.analyzeTargetCallIncomingState(64, targetPc + 4,
            64, 64, targetPc, decodeRecord = { pc, _ -> noisy.getValue(pc) })
        assertFalse(noisyWitness.witnessed)
        assertEquals(CodeFixedBudgets.DIAGNOSTIC_LIMIT + 1,
            noisyWitness.structuralIssues.count { it.reason == CodeFixedFrontierReason.OTHER })

        val exact = CodeFixedBudgetLedger(nodeLimit = 12, edgeLimit = 11,
            stateChangeLimit = 12, observationLimit = 0, provenanceLimit = 3)
        assertTrue(targetWitness(positiveTargetRecords(), ledger = exact).witnessed)
        val insufficient = listOf(
            CodeFixedBudgetLedger(nodeLimit = 11, edgeLimit = 11,
                stateChangeLimit = 12, observationLimit = 0, provenanceLimit = 3),
            CodeFixedBudgetLedger(nodeLimit = 12, edgeLimit = 10,
                stateChangeLimit = 12, observationLimit = 0, provenanceLimit = 3),
            CodeFixedBudgetLedger(nodeLimit = 12, edgeLimit = 11,
                stateChangeLimit = 11, observationLimit = 0, provenanceLimit = 3),
            CodeFixedBudgetLedger(nodeLimit = 12, edgeLimit = 11,
                stateChangeLimit = 12, observationLimit = 0, provenanceLimit = 2))
        insufficient.forEach { ledger ->
            val witness = targetWitness(positiveTargetRecords(), ledger = ledger)
            assertFalse(witness.witnessed, witness.toString())
        }
        val processedThenExhausted = targetWitness(positiveTargetRecords(),
            ledger = CodeFixedBudgetLedger(nodeLimit = 12, edgeLimit = 11,
                stateChangeLimit = 11, observationLimit = 0, provenanceLimit = 3))
        assertEquals(CodeTargetCallWitnessReason.SOLVER_INELIGIBLE,
            processedThenExhausted.reason)
        assertTrue(processedThenExhausted.solverIssues.any {
            it.reason == CodeFixedFrontierReason.STATE_BUDGET })
    }

    @Test fun g9bTargetMissingAndCancellationNeverProduceAPositiveWitness() {
        val missing = targetWitness(positiveTargetRecords(), target = 116, end = 120)
        assertFalse(missing.witnessed)
        assertTrue(missing.structuralIssues.any {
            it.reason == CodeFixedFrontierReason.TARGET_NOT_REACHED })
        assertThrows(CancellationException::class.java) {
            targetWitness(positiveTargetRecords(), checkpoint = {
                throw CancellationException("target witness")
            })
        }
    }

    @Test fun loadObservesIncomingBaseThenKillsItForTheFollowingLoad() {
        val x0 = reg(0); val w1 = reg(1, Aarch64Instruction.Width.W32)
        val records = mapOf(
            64L to record(64, 0xd5384100.toInt(), insn(64, Aarch64Instruction.Mnemonic.MRS,
                x0, Aarch64Instruction.SystemRegister(Aarch64Instruction.SystemRegisterName.SP_EL0))),
            68L to record(68, 0xf9400400.toInt(), insn(68, Aarch64Instruction.Mnemonic.LDR,
                x0, memory(x0, 8))),
            72L to record(72, 0xb9401001.toInt(), insn(72, Aarch64Instruction.Mnemonic.LDR,
                w1, memory(x0, 16))),
            76L to ret(76),
        )
        val ledger = CodeFixedBudgetLedger()
        val result = CodeTaskDataflow.analyzeFixedPoint(graph(64, 80, records, ledger), 64, ledger)
        assertFalse(result.complete)
        assertEquals(listOf(8L), result.observations.map { it.displacement })
        assertEquals(listOf(72L), result.frontiers
            .filter { it.reason == CodeFixedFrontierReason.UNKNOWN_BASE }.mapNotNull { it.pc })
    }

    @Test fun contradictoryRawWordAndAtomicInstructionAreConservativeUnknownEffects() {
        val x0 = reg(0); val x1 = reg(1)
        val contradictory = mapOf(
            64L to record(64, 0xd5384100.toInt(), insn(64, Aarch64Instruction.Mnemonic.MRS,
                x0, Aarch64Instruction.SystemRegister(Aarch64Instruction.SystemRegisterName.SP_EL0))),
            68L to record(68, 0xd1048c20.toInt(), insn(68, Aarch64Instruction.Mnemonic.ADD,
                x0, x1, Aarch64Instruction.Immediate(0x123))),
            72L to ret(72),
        )
        val firstLedger = CodeFixedBudgetLedger()
        val first = CodeTaskDataflow.analyzeFixedPoint(graph(64, 76, contradictory, firstLedger),
            64, firstLedger)
        assertFalse(first.complete)
        assertTrue(first.frontiers.any { it.reason == CodeFixedFrontierReason.UNKNOWN_EFFECT && it.pc == 68L })

        val atomic = mapOf(
            64L to record(64, 0xc8a17c02.toInt(), insn(64, Aarch64Instruction.Mnemonic.CASA,
                x0, x1, memory(x1, 0))),
            68L to ret(68),
        )
        val secondLedger = CodeFixedBudgetLedger()
        val second = CodeTaskDataflow.analyzeFixedPoint(graph(64, 72, atomic, secondLedger),
            64, secondLedger)
        assertFalse(second.complete)
        assertTrue(second.observations.isEmpty())
        assertTrue(second.frontiers.any { it.reason == CodeFixedFrontierReason.UNKNOWN_EFFECT })
    }

    @Test fun approvedG1FormsPreserveUnwrittenTaskRegistersWithoutCreatingCredObservations() {
        val x0 = reg(0); val x2 = reg(2); val x3 = reg(3); val w4 = reg(4,
            Aarch64Instruction.Width.W32); val x5 = reg(5); val x6 = reg(6)
        val x7 = reg(7); val x8 = reg(8); val w9 = reg(9, Aarch64Instruction.Width.W32)
        val w8 = reg(8, Aarch64Instruction.Width.W32)
        val w10 = reg(10, Aarch64Instruction.Width.W32)
        val w11 = reg(11, Aarch64Instruction.Width.W32)
        val x19 = reg(19)
        val xzr = special(31, Aarch64Instruction.Width.X64, Aarch64Instruction.Role.ZERO)
        val sp = special(31, Aarch64Instruction.Width.X64,
            Aarch64Instruction.Role.STACK_POINTER)
        val records = linkedMapOf(
            64L to record(64, 0xd5384100.toInt(), insn(64, Aarch64Instruction.Mnemonic.MRS,
                x0, Aarch64Instruction.SystemRegister(Aarch64Instruction.SystemRegisterName.SP_EL0))),
            68L to record(68, 0xd503233f.toInt(), insn(68, Aarch64Instruction.Mnemonic.PACIASP)),
            72L to record(72, 0xd50323bf.toInt(), insn(72, Aarch64Instruction.Mnemonic.AUTIASP)),
            76L to record(76, 0xf9800800.toInt(), insn(76, Aarch64Instruction.Mnemonic.PRFM,
                Aarch64Instruction.Immediate(0), memory(x0, 16))),
            80L to record(80, 0xd5033bbf.toInt(), insn(80, Aarch64Instruction.Mnemonic.DMB,
                Aarch64Instruction.Immediate(11))),
            84L to record(84, 0xc85f7c62.toInt(), insn(84, Aarch64Instruction.Mnemonic.LDXR,
                x2, memory(x3, 0))),
            88L to record(88, stxrWord(4, 5, 6), insn(88, Aarch64Instruction.Mnemonic.STXR,
                w4, x5, memory(x6, 0))),
            92L to record(92, ldpWord(true, 7, 8, 31, 16), insn(92,
                Aarch64Instruction.Mnemonic.LDP, x7, x8,
                memory(sp, 16, Aarch64Instruction.Addressing.POST_INDEX, true))),
            96L to record(96, 0xea29011f.toInt(), insn(96, Aarch64Instruction.Mnemonic.BICS,
                xzr, x8, reg(9))),
            100L to record(100, 0x2a080128, insn(100, Aarch64Instruction.Mnemonic.ORR,
                w8, w9, w8)),
            104L to record(104, 0x885f7d09.toInt(), insn(104, Aarch64Instruction.Mnemonic.LDXR,
                w9, memory(x8, 0))),
            108L to record(108, 0x880a7d09.toInt(), insn(108, Aarch64Instruction.Mnemonic.STXR,
                w10, w9, memory(x8, 0))),
            112L to record(112, 0xc80bfe68.toInt(), insn(112, Aarch64Instruction.Mnemonic.STLXR,
                w11, x8, memory(x19, 0))),
            116L to record(116, 0xb9400809.toInt(), insn(116, Aarch64Instruction.Mnemonic.LDR,
                w9, memory(x0, 8))),
            120L to ret(120),
        )
        val ledger = CodeFixedBudgetLedger()
        val result = CodeTaskDataflow.analyzeFixedPoint(graph(64, 124, records, ledger), 64, ledger)
        assertTrue(result.complete, result.frontiers.toString())
        val observation = result.observations.single()
        assertEquals(116L, observation.node.record.textRelativePc().toBits())
        assertEquals(8L, observation.displacement)
        assertEquals(listOf(64L), observation.producerPcs)
    }

    @Test fun g5cEffectsKeepTheirExactSlotsAndTraceDoesNotChangeTheFreshLedger() {
        val x3 = reg(3); val w4 = reg(4, Aarch64Instruction.Width.W32)
        val x5 = reg(5); val w6 = reg(6, Aarch64Instruction.Width.W32)
        val w7 = reg(7, Aarch64Instruction.Width.W32); val x9 = reg(9)
        val x20 = reg(20); val x22 = reg(22)
        val wzr = special(31, Aarch64Instruction.Width.W32, Aarch64Instruction.Role.ZERO)
        val records = linkedMapOf(
            64L to record(64, 0xd5384114.toInt(), insn(64, Aarch64Instruction.Mnemonic.MRS,
                x20, Aarch64Instruction.SystemRegister(Aarch64Instruction.SystemRegisterName.SP_EL0))),
            68L to record(68, 0xd5384116.toInt(), insn(68, Aarch64Instruction.Mnemonic.MRS,
                x22, Aarch64Instruction.SystemRegister(Aarch64Instruction.SystemRegisterName.SP_EL0))),
            72L to record(72, 0xd5384103.toInt(), insn(72, Aarch64Instruction.Mnemonic.MRS,
                x3, Aarch64Instruction.SystemRegister(Aarch64Instruction.SystemRegisterName.SP_EL0))),
            76L to record(76, 0xd5384104.toInt(), insn(76, Aarch64Instruction.Mnemonic.MRS,
                reg(4), Aarch64Instruction.SystemRegister(Aarch64Instruction.SystemRegisterName.SP_EL0))),
            80L to record(80, 0xd5384105.toInt(), insn(80, Aarch64Instruction.Mnemonic.MRS,
                x5, Aarch64Instruction.SystemRegister(Aarch64Instruction.SystemRegisterName.SP_EL0))),
            84L to record(84, cmpRegisterWord(20, 9), insn(84,
                Aarch64Instruction.Mnemonic.CMP, x20, x9)),
            88L to record(88, adrpWord(88, 3, 0x3000), insn(88,
                Aarch64Instruction.Mnemonic.ADRP, x3,
                Aarch64Instruction.PcTarget(UInt64.fromBits(0x3000)))),
            92L to record(92, movWZeroWord(4), insn(92,
                Aarch64Instruction.Mnemonic.MOV, w4, wzr)),
            96L to record(96, strWPreIndexWord(31, 20, 168), insn(96,
                Aarch64Instruction.Mnemonic.STR, wzr,
                memory(x20, 168, Aarch64Instruction.Addressing.PRE_INDEX, true))),
            100L to record(100, subXRegisterWord(5, 20, 9), insn(100,
                Aarch64Instruction.Mnemonic.SUB, x5, x20, x9)),
            104L to record(104, 0xb9400a86.toInt(), insn(104,
                Aarch64Instruction.Mnemonic.LDR, w6, memory(x20, 8))),
            108L to record(108, 0xb94006c7.toInt(), insn(108,
                Aarch64Instruction.Mnemonic.LDR, w7, memory(x22, 4))),
            112L to ret(112),
        )
        fun plain(): Pair<CodeFixedDataflowResult, CodeFixedBudgetLedger> {
            val ledger = CodeFixedBudgetLedger()
            return CodeTaskDataflow.analyzeFixedPoint(graph(64, 116, records, ledger), 64,
                ledger) to ledger
        }
        val (plain, plainLedger) = plain()
        val traceLedger = CodeFixedBudgetLedger()
        val traced = CodeTaskDataflow.analyzeFixedPointWithTrace(
            graph(64, 116, records, traceLedger), 64, traceLedger, {}, mapOf(
                84L to setOf(20, 22), 88L to setOf(3), 92L to setOf(4),
                96L to setOf(20, 22), 100L to setOf(5)))
        assertEquals(plain, traced.dataflow)
        assertEquals(listOf(plainLedger.nodes, plainLedger.edges, plainLedger.stateChanges,
            plainLedger.observations), listOf(traceLedger.nodes, traceLedger.edges,
            traceLedger.stateChanges, traceLedger.observations))
        assertTrue(plain.complete, plain.frontiers.toString())
        assertEquals(listOf(176L, 4L), plain.observations.map { it.displacement })
        assertEquals(listOf(104L, 108L), plain.observations.map {
            it.node.record.textRelativePc().toBits()
        })
        assertEquals(listOf(64L, 96L), plain.observations[0].producerPcs)
        assertEquals(listOf(68L), plain.observations[1].producerPcs)
        val snapshots = traced.snapshots.associateBy { it.pc }
        assertInstanceOf(CodeFixedTraceValue.TaskRelative::class.java,
            snapshots.getValue(84).outgoing.getValue(20))
        assertInstanceOf(CodeFixedTraceValue.TaskRelative::class.java,
            snapshots.getValue(84).outgoing.getValue(22))
        assertEquals(CodeFixedTraceValue.Unknown(setOf(CodeFixedTraceUnknownReason.NON_TASK_WRITE)),
            snapshots.getValue(88).outgoing.getValue(3))
        assertEquals(CodeFixedTraceValue.Unknown(setOf(CodeFixedTraceUnknownReason.NON_TASK_WRITE)),
            snapshots.getValue(92).outgoing.getValue(4))
        assertEquals(CodeFixedTraceValue.TaskRelative(64, 168),
            snapshots.getValue(96).outgoing.getValue(20))
        assertEquals(CodeFixedTraceValue.TaskRelative(68, 0),
            snapshots.getValue(96).outgoing.getValue(22))
        assertEquals(CodeFixedTraceValue.Unknown(setOf(CodeFixedTraceUnknownReason.NON_TASK_WRITE)),
            snapshots.getValue(100).outgoing.getValue(5))
    }

    @Test fun preIndexStoreJoinAndProducerBoundaryFailClosedWithoutAStoreObservation() {
        val x0 = reg(0); val x20 = reg(20); val w21 = reg(21, Aarch64Instruction.Width.W32)
        val wzr = special(31, Aarch64Instruction.Width.W32, Aarch64Instruction.Role.ZERO)
        val records = mapOf(
            64L to record(64, 0xd5384114.toInt(), insn(64, Aarch64Instruction.Mnemonic.MRS,
                x20, Aarch64Instruction.SystemRegister(Aarch64Instruction.SystemRegisterName.SP_EL0))),
            68L to record(68, 0xb4000040.toInt(), insn(68, Aarch64Instruction.Mnemonic.CBZ,
                x0, Aarch64Instruction.PcTarget(UInt64.fromBits(76)))),
            72L to record(72, strWPreIndexWord(31, 20, 8), insn(72,
                Aarch64Instruction.Mnemonic.STR, wzr,
                memory(x20, 8, Aarch64Instruction.Addressing.PRE_INDEX, true))),
            76L to record(76, 0xb9400295.toInt(), insn(76,
                Aarch64Instruction.Mnemonic.LDR, w21, memory(x20, 0))),
            80L to ret(80),
        )
        val joinLedger = CodeFixedBudgetLedger()
        val joined = CodeTaskDataflow.analyzeFixedPoint(
            graph(64, 84, records, joinLedger), 64, joinLedger)
        assertFalse(joined.complete)
        assertTrue(joined.observations.isEmpty())
        assertEquals(listOf(76L), joined.frontiers
            .filter { it.reason == CodeFixedFrontierReason.UNKNOWN_BASE }.mapNotNull { it.pc })

        val straight = mapOf(
            64L to records.getValue(64),
            68L to record(68, strWPreIndexWord(31, 20, 8), insn(68,
                Aarch64Instruction.Mnemonic.STR, wzr,
                memory(x20, 8, Aarch64Instruction.Addressing.PRE_INDEX, true))),
            72L to record(72, 0xb9400295.toInt(), insn(72,
                Aarch64Instruction.Mnemonic.LDR, w21, memory(x20, 0))),
            76L to ret(76),
        )
        val limitedLedger = CodeFixedBudgetLedger(provenanceLimit = 1)
        val limited = CodeTaskDataflow.analyzeFixedPoint(
            graph(64, 80, straight, limitedLedger), 64, limitedLedger)
        assertFalse(limited.complete)
        assertTrue(limited.observations.isEmpty())
        assertTrue(limited.frontiers.any { it.reason == CodeFixedFrontierReason.PROVENANCE_BUDGET })
    }

    @Test fun ldpOffsetKillsOverlappingBaseButPostIndexUpdatesIndependentTaskBase() {
        val x0 = reg(0); val x1 = reg(1); val x2 = reg(2)
        val w3 = reg(3, Aarch64Instruction.Width.W32)
        val offsetRecords = mapOf(
            64L to record(64, 0xd5384100.toInt(), insn(64, Aarch64Instruction.Mnemonic.MRS,
                x0, Aarch64Instruction.SystemRegister(Aarch64Instruction.SystemRegisterName.SP_EL0))),
            68L to record(68, ldpWord(false, 0, 1, 0, 0), insn(68,
                Aarch64Instruction.Mnemonic.LDP, x0, x1, memory(x0, 0))),
            72L to record(72, 0xb9400003.toInt(), insn(72, Aarch64Instruction.Mnemonic.LDR,
                w3, memory(x0, 0))),
            76L to ret(76),
        )
        val offsetLedger = CodeFixedBudgetLedger()
        val offset = CodeTaskDataflow.analyzeFixedPoint(
            graph(64, 80, offsetRecords, offsetLedger), 64, offsetLedger)
        assertFalse(offset.complete)
        assertTrue(offset.observations.isEmpty())
        assertEquals(listOf(72L), offset.frontiers
            .filter { it.reason == CodeFixedFrontierReason.UNKNOWN_BASE }.mapNotNull { it.pc })
        assertFalse(offset.frontiers.any { it.reason == CodeFixedFrontierReason.UNKNOWN_EFFECT })

        val postRecords = mapOf(
            64L to offsetRecords.getValue(64),
            68L to record(68, ldpWord(true, 1, 2, 0, 16), insn(68,
                Aarch64Instruction.Mnemonic.LDP, x1, x2,
                memory(x0, 16, Aarch64Instruction.Addressing.POST_INDEX, true))),
            72L to record(72, 0xb9400803.toInt(), insn(72, Aarch64Instruction.Mnemonic.LDR,
                w3, memory(x0, 8))),
            76L to ret(76),
        )
        val postLedger = CodeFixedBudgetLedger()
        val post = CodeTaskDataflow.analyzeFixedPoint(
            graph(64, 80, postRecords, postLedger), 64, postLedger)
        assertTrue(post.complete, post.frontiers.toString())
        assertEquals(24L, post.observations.single().displacement)
        assertEquals(listOf(64L, 68L), post.observations.single().producerPcs)
    }

    @Test fun ldpPostIndexUsesTheExistingProducerBudgetAtOneMaxAndMaxPlusOne() {
        fun run(updates: Int, limit: Int): CodeFixedDataflowResult {
            val x0 = reg(0); val x1 = reg(1); val x2 = reg(2)
            val w3 = reg(3, Aarch64Instruction.Width.W32)
            val records = LinkedHashMap<Long, CodeWordRecord>()
            records[64] = record(64, 0xd5384100.toInt(), insn(64,
                Aarch64Instruction.Mnemonic.MRS, x0,
                Aarch64Instruction.SystemRegister(Aarch64Instruction.SystemRegisterName.SP_EL0)))
            repeat(updates) { index ->
                val pc = 68L + index * 4L
                records[pc] = record(pc, ldpWord(true, 1, 2, 0, 8), insn(pc,
                    Aarch64Instruction.Mnemonic.LDP, x1, x2,
                    memory(x0, 8, Aarch64Instruction.Addressing.POST_INDEX, true)))
            }
            val loadPc = 68L + updates * 4L
            records[loadPc] = record(loadPc, 0xb9400003.toInt(), insn(loadPc,
                Aarch64Instruction.Mnemonic.LDR, w3, memory(x0, 0)))
            records[loadPc + 4] = ret(loadPc + 4)
            val ledger = CodeFixedBudgetLedger(provenanceLimit = limit)
            return CodeTaskDataflow.analyzeFixedPoint(
                graph(64, loadPc + 8, records, ledger), 64, ledger)
        }
        val one = run(0, 1)
        assertTrue(one.complete, one.frontiers.toString())
        assertEquals(listOf(64L), one.observations.single().producerPcs)
        val onePlus = run(1, 1)
        assertFalse(onePlus.complete)
        assertTrue(onePlus.frontiers.any { it.reason == CodeFixedFrontierReason.PROVENANCE_BUDGET })

        val maximum = run(CodeFixedBudgets.PROVENANCE_LIMIT - 1,
            CodeFixedBudgets.PROVENANCE_LIMIT)
        assertTrue(maximum.complete, maximum.frontiers.toString())
        assertEquals(CodeFixedBudgets.PROVENANCE_LIMIT,
            maximum.observations.single().producerPcs.size)
        val maxPlusOne = run(CodeFixedBudgets.PROVENANCE_LIMIT,
            CodeFixedBudgets.PROVENANCE_LIMIT)
        assertFalse(maxPlusOne.complete)
        assertTrue(maxPlusOne.observations.isEmpty())
        assertTrue(maxPlusOne.frontiers.any {
            it.reason == CodeFixedFrontierReason.PROVENANCE_BUDGET })
    }

    @Test fun ldpPostIndexChecksDisplacementAndAnUnknownBaseDoesNotPoisonUnrelatedTaskState() {
        assertEquals(Long.MAX_VALUE,
            CodeTaskDataflow.checkedTaskDisplacement(Long.MAX_VALUE - 1, 1))
        assertNull(CodeTaskDataflow.checkedTaskDisplacement(Long.MAX_VALUE, 1))
        assertEquals(Long.MIN_VALUE,
            CodeTaskDataflow.checkedTaskDisplacement(Long.MIN_VALUE + 1, -1))
        assertNull(CodeTaskDataflow.checkedTaskDisplacement(Long.MIN_VALUE, -1))

        val x0 = reg(0); val x1 = reg(1); val x2 = reg(2); val x3 = reg(3)
        val w4 = reg(4, Aarch64Instruction.Width.W32)
        val records = mapOf(
            64L to record(64, 0xd5384101.toInt(), insn(64, Aarch64Instruction.Mnemonic.MRS,
                x1, Aarch64Instruction.SystemRegister(Aarch64Instruction.SystemRegisterName.SP_EL0))),
            68L to record(68, ldpWord(true, 2, 3, 0, 16), insn(68,
                Aarch64Instruction.Mnemonic.LDP, x2, x3,
                memory(x0, 16, Aarch64Instruction.Addressing.POST_INDEX, true))),
            72L to record(72, 0xb9400024.toInt(), insn(72, Aarch64Instruction.Mnemonic.LDR,
                w4, memory(x1, 0))),
            76L to ret(76),
        )
        val ledger = CodeFixedBudgetLedger()
        val result = CodeTaskDataflow.analyzeFixedPoint(graph(64, 80, records, ledger), 64, ledger)
        assertTrue(result.complete, result.frontiers.toString())
        assertEquals(listOf(72L), result.observations.map {
            it.node.record.textRelativePc().toBits()
        })
        assertEquals(listOf(64L), result.observations.single().producerPcs)
    }

    @Test fun malformedControlFlowShapeCannotProveASuccessorOrReturn() {
        for ((word, mnemonic) in listOf(
                0x14000001 to Aarch64Instruction.Mnemonic.B,
                0xd65f03c0.toInt() to Aarch64Instruction.Mnemonic.RET)) {
            val malformed = record(64, word, insn(64, mnemonic))
            val graph = CodeControlFlow.buildFixedPoint(64, 72, 64,
                CodeFixedBudgetLedger()) { pc, _ ->
                if (pc == 64L) malformed else error("malformed control flow proved a successor")
            }
            assertFalse(graph.complete)
            assertTrue(graph.nodes.getValue(64).successors.isEmpty())
            assertEquals(listOf(CodeFixedFrontierReason.UNKNOWN_EFFECT,
                CodeFixedFrontierReason.RETURN_MISSING), graph.frontiers.map { it.reason })
        }
    }

    @Test fun brkCreatesExceptionFrontierWithoutOrdinaryFallthrough() {
        val brk = record(64, 0xd4200020.toInt(), insn(64, Aarch64Instruction.Mnemonic.BRK,
            Aarch64Instruction.Immediate(1)))
        val graph = CodeControlFlow.buildFixedPoint(64, 72, 64,
            CodeFixedBudgetLedger()) { pc, _ ->
            if (pc == 64L) brk else error("BRK proved an ordinary successor")
        }
        assertFalse(graph.complete)
        assertTrue(graph.nodes.getValue(64).successors.isEmpty())
        assertEquals(listOf(CodeFixedFrontierReason.EXCEPTION,
            CodeFixedFrontierReason.RETURN_MISSING), graph.frontiers.map { it.reason })
    }

    @Test fun g11bExactBtiCAlsoProvesTargetPrefixFallthrough() {
        val ordinaryRecords = mapOf(
            64L to record(64, 0xd503245f.toInt(), insn(64,
                Aarch64Instruction.Mnemonic.BTI)),
            68L to ret(68),
        )
        val ordinary = graph(64, 72, ordinaryRecords, CodeFixedBudgetLedger())
        assertTrue(ordinary.complete, ordinary.frontiers.toString())
        assertEquals(listOf(CodeFixedEdge(68, CodeFixedEdgeKind.PROVEN)),
            ordinary.nodes.getValue(64).successors)
        assertTrue(ordinary.nodes.containsKey(68))

        fun targetGraph(word: Int): CodeFixedControlFlowGraph {
            val records = mapOf(
                64L to record(64, word, insn(64, Aarch64Instruction.Mnemonic.BTI)),
                68L to record(68, 0x94000002.toInt(), insn(68,
                    Aarch64Instruction.Mnemonic.BL,
                    Aarch64Instruction.PcTarget(UInt64.fromBits(76)))),
            )
            return CodeControlFlow.buildTargetCallPrefix(64, 72, 64, 64, 68,
                CodeFixedBudgetLedger(), {}) { pc, _ -> records.getValue(pc) }
        }

        val accepted = targetGraph(0xd503245f.toInt())
        assertTrue(accepted.complete, accepted.frontiers.toString())
        assertEquals(listOf(CodeFixedEdge(68, CodeFixedEdgeKind.PROVEN)),
            accepted.nodes.getValue(64).successors)
        assertTrue(accepted.nodes.containsKey(68))

        val rejected = targetGraph(0xd503249f.toInt())
        assertFalse(rejected.complete)
        assertTrue(rejected.nodes.getValue(64).successors.isEmpty())
        assertFalse(rejected.nodes.containsKey(68))
        assertEquals(listOf(CodeFixedFrontierReason.UNKNOWN_EFFECT),
            rejected.frontiers.map { it.reason })
        assertTrue(rejected.structuralIssues.any {
            it.reason == CodeFixedFrontierReason.TARGET_NOT_REACHED
        })
    }

    @Test fun credRelevanceIgnoresUnknownBaseStrButNamesUnknownBaseStlr() {
        val x0 = reg(0); val x1 = reg(1); val x2 = reg(2)
        val w3 = reg(3, Aarch64Instruction.Width.W32)
        val records = mapOf(
            64L to record(64, 0xd5384100.toInt(), insn(64, Aarch64Instruction.Mnemonic.MRS,
                x0, Aarch64Instruction.SystemRegister(Aarch64Instruction.SystemRegisterName.SP_EL0))),
            68L to record(68, 0xf9000041.toInt(), insn(68, Aarch64Instruction.Mnemonic.STR,
                x1, memory(x2, 0))),
            72L to record(72, 0xb9400003.toInt(), insn(72, Aarch64Instruction.Mnemonic.LDR,
                w3, memory(x0, 0))),
            76L to ret(76),
        )
        val ledger = CodeFixedBudgetLedger()
        val result = CodeTaskDataflow.analyzeFixedPoint(graph(64, 80, records, ledger), 64, ledger)
        assertTrue(result.complete, result.frontiers.toString())
        assertEquals(listOf(72L), result.observations.map { it.node.record.textRelativePc().toBits() })

        val stlrRecords = mapOf(
            64L to record(64, 0xc89ffc41.toInt(), insn(64, Aarch64Instruction.Mnemonic.STLR,
                x1, memory(x2, 0))),
            68L to ret(68),
        )
        val stlrLedger = CodeFixedBudgetLedger()
        val stlrResult = CodeTaskDataflow.analyzeFixedPoint(
            graph(64, 72, stlrRecords, stlrLedger), 64, stlrLedger)
        assertFalse(stlrResult.complete)
        assertTrue(stlrResult.observations.isEmpty())
        assertEquals(listOf(64L), stlrResult.frontiers
            .filter { it.reason == CodeFixedFrontierReason.UNKNOWN_BASE }.mapNotNull { it.pc })
    }

    @Test fun blrAndAllPreviouslyAcceptedAtomicsHaveIndependentApprovedDifferences() {
        val x0 = reg(0); val x2 = reg(2); val x19 = reg(19)
        val w1 = reg(1, Aarch64Instruction.Width.W32)
        val callRecords = mapOf(
            64L to record(64, 0xd5384113.toInt(), insn(64, Aarch64Instruction.Mnemonic.MRS,
                x19, Aarch64Instruction.SystemRegister(Aarch64Instruction.SystemRegisterName.SP_EL0))),
            68L to record(68, 0xd63f0000.toInt(), insn(68, Aarch64Instruction.Mnemonic.BLR, x0)),
            72L to record(72, 0xb9400261.toInt(), insn(72, Aarch64Instruction.Mnemonic.LDR,
                w1, memory(x19, 0))),
            76L to ret(76),
        )
        val callLedger = CodeFixedBudgetLedger()
        val callGraph = graph(64, 80, callRecords, callLedger)
        assertEquals(CodeFixedEdgeKind.MAY_RETURN,
            callGraph.nodes.getValue(68).successors.single().kind)
        val callResult = CodeTaskDataflow.analyzeFixedPoint(callGraph, 64, callLedger)
        assertFalse(callResult.complete)
        assertEquals(listOf(72L), callResult.observations.map {
            it.node.record.textRelativePc().toBits()
        })

        val atomics = mapOf(
            64L to record(64, 0xc8a17c02.toInt(), insn(64, Aarch64Instruction.Mnemonic.CASA,
                x0, reg(1), memory(x2, 0))),
            68L to record(68, 0xf820305f.toInt(), insn(68, Aarch64Instruction.Mnemonic.STSET,
                x0, memory(x2, 0))),
            72L to record(72, 0xf820105f.toInt(), insn(72, Aarch64Instruction.Mnemonic.STCLR,
                x0, memory(x2, 0))),
            76L to ret(76),
        )
        val atomicLedger = CodeFixedBudgetLedger()
        val atomicResult = CodeTaskDataflow.analyzeFixedPoint(
            graph(64, 80, atomics, atomicLedger), 64, atomicLedger)
        assertFalse(atomicResult.complete)
        assertTrue(atomicResult.observations.isEmpty())
        assertEquals(listOf(64L, 68L, 72L), atomicResult.frontiers
            .filter { it.reason == CodeFixedFrontierReason.UNKNOWN_EFFECT }.mapNotNull { it.pc })
    }

    @Test fun fifoTargetFirstDiagnosticsStaySeparateFromUnsignedFixedPointOrder() {
        val x0 = reg(0)
        val records = mapOf(
            64L to record(64, 0xb4000040.toInt(), insn(64, Aarch64Instruction.Mnemonic.CBZ,
                x0, Aarch64Instruction.PcTarget(UInt64.fromBits(72)))),
            68L to undecoded(68),
            72L to undecoded(72),
        )
        val graph = graph(64, 76, records, CodeFixedBudgetLedger())
        assertEquals(listOf(72L, 68L), graph.frontiers
            .filter { it.reason == CodeFixedFrontierReason.UNDECODED }.mapNotNull { it.pc })
        assertEquals(graph, graph(64, 76, records, CodeFixedBudgetLedger()))
    }

    @Test fun everyCounterHonorsZeroOneDefaultMaxAndMaxPlusOne() {
        fun exercise(limit: Int, take: (CodeFixedBudgetLedger) -> Boolean,
            used: (CodeFixedBudgetLedger) -> Int) {
            val zero = ledgerFor(limit = 0)
            assertFalse(take(zero)); assertEquals(0, used(zero))
            val one = ledgerFor(limit = 1)
            assertTrue(take(one)); assertFalse(take(one)); assertEquals(1, used(one))
            val maximum = ledgerFor(limit = limit)
            repeat(limit) { assertTrue(take(maximum)) }
            assertEquals(limit, used(maximum))
            assertFalse(take(maximum)); assertEquals(limit, used(maximum))
        }
        exercise(CodeFixedBudgets.NODE_LIMIT, { it.takeNode() }, { it.nodes })
        exercise(CodeFixedBudgets.EDGE_LIMIT, { it.takeEdge() }, { it.edges })
        exercise(CodeFixedBudgets.STATE_CHANGE_LIMIT, { it.takeStateChange() }, { it.stateChanges })
        exercise(CodeFixedBudgets.OBSERVATION_LIMIT, { it.takeObservation() }, { it.observations })
    }

    @Test fun relationRolesConsumeOneSharedBudgetLedger() {
        val ledger = CodeFixedBudgetLedger(nodeLimit = 2)
        val first = graph(64, 68, mapOf(64L to ret(64)), ledger)
        assertTrue(first.complete)
        val second = graph(80, 88, mapOf(
            80L to record(80, 0x14000001, insn(80, Aarch64Instruction.Mnemonic.B,
                Aarch64Instruction.PcTarget(UInt64.fromBits(84)))),
            84L to ret(84),
        ), ledger)
        assertFalse(second.complete)
        assertEquals(2, ledger.nodes)
        assertTrue(second.frontiers.any { it.reason == CodeFixedFrontierReason.NODE_BUDGET })
    }

    @Test fun integratedBudgetsStopAtTheBoundaryWithoutReturningCompleteEvidence() {
        val oneNode = mapOf(64L to ret(64))
        assertTrue(graph(64, 68, oneNode, CodeFixedBudgetLedger(nodeLimit = 1)).complete)
        val noNodes = graph(64, 68, oneNode, CodeFixedBudgetLedger(nodeLimit = 0))
        assertFalse(noNodes.complete)
        assertEquals(CodeFixedFrontierReason.NODE_BUDGET, noNodes.frontiers.first().reason)

        val edgeLimited = graph(64, 76, mapOf(
            64L to record(64, 0xb4000040.toInt(), insn(64, Aarch64Instruction.Mnemonic.CBZ,
                reg(0), Aarch64Instruction.PcTarget(UInt64.fromBits(72)))),
            68L to ret(68), 72L to ret(72)), CodeFixedBudgetLedger(edgeLimit = 1))
        assertFalse(edgeLimited.complete)
        assertTrue(edgeLimited.frontiers.any { it.reason == CodeFixedFrontierReason.EDGE_BUDGET })

        val stateLedger = CodeFixedBudgetLedger(stateChangeLimit = 1)
        val stateGraph = graph(64, 72, mapOf(64L to record(64, 0x14000001,
            insn(64, Aarch64Instruction.Mnemonic.B,
                Aarch64Instruction.PcTarget(UInt64.fromBits(68)))), 68L to ret(68)), stateLedger)
        val stateResult = CodeTaskDataflow.analyzeFixedPoint(stateGraph, 64, stateLedger)
        assertFalse(stateResult.complete)
        assertTrue(stateResult.frontiers.any { it.reason == CodeFixedFrontierReason.STATE_BUDGET })

        val observationLedger = CodeFixedBudgetLedger(observationLimit = 0)
        val observationRecords = taskLoadRecords()
        val observationResult = CodeTaskDataflow.analyzeFixedPoint(
            graph(64, 76, observationRecords, observationLedger), 64, observationLedger)
        assertFalse(observationResult.complete)
        assertTrue(observationResult.observations.isEmpty())
        assertTrue(observationResult.frontiers.any {
            it.reason == CodeFixedFrontierReason.OBSERVATION_BUDGET })

        val provenanceLedger = CodeFixedBudgetLedger(provenanceLimit = 0)
        val provenanceResult = CodeTaskDataflow.analyzeFixedPoint(
            graph(64, 76, observationRecords, provenanceLedger), 64, provenanceLedger)
        assertFalse(provenanceResult.complete)
        assertTrue(provenanceResult.observations.isEmpty())
        assertTrue(provenanceResult.frontiers.any {
            it.reason == CodeFixedFrontierReason.PROVENANCE_BUDGET })
    }

    @Test fun defaultNodeMaximumIsPracticalAndMaxPlusOneIsNamed() {
        val start = 0x1000L
        fun recordAt(pc: Long, index: Int, count: Int): CodeWordRecord = if (index == count - 1)
            ret(pc) else record(pc, 0x14000001, insn(pc, Aarch64Instruction.Mnemonic.B,
                Aarch64Instruction.PcTarget(UInt64.fromBits(pc + 4))))
        val runtime = Runtime.getRuntime()
        val heapBefore = runtime.totalMemory() - runtime.freeMemory()
        val allocationBean = java.lang.management.ManagementFactory.getThreadMXBean()
            as? com.sun.management.ThreadMXBean
        val threadId = Thread.currentThread().threadId()
        val allocatedBefore = allocationBean?.getThreadAllocatedBytes(threadId)
        val started = System.nanoTime()
        val maximum = CodeControlFlow.buildFixedPoint(start,
            start + CodeFixedBudgets.NODE_LIMIT * 4L, start, CodeFixedBudgetLedger()) { pc, _ ->
            val index = ((pc - start) / 4).toInt()
            recordAt(pc, index, CodeFixedBudgets.NODE_LIMIT)
        }
        assertTrue(maximum.complete, maximum.frontiers.toString())
        assertEquals(CodeFixedBudgets.NODE_LIMIT, maximum.nodes.size)
        val maxPlusOne = CodeControlFlow.buildFixedPoint(start,
            start + (CodeFixedBudgets.NODE_LIMIT + 1L) * 4L, start, CodeFixedBudgetLedger()) { pc, _ ->
            val index = ((pc - start) / 4).toInt()
            recordAt(pc, index, CodeFixedBudgets.NODE_LIMIT + 1)
        }
        assertFalse(maxPlusOne.complete)
        assertTrue(maxPlusOne.frontiers.any { it.reason == CodeFixedFrontierReason.NODE_BUDGET })
        val elapsedNanos = System.nanoTime() - started
        val heapAfter = runtime.totalMemory() - runtime.freeMemory()
        val allocatedBytes = allocatedBefore?.let {
            allocationBean.getThreadAllocatedBytes(threadId) - it
        }
        assertTrue(elapsedNanos > 0)
        System.out.println("KSE_R2_C1_MAX_NODES elapsed_nanos=$elapsedNanos " +
            "allocated_bytes=$allocatedBytes heap_delta_bytes=${heapAfter - heapBefore} " +
            "nodes=${maximum.nodes.size}")
    }

    @Test fun provenanceKeepsOneAndDefaultMaximumButNamesMaxPlusOne() {
        fun run(copies: Int, limit: Int): CodeFixedDataflowResult {
            val x0 = reg(0); val w1 = reg(1, Aarch64Instruction.Width.W32)
            val records = LinkedHashMap<Long, CodeWordRecord>()
            records[64] = record(64, 0xd5384100.toInt(), insn(64,
                Aarch64Instruction.Mnemonic.MRS, x0,
                Aarch64Instruction.SystemRegister(Aarch64Instruction.SystemRegisterName.SP_EL0)))
            repeat(copies) { index ->
                val pc = 68L + index * 4L
                records[pc] = record(pc, 0xaa0003e0.toInt(), insn(pc,
                    Aarch64Instruction.Mnemonic.MOV, x0, x0))
            }
            val loadPc = 68L + copies * 4L
            records[loadPc] = record(loadPc, 0xb9400801.toInt(), insn(loadPc,
                Aarch64Instruction.Mnemonic.LDR, w1, memory(x0, 8)))
            records[loadPc + 4] = ret(loadPc + 4)
            val ledger = CodeFixedBudgetLedger(provenanceLimit = limit)
            return CodeTaskDataflow.analyzeFixedPoint(
                graph(64, loadPc + 8, records, ledger), 64, ledger)
        }
        val one = run(0, 1)
        assertTrue(one.complete, one.frontiers.toString())
        assertEquals(listOf(64L), one.observations.single().producerPcs)
        val onePlus = run(1, 1)
        assertFalse(onePlus.complete)
        assertTrue(onePlus.frontiers.any { it.reason == CodeFixedFrontierReason.PROVENANCE_BUDGET })

        val maximum = run(CodeFixedBudgets.PROVENANCE_LIMIT - 1,
            CodeFixedBudgets.PROVENANCE_LIMIT)
        assertTrue(maximum.complete, maximum.frontiers.toString())
        assertEquals(CodeFixedBudgets.PROVENANCE_LIMIT,
            maximum.observations.single().producerPcs.size)
        val maxPlusOne = run(CodeFixedBudgets.PROVENANCE_LIMIT,
            CodeFixedBudgets.PROVENANCE_LIMIT)
        assertFalse(maxPlusOne.complete)
        assertTrue(maxPlusOne.observations.isEmpty())
        assertTrue(maxPlusOne.frontiers.any {
            it.reason == CodeFixedFrontierReason.PROVENANCE_BUDGET })
    }

    @Test fun cancellationCheckpointsAbortBuildAndFixedPointWithoutBackgroundWork() {
        assertThrows(CancellationException::class.java) {
            CodeControlFlow.buildFixedPoint(64, 68, 64, checkpoint = {
                throw CancellationException("build")
            }) { _, _ -> ret(64) }
        }
        val graph = graph(64, 68, mapOf(64L to ret(64)), CodeFixedBudgetLedger())
        assertThrows(CancellationException::class.java) {
            CodeTaskDataflow.analyzeFixedPoint(graph, 64, checkpoint = {
                throw CancellationException("flow")
            })
        }
    }

    @Test fun unsignedImageCoordinatesCrossTheSignBitAndNameActualWraparound() {
        val start = 64L
        val branch = record(start, 0x14000001, insn(start, Aarch64Instruction.Mnemonic.B,
            Aarch64Instruction.PcTarget(UInt64.fromBits(68))))
        val signedCrossing = CodeControlFlow.buildFixedPoint(start, 72,
            Long.MAX_VALUE - 3, CodeFixedBudgetLedger()) { pc, imageOffset ->
            if (pc == start) CodeWordRecord(UInt64.fromBits(pc), UInt64.fromBits(imageOffset),
                branch.encodedWordLeBits(), branch.decode())
            else CodeWordRecord(UInt64.fromBits(pc), UInt64.fromBits(imageOffset),
                0xd65f03c0.toInt(), ret(pc).decode())
        }
        assertTrue(signedCrossing.complete, signedCrossing.frontiers.toString())
        assertEquals(Long.MIN_VALUE,
            signedCrossing.nodes.getValue(68).record.imageOffset().toBits())

        val wrapped = CodeControlFlow.buildFixedPoint(start, 72, -4L,
            CodeFixedBudgetLedger()) { pc, imageOffset ->
            if (pc == start) CodeWordRecord(UInt64.fromBits(pc), UInt64.fromBits(imageOffset),
                branch.encodedWordLeBits(), branch.decode()) else error("overflow must stop before decode")
        }
        assertFalse(wrapped.complete)
        assertTrue(wrapped.frontiers.any { it.reason == CodeFixedFrontierReason.ADDRESS_OVERFLOW })
    }

    @Test fun g8bPackedTaskModeObservesIncomingSignedLoadWhileDefaultFailsClosed() {
        val x0 = reg(0)
        val x8 = reg(8)
        val x9 = reg(9, Aarch64Instruction.Width.W32)
        val x9Shifted = Aarch64Instruction.Register(9, Aarch64Instruction.Width.X64,
            Aarch64Instruction.Role.GENERAL,
            Aarch64Instruction.Shift(Aarch64Instruction.ShiftKind.LSL, 32),
            Aarch64Instruction.Extend.none())
        val records = mapOf(
            64L to record(64, 0xd5384108.toInt(), insn(64, Aarch64Instruction.Mnemonic.MRS,
                x8, Aarch64Instruction.SystemRegister(Aarch64Instruction.SystemRegisterName.SP_EL0))),
            68L to record(68, 0xb9461d09.toInt(), insn(68, Aarch64Instruction.Mnemonic.LDR,
                x9, memory(x8, 1564))),
            72L to record(72, 0xb9861908.toInt(), insn(72, Aarch64Instruction.Mnemonic.LDRSW,
                x8, memory(x8, 1560))),
            76L to record(76, 0xaa098100.toInt(), insn(76, Aarch64Instruction.Mnemonic.ORR,
                x0, x8, x9Shifted)),
            80L to ret(80))
        val defaultLedger = CodeFixedBudgetLedger()
        val default = CodeTaskDataflow.analyzeFixedPoint(graph(64, 84, records, defaultLedger),
            64, defaultLedger)
        assertFalse(default.complete)
        assertTrue(default.frontiers.any { it.reason == CodeFixedFrontierReason.UNKNOWN_EFFECT })
        assertEquals(listOf(1564L), default.observations.map { it.displacement })

        val packedLedger = CodeFixedBudgetLedger()
        val packed = CodeTaskDataflow.analyzePackedSources(graph(64, 84, records, packedLedger),
            64, packedLedger, {})
        assertTrue(packed.complete, packed.frontiers.toString())
        assertEquals(listOf(1564L, 1560L), packed.observations.map { it.displacement })
        assertEquals(listOf(4, 4), packed.observations.map { it.widthBytes })
    }

    private fun taskLoadRecords(): Map<Long, CodeWordRecord> {
        val x0 = reg(0); val w1 = reg(1, Aarch64Instruction.Width.W32)
        return mapOf(
            64L to record(64, 0xd5384100.toInt(), insn(64, Aarch64Instruction.Mnemonic.MRS,
                x0, Aarch64Instruction.SystemRegister(Aarch64Instruction.SystemRegisterName.SP_EL0))),
            68L to record(68, 0xb9400801.toInt(), insn(68, Aarch64Instruction.Mnemonic.LDR,
                w1, memory(x0, 8))), 72L to ret(72))
    }

    private fun positiveTargetRecords(): Map<Long, CodeWordRecord> {
        val x1 = reg(1); val x2 = reg(2); val x8 = reg(8)
        val x29 = reg(29); val x30 = reg(30)
        val sp = special(31, Aarch64Instruction.Width.X64,
            Aarch64Instruction.Role.STACK_POINTER)
        return linkedMapOf(
            64L to record(64, 0xd503233f.toInt(), insn(64,
                Aarch64Instruction.Mnemonic.PACIASP)),
            68L to record(68, 0xa9bf7bfd.toInt(), insn(68,
                Aarch64Instruction.Mnemonic.STP, x29, x30,
                memory(sp, -16, Aarch64Instruction.Addressing.PRE_INDEX, true))),
            72L to record(72, 0x910003fd.toInt(), insn(72,
                Aarch64Instruction.Mnemonic.MOV, x29, sp)),
            76L to record(76, 0xd5384108.toInt(), insn(76,
                Aarch64Instruction.Mnemonic.MRS, x8,
                Aarch64Instruction.SystemRegister(Aarch64Instruction.SystemRegisterName.SP_EL0))),
            80L to record(80, 0xb40000c8.toInt(), insn(80,
                Aarch64Instruction.Mnemonic.CBZ, x8,
                Aarch64Instruction.PcTarget(UInt64.fromBits(104)))),
            84L to record(84, 0x9120c108.toInt(), insn(84,
                Aarch64Instruction.Mnemonic.ADD, x8, x8,
                Aarch64Instruction.Immediate(0x830))),
            88L to record(88, 0x92407c22.toInt(), insn(88,
                Aarch64Instruction.Mnemonic.AND, x2, x1,
                Aarch64Instruction.Immediate(0xffff_ffffL))),
            92L to record(92, 0xaa0803e1.toInt(), insn(92,
                Aarch64Instruction.Mnemonic.MOV, x1, x8)),
            96L to record(96, 0x9400001a.toInt(), insn(96,
                Aarch64Instruction.Mnemonic.BL,
                Aarch64Instruction.PcTarget(UInt64.fromBits(200)))),
            100L to ret(100),
            104L to record(104, 0x94000018.toInt(), insn(104,
                Aarch64Instruction.Mnemonic.BL,
                Aarch64Instruction.PcTarget(UInt64.fromBits(200)))),
            108L to record(108, 0x17fffffe, insn(108,
                Aarch64Instruction.Mnemonic.B,
                Aarch64Instruction.PcTarget(UInt64.fromBits(100)))))
    }

    private fun targetWitness(records: Map<Long, CodeWordRecord>, target: Long = 96,
        end: Long = 112, ledger: CodeFixedBudgetLedger = CodeFixedBudgetLedger(),
        checkpoint: () -> Unit = {}): CodeTargetCallWitness =
        CodeTaskDataflow.analyzeTargetCallIncomingState(64, end, 64, 64, target, ledger,
            checkpoint) { pc, _ -> records.getValue(pc) }

    private fun ledgerFor(limit: Int) = CodeFixedBudgetLedger(limit, limit, limit, limit, limit)

    private fun graph(start: Long, end: Long, records: Map<Long, CodeWordRecord>,
        ledger: CodeFixedBudgetLedger) = CodeControlFlow.buildFixedPoint(start, end, start, ledger) { pc, _ ->
        records.getValue(pc)
    }

    private fun record(pc: Long, word: Int, instruction: Aarch64Instruction) = CodeWordRecord(
        UInt64.fromBits(pc), UInt64.fromBits(pc), word,
        CodeWordRecord.Decode.Recognized(instruction))

    private fun undecoded(pc: Long) = CodeWordRecord(UInt64.fromBits(pc), UInt64.fromBits(pc), 0,
        CodeWordRecord.Decode.Undecoded())

    private fun ret(pc: Long) = record(pc, 0xd65f03c0.toInt(), insn(pc,
        Aarch64Instruction.Mnemonic.RET, reg(30)))

    private fun insn(pc: Long, mnemonic: Aarch64Instruction.Mnemonic,
        vararg operands: Aarch64Instruction.Operand) = Aarch64Instruction(
        UInt64.fromBits(pc), mnemonic, operands.toList())

    private fun reg(number: Int, width: Aarch64Instruction.Width = Aarch64Instruction.Width.X64) =
        Aarch64Instruction.Register(number, width, Aarch64Instruction.Role.GENERAL,
            Aarch64Instruction.Shift.none(), Aarch64Instruction.Extend.none())

    private fun memory(base: Aarch64Instruction.Register, displacement: Long,
        addressing: Aarch64Instruction.Addressing = Aarch64Instruction.Addressing.OFFSET,
        writeback: Boolean = false) =
        Aarch64Instruction.Memory(base, Optional.empty(), displacement,
            addressing, writeback)

    private fun special(number: Int, width: Aarch64Instruction.Width,
        role: Aarch64Instruction.Role) = Aarch64Instruction.Register(number, width, role,
        Aarch64Instruction.Shift.none(), Aarch64Instruction.Extend.none())

    private fun stxrWord(status: Int, value: Int, base: Int): Int =
        (0xc8007c00L or (status.toLong() shl 16) or (base.toLong() shl 5) or value.toLong()).toInt()

    private fun ldpWord(postIndex: Boolean, first: Int, second: Int, base: Int,
        displacement: Int): Int {
        require(displacement % 8 == 0 && displacement / 8 in -64..63)
        val imm7 = displacement / 8 and 0x7f
        val kind = if (postIndex) 0xa8c00000L else 0xa9400000L
        return (kind or (imm7.toLong() shl 15) or (second.toLong() shl 10) or
            (base.toLong() shl 5) or first.toLong()).toInt()
    }

    private fun cmpRegisterWord(left: Int, right: Int): Int =
        (0xeb00001fL or (right.toLong() shl 16) or (left.toLong() shl 5)).toInt()

    private fun adrpWord(pc: Long, destination: Int, target: Long): Int {
        val delta = ((target and -0x1000L) - (pc and -0x1000L)) shr 12
        require(delta in -0x100000L..0xfffffL)
        val imm21 = delta and 0x1fffffL
        return (0x90000000L or ((imm21 and 3L) shl 29) or
            ((imm21 ushr 2) shl 5) or destination.toLong()).toInt()
    }

    private fun movWZeroWord(destination: Int): Int = 0x2a1f03e0 or destination

    private fun strWPreIndexWord(value: Int, base: Int, displacement: Int): Int {
        require(displacement in -256..255)
        return (0xb8000c00L or ((displacement and 0x1ff).toLong() shl 12) or
            (base.toLong() shl 5) or value.toLong()).toInt()
    }

    private fun subXRegisterWord(destination: Int, left: Int, right: Int): Int =
        (0xcb000000L or (right.toLong() shl 16) or (left.toLong() shl 5) or
            destination.toLong()).toInt()
}
