/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/app/plugin/processors/sleigh/pattern/ContextPattern.java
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
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.util.StringUtilities;

/**
 * Pattern which depends only on the non-instruction stream bits
 * of the context
 */
public class ContextPattern extends DisjointPattern {

	private PatternBlock maskvalue;

	public ContextPattern() {
		maskvalue = null;
	}

	public boolean isMatch(ParserWalker walker, SleighDebugLogger debug)
			throws MemoryAccessException {
		boolean match = maskvalue.isContextMatch(walker);
		debugPatternMatch(debug, walker, match);
		return match;
	}

	private void debugPatternMatch(SleighDebugLogger debug, ParserWalker walker, boolean match) {
		if (debug == null) {
			return;
		}
		debug.append("context pattern: ");
		if (alwaysTrue()) {
			debug.append("always-Matched\n");
		}
		else if (alwaysFalse()) {
			debug.append("always-Failed\n");
		}
		else {

			debug.addContextPattern(maskvalue);

			if (debug.isVerboseEnabled()) {
				debug.append("mask=");
				debug.append(maskvalue.maskvec, -1, 0);
				debug.append("\n");
				int startbit = maskvalue.offset * 8;
				int endbit = startbit + 31 + (32 * (maskvalue.maskvec.length - 1));
				String leader = "context(" + startbit + ".." + endbit + ")=";
				debug.append(StringUtilities.pad(leader, ' ', 22));
				for (int i = 0; i < maskvalue.maskvec.length; i++) {
					if (i != 0) {
						debug.append(".");
					}
					debug.append(
						walker.getParserContext().getContextBytes(maskvalue.offset + (i * 4), 4),
						-1, 0);
				}
				debug.append("\n");
				debug.append("          match-value=");
				debug.append(maskvalue.valvec, -1, 0);
				debug.append(" " + (match ? "Matched" : "Failed") + "\n");

				debug.dumpContextPattern(maskvalue.maskvec, maskvalue.valvec, maskvalue.offset,
					walker.getParserContext());
			}
		}
	}

	public boolean alwaysTrue() {
		return maskvalue.alwaysTrue();
	}

	public boolean alwaysFalse() {
		return maskvalue.alwaysFalse();
	}

	public void decode(Decoder decoder) throws DecoderException {
		int el = decoder.openElement(ELEM_CONTEXT_PAT);
		maskvalue = new PatternBlock(true);
		maskvalue.decode(decoder);
		decoder.closeElement(el);
	}

	public String toString() {
		if (alwaysTrue()) {
			return "always";
		}
		if (alwaysFalse()) {
			return "never";
		}
		return "ctx:" + maskvalue;
	}
}
