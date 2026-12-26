/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/program/model/address/SegmentedAddressSpace.java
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

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.util.NumericUtilities;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.util.StringUtilities;

/**
 * Address Space for dealing with (intel) segmented address spaces.
 * It understands the mapping between the segmented encoding (seg:offset) and
 * the flat address encoding necessary to produce an Address object that can be
 * used by other analyses.  This mapping is inherent in protected methods:
 *   - getDefaultOffsetFromFlat
 *   - getDefaultSegmentFromFlat
 *   - getFlatOffset
 *   - getOffsetFromFlat
 *   - getAddressInSegment
 *
 * These 5 methods can be overridden to get a different mapping. This base class is
 * set up to map as for x86 16-bit real-mode.
 */
public class SegmentedAddressSpace extends GenericAddressSpace {

	private final static int REALMODE_SIZE = 21;
	private final static long REALMODE_MAXOFFSET = 0x10FFEF;

	/**
	 * Constructor for larger size address spaces (than the real-mode space)
	 * @param name is the name of the space
	 * @param size is the number of bits in a (flat) address
	 * @param unique is the unique id for the space
	 */
	protected SegmentedAddressSpace(String name, int size, int unique) {
		super(name, size, TYPE_RAM, unique);
//		maxAddress = getUncheckedAddress(maxOffset);
		// Constructors for derived classes that call this will
		// need to reconstruct maxAddress themselves.
	}

	/**
	 * Constructs a new Segmented AddressSpace for x86 real-mode, with 21-bit addresses.
	 * @param name is the name of the space
	 * @param unique is the unique id for the space.
	 */
	public SegmentedAddressSpace(String name, int unique) {
		super(name, REALMODE_SIZE, TYPE_RAM, unique);
		maxOffset = REALMODE_MAXOFFSET;
		spaceSize = maxOffset + 1;
		maxAddress = getUncheckedAddress(maxOffset);
	}

	/**
	 * Given a 16-bit segment and an offset, produce the flat address offset
	 * @param segment is the segment value
	 * @param offset is the 16-bit offset into the segment
	 * @return the encoded flat offset
	 */
	protected long getFlatOffset(int segment, long offset) {
		long res = segment;
		res <<= 4;
		res += offset;
		return res;
	}

	/**
	 * Given a flat address offset, extract the default 16-bit segment portion
	 * @param flat is the flat offset
	 * @return the segment value
	 */
	protected int getDefaultSegmentFromFlat(long flat) {
		if (flat > 0xFFFFFL) {
			return 0xFFFF;
		}
		return (int) ((flat >> 4) & 0xF000);
	}

	/**
	 * Given a flat address offset, extract the offset portion assuming the
	 * default segment.
	 * @param flat is the flat offset
	 * @return the offset value
	 */
	protected long getDefaultOffsetFromFlat(long flat) {
		if (flat > 0xFFFFFL) {
			return flat - 0xFFFF0;
		}
		return flat & 0xFFFFL;
	}

	/**
	 * Given a flat address offset, extract a segment offset assuming a
	 * specific segment value.
	 * @param flat is the flat offset
	 * @param segment is the specific segment value
	 * @return the segment offset
	 */
	protected long getOffsetFromFlat(long flat, int segment) {
		return flat - (segment << 4);
	}

	/**
	 * Given a flat address offset and a preferred segment, try
	 * to create an address that maps to the offset and is in the segment. For
	 * architectures like x86 real-mode, multiple address encodings can map to
	 * the same flat address offset.  This method tries to select between the different
	 * encodings.  If the flat offset cannot be encoded with the preferred segment,
	 * null is returned.
	 *
	 * @param flat is the flat offset
	 * @param preferredSegment is the 16-bit preferred segment value
	 * @return the segment encoded address or null
	 */
	protected SegmentedAddress getAddressInSegment(long flat, int preferredSegment) {
		if ((preferredSegment << 4) <= flat) {
			int off = (int) (flat - (preferredSegment << 4));
			if (off <= 0xffff) {
				return new SegmentedAddress(this, preferredSegment, off);
			}
		}
		return null;
	}

	/**
	 *
	 * @see io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.address.AddressSpace#subtract(io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.address.Address,
	 *      long)
	 */

	public Address subtract(Address addr, long displacement) {

		if (displacement < 0) {
			return add(addr, -displacement);
		}

		testAddressSpace(addr);
		if (displacement > spaceSize) {
			throw new AddressOutOfBoundsException(
				"Address Overflow in subtract: " + addr + " + " + displacement);
		}
		long off = addr.getOffset() - displacement;
		if (off >= 0) {
			SegmentedAddress saddr = (SegmentedAddress) addr;
			Address resaddr = getAddressInSegment(off, saddr.getSegment());
			if (resaddr == null) {	// Could not map into desired segment
				resaddr = new SegmentedAddress(this, off);	// just use default
			}
			return resaddr;
		}
		throw new AddressOutOfBoundsException(
			"Address Overflow in subtract: " + addr + " + " + displacement);
	}

	/**
	 *
	 * @see io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.address.AddressSpace#add(io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.address.Address,
	 *      long)
	 */

	public Address add(Address addr, long displacement) {

		if (displacement < 0) {
			return subtract(addr, -displacement);
		}

		testAddressSpace(addr);
		if (displacement > spaceSize) {
			throw new AddressOutOfBoundsException(
				"Address Overflow in add: " + addr + " + " + displacement);
		}
		long off = addr.getOffset() + displacement;
		//if ((off & MASK) == off) {
		if (off >= 0 && off <= maxOffset) {
			SegmentedAddress saddr = (SegmentedAddress) addr;
			Address resaddr = getAddressInSegment(off, saddr.getSegment());
			if (resaddr == null) {	// Could not map into desired segment
				resaddr = new SegmentedAddress(this, off);	// just use default
			}
			return resaddr;
		}
		throw new AddressOutOfBoundsException(
			"Address Overflow in add: " + addr + " + " + displacement);
	}

	/**
	 * @see io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.address.AddressSpace#getAddress(long)
	 */

	public SegmentedAddress getAddress(long byteOffset) {
		return new SegmentedAddress(this, byteOffset);
	}

	/**
	 * @see io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.address.AbstractAddressSpace#getUncheckedAddress(long)
	 */

	protected SegmentedAddress getUncheckedAddress(long byteOffset) {
		return new SegmentedAddress(byteOffset, this);
	}

	/**
	 * @see io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.address.AddressSpace#getPointerSize()
	 */

	public int getPointerSize() {
		return 2;
	}
}
