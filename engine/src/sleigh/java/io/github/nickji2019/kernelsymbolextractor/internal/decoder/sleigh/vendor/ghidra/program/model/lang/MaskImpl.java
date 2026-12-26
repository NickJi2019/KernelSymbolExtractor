/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/program/model/lang/MaskImpl.java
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

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.mem.MemBuffer;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.mem.MemoryAccessException;

import java.io.Serializable;

/**
 * Implements the Mask interface as a byte array.
 */
public class MaskImpl implements Mask, Serializable {
	private final static long serialVersionUID = 1;

	private byte[] mask;

	/**
	* Construct a mask from a byte array.
	*
	* @param msk the bits that make up the mask.
	*/

	public MaskImpl(byte[] msk) {
		if (msk == null)
			throw new IllegalArgumentException();
		mask = new byte[msk.length];
		System.arraycopy(msk, 0, mask, 0, msk.length);
	}

	/**
	 *
	 * @see java.lang.Object#equals(java.lang.Object)
	 */

	public boolean equals(Object obj) {
		if (obj instanceof Mask) {
			return equals(((Mask) obj).getBytes());
		}
		return false;

	}

	/**
	 *
	 * @see io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.lang.Mask#equals(byte[])
	 */

	public boolean equals(byte[] otherMask) {
		if (otherMask == null || otherMask.length != mask.length) {
			return false;
		}

		for (int i = 0; i < mask.length; i++) {
			if (mask[i] != otherMask[i])
				return false;
		}

		return true;
	}

	/**
	 *
	 * @see java.lang.Object#toString()
	 */

	public String toString() {
		int b;
		String s = "", t;
		for (int i = 0; i < mask.length; i++) {
			b = 0x0ff & mask[i];
			t = Integer.toString(b, 16);
			if (1 == t.length())
				t = "0" + t;
			s += t;
		}
		return s.toUpperCase();
	}

	/**
	 *
	 * @see io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.lang.Mask#getBytes()
	 */

	public byte[] getBytes() {
		return mask;
	}
}
