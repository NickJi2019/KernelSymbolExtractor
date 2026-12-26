/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/program/model/lang/InstructionPrototype.java
 * Modified for KSE: private namespace and standalone runtime source subset.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.lang;

import java.io.IOException;
import java.util.ArrayList;

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.address.Address;

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.mem.MemBuffer;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.mem.MemoryAccessException;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.pcode.*;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.scalar.Scalar;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.symbol.FlowType;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.symbol.RefType;

/**
 * InstructionPrototype is designed to describe one machine level instruction. A language parser can
 * return the same InstructionProtoype object for the same type node. Prototypes for instructions
 * will normally be fixed for a node.
 */
public interface InstructionPrototype {
	/** Sentinel value to indicate an invalid depth change */
	public static final int INVALID_DEPTH_CHANGE = 1 << 24;

	/**
	 * {@return a new instance of an instruction {@link ParserContext}}
	 *
	 * @param buf the memory from which this prototype was parsed, or an equivalent cache
	 * @param processorContext the (incoming) processor context during parse
	 * @throws MemoryAccessException if the memory buffer cannot be accessed
	 */
	public ParserContext getParserContext(MemBuffer buf, ProcessorContextView processorContext)
			throws MemoryAccessException;

	/**
	 * {@return true if instruction prototype expects one or more delay slotted instructions to
	 * exist}
	 */
	public boolean hasDelaySlots();

	/**
	 * {@return true if instruction semantics contain a reference to {@code inst_next2}}.
	 */
	public boolean hasNext2Dependency();

	/**
	 * {@return the length in bytes of this prototype}
	 */
	public int getLength();

	/**
	 * {@return the p-code operations (micro code) that this instruction performs}
	 * <p>
	 * This will return an empty array if the language does not support p-code for this instruction.
	 *
	 * @param context the instruction context
	 * @param override if not null, may indicate that different elements of the pcode generation are
	 *            overridden
	 */
	public PcodeOp[] getPcode(InstructionContext context);

}
