/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/app/plugin/processors/sleigh/symbol/ValueSymbol.java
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
package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.app.plugin.processors.sleigh.symbol;

import static io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.pcode.utils.SlaFormat.*;

import java.util.ArrayList;

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.app.plugin.processors.sleigh.*;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.app.plugin.processors.sleigh.expression.PatternExpression;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.app.plugin.processors.sleigh.expression.PatternValue;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.mem.MemoryAccessException;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.pcode.Decoder;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.pcode.DecoderException;

/**
 * A variable with its semantic (and printing) value equal to a fixed
 * mapping of its pattern
 */
public class ValueSymbol extends FamilySymbol {

	protected PatternValue patval;

	public PatternValue getPatternValue() {
		return patval;
	}

	public PatternExpression getPatternExpression() {
		return patval;
	}

	public void getFixedHandle(FixedHandle hand, ParserWalker walker) throws MemoryAccessException {
		hand.space = walker.getConstSpace();
		hand.offset_space = null;
		hand.offset_offset = patval.getValue(walker);
		hand.size = 0;			// Cannot provide size
	}

	public String print(ParserWalker walker) throws MemoryAccessException {
		long val = patval.getValue(walker);
		String res;
		if (val >= 0) {
			res = "0x" + Long.toHexString(val);
		}
		else {
			res = "-0x" + Long.toHexString(-val);
		}
		return res;
	}

	public void printList(ParserWalker walker, ArrayList<Object> list)
			throws MemoryAccessException {
		list.add(walker.getParentHandle());
	}

	public void decode(Decoder decoder, SleighLanguage sleigh) throws DecoderException {
//		int el = decoder.openElement(ELEM_VALUE_SYM);
		patval = (PatternValue) PatternExpression.decodeExpression(decoder, sleigh);
		decoder.closeElementSkipping(ELEM_VALUE_SYM.id());
	}

}
