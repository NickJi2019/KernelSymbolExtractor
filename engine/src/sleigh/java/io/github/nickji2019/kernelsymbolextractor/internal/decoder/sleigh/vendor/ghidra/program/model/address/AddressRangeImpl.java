/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/program/model/address/AddressRangeImpl.java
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

import java.io.Serializable;
import java.math.BigInteger;
import java.util.Iterator;

/**
 * Implementation of an AddressRange.  An AddressRange is a contiguous
 * inclusive set of addresses from some minimum to a maximum address.  Once created
 * it is immutable.
 *
 * @since 2000-2-16
 */

public class AddressRangeImpl implements AddressRange, Serializable {
	private static final long serialVersionUID = 1;

	private final Address minAddress; // minimum address in this range.
	private final Address maxAddress; // maximum address in this range.

	/**
	 * Construct an AddressRange with the given start and end address.
	 * If the start address is before the end address,
	 *   they are swapped to be in order.
	 *
	 * @param start start address in the range
	 * @param end end address in the range
	 * @exception IllegalArgumentException thrown if the minimum and
	 * maximum addresses are not comparable.
	 */
	public AddressRangeImpl(Address start, Address end) {
		if (start.compareTo(end) < 0) {
			minAddress = start;
			maxAddress = end;
		}
		else {
			// swap them if out of order
			minAddress = end;
			maxAddress = start;
		}
		AddressRange.checkValidRange(minAddress, maxAddress);
	}

	/**
	 * @see io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.address.AddressRange#getMinAddress()
	 */

	public Address getMinAddress() {
		return minAddress;
	}

	/**
	 *
	 * @see io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.address.AddressRange#getMaxAddress()
	 */

	public Address getMaxAddress() {
		return maxAddress;
	}

	/**
	 *
	 * @see io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.address.AddressRange#getLength()
	 */

	public long getLength() {
		return maxAddress.subtract(minAddress) + 1;
	}

	/**
	 *
	 * @see java.lang.Object#equals(java.lang.Object)
	 */

	public boolean equals(Object obj) {
		if (obj == null) {
			return false;
		}

		if (this == obj) {
			return true;
		}

		if (getClass() != obj.getClass()) {
			return false;
		}

		AddressRange range = (AddressRange) obj;
		return minAddress.equals(range.getMinAddress()) && maxAddress.equals(range.getMaxAddress());
	}

	public int hashCode() {
		return minAddress.hashCode();
	}

	/**
	 *
	 * @see java.lang.Object#toString()
	 */

	public String toString() {
		return "[" + minAddress + ", " + maxAddress + "]";
	}

	public int compareTo(AddressRange o) {
		int result = minAddress.compareTo(o.getMinAddress());
		if (result == 0) {
			result = maxAddress.compareTo(o.getMaxAddress());
		}
		return result;
	}

	public Iterator<Address> iterator() {
		return new MyAddressIterator();
	}

	private class MyAddressIterator implements Iterator<Address> {

		private Address curr;

		public MyAddressIterator() {
			this.curr = minAddress;
		}

		public boolean hasNext() {
			return curr != null;
		}

		public Address next() {
			Address next = curr;
			if (curr != null) {
				curr = curr.equals(maxAddress) ? null : curr.next();
			}
			return next;
		}

	}

}
