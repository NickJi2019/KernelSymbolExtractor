/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/app/plugin/processors/sleigh/symbol/VarnodeListSymbol.java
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
 * Created on Feb 8, 2005
 *
 */
package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.app.plugin.processors.sleigh.symbol;

import static io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.pcode.utils.SlaFormat.*;

import java.util.*;

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.app.plugin.processors.sleigh.*;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.app.plugin.processors.sleigh.expression.PatternExpression;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.app.plugin.processors.sleigh.expression.PatternValue;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.lang.UnknownInstructionException;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.mem.MemoryAccessException;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.pcode.Decoder;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.pcode.DecoderException;

/**
 * A ValueSymbol where the semantic context is obtained by looking
 * up the value in a table of VarnodeSymbols
 */
public class VarnodeListSymbol extends ValueSymbol {

	private VarnodeSymbol[] varnode_table;
	private boolean tableisfilled;

	private void checkTableFill() {
		long min = getPatternValue().minValue();
		long max = getPatternValue().maxValue();
		tableisfilled = (min >= 0) && (max < varnode_table.length);
		for (int i = 0; i < varnode_table.length; ++i) {
			if (varnode_table[i] == null) {
				tableisfilled = false;
			}
		}
	}

	public Constructor resolve(ParserWalker walker, SleighDebugLogger debug)
			throws MemoryAccessException, UnknownInstructionException {
		if (!tableisfilled) {
			long ind = getPatternValue().getValue(walker);
			if ((ind < 0) || (ind >= varnode_table.length) || (varnode_table[(int) ind] == null)) {
				String errmsg = "Failed to resolve varnode <" + getName() + ">, index=" + ind;
				if (debug != null) {
					debug.append(errmsg + "\n");
				}
				throw new UnknownInstructionException(errmsg);
			}
		}
		return null;
	}

	public void getFixedHandle(FixedHandle hand, ParserWalker walker) throws MemoryAccessException {
		int ind = (int) getPatternValue().getValue(walker);
		VarnodeSymbol vnsym = varnode_table[ind];
		// Entry has already been tested for null by the resolve routine
		VarnodeData fix = vnsym.getFixedVarnode();
		hand.space = fix.space;
		hand.offset_space = null;	// Not a dynamic variable
		hand.offset_offset = fix.offset;
		hand.size = fix.size;
	}

	public String print(ParserWalker walker) throws MemoryAccessException {
		int ind = (int) getPatternValue().getValue(walker);
		// Entry has already been tested for null by the resolve routine
		return varnode_table[ind].getName();
	}

	public void decode(Decoder decoder, SleighLanguage sleigh) throws DecoderException {
//		int el = decoder.openElement(ELEM_VARLIST_SYM);
		patval = (PatternValue) PatternExpression.decodeExpression(decoder, sleigh);
		ArrayList<VarnodeSymbol> varnodes = new ArrayList<>();
		SymbolTable symtab = sleigh.getSymbolTable();
		while (decoder.peekElement() != 0) {
			int subel = decoder.openElement();
			if (subel == ELEM_VAR.id()) {
				int id = (int) decoder.readUnsignedInteger(ATTRIB_ID);
				varnodes.add((VarnodeSymbol) symtab.findSymbol(id));
			}
			else {
				varnodes.add(null);
			}
			decoder.closeElement(subel);
		}
		varnode_table = new VarnodeSymbol[varnodes.size()];

		for (int i = 0; i < varnode_table.length; ++i) {
			varnode_table[i] = varnodes.get(i);
		}
		checkTableFill();
		decoder.closeElement(ELEM_VARLIST_SYM.id());
	}
}
