/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/app/plugin/processors/sleigh/pattern/CombinePattern.java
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
/*
 * Created on Feb 7, 2005
 *
 */
package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.app.plugin.processors.sleigh.pattern;

import static io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.pcode.utils.SlaFormat.*;

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.app.plugin.processors.sleigh.ParserWalker;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.app.plugin.processors.sleigh.SleighDebugLogger;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.mem.MemoryAccessException;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.pcode.Decoder;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.pcode.DecoderException;

/**
 * A pattern that has both an instruction part and non-instruction part
 */
public class CombinePattern extends DisjointPattern {

	private ContextPattern context;		// Context piece
	private InstructionPattern instr;	// Instruction piece

	public CombinePattern() {
		context = null;
		instr = null;
	}

	public boolean isMatch(ParserWalker walker, SleighDebugLogger debug)
			throws MemoryAccessException {

		debugNextMatch(debug, true);
		boolean match = instr.isMatch(walker, debug);

		debugNextMatch(debug, false);
		if (match || debug != null) {
			match &= context.isMatch(walker, debug);
		}

		debugDone(debug, match);
		return match;
	}

	private void debugDone(SleighDebugLogger debug, boolean match) {
		if (debug != null) {
			debug.endPatternGroup(match);
			debug.dropIndent();
			debug.append(") " + (match ? "Matched" : "Failed") + "\n");
		}
	}

	private void debugNextMatch(SleighDebugLogger debug, boolean isFirst) {
		if (debug == null) {
			return;
		}
		if (isFirst) {
			debug.startPatternGroup(null);
			debug.append("(  ");
		}
		else {
			debug.dropIndent();
			debug.append(") -and- (\n");
		}
		debug.indent();
	}

	public void decode(Decoder decoder) throws DecoderException {
		int el = decoder.openElement(ELEM_COMBINE_PAT);
		context = new ContextPattern();
		context.decode(decoder);
		instr = new InstructionPattern();
		instr.decode(decoder);
		decoder.closeElement(el);
	}

	public String toString() {
		if (context.alwaysTrue()) {
			return instr.toString();
		}
		if (instr.alwaysTrue()) {
			return context.toString();
		}
		if (context.alwaysFalse() || instr.alwaysFalse()) {
			return "never";
		}
		return "cmb:(" + context + "," + instr + ")";
	}
}
