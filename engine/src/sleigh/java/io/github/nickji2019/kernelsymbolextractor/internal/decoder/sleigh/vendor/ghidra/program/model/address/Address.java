/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/program/model/address/Address.java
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

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.lang.Register;

/**
 * An address represents a location in a program.  Conceptually, addresses consist of an
 * "address space" and an offset within that space.  Many processors have only one "real" address
 * space, but some have several spaces. Also, there are "artificial" address spaces used for
 * analysis and representing other non-memory locations such as a register or an offset on the
 * stack relative to a functions frame pointer.
 */
public interface Address extends Comparable<Address> {
	/**
	 * Address object representing an invalid address.
	 */
	public static final Address NO_ADDRESS = new SpecialAddress("NO ADDRESS");
	/**
	 * Address object representing an external entry address.
	 */
	public static final Address EXT_FROM_ADDRESS = new SpecialAddress("Entry Point");
	/**
	 * Character used to separate space names from offsets.
	 */
	public final char SEPARATOR_CHAR = ':';
	public final String SEPARATOR = ":";

	/**
	 * Returns the address's successor.  In most cases, this is equivalent to addr.add(1), but
	 * segmented addresses could span segments.  The result of calling this on the highest address
	 *  will result in a null return value.
	 * @return the next higher address, or null if already at the highest address.
	 */
	public Address next();

	/**
	 * Get the offset of this Address.
	 * @return the offset of this Address.
	 */
	public long getOffset();

	/**
	 * Get the addressable memory word offset which corresponds to this address.
	 * @return addressable memory word offset
	 */
	public long getAddressableWordOffset();

	/**
	 * Returns the address space associated with this address.
	 * @return the address space
	 */
	public AddressSpace getAddressSpace();

	/**
	 * Calculates the displacement between two addresses (<code>this - addr</code>)
	 *
	 * @param addr  the Address to subtract from <code>this</code> address
	 * @return the difference (thisAddress.offset - thatAddress.offset)
	 * @throws IllegalArgumentException if the two addresses are not in the same address space
	 */
	public long subtract(Address addr);

	/**
	 * Creates a new Address with a displacement relative to this Address.  The Address will not
	 * wrap around!  An exception will be throw if the result is not within this address space.
	 *
	 * @param displacement the displacement to add.
	 * @return the new address.
	 * @throws AddressOverflowException if the offset in this Address would overflow (wrap around)
	 * due to this operation.
	 */
	public Address addNoWrap(long displacement) throws AddressOverflowException;

	/**
	 * Creates a new address (possibly in a new space) by adding the displacement to this address.
	 * @param displacement the amount to add to this offset.
	 * @return The new address.
	 * @throws AddressOutOfBoundsException if wrapping is not supported by the corresponding
	 * address space and the addition causes an out-of-bounds error
	 */
	public Address add(long displacement) throws AddressOutOfBoundsException;

	/**
	 * Tests whether the given address immediately follows this address.
	 *
	 * @param addr the address to test.
	 * @return true if the address follows this address.
	 */
	public boolean isSuccessor(Address addr);

	/**
	 * Returns a String representation of the address in hex and padded to the appropriate size.
	 * @return the string
	 */

	public String toString();

	/**
	 * Returns a String representation that may include the address space name
	 * @param showAddressSpace true if the address space should be included in resulting string.
	 * @return String the string representation of the address
	 */
	public String toString(boolean showAddressSpace);

	/**
	 * Compares this Address to the specified object. The result is <code>true</code> if and only
	 * if the argument is not <code>null</code> and is a <code>Address</code> object that
	 * represents the same address as this object.
	 *
	 * @param o the object to compare this <code>String</code> against.
	 * @return  <code>true</code> if the <code>Addresses</code>are equal; <code>false</code>
	 * otherwise.
	 */

	public boolean equals(Object o);

	/**
	 * Returns a hash code for this Address. The hash code for an <code>Address</code> should be a
	 * value such that two Address objects which are equal will return the same hash code. This
	 * method should generally return the same value as getLong().
	 *
	 * @return  a hash code value for this object.
	 */

	public int hashCode();

}
