/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/app/plugin/processors/sleigh/expression/ContextField.java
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
package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.app.plugin.processors.sleigh.expression;

import static io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.pcode.utils.SlaFormat.*;

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.app.plugin.processors.sleigh.ParserWalker;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.app.plugin.processors.sleigh.SleighLanguage;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.mem.MemoryAccessException;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.pcode.Decoder;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.pcode.DecoderException;

/**
 * Contiguous bits in the non-instruction part of the context interpreted
 * as an integer value
 */
public class ContextField extends PatternValue {

	private int startbit, endbit;
	private int startbyte, endbyte;
	private int shift;
	private boolean signbit;

	public int hashCode() {
		int result = 0;
		result += startbit;
		result *= 31;
		result += endbit;
		// NOTE: start/end byte and shift are subsumed by bits
		result *= 31;
		result += Boolean.hashCode(signbit);
		return result;
	}

	public boolean equals(Object obj) {
		if (!(obj instanceof ContextField)) {
			return false;
		}
		ContextField that = (ContextField) obj;
		if (this.startbit != that.startbit) {
			return false;
		}
		if (this.endbit != that.endbit) {
			return false;
		}
		if (this.signbit != that.signbit) {
			return false;
		}
		return true;
	}

	public int getStartBit() {
		return startbit;
	}

	public int getEndBit() {
		return endbit;
	}

	public long minValue() {
		return 0;
	}

	public long maxValue() {
		long res = -1;
		res <<= (endbit - startbit);
		res <<= 1;
		return ~res;
	}

	public long getValue(ParserWalker walker) throws MemoryAccessException {
		long res = getContextBytes(walker);
		res >>= shift;
		if (signbit) {
			res = TokenField.signExtend(res, endbit - startbit);
		}
		else {
			res = TokenField.zeroExtend(res, endbit - startbit);
		}
		return res;
	}

	public void decode(Decoder decoder, SleighLanguage lang) throws DecoderException {
		int el = decoder.openElement(ELEM_CONTEXTFIELD);
		signbit = decoder.readBool(ATTRIB_SIGNBIT);
		startbit = (int) decoder.readSignedInteger(ATTRIB_STARTBIT);
		endbit = (int) decoder.readSignedInteger(ATTRIB_ENDBIT);
		startbyte = (int) decoder.readSignedInteger(ATTRIB_STARTBYTE);
		endbyte = (int) decoder.readSignedInteger(ATTRIB_ENDBYTE);
		shift = (int) decoder.readSignedInteger(ATTRIB_SHIFT);
		decoder.closeElement(el);
	}

	/**
	 * Build a long from the context bytes at the current point in the instruction parse
	 * @param walker is the parsing state
	 * @return the recover value
	 */
	private long getContextBytes(ParserWalker walker) {
		long res = 0;
		int tmp;
		int size;
		int bs = startbyte;

		size = endbyte - bs + 1;
		while (size >= 4) {
			tmp = walker.getContextBytes(bs, 4);
			res <<= 32;
			res |= tmp;
			bs += 4;
			size = endbyte - bs + 1;
		}
		if (size > 0) {
			tmp = walker.getContextBytes(bs, size);
			res <<= 8 * size;
			res |= tmp;
		}
		return res;
	}

	public boolean hasSignbit() {
		return signbit;
	}

	public String toString() {
		StringBuilder sb = new StringBuilder("[ctx(" + startbit + "," + endbit + ")");
		if (signbit) {
			sb.append(", signed");
		}
		sb.append(", bytes " + startbyte + "-" + endbyte);
		sb.append(", shift=" + shift);
		sb.append("]");
		return sb.toString();
	}
}
