/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/program/model/lang/RegisterBuilder.java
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

import java.util.*;

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.address.Address;

public class RegisterBuilder {

	ArrayList<Register> registerList;
	Map<String, Register> registerMap; // include aliases and case-variations
	Address contextAddress;

	public RegisterBuilder() {
		registerList = new ArrayList<>();
		registerMap = new HashMap<>();
	}

	public void addRegister(String name, String description, Address address, int numBytes,
			boolean bigEndian, int typeFlags) {
		addRegister(name, description, address, numBytes, 0, numBytes * 8, bigEndian, typeFlags);
	}

	public void addRegister(String name, String description, Address address, int numBytes,
			int leastSignificantBit, int bitLength, boolean bigEndian, int typeFlags) {

		Register register = new Register(name, description, address, numBytes, leastSignificantBit,
			bitLength, bigEndian, typeFlags);
		addRegister(register);
	}

	public void addRegister(Register register) {
		String name = register.getName();
		if (registerMap.get(name) != null) {
			throw new io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.support.RuntimeFault(io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.support.RuntimeFault.Code.TRANSLATE);
			// TODO: should we throw exception - hopefully sleigh will prevent this condition
		}
		// Use of register alias handles case where context field is defined with different names
		for (Register reg : registerList) {
			if (reg.getAddress().equals(register.getAddress()) &&
				reg.getLeastSignificantBit() == register.getLeastSignificantBit() &&
				reg.getBitLength() == register.getBitLength()) {
				// define as register alias
				reg.addAlias(name);
				addRegisterToNameMap(name, reg);
				return;
			}
		}
		if (contextAddress == null && register.isProcessorContext()) {
			contextAddress = register.getAddress();
		}
		registerList.add(register);
		addRegisterToNameMap(name, register);
	}

	private void addRegisterToNameMap(String name, Register register) {
		registerMap.put(name, register);
		registerMap.put(name.toLowerCase(), register);
		registerMap.put(name.toUpperCase(), register);
	}

	/**
	 * Returns the processor context address of the first
	 * context register added to this builder.
	 * @return context address
	 */
	public Address getProcessContextAddress() {
		return contextAddress;
	}

	/**
	 * Compute current register collection and instantiate a {@link RegisterManager}
	 * @return new register manager instance
	 */
	public RegisterManager getRegisterManager() {
		return new RegisterManager(computeRegisters(), registerMap);
	}

	private List<Register> computeRegisters() {
		List<Register> regList = new LinkedList<>();
		List<Register> unprocessed = new LinkedList<>(registerList);

		int bitSize = 1;
		while (unprocessed.size() > 0) {
			int nextLargerSize = Integer.MAX_VALUE;
			Iterator<Register> it = unprocessed.iterator();
			while (it.hasNext()) {
				Register register = it.next();
				if (register.getBitLength() == bitSize) {
					Register[] children = getChildren(register, regList);
					register.setChildRegisters(children);
					regList.add(register);
					it.remove();
				}
				else {
					nextLargerSize = Math.min(nextLargerSize, register.getBitLength());
				}
			}
			bitSize = nextLargerSize;
		}
		return registerList;
	}

	private Register[] getChildren(Register parent, List<Register> regList) {
		ArrayList<Register> children = new ArrayList<>();
		Iterator<Register> it = regList.iterator();
		while (it.hasNext()) {
			Register register = it.next();
			if (contains(parent, register)) {
				children.add(register);
				it.remove();
			}
		}
		return children.toArray(new Register[children.size()]);

	}

	private boolean contains(Register parent, Register child) {
		if (!parent.getAddressSpace().equals(child.getAddressSpace())) {
			return false;
		}

		long parentOffset = parent.getOffset();
		long childOffset = child.getOffset();
		if ((childOffset < parentOffset) || (childOffset +
			child.getMinimumByteSize() > parentOffset + parent.getMinimumByteSize())) {
			return false;
		}

		if (parent.getLeastSignificantBit() != 0) {
			return false;
		}
		if (parent.getBitLength() != parent.getMinimumByteSize() * 8) {
			return false;
		}
		return true;
	}

	/**
	 * Returns the register with the given name;
	 * @param name the name of the register to retrieve
	 * @return register or null if not found
	 */
	public Register getRegister(String name) {
		return registerMap.get(name);
	}

}
