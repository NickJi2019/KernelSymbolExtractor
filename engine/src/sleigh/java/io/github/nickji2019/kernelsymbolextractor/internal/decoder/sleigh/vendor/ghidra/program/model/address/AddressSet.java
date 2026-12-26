/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/program/model/address/AddressSet.java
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

import java.util.*;

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.util.datastruct.RedBlackEntry;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.util.datastruct.RedBlackTree;

/**
 * Class for storing sets of addresses.  This implementation uses a red-black tree where each
 * entry node in the tree stores an address range.  The key for an entry node is the minimum address
 * of the range and the value is the maximum address of the range.
 */

public class AddressSet implements AddressSetView {
	private final static double LOGBASE2 = Math.log(2);
	private RedBlackTree<Address, Address> rbTree = new RedBlackTree<>();
	private RedBlackEntry<Address, Address> lastNode;
	private long addressCount = 0;

	/**
	 * Create a new empty Address Set.
	 */
	public AddressSet() {
	}

	/**
	 * Adds the range to this set
	 * @param start the start address of the range to add
	 * @param end the end address of the range to add
	 */
	public void add(Address start, Address end) {
		AddressRange.checkValidRange(start, end);

		if (lastNode != null && !lastNode.isDisposed()) {
			Address value = lastNode.getValue();
			if (contains(lastNode, start) || value.isSuccessor(start)) {
				if (end.compareTo(value) > 0) {
					updateRangeEndAddress(lastNode, end);
					consumeFollowOnNodes(lastNode);
				}
				return;
			}
		}

		if (rbTree.isEmpty()) {
			lastNode = createRangeNode(start, end);
			return;
		}

		if (start.compareTo(rbTree.getLast().getKey()) > 0) {
			RedBlackEntry<Address, Address> last = rbTree.getLast();
			Address value = last.getValue();
			if (contains(last, start) || value.isSuccessor(start)) {
				if (end.compareTo(value) > 0) {
					updateRangeEndAddress(last, end);
				}
			}
			else {
				lastNode = createRangeNode(start, end);
			}
			return;
		}

		lastNode = rbTree.getEntryLessThanEqual(start);
		if (lastNode == null) {
			lastNode = createRangeNode(start, end);
			consumeFollowOnNodes(lastNode);
			return;
		}

		Address nodeEnd = lastNode.getValue();
		if (nodeEnd.compareTo(start) >= 0 || nodeEnd.isSuccessor(start)) {
			if (end.compareTo(nodeEnd) > 0) {
				updateRangeEndAddress(lastNode, end);
				consumeFollowOnNodes(lastNode);
			}
			return;
		}

		lastNode = createRangeNode(start, end);
		consumeFollowOnNodes(lastNode);

	}

	/**
	 * Adds the range to this set
	 * @param start the start address of the range to add
	 * @param end the end address of the range to add
	 * @throws IllegalArgumentException if the start and end addresses are in different spaces.  To
	 * avoid this, use the constructor  {@link #addRange(Program, Address, Address)}
	 */
	public void addRange(Address start, Address end) {
		add(start, end);
	}

	/**
	 * Returns a string displaying the ranges in this set.
	 * @return a string displaying the ranges in this set.
	 */
	public String printRanges() {
		StringBuffer buffy = new StringBuffer("[");
		for (AddressRange range : this) {
			buffy.append(range);
			buffy.append(" ");
		}

		// remove the last space maintain symmetry
		char lastChar = buffy.charAt(buffy.length() - 1);
		if (lastChar == ' ') {
			buffy.deleteCharAt(buffy.length() - 1);
		}

		buffy.append("]");
		return buffy.toString();
	}

	public final boolean equals(Object obj) {
		if (obj == null) {
			return false;
		}

		if (obj == this) {
			return true;
		}

		if (!(obj instanceof AddressSetView)) {
			return false;
		}
		AddressSetView set = (AddressSetView) obj;

		if (this.getNumAddresses() != set.getNumAddresses()) {
			return false;
		}

		// if don't have same number of ranges, not equal
		if (this.getNumAddressRanges() != set.getNumAddressRanges()) {
			return false;
		}

		AddressRangeIterator otherRanges = set.getAddressRanges();
		AddressRangeIterator myRanges = getAddressRanges();
		while (myRanges.hasNext()) {
			AddressRange myRange = myRanges.next();
			AddressRange otherRange = otherRanges.next();
			if (!myRange.equals(otherRange)) {
				return false;
			}
		}
		return true;
	}

	public int hashCode() {
		if (isEmpty()) {
			return 0;
		}
		return getMinAddress().hashCode() + getMaxAddress().hashCode();
	}

	public boolean isEmpty() {
		return rbTree.isEmpty();
	}

	public Address getMinAddress() {
		if (rbTree.isEmpty()) {
			return null;
		}
		return rbTree.getFirst().getKey();
	}

	public Address getMaxAddress() {
		if (rbTree.isEmpty()) {
			return null;
		}
		return rbTree.getLast().getValue();
	}

	public int getNumAddressRanges() {
		return rbTree.size();
	}

	public Iterator<AddressRange> iterator() {
		return getAddressRanges();
	}

	public AddressRangeIterator getAddressRanges() {
		return new AddressRangeIteratorAdapter(rbTree.iterator());
	}

	public long getNumAddresses() {
		return addressCount;
	}

	public final String toString() {
		int size = getNumAddressRanges();

		if (size == 0) {
			return ("[empty]\n");
		}
		//else if (size == 1) {
		return printRanges();
//		}
//
//		AddressRange startRange = getRange(rbTree.getFirst());
//		AddressRange endRange = getRange(rbTree.getLast());
//		return "[" + startRange + "..." + endRange + "]";
	}

	// if (M+N) < Nlog(M), then perform two different algorithms.
	//        where:
	//			log is base 2,
	//			M -> this
	//			N -> that

	// @formatter:off

	// @formatter:on

	private boolean contains(RedBlackEntry<Address, Address> entry, Address start) {
		return entry.getKey().compareTo(start) <= 0 && entry.getValue().compareTo(start) >= 0;
	}

	private void consumeFollowOnNodes(RedBlackEntry<Address, Address> node) {
		Address rangeEnd = node.getValue();

		RedBlackEntry<Address, Address> nextNode = node.getSuccessor();

		while (nextNode != null) {
			Address nextStart = nextNode.getKey();
			if (rangeEnd.compareTo(nextStart) < 0 && !rangeEnd.isSuccessor(nextStart)) {
				return;
			}
			Address nextEnd = nextNode.getValue();
			if (nextEnd.compareTo(rangeEnd) > 0) {
				updateRangeEndAddress(node, nextEnd);
			}
			nextNode = deleteRangeNode(nextNode);
		}

	}

	private RedBlackEntry<Address, Address> createRangeNode(Address start, Address end) {
		RedBlackEntry<Address, Address> newEntry = rbTree.getOrCreateEntry(start);
		newEntry.setValue(end);
		addressCount += end.subtract(start) + 1;
		return newEntry;
	}

	private void updateRangeEndAddress(RedBlackEntry<Address, Address> entry, Address newEnd) {
		addressCount += newEnd.subtract(entry.getValue());
		entry.setValue(newEnd);
	}

	private RedBlackEntry<Address, Address> deleteRangeNode(RedBlackEntry<Address, Address> entry) {
		RedBlackEntry<Address, Address> successor = entry.getSuccessor();
		addressCount -= entry.getValue().subtract(entry.getKey()) + 1;
		rbTree.deleteEntry(entry);
		return successor;
	}

	private class AddressRangeIteratorAdapter implements AddressRangeIterator {

		private Iterator<RedBlackEntry<Address, Address>> iterator;
		private AddressRange lastReturnedRange;

		public AddressRangeIteratorAdapter(Iterator<RedBlackEntry<Address, Address>> iterator) {
			this.iterator = iterator;
		}

		public boolean hasNext() {
			return iterator.hasNext();
		}

		public AddressRange next() {
			RedBlackEntry<Address, Address> next = iterator.next();
			if (next == null) {
				throw new NoSuchElementException();
			}
			lastReturnedRange = new AddressRangeImpl(next.getKey(), next.getValue());
			return lastReturnedRange;
		}

		public void remove() {
			iterator.remove();
			addressCount -= lastReturnedRange.getLength();
		}

		public Iterator<AddressRange> iterator() {
			return this;
		}

	}

}
