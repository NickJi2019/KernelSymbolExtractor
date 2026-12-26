/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/program/model/address/AbstractAddressSpace.java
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

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.util.*;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.util.exception.AssertException;

abstract class AbstractAddressSpace implements AddressSpace {

	private final int size; // number of address bits
	private final int unitSize; // number of data bytes at each location
	private final int type;
	private final boolean signed;

	protected final long minOffset;
	protected long maxOffset;
	protected final Address minAddress;
	protected Address maxAddress;
	private final long wordAddressMask;
	protected long spaceSize; // number of address locations (2^size * unitSize) - is always even number (spaceSize=0 when all 64-bits of address offset are used)
	protected final int spaceID;

	private Integer hashcode;
	private boolean showSpaceName; // show space name when displaying an address
	private boolean hasMemoryMappedRegisters = false;

	/**
	 * Constructs a new address space with the given name, bit size, type and unique value.
	 * @param size the number of bits required to represent the largest address
	 * the space.
	 * @param unitSize number of bytes contained at each addressable location (i.e., word-size in bytes)
	 * @param type the type of the space
	 * @param unique the unique id for this space.
	 */
	protected AbstractAddressSpace(int size, int unitSize, int type, int unique) {

		this.size = size;
		this.unitSize = unitSize;
		this.type = type;

		showSpaceName = (type != TYPE_RAM) || isOverlaySpace();

		if (type == TYPE_NONE) {
			// Intended for special purpose non-physical address space and single address
			minOffset = maxOffset = 0; // single address at offset-0
			minAddress = maxAddress = getUncheckedAddress(0);
			signed = false;
			spaceSize = 0; // (spaceSize=0 for 64-bit space)
			wordAddressMask = -1;
			spaceID = -1;
			return;
		}

		if (unique < 0 || unique > Short.MAX_VALUE) {
			throw new IllegalArgumentException(
				"Unique space id must be between 0 and " + Short.MAX_VALUE + " inclusive");
		}

		if ((bitsConsumedByUnitSize() + size) > 64) {
			throw new IllegalArgumentException(
				"Unsupport address space size (2^size * wordsize > 2^64)");
		}
		if (size == 64) {
			spaceSize = 0; // (spaceSize=0 for 64-bit space)
			wordAddressMask = -1;
		}
		else {
			spaceSize = ((long) unitSize) << size;
			wordAddressMask = (1L << size) - 1;
		}
		signed = (type == AddressSpace.TYPE_CONSTANT || type == AddressSpace.TYPE_STACK);

		if (signed) {
			maxOffset = (spaceSize - 1) >>> 1;
			minOffset = -maxOffset - 1;
		}
		else {
			maxOffset = spaceSize - 1;
			minOffset = 0;
		}
		maxAddress = getUncheckedAddress(maxOffset);
		minAddress = getUncheckedAddress(minOffset);

		// Incorporation of size component if for backward compatibility only
		int logsize = 7;
		switch (size) {
			case 8:
				logsize = 0;
				break;
			case 16:
				logsize = 1;
				break;
			case 32:
				logsize = 2;
				break;
			case 64:
				logsize = 3;
				break;
		}

		// space id includes space and size info.
		this.spaceID = (unique << ID_UNIQUE_SHIFT) | (logsize << ID_SIZE_SHIFT) | type;
	}

	private int bitsConsumedByUnitSize() {
		if (unitSize < 1 || unitSize > 8) {
			throw new IllegalArgumentException("Unsupported unit size: " + unitSize);
		}
		int cnt = 0;
		for (int test = unitSize - 1; test != 0; test >>= 1) {
			++cnt;
		}
		return cnt;
	}

	public boolean hasSignedOffset() {
		return signed;
	}

	public int getSize() {
		return size;
	}

	public int getAddressableUnitSize() {
		return unitSize;
	}

	public long getAddressableWordOffset(long byteOffset) {
		boolean isNegative = false;
		if (signed && byteOffset < 0) {
			byteOffset = -byteOffset;
			isNegative = true;
		}

		long offset = getUnsignedWordOffset(byteOffset, unitSize);
		if (isNegative) {
			offset = -offset;
		}
		return offset;
	}

	private static long getUnsignedWordOffset(long byteOffset, int wordSize) {
		switch (wordSize) {
			case 1:
				return byteOffset;
			case 2:
				return byteOffset >>> 1;
			case 4:
				return byteOffset >>> 2;
			case 8:
				return byteOffset >>> 3;
		}
		return MathUtilities.unsignedDivide(byteOffset, wordSize);
	}

	public int getPointerSize() {
		int ptrSize = size / 8;
		if (size % 8 != 0) {
			++ptrSize;
		}
		return ptrSize;
	}

	public int getType() {
		return type;
	}

	/**
	 * Returns the unique id value for this space.
	 */

	public int getUnique() {
		return spaceID >> ID_UNIQUE_SHIFT;
	}

	public Address getAddress(long offset, boolean isAddressableWordOffset)
			throws AddressOutOfBoundsException {
		long byteOffset = isAddressableWordOffset ? (offset * unitSize) : offset;
		return getAddress(byteOffset);
	}

	public Address getTruncatedAddress(long offset, boolean isAddressableWordOffset) {
		long truncatedOffset = isAddressableWordOffset ? truncateAddressableWordOffset(offset)
				: truncateOffset(offset);
		try {
			return getAddress(truncatedOffset, isAddressableWordOffset);
		}
		catch (AddressOutOfBoundsException e) {
			throw new AssertException(e); // should not happen when offset is truncated
		}
	}

	public long subtract(Address addr1, Address addr2) {
		AddressSpace space1 = addr1.getAddressSpace();
		AddressSpace space2 = addr2.getAddressSpace();
		if (!space1.equals(space2)) {
			// if the two spaces are actually based in the same space, calculate the offset
			int base1 = space1.getSpaceID();
			int base2 = space2.getSpaceID();
			if (base1 != base2) {
				throw new IllegalArgumentException("Address are in different spaces " +
					addr1.getAddressSpace().getName() + " != " + addr2.getAddressSpace().getName());
			}
		}
		return addr1.getOffset() - addr2.getOffset();
	}

	public Address subtractNoWrap(Address addr, long displacement) throws AddressOverflowException {
		if (displacement < 0) {
			if (displacement == Long.MIN_VALUE) {
				throw new AddressOverflowException("Address Overflow in subtract: " + addr +
					" - 0x" + Long.toHexString(displacement));
			}
			return addNoWrap(addr, -displacement);
		}

		testAddressSpace(addr);
		if (displacement > spaceSize && spaceSize != 0) {
			throw new AddressOverflowException(
				"Address Overflow in subtract: " + addr + " - 0x" + Long.toHexString(displacement));
		}
		long addrOff = addr.getOffset();
		long result = addrOff - displacement;

		// An integer underflow occurred if:
		//   1) the result is less than the address space's min address, or
		//   2) if the result is greater than the starting addr
		if (signed) {
			if (result < minAddress.getOffset() || result > addrOff) {
				throw new AddressOverflowException(
					String.format("Address Overflow in subtract: %s - 0x%x", addr, displacement));
			}
		}
		else {
			if (Long.compareUnsigned(addrOff, result) < 0) {
				throw new AddressOverflowException(
					String.format("Address Overflow in subtract: %s - 0x%x", addr, displacement));
			}
		}
		return getUncheckedAddress(result);
	}

	public Address addWrap(Address addr, long displacement) {
		testAddressSpace(addr);
		return getUncheckedAddress(truncateOffset(addr.getOffset() + displacement));
	}

	public Address addNoWrap(Address addr, long displacement) throws AddressOverflowException {

		if (displacement == 0) {
			return addr;
		}
		if (displacement < 0) {
			return subtractNoWrap(addr, -displacement);
		}

		testAddressSpace(addr);
		if (displacement > spaceSize && spaceSize != 0) {
			throw new AddressOverflowException(
				"Address Overflow in add: " + addr + " + 0x" + Long.toHexString(displacement));
		}
		long addrOff = addr.getOffset();
		long result = addrOff + displacement;

		// An integer overflow occurred if:
		//   1) the result is larger than the address space's max address (a no-op when unsigned && maxaddr=MAX_UINT64)
		// or
		//   2) if the result is less than the starting addr (because result exceeded MAX_UINT64)
		if (signed) {
			if (result < addrOff || result > maxAddress.getOffset()) {
				throw new AddressOverflowException(
					String.format("Address Overflow in add: %s 0x%x", addr, displacement));
			}
		}
		else {
			if (Long.compareUnsigned(maxAddress.getOffset(), result) < 0 ||
				Long.compareUnsigned(result, addrOff) < 0) {
				throw new AddressOverflowException(
					String.format("Address Overflow in add: %s 0x%x", addr, displacement));
			}
		}
		return getUncheckedAddress(result);
	}

	public Address add(Address addr, long displacement) throws AddressOutOfBoundsException {
		try {
			return addNoWrap(addr, displacement);
		}
		catch (AddressOverflowException e) {
			throw new AddressOutOfBoundsException(e.getMessage());
		}
	}

	public boolean isSuccessor(Address addr1, Address addr2) {
		if (!addr1.getAddressSpace().equals(addr2.getAddressSpace())) {
			return false;
		}

		if (maxAddress.getOffset() == addr1.getOffset()) {
			return false;
		}
		return addr1.getOffset() == addr2.getOffset() - 1;
	}

	public Address getMaxAddress() {
		return maxAddress;
	}

	public Address getMinAddress() {
		return minAddress;
	}

	public int compareTo(AddressSpace space) {
		if (space == this) {
			return 0;
		}

		if (hashCode() == space.hashCode() &&
			// hashcode factors name and type
			type == space.getType() && getName().equals(space.getName()) &&
			getClass().equals(space.getClass())) {
			// This is not intended to handle complete mixing of address spaces
			// from multiple sources (i.e., language provider / address factory).
			// It is intended to handle searching for a single address from one
			// source within a list/set of addresses from a second source.
			return 0;
		}

		int c = getSpaceID() - space.getSpaceID();
		if (c == 0) {
			c = getClass().getName().compareTo(space.getClass().getName());
		}
		return c;
	}

	public boolean equals(Object obj) {
		if (obj == this) {
			return true;
		}
		if (obj == null) {
			return false;
		}
		if (getClass() != obj.getClass()) {
			return false;
		}
		if (hashCode() != obj.hashCode()) {
			return false;
		}

		AddressSpace s = (AddressSpace) obj;
		if (type != s.getType() || size != s.getSize() || !getName().equals(s.getName())) {
			return false;
		}

		return true;
	}

	/**
	 * Compute the fixed hashcode for this address space.
	 * @return computed hash code
	 */
	abstract int computeHashCode();

	public final int hashCode() {
		if (hashcode == null) {
			hashcode = computeHashCode();
		}
		return hashcode;
	}

	public int getSpaceID() {
		return spaceID;
	}

	protected void testAddressSpace(Address addr) {
		if (!this.equals(addr.getAddressSpace())) {
			throw new IllegalArgumentException("Address space for " + addr + " (" +
				addr.getAddressSpace().getName() + ") does not match " + getName());
		}
	}

	public String toString() {
		return getName() + Address.SEPARATOR;
	}

	public boolean showSpaceName() {
		return showSpaceName;
	}

	/**
	 * Instantiates an address within this space.
	 * No offset validation should be performed.
	 * @param offset address offset
	 * @return requested unchecked address
	 */
	protected abstract Address getUncheckedAddress(long offset);

	/**
	 * No overlay translation necessary, this is a base addressSpace.
	 *
	 *  (non-Javadoc)
	 * @see io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.address.AddressSpace#getOverlayAddress(io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.address.Address)
	 */

	public Address getOverlayAddress(Address addr) {
		return addr;
	}

	public long makeValidOffset(long offset) throws AddressOutOfBoundsException {
		if (size == 64 || spaceSize == 0) {
			return offset;
		}
		if ((offset >= minOffset && offset <= maxOffset)) {
			return offset;
		}
		if (signed) {
			if (offset > maxOffset && offset < spaceSize) {
				// sign extend negative offset
				return offset - spaceSize;
			}
		}
		else {
			if (offset < 0 && offset >= -maxOffset - 1) {
				// recover from accidental sign extension
				return offset + spaceSize;
			}
		}
		String max = Long.toHexString(maxOffset);
		String min = Long.toHexString(minOffset);
		throw new AddressOutOfBoundsException("Offset must be between 0x" + min + " and 0x" + max +
			", got 0x" + Long.toHexString(offset) + " instead!");
	}

	public long truncateOffset(long offset) {
		if ((offset >= minOffset && offset <= maxOffset) || spaceSize == 0) {
			return offset;
		}
		if (signed) {
			offset = (offset + maxOffset + 1) % spaceSize;
			if (offset < 0) {
				offset += spaceSize;
			}
			return offset - maxOffset - 1;
		}
		// TODO: this could be a problem for large signed offset values within an unsigned space
		offset = offset % spaceSize;
		if (offset < 0) {
			offset += spaceSize;
		}
		return offset;
	}

	public long truncateAddressableWordOffset(long wordOffset) {
		return wordOffset & wordAddressMask;
	}

	public boolean isMemorySpace() {
		return type == TYPE_RAM || type == TYPE_CODE || type == TYPE_OTHER || type == TYPE_DELETED;
	}

	public boolean isRegisterSpace() {
		return type == TYPE_REGISTER;
	}

	public boolean isStackSpace() {
		return type == TYPE_STACK;
	}

	public boolean isOverlaySpace() {
		return false;
	}

	public void setShowSpaceName(boolean b) {
		showSpaceName = b;
	}

	public boolean hasMappedRegisters() {
		return hasMemoryMappedRegisters;
	}

	/**
	 * Tag this memory space as having memory mapped registers
	 *
	 * @param hasRegisters true if it has registers, false otherwise
	 */
	public void setHasMappedRegisters(boolean hasRegisters) {
		hasMemoryMappedRegisters = hasRegisters;
	}

}
