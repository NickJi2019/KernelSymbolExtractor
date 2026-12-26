/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/program/model/address/AddressSetViewAdapter.java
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

import java.util.Iterator;

/**
 * This class wraps an address set and provides read-only access to that set.  This class
 * is used to ensure that users can not violate the read-only access by casting the object
 * to an address set.
 */
public class AddressSetViewAdapter implements AddressSetView {
	private AddressSetView set;

	/**
	 * Construct an AddressSetViewAdapter for an address set.
	 * @param set the address set to wrap as a read-only object.
	 */
	public AddressSetViewAdapter(AddressSetView set) {
		this.set = set;
	}

	/**
	 * Construct an empty AddressSetViewAdapter.
	 */
	public AddressSetViewAdapter() {
		this.set = new AddressSet();
	}

	public int getNumAddressRanges() {
		return set.getNumAddressRanges();
	}

	public AddressRangeIterator getAddressRanges() {
		return set.getAddressRanges();
	}

	public Iterator<AddressRange> iterator() {
		return getAddressRanges();
	}

	public long getNumAddresses() {
		return set.getNumAddresses();
	}

	public boolean equals(Object obj) {
		return set.equals(obj);
	}

	public int hashCode() {
		return set.hashCode();
	}

	public String toString() {
		return set.toString();
	}
}
