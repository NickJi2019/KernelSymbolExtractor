/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/app/plugin/processors/sleigh/ContextCommit.java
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
package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.app.plugin.processors.sleigh;

import static io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.pcode.utils.SlaFormat.*;

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.app.plugin.processors.sleigh.symbol.TripleSymbol;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.mem.MemoryAccessException;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.pcode.Decoder;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.pcode.DecoderException;

public class ContextCommit implements ContextChange {

	private TripleSymbol sym;
	private int num;
	private int mask;

	public ContextCommit() {
		sym = null;
	}

	public void apply(ParserWalker walker, SleighDebugLogger debug) throws MemoryAccessException {
		walker.getParserContext().addCommit(walker.getState(), sym, num, mask);
		if (debug != null) {
			debug.dumpGlobalSet(walker.getParserContext(), walker.getState(), sym, num, mask,
				walker.getParserContext().getContextBytes()[num] & mask);
		}
	}

	public void decode(Decoder decoder, SleighLanguage lang) throws DecoderException {
		int el = decoder.openElement(ELEM_COMMIT);
		int id = (int) decoder.readUnsignedInteger(ATTRIB_ID);
		sym = (TripleSymbol) lang.getSymbolTable().findSymbol(id);
		num = (int) decoder.readSignedInteger(ATTRIB_NUMBER);
		mask = (int) decoder.readUnsignedInteger(ATTRIB_MASK);
		decoder.closeElement(el);
	}

}
