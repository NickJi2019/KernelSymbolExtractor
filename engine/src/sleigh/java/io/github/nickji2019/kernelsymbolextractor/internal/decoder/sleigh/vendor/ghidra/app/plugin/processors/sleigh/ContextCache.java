/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/app/plugin/processors/sleigh/ContextCache.java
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

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.lang.DisassemblerContext;

import java.math.BigInteger;
import java.util.Arrays;

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.generic.stl.Pair;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.address.Address;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.lang.*;

public class ContextCache {
	private int context_size = 0;
	private Register contextBaseRegister = null;

	Pair <BigInteger, int []> lastValue = null;

	public ContextCache() {
	}

	public void registerVariable(Register register) {
		context_size = (register.getBaseRegister().getMinimumByteSize() + 3) / 4;
		contextBaseRegister = register.getBaseRegister();
	}

	public int getContextSize() {
		return context_size;
	}

	public void getContext(ProcessorContextView ctx, int[] buf) {
		if (contextBaseRegister == null) {
			return;
		}
		RegisterValue contextRegValue = ctx.getRegisterValue(contextBaseRegister);
		if (contextRegValue == null) {
			Arrays.fill(buf, 0);
			return;
		}
		BigInteger contextValue = contextRegValue.getUnsignedValueIgnoreMask();
		int[] words = getWords(contextValue);
		for (int i = 0; i < buf.length; i++) {
			buf[i] = words[i];
		}
	}

	private int[] getWords(BigInteger value) {

		Pair <BigInteger, int []> lastValueTmp = lastValue;
		if (lastValueTmp != null && value.equals(lastValueTmp.first)) {
			return lastValueTmp.second;
		}

		int[] words = new int[context_size];

		byte[] bytes = value.toByteArray();
		int byteIndexDiff = context_size * 4 - bytes.length;
		for (int i = 0; i < context_size; i++) {
			int byteIndex = 4 * i - byteIndexDiff;
			int word = getByte(bytes, byteIndex);
			for (int j = 1; j < 4; j++) {
				word = (word << 8) | getByte(bytes, byteIndex + j);
			}
			words[i] = word;
		}

		lastValueTmp = new Pair<BigInteger, int[]>(value, words);
		lastValue = lastValueTmp;

		return words;
	}

	private int getByte(byte[] bytes, int index) {
		if (index < 0 || index > bytes.length) {
			return 0;
		}
		return bytes[index] & 0xff;
	}

	private void putInt(byte[] bytes, int index, int value) {
		for (int i = 3; i >= 0; i--) {
			bytes[index + i] = (byte) value;
			value >>= 8;
		}
	}

	public void setContext(ProcessorContext ctx, Address addr, int num, int mask, int value) {
		if (ctx instanceof DisassemblerContext context) {
			int byteSize = context_size * 4;
			byte[] bytes = new byte[2 * byteSize];
			putInt(bytes, byteSize + num * 4, value);
			putInt(bytes, num * 4, mask);
			RegisterValue registerValue = new RegisterValue(contextBaseRegister, bytes);
			context.setFutureRegisterValue(addr, registerValue);
		}
	}
}
