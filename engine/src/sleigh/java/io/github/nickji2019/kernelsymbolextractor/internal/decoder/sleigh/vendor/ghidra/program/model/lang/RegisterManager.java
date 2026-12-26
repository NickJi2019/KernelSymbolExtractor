/* ###
 * IP: GHIDRA
 * Original source: Ghidra/Framework/SoftwareModeling/src/main/java/ghidra/program/model/lang/RegisterManager.java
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

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.address.*;

public class RegisterManager {

	private List<Register> registers;
	private Map<String, Register> registerNameMap = new HashMap<String, Register>(); // include aliases and case-variations

	private List<String> registerNames; // alphabetical sorted list, excludes aliases
	private List<Register> contextRegisters;
	private Register contextBaseRegister;

	private Map<RegisterSizeKey, Register> sizeMap = new HashMap<RegisterSizeKey, Register>();
	private Map<Address, List<Register>> registerAddressMap =
		new HashMap<Address, List<Register>>();
	private AddressSet registerAddresses = new AddressSet();
	private AddressSetView registerAddressesView = new AddressSetViewAdapter(registerAddresses);

	class RegisterSizeKey {
		Address address;
		int size;

		public RegisterSizeKey(Address addr, int size) {
			address = getGlobalAddress(addr);
			this.size = size < 0 ? 0 : size;
		}

		public boolean equals(Object obj) {
			if (obj == null) {
				return false;
			}
			if (obj == this) {
				return true;
			}
			if (obj.getClass() != getClass()) {
				return false;
			}
			RegisterSizeKey other = (RegisterSizeKey) obj;
			return other.address.equals(address) && other.size == size;
		}

		public int hashCode() {
			return address.hashCode() << 8 + size;
		}

		public String toString() {
			return "{" + address.toString() + ", size = " + size + "}";
		}
	}

	private static Comparator<Register> registerSizeComparator = new Comparator<Register>() {

		public int compare(Register r1, Register r2) {
			// Used for sorting largest to smallest
			return r2.getBitLength() - r1.getBitLength();
		}
	};

	/**
	 * Construct RegisterManager
	 *
	 * @param registers all defined registers with appropriate parent-child relationships properly
	 *            established.
	 * @param registerNameMap a complete name-to-register map including all register aliases and
	 *            alternate spellings (e.g., case-variations)
	 */
	RegisterManager(List<Register> registers, Map<String, Register> registerNameMap) {
		this.registers = Collections.unmodifiableList(registers);
		this.registerNameMap = Collections.unmodifiableMap(registerNameMap);
		initialize();
	}

	private void initialize() {
		List<String> registerNameList = new ArrayList<String>();
		List<Register> contextRegisterList = new ArrayList<Register>();
		ArrayList<Register> registerListSortedBySize = new ArrayList<>(registers); // copy for sorting
		Collections.sort(registerListSortedBySize, registerSizeComparator);
		for (Register reg : registerListSortedBySize) {
			String regName = reg.getName();
			registerNameList.add(regName);
			if (reg.isProcessorContext()) {
				contextRegisterList.add(reg);
				if (reg.isBaseRegister()) {
					contextBaseRegister = reg;
				}
			}

			Address addr = reg.getAddress();
			List<Register> list = registerAddressMap.get(addr);
			if (list == null) {
				list = new ArrayList<Register>();
				registerAddressMap.put(addr, list);
			}
			list.add(reg);
			addRegisterAddresses(reg);
			if (reg.isProcessorContext()) {
				continue;
			}

			if (reg.isBigEndian()) {
				populateSizeMapBigEndian(reg);
			}
			else {
				populateSizeMapLittleEndian(reg);
			}
		}
		// if there is no context register, force a default one
		if (contextBaseRegister == null) {
			contextBaseRegister = Register.NO_CONTEXT;
		}
		// handle the register size 0 case;
		Collections.reverse(registerListSortedBySize);
		for (Register register : registerListSortedBySize) {
			sizeMap.put(new RegisterSizeKey(register.getAddress(), 0), register);
		}
		contextRegisters = Collections.unmodifiableList(contextRegisterList);
		Collections.sort(registerNameList);
		registerNames = Collections.unmodifiableList(registerNameList);
	}

	private void addRegisterAddresses(Register reg) {
		Address min = reg.getAddress();
		registerAddresses.add(min, min.add(reg.getNumBytes()-1));
	}

	private void populateSizeMapBigEndian(Register reg) {
		int regSize = reg.getMinimumByteSize();
		for (int i = 1; i <= regSize; i++) {
			Address address = reg.getAddress().add(regSize - i);
			sizeMap.put(new RegisterSizeKey(address, i), reg);
		}
	}

	private void populateSizeMapLittleEndian(Register reg) {
		int regSize = reg.getMinimumByteSize();
		for (int i = 1; i <= regSize; i++) {
			sizeMap.put(new RegisterSizeKey(reg.getAddress(), i), reg);
		}
	}

	/**
	 * Get context base-register
	 *
	 * @return context base register or null if one has not been defined by the language.
	 */
	public Register getContextBaseRegister() {
		return contextBaseRegister;
	}

	/**
	 * Get unsorted unmodifiable list of all processor context registers (include base context
	 * register and children)
	 *
	 * @return all processor context registers
	 */
	public List<Register> getContextRegisters() {
		return contextRegisters;
	}

	private Address getGlobalAddress(Address addr) {

		return addr;
	}

	/**
	 * Get register by address and size
	 *
	 * @param addr register address
	 * @param size register size
	 * @return register or null if not found
	 */
	public Register getRegister(Address addr, int size) {
		AddressSpace space = addr.getAddressSpace();
		if (space.isRegisterSpace() || space.hasMappedRegisters()) {
			return sizeMap.get(new RegisterSizeKey(addr, size));
		}
		return null;
	}

	/**
	 * Get register by name. A semi-case-insensitive lookup is performed. The specified name must
	 * match either the case-sensitive name or be entirely lowercase or uppercase.
	 *
	 * @param name register name
	 * @return register or null if not found
	 */
	public Register getRegister(String name) {
		return registerNameMap.get(name);
	}

}
