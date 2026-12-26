/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/program/model/address/GenericAddress.java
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
package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.address;

import java.math.BigInteger;

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.util.NumericUtilities;

/**
 * Generic implementation of the Address interface.  Consists of an
 * Address Space, an offset, and a namespace id.
 */
public class GenericAddress implements Address {
	private static final int MAXIMUM_DIGITS = 16;

	private static final int MINIMUM_DIGITS = 8;

	protected static final String zeros = "0000000000000000";

	public final static String STACK_ADDRESS_PREFIX = "Stack[";
	public final static String STACK_ADDRESS_SUFFIX = "]"; // parse code assumes length == 1

	protected AddressSpace addrSpace;
	protected long offset;

	/**
	 * Constructs a new Generic address with the given offset within the given address space.
	 * Offset is not validated against address space.
	 * @param offset the offset within the space for the new address
	 * @param addrSpace The Address space of the new address
	 */
	GenericAddress(long offset, AddressSpace addrSpace) {
		this.addrSpace = addrSpace;
		this.offset = offset;
	}

	/**
	 * Constructs a new Generic address with the given offset within the given address space
	 * @param addrSpace The Address space of the new address
	 * @param offset the offset within the space for the new address
	 * @throws AddressOutOfBoundsException if the offset is less than 0 or greater
	 * than the max offset allowed for this space.
	 */
	GenericAddress(AddressSpace addrSpace, long offset) {
		this.offset = addrSpace.makeValidOffset(offset);
		this.addrSpace = addrSpace;
	}

	public long getOffset() {
		return offset;
	}

	public long getAddressableWordOffset() {
		return addrSpace.getAddressableWordOffset(offset);
	}

	public AddressSpace getAddressSpace() {
		return addrSpace;
	}

	public long subtract(Address addr) {
		return addrSpace.subtract(this, addr);
	}

	public Address addNoWrap(long displacement) throws AddressOverflowException {
		if (displacement == 0)
			return this;
		return addrSpace.addNoWrap(this, displacement);
	}

	public Address add(long displacement) {
		if (displacement == 0)
			return this;
		return addrSpace.add(this, displacement);
	}

	public boolean isSuccessor(Address addr) {
		return addrSpace.isSuccessor(this, addr);
	}

	public int compareTo(Address a) {
		int comp = addrSpace.compareTo(a.getAddressSpace());
		if (comp != 0) {
			return comp;
		}
		long otherOffset = a.getOffset();
		if (addrSpace.hasSignedOffset()) {
			return Long.compare(offset, otherOffset);
		}
		return Long.compareUnsigned(offset, otherOffset);
	}

	public boolean equals(Object o) {
		if (this == o) {
			return true;
		}
		if (!(o instanceof GenericAddress addr)) {
			return false;
		}
		return offset == addr.offset && addrSpace.equals(addr.getAddressSpace());
	}

	public int hashCode() {
		int hash1 = addrSpace.hashCode();
		int hash3 = (int) (offset >> 32) ^ (int) offset;
		return (hash1 << 16) ^ hash3;
	}

	public String toString() {
		return toString(addrSpace.showSpaceName(), MINIMUM_DIGITS);
	}

	public String toString(boolean showAddressSpace) {
		return toString(showAddressSpace, MINIMUM_DIGITS);
	}

	public String toString(boolean showAddressSpace, int minNumDigits) {

		boolean stackFormat = false;
		StringBuilder buf = new StringBuilder();
		if (addrSpace.isStackSpace()) {
			stackFormat = true;
			buf.append(STACK_ADDRESS_PREFIX);
			minNumDigits = 1;
		}
		else if (showAddressSpace) {
			buf.append(addrSpace.toString());
		}

		int unitSize = addrSpace.isStackSpace() ? 1 : addrSpace.getAddressableUnitSize();
		int maxDigitsSizeForSpace = ((addrSpace.getSize() - 1) / 4) + 1;
//		if (unitSize > 1) {
//			maxDigitsSizeForSpace /= 2;	//addressSpaces with unitsize > 1, have twice the bitSize that they
//										// should to account for bits for the mod part.
//		}

		int padSize = Math.min(minNumDigits, maxDigitsSizeForSpace);

		long displayOffset = offset;
		if (stackFormat) {
			if (displayOffset < 0) {
				buf.append("-");
				displayOffset = -displayOffset;
			}
			buf.append("0x");
		}
		long mod = 0;
		if (unitSize > 1) {
			mod = Long.remainderUnsigned(displayOffset, unitSize);
			displayOffset = addrSpace.getAddressableWordOffset(displayOffset);
		}

		String addressString = Long.toHexString(displayOffset);
		int numHexDigits = addressString.length();
		int numZerosToPad = Math.max(padSize - numHexDigits, 0);
		for (int i = 0; i < numZerosToPad; i++) {
			buf.append('0');
		}
		buf.append(addressString);
		if (mod != 0) {
			buf.append('.');
			buf.append(Long.toHexString(mod));
		}
		if (stackFormat) {
			buf.append(STACK_ADDRESS_SUFFIX);
		}
		return buf.toString();
	}

	public Address next() {
		if (addrSpace.getMaxAddress().getOffset() == offset) {
			return null;
		}
		return addrSpace.addWrap(this, 1);
	}

}
