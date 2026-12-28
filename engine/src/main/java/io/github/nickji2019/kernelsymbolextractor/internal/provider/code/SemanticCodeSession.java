/*
 * Owns per-call decoding, semantic work budgets, and prepared-resource decoder lifetimes for
 * code-rule evaluation.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.provider.code;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResourcesAccess;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.Aarch64Decoder;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.InstructionSemantics;
import io.github.nickji2019.kernelsymbolextractor.internal.session.OperationCheckpoint;
import io.github.nickji2019.kernelsymbolextractor.internal.session.SourceReader;
import java.nio.ByteOrder;
import java.util.*;

/**
 * One collect owns all semantic bytes, translations, budgets and resource-specific native contexts.
 */
final class SemanticCodeSession {
    /** Process-start diagnostic opt-in; production analysis does not stop at work quotas. */
    static final boolean DEBUG_LIMITS = Boolean.getBoolean("kse.debug.semanticLimits");
    static final int WORD_LIMIT = 4096,
            LIFT_LIMIT = 1024,
            STATE_LIMIT = 8192,
            EXPRESSION_LIMIT = 8192;
    private final PreparedResourcesAccess.CallBorrow borrow;
    private final OperationCheckpoint checkpoint = new OperationCheckpoint();
    private final IdentityHashMap<KernelResource, ResourceState> resources =
            new IdentityHashMap<>();
    private ResourceState head;
    private int words, lifts, states, expressions;

    /** Creates a semantic session that borrows prepared resources for this collection call. */
    SemanticCodeSession(PreparedResourcesAccess.CallBorrow borrow) {
        this.borrow = borrow;
    }

    /**
     * Signals that semantic evaluation must stop, recording its reason and whether evaluation
     * failed.
     */
    static final class Stop extends RuntimeException {
        final String reason;
        final boolean failed;

        /** Creates a stop signal with a reason code and failure classification. */
        Stop(String reason, boolean failed) {
            super(reason);
            this.reason = reason;
            this.failed = failed;
        }
    }

    /** Pairs the instruction record at a code site with its lifted semantics. */
    record Site(CodeWordRecord word, Aarch64Decoder.LiftResult result) {}

    /** Identifies an instruction site by its program counter and image byte offset. */
    private record Coordinate(long pc, long at) {}

    /** Caches instruction words and lifted sites and retains the decoder state for one resource. */
    private static final class ResourceState {
        final SourceReader reader;
        final Map<Long, Integer> words = new HashMap<>();
        final Map<Coordinate, Site> sites = new HashMap<>();
        Aarch64Decoder decoder;
        Stop failure;
        ResourceState next;

        /** Initializes a resource state around its bounded source reader. */
        ResourceState(SourceReader reader) {
            this.reader = reader;
        }
    }

    /** Checks whether the operation has been cancelled or interrupted. */
    void checkpoint() {
        checkpoint.check();
    }

    /** Counts one state; only explicit debug mode enforces a work quota. */
    void stateChange() {
        checkpoint();
        if (++states > STATE_LIMIT && DEBUG_LIMITS) budget();
    }

    /** Counts expression work and checks cancellation, with an optional debug quota. */
    void expression() {
        checkpoint();
        if (++expressions > EXPRESSION_LIMIT && DEBUG_LIMITS) budget();
    }

    /** Stops evaluation when a session work budget is exceeded. */
    private static void budget() {
        throw new Stop("code.budget_exhausted", false);
    }

    /**
     * Reads and lifts the instruction window at the requested code and image coordinates, reusing
     * cached data and enforcing optional debug session limits.
     */
    Site site(
            KernelResource resource, Aarch64Decoder.Factory factory, long pc, long at, long endPc) {
        checkpoint();
        if (pc < 0 || at < 0 || (pc & 3) != 0 || pc > endPc - 16 || at > resource.size() - 16)
            throw new Stop("code.coverage_open", false);
        ResourceState state = resources.get(resource);
        if (state == null) {
            state =
                    new ResourceState(
                            SourceReader.Companion.fromPrepared(borrow, resource, checkpoint));
            resources.put(resource, state);
            // Register the unique owner before opening native state; transfer afterwards cannot
            // allocate.
            state.next = head;
            head = state;
        }
        if (state.failure != null) throw state.failure;
        Coordinate key = new Coordinate(pc, at);
        Site cached = state.sites.get(key);
        if (cached != null) return cached;
        if (DEBUG_LIMITS && lifts >= LIFT_LIMIT) budget();
        List<Integer> window = new ArrayList<>(4);
        for (int i = 0; i < 4; i++) {
            long address = at + i * 4L;
            Integer word = state.words.get(address);
            if (word == null) {
                if (DEBUG_LIMITS && words >= WORD_LIMIT) budget();
                word =
                        state.reader
                                .readFully(address, 4)
                                .asReadOnlyBuffer()
                                .order(ByteOrder.LITTLE_ENDIAN)
                                .getInt();
                state.words.put(address, word);
                words++;
            }
            window.add(word);
        }
        checkpoint();
        if (state.decoder == null) {
            Aarch64Decoder.OpenResult opened = factory.open();
            if (opened instanceof Aarch64Decoder.OpenResult.Failed failure) {
                state.failure =
                        new Stop(
                                "code.decoder_" + failure.failure().name().toLowerCase(Locale.ROOT),
                                failure.failure() != Aarch64Decoder.Failure.NATIVE_UNAVAILABLE);
                throw state.failure;
            }
            state.decoder = ((Aarch64Decoder.OpenResult.Ready) opened).decoder();
        }
        lifts++;
        Aarch64Decoder.LiftResult result = state.decoder.liftWindow(List.copyOf(window), pc);
        checkpoint();
        if (result instanceof Aarch64Decoder.LiftResult.Lifted lifted
                && (lifted.semantics().pc() != pc || lifted.semantics().word() != window.get(0)))
            result = new Aarch64Decoder.LiftResult.Failed(Aarch64Decoder.Failure.SEMANTIC_CONTRACT);
        Site site =
                new Site(
                        new CodeWordRecord(UInt64.fromBits(pc), UInt64.fromBits(at), window.get(0)),
                        result);
        state.sites.put(key, site);
        if (result instanceof Aarch64Decoder.LiftResult.Failed failure)
            state.failure =
                    new Stop(
                            "code.decoder_" + failure.failure().name().toLowerCase(Locale.ROOT),
                            true);
        return site;
    }

    /** Closes every decoder opened by the session and propagates cleanup failures. */
    void close(Throwable primary) {
        Throwable failure = primary;
        for (ResourceState state = head; state != null; state = state.next) {
            if (state.decoder == null) continue;
            try {
                CodeRuleCoordinator.closeDecoder(state.decoder, failure);
            } catch (RuntimeException | Error cleanup) {
                failure = cleanup;
            }
        }
        if (failure != primary) {
            if (failure instanceof Error error) throw error;
            throw (RuntimeException) failure;
        }
    }
}
