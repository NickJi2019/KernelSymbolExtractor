/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/app/plugin/processors/sleigh/pattern/PatternBlock.java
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

import java.util.ArrayList;

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.app.plugin.processors.sleigh.ParserWalker;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.mem.MemoryAccessException;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.pcode.Decoder;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.pcode.DecoderException;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.util.NumericUtilities;

/**
 * A mask/value pair viewed as two bitstreams
 */
public class PatternBlock {
	int offset;					// Offset first to non-zero byte of mask
	int nonzerosize;			// Last byte(+1) containing nonzero mask
	int[] maskvec;				// mask
	int[] valvec;				// value

	private static int[] eraseArray(int[] array, int start, int end) {
		int delsize = end - start;
		int newsize = array.length - delsize;
		int[] res = new int[newsize];
		for (int i = 0; i < start; ++i) {
			res[i] = array[i];
		}
		for (int i = end; i < array.length; ++i) {
			res[i - delsize] = array[i];
		}
		return res;
	}

	public int[] getMaskVector() {
		return maskvec;
	}

	private void normalize() {
		if (nonzerosize <= 0) {	// Check if alwaystrue or alwaysfalse
			offset = 0;
			maskvec = null;
			valvec = null;
			return;
		}
		int iter1 = 0;
		int iter2 = 0;		// Cut zeros from beginning of mask
		while ((iter1 != maskvec.length) && (maskvec[iter1] == 0)) {
			iter1++;
			iter2++;
			offset += 4;	// Sizeof int
		}
		maskvec = eraseArray(maskvec, 0, iter1);
		valvec = eraseArray(valvec, 0, iter2);

		if (maskvec.length != 0) {
			int suboff = 0;		// Cut off unaligned zeros from beginning
			int tmp = maskvec[0];
			while (tmp != 0) {
				suboff += 1;
				tmp >>>= 8;
			}
			suboff = 4 - suboff;
			if (suboff != 0) {
				offset += suboff;	// Slide up maskvec by suboff bytes
				for (int i = 0; i < maskvec.length - 1; ++i) {
					tmp = maskvec[i] << (suboff * 8);
					tmp |= (maskvec[i + 1] >>> ((4 - suboff) * 8));
					maskvec[i] = tmp;
				}
				maskvec[maskvec.length - 1] <<= suboff * 8;
				for (int i = 0; i < valvec.length - 1; ++i) {	// Slide up valvec
					tmp = valvec[i] << (suboff * 8);
					tmp |= (valvec[i] >>> ((4 - suboff) * 8));
					valvec[i] = tmp;
				}
				valvec[valvec.length - 1] <<= suboff * 8;
			}

			iter1 = maskvec.length;		// Cut zeros from end of mask
			iter2 = valvec.length;
			while (iter1 != 0) {
				--iter1;
				--iter2;
				if (maskvec[iter1] != 0) {
					break;	// Find last non-zero
				}
			}
			if (iter1 != maskvec.length) {
				iter1++;			// Find first zero,in last zero chain
				iter2++;
			}
			maskvec = eraseArray(maskvec, iter1, maskvec.length);
			valvec = eraseArray(valvec, iter2, valvec.length);
		}

		if (maskvec.length == 0) {
			offset = 0;
			nonzerosize = 0;	// Always true
			maskvec = null;
			valvec = null;
			return;
		}
		nonzerosize = maskvec.length * 4;
		int tmp = maskvec[maskvec.length - 1];	// tmp must be nonzero
		while ((tmp & 0xff) == 0) {
			nonzerosize -= 1;
			tmp >>>= 8;
		}
	}

	public PatternBlock(int off, int msk, int val) {
		offset = off;
		maskvec = new int[1];
		maskvec[0] = msk;
		valvec = new int[1];
		valvec[0] = val;
		nonzerosize = 4;	// Assume all non-zero bytes before normalization
		normalize();
	}

	public PatternBlock(boolean tf) {
		offset = 0;
		if (tf) {
			nonzerosize = 0;
		}
		else {
			nonzerosize = -1;
		}
		maskvec = null;
		valvec = null;
	}

	public Object clone() {
		PatternBlock res = new PatternBlock(true);
		res.offset = offset;
		res.nonzerosize = nonzerosize;
		res.maskvec = maskvec.clone();
		res.valvec = valvec.clone();
		return res;
	}

	public boolean alwaysTrue() {
		return (nonzerosize == 0);
	}

	public boolean alwaysFalse() {
		return (nonzerosize == -1);
	}

	public boolean isInstructionMatch(ParserWalker walker) {
		if (nonzerosize <= 0) {
			return (nonzerosize == 0);
		}
		int off = offset;
		try {
			for (int i = 0; i < maskvec.length; ++i) {
				int data = walker.getInstructionBytes(off, 4);
				if ((maskvec[i] & data) != valvec[i]) {
					return false;
				}
				off += 4;
			}
			return true;
		}
		catch (MemoryAccessException e) {
			return false;
		}
	}

	public boolean isContextMatch(ParserWalker walker) {
		if (nonzerosize <= 0) {
			return (nonzerosize == 0);
		}
		int off = offset;
		for (int i = 0; i < maskvec.length; ++i) {
			int data = walker.getContextBytes(off, 4);
			if ((maskvec[i] & data) != valvec[i]) {
				return false;
			}
			off += 4;
		}
		return true;
	}

	public void decode(Decoder decoder) throws DecoderException {
		int el = decoder.openElement(ELEM_PAT_BLOCK);
		offset = (int) decoder.readSignedInteger(ATTRIB_OFF);
		nonzerosize = (int) decoder.readSignedInteger(ATTRIB_NONZERO);
		ArrayList<Integer> masks = new ArrayList<>();
		ArrayList<Integer> vals = new ArrayList<>();
		while (decoder.peekElement() == ELEM_MASK_WORD.id()) {
			decoder.openElement();
			masks.add((int) decoder.readUnsignedInteger(ATTRIB_MASK));
			vals.add((int) decoder.readUnsignedInteger(ATTRIB_VAL));
			decoder.closeElement(ELEM_MASK_WORD.id());
		}
		maskvec = new int[masks.size()];
		valvec = new int[vals.size()];
		for (int i = 0; i < maskvec.length; ++i) {
			maskvec[i] = masks.get(i);
			valvec[i] = vals.get(i);
		}
		decoder.closeElement(el);
	}

	public String toString() {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < offset; i++) {
			sb.append("SS:");
		}
		for (int i = 0; i < maskvec.length; i++) {
			if (i != 0) {
				sb.append(':');
			}
			sb.append(NumericUtilities.convertMaskedValueToHexString(maskvec[i], valvec[i], 8,
				false, 2, ":"));
		}
		if (sb.length() == 0) {
			return "[]";
		}
		return sb.toString();
	}

	protected static final int SHAMT = 24;
	protected static final int LEFT_BYTE = 0xff << SHAMT;

}
