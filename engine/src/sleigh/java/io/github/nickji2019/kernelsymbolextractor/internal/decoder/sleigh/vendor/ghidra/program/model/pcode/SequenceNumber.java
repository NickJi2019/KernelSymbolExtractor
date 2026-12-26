/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/program/model/pcode/SequenceNumber.java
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
package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.pcode;

import static io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.pcode.AttributeId.*;
import static io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.pcode.ElementId.*;

import java.io.IOException;

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.address.Address;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.address.AddressSpace;

/**
 *
 *
 * Basically a unique address for a PcodeOp
 * It is unique, maintains original assembly instruction address, and is comparable
 * within a basic block
 */
public class SequenceNumber implements Comparable<SequenceNumber> {
	private Address pc;					// Address of assembly language instruction
	private int uniq;					// Sub-address for distinguishing multiple PcodeOps at one
	// instruction address. Does not change over lifetime of PcodeOp
	private int order;					// Contains relative position information of PcodeOps within
	// a basic block, may change as basic block is edited.

	/**
	 * Construct a sequence number for an instruction at an address and sequence of pcode op within
	 * that instructions set of pcode.
	 *
	 * @param instrAddr address of instruction
	 * @param sequenceNum sequence of pcode op with an instructions pcode ops
	 */
	public SequenceNumber(Address instrAddr, int sequenceNum) {
		pc = instrAddr;
		uniq = sequenceNum;
	}

	/* (non-Javadoc)
	 * @see java.lang.Object#equals(java.lang.Object)
	 */

	public boolean equals(Object o) {
		if (!(o instanceof SequenceNumber)) {
			return false;
		}
		SequenceNumber sq = (SequenceNumber) o;
		return (pc.equals(sq.pc) && (uniq == sq.uniq));
	}

	/* (non-Javadoc)
	 * @see java.lang.Comparable#compareTo(java.lang.Object)
	 */

	public int compareTo(SequenceNumber sq) {
		int val = pc.compareTo(sq.pc);
		if (val != 0) {
			return val;
		}
		if (uniq < sq.uniq) {
			return -1;
		}
		if (sq.uniq < uniq) {
			return 1;
		}
		return 0;
	}

	/* (non-Javadoc)
	 * @see java.lang.Object#toString()
	 */

	public String toString() {
		return ("(" + pc.getAddressSpace().getName() + ", 0x" + Long.toHexString(pc.getOffset()) +
			", " + uniq + ", " + order + ")");
	}

	/* (non-Javadoc)
	 * @see java.lang.Object#hashCode()
	 */

	public int hashCode() {
		return pc.hashCode() + uniq;			// Don't hash order, as this is mutable
	}

}
